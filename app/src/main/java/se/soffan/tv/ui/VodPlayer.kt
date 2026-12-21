package se.soffan.tv.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import java.util.Locale

private enum class Panel { SUBTITLES, AUDIO }

private data class TrackOption(val label: String, val group: Tracks.Group?, val index: Int, val selected: Boolean)

/**
 * Egna Netflix-liknande kontroller för filmer och avsnitt:
 * ◀ ▶ spolar 10 s, OK visar kontrollerna. Upp till tidslinjen för att bläddra.
 */
@OptIn(UnstableApi::class)
@Composable
fun VodPlayer(exo: ExoPlayer, title: String, subtitle: String?, error: String?) {
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsFocused by remember { mutableStateOf(false) }
    var rootFocused by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var interaction by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(true) }
    var tracks by remember { mutableStateOf(exo.currentTracks) }
    val rootFr = remember { FocusRequester() }
    val playFr = remember { FocusRequester() }
    val barFr = remember { FocusRequester() }

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    // Uppdatera tidslinjen.
    LaunchedEffect(exo) {
        while (true) {
            position = exo.currentPosition.coerceAtLeast(0)
            duration = exo.duration.coerceAtLeast(0)
            delay(500)
        }
    }

    // Göm kontrollerna efter 5 s utan knapptryck (men inte när en meny är öppen eller filmen är pausad).
    LaunchedEffect(interaction, controlsVisible, panel, playing) {
        if (controlsVisible && panel == null && playing) {
            delay(5000)
            controlsVisible = false
        }
    }

    // När kontrollerna göms går fokus tillbaka till spelaren.
    LaunchedEffect(controlsVisible, panel) {
        if (!controlsVisible && panel == null) {
            controlsFocused = false
            delay(30)
            runCatching { rootFr.requestFocus() }
        }
    }
    // Vid start och när en meny stängs får Spela/Paus fokus.
    var refocus by remember { mutableIntStateOf(0) }
    LaunchedEffect(refocus) {
        delay(80)
        runCatching { playFr.requestFocus() }
    }
    fun closePanel() {
        panel = null
        controlsVisible = true
        refocus++
    }

    BackHandler(enabled = panel != null) { closePanel() }
    BackHandler(enabled = panel == null && controlsVisible) { controlsVisible = false }

    fun seek(deltaMs: Long) {
        val max = if (duration > 0) duration else Long.MAX_VALUE
        exo.seekTo((exo.currentPosition + deltaMs).coerceIn(0, max))
        position = exo.currentPosition
        controlsVisible = true
        interaction++
    }

    fun togglePlay() {
        if (exo.isPlaying) exo.pause() else exo.play()
        controlsVisible = true
        interaction++
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { interaction++; false }
            .focusRequester(rootFr)
            .onKeyEvent { e ->
                // Mediaknappar fungerar alltid.
                when (e.key) {
                    Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        if (e.type == KeyEventType.KeyDown) togglePlay()
                        return@onKeyEvent true
                    }
                    Key.MediaFastForward -> { if (e.type == KeyEventType.KeyDown) seek(30_000); return@onKeyEvent true }
                    Key.MediaRewind -> { if (e.type == KeyEventType.KeyDown) seek(-30_000); return@onKeyEvent true }
                }
                // När knapparna har fokus sköter de navigeringen själva.
                // Bara när spelaren själv har fokus – annars sköter knapparna/tidslinjen tangenterna.
                if (panel != null || !rootFocused) return@onKeyEvent false
                val down = e.type == KeyEventType.KeyDown
                when (e.key) {
                    Key.DirectionLeft -> { if (down) seek(-10_000); true }
                    Key.DirectionRight -> { if (down) seek(10_000); true }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.DirectionDown -> {
                        // Visa och fokusera kontrollerna när knappen släpps (annars "klickar" släppet på Spela/Paus).
                        if (e.type == KeyEventType.KeyUp) {
                            controlsVisible = true
                            runCatching { playFr.requestFocus() }
                        }
                        true
                    }
                    else -> false
                }
            }
            .onFocusChanged { rootFocused = it.isFocused }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exo
                    useController = false
                    isFocusable = false
                    keepScreenOn = true
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if (controlsVisible || panel != null) {
            // Titel upptill
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = 48.dp, vertical = 28.dp),
            ) {
                Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TextSoft) }
            }

            // Tidslinje och knappar nertill
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.9f))))
                    .padding(horizontal = 48.dp, vertical = 28.dp)
                    .onFocusChanged { controlsFocused = it.hasFocus },
            ) {
                TimeBar(
                    focusRequester = barFr,
                    downTarget = playFr,
                    exo = exo,
                    position = position,
                    duration = duration,
                    onCenter = { togglePlay() },
                    onSeeked = { ms -> position = ms },
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val toBar = Modifier.focusProperties { up = barFr }
                    CtrlButton(if (playing) "❚❚  Paus" else "▶  Spela", { togglePlay() }, Modifier.focusRequester(playFr).then(toBar))
                    CtrlButton("↺ 10 s", { seek(-10_000) }, toBar)
                    CtrlButton("10 s ↻", { seek(10_000) }, toBar)
                    CtrlButton("CC  Undertexter", { panel = Panel.SUBTITLES }, toBar)
                    CtrlButton("♪  Ljud", { panel = Panel.AUDIO }, toBar)
                }
            }
        }

        panel?.let { p ->
            val options = if (p == Panel.SUBTITLES) textOptions(tracks) else audioOptions(tracks)
            TrackPanel(
                title = if (p == Panel.SUBTITLES) "Undertexter" else "Ljud",
                options = options,
                emptyText = if (p == Panel.SUBTITLES) {
                    "Den här titeln har inga undertexter i strömmen."
                } else {
                    "Den här titeln har bara ett ljudspår."
                },
                onPick = { opt ->
                    val type = if (p == Panel.SUBTITLES) C.TRACK_TYPE_TEXT else C.TRACK_TYPE_AUDIO
                    val builder = exo.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
                    val group = opt.group
                    if (group == null) {
                        builder.setTrackTypeDisabled(type, true)
                    } else {
                        builder.setTrackTypeDisabled(type, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, opt.index))
                    }
                    exo.trackSelectionParameters = builder.build()
                    closePanel()
                },
            )
        }

        error?.let { VodErrorOverlay(it) }
    }
}

@Composable
private fun CtrlButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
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

/**
 * Tidslinje som man kan ställa sig på och bläddra i med ◀ ▶.
 * Håll inne knappen för att spola snabbare. Hoppet görs när man släpper (eller trycker OK).
 */
@Composable
@kotlin.OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun TimeBar(
    focusRequester: FocusRequester,
    downTarget: FocusRequester,
    exo: ExoPlayer,
    position: Long,
    duration: Long,
    onCenter: () -> Unit,
    onSeeked: (Long) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Long?>(null) }

    fun commit() {
        val target = scrub ?: return
        exo.seekTo(target)
        onSeeked(target)
        scrub = null
    }

    // Hoppa dit när man slutat bläddra en stund.
    LaunchedEffect(scrub) {
        if (scrub == null) return@LaunchedEffect
        delay(900)
        commit()
    }

    val shown = scrub ?: position
    val fraction = if (duration > 0) (shown.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val trackHeight = if (focused) 8.dp else 5.dp

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            formatTime(shown),
            style = MaterialTheme.typography.bodySmall,
            color = if (scrub != null) Color.White else TextSoft,
            fontWeight = if (scrub != null) FontWeight.Bold else FontWeight.Normal,
            modifier = Modifier.width(72.dp),
        )
        BoxWithConstraints(
            Modifier
                .weight(1f)
                .height(28.dp)
                .focusRequester(focusRequester)
                .focusProperties {
                    down = downTarget
                    up = FocusRequester.Cancel
                }
                .onFocusChanged {
                    focused = it.isFocused
                    if (!it.isFocused) commit()
                }
                .onKeyEvent { e ->
                    if (duration <= 0) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            if (e.type == KeyEventType.KeyDown) {
                                // Ju längre man håller inne, desto större steg.
                                val repeat = e.nativeKeyEvent.repeatCount
                                val step = when {
                                    repeat > 30 -> 120_000L
                                    repeat > 15 -> 60_000L
                                    repeat > 5 -> 30_000L
                                    else -> 10_000L
                                }
                                val dir = if (e.key == Key.DirectionRight) 1 else -1
                                scrub = ((scrub ?: exo.currentPosition) + dir * step).coerceIn(0L, duration)
                            }
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (e.type == KeyEventType.KeyUp) {
                                if (scrub != null) commit() else onCenter()
                            }
                            true
                        }
                        else -> false
                    }
                }
                .focusable()
                // Mus/pek: klicka eller dra på tidslinjen.
                .pointerInput(duration) {
                    detectTapGestures { offset ->
                        if (duration > 0) {
                            scrub = (duration * (offset.x / size.width).coerceIn(0f, 1f)).toLong()
                            commit()
                        }
                    }
                }
                .pointerInput(duration) {
                    detectHorizontalDragGestures(
                        onDragEnd = { commit() },
                        onDragCancel = { commit() },
                    ) { change, _ ->
                        if (duration > 0) {
                            scrub = (duration * (change.position.x / size.width).coerceIn(0f, 1f)).toLong()
                        }
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            val barWidth = maxWidth
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(trackHeight)
                    .background(Color(0x55FFFFFF), RoundedCornerShape(4.dp)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .background(Accent, RoundedCornerShape(4.dp)),
                )
            }
            if (focused || scrub != null) {
                // Handtag som visar var man är
                Box(
                    Modifier
                        .offset(x = (barWidth * fraction - 9.dp).coerceIn(0.dp, barWidth - 18.dp))
                        .size(18.dp)
                        .background(Color.White, CircleShape),
                )
            }
        }
        Text(
            if (duration > 0) "-" + formatTime(duration - shown) else "",
            style = MaterialTheme.typography.bodySmall,
            color = TextSoft,
            modifier = Modifier.padding(start = 12.dp).width(72.dp),
        )
    }
}

@Composable
private fun TrackPanel(title: String, options: List<TrackOption>, emptyText: String, onPick: (TrackOption) -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { fr.requestFocus() }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .fillMaxHeight()
                .width(380.dp)
                .background(Color.Black.copy(alpha = 0.92f))
                .padding(top = 40.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 24.dp))
            if (options.none { it.group != null }) {
                Text(emptyText, color = TextDim, modifier = Modifier.padding(24.dp))
            }
            LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(options) { i, opt ->
                    val shape = RoundedCornerShape(8.dp)
                    val focusIndex = options.indexOfFirst { it.selected }.coerceAtLeast(0)
                    Surface(
                        onClick = { onPick(opt) },
                        modifier = (if (i == focusIndex) Modifier.focusRequester(fr) else Modifier).fillMaxWidth(),
                        shape = ClickableSurfaceDefaults.shape(shape),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent,
                            contentColor = Color.White,
                            focusedContainerColor = Color.White,
                            focusedContentColor = Color.Black,
                        ),
                    ) {
                        Text(
                            (if (opt.selected) "✓  " else "     ") + opt.label,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        }
    }
}

private val SWEDISH = Locale("sv")

private fun languageName(code: String?): String? {
    if (code.isNullOrBlank() || code == "und") return null
    val name = Locale(code).getDisplayLanguage(SWEDISH)
    return name.takeIf { it.isNotBlank() && it != code }?.replaceFirstChar { it.uppercase() } ?: code.uppercase()
}

@OptIn(UnstableApi::class)
private fun options(tracks: Tracks, type: Int): List<TrackOption> {
    val list = ArrayList<TrackOption>()
    var n = 1
    for (group in tracks.groups) {
        if (group.type != type) continue
        for (i in 0 until group.length) {
            if (!group.isTrackSupported(i)) continue
            val f = group.getTrackFormat(i)
            val label = f.label?.takeIf { it.isNotBlank() } ?: languageName(f.language) ?: "Spår $n"
            list += TrackOption(label, group, i, group.isTrackSelected(i))
            n++
        }
    }
    return list
}

private fun textOptions(tracks: Tracks): List<TrackOption> {
    val list = options(tracks, C.TRACK_TYPE_TEXT)
    val anySelected = list.any { it.selected }
    return listOf(TrackOption("Av", null, 0, !anySelected)) + list
}

private fun audioOptions(tracks: Tracks): List<TrackOption> = options(tracks, C.TRACK_TYPE_AUDIO)

@Composable
private fun VodErrorOverlay(message: String) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.7f)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(message, style = MaterialTheme.typography.titleMedium)
            Text(
                "Strömmen kan vara nere hos leverantören. Tryck Tillbaka för att gå ur.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextDim,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
