package se.soffan.tv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import kotlinx.coroutines.delay
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import androidx.tv.material3.darkColorScheme
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest

val Accent = Color(0xFFFF6B3D)
val CardBg = Color(0xFF1C1C21)
val TextDim = Color(0xFFB4B4BC)
val TextSoft = Color(0xFFDDDDE2)

@Composable
fun SoffanTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent,
            onPrimary = Color.White,
            background = Color.Black,
            surface = CardBg,
            onSurface = Color.White,
        ),
    ) {
        CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
    }
}

/** Håller det fokuserade elementet på en fast position – som på Netflix. */
@OptIn(ExperimentalFoundationApi::class)
class PivotSpec(private val pivotPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - pivotPx
}

private fun placeholderBrush(title: String): Brush {
    val hue = Math.floorMod(title.hashCode(), 360).toFloat()
    return Brush.linearGradient(
        listOf(Color.hsv(hue, 0.55f, 0.42f), Color.hsv((hue + 40f) % 360f, 0.6f, 0.18f)),
    )
}

/** Bildadresser som inte gick att ladda. Används för att dölja titlar utan fungerande bild. */
object BrokenImages {
    // Compose-state: kort vars bild inte laddar försvinner direkt ur raderna.
    private val map = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    fun add(url: String) {
        if (url !in map) map[url] = true
    }

    /**
     * Döljer bara kortet om bilden verkligen saknas (servern svarar t.ex. 404 eller filen är trasig).
     * Nätverksfel – långsam uppkoppling, tidsgräns, blockerad bildserver – räknas inte:
     * då visas kortet med reservgrafik i stället för att försvinna.
     */
    fun report(url: String, error: Throwable) {
        val definitive = when (error) {
            is coil.network.HttpException -> error.response.code in 400..499
            is java.io.IOException -> false
            else -> true // t.ex. en fil som inte går att avkoda som bild
        }
        if (definitive) add(url)
    }
    operator fun contains(url: String?): Boolean = url != null && map.containsKey(url)
}

/** Bild med snygg reservgrafik (titel på färgad bakgrund) om bilden saknas eller inte laddar. */
@Composable
fun RemoteImage(url: String?, title: String, modifier: Modifier = Modifier, fit: Boolean = false) {
    val context = LocalContext.current
    // Redan förladdad bild → visa den direkt utan att reservgrafiken blinkar förbi.
    var loaded by remember(url) {
        mutableStateOf(!url.isNullOrBlank() && context.imageLoader.memoryCache?.get(MemoryCache.Key(url)) != null)
    }
    Box(
        modifier.background(if (loaded && fit) Brush.verticalGradient(listOf(Color(0xFF2B2B33), Color(0xFF1C1C22))) else placeholderBrush(title)),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                title,
                modifier = Modifier.padding(10.dp),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
            )
        }
        if (!url.isNullOrBlank()) {
            val ctx = LocalContext.current
            AsyncImage(
                model = remember(url) { ImageRequest.Builder(ctx).data(url).crossfade(false).build() },
                contentDescription = title,
                contentScale = if (fit) ContentScale.Fit else ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { BrokenImages.report(url, it.result.throwable) },
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (fit) Modifier.padding(horizontal = 24.dp, vertical = 16.dp) else Modifier),
            )
        }
    }
}

/** Ett kort (affisch eller bred bild) som förstoras och får vit ram när det har fokus. */
@Composable
fun MediaCard(
    title: String,
    image: String?,
    width: Dp,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fit: Boolean = false,
    caption: String? = null,
    progress: Float? = null,
    onFocused: () -> Unit = {},
) {
    val shape = RoundedCornerShape(8.dp)
    Column(modifier.width(width)) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(width, height)
                .onFocusChanged { if (it.hasFocus) onFocused() },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = ClickableSurfaceDefaults.border(
                focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = shape),
            ),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = CardBg,
                focusedContainerColor = CardBg,
                contentColor = Color.White,
                focusedContentColor = Color.White,
            ),
        ) {
            Box(Modifier.fillMaxSize()) {
                RemoteImage(image, title, Modifier.fillMaxSize(), fit = fit)
                if (progress != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Color(0x66FFFFFF)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                                .background(Accent),
                        )
                    }
                }
            }
        }
        if (caption != null) {
            Text(
                caption,
                modifier = Modifier.padding(top = 8.dp, start = 2.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = TextDim,
            )
        }
    }
}

@Composable
fun SeeAllCard(count: Int, width: Dp, height: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.size(width, height),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = shape)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0xFF26262D),
            focusedContainerColor = Color(0xFF34343D),
            contentColor = Color.White,
            focusedContentColor = Color.White,
        ),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Visa alla", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text("$count titlar", style = MaterialTheme.typography.bodySmall, color = TextDim)
        }
    }
}

/** Knapp/flik som blir vit när den har fokus. */
@Composable
fun Chip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(50)
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (selected) Color(0x33FFFFFF) else Color.Transparent,
            contentColor = if (selected) Color.White else TextDim,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

/** Rund knapp med bara en ikon, t.ex. kugghjulet för Inställningar. */
@Composable
fun IconChip(
    icon: Int,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(38.dp),
        shape = ClickableSurfaceDefaults.shape(CircleShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = TextDim,
            focusedContainerColor = Color.White,
            focusedContentColor = Color.Black,
        ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            androidx.tv.material3.Icon(
                painter = androidx.compose.ui.res.painterResource(icon),
                contentDescription = description,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * Textfält för fjärrkontroll. Man bläddrar förbi fältet utan att tangentbordet öppnas;
 * OK öppnar det. Enter/Nästa/Klar på tangentbordet stänger det och går vidare till nästa fält,
 * Tillbaka stänger det och stannar kvar.
 */
@Composable
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Next,
    onIme: () -> Unit = {},
    /** Öppna tangentbordet direkt när fältet får fokus första gången (t.ex. sökrutan). */
    startEditing: Boolean = false,
) {
    var editing by remember { mutableStateOf(false) }
    var outerFocused by remember { mutableStateOf(false) }
    // Vad som ska hända när tangentbordet stängts: 0 = inget, 1 = stanna på fältet, 2 = gå till nästa
    var after by remember { mutableIntStateOf(0) }
    var autoStarted by remember { mutableStateOf(false) }
    // Textrutan rapporterar "inte fokuserad" direkt när den skapas – det får inte avsluta redigeringen.
    var fieldHadFocus by remember { mutableStateOf(false) }
    val outerFr = remember { FocusRequester() }
    val fieldFr = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val shape = RoundedCornerShape(8.dp)

    fun finish(moveNext: Boolean) {
        if (!editing) return
        keyboard?.hide()
        editing = false
        after = if (moveNext) 2 else 1
    }

    LaunchedEffect(editing) {
        if (editing) {
            fieldHadFocus = false
            delay(30)
            runCatching { fieldFr.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(after) {
        if (after == 0) return@LaunchedEffect
        delay(30)
        runCatching { outerFr.requestFocus() }
        if (after == 2) focusManager.moveFocus(FocusDirection.Down)
        after = 0
    }
    LaunchedEffect(outerFocused) {
        if (startEditing && outerFocused && !autoStarted) {
            autoStarted = true
            editing = true
        }
    }

    Column(modifier) {
        if (label.isNotEmpty()) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = TextDim, modifier = Modifier.padding(bottom = 6.dp))
        }
        Surface(
            onClick = { editing = true },
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(outerFr)
                .onFocusChanged { outerFocused = it.isFocused },
            shape = ClickableSurfaceDefaults.shape(shape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = Color(0xFF24242A),
                focusedContainerColor = Color(0xFF2E2E36),
                contentColor = Color.White,
                focusedContentColor = Color.White,
            ),
            border = ClickableSurfaceDefaults.border(
                border = Border(BorderStroke(2.dp, if (editing) Accent else Color(0xFF3A3A44)), shape = shape),
                focusedBorder = Border(BorderStroke(2.dp, Color.White), shape = shape),
            ),
        ) {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                if (editing) {
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 18.sp),
                        cursorBrush = SolidColor(Accent),
                        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (password) KeyboardType.Password else keyboardType,
                            imeAction = imeAction,
                        ),
                        keyboardActions = KeyboardActions(onAny = {
                            onIme()
                            finish(moveNext = imeAction == ImeAction.Next || imeAction == ImeAction.Search)
                        }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(fieldFr)
                            .onPreviewKeyEvent { e ->
                                val key = e.nativeKeyEvent.keyCode
                                when {
                                    // Tillbaka (när tangentbordet redan är stängt) eller Enter på ett fysiskt tangentbord
                                    e.type == KeyEventType.KeyUp && key == android.view.KeyEvent.KEYCODE_BACK -> {
                                        finish(moveNext = false); true
                                    }
                                    e.type == KeyEventType.KeyUp &&
                                        (key == android.view.KeyEvent.KEYCODE_ENTER || key == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) -> {
                                        onIme(); finish(moveNext = imeAction != ImeAction.Done); true
                                    }
                                    else -> false
                                }
                            }
                            .onFocusChanged {
                                if (it.isFocused) {
                                    fieldHadFocus = true
                                } else if (fieldHadFocus && editing) {
                                    // Markören flyttades bort från fältet med fjärrkontrollen
                                    fieldHadFocus = false
                                    editing = false
                                }
                            },
                    )
                } else {
                    val shown = if (password) "•".repeat(value.length) else value
                    Text(
                        if (shown.isEmpty()) placeholder.ifEmpty { " " } else shown,
                        color = if (shown.isEmpty()) Color(0xFF77777F) else Color.White,
                        fontSize = 18.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
