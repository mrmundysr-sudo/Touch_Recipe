package com.mundymorning.touchrecipe.ui.art

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.mundymorning.touchrecipe.data.ThemeMode
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** The colours of a recipe page. Every theme has its own paper, so the long pages follow it like the rest of the app. */
@Immutable
data class PaperColors(
    val page: Color, val card: Color, val lifted: Color, val fiber: Color,
    val heading: Color, val ink: Color, val soft: Color, val accent: Color, val rule: Color, val line: Color,
    /** Fill and words of the main button, of the quieter one, and of small round controls. */
    val button: Color, val onButton: Color, val green: Color, val onGreen: Color,
    val sage: Color, val apricot: Color, val butter: Color, val error: Color, val dark: Boolean,
)

val LightPaper = PaperColors(
    page = Color(0xFFF3EBDB), card = Color(0xFFFAF3E5), lifted = Color(0xFFFFFAF0), fiber = Color(0xFFFFFDF7),
    heading = Color(0xFF17392B), ink = Color(0xFF2A2118), soft = Color(0xFF5E5145), accent = Color(0xFFB93719), rule = Color(0xFFB58A3C), line = Color(0xFFD9CBB0),
    button = Color(0xFFC63D22), onButton = Color(0xFFFFF8EC), green = Color(0xFF1F4D3A), onGreen = Color(0xFFF6EBD6),
    sage = Color(0xFFDDE4CB), apricot = Color(0xFFF6DDB8), butter = Color(0xFFF2DE9F), error = Color(0xFFA8261C), dark = false,
)
val DarkPaper = PaperColors(
    page = Color(0xFF17211B), card = Color(0xFF212E27), lifted = Color(0xFF2A3931), fiber = Color(0xFF3C4C42),
    heading = Color(0xFFF3E7CF), ink = Color(0xFFF1E6D0), soft = Color(0xFFC9BDA5), accent = Color(0xFFFF9B7A), rule = Color(0xFFB8954F), line = Color(0xFF3B4A40),
    button = Color(0xFFC4452B), onButton = Color(0xFFFFF8EC), green = Color(0xFF3B7A5D), onGreen = Color(0xFFFFFFFF),
    sage = Color(0xFF2E4336), apricot = Color(0xFF4A3A26), butter = Color(0xFF4B4325), error = Color(0xFFFFB4AB), dark = true,
)
private val GardenPaper = LightPaper.copy(
    page = Color(0xFFE9F0E0), card = Color(0xFFF5F9EE), lifted = Color(0xFFFCFEF8), heading = Color(0xFF1C4429), ink = Color(0xFF14231A), soft = Color(0xFF465A4B),
    line = Color(0xFFC6D5BC), sage = Color(0xFFD0E2C2), rule = Color(0xFF7C9440), green = Color(0xFF2E6B3F), onGreen = Color.White,
)
private val HarvestPaper = LightPaper.copy(
    page = Color(0xFFFAE9CF), card = Color(0xFFFFF5E5), lifted = Color(0xFFFFFBF2), heading = Color(0xFF6D260D), ink = Color(0xFF2E1A0B), soft = Color(0xFF66472B),
    line = Color(0xFFE6CBA0), sage = Color(0xFFE8E0BC), apricot = Color(0xFFF8D5A2), green = Color(0xFF7D3A12), onGreen = Color(0xFFFFF6E6),
)
private val BerryPaper = DarkPaper.copy(
    page = Color(0xFF241421), card = Color(0xFF34212F), lifted = Color(0xFF412B3C), fiber = Color(0xFF573C50), heading = Color(0xFFF9E3F1), ink = Color(0xFFF7E8F2), soft = Color(0xFFD9BED1),
    line = Color(0xFF523A4C), sage = Color(0xFF453248), apricot = Color(0xFF523727), green = Color(0xFF8A4A7B), rule = Color(0xFFC3A25E),
)

val LocalPaper = staticCompositionLocalOf { LightPaper }

fun paperFor(mode: ThemeMode, systemDark: Boolean) = when (mode) {
    ThemeMode.SYSTEM -> if (systemDark) DarkPaper else LightPaper
    ThemeMode.DARK -> DarkPaper; ThemeMode.LIGHT -> LightPaper
    ThemeMode.GARDEN -> GardenPaper; ThemeMode.HARVEST -> HarvestPaper; ThemeMode.BERRY -> BerryPaper
}

private fun grainBrush(tile: ImageBitmap?) = tile?.let { ShaderBrush(ImageShader(it, TileMode.Mirror, TileMode.Mirror)) }

/** Plain sheet of paper: its colour and the grain of the owner's own paper texture. */
fun Modifier.paper(color: Color, grain: Float = 0.42f): Modifier = composed {
    val tile = rememberPiece(Pieces.GRAIN)
    drawWithCache {
        val brush = grainBrush(tile)
        onDrawBehind { drawRect(color); if (brush != null) drawRect(brush, alpha = grain, blendMode = BlendMode.Overlay) }
    }
}

/** One waving, slightly ragged line of offsets along an edge; the same seed always tears the same way. */
private class Tear(seed: Int, private val amp: Float) {
    private val r = Random(seed)
    private val a = FloatArray(3) { r.nextFloat() * 2 * PI.toFloat() }
    private val f = floatArrayOf(0.011f + r.nextFloat() * 0.006f, 0.037f + r.nextFloat() * 0.02f, 0.11f + r.nextFloat() * 0.05f)
    fun at(x: Float) = amp * (0.42f * sin(x * f[0] + a[0]) + 0.26f * sin(x * f[1] + a[1]) + 0.12f * sin(x * f[2] + a[2]) + (r.nextFloat() - 0.5f) * 0.42f)
}

/** A sheet torn by hand. [amp] is how far the tear wanders; [corner] rounds the corners as worn paper does. */
class TornShape(private val seed: Int = 7, private val amp: Dp = 2.6.dp, private val corner: Dp = 12.dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline = Outline.Generic(path(size, density))
    fun path(size: Size, density: Density): Path = with(density) {
        val a = amp.toPx(); val step = max(2.5.dp.toPx(), 4f); val c = minOf(corner.toPx(), size.minDimension / 2.2f); val scale = 1f / this.density * 2.6f
        val w = size.width; val h = size.height; val p = Path(); var first = true
        fun to(x: Float, y: Float) { if (first) { p.moveTo(x, y); first = false } else p.lineTo(x, y) }
        val tears = List(4) { Tear(seed * 31 + it, a) }
        fun bend(cx: Float, cy: Float, from: Float, tear: Tear) {
            for (i in 0..8) { val ang = (from + 90f * i / 8f) * PI.toFloat() / 180f; val j = tear.at(i * 4f) * 0.4f; to(cx + kotlin.math.cos(ang) * (c - a + j), cy + sin(ang) * (c - a + j)) }
        }
        var x = c; while (x < w - c) { to(x, a + tears[0].at(x * scale)); x += step }
        bend(w - c, c, -90f, tears[0])
        var y = c; while (y < h - c) { to(w - a + tears[1].at(y * scale), y); y += step }
        bend(w - c, h - c, 0f, tears[1])
        x = w - c; while (x > c) { to(x, h - a + tears[2].at(x * scale)); x -= step }
        bend(c, h - c, 90f, tears[2])
        y = h - c; while (y > c) { to(a + tears[3].at(y * scale), y); y -= step }
        bend(c, c, 180f, tears[3])
        p.close(); p
    }
}

private fun DrawScope.softShadow(path: Path, lift: Float, color: Color) {
    // three faint copies read as one soft shadow and cost nothing to keep on screen while scrolling
    for (i in 1..3) translate(top = lift * i * 0.45f) { drawPath(path, color.copy(alpha = 0.055f)); drawPath(path, color.copy(alpha = 0.03f), style = Stroke(lift * i * 0.55f)) }
}

/** A torn piece of paper lying on the page: soft shadow, pale fibre along the tear, and grain. */
fun Modifier.tornPaper(color: Color, fiber: Color, seed: Int = 7, amp: Dp = 2.6.dp, corner: Dp = 12.dp, lift: Dp = 3.dp, grain: Float = 0.42f): Modifier = composed {
    val tile = rememberPiece(Pieces.GRAIN)
    drawWithCache {
        val outer = TornShape(seed, amp, corner).path(size, this)
        val inset = 1.6.dp.toPx()
        val inner = TornShape(seed + 3, amp * 0.8f, corner).path(Size(size.width - inset * 2, size.height - inset * 2), this)
        val brush = grainBrush(tile); val up = lift.toPx()
        onDrawBehind {
            if (up > 0) softShadow(outer, up, Color(0xFF3A2A14))
            drawPath(outer, fiber)
            translate(inset, inset) { drawPath(inner, color); if (brush != null) drawPath(inner, brush, alpha = grain, blendMode = BlendMode.Overlay) }
        }
    }
}

/** Gouache on card: a gently uneven hand-cut edge and colour that is never quite flat. */
fun Modifier.painted(color: Color, seed: Int = 11, corner: Dp = 14.dp, lift: Dp = 0.dp, strength: Float = 0.55f, pool: Float = 0.075f): Modifier = composed {
    val tile = rememberPiece(Pieces.GRAIN)
    drawWithCache {
        val shape = TornShape(seed, 1.1.dp, corner).path(size, this)
        val r = Random(seed); val brush = grainBrush(tile); val up = lift.toPx()
        // gouache dries a little deeper where it pools: soft lighter and darker patches without an edge
        val pools = List(max(2, (size.width / 90.dp.toPx()).toInt())) { i ->
            val c = Offset(size.width * r.nextFloat(), size.height * (0.1f + 0.8f * r.nextFloat())); val reach = max(size.height * (0.9f + r.nextFloat() * 0.6f), 1f)
            val tint = if (i % 2 == 0) Color.White.copy(alpha = pool) else Color(0xFF2A1A08).copy(alpha = pool)
            Brush.radialGradient(listOf(tint, tint.copy(alpha = 0f)), c, reach)
        }
        onDrawBehind {
            if (up > 0) softShadow(shape, up, Color(0xFF3A2A14))
            drawPath(shape, color)
            pools.forEach { drawPath(shape, it) }
            if (brush != null) drawPath(shape, brush, alpha = strength, blendMode = BlendMode.Overlay)
            drawPath(shape, Color.Black.copy(alpha = 0.10f), style = Stroke(1.dp.toPx()))
        }
    }
}

/** The bottom edge of a photograph, torn: the page's paper covers the last few pixels in a wandering line. */
fun Modifier.tornBottom(paper: Color, fiber: Color, seed: Int = 5, height: Dp = 26.dp): Modifier = composed {
    val tile = rememberPiece(Pieces.GRAIN)
    drawWithCache {
        val h = height.toPx(); val step = max(2.5.dp.toPx(), 4f); val scale = 1f / density * 2.6f; val t = Tear(seed, 3.dp.toPx()); val r = Random(seed + 1)
        val lean = (r.nextFloat() - 0.5f) * h * 0.4f; val phase = r.nextFloat() * 6f
        val line = ArrayList<Offset>(); var x = 0f
        while (x <= size.width + step) { line += Offset(x, size.height - h * 0.55f + lean * (x / size.width - 0.5f) + sin(x / size.width * 5.2f + phase) * h * 0.2f + t.at(x * scale)); x += step }
        fun below(dy: (Int) -> Float) = Path().apply { moveTo(line[0].x, line[0].y + dy(0)); for (i in 1 until line.size) lineTo(line[i].x, line[i].y + dy(i)); lineTo(size.width, size.height + 2f); lineTo(0f, size.height + 2f); close() }
        val torn = below { 0f }; val fibre = 2.4.dp.toPx(); val sheet = below { fibre * (0.6f + 0.8f * abs(sin(it * 0.9f + phase))) }; val shade = below { -2.dp.toPx() }
        val brush = grainBrush(tile)
        onDrawWithContent {
            drawContent()
            drawPath(shade, Color.Black.copy(alpha = 0.12f)); drawPath(torn, fiber); drawPath(sheet, paper); if (brush != null) drawPath(sheet, brush, alpha = 0.10f)
        }
    }
}

/** Paper colours of the current theme. */
val paperNow: PaperColors @Composable get() = LocalPaper.current

/** True when someone reads with much larger letters: pages then drop decorations and give words the whole width. */
val largeText: Boolean @Composable get() = LocalDensity.current.fontScale > 1.5f
