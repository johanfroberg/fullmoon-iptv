package se.soffan.tv.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import se.soffan.tv.AppViewModel
import se.soffan.tv.Nav
import se.soffan.tv.data.Config
import se.soffan.tv.data.Item
import se.soffan.tv.data.SourceType

// ---------------------------------------------------------------- laddning & fel

@Composable
fun LoadingScreen(message: String) {
    val t = rememberInfiniteTransition(label = "dots")
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(se.soffan.tv.BuildConfig.APP_NAME, color = Accent, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) { i ->
                    val a by t.animateFloat(
                        initialValue = 0.2f,
                        targetValue = 1f,
                        animationSpec = infiniteRepeatable(tween(600, delayMillis = i * 200, easing = LinearEasing), RepeatMode.Reverse),
                        label = "dot$i",
                    )
                    Box(Modifier.size(12.dp).alpha(a).background(Color.White, CircleShape))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(message, color = TextDim, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun ErrorScreen(message: String, onRetry: () -> Unit, onSettings: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(Modifier.width(620.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Något gick fel", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(message, color = TextSoft, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(28.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PrimaryButton("Försök igen", onRetry, Modifier.focusRequester(fr))
                PrimaryButton("Ändra inställningar", onSettings)
            }
        }
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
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

// ---------------------------------------------------------------- visa alla

@Composable
fun GridScreen(vm: AppViewModel, title: String, items: List<Item>, nav: Nav) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { fr.requestFocus() }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Text(
            title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 48.dp, top = 32.dp),
        )
        Text("${items.size} titlar", color = TextDim, modifier = Modifier.padding(start = 48.dp, top = 4.dp))
        ItemGrid(items, nav, Modifier.fillMaxSize(), firstFocus = fr, hideBroken = true)
    }
}

// ---------------------------------------------------------------- inställningar

@Composable
fun SetupScreen(
    initial: Config?,
    onSave: (Config) -> Unit,
    onCancel: (() -> Unit)?,
    onReloadAll: (() -> Unit)? = null,
    vm: AppViewModel? = null,
) {
    var type by remember { mutableStateOf(initial?.type ?: SourceType.XTREAM) }
    var server by remember { mutableStateOf(initial?.server.orEmpty()) }
    var user by remember { mutableStateOf(initial?.user.orEmpty()) }
    var pass by remember { mutableStateOf(initial?.pass.orEmpty()) }
    var m3u by remember { mutableStateOf(initial?.m3uUrl.orEmpty()) }
    var filter by remember { mutableStateOf(initial?.categoryFilter.orEmpty()) }
    var hideAdult by remember { mutableStateOf(initial?.hideAdult ?: true) }
    var languages by remember { mutableStateOf(initial?.languages ?: Config.DEFAULT_LANGUAGES) }
    var tmdbKey by remember { mutableStateOf(initial?.tmdbKey.orEmpty()) }
    var teams by remember { mutableStateOf(initial?.teams.orEmpty()) }
    var trailerInApp by remember { mutableStateOf(initial?.trailerInApp ?: false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val firstFr = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        delay(50)
        runCatching { firstFr.requestFocus() }
    }

    fun save() {
        val cfg = Config(
            type, server.trim(), user.trim(), pass, m3u.trim(), filter.trim(), hideAdult,
            languages = languages.trim(),
            tmdbKey = tmdbKey.trim(),
            teams = teams.trim(),
            trailerInApp = trailerInApp,
        )
        problem = when {
            type == SourceType.XTREAM && (cfg.server.isEmpty() || cfg.user.isEmpty() || cfg.pass.isEmpty()) ->
                "Fyll i server, användarnamn och lösenord."
            type == SourceType.M3U && cfg.m3uUrl.isEmpty() -> "Fyll i länken till spellistan."
            else -> null
        }
        if (problem == null) onSave(cfg)
    }

    Row(Modifier.fillMaxSize().background(Color.Black).padding(48.dp)) {
        Column(Modifier.weight(0.38f).padding(end = 40.dp)) {
            Text(se.soffan.tv.BuildConfig.APP_NAME, color = Accent, style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(16.dp))
            Text(
                "Lägg in uppgifterna från din IPTV-leverantör.",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(16.dp))
            PhoneSetupPanel(initial, onSave)
        }
        Column(
            Modifier
                .weight(0.62f)
                .verticalScroll(rememberScrollState()),
        ) {
            Text("Typ av källa", style = MaterialTheme.typography.labelLarge, color = TextDim)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Xtream Codes", type == SourceType.XTREAM, { type = SourceType.XTREAM }, Modifier.focusRequester(firstFr))
                Chip("M3U-länk", type == SourceType.M3U, { type = SourceType.M3U })
                Chip("Demo", type == SourceType.DEMO, { type = SourceType.DEMO })
            }
            Spacer(Modifier.height(20.dp))

            when (type) {
                SourceType.XTREAM -> {
                    TvTextField(server, { server = it }, "Server", placeholder = "http://exempel.com:8080", keyboardType = KeyboardType.Uri)
                    Spacer(Modifier.height(14.dp))
                    TvTextField(user, { user = it }, "Användarnamn")
                    Spacer(Modifier.height(14.dp))
                    TvTextField(pass, { pass = it }, "Lösenord", password = true)
                }
                SourceType.M3U -> {
                    TvTextField(m3u, { m3u = it }, "Länk till spellistan (.m3u / .m3u8)", placeholder = "http://…/get.php?…", keyboardType = KeyboardType.Uri)
                }
                SourceType.DEMO -> {
                    Text("Demoläget använder fritt tillgängliga testvideor. Inget konto behövs.", color = TextSoft)
                }
            }

            if (type != SourceType.DEMO) {
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    filter, { filter = it },
                    "Visa bara kategorier som börjar med (valfritt)",
                    placeholder = "t.ex. SE, EN",
                    imeAction = ImeAction.Done,
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    languages, { languages = it },
                    "Visa bara dessa språk (tomt = alla)",
                    placeholder = "SV, EN",
                )
                Text(
                    "Filmer och kategorier märkta med andra språk, t.ex. [CZ] eller DE -, döljs. Omärkta titlar visas alltid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    teams, { teams = it },
                    "Mina lag – får en egen knapp på startsidan (valfritt)",
                    placeholder = "t.ex. Timrå, Brynäs",
                )
                Spacer(Modifier.height(14.dp))
                TvTextField(
                    tmdbKey, { tmdbKey = it },
                    if (se.soffan.tv.BuildConfig.TMDB_KEY.isNotBlank()) "TMDB API-nyckel (valfritt – appen har en inbyggd)"
                    else "TMDB API-nyckel för topplistor (valfritt)",
                    placeholder = "Klistra in nyckeln från themoviedb.org",
                )
                Spacer(Modifier.height(14.dp))
                Chip(
                    if (hideAdult) "Dölj vuxenkategorier: PÅ" else "Dölj vuxenkategorier: AV",
                    selected = hideAdult,
                    onClick = { hideAdult = !hideAdult },
                )
            }

            Spacer(Modifier.height(14.dp))
            Chip(
                if (trailerInApp) "Trailers: inbyggd spelare" else "Trailers: YouTube-appen (smidigast)",
                selected = true,
                onClick = { trailerInApp = !trailerInApp },
            )

            problem?.let {
                Spacer(Modifier.height(14.dp))
                Text(it, color = Accent)
            }

            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PrimaryButton("Spara och anslut", onClick = { save() })
                if (onCancel != null) PrimaryButton("Avbryt", onClick = onCancel)
            }
            if (onReloadAll != null) {
                Spacer(Modifier.height(20.dp))
                PrimaryButton("↻  Ladda om allt", onClick = onReloadAll)
                Text(
                    "Hämtar kanaler, filmer, serier, TV-tablå och topplistor på nytt från början.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextDim,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (vm != null && se.soffan.tv.data.Updater.enabled) {
                Spacer(Modifier.height(20.dp))
                val upd = vm.update
                if (upd != null) {
                    PrimaryButton("⬇  Installera version ${upd.versionName}", onClick = vm::installUpdate)
                } else {
                    PrimaryButton("Sök efter uppdatering", onClick = { vm.checkForUpdate() })
                }
                vm.updateProgress?.let { p ->
                    Text(
                        if (p >= 0f) "Laddar ner … ${(p * 100).toInt()} %" else "Laddar ner …",
                        color = TextSoft,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                vm.updateMessage?.let {
                    Text(it, color = TextDim, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp))
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "${se.soffan.tv.BuildConfig.APP_NAME} ${se.soffan.tv.BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
            )
            Text(
                "Den här appen använder TMDB:s API men är inte godkänd eller certifierad av TMDB. " +
                    "Uppgifter om streamingtjänster: JustWatch via TMDB.",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

/** QR-kod: skanna med mobilen och fyll i uppgifterna där i stället för med fjärrkontrollen. */
@Composable
private fun PhoneSetupPanel(initial: Config?, onSave: (Config) -> Unit) {
    var url by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        runCatching {
            se.soffan.tv.data.PhoneSetupServer(initial) { cfg -> onSave(cfg) }.run { u ->
                url = u
                failed = u == null
            }
        }.onFailure { e ->
            if (e is kotlinx.coroutines.CancellationException) throw e
            failed = true
        }
    }
    val qr = remember(url) { url?.let { qrBitmap(it, 480) } }

    Text("📱  Ställ in med mobilen", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    when {
        qr != null -> {
            Box(
                Modifier
                    .size(200.dp)
                    .background(Color.White, androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .padding(10.dp),
            ) {
                androidx.compose.foundation.Image(
                    bitmap = qr,
                    contentDescription = "QR-kod för inställning",
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Skanna med mobilkameran och fyll i uppgifterna där. Mobilen måste vara på samma Wi-Fi som TV:n.",
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
            )
            Text(url.orEmpty(), style = MaterialTheme.typography.bodySmall, color = TextDim)
        }
        failed -> Text(
            "Hittar inget nätverk – anslut TV:n till Wi-Fi eller kabel för att kunna använda mobilen.",
            style = MaterialTheme.typography.bodySmall,
            color = TextDim,
        )
        else -> Text("Startar…", style = MaterialTheme.typography.bodySmall, color = TextDim)
    }
    Spacer(Modifier.height(12.dp))
    Text(
        "Eller fyll i till höger med fjärrkontrollen. Välj Demo för att prova med fria testfilmer.",
        style = MaterialTheme.typography.bodySmall,
        color = TextDim,
    )
}

internal fun qrBitmap(text: String, size: Int): androidx.compose.ui.graphics.ImageBitmap {
    val matrix = com.google.zxing.qrcode.QRCodeWriter().encode(
        text,
        com.google.zxing.BarcodeFormat.QR_CODE,
        size,
        size,
        mapOf(com.google.zxing.EncodeHintType.MARGIN to 1),
    )
    val pixels = IntArray(size * size) { i ->
        if (matrix.get(i % size, i / size)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    val bmp = android.graphics.Bitmap.createBitmap(pixels, size, size, android.graphics.Bitmap.Config.ARGB_8888)
    return bmp.asImageBitmap()
}

/** Visas efter en krasch: orsaken som QR-kod, så att den kan skickas vidare från mobilen. */
@Composable
fun CrashDialog(report: String, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler { onClose() }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(50)
        runCatching { fr.requestFocus() }
    }
    val qr = remember(report) { runCatching { qrBitmap(report, 520) }.getOrNull() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            if (qr != null) {
                androidx.compose.foundation.Image(qr, contentDescription = "Kraschrapport", modifier = Modifier.size(300.dp))
            }
            Column(Modifier.width(520.dp)) {
                Text("Appen stängdes oväntat förra gången", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Skanna QR-koden med mobilens kamera och skicka texten till den som har gjort appen – då går felet att rätta.",
                    color = TextSoft,
                )
                Spacer(Modifier.height(12.dp))
                Text(report.lines().drop(1).firstOrNull().orEmpty(), color = TextDim, style = MaterialTheme.typography.bodySmall, maxLines = 3)
                Spacer(Modifier.height(20.dp))
                PrimaryButton("Stäng", onClick = onClose, modifier = Modifier.focusRequester(fr))
            }
        }
    }
}

/** "Ny version finns" – visas på startsidan i vänversionen. */
@Composable
fun UpdateDialog(vm: AppViewModel, info: se.soffan.tv.data.UpdateInfo) {
    androidx.activity.compose.BackHandler { vm.dismissUpdate() }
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
        Column(Modifier.width(620.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Ny version av ${se.soffan.tv.BuildConfig.APP_NAME}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text("Version ${info.versionName}", color = TextDim)
            if (info.notes.isNotBlank()) {
                Spacer(Modifier.height(14.dp))
                Text(info.notes, color = TextSoft, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(22.dp))
            val progress = vm.updateProgress
            if (progress != null) {
                Text(
                    if (progress >= 0f) "Laddar ner … ${(progress * 100).toInt()} %" else "Laddar ner …",
                    color = TextSoft,
                )
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PrimaryButton("Uppdatera nu", onClick = vm::installUpdate, modifier = Modifier.focusRequester(fr))
                    PrimaryButton("Senare", onClick = vm::dismissUpdate)
                }
            }
            vm.updateMessage?.let {
                Spacer(Modifier.height(14.dp))
                Text(it, color = Accent, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Dina inställningar och Min lista finns kvar efter uppdateringen.",
                color = TextDim,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
