package se.soffan.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/** Topplistor från TMDB, matchade mot det som finns hos din leverantör. */
data class Trending(
    val moviesTrending: List<Item>,
    val moviesPopularSweden: List<Item>,
    val seriesTrending: List<Item>,
    val seriesPopular: List<Item>,
) {
    val isEmpty: Boolean
        get() = moviesTrending.isEmpty() && moviesPopularSweden.isEmpty() && seriesTrending.isEmpty() && seriesPopular.isEmpty()
}

/**
 * Hämtar från The Movie Database (themoviedb.org).
 * Fungerar både med en v3 "API-nyckel" och en v4 "API Read Access Token" (lång, börjar med eyJ).
 */
class Tmdb(key: String) {
    private val key = key.trim()
    private val bearer = this.key.startsWith("eyJ")

    internal data class Entry(val id: String, val titles: List<String>, val year: Int?)

    /** Hämtar [pages] sidor parallellt (i stället för en i taget) och slår ihop dem i TMDB:s ordning. */
    private suspend fun fetch(path: String, extra: String, pages: Int): List<Entry> = fetch(path, extra, 1..pages)

    private suspend fun fetch(path: String, extra: String, pages: IntRange): List<Entry> = coroutineScope {
        pages.map { p -> async(Dispatchers.IO) { runCatching { fetchPage(path, extra, p) } } }
            .map { it.await() }
            .also { all -> if (all.all { it.isFailure }) throw all.first().exceptionOrNull()!! }
            .flatMap { it.getOrNull().orEmpty() }
            .distinctBy { it.id }
    }

    // ---------- Upptäck: kategorier, streamingtjänster, rekommendationer ----------

    private fun type(kind: Kind) = if (kind == Kind.SERIES) "tv" else "movie"

    private fun getJson(path: String, query: String): JSONObject {
        val url = buildString {
            append("https://api.themoviedb.org/3/").append(path).append("?language=sv-SE").append(query)
            if (!bearer) append("&api_key=").append(key)
        }
        TmdbCache.get(url)?.let { cached -> runCatching { return JSONObject(cached) } }
        val headers = if (bearer) mapOf("Authorization" to "Bearer $key", "Accept" to "application/json") else emptyMap()
        val body = Http.getString(url, headers)
        val json = JSONObject(body)
        TmdbCache.put(url, body)
        return json
    }

    /** Som getJson, men väntar och försöker igen om TMDB säger "för många anrop" (429). */
    private fun getJsonPolitely(path: String, query: String): JSONObject {
        var attempt = 0
        while (true) {
            try {
                return getJson(path, query)
            } catch (e: IOException) {
                if (e.message?.contains("429") != true || attempt >= 2) throw e
                attempt++
                Thread.sleep(1500L * attempt)
            }
        }
    }

    /** Titlar via /discover, t.ex. en genre eller en streamingtjänst. Sidorna hämtas parallellt. */
    internal suspend fun discover(kind: Kind, params: String, pages: IntRange = 1..8): List<Entry> =
        fetch("discover/${type(kind)}", params, pages)

    private fun fetchPage(path: String, extra: String, page: Int): List<Entry> {
        val json = try {
            getJsonPolitely(path, "&page=$page$extra")
        } catch (e: IOException) {
            if (e.message?.contains("401") == true) throw IOException("TMDB-nyckeln godtogs inte. Kontrollera den under Inställningar.")
            throw e
        }
        val results = json.optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { i ->
            val r = results.optJSONObject(i) ?: return@mapNotNull null
            val id = r.opt("id")?.toString() ?: return@mapNotNull null
            val titles = listOfNotNull(r.str("title", "name"), r.str("original_title", "original_name")).distinct()
            Entry(id, titles, r.str("release_date", "first_air_date")?.take(4)?.toIntOrNull())
        }
    }

    /** "Om du gillade X" – TMDB:s rekommendationer för en titel. */
    internal suspend fun recommendations(kind: Kind, tmdbId: String): List<Entry> =
        withContext(Dispatchers.IO) { fetch("${type(kind)}/$tmdbId/recommendations", "", 2) }

    /** Letar upp TMDB-id för en titel som leverantören inte skickat id för. */
    suspend fun searchId(kind: Kind, title: String, year: String?): String? = withContext(Dispatchers.IO) {
        val clean = normalizeTitle(title).ifBlank { title }
        val yearParam = year?.toIntOrNull()?.let { if (kind == Kind.SERIES) "&first_air_date_year=$it" else "&year=$it" }.orEmpty()
        fetch("search/${type(kind)}", "&query=" + java.net.URLEncoder.encode(clean, "UTF-8") + yearParam, 1)
            .firstOrNull()?.id
    }

    /** Streamingtjänster i Sverige enligt TMDB/JustWatch: namn → id. */
    suspend fun providers(): List<Pair<Int, String>> = withContext(Dispatchers.IO) {
        val out = ArrayList<Pair<Int, String>>()
        for (t in listOf("movie", "tv")) {
            val arr = getJson("watch/providers/$t", "&watch_region=SE").optJSONArray("results") ?: continue
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out += o.optInt("provider_id") to o.optString("provider_name")
            }
        }
        out.distinctBy { it.first }
    }

    /** YouTube-id för trailern (svensk i första hand, annars engelsk). Blockerande – anropa från IO. */
    fun trailer(kind: Kind, tmdbId: String): String? {
        val type = if (kind == Kind.SERIES) "tv" else "movie"
        for (lang in listOf("sv-SE", "en-US")) {
            val url = buildString {
                append("https://api.themoviedb.org/3/").append(type).append('/').append(tmdbId).append("/videos?language=").append(lang)
                if (!bearer) append("&api_key=").append(key)
            }
            val headers = if (bearer) mapOf("Authorization" to "Bearer $key", "Accept" to "application/json") else emptyMap()
            val results = JSONObject(Http.getString(url, headers)).optJSONArray("results") ?: continue
            val videos = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
                .filter { it.optString("site").equals("YouTube", ignoreCase = true) }
            val best = videos.firstOrNull { it.optString("type") == "Trailer" && it.optBoolean("official") }
                ?: videos.firstOrNull { it.optString("type") == "Trailer" }
                ?: videos.firstOrNull { it.optString("type") == "Teaser" }
            youtubeId(best?.optString("key"))?.let { return it }
        }
        return null
    }

    /** Hämtar fyra listor och letar upp samma titlar hos leverantören (i TMDB:s ordning). */
    suspend fun load(catalog: Catalog): Trending = withContext(Dispatchers.IO) {
        coroutineScope {
            // Populärast bland det som finns på svenska strömningstjänster (Netflix, Max, Viaplay …)
            // – sådant som IPTV-leverantörer oftast har. 10 sidor à 20 = de 200 främsta.
            val streaming = "&watch_region=SE&with_watch_monetization_types=flatrate&sort_by=popularity.desc"
            val mt = async { fetch("discover/movie", streaming, 10) }
            val mp = async { fetch("movie/popular", "&region=SE", 10) }
            val st = async { fetch("discover/tv", streaming, 10) }
            val sp = async { fetch("tv/popular", "", 10) }
            val movies = Matcher(catalog.movies)
            val series = Matcher(catalog.series)
            Trending(
                moviesTrending = movies.match(mt.await()),
                moviesPopularSweden = movies.match(mp.await()),
                seriesTrending = series.match(st.await()),
                seriesPopular = series.match(sp.await()),
            )
        }
    }

    /** Matchar på TMDB-id om leverantören skickar det, annars på titel + årtal. */
    internal class Matcher(section: Section, only4k: Boolean = false) {
        // Alla titlar med bild (inte bara "kompletta") – trasiga bilder filtreras bort när raden visas.
        // Med only4k matchas bara 4K-versionerna.
        private val pool = section.items.filter { !it.poster.isNullOrBlank() && (!only4k || section.is4k(it)) }
        private val byTmdb: Map<String, Item> = HashMap<String, Item>().apply {
            for (i in pool) i.tmdbId?.let { putIfAbsent(it, i) }
        }
        private val byTitle: Map<String, List<Item>> = pool.groupBy { normalizeTitle(it.title) }

        fun match(entries: List<Entry>): List<Item> {
            val seen = HashSet<String>()
            val out = ArrayList<Item>()
            for (e in entries) {
                val hit = byTmdb[e.id]
                    ?: e.titles.firstNotNullOfOrNull { t -> pick(byTitle[normalizeTitle(t)], e.year) }
                    ?: e.titles.firstNotNullOfOrNull { t -> pick(startsWith(normalizeTitle(t)), e.year) }
                if (hit != null && seen.add(hit.key)) out += hit
            }
            return out
        }

        /** Leverantörens titel börjar med TMDB:s, t.ex. "dune part two multi" ↔ "dune part two". */
        private val titleKeys = byTitle.keys.sorted()

        /** Binärsökning i sorterade titlar – snabbt även med 50 000 filmer. */
        private fun startsWith(t: String): List<Item>? {
            if (t.length < 4) return null
            val prefix = "$t "
            var i = titleKeys.binarySearch(prefix).let { if (it < 0) -it - 1 else it }
            val out = ArrayList<Item>()
            while (i < titleKeys.size && titleKeys[i].startsWith(prefix)) {
                out += byTitle[titleKeys[i]].orEmpty()
                i++
            }
            return out.ifEmpty { null }
        }

        private fun pick(candidates: List<Item>?, year: Int?): Item? {
            if (candidates.isNullOrEmpty()) return null
            if (year == null) return candidates.first()
            // Samma titel kan finnas i flera versioner (t.ex. 1990 och 2017) – kräv rätt år om vi vet det.
            return candidates.firstOrNull { c ->
                val y = c.year?.toIntOrNull()
                y == null || kotlin.math.abs(y - year) <= 1
            }
        }
    }
}
