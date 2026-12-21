package se.soffan.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import kotlinx.coroutines.ensureActive
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import se.soffan.tv.AppViewModel
import se.soffan.tv.Nav
import se.soffan.tv.data.Catalog
import se.soffan.tv.data.Details
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.Section
import se.soffan.tv.data.Trending
import se.soffan.tv.data.normalizeTitle
import se.soffan.tv.data.DiscoverSort
import se.soffan.tv.data.GENRES
import se.soffan.tv.data.Genre
import se.soffan.tv.data.SERVICES
import se.soffan.tv.data.StreamingService
import java.util.Locale

private const val ROW_LIMIT = 30
private const val TAB_SEARCH = 5
private const val TAB_LIVE = 3
private val TABS = listOf("Hem", "Filmer", "Serier", "Live-TV", "Min lista", "Sök")

enum class RowStyle { POSTER, WIDE }

sealed interface RowSpec { val id: String }

data class HomeRow(
    override val id: String,
    val title: String,
    val items: List<Item>,
    val style: RowStyle,
    val strict: Boolean = true,
) : RowSpec

/** En rad som hämtas när den syns (från TMDB), t.ex. "Populärt på Netflix" eller en genre. */
class LazyRowSpec(
    override val id: String,
    val title: String,
    val style: RowStyle = RowStyle.POSTER,
    /** Hämtar raden; [emit] kan anropas flera gånger (först några titlar, sedan alla). */
    val load: suspend (emit: (se.soffan.tv.RowResult) -> Unit) -> Unit,
) : RowSpec

val PosterW = 124.dp
val PosterH = 186.dp
val WideW = 220.dp
val WideH = 124.dp

@Composable
fun HomeScreen(vm: AppViewModel, catalog: Catalog, nav: Nav) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val hero = remember { mutableStateOf<Item?>(null) }
    val heroDetails = remember { mutableStateOf<Details?>(null) }
    BackHandler(enabled = tab != 0) { tab = 0 }
    LaunchedEffect(Unit) {
        // Om kortet som skulle få fokus inte längre finns, glöm det.
        delay(2000)
        if (vm.pendingFocus != AppViewModel.FIRST) vm.pendingFocus = null
    }

    var genreKey by rememberSaveable { mutableStateOf<String?>(null) }
    var uhd by rememberSaveable { mutableStateOf(false) } // bara 4K (Filmer/Serier)
    var showServices by remember { mutableStateOf(false) }
    val genre = GENRES.firstOrNull { it.key == genreKey }

    val favKeys = vm.favorites.toList()
    val recentKeys = vm.recentLive.toList()
    val trending = vm.trending
    val svc = vm.service
    val discover = vm.discoverAvailable
    // De två senaste filmerna/serierna du tittat på – för "Eftersom du tittade på …"
    val watched = vm.history.map { it.item }.filter { it.kind != Kind.LIVE }.distinctBy { it.key }.take(2)
    val rows = remember(tab, catalog, favKeys, recentKeys, trending, svc, genre, discover, watched, uhd) {
        buildRows(vm, tab, catalog, favKeys, recentKeys, trending, svc, genre, discover, watched, uhd)
    }
    val fallback = rows.filterIsInstance<HomeRow>().firstOrNull()?.items?.firstOrNull()

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (tab != TAB_SEARCH && tab != TAB_LIVE) {
            HeroLoader(vm, hero, fallback, heroDetails)
            HeroBackdrop(hero, fallback, heroDetails)
        }
        Column(Modifier.fillMaxSize()) {
            TopBar(
                tab,
                onSelect = { tab = it; hero.value = null; genreKey = null },
                onSettings = nav::settings,
                serviceLabel = if (discover) (svc?.name ?: "Alla tjänster") else null,
                onService = { showServices = true },
            )
            if (vm.refreshing && tab == 0) {
                Text("Uppdaterar listan i bakgrunden…", color = TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp))
            }
            vm.trendingError?.let {
                if (tab == 0) Text("TMDB: $it", color = Accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 48.dp))
            }
            if (tab == TAB_SEARCH) {
                SearchContent(vm, catalog, nav)
            } else if (tab == TAB_LIVE) {
                LiveGuide(vm, catalog, nav)
            } else {
                HeroInfo(catalog, hero, fallback, heroDetails)
                key(tab) {
                    if (rows.isEmpty() && !(tab == 0 && vm.history.isNotEmpty()) && tab != 1 && tab != 2) {
                        EmptyMessage(tab)
                    } else {
                        RowsList(
                            vm, nav, rows,
                            showContinue = tab == 0,
                            onFocus = { hero.value = it },
                            header = if (tab == 1 || tab == 2) {
                                {
                                    val k = if (tab == 2) Kind.SERIES else Kind.MOVIE
                                    GenreChips(
                                        kind = k,
                                        selected = genreKey,
                                        onSelect = { genreKey = it },
                                        uhdAvailable = catalog.section(k).uhd.isNotEmpty(),
                                        uhd = uhd,
                                        onToggleUhd = { uhd = !uhd },
                                    )
                                }
                            } else null,
                        )
                    }
                }
            }
        }
        if (showServices) {
            ServicePicker(
                current = svc,
                onPick = { picked ->
                    vm.selectService(picked)
                    showServices = false
                    hero.value = null
                },
                onDismiss = { showServices = false },
            )
        }
    }
}

// ---------------------------------------------------------------- rader

private fun buildRows(
    vm: AppViewModel,
    tab: Int,
    c: Catalog,
    favKeys: List<String>,
    recentKeys: List<String>,
    t: Trending?,
    svc: StreamingService?,
    genre: Genre?,
    discover: Boolean,
    watched: List<Item>,
    uhd: Boolean = false,
): List<RowSpec> {
    val rows = ArrayList<RowSpec>()
    fun lazy(id: String, title: String, kind: Kind, params: String, service: StreamingService? = svc, only4k: Boolean = false) {
        // Tjänsten (och 4K) ingår i id:t, annars skulle raden behålla förra valets titlar.
        rows += LazyRowSpec("$id@${service?.key}${if (only4k) "|4k" else ""}", title) { emit ->
            vm.discoverRow(kind, params, service, only4k = only4k, emit = emit)
        }
    }
    fun kindName(kind: Kind) = if (kind == Kind.SERIES) "serier" else "filmer"
    // Filmer/serier vars bild inte gick att ladda tas bort (gäller från nästa gång raderna byggs).
    fun hasImage(i: Item) = i.kind == Kind.LIVE || i.poster !in BrokenImages
    fun add(id: String, title: String, items: List<Item>, style: RowStyle = RowStyle.POSTER, onlyComplete: Boolean = true) {
        val shown = if (onlyComplete) items.filter(::hasImage) else items
        if (shown.isNotEmpty()) rows += HomeRow(id, title, shown, style, strict = onlyComplete)
    }

    /** Filmer- och Serier-flikarna: vald kategori, tjänst och/eller bara 4K. */
    fun discoverRows(kind: Kind, section: Section, prefix: String): Boolean {
        val on = svc?.let { " på ${it.name}" }.orEmpty() + if (uhd) " i 4K" else ""
        val start = rows.size
        if (genre != null) {
            val g = genre.params(kind) ?: return true
            if (discover) {
                lazy("g-pop-${genre.key}", "Populärt: ${genre.name}$on", kind, g + DiscoverSort.popular(), only4k = uhd)
                lazy("g-top-${genre.key}", "Bäst betyg: ${genre.name}$on", kind, g + DiscoverSort.topRated(kind), only4k = uhd)
                lazy("g-new-${genre.key}", "Nytt: ${genre.name}$on", kind, g + DiscoverSort.newest(kind), only4k = uhd)
            }
            // Leverantörens egna kategorier med samma genre (t.ex. "SE| Komedi")
            if (svc == null) {
                section.categories.filter { genre.matchesCategory(it.name) }.forEach { cat ->
                    val items = section.completeByCategory[cat.id].orEmpty().filter { !uhd || section.is4k(it) }
                    if (items.isNotEmpty()) rows += HomeRow("$prefix-${cat.id}", cat.name, items, RowStyle.POSTER)
                }
            }
        } else if (svc != null && discover) {
            lazy("s-pop", "Populära ${kindName(kind)}$on", kind, DiscoverSort.popular(), only4k = uhd)
            lazy("s-new", "Nytt$on", kind, DiscoverSort.newest(kind), only4k = uhd)
            lazy("s-top", "Bäst betyg$on", kind, DiscoverSort.topRated(kind), only4k = uhd)
            GENRES.filter { it.supports(kind) }.forEach { g ->
                lazy("s-g-${g.key}", "${g.name}$on", kind, g.params(kind)!! + DiscoverSort.popular(), only4k = uhd)
            }
        } else if (uhd) {
            // Bara 4K, ingen kategori eller tjänst vald
            if (discover) lazy("4k-tmdb", "Populärt på streaming i Sverige – i 4K", kind, DiscoverSort.popular(), only4k = true)
            add("4k-new", "Nytt i 4K", section.uhdNewest)
            add("4k-pop", "Populärt i 4K", section.uhdPopular)
            add("4k-top", "Bäst betyg i 4K", section.uhdTopRated)
            section.categories.filter(section::is4kCategory).forEach { cat ->
                add("$prefix-4k-${cat.id}", cat.name, section.completeByCategory[cat.id].orEmpty())
            }
        } else {
            return false
        }
        if (uhd && rows.size == start) {
            rows += LazyRowSpec("4k-none", "4K") { emit ->
                emit(se.soffan.tv.RowResult(emptyList(), "Hittade inga titlar i 4K här hos din leverantör."))
            }
        }
        return true
    }

    fun becauseRows() {
        if (!discover) return
        watched.forEach { w ->
            rows += LazyRowSpec("because-${w.key}", "Eftersom du tittade på ${w.title}") { emit -> emit(vm.becauseYouWatched(w)) }
        }
    }
    fun categoryRows(section: Section, prefix: String, limit: Int, style: RowStyle) {
        var n = 0
        val seen = HashSet<String>()
        for (cat in section.categories) {
            if (n >= limit) break
            if (!seen.add(cat.id)) continue
            val items = section.completeByCategory[cat.id].orEmpty().filter(::hasImage)
            if (items.isEmpty()) continue
            add("$prefix-${cat.id}", cat.name, items, style)
            n++
        }
    }
    val favs = favKeys.mapNotNull { c.find(it) }
    val recent = recentKeys.mapNotNull { c.find(it) }

    when (tab) {
        0 -> {
            add("fav", "Min lista", favs.filter { it.kind != Kind.LIVE }, onlyComplete = false)
            becauseRows()
            if (svc != null && discover) {
                val on = " på ${svc.name}"
                lazy("h-pop-m", "Populära filmer$on", Kind.MOVIE, DiscoverSort.popular())
                lazy("h-pop-s", "Populära serier$on", Kind.SERIES, DiscoverSort.popular())
                lazy("h-new-m", "Nya filmer$on", Kind.MOVIE, DiscoverSort.newest(Kind.MOVIE))
                lazy("h-new-s", "Nya serier$on", Kind.SERIES, DiscoverSort.newest(Kind.SERIES))
                lazy("h-top-m", "Bäst betyg$on", Kind.MOVIE, DiscoverSort.topRated(Kind.MOVIE))
                GENRES.filter { it.supports(Kind.MOVIE) }.take(6).forEach { g ->
                    lazy("h-g-${g.key}", "${g.name}$on", Kind.MOVIE, g.params(Kind.MOVIE)!! + DiscoverSort.popular())
                }
            } else if (t != null && !t.isEmpty) {
                // Riktiga topplistor från TMDB
                add("tmdb-movies", "Populära filmer just nu", t.moviesTrending)
                add("tmdb-series", "Populära serier just nu", t.seriesTrending)
                add("tmdb-se", "Populärt i Sverige", t.moviesPopularSweden)
                add("new-movies", "Nya filmer", c.movies.newest)
                add("new-series", "Nya serier", c.series.newest)
            } else {
                add("new-movies", "Nya filmer", c.movies.newest)
                add("pop-movies", "Populära filmer", c.movies.popular)
                add("new-series", "Nya serier", c.series.newest)
                add("pop-series", "Populära serier", c.series.popular)
            }
            add("recent-live", "Senast sedda kanaler", recent, RowStyle.WIDE)
            categoryRows(c.movies, "mc", 6, RowStyle.POSTER)
            categoryRows(c.series, "sc", 4, RowStyle.POSTER)
            categoryRows(c.live, "lc", 3, RowStyle.WIDE)
        }
        1 -> if (!discoverRows(Kind.MOVIE, c.movies, "mc")) {
            if (t != null && t.moviesTrending.isNotEmpty()) {
                add("tmdb-trend", "Populärt på streaming i Sverige", t.moviesTrending)
                add("tmdb-se", "Populärt i Sverige", t.moviesPopularSweden)
            } else {
                add("pop", "Populärt just nu", c.movies.popular)
            }
            add("new", "Nytt", c.movies.newest)
            add("top", "Högst betyg", c.movies.topRated)
            categoryRows(c.movies, "mc", Int.MAX_VALUE, RowStyle.POSTER)
        }
        2 -> if (!discoverRows(Kind.SERIES, c.series, "sc")) {
            if (t != null && t.seriesTrending.isNotEmpty()) {
                add("tmdb-trend", "Populärt på streaming i Sverige", t.seriesTrending)
                add("tmdb-pop", "Populära serier", t.seriesPopular)
            } else {
                add("pop", "Populärt just nu", c.series.popular)
            }
            add("new", "Nya avsnitt och serier", c.series.newest)
            add("top", "Högst betyg", c.series.topRated)
            categoryRows(c.series, "sc", Int.MAX_VALUE, RowStyle.POSTER)
        }
        3 -> {
            add("recent", "Senast sedda", recent, RowStyle.WIDE)
            add("fav", "Favoritkanaler", favs.filter { it.kind == Kind.LIVE }, RowStyle.WIDE)
            categoryRows(c.live, "lc", Int.MAX_VALUE, RowStyle.WIDE)
        }
        4 -> {
            add("fav-movies", "Filmer", favs.filter { it.kind == Kind.MOVIE }, onlyComplete = false)
            add("fav-series", "Serier", favs.filter { it.kind == Kind.SERIES }, onlyComplete = false)
            add("fav-live", "Kanaler", favs.filter { it.kind == Kind.LIVE }, RowStyle.WIDE, onlyComplete = false)
        }
    }
    return rows
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RowsList(
    vm: AppViewModel,
    nav: Nav,
    rows: List<RowSpec>,
    showContinue: Boolean,
    onFocus: (Item) -> Unit,
    header: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    val columnSpec = remember(density) { PivotSpec(with(density) { 40.dp.toPx() }) }
    val rowSpec = remember(density) { PivotSpec(with(density) { 48.dp.toPx() }) }

    CompositionLocalProvider(LocalBringIntoViewSpec provides columnSpec) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 260.dp),
        ) {
            if (header != null) {
                item(key = "header") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) { header() }
                }
            }
            val teams = vm.config?.teamList.orEmpty()
            if (showContinue && teams.isNotEmpty()) {
                item(key = "teams") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                        TeamsRow(vm, nav, teams)
                    }
                }
            }
            if (showContinue && vm.history.isNotEmpty()) {
                item(key = "continue") {
                    CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                        ContinueRow(vm, nav, onFocus)
                    }
                }
            }
            items(rows, key = { it.id }) { row ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides rowSpec) {
                    when (row) {
                        is HomeRow -> MediaRow(vm, nav, row, onFocus)
                        is LazyRowSpec -> LazyMediaRow(vm, nav, row, onFocus)
                    }
                }
            }
        }
    }
}

@Composable
private fun RowTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 48.dp, top = 6.dp),
    )
}

/** Ger ett kort fokus när man kommer tillbaka till startsidan (eller vid start). */
@Composable
private fun rememberRestoreFocus(vm: AppViewModel, focusId: String): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        val pending = vm.pendingFocus
        if (pending != null && (pending == focusId || pending == AppViewModel.FIRST)) {
            vm.pendingFocus = null
            delay(30)
            runCatching { fr.requestFocus() }
        }
    }
    return fr
}

@Composable
private fun MediaRow(vm: AppViewModel, nav: Nav, row: HomeRow, onFocus: (Item) -> Unit) {
    val wide = row.style == RowStyle.WIDE
    val w: Dp = if (wide) WideW else PosterW
    val h: Dp = if (wide) WideH else PosterH
    // Filmer/serier vars bild inte går att ladda försvinner direkt.
    fun ok(i: Item) = !row.strict || i.kind == Kind.LIVE || i.poster !in BrokenImages
    val visible = row.items.asSequence().filter(::ok).take(ROW_LIMIT).toList()
    if (visible.isEmpty()) return
    PreloadImages(visible, w, h)
    Column(Modifier.fillMaxWidth()) {
        RowTitle(row.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            itemsIndexed(visible, key = { _, it -> it.key }) { _, item ->
                val focusId = "${row.id}|${item.key}"
                val fr = rememberRestoreFocus(vm, focusId)
                MediaCard(
                    title = item.title,
                    image = item.poster,
                    width = w,
                    height = h,
                    fit = wide,
                    caption = if (wide) item.title else null,
                    onClick = { nav.open(item, if (item.kind == Kind.LIVE) row.items else emptyList()) },
                    onFocused = {
                        vm.lastHomeFocus = focusId
                        onFocus(item)
                    },
                    modifier = Modifier.focusRequester(fr),
                )
            }
            if (row.items.size > ROW_LIMIT) {
                item(key = "see-all") {
                    SeeAllCard(row.items.size, w, h, onClick = { nav.grid(row.title, row.items.filter(::ok)) })
                }
            }
        }
    }
}

@Composable
private fun TeamsRow(vm: AppViewModel, nav: Nav, teams: List<String>) {
    Column(Modifier.fillMaxWidth()) {
        RowTitle("Mina lag")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(teams, key = { it }) { team ->
                val focusId = "teams|$team"
                val fr = rememberRestoreFocus(vm, focusId)
                TeamCard(
                    team = team,
                    width = WideW,
                    height = WideH,
                    onClick = {
                        vm.lastHomeFocus = focusId
                        nav.match(team)
                    },
                    modifier = Modifier.focusRequester(fr),
                )
            }
        }
    }
}

@Composable
private fun ContinueRow(vm: AppViewModel, nav: Nav, onFocus: (Item) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        RowTitle("Fortsätt titta")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(vm.history.toList(), key = { it.key }) { entry ->
                val focusId = "continue|${entry.key}"
                val fr = rememberRestoreFocus(vm, focusId)
                val ep = entry.episode
                MediaCard(
                    title = entry.item.title,
                    image = entry.item.backdrop ?: ep?.image ?: entry.item.poster,
                    width = WideW,
                    height = WideH,
                    caption = if (ep != null) {
                        (if (entry.position == 0L) "Nästa: " else "") + "${entry.item.title} · ${ep.label}"
                    } else entry.item.title,
                    progress = entry.progress,
                    onClick = { nav.resume(entry) },
                    onFocused = {
                        vm.lastHomeFocus = focusId
                        onFocus(entry.item)
                    },
                    modifier = Modifier.focusRequester(fr),
                )
            }
        }
    }
}

@Composable
private fun EmptyMessage(tab: Int) {
    val text = when (tab) {
        4 -> "Din lista är tom. Öppna en film, serie eller kanal och välj \"＋ Min lista\"."
        else -> "Här finns inget innehåll ännu. Kontrollera kategorifiltret under Inställningar."
    }
    Box(Modifier.fillMaxSize().padding(48.dp), contentAlignment = Alignment.TopStart) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = TextDim)
    }
}

// ---------------------------------------------------------------- topp & hero

@Composable
private fun TopBar(
    tab: Int,
    onSelect: (Int) -> Unit,
    onSettings: () -> Unit,
    serviceLabel: String? = null,
    onService: () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 48.dp, end = 48.dp, top = 22.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            se.soffan.tv.BuildConfig.APP_NAME,
            color = Accent,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Black,
            modifier = Modifier.padding(end = 20.dp),
        )
        TABS.forEachIndexed { i, label ->
            Chip(label, selected = i == tab, onClick = { onSelect(i) })
        }
        Spacer(Modifier.weight(1f))
        if (serviceLabel != null) {
            Chip("▾ $serviceLabel", selected = serviceLabel != "Alla tjänster", onClick = onService)
        }
        IconChip(se.soffan.tv.R.drawable.ic_settings, "Inställningar", onClick = onSettings)
    }
}

/** Hämtar beskrivning och bakgrundsbild för filmen som har fokus (med liten fördröjning). */
@Composable
private fun HeroLoader(vm: AppViewModel, hero: State<Item?>, fallback: Item?, details: MutableState<Details?>) {
    val item = hero.value ?: fallback
    LaunchedEffect(item?.key) {
        details.value = vm.cachedDetails(item)
        if (item != null && item.kind == Kind.MOVIE && details.value == null) {
            delay(450)
            details.value = vm.details(item)
        }
    }
}

@Composable
private fun HeroBackdrop(hero: State<Item?>, fallback: Item?, details: State<Details?>) {
    val item = hero.value ?: fallback
    val url = when {
        item == null || item.kind == Kind.LIVE -> null
        else -> item.backdrop ?: details.value?.backdrop ?: item.poster
    }
    Crossfade(targetState = url, animationSpec = tween(450), label = "hero") { u ->
        if (u != null) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .fillMaxWidth(0.66f)
                        .fillMaxHeight(0.72f),
                ) {
                    coil.compose.AsyncImage(
                        model = u,
                        contentDescription = null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.horizontalGradient(
                                    0f to Color.Black,
                                    0.35f to Color.Black.copy(alpha = 0.55f),
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.45f to Color.Transparent,
                                    1f to Color.Black,
                                ),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroInfo(catalog: Catalog, hero: State<Item?>, fallback: Item?, details: State<Details?>) {
    val item = hero.value ?: fallback
    Column(
        Modifier
            .padding(start = 48.dp, top = 10.dp)
            .fillMaxWidth(0.5f)
            .height(176.dp),
    ) {
        if (item != null) {
            Text(
                item.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Text(metaLine(item, details.value, catalog), style = MaterialTheme.typography.bodyMedium, color = TextDim, maxLines = 1)
            Spacer(Modifier.height(8.dp))
            val plot = item.plot ?: details.value?.plot
            if (!plot.isNullOrBlank()) {
                Text(plot, style = MaterialTheme.typography.bodyMedium, color = TextSoft, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

fun metaLine(item: Item, details: Details?, catalog: Catalog): String {
    val parts = ArrayList<String>()
    parts += when (item.kind) {
        Kind.LIVE -> "Live-TV"
        Kind.MOVIE -> "Film"
        Kind.SERIES -> "Serie"
    }
    (item.year ?: details?.year)?.let { parts += it }
    if (item.rating > 0) parts += "★ " + String.format(Locale.getDefault(), "%.1f", item.rating)
    details?.duration?.let { parts += it }
    val genre = details?.genre ?: catalog.section(item.kind).categoryNames[item.categoryId]
    genre?.let { parts += it }
    return parts.joinToString("  ·  ")
}

// ---------------------------------------------------------------- sök

private class SearchEntry(val item: Item, val lower: String, val normalized: String)

@Composable
private fun SearchContent(vm: AppViewModel, catalog: Catalog, nav: Nav) {
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    val fieldFr = remember { FocusRequester() }

    // Sökregister: titlarna förberedda en gång (gemener + "normaliserade"), så att varje
    // sökning bara behöver jämföra text – annars blir det sekunder per bokstav på en TV.
    val index by produceState<List<SearchEntry>?>(null, catalog) {
        value = withContext(Dispatchers.Default) {
            sequenceOf(catalog.movies.items, catalog.series.items, catalog.live.items)
                .flatMap { it.asSequence() }
                .map { SearchEntry(it, it.title.lowercase(), normalizeTitle(it.title)) }
                .toList()
        }
    }

    LaunchedEffect(Unit) { runCatching { fieldFr.requestFocus() } }
    LaunchedEffect(query, index) {
        val q = query.trim().lowercase()
        if (q.length < 2) {
            results = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(250) // vänta tills man slutat skriva en stund
        val idx = index ?: return@LaunchedEffect // registret byggs fortfarande – körs igen när det är klart
        val found = withContext(Dispatchers.Default) {
            // Förlåtande sökning: "the housemaid" hittar även "NF - The.Housemaid (2025) [4K]".
            // Alla sökord måste finnas med, i valfri ordning.
            val words = normalizeTitle(q).split(' ').filter { it.isNotBlank() }.ifEmpty { listOf(q) }
            val out = ArrayList<Item>()
            for ((i, e) in idx.withIndex()) {
                if (i % 2000 == 0) ensureActive() // avbryt direkt om man skrivit en ny bokstav
                if (e.lower.contains(q) || words.all { w -> e.normalized.contains(w) }) {
                    out += e.item
                    if (out.size >= 150) break
                }
            }
            out
        }
        results = found
        searching = false
    }

    Column(Modifier.fillMaxSize().padding(top = 12.dp)) {
        TvTextField(
            value = query,
            onValueChange = { query = it },
            label = "",
            placeholder = "Sök filmer, serier och kanaler…",
            imeAction = ImeAction.Search,
            startEditing = true,
            modifier = Modifier
                .padding(horizontal = 48.dp)
                .width(560.dp)
                .focusRequester(fieldFr),
        )
        if (query.trim().length >= 2) {
            when {
                searching -> Text("Söker …", color = TextDim, modifier = Modifier.padding(horizontal = 48.dp, vertical = 12.dp))
                results.isEmpty() -> Text("Inga träffar.", color = TextDim, modifier = Modifier.padding(48.dp))
            }
        }
        ItemGrid(results, nav, Modifier.fillMaxSize())
    }
}

/** Rutnät med kort – används av sök och "Visa alla". */
@Composable
fun ItemGrid(all: List<Item>, nav: Nav, modifier: Modifier = Modifier, firstFocus: FocusRequester? = null, hideBroken: Boolean = false) {
    val items = if (hideBroken) all.filter { it.kind == Kind.LIVE || it.poster !in BrokenImages } else all
    val allLive = items.isNotEmpty() && items.all { it.kind == Kind.LIVE }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (allLive) WideW + 8.dp else PosterW + 8.dp),
        modifier = modifier,
        contentPadding = PaddingValues(start = 48.dp, end = 48.dp, top = 20.dp, bottom = 48.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(items.size, key = { items[it].key }) { i ->
            val item = items[i]
            val live = item.kind == Kind.LIVE
            MediaCard(
                title = item.title,
                image = item.poster,
                width = if (allLive) WideW else PosterW,
                height = if (allLive) WideH else PosterH,
                fit = live,
                caption = if (live) item.title else null,
                onClick = { nav.open(item, if (live) items.filter { it.kind == Kind.LIVE } else emptyList()) },
                modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier,
            )
        }
    }
}

// ---------------------------------------------------------------- upptäck

/** En rad som hämtas från TMDB när den syns. Visar grå platshållare medan den laddar, döljs om den blir tom. */
@Composable
private fun LazyMediaRow(vm: AppViewModel, nav: Nav, spec: LazyRowSpec, onFocus: (Item) -> Unit) {
    var result by remember(spec.id) { mutableStateOf<se.soffan.tv.RowResult?>(null) }
    LaunchedEffect(spec.id) { spec.load { result = it } }
    val r = result
    when {
        r == null -> SkeletonRow(spec.title, spec.style)
        r.items.isNotEmpty() -> MediaRow(vm, nav, HomeRow(spec.id, spec.title, r.items, spec.style), onFocus)
        r.note != null -> Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
            RowTitle(spec.title)
            Text(
                r.note,
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(start = 48.dp, top = 4.dp),
            )
        }
        else -> Unit
    }
}

@Composable
private fun SkeletonRow(title: String, style: RowStyle) {
    val w = if (style == RowStyle.WIDE) WideW else PosterW
    val h = if (style == RowStyle.WIDE) WideH else PosterH
    Column(Modifier.fillMaxWidth()) {
        RowTitle(title)
        Row(
            Modifier.padding(horizontal = 48.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            repeat(7) {
                Box(
                    Modifier
                        .width(w)
                        .height(h)
                        .background(CardBg, androidx.compose.foundation.shape.RoundedCornerShape(8.dp)),
                )
            }
        }
    }
}

/** Kategorival överst i Filmer och Serier. */
@Composable
private fun GenreChips(
    kind: Kind,
    selected: String?,
    onSelect: (String?) -> Unit,
    uhdAvailable: Boolean = false,
    uhd: Boolean = false,
    onToggleUhd: () -> Unit = {},
) {
    Column(Modifier.fillMaxWidth()) {
        RowTitle("Kategorier")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 4K är ett eget filter som kan kombineras med en kategori
            if (uhdAvailable || uhd) {
                item(key = "4k") { Chip(if (uhd) "✓ Bara 4K" else "4K", selected = uhd, onClick = onToggleUhd) }
            }
            item(key = "all") { Chip("Alla", selected = selected == null, onClick = { onSelect(null) }) }
            items(GENRES.filter { it.supports(kind) }, key = { it.key }) { g ->
                Chip(g.name, selected = selected == g.key, onClick = { onSelect(g.key) })
            }
        }
    }
}

/** Välj streamingtjänst. */
@Composable
private fun ServicePicker(current: StreamingService?, onPick: (StreamingService?) -> Unit, onDismiss: () -> Unit) {
    BackHandler { onDismiss() }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { fr.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f)),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Välj streamingtjänst", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Visar vad som finns på tjänsten i Sverige – och som din leverantör har.",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                modifier = Modifier.padding(top = 6.dp, bottom = 20.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip(
                    "Alla tjänster",
                    selected = current == null,
                    onClick = { onPick(null) },
                    modifier = if (current == null) Modifier.focusRequester(fr) else Modifier,
                )
                SERVICES.forEach { s ->
                    Chip(
                        s.name,
                        selected = current?.key == s.key,
                        onClick = { onPick(s) },
                        modifier = if (current?.key == s.key) Modifier.focusRequester(fr) else Modifier,
                    )
                }
            }
            Text(
                "Uppgifter om streamingtjänster: JustWatch via TMDB.",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                modifier = Modifier.padding(top = 24.dp),
            )
        }
    }
}

/**
 * Laddar affischerna för hela raden i förväg (i kortens storlek), så att de redan finns
 * när man bläddrar åt höger i stället för att en färgad ruta syns först.
 */
@Composable
private fun PreloadImages(items: List<Item>, w: Dp, h: Dp) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val density = LocalDensity.current
    val urls = items.mapNotNull { it.poster?.takeIf { p -> p.isNotBlank() } }
    LaunchedEffect(urls) {
        val loader = coil.Coil.imageLoader(context)
        val wPx = with(density) { w.roundToPx() }
        val hPx = with(density) { h.roundToPx() }
        urls.forEach { url ->
            loader.enqueue(
                coil.request.ImageRequest.Builder(context)
                    .data(url)
                    .size(wPx, hPx)
                    .listener(onError = { _, result -> BrokenImages.report(url, result.throwable) })
                    .build(),
            )
        }
    }
}
