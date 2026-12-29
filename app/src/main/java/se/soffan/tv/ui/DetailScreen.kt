package se.soffan.tv.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import se.soffan.tv.AppViewModel
import se.soffan.tv.Nav
import se.soffan.tv.data.Catalog
import se.soffan.tv.data.Details
import se.soffan.tv.data.Episode
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.SeriesInfo

@Composable
fun DetailScreen(vm: AppViewModel, item: Item, catalog: Catalog, nav: Nav) {
    val details by produceState(vm.cachedDetails(item), item.key) {
        if (item.kind == Kind.MOVIE) value = vm.details(item)
    }
    val series by produceState<SeriesInfo?>(null, item.key) {
        if (item.kind == Kind.SERIES) value = vm.seriesInfo(item)
    }
    val info: Details? = details ?: series?.details
    val trailer by produceState<String?>(null, item.key, info) { value = vm.trailer(item, info) }
    val hist = vm.historyFor(item.key)
    val playFr = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50)
        runCatching { playFr.requestFocus() }
    }

    val backdrop = item.backdrop ?: info?.backdrop ?: item.poster

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (backdrop != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .fillMaxWidth(0.72f)
                    .fillMaxHeight(),
            ) {
                AsyncImage(
                    model = backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.horizontalGradient(0f to Color.Black, 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent)),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black)),
                )
            }
        }

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 48.dp, bottom = 32.dp),
        ) {
            Column(Modifier.padding(horizontal = 48.dp).fillMaxWidth(0.55f)) {
                Text(
                    item.title,
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Text(metaLine(item, info, catalog), style = MaterialTheme.typography.bodyLarge, color = TextDim)
                Spacer(Modifier.height(14.dp))
                val plot = item.plot ?: info?.plot
                if (!plot.isNullOrBlank()) {
                    Text(plot, style = MaterialTheme.typography.bodyLarge, color = TextSoft, maxLines = 5, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
                info?.cast?.let { Text("Skådespelare: $it", style = MaterialTheme.typography.bodySmall, color = TextDim, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                info?.director?.let { Text("Regi: $it", style = MaterialTheme.typography.bodySmall, color = TextDim, maxLines = 1) }
            }

            Spacer(Modifier.height(22.dp))

            // Ner från knapparna ska alltid gå till säsongsvalet (annars hoppade den förbi det)
            val seasonFr = remember { FocusRequester() }
            val multiSeason = item.kind == Kind.SERIES &&
                series?.episodes.orEmpty().map { it.season }.distinct().size > 1
            Row(
                Modifier
                    .padding(horizontal = 48.dp)
                    .then(if (multiSeason) Modifier.focusProperties { down = seasonFr } else Modifier),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (item.kind) {
                    Kind.MOVIE -> {
                        val resumeAt = hist?.takeIf { it.episode == null && it.position > 0 }?.position
                        DetailButton(
                            if (resumeAt != null) "▶  Fortsätt (${formatTime(resumeAt)})" else "▶  Spela",
                            onClick = { nav.play(vm.movieRequest(item)) },
                            modifier = Modifier.focusRequester(playFr),
                        )
                        if (resumeAt != null) {
                            DetailButton("↺  Börja om", onClick = { nav.play(vm.movieRequest(item, fromStart = true)) })
                        }
                    }
                    Kind.SERIES -> {
                        val eps = series?.episodes.orEmpty()
                        val histEp = hist?.episode?.let { h -> eps.firstOrNull { it.id == h.id } }
                        val target = histEp ?: eps.firstOrNull()
                        DetailButton(
                            when {
                                series == null -> "Laddar avsnitt…"
                                target == null -> "Inga avsnitt hittades"
                                histEp != null -> "▶  Fortsätt ${target.label}"
                                else -> "▶  Spela ${target.label}"
                            },
                            onClick = {
                                if (target != null) {
                                    val start = if (histEp != null) hist?.position ?: 0L else 0L
                                    nav.play(vm.episodeRequest(item, target, eps, start))
                                }
                            },
                            modifier = Modifier.focusRequester(playFr),
                        )
                    }
                    Kind.LIVE -> {
                        DetailButton("▶  Titta", onClick = { nav.open(item) }, modifier = Modifier.focusRequester(playFr))
                    }
                }
                trailer?.let { id ->
                    val ctx = androidx.compose.ui.platform.LocalContext.current
                    DetailButton("🎬  Trailer", onClick = {
                        // YouTube-appen spelar jämnast på TV. Saknas den används appens egen spelare.
                        val inApp = vm.config?.trailerInApp == true
                        if (inApp || !openInYouTube(ctx, id, toastIfMissing = false)) nav.trailer(id, item.title)
                    })
                }
                val fav = vm.isFavorite(item.key)
                DetailButton(if (fav) "✓  I min lista" else "＋  Min lista", onClick = { vm.toggleFavorite(item.key) })
                if (hist != null) {
                    DetailButton("✕  Ta bort från Fortsätt titta", onClick = { vm.removeFromHistory(item.key) })
                }
            }

            val eps = series?.episodes.orEmpty()
            if (item.kind == Kind.SERIES && eps.isNotEmpty()) {
                EpisodeSection(vm, item, eps, nav, seasonFr)
            }
        }
    }
}

@Composable
private fun DetailButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        onClick = onClick,
        modifier = modifier,
        colors = ButtonDefaults.colors(
            containerColor = Color(0x33FFFFFF),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun EpisodeSection(vm: AppViewModel, series: Item, eps: List<Episode>, nav: Nav, seasonFr: FocusRequester) {
    val seasons = remember(eps) { eps.map { it.season }.distinct().sorted() }
    val hist = vm.historyFor(series.key)
    // Vald säsong sparas per serie (inte per avsnittslista, som kan byggas om och nollställa valet)
    var season by androidx.compose.runtime.saveable.rememberSaveable(series.key) {
        mutableIntStateOf(hist?.episode?.season?.takeIf { it in seasons } ?: seasons.first())
    }
    if (season !in seasons) season = seasons.first()

    Spacer(Modifier.height(28.dp))
    if (seasons.size > 1) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 48.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            items(seasons, key = { it }) { s ->
                // Säsongen byts redan när man bläddrar till den – OK behövs inte
                Chip(
                    "Säsong $s",
                    selected = s == season,
                    onClick = { season = s },
                    modifier = Modifier
                        .then(if (s == season) Modifier.focusRequester(seasonFr) else Modifier)
                        .onFocusChanged { if (it.isFocused) season = s },
                )
            }
        }
    } else {
        Text("Avsnitt", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 48.dp))
    }

    val list = eps.filter { it.season == season }
    androidx.compose.runtime.key(season) {
    LazyRow(
        // Upp från avsnitten går tillbaka till säsongsvalet
        modifier = if (seasons.size > 1) Modifier.focusProperties { up = seasonFr } else Modifier,
        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(list.distinctBy { it.id }, key = { it.id }) { ep ->
            val isCurrent = hist?.episode?.id == ep.id
            MediaCard(
                title = ep.title,
                image = ep.image ?: series.backdrop ?: series.poster,
                width = WideW,
                height = WideH,
                caption = "S${ep.season} · ${ep.number}. ${ep.title}",
                progress = if (isCurrent && hist != null && hist.duration > 0) hist.progress else null,
                onClick = {
                    val start = if (isCurrent && hist != null) hist.position else 0L
                    nav.play(vm.episodeRequest(series, ep, eps, start))
                },
            )
        }
    }
    }
}

fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
