package se.soffan.tv.ui

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import se.soffan.tv.AppViewModel
import se.soffan.tv.data.Http
import se.soffan.tv.data.Item
import se.soffan.tv.data.Kind
import se.soffan.tv.data.PlayRequest

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(vm: AppViewModel, initial: PlayRequest, onExit: () -> Unit, onPlay: (PlayRequest) -> Unit = {}) {
    val context = LocalContext.current
    // En arkivsändning (catch-up) spelas som en film, med spolning.
    val isLive = initial.item.kind == Kind.LIVE && !initial.catchup

    var req by remember { mutableStateOf(initial) }
    var url by remember { mutableStateOf(initial.url) }
    var triedTs by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Automatisk återanslutning när strömmen bryts mitt i (t.ex. servern stänger anslutningen)
    var retries by remember { mutableIntStateOf(0) }
    var reconnecting by remember { mutableStateOf<String?>(null) }
    val retryScope = androidx.compose.runtime.rememberCoroutineScope()
    var showList by remember { mutableStateOf(false) }
    var showArchive by remember { mutableStateOf(false) }
    var infoTick by remember { mutableIntStateOf(0) }
    var infoVisible by remember { mutableStateOf(true) }
    val rootFr = remember { FocusRequester() }

    val exo = remember {
        // OkHttp: samma uppkoppling som resten av appen (återanvänder anslutningar,
        // följer omdirigeringar mellan http/https och servrar – vanligt hos IPTV-leverantörer).
        val http = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(Http.client)
            .setUserAgent(Http.USER_AGENT)
        // Större buffert än standard: upp till 2 minuter i förväg för film och serier,
        // och efter ett avbrott fylls 5 s på innan uppspelningen fortsätter (färre "hack" i rad).
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 40_000,
                /* maxBufferMs = */ 120_000,
                /* bufferForPlaybackMs = */ 1_500,
                /* bufferForPlaybackAfterRebufferMs = */ 5_000,
            )
            .build()
        // Försök igen fler gånger när servern hackar till, i stället för att ge upp
        val retries = androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(8)
        ExoPlayer.Builder(context)
            .setLoadControl(loadControl)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, http))
                    .setLoadErrorHandlingPolicy(retries),
            )
            .build()
            .apply {
                // Svenska undertexter slås på automatiskt om filmen har dem.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setPreferredTextLanguage("sv")
                    .build()
            }
    }

    fun tune(ch: Item) {
        val chUrl = ch.url ?: return
        req = req.copy(item = ch, url = chUrl, title = ch.title)
        triedTs = false
        url = chUrl
        vm.addRecentLive(ch.key)
        infoTick++
    }

    fun zap(delta: Int) {
        val list = req.channels
        if (list.size < 2) return
        val idx = list.indexOfFirst { it.key == req.item.key }
        tune(list[Math.floorMod(idx + delta, list.size)])
    }

    // Starta (eller byt) ström när URL:en ändras.
    LaunchedEffect(url) {
        error = null
        retries = 0
        reconnecting = null
        val media = MediaItem.Builder()
            .setUri(url)
            .apply { if (url.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        if (req.startMs > 0) exo.setMediaItem(media, req.startMs) else exo.setMediaItem(media)
        exo.prepare()
        exo.playWhenReady = true
    }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                // Live: prova .ts om HLS inte fungerar hos leverantören.
                if (isLive && url.endsWith(".m3u8") && !triedTs) {
                    triedTs = true
                    url = url.removeSuffix(".m3u8") + ".ts"
                    return
                }
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    exo.seekToDefaultPosition()
                    exo.prepare()
                    return
                }
                // Tappad anslutning eller avbruten ström: försök igen själv (upp till 6 gånger,
                // med allt längre paus), från samma ställe i filmen – precis som när man startar om.
                val retryable = e.errorCode in 1000..3999 // okänt-, nätverks- och strömfel (inte avkodarfel)
                if (retryable && retries < MAX_RETRIES) {
                    retries++
                    val pos = exo.currentPosition
                    reconnecting = "Tappade anslutningen – återansluter … ($retries/$MAX_RETRIES)"
                    retryScope.launch {
                        delay(minOf(1_000L * retries * 2, 8_000L))
                        if (isLive) {
                            exo.seekToDefaultPosition()
                        } else if (pos > 0) {
                            exo.seekTo(pos)
                        }
                        exo.prepare()
                        exo.playWhenReady = true
                    }
                    return
                }
                reconnecting = null
                error = describeError(e)
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && reconnecting != null) {
                    reconnecting = null
                    // Räkna om från noll först när det spelat en stund utan nya avbrott
                    retryScope.launch {
                        delay(60_000)
                        if (exo.playerError == null) retries = 0
                    }
                }
                if (state != Player.STATE_ENDED || isLive) return
                val next = req.nextEpisodes.firstOrNull()
                if (next != null) {
                    // Spara som färdigsett och gå vidare till nästa avsnitt.
                    vm.recordProgress(req, exo.duration, exo.duration)
                    req = vm.episodeRequest(req.item, next, req.nextEpisodes, 0)
                    url = next.url
                } else {
                    onExit()
                }
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    // Pausa när TV:n går till startskärmen, fortsätt när man kommer tillbaka.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    vm.recordProgress(req, exo.currentPosition, exo.duration)
                    exo.pause()
                }
                Lifecycle.Event.ON_START -> exo.play()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose {
            vm.recordProgress(req, exo.currentPosition, exo.duration)
            exo.release()
        }
    }

    LaunchedEffect(infoTick) {
        infoVisible = true
        delay(4000)
        infoVisible = false
    }

    BackHandler(enabled = showList) { showList = false }
    BackHandler(enabled = showArchive) { showArchive = false }

    if (isLive) {
        LaunchedEffect(showList, showArchive) {
            if (!showList && !showArchive) {
                delay(50)
                runCatching { rootFr.requestFocus() }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .focusRequester(rootFr)
                .onKeyEvent { e ->
                    if (showList || showArchive) return@onKeyEvent false
                    val down = e.type == KeyEventType.KeyDown
                    when (e.key) {
                        Key.DirectionUp, Key.ChannelDown -> { if (down) zap(-1); true }
                        Key.DirectionDown, Key.ChannelUp -> { if (down) zap(1); true }
                        // OK öppnar listan först när knappen släpps – annars "klickar" släppet på första kanalen.
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { if (e.type == KeyEventType.KeyUp) showList = true; true }
                        Key.DirectionLeft -> { if (down) showList = true; true }
                        Key.DirectionRight, Key.Info -> {
                            if (down) {
                                // Kanaler med arkiv: ▶ öppnar "Börja om / Se i efterhand".
                                if (req.item.archiveDays > 0) showArchive = true else infoTick++
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exo
                        useController = false
                        isFocusable = false
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        keepScreenOn = true
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (infoVisible && !showList) {
                val idx = req.channels.indexOfFirst { it.key == req.item.key }
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                        .padding(horizontal = 48.dp, vertical = 32.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RemoteImage(req.item.poster, req.item.title, Modifier.size(110.dp, 62.dp), fit = true)
                        Column(Modifier.padding(start = 20.dp).weight(1f)) {
                            Text(
                                (if (idx >= 0) "${idx + 1}  " else "") + req.item.title,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            NowNext(vm, req.item)
                            Text(
                                "▲▼ byt kanal   ·   OK kanallista" +
                                    (if (req.item.archiveDays > 0) "   ·   ▶ börja om / arkiv" else "") +
                                    "   ·   Tillbaka avslutar",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextDim,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }

            if (showArchive) {
                ArchivePanel(
                    vm = vm,
                    channel = req.item,
                    onPick = { p ->
                        showArchive = false
                        vm.catchupRequest(req.item, p)?.let(onPlay)
                    },
                )
            }

            if (showList) {
                ChannelList(
                    vm = vm,
                    channels = req.channels.ifEmpty { listOf(req.item) },
                    currentKey = req.item.key,
                    onPick = { ch ->
                        showList = false
                        if (ch.key != req.item.key) tune(ch)
                    },
                )
            }

            error?.let { ErrorOverlay(it) }
            ReconnectBanner(reconnecting)
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            VodPlayer(exo, req.title, req.subtitle, error)
            ReconnectBanner(reconnecting)
        }
    }
}

private const val MAX_RETRIES = 6

/** Begripligt felmeddelande, med serverns svarskod när den finns. */
private fun describeError(e: PlaybackException): String {
    var c: Throwable? = e
    while (c != null && c !is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) c = c.cause
    val code = (c as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        ?: return "Kunde inte spela upp (${e.errorCodeName})."
    return when (code) {
        401, 403, 458, 509 -> "Leverantören nekade strömmen (kod $code). Ofta för många samtidiga tittare på samma konto."
        404, 410 -> "Leverantören hittar inte strömmen (kod $code). Den kan ha tagits bort."
        in 500..599 -> "Leverantörens server har problem just nu (kod $code)."
        else -> "Kunde inte spela upp (serverkod $code)."
    }
}

/** Liten ruta överst medan spelaren försöker ansluta igen. */
@Composable
private fun ReconnectBanner(message: String?) {
    if (message == null) return
    Box(Modifier.fillMaxSize().padding(top = 32.dp), contentAlignment = Alignment.TopCenter) {
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = Color.White,
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.75f), androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                .padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun ErrorOverlay(message: String) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.titleMedium)
            Text(
                "Strömmen kan vara nere hos leverantören. Byt kanal eller tryck Tillbaka.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextDim,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ChannelList(vm: AppViewModel, channels: List<Item>, currentKey: String, onPick: (Item) -> Unit) {
    val current = channels.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (current - 3).coerceAtLeast(0))
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { fr.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxHeight()
            .width(520.dp)
            .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.95f), Color.Black.copy(alpha = 0.7f)))),
    ) {
        LazyColumn(
            state = state,
            contentPadding = PaddingValues(vertical = 32.dp, horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            itemsIndexed(channels, key = { i, c -> "$i|${c.key}" }) { i, ch ->
                val shape = RoundedCornerShape(8.dp)
                Surface(
                    onClick = { onPick(ch) },
                    modifier = (if (i == current) Modifier.focusRequester(fr) else Modifier)
                        .fillMaxWidth()
                        .height(70.dp),
                    shape = ClickableSurfaceDefaults.shape(shape),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = if (i == current) Color(0x33FF6B3D) else Color.Transparent,
                        contentColor = Color.White,
                        focusedContainerColor = Color.White,
                        focusedContentColor = Color.Black,
                    ),
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RemoteImage(ch.poster, ch.title, Modifier.size(72.dp, 42.dp), fit = true)
                        Column(Modifier.padding(start = 14.dp)) {
                            Text(
                                "${i + 1}   ${if (vm.isFavorite(ch.key)) "★ " else ""}${ch.title}",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleSmall,
                            )
                            // Vad som går nu (hämtas när raden syns)
                            var now by remember(ch.key) { mutableStateOf(vm.cachedEpg(ch)?.firstOrNull()) }
                            LaunchedEffect(ch.key) {
                                if (now == null) {
                                    delay(250) // vänta tills man slutat scrolla förbi
                                    now = vm.epg(ch).firstOrNull()
                                }
                            }
                            now?.let { p ->
                                Text(
                                    "${epgClock(p.start)}  ${p.title}",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Unspecified,
                                    modifier = Modifier.alpha(0.75f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun epgClock(ms: Long): String =
    java.text.SimpleDateFormat("HH:mm", java.util.Locale("sv")).format(java.util.Date(ms))

/** "Nu: Program (19:00–21:30)" med tidslinje + "Sedan: …". */
@Composable
private fun NowNext(vm: AppViewModel, channel: Item) {
    var programmes by remember(channel.key) { mutableStateOf(vm.cachedEpg(channel)) }
    LaunchedEffect(channel.key) {
        programmes = vm.epg(channel)
    }
    val list = programmes ?: return
    val now = System.currentTimeMillis()
    val current = list.firstOrNull { it.start <= now && it.end > now }
    val next = list.firstOrNull { it.start > now }
    if (current == null && next == null) return
    Column(Modifier.padding(top = 4.dp).width(560.dp)) {
        current?.let { p ->
            Text(
                "Nu: ${p.title}   ${epgClock(p.start)}–${epgClock(p.end)}",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val fraction = ((now - p.start).toFloat() / (p.end - p.start).coerceAtLeast(1)).coerceIn(0f, 1f)
            Box(
                Modifier
                    .padding(vertical = 4.dp)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color(0x44FFFFFF)),
            ) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Accent))
            }
        }
        next?.let { p ->
            Text(
                "Sedan: ${epgClock(p.start)}  ${p.title}",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** "Börja om" på pågående program + tidigare program som finns i arkivet. */
@Composable
private fun ArchivePanel(vm: AppViewModel, channel: Item, onPick: (se.soffan.tv.data.Programme) -> Unit) {
    var current by remember { mutableStateOf<se.soffan.tv.data.Programme?>(null) }
    var past by remember { mutableStateOf<List<se.soffan.tv.data.Programme>?>(null) }
    LaunchedEffect(channel.key) {
        val now = System.currentTimeMillis()
        current = vm.epg(channel).firstOrNull { it.start <= now && it.end > now }
        past = vm.archive(channel)
    }
    val fr = remember { FocusRequester() }
    val list = buildList {
        current?.let { add(it to true) }
        past.orEmpty().forEach { add(it to false) }
    }
    LaunchedEffect(list.size) {
        if (list.isNotEmpty()) {
            delay(50)
            runCatching { fr.requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(560.dp)
                .background(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Black.copy(alpha = 0.95f))))
                .padding(top = 36.dp, start = 20.dp, end = 20.dp),
        ) {
            Text("⏪  ${channel.title}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(
                "Arkivet sparas ${channel.archiveDays} dag${if (channel.archiveDays == 1) "" else "ar"} bakåt",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                modifier = Modifier.padding(bottom = 12.dp),
            )
            when {
                past == null -> Text("Hämtar tablån…", color = TextDim)
                list.isEmpty() -> Text("Hittade inga sändningar i arkivet för den här kanalen.", color = TextDim)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 32.dp)) {
                itemsIndexed(list, key = { i, (p, isNow) -> "$i|${p.start}|$isNow" }) { i, (p, isNow) ->
                    val shape = RoundedCornerShape(8.dp)
                    Surface(
                        onClick = { onPick(p) },
                        modifier = (if (i == 0) Modifier.focusRequester(fr) else Modifier).fillMaxWidth(),
                        shape = ClickableSurfaceDefaults.shape(shape),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.02f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isNow) Color(0x33FF6B3D) else Color.Transparent,
                            contentColor = Color.White,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black,
                        ),
                    ) {
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            Text(
                                if (isNow) "↺  Börja om: ${p.title}" else p.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                java.text.SimpleDateFormat("EEE d MMM  HH:mm", java.util.Locale("sv")).format(java.util.Date(p.start)) +
                                    "–" + epgClock(p.end),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.alpha(0.75f),
                            )
                        }
                    }
                }
            }
        }
    }
}
