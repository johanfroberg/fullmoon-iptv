package se.soffan.tv.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import se.soffan.tv.AppViewModel
import se.soffan.tv.Nav
import se.soffan.tv.data.Catalog
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.Programme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** En grupp kanaler i vänsterkolumnen: Favoriter, Senast sedda, Alla eller en kategori. */
private data class ChannelGroup(val id: String, val name: String, val channels: List<Item>)

/**
 * Live-TV som en TV-guide: kategorier till vänster, kanaler med "nu" och "sedan" till höger.
 * OK på en kanal startar den (upp/ned i spelaren byter inom samma grupp).
 * Höger från en kanal → stjärnan som lägger till eller tar bort favorit.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun LiveGuide(vm: AppViewModel, catalog: Catalog, nav: Nav) {
    val live = catalog.live
    val favKeys = vm.favorites.toList()
    val recentKeys = vm.recentLive.toList()
    val groups = remember(live, favKeys, recentKeys) {
        buildList {
            val favs = favKeys.mapNotNull { catalog.find(it) }.filter { it.kind == Kind.LIVE }
            val recent = recentKeys.mapNotNull { catalog.find(it) }.filter { it.kind == Kind.LIVE }
            if (favs.isNotEmpty()) add(ChannelGroup("fav", "★  Favoriter", favs))
            if (recent.isNotEmpty()) add(ChannelGroup("recent", "Senast sedda", recent))
            add(ChannelGroup("all", "Alla kanaler", live.items))
            val seen = HashSet<String>()
            for (c in live.categories) {
                if (!seen.add(c.id)) continue
                val chs = live.byCategory[c.id].orEmpty()
                if (chs.isNotEmpty()) add(ChannelGroup(c.id, c.name, chs))
            }
        }
    }
    if (live.items.isEmpty()) {
        Text(
            "Inga kanaler hittades. Kontrollera språk- och kategorifiltret under Inställningar.",
            color = TextDim,
            modifier = Modifier.padding(48.dp),
        )
        return
    }

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = groups.firstOrNull { it.id == selectedId } ?: groups.first()
    var focused by remember { mutableStateOf<Item?>(null) }

    // Klockan uppdateras var 30:e sekund så att "nu" och förloppsstaplarna hänger med
    val clock by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }

    // När man står i kanallistan fälls kategorierna ihop till en smal remsa,
    // så att programnamnen får plats. Vänster tillbaka fäller ut dem igen.
    var channelsFocused by remember { mutableStateOf(false) }
    var restoreGroups by remember { mutableStateOf(false) }
    val groupsState = rememberLazyListState()
    val selectedFr = remember { FocusRequester() }
    val leftWidth by animateDpAsState(if (channelsFocused) 64.dp else 280.dp, label = "kategoribredd")
    LaunchedEffect(restoreGroups) {
        if (!restoreGroups) return@LaunchedEffect
        val i = groups.indexOfFirst { it.id == selected.id }.coerceAtLeast(0)
        runCatching { groupsState.scrollToItem(i) }
        delay(60)
        runCatching { selectedFr.requestFocus() }
        restoreGroups = false
    }

    Row(
        Modifier
            .fillMaxSize()
            .padding(start = 48.dp, end = 48.dp, top = 8.dp),
    ) {
        // ---------- Kategorier ----------
        Box(Modifier.width(leftWidth).fillMaxHeight()) {
        if (channelsFocused) {
            // Ihopfälld: en smal remsa med pil och vald grupp
            Surface(
                onClick = { channelsFocused = false; restoreGroups = true },
                modifier = Modifier
                    .fillMaxSize()
                    .onFocusChanged {
                        if (it.isFocused) {
                            channelsFocused = false
                            restoreGroups = true
                        }
                    },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0x22FFFFFF),
                    contentColor = TextSoft,
                    focusedContainerColor = Color.White,
                    focusedContentColor = Color.Black,
                ),
            ) {
                Column(
                    Modifier.fillMaxSize().padding(vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("‹", fontSize = 30.sp)
                    Text(
                        selected.name.take(10),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 3,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }
        } else {
        LazyColumn(
            Modifier
                .fillMaxSize()
                .focusRestorer(),
            state = groupsState,
            contentPadding = PaddingValues(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(groups, key = { i, g -> "$i|${g.id}" }) { _, g ->
                val isSel = g.id == selected.id
                Surface(
                    onClick = { selectedId = g.id },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .then(if (isSel) Modifier.focusRequester(selectedFr) else Modifier)
                        .onFocusChanged { if (it.isFocused) selectedId = g.id },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (isSel) Color(0x33FF6B3D) else Color.Transparent,
                        contentColor = if (isSel) Color.White else TextSoft,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            g.name,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                        )
                        Text("${g.channels.size}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(start = 8.dp))
                    }
                }
            }
        }

        }
        }

        Spacer(Modifier.width(if (channelsFocused) 16.dp else 24.dp))

        // ---------- Kanaler ----------
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .onFocusChanged { channelsFocused = it.hasFocus },
        ) {
            NowPanel(vm, focused, clock)
            key(selected.id) {
                val state = rememberLazyListState()
                LazyColumn(
                    state = state,
                    modifier = Modifier.fillMaxSize().focusRestorer(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(selected.channels, key = { i, c -> "$i|${c.key}" }) { i, ch ->
                        ChannelRow(
                            vm = vm,
                            channel = ch,
                            number = i + 1,
                            clock = clock,
                            isFavorite = ch.key in favKeys,
                            onFocus = { focused = ch },
                            onPlay = { nav.open(ch, selected.channels) },
                            onFavorite = { vm.toggleFavorite(ch.key) },
                        )
                    }
                }
            }
        }
    }
}

private val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault())
private fun clockText(ms: Long) = hhmm.format(Date(ms))

/** Hämtar tablån för en kanal när den syns (cachas i 10 minuter). */
@Composable
private fun rememberEpg(vm: AppViewModel, channel: Item): List<Programme>? {
    var progs by remember(channel.key) { mutableStateOf(vm.cachedEpg(channel)) }
    LaunchedEffect(channel.key) {
        if (progs == null) {
            delay(200) // vänta tills man slutat scrolla förbi
            progs = vm.epg(channel)
        }
    }
    return progs
}

private fun nowAndNext(progs: List<Programme>?, clock: Long): Pair<Programme?, Programme?> {
    if (progs.isNullOrEmpty()) return null to null
    val i = progs.indexOfFirst { it.start <= clock && it.end > clock }
    if (i < 0) return null to progs.firstOrNull { it.start > clock }
    return progs[i] to progs.getOrNull(i + 1)
}

/** Överst: vad som går på kanalen markören står på, med beskrivning. */
@Composable
private fun NowPanel(vm: AppViewModel, channel: Item?, clock: Long) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(132.dp)
            .background(CardBg, RoundedCornerShape(12.dp))
            .padding(16.dp),
    ) {
        if (channel == null) {
            Text(
                "Välj en kanal. OK = titta  ·  höger = favorit ★  ·  upp/ned i spelaren byter kanal",
                color = TextDim,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.CenterStart),
            )
            return@Box
        }
        val (now, next) = nowAndNext(rememberEpg(vm, channel), clock)
        Row(verticalAlignment = Alignment.CenterVertically) {
            RemoteImage(channel.poster, channel.title, Modifier.size(120.dp, 70.dp), fit = true)
            Column(Modifier.padding(start = 18.dp).weight(1f)) {
                Text(channel.title, style = MaterialTheme.typography.labelLarge, color = TextDim, maxLines = 1)
                if (now != null) {
                    Text(
                        now.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.scrolling(),
                    )
                    Text(
                        "${clockText(now.start)}–${clockText(now.end)}" +
                            (next?.let { "   ·   Sedan ${clockText(it.start)} ${it.title}" } ?: ""),
                        color = TextSoft,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        modifier = Modifier.scrolling(),
                    )
                    if (now.description.isNotBlank()) {
                        Text(
                            now.description,
                            color = TextDim,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else {
                    Text("Ingen tablå för den här kanalen", color = TextDim, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    vm: AppViewModel,
    channel: Item,
    number: Int,
    clock: Long,
    isFavorite: Boolean,
    onFocus: () -> Unit,
    onPlay: () -> Unit,
    onFavorite: () -> Unit,
) {
    val (now, next) = nowAndNext(rememberEpg(vm, channel), clock)
    val shape = RoundedCornerShape(8.dp)
    var rowFocused by remember { mutableStateOf(false) }
    // Texter som inte får plats rullar när raden är markerad
    val roll = if (rowFocused) Modifier.scrolling() else Modifier
    val cut = if (rowFocused) TextOverflow.Clip else TextOverflow.Ellipsis
    Row(Modifier.fillMaxWidth().height(74.dp), verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = onPlay,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onFocusChanged {
                    rowFocused = it.isFocused
                    if (it.isFocused) onFocus()
                },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.01f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0xFF16161B),
                contentColor = Color.White,
                focusedContainerColor = Color.White,
                focusedContentColor = Color.Black,
            ),
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("$number", style = MaterialTheme.typography.labelLarge, modifier = Modifier.width(44.dp))
                RemoteImage(channel.poster, channel.title, Modifier.size(84.dp, 48.dp), fit = true)
                Column(Modifier.padding(start = 14.dp).width(260.dp)) {
                    Text(
                        (if (isFavorite) "★ " else "") + channel.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = cut,
                        modifier = roll,
                    )
                }
                Column(Modifier.padding(start = 12.dp).weight(1f)) {
                    if (now != null) {
                        Text(
                            "${clockText(now.start)}  ${now.title}",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = cut,
                            modifier = roll,
                        )
                        // Hur långt programmet har kommit
                        val f = ((clock - now.start).toFloat() / (now.end - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth(0.9f).height(3.dp).background(Color(0x55888888), RoundedCornerShape(2.dp))) {
                            Box(Modifier.fillMaxWidth(f).fillMaxHeight().background(Accent, RoundedCornerShape(2.dp)))
                        }
                        next?.let {
                            Text(
                                "${clockText(it.start)}  ${it.title}",
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = cut,
                                color = Color.Unspecified,
                                fontSize = 13.sp,
                                modifier = roll,
                            )
                        }
                    } else {
                        Text("–", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        // Stjärnan: lägg till / ta bort favorit
        Surface(
            onClick = onFavorite,
            modifier = Modifier.padding(start = 8.dp).size(56.dp),
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(28.dp)),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color.Transparent,
                contentColor = if (isFavorite) Accent else TextDim,
                focusedContainerColor = Color.White,
                focusedContentColor = Accent,
            ),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (isFavorite) "★" else "☆", fontSize = 26.sp)
            }
        }
    }
}

/** Rullande text (som en nyhetsremsa) när den inte får plats; står still annars. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.scrolling(): Modifier = this.basicMarquee(
    iterations = Int.MAX_VALUE,
    initialDelayMillis = 1_200,
    repeatDelayMillis = 2_000,
    velocity = 45.dp,
)
