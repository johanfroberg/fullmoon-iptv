package se.soffan.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Fullmoon IPTV:s startanimation (≈ 3 s): gubben framför fullmånen blinkar, vänder sig om,
 * drar ner byxorna och vickar på stjärten. OK eller Tillbaka hoppar över.
 * Ritad i en 640 × 360-ruta som skalas till skärmen.
 */
@Composable
fun FullmoonSplash(onDone: () -> Unit) {
    val time = remember { Animatable(0f) }
    val fr = remember { FocusRequester() }
    val measurer = rememberTextMeasurer()
    BackHandler { onDone() }
    LaunchedEffect(Unit) {
        delay(30)
        runCatching { fr.requestFocus() }
        time.animateTo(END, tween((END * 1000).toInt(), easing = LinearEasing))
        onDone()
    }
    Canvas(
        Modifier
            .fillMaxSize()
            .focusRequester(fr)
            .focusable()
            .onKeyEvent { e ->
                if (e.type == KeyEventType.KeyUp) onDone()
                true
            },
    ) {
        val t = time.value
        // Bakgrund över hela skärmen, sedan scenen centrerad i 16:9
        drawRect(Color(0xFF070A18))
        val k = min(size.width / 640f, size.height / 360f)
        val dx = (size.width - 640f * k) / 2f
        val dy = (size.height - 360f * k) / 2f
        withTransform({
            translate(dx, dy)
            scale(k, k, pivot = Offset.Zero)
        }) {
            // Kameran åker in mellan skinkorna mot slutet
            val p = seg(t, ZOOM_START, ZOOM_START + 0.9f)
            val z = kotlin.math.exp(p * p * 6f)
            withTransform({ scale(z, z, pivot = Offset(202f, 252.5f)) }) {
                drawSky(t)
                drawFigure(t)
                drawSparkle(t)
            }
            drawSnow(t)
            drawTitle(t, measurer)
        }
        // Tona ut mot slutet
        val fade = seg(t, END - 0.4f, END)
        if (fade > 0f) drawRect(Color.Black, alpha = fade)
    }
}

private const val ZOOM_START = 3.05f
private const val END = 4.2f

// ---------------------------------------------------------------- färger

private val LINE = Color(0xFF2B1D16)
private val SKIN = Color(0xFFF5C9A5)
private val SKIN_SHADE = Color(0xFFE2A47E)
private val BUTT = Color(0xFFF8C3AC)
private val BUTT_SHADE = Color(0xFFE9A089)
private val BLUSH = Color(0xFFF08C7C)
private val HAIR = Color(0xFF4A3123)
private val HAIR_HI = Color(0xFF6B4632)
private val SHIRT = Color(0xFFFF6B3D)
private val SHIRT_SHADE = Color(0xFFD9542C)
private val JEANS = Color(0xFF3566B5)
private val JEANS_SHADE = Color(0xFF26508F)
private val STITCH = Color(0xFFE8B04A)
private val SHOE = Color(0xFF2B2B33)
private val SOLE = Color(0xFFF2F2F2)
private val BELT = Color(0xFF5A3A22)
private val MOUTH = Color(0xFF7A2E1E)
private val MOON = Color(0xFFFFF1B8)
private val CRATER = Color(0xFFF3E2A0)
private const val W = 2.6f
private val HAT = Color(0xFFD62828)
private val HAT_SHADE = Color(0xFFA81C1C)
private val GAP = Color(0xFF1A0E0B)

// ---------------------------------------------------------------- hjälpare

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun ease(x: Float) = 1f - (1f - clamp01(x)).pow(3)
private fun seg(t: Float, a: Float, b: Float) = clamp01((t - a) / (b - a))

private val pathCache = HashMap<String, Path>()
private val parser = PathParser()

/** SVG-sökväg → Path. Fasta former sparas, de som rör sig byggs om varje bild. */
private fun path(d: String, cache: Boolean = true): Path =
    if (cache) pathCache.getOrPut(d) { parser.parsePathString(d).toPath() }
    else parser.parsePathString(d).toPath()

private val lineStroke = Stroke(W, cap = StrokeCap.Round, join = StrokeJoin.Round)

/** Fylld form med kontur. */
private fun DrawScope.o(d: String, fill: Color, cache: Boolean = true) {
    val p = path(d, cache)
    drawPath(p, fill)
    drawPath(p, LINE, style = lineStroke)
}

/** Fylld form utan kontur (skuggor). */
private fun DrawScope.f(d: String, fill: Color, alpha: Float = 1f) = drawPath(path(d), fill, alpha = alpha)

/** Linje. */
private fun DrawScope.l(d: String, color: Color = LINE, width: Float = W, alpha: Float = 1f, cache: Boolean = true) =
    drawPath(path(d, cache), color, alpha = alpha, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))

// ---------------------------------------------------------------- himmel och måne

private fun DrawScope.drawSky(t: Float) {
    drawRect(
        Brush.radialGradient(
            listOf(Color(0xFF1B2550), Color(0xFF070A18)),
            center = Offset(0.35f * 640f, 0.45f * 360f),
            radius = 0.8f * 640f,
        ),
        size = Size(640f, 360f),
    )
    fun star(x: Float, y: Float, r: Float, ph: Float) =
        drawCircle(Color.White, r, Offset(x, y), alpha = 0.4f + 0.6f * abs(sin(t * 2.5f + ph)))
    star(60f, 50f, 1.6f, 0f); star(520f, 40f, 1.4f, 1f); star(590f, 120f, 1.8f, 2f)
    star(420f, 300f, 1.2f, 3f); star(110f, 300f, 1.4f, 4f); star(470f, 90f, 1.1f, 5f)

    val glow = if (t > 1.5f) 0.35f + 0.15f * sin(t * 6f) else 0.25f * seg(t, 0f, 0.6f)
    drawCircle(
        Brush.radialGradient(listOf(MOON.copy(alpha = glow), MOON.copy(alpha = 0f)), center = Offset(200f, 175f), radius = 165f),
        radius = 165f,
        center = Offset(200f, 175f),
    )
    drawCircle(MOON, 118f, Offset(200f, 175f))
    drawCircle(CRATER, 14f, Offset(150f, 120f))
    drawCircle(CRATER, 11f, Offset(262f, 225f))
    drawCircle(CRATER, 7f, Offset(250f, 105f))
}

private fun DrawScope.drawSparkle(t: Float) {
    if (t <= 1.55f || t >= 2.7f) return
    val k = seg(t, 1.55f, 2.0f)
    val a = 1f - seg(t, 2.3f, 2.7f)
    withTransform({
        translate(262f + 12f * k, 262f - 20f * k)
        scale(0.6f + 0.5f * k, 0.6f + 0.5f * k, pivot = Offset.Zero)
    }) {
        drawPath(path("M0 -12 L3 -3 L12 0 L3 3 L0 12 L-3 3 L-12 0 L-3 -3 Z"), Color(0xFFFFE27A), alpha = a)
    }
}

private fun DrawScope.drawTitle(t: Float, measurer: androidx.compose.ui.text.TextMeasurer) {
    val a = ease(seg(t, 1.6f, 2.3f)) * (1f - seg(t, ZOOM_START - 0.1f, ZOOM_START + 0.2f))
    if (a <= 0f) return
    val shift = 20f * (1f - ease(seg(t, 1.6f, 2.3f)))
    val big = measurer.measure(
        "God jul",
        TextStyle(color = Color.White, fontSize = 52f.toSp(), fontWeight = FontWeight.Black),
    )
    val mid = measurer.measure(
        "& gott nytt år!",
        TextStyle(color = SHIRT, fontSize = 30f.toSp(), fontWeight = FontWeight.Bold),
    )
    val small = measurer.measure(
        "Fullmoon IPTV",
        TextStyle(color = Color(0xFFB8B8C8), fontSize = 15f.toSp(), fontWeight = FontWeight.Bold, letterSpacing = 4f.toSp()),
    )
    drawText(big, topLeft = Offset(350f + shift, 165f - big.firstBaseline), alpha = a)
    drawText(mid, topLeft = Offset(352f + shift, 207f - mid.firstBaseline), alpha = a)
    drawText(small, topLeft = Offset(354f + shift, 240f - small.firstBaseline), alpha = a)
}

/** Snö som faller hela tiden. */
private fun DrawScope.drawSnow(t: Float) {
    for (i in 0 until 70) {
        val speed = 18f + (i * 37 % 40)
        val y = ((i * 53 % 360) + t * speed) % 380f - 10f
        val x = (i * 97 % 640) + sin(t * 1.4f + i) * 6f
        drawCircle(Color.White, 1f + (i % 3) * 0.7f, Offset(x, y), alpha = 0.75f)
    }
}

// ---------------------------------------------------------------- gubben (ruta 200 × 260)

private const val JEANS_P = "M64 146 L136 146 L139 232 L106 232 L101 192 L99 192 L94 232 L61 232 Z"
private const val THIGHS = "M66 160 L134 160 L134 232 L104 232 L100 196 L96 232 L66 232 Z"
private const val SHIRT_P = "M72 90 Q100 82 128 90 L148 102 L142 124 L133 121 L134 150 Q100 157 66 150 L67 121 L58 124 L52 102 Z"
private const val HEAD = "M100 20 C122 20 132 36 132 54 C132 74 118 86 100 86 C82 86 68 74 68 54 C68 36 78 20 100 20 Z"
private const val HAIR_FRONT = "M68 50 C64 26 84 12 102 16 C110 8 128 14 132 30 C136 38 134 46 132 50 C128 40 122 36 116 38 C110 30 98 30 92 36 C86 32 78 34 74 42 C71 44 69 47 68 50 Z"
private const val HAIR_BACK = "M67 56 C62 26 82 14 100 15 C120 14 138 26 133 56 C132 66 127 74 120 78 C112 74 88 74 80 78 C73 74 68 66 67 56 Z"

private fun DrawScope.drawFigure(t: Float) {
    val turn = seg(t, 0.6f, 1.0f)
    val sx = if (turn < 0.5f) 1f - turn * 2f else (turn - 0.5f) * 2f
    val back = turn >= 0.5f
    val drop = 46f * ease(seg(t, 1.05f, 1.5f))
    val wig = if (t > 1.5f && t < 2.7f) sin((t - 1.5f) * 18f) * 6f * (1f - seg(t, 2.2f, 2.7f)) else 0f
    val bounce = if (t < 0.5f) -40f * (1f - ease(t / 0.5f)) else 0f
    val wink = t > 0.28f && t < 0.52f
    val wy = 146f + drop // byxlinningen

    withTransform({
        translate(110f, 98f + bounce)
        scale(0.92f, 0.92f, pivot = Offset.Zero)
        translate(100f, 0f)
        scale(max(sx, 0.02f), 1f, pivot = Offset.Zero)
        translate(-100f, 0f)
    }) {
        // ben och skor
        if (back) {
            o(THIGHS, SKIN)
            f("M66 160 L76 160 L74 232 L66 232 Z", SKIN_SHADE, 0.6f)
        }
        o("M60 230 C58 242 62 248 74 248 L96 248 C100 248 100 242 96 238 L94 230 Z", SHOE)
        o("M140 230 C142 242 138 248 126 248 L104 248 C100 248 100 242 104 238 L106 230 Z", SHOE)
        f("M61 244 L98 244 L98 249 L64 249 Z", SOLE)
        f("M139 244 L102 244 L102 249 L136 249 Z", SOLE)

        // stjärten
        if (back) {
            // Särar på skinkorna – ett mörkt hål öppnar sig, och kameran åker in i det
            val spread = ease(seg(t, 2.45f, 2.95f))
            rotate(wig, pivot = Offset(100f, 170f)) {
                if (spread > 0f) {
                    val w = 4f + 30f * spread
                    val h = 8f + 30f * spread
                    drawOval(GAP, Offset(100f - w / 2f, 168f - h / 2f), Size(w, h))
                    drawOval(Color.Black, Offset(100f - w / 3f, 168f - h / 3f), Size(w * 2f / 3f, h * 2f / 3f))
                }
                withTransform({
                    translate(-14f * spread, 0f)
                    rotate(-7f * spread, pivot = Offset(100f, 186f))
                }) {
                    o("M100 148 C86 145 66 150 65 170 C64 190 86 196 100 186 Z", BUTT)
                    f("M100 186 C90 192 74 190 68 180 C78 188 92 186 100 180 Z", BUTT_SHADE, 0.7f)
                    l("M78 158 C82 154 88 153 92 154", Color.White, 3f, 0.7f)
                    drawOval(BLUSH, Offset(73f, 172f), Size(14f, 8f), alpha = 0.35f)
                }
                withTransform({
                    translate(14f * spread, 0f)
                    rotate(7f * spread, pivot = Offset(100f, 186f))
                }) {
                    o("M100 148 C114 145 134 150 135 170 C136 190 114 196 100 186 Z", BUTT)
                    f("M100 186 C110 192 126 190 132 180 C122 188 108 186 100 180 Z", BUTT_SHADE, 0.7f)
                    l("M108 154 C112 153 118 154 122 158", Color.White, 3f, 0.7f)
                    drawOval(BLUSH, Offset(113f, 172f), Size(14f, 8f), alpha = 0.35f)
                }
            }
        }

        // jeansen – klipps vid linningen när de åker ner
        clipRect(left = 40f, top = wy, right = 160f, bottom = wy + 120f) {
            o(JEANS_P, JEANS)
            f("M64 146 L76 146 L72 232 L61 232 Z", JEANS_SHADE, 0.55f)
            f("M128 146 L136 146 L139 232 L129 232 Z", JEANS_SHADE, 0.55f)
            l("M83 150 L80 230", STITCH, 1.4f, 0.8f)
            l("M117 150 L120 230", STITCH, 1.4f, 0.8f)
            l("M62 222 L96 222", JEANS_SHADE, 3f)
            l("M104 222 L138 222", JEANS_SHADE, 3f)
            if (back) {
                o("M72 ${wy + 12} L92 ${wy + 12} L91 ${wy + 28} L82 ${wy + 32} L73 ${wy + 28} Z", JEANS, cache = false)
                o("M108 ${wy + 12} L128 ${wy + 12} L127 ${wy + 28} L118 ${wy + 32} L109 ${wy + 28} Z", JEANS, cache = false)
                if (drop > 4f) {
                    l("M68 ${wy + 9} Q84 ${wy + 15} 98 ${wy + 9}", JEANS_SHADE, 2f, cache = false)
                    l("M102 ${wy + 9} Q116 ${wy + 15} 132 ${wy + 9}", JEANS_SHADE, 2f, cache = false)
                }
            } else {
                l("M100 152 L100 186", JEANS_SHADE, 2f)
                l("M66 156 Q78 158 82 150", JEANS_SHADE, 2f)
                l("M134 156 Q122 158 118 150", JEANS_SHADE, 2f)
            }
        }
        // bälte
        o("M62 ${wy - 2} L138 ${wy - 2} L138 ${wy + 6} L62 ${wy + 6} Z", BELT, cache = false)
        if (!back) o("M94 ${wy - 3} L106 ${wy - 3} L106 ${wy + 7} L94 ${wy + 7} Z", STITCH, cache = false)

        // tröjan
        o(SHIRT_P, SHIRT)
        f("M67 132 Q100 140 133 132 L134 150 Q100 157 66 150 Z", SHIRT_SHADE, 0.5f)
        l("M67 121 L66 108", SHIRT_SHADE, 2f)
        l("M133 121 L134 108", SHIRT_SHADE, 2f)
        if (back) l("M90 110 Q100 116 110 110", SHIRT_SHADE, 2f, 0.8f)

        // armarna
        val handY = if (back) wy + 2f else 146f
        val elbowY = if (back) min(handY - 16f, 150f) else 138f
        val armL = "M58 120 Q${if (back) 50 else 38} $elbowY 64 $handY"
        val armR = "M142 120 Q${if (back) 150 else 162} $elbowY 136 $handY"
        l(armL, LINE, 14f, cache = false); l(armL, SKIN, 9f, cache = false)
        l(armR, LINE, 14f, cache = false); l(armR, SKIN, 9f, cache = false)
        o("M58 ${handY - 6} C66 ${handY - 9} 72 ${handY - 3} 70 ${handY + 3} C68 ${handY + 8} 60 ${handY + 8} 57 ${handY + 3} Z", SKIN, cache = false)
        o("M142 ${handY - 6} C134 ${handY - 9} 128 ${handY - 3} 130 ${handY + 3} C132 ${handY + 8} 140 ${handY + 8} 143 ${handY + 3} Z", SKIN, cache = false)
        o("M52 102 L58 124 L67 121 L66 106 Z", SHIRT)
        o("M148 102 L142 124 L133 121 L134 106 Z", SHIRT)

        // huvudet
        o("M91 76 L109 76 L110 92 Q100 96 90 92 Z", SKIN)
        f("M91 82 L109 82 L110 92 Q100 96 90 92 Z", SKIN_SHADE, 0.6f)
        o("M70 50 C62 48 60 60 64 64 C66 66 69 66 71 64 Z", SKIN)
        o("M130 50 C138 48 140 60 136 64 C134 66 131 66 129 64 Z", SKIN)
        o(HEAD, SKIN)
        if (back) {
            o(HAIR_BACK, HAIR)
            l("M86 30 Q92 42 90 60", HAIR_HI, 2.4f)
            l("M108 26 Q114 42 112 62", HAIR_HI, 2.4f)
            l("M98 22 Q100 40 100 66", HAIR_HI, 2f)
            drawSantaHat()
        } else {
            o(HAIR_FRONT, HAIR)
            l("M92 22 Q98 18 104 22", HAIR_HI, 2.4f)
            drawSantaHat()
            l("M80 40 Q87 35 94 39", LINE, 3f)
            l("M106 39 Q113 35 120 40", LINE, 3f)
            if (wink) {
                l("M81 50 Q87 45 93 50", LINE, 3f)
            } else {
                o("M87 43 C92 43 94 48 94 51 C94 55 91 57 87 57 C83 57 80 55 80 51 C80 47 82 43 87 43 Z", Color.White)
                drawCircle(LINE, 3.4f, Offset(89f, 51f))
                drawCircle(Color.White, 1.1f, Offset(90f, 49.5f))
            }
            o("M113 43 C118 43 120 47 120 51 C120 55 117 57 113 57 C109 57 106 55 106 51 C106 48 108 43 113 43 Z", Color.White)
            drawCircle(LINE, 3.4f, Offset(111f, 51f))
            drawCircle(Color.White, 1.1f, Offset(112f, 49.5f))
            l("M100 54 Q104 60 99 63", SKIN_SHADE, 2.6f)
            o("M84 67 Q100 84 116 67 Q100 72 84 67 Z", MOUTH)
            f("M87 68.5 Q100 72.5 113 68.5 L112 71 Q100 75 88 71 Z", Color.White)
            drawOval(BLUSH, Offset(72f, 60.5f), Size(12f, 7f), alpha = 0.45f)
            drawOval(BLUSH, Offset(116f, 60.5f), Size(12f, 7f), alpha = 0.45f)
        }
    }
}

/** Tomteluva (i gubbens koordinater, sitter på huvudet). */
private fun DrawScope.drawSantaHat() {
    o("M68 28 C66 8 92 -6 118 -2 C136 1 150 12 158 30 C150 21 140 19 132 24 Z", HAT)
    f("M120 0 C136 3 150 13 158 30 C150 21 141 18 134 22 C134 12 128 4 120 0 Z", HAT_SHADE, 0.6f)
    o("M63 22 Q100 11 137 22 L137 33 Q100 22 63 33 Z", Color.White)
    drawCircle(Color.White, 8f, Offset(158f, 31f))
    drawCircle(LINE, 8f, Offset(158f, 31f), style = lineStroke)
}
