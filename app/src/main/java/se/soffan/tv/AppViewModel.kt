package se.soffan.tv

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.ensureActive
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import org.json.JSONException
import se.soffan.tv.data.Catalog
import se.soffan.tv.data.CatalogCache
import se.soffan.tv.data.Config
import se.soffan.tv.data.Details
import se.soffan.tv.data.Episode
import se.soffan.tv.data.HistoryEntry
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.PlayRequest
import se.soffan.tv.data.SeriesInfo
import se.soffan.tv.data.Source
import se.soffan.tv.data.Store
import se.soffan.tv.data.Tmdb
import se.soffan.tv.data.Trending
import java.net.SocketTimeoutException
import java.net.UnknownHostException

sealed interface LoadState {
    data object Setup : LoadState
    data class Loading(val message: String) : LoadState
    data class Error(val message: String) : LoadState
    data class Ready(val catalog: Catalog) : LoadState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private var source: Source? = null
    private var loadJob: Job? = null
    private var trendingJob: Job? = null

    var config by mutableStateOf(store.config)
        private set
    var state by mutableStateOf<LoadState>(LoadState.Setup)
        private set

    /** Topplistor från TMDB (null tills de laddats, eller om ingen nyckel finns). */
    var trending by mutableStateOf<Trending?>(null)
        private set
    var trendingError by mutableStateOf<String?>(null)
        private set

    /** Sant medan en färsk lista hämtas i bakgrunden (sparad lista visas under tiden). */
    var refreshing by mutableStateOf(false)
        private set

    val catalog: Catalog? get() = (state as? LoadState.Ready)?.catalog

    val favorites = mutableStateListOf<String>().apply { addAll(store.favorites()) }
    val history = mutableStateListOf<HistoryEntry>().apply { addAll(store.history()) }
    val recentLive = mutableStateListOf<String>().apply { addAll(store.recentLive()) }

    private val detailsCache = java.util.Collections.synchronizedMap(HashMap<String, Details?>())
    private val seriesCache = java.util.Collections.synchronizedMap(HashMap<String, SeriesInfo>())
    private val epgCache = java.util.Collections.synchronizedMap(HashMap<String, Pair<Long, List<se.soffan.tv.data.Programme>>>())
    private val epgGate = kotlinx.coroutines.sync.Semaphore(6)
    private val trailerCache = java.util.Collections.synchronizedMap(HashMap<String, String?>())

    /** Fokusåterställning: vilket kort på startsidan som ska få fokus när man går tillbaka. */
    var pendingFocus: String? = FIRST
    var lastHomeFocus: String? = null

    init {
        if (config != null) load()
    }

    // ---------- Uppdateringar (bara vänversionen) ----------

    /** Ny version som väntar, eller null. */
    var update by mutableStateOf<se.soffan.tv.data.UpdateInfo?>(null)
        private set
    /** Nedladdning pågår: 0..1, -1 = okänd storlek, null = ingen nedladdning. */
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    var updateMessage by mutableStateOf<String?>(null)
        private set
    /** Användaren tryckte "Senare" – visa inte rutan igen förrän nästa start. */
    var updateDismissed by mutableStateOf(false)
        private set

    fun checkForUpdate(quiet: Boolean = false) {
        if (!se.soffan.tv.data.Updater.enabled) return
        viewModelScope.launch {
            if (quiet) kotlinx.coroutines.delay(3000)
            try {
                update = se.soffan.tv.data.Updater.check()
                updateDismissed = false
                updateMessage = if (update == null && !quiet) "Du har senaste versionen." else null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!quiet) updateMessage = "Kunde inte söka efter uppdateringar: ${e.message}"
            }
        }
    }

    fun dismissUpdate() {
        updateDismissed = true
    }

    /** Laddar ner och startar installationen. Första gången ber Android om lov att installera. */
    fun installUpdate() {
        val info = update ?: return
        val app = getApplication<Application>()
        val upd = se.soffan.tv.data.Updater
        if (!upd.canInstall(app)) {
            updateMessage = if (upd.openInstallPermission(app)) {
                "Slå på \"Tillåt från den här källan\" för ${BuildConfig.APP_NAME}, gå tillbaka och tryck Uppdatera igen."
            } else {
                "Gå till Inställningar → Appar → Säkerhet → Okända källor och tillåt ${BuildConfig.APP_NAME}. Tryck sedan Uppdatera igen."
            }
            return
        }
        if (updateProgress != null) return
        viewModelScope.launch {
            updateProgress = 0f
            updateMessage = null
            try {
                val apk = upd.download(app, info) { p -> updateProgress = p }
                upd.install(app, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updateMessage = "Uppdateringen misslyckades: ${e.message}"
            } finally {
                updateProgress = null
            }
        }
    }

    init {
        // Efter att uppdateringsfälten ovan har skapats.
        checkForUpdate(quiet = true)
    }

    fun load() {
        val cfg = config ?: run { state = LoadState.Setup; return }
        val src = cfg.createSource()
        source = src
        detailsCache.clear()
        seriesCache.clear()
        loadJob?.cancel()
        state = LoadState.Loading("Ansluter…")
        trending = null
        trendingError = null
        loadJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val tmdbKey = cfg.tmdbKey.ifBlank { BuildConfig.TMDB_KEY }

            // 1) Visa sparad lista direkt om den finns …
            val cached = CatalogCache.read(app, cfg)
            if (cached != null) {
                state = LoadState.Ready(cached)
                loadTrending(tmdbKey, cached)
                prewarm()
                refreshing = true
            }

            // 2) … och hämta en färsk i bakgrunden.
            try {
                val fresh = src.loadCatalog { msg -> if (cached == null) state = LoadState.Loading(msg) }
                state = LoadState.Ready(fresh)
                loadTrending(tmdbKey, fresh)
                prewarm()
                CatalogCache.write(app, cfg, fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (e: OutOfMemoryError) {
                if (cached == null) {
                    state = LoadState.Error("Listan är för stor för TV:ns minne. Använd kategorifiltret i inställningarna (t.ex. \"SE, EN\").")
                }
            } catch (e: Exception) {
                // Med sparad lista fortsätter vi som vanligt – annars visas felet.
                if (cached == null) state = LoadState.Error(friendly(e))
            } finally {
                refreshing = false
            }
        }
    }

    /** Hämtas i bakgrunden – startsidan visas direkt och raderna dyker upp när de är klara. */
    private fun loadTrending(key: String, catalog: Catalog) {
        trendingJob?.cancel()
        if (key.isBlank()) return
        trendingJob = viewModelScope.launch {
            try {
                trending = Tmdb(key).load(catalog)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                trendingError = e.message ?: "Kunde inte hämta topplistor från TMDB."
            }
        }
    }

    /** Vad som går nu och härnäst på en kanal (cachas i 10 min). */
    fun cachedEpg(item: Item): List<se.soffan.tv.data.Programme>? {
        val now = System.currentTimeMillis()
        val (time, list) = epgCache[item.key] ?: return null
        return if (now - time < 10 * 60_000) list.filter { it.end > now } else null
    }

    suspend fun epg(item: Item): List<se.soffan.tv.data.Programme> {
        cachedEpg(item)?.let { return it }
        val now = System.currentTimeMillis()
        val list = try {
            epgGate.withPermit { source?.shortEpg(item, 4) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        epgCache[item.key] = now to list
        return list.filter { it.end > now }
    }

    // ---------- Catch-up (se i efterhand) ----------

    private val archiveCache = java.util.Collections.synchronizedMap(HashMap<String, Pair<Long, List<se.soffan.tv.data.Programme>>>())

    /** Har leverantören arkiv på någon kanal? */
    val archiveSupported: Boolean get() = catalog?.live?.items?.any { it.archiveDays > 0 } == true

    /** Tidigare program som kan ses i efterhand, nyast först (cachas i 10 min). */
    suspend fun archive(item: Item): List<se.soffan.tv.data.Programme> {
        if (item.archiveDays <= 0) return emptyList()
        val now = System.currentTimeMillis()
        archiveCache[item.key]?.let { (time, list) -> if (now - time < 10 * 60_000) return list }
        val list = try {
            epgGate.withPermit { source?.archiveEpg(item) }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        archiveCache[item.key] = now to list
        return list
    }

    /** Spela en sändning från arkivet – som en film, så att man kan spola. */
    fun catchupRequest(channel: Item, programme: se.soffan.tv.data.Programme): PlayRequest? {
        val url = source?.catchupUrl(channel, programme.start, programme.end) ?: return null
        val day = java.text.SimpleDateFormat("EEE d MMM HH:mm", java.util.Locale("sv")).format(java.util.Date(programme.start))
        return PlayRequest(
            item = channel,
            url = url,
            title = programme.title.ifBlank { channel.title },
            subtitle = "⏪ ${channel.title} · $day",
            catchup = true,
        )
    }

    /** Trailer: från leverantören i första hand, annars från TMDB (kräver nyckel och TMDB-id). */
    suspend fun trailer(item: Item, details: Details?): String? {
        details?.trailer?.let { return it }
        if (trailerCache.containsKey(item.key)) return trailerCache[item.key]
        val key = (config?.tmdbKey).orEmpty().ifBlank { BuildConfig.TMDB_KEY }
        val tmdbId = item.tmdbId
        val result = if (key.isBlank() || tmdbId == null) null else try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Tmdb(key).trailer(item.kind, tmdbId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        trailerCache[item.key] = result
        return result
    }

    /** Letar upp lagets match (se MatchFinder). */
    suspend fun findMatches(team: String, progress: (String) -> Unit): List<se.soffan.tv.data.MatchHit> {
        val src = source ?: return emptyList()
        val live = catalog?.live ?: return emptyList()
        val result = se.soffan.tv.data.MatchFinder.find(src, live, team, progress)
        matchCache[team.lowercase()] = System.currentTimeMillis() to result
        return result
    }

    // ---------- Sparade matchsökningar (gäller resten av dagen) ----------

    private val matchCache = java.util.Collections.synchronizedMap(HashMap<String, Pair<Long, List<se.soffan.tv.data.MatchHit>>>())

    /** Dagens sparade sökning för laget, med "pågår nu" uppdaterat efter klockan. Null om ingen finns. */
    fun cachedMatches(team: String): Pair<Long, List<se.soffan.tv.data.MatchHit>>? {
        val (time, hits) = matchCache[team.lowercase()] ?: return null
        val today = java.util.Calendar.getInstance()
        val then = java.util.Calendar.getInstance().apply { timeInMillis = time }
        val sameDay = today.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR) &&
            today.get(java.util.Calendar.DAY_OF_YEAR) == then.get(java.util.Calendar.DAY_OF_YEAR)
        if (!sameDay) return null
        val now = System.currentTimeMillis()
        val fresh = hits
            .filter { it.replay || it.viaName || (it.end ?: Long.MAX_VALUE) > now } // slutsända matcher bort
            .map { h ->
                if (h.replay || h.viaName || h.start == null) h
                else h.copy(liveNow = h.start - 20 * 60_000 <= now)
            }
        return time to fresh
    }

    // ---------- Upptäck: kategorier, streamingtjänster, "Eftersom du tittade på" ----------

    private val tmdbKey: String get() = (config?.tmdbKey).orEmpty().ifBlank { BuildConfig.TMDB_KEY }

    /** Kräver TMDB-nyckel. */
    val discoverAvailable: Boolean get() = tmdbKey.isNotBlank()

    /** Vald streamingtjänst, eller null = allt hos leverantören. */
    var service by mutableStateOf(store.service?.let { k -> se.soffan.tv.data.SERVICES.firstOrNull { it.key == k } })
        private set

    fun selectService(s: se.soffan.tv.data.StreamingService?) {
        service = s
        store.service = s?.key
    }

    private val tmdbGate = kotlinx.coroutines.sync.Semaphore(8)
    private val rowCache = java.util.Collections.synchronizedMap(HashMap<String, List<Item>>())
    private var providerIds: Map<String, String>? = null
    private var matchers: Triple<Catalog, Tmdb.Matcher, Tmdb.Matcher>? = null

    private var matchers4k: Triple<Catalog, Tmdb.Matcher, Tmdb.Matcher>? = null

    private suspend fun matcher(kind: Kind, only4k: Boolean = false): Tmdb.Matcher? {
        val c = catalog ?: return null
        if (only4k) {
            val m4 = matchers4k?.takeIf { it.first === c } ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                Triple(c, Tmdb.Matcher(c.movies, only4k = true), Tmdb.Matcher(c.series, only4k = true))
            }.also { matchers4k = it }
            return if (kind == Kind.SERIES) m4.third else m4.second
        }
        val m = matchers?.takeIf { it.first === c } ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            Triple(c, Tmdb.Matcher(c.movies), Tmdb.Matcher(c.series))
        }.also { matchers = it }
        return if (kind == Kind.SERIES) m.third else m.second
    }

    /** TMDB-parametrar för vald tjänst, t.ex. "&watch_region=SE&with_watch_providers=8|1796". Null = tjänsten hittades inte. */
    private suspend fun serviceParams(s: se.soffan.tv.data.StreamingService): String? {
        val ids = providerIds ?: try {
            val all = Tmdb(tmdbKey).providers()
            se.soffan.tv.data.SERVICES.associate { svc ->
                svc.key to all.filter { svc.matchesProvider(it.second) }.joinToString("%7C") { it.first.toString() }
            }.filterValues { it.isNotEmpty() }.also { providerIds = it }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return null
        }
        val p = ids[s.key] ?: return null
        return "&watch_region=SE&with_watch_monetization_types=flatrate%7Cfree%7Cads&with_watch_providers=$p"
    }

    /**
     * En rad från TMDB /discover, matchad mot leverantören (cachas tills "Ladda om allt").
     * [params] är genre/sortering; vald tjänst (eller "allt i Sverige") läggs till automatiskt.
     * Blir raden tom följer en förklaring med, så att det syns varför.
     */
    suspend fun discoverRow(
        kind: Kind,
        params: String,
        service: se.soffan.tv.data.StreamingService?,
        only4k: Boolean = false,
        emit: (RowResult) -> Unit,
    ) {
        if (!discoverAvailable) return emit(RowResult(emptyList(), "Fyll i TMDB-nyckeln under Inställningar."))
        val cacheKey = "d|$kind|${service?.key}|$params|${if (only4k) "4k" else ""}"
        rowCache[cacheKey]?.let { return emit(RowResult(it)) }
        try {
            val serviceFilter = if (service != null) {
                serviceParams(service) ?: return emit(RowResult(emptyList(), "Hittade inte ${service.name} i TMDB:s lista över tjänster i Sverige."))
            } else {
                se.soffan.tv.data.DiscoverSort.SWEDEN
            }
            val m = matcher(kind, only4k) ?: return emit(RowResult(emptyList(), "Listan från leverantören är inte laddad än."))
            val tmdb = Tmdb(tmdbKey)
            val p = params + serviceFilter
            suspend fun matchAll(e: List<Tmdb.Entry>) =
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { m.match(e) }

            // 1) De två första sidorna – raden visas så fort de är klara …
            val first = tmdbGate.withPermit { tmdb.discover(kind, p, 1..2) }
            val firstItems = matchAll(first)
            if (firstItems.isNotEmpty()) emit(RowResult(firstItems))
            // 2) … sedan resten, som läggs till i samma ordning.
            val rest = runCatching { tmdbGate.withPermit { tmdb.discover(kind, p, 3..8) } }.getOrDefault(emptyList())
            val entries = (first + rest).distinctBy { it.id }
            if (entries.isEmpty()) return emit(RowResult(emptyList(), "TMDB hittade inga titlar här."))
            val items = if (rest.isEmpty()) firstItems else matchAll(entries)
            rowCache[cacheKey] = items
            emit(RowResult(items, if (items.isEmpty()) "Inget av de ${entries.size} tipsen från TMDB finns${if (only4k) " i 4K" else ""} hos din leverantör." else null))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Sparas inte – nästa gång raden visas försöker vi igen.
            emit(RowResult(emptyList(), "Kunde inte hämta från TMDB: ${e.message ?: e.javaClass.simpleName}"))
        }
    }

    /** "Eftersom du tittade på X": TMDB:s rekommendationer för en titel, matchade mot leverantören. */
    suspend fun becauseYouWatched(item: Item): RowResult {
        if (!discoverAvailable || item.kind == Kind.LIVE) return RowResult(emptyList())
        val cacheKey = "r|${item.key}"
        rowCache[cacheKey]?.let { return RowResult(it) }
        return try {
            val entries = tmdbGate.withPermit {
                val tmdb = Tmdb(tmdbKey)
                val id = item.tmdbId ?: tmdb.searchId(item.kind, item.title, item.year)
                if (id == null) emptyList() else tmdb.recommendations(item.kind, id)
            }
            val m = matcher(item.kind) ?: return RowResult(emptyList())
            val items = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { m.match(entries) }
                .filter { it.key != item.key }
            rowCache[cacheKey] = items
            RowResult(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            RowResult(emptyList())
        }
    }

    /** Bygger titelregistret och hämtar tjänstlistan i förväg, så att första raden kommer snabbare. */
    private var prewarmJob: kotlinx.coroutines.Job? = null

    // ---------- Sök ----------

    private var searchIdx: Pair<Catalog, List<SearchEntry>>? = null
    private val searchLock = kotlinx.coroutines.sync.Mutex()

    /** Alla titlar förberedda för sökning. Byggs i bakgrunden direkt när listan laddats. */
    suspend fun searchIndex(): List<SearchEntry> = searchLock.withLock {
        val c = catalog ?: return@withLock emptyList()
        searchIdx?.takeIf { it.first === c }?.let { return@withLock it.second }
        val list = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val out = ArrayList<SearchEntry>(c.movies.items.size + c.series.items.size + c.live.items.size)
            for (s in listOf(c.movies, c.series, c.live)) for (i in s.items) out += SearchEntry(i, searchText(i.title))
            out
        }
        searchIdx = c to list
        list
    }

    /** Söker bland titlarna. Alla ord måste finnas med, i valfri ordning. */
    suspend fun search(query: String, limit: Int = 150): List<Item> {
        val q = searchText(query)
        if (q.length < 2) return emptyList()
        val idx = searchIndex()
        val words = q.split(' ')
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val out = ArrayList<Item>()
            for ((n, e) in idx.withIndex()) {
                if (n % 4000 == 0) ensureActive()
                if (e.text.contains(q) || (words.size > 1 && words.all { e.text.contains(it) })) {
                    out += e.item
                    if (out.size >= limit) break
                }
            }
            out
        }
    }

    private fun prewarm() {
        viewModelScope.launch { runCatching { searchIndex() } }
        if (!discoverAvailable) return
        prewarmJob?.cancel()
        prewarmJob = viewModelScope.launch {
            runCatching {
                matcher(Kind.MOVIE)
                matcher(Kind.SERIES)
                service?.let { serviceParams(it) }
            }
            // Förladda de översta raderna för varje tjänst i lugn takt (en i taget),
            // så att det går snabbt att byta till t.ex. Netflix.
            kotlinx.coroutines.delay(4000)
            val sorts = se.soffan.tv.data.DiscoverSort
            for (svc in listOfNotNull(service) + se.soffan.tv.data.SERVICES) {
                for ((kind, params) in listOf(
                    Kind.MOVIE to sorts.popular(),
                    Kind.SERIES to sorts.popular(),
                    Kind.MOVIE to sorts.newest(Kind.MOVIE),
                    Kind.SERIES to sorts.newest(Kind.SERIES),
                )) {
                    runCatching { discoverRow(kind, params, svc) {} }
                }
            }
        }
    }

    /** Glömmer allt sparat och laddar om kanaler, filmer, serier, tablå och topplistor från början. */
    fun reloadAll() {
        CatalogCache.clear(getApplication())
        detailsCache.clear()
        seriesCache.clear()
        epgCache.clear()
        archiveCache.clear()
        trailerCache.clear()
        matchCache.clear()
        rowCache.clear()
        se.soffan.tv.data.TmdbCache.clear()
        providerIds = null
        matchers = null
        matchers4k = null
        pendingFocus = FIRST
        lastHomeFocus = null
        load()
    }

    fun showSetup() {
        loadJob?.cancel()
        state = LoadState.Setup
    }

    fun saveConfig(cfg: Config) {
        store.config = cfg
        config = cfg
        pendingFocus = FIRST
        lastHomeFocus = null
        load()
    }

    private fun friendly(e: Exception): String = when (e) {
        is UnknownHostException -> "Hittar inte servern. Kontrollera adressen och TV:ns internetanslutning."
        is SocketTimeoutException -> "Servern svarar inte (tidsgränsen överskreds). Försök igen."
        is IllegalArgumentException -> "Ogiltig adress. Den ska börja med http:// eller https://"
        is JSONException -> "Oväntat svar från servern."
        is javax.net.ssl.SSLException ->
            "Säker anslutning (https) misslyckades. Prova att skriva adressen med http:// i stället för https://."
        else -> e.message ?: e.javaClass.simpleName
    }

    // ---------- Min lista ----------

    fun isFavorite(key: String) = key in favorites

    fun toggleFavorite(key: String) {
        if (!favorites.remove(key)) favorites.add(0, key)
        store.saveFavorites(favorites.toList())
    }

    // ---------- Detaljer (cachas) ----------

    fun cachedDetails(item: Item?): Details? = item?.let { detailsCache[it.key] }

    suspend fun details(item: Item): Details? {
        if (item.kind != Kind.MOVIE) return null
        if (detailsCache.containsKey(item.key)) return detailsCache[item.key]
        val d = try {
            source?.movieDetails(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        detailsCache[item.key] = d
        return d
    }

    suspend fun seriesInfo(item: Item): SeriesInfo? {
        seriesCache[item.key]?.let { return it }
        val loaded: SeriesInfo? = try {
            source?.seriesInfo(item)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        val info = loaded ?: return null
        seriesCache[item.key] = info
        return info
    }

    // ---------- Uppspelning ----------

    fun historyFor(key: String): HistoryEntry? = history.firstOrNull { it.key == key }

    fun movieRequest(item: Item, fromStart: Boolean = false): PlayRequest {
        val resume = if (fromStart) 0L else historyFor(item.key)?.takeIf { it.episode == null }?.position ?: 0L
        return PlayRequest(item, item.url.orEmpty(), item.title, startMs = resume)
    }

    fun episodeRequest(series: Item, ep: Episode, all: List<Episode>, startMs: Long = 0): PlayRequest {
        val idx = all.indexOfFirst { it.id == ep.id }
        return PlayRequest(
            item = series,
            url = ep.url,
            title = series.title,
            subtitle = "${ep.label} · ${ep.title}",
            episode = ep,
            startMs = startMs,
            nextEpisodes = if (idx >= 0) all.drop(idx + 1) else emptyList(),
        )
    }

    fun liveRequest(item: Item, channels: List<Item>): PlayRequest =
        PlayRequest(item, item.url.orEmpty(), item.title, channels = channels.ifEmpty { listOf(item) })

    fun resume(entry: HistoryEntry, onReady: (PlayRequest) -> Unit) {
        val ep = entry.episode
        if (ep == null) {
            val item = catalog?.find(entry.key) ?: entry.item
            onReady(PlayRequest(item, item.url ?: entry.item.url.orEmpty(), item.title, startMs = entry.position))
            return
        }
        viewModelScope.launch {
            val eps = seriesInfo(entry.item)?.episodes?.takeIf { it.isNotEmpty() } ?: listOf(ep)
            val match = eps.firstOrNull { it.id == ep.id } ?: ep
            onReady(episodeRequest(entry.item, match, eps, entry.position))
        }
    }

    fun recordProgress(req: PlayRequest, position: Long, duration: Long) {
        if (req.item.kind == Kind.LIVE) return
        if (duration <= 0 || position < 15_000) return
        val now = System.currentTimeMillis()
        val finished = position > duration * 0.92
        history.removeAll { it.key == req.item.key }
        if (finished) {
            // Färdigsett avsnitt → nästa avsnitt hamnar i "Fortsätt titta".
            val next = req.nextEpisodes.firstOrNull()
            if (req.episode != null && next != null) history.add(0, HistoryEntry(req.item, next, 0, 0, now))
        } else {
            history.add(0, HistoryEntry(req.item, req.episode, position, duration, now))
        }
        while (history.size > 40) history.removeAt(history.lastIndex)
        store.saveHistory(history.toList())
    }

    fun removeFromHistory(key: String) {
        history.removeAll { it.key == key }
        store.saveHistory(history.toList())
    }

    fun addRecentLive(key: String) {
        recentLive.remove(key)
        recentLive.add(0, key)
        while (recentLive.size > 20) recentLive.removeAt(recentLive.lastIndex)
        store.saveRecentLive(recentLive.toList())
    }

    companion object {
        const val FIRST = "__first__"
    }
}

/** Resultatet för en upptäck-rad: titlarna, och en förklaring om raden blev tom. */
data class RowResult(val items: List<Item>, val note: String? = null)

/** En titel förberedd för sökning: gemener, bara bokstäver/siffror och enkla mellanslag. */
class SearchEntry(val item: Item, val text: String)

/** "NF - The.Housemaid (2025) [PRE]" → "nf the housemaid 2025 pre". Snabb – ingen regex. */
fun searchText(s: String): String {
    val sb = StringBuilder(s.length)
    var space = true
    for (ch in s) {
        if (ch.isLetterOrDigit()) {
            sb.append(ch.lowercaseChar()); space = false
        } else if (!space) {
            sb.append(' '); space = true
        }
    }
    if (sb.isNotEmpty() && sb[sb.length - 1] == ' ') sb.setLength(sb.length - 1)
    return sb.toString()
}
