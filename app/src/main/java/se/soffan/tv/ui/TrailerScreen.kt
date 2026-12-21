package se.soffan.tv.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/**
 * Spelar en YouTube-trailer direkt i appen (YouTubes inbäddade spelare i en WebView).
 * OK = paus/spela, ◀ ▶ = spola 10 s, Tillbaka = stäng.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TrailerScreen(youtubeId: String, title: String, onExit: () -> Unit) {
    val context = LocalContext.current
    var error by remember { mutableStateOf<Int?>(null) }
    var paused by remember { mutableStateOf(false) }
    var hintTick by remember { mutableIntStateOf(0) }
    var hintVisible by remember { mutableStateOf(true) }
    val webRef = remember { arrayOfNulls<WebView>(1) }
    val rootFr = remember { FocusRequester() }
    val buttonFr = remember { FocusRequester() }
    val main = remember { Handler(Looper.getMainLooper()) }
    val alive = remember { booleanArrayOf(true) }

    LaunchedEffect(hintTick) {
        hintVisible = true
        delay(3500)
        hintVisible = false
    }
    LaunchedEffect(error) {
        delay(50)
        runCatching { if (error == null) rootFr.requestFocus() else buttonFr.requestFocus() }
    }

    fun js(code: String) = webRef[0]?.evaluateJavascript(code, null)

    DisposableEffect(Unit) {
        onDispose {
            alive[0] = false
            webRef[0]?.let { w ->
                w.loadUrl("about:blank")
                (w.parent as? ViewGroup)?.removeView(w)
                w.destroy()
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFr)
            .onKeyEvent { e ->
                if (error != null) return@onKeyEvent false
                val down = e.type == KeyEventType.KeyDown
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause -> {
                        if (down) {
                            js("toggle()")
                            hintTick++
                        }
                        true
                    }
                    Key.DirectionLeft, Key.MediaRewind -> { if (down) { js("seek(-10)"); hintTick++ }; true }
                    Key.DirectionRight, Key.MediaFastForward -> { if (down) { js("seek(10)"); hintTick++ }; true }
                    Key.DirectionUp, Key.DirectionDown -> { if (down) hintTick++; true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    webRef[0] = this
                    isFocusable = false
                    isFocusableInTouchMode = false
                    setBackgroundColor(AndroidColor.BLACK)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    // Låt grafikkretsen rita videon – mindre ryckigt på TV-apparater med svag processor.
                    setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun onError(code: Int) {
                                main.post { if (alive[0]) error = code }
                            }

                            @JavascriptInterface
                            fun onState(state: Int) {
                                main.post {
                                    if (!alive[0]) return@post
                                    paused = state == 2
                                    if (state == 0) onExit() // trailern är slut
                                }
                            }
                        },
                        "Soffan",
                    )
                    // En riktig https-adress som bas behövs, annars vägrar YouTube spela (fel 152/153).
                    loadDataWithBaseURL(BASE_URL, playerHtml(youtubeId), "text/html", "utf-8", null)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        if ((hintVisible || paused) && error == null) {
            Column(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.8f), Color.Transparent)))
                    .padding(horizontal = 48.dp, vertical = 28.dp),
            ) {
                Text("Trailer · $title", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    (if (paused) "Pausad   ·   " else "") + "OK paus/spela   ·   ◀ ▶ spola 10 s   ·   Tillbaka stänger",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                )
            }
        }

        error?.let { code ->
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (code == 101 || code == 150) "Filmbolaget tillåter inte att trailern visas utanför YouTube."
                        else "Trailern kunde inte spelas här (fel $code).",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PrimaryButton(
                            "Öppna i YouTube",
                            onClick = { openInYouTube(context, youtubeId) },
                            modifier = Modifier.focusRequester(buttonFr),
                        )
                        PrimaryButton("Tillbaka", onClick = onExit)
                    }
                }
            }
        }
    }
}

private const val BASE_URL = "https://se.soffan.tv/"

private fun playerHtml(id: String): String = """
<!doctype html>
<html><head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
  html,body{margin:0;padding:0;background:#000;width:100%;height:100%;overflow:hidden}
  #p{position:fixed;top:0;left:0;width:100%;height:100%}
</style>
</head><body>
<div id="p"></div>
<script>
  var player = null;
  function onYouTubeIframeAPIReady() {
    player = new YT.Player('p', {
      width: '100%', height: '100%', videoId: '$id',
      playerVars: { autoplay: 1, controls: 0, rel: 0, modestbranding: 1, playsinline: 1,
                    iv_load_policy: 3, fs: 0, hl: 'sv', cc_lang_pref: 'sv', origin: '${BASE_URL.trimEnd('/')}' },
      events: {
        onReady: function(e) { e.target.playVideo(); },
        onError: function(e) { Soffan.onError(e.data); },
        onStateChange: function(e) { Soffan.onState(e.data); }
      }
    });
  }
  function toggle() {
    if (!player || !player.getPlayerState) return;
    if (player.getPlayerState() === 1) player.pauseVideo(); else player.playVideo();
  }
  function seek(d) {
    if (!player || !player.getCurrentTime) return;
    player.seekTo(Math.max(0, player.getCurrentTime() + d), true);
  }
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()

/** Öppnar trailern direkt i YouTube-appen för TV (inte bara YouTubes startsida). */
fun openInYouTube(context: Context, youtubeId: String, toastIfMissing: Boolean = true): Boolean {
    val url = Uri.parse("https://www.youtube.com/watch?v=$youtubeId")
    val attempts = listOfNotNull(
        Intent(Intent.ACTION_VIEW, url).setPackage("com.google.android.youtube.tv"),
        Intent(Intent.ACTION_VIEW, url).setPackage("com.google.android.youtube"),
        // Webbläsare bara när man uttryckligen bett om det (annars används appens egen spelare).
        if (toastIfMissing) Intent(Intent.ACTION_VIEW, url) else null,
    )
    for (intent in attempts) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: ActivityNotFoundException) {
            // prova nästa
        }
    }
    if (toastIfMissing) {
        android.widget.Toast.makeText(context, "YouTube-appen saknas på den här TV:n.", android.widget.Toast.LENGTH_LONG).show()
    }
    return false
}
