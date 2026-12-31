package com.mundymorning.touchrecipe.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.layout.layout
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.mundymorning.touchrecipe.ui.StartClock
import com.mundymorning.touchrecipe.ui.theme.LocalGlowGuide
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.sin

val LocalArt = staticCompositionLocalOf<ArtLoader> { error("ArtLoader not provided") }

/** Decides whether a page's first-load illumination should play (persisted by the app; always once in tests). */
interface GlowController { fun shouldPlay(page: String): Boolean; fun played(page: String) }
val LocalGlowController = staticCompositionLocalOf<GlowController> {
    object : GlowController { private val seen = HashSet<String>(); override fun shouldPlay(page: String) = page !in seen; override fun played(page: String) { seen += page } }
}

private val Gold = Color(0xFFFFD27A)

/** Layout helpers for placing code-rendered content inside the artwork. 1 design px = 1 px of the 841-wide artwork. */
class ArtScope(val page: ArtPageData, val widthPx: Float, val heightPx: Float, val density: Density, private val screenPx: Float = widthPx) {
    /** Screen pixels for one pixel of the artwork. */
    val k get() = widthPx / 841f
    val widthDp: Dp get() = with(density) { widthPx.toDp() }
    fun dp(designPx: Float): Dp = with(density) { (designPx * k).toDp() }
    fun sp(designPx: Float): TextUnit = (designPx * k / density.density).sp
    fun Modifier.region(r: NRect): Modifier = this
        .offset { androidx.compose.ui.unit.IntOffset((r.x * widthPx).toInt(), (r.y * heightPx).toInt()) }
        .size(with(density) { (r.w * widthPx).toDp() }, with(density) { (r.h * heightPx).toDp() })
    fun Modifier.region(name: String): Modifier = region(page.region(name))
    /** Laid on the picture in the middle of the screen, its lower edge at [y] of the artwork: it covers the same thing on every phone, whatever its bars and its shape. */
    fun Modifier.lyingAt(y: Float): Modifier = layout { it, _ ->
        val paper = it.measure(Constraints(maxWidth = minOf(widthPx, screenPx).toInt(), maxHeight = heightPx.toInt()))
        layout(paper.width, paper.height) { paper.place(((widthPx - paper.width) / 2).toInt(), (y * heightPx - paper.height).toInt()) }
    }
    fun region(name: String) = page.region(name)
}

/** The picture at an artwork path: at once when it is in memory, otherwise as soon as it has been read. */
@Composable
fun rememberArt(path: String): ImageBitmap? {
    val art = LocalArt.current
    val image by produceState(art.ready(path), path) { if (value == null) value = withContext(Dispatchers.IO) { art.read(path) } }
    return image
}

/** Where a page of artwork lies on this screen, in pixels. */
internal class ArtPlace(val x: Float, val y: Float, val w: Float, val h: Float)

/**
 * The artwork fills the screen, under the system bars too, as long as the part people need ([safe], in fractions of its
 * height) stays clear of them. Screens of another shape show all of it, with the same scene out of focus around it.
 */
internal fun placeArt(w: Float, h: Float, top: Float, bottom: Float, aspect: Float, safe: ClosedFloatingPointRange<Float>): ArtPlace {
    val span = safe.endInclusive - safe.start
    val artW = minOf(w, (h - top - bottom) / span * aspect); val artH = artW / aspect
    val lowest = h - bottom - safe.endInclusive * artH; val highest = top - safe.start * artH
    val wish = if (artH >= h) 0f else (h - artH) / 2
    return ArtPlace((w - artW) / 2, wish.coerceIn(minOf(highest, lowest), maxOf(highest, lowest)), artW, artH)
}

/** Lamp light: how the painted pages look when the app is dark. */
internal fun DrawScope.lampLight() {
    drawRect(Color(0xFFA9998A), blendMode = BlendMode.Multiply)
}

@Composable
fun ArtScreen(
    pageKey: String,
    title: String,
    modifier: Modifier = Modifier,
    enabled: (String) -> Boolean = { true },
    glowing: Set<String> = emptySet(),
    describe: (ArtTarget) -> String? = { null },
    /** Target ids whose artwork stays but whose touch handling is done by code-rendered content (e.g. a scrolling tab strip). */
    inert: Set<String> = emptySet(),
    safe: ClosedFloatingPointRange<Float> = 0f..1f,
    /** What this family's own day adds to the picture (a photograph on a card, the real month on a calendar). Drawn on the artwork, in its own 841-wide units, and lit like the rest of it. */
    dress: (DrawScope.() -> Unit)? = null,
    /** Drawn over the artwork and under everything that is written on it. */
    light: (DrawScope.() -> Unit)? = null,
    /** Name tags for the objects. They come with the guide glow, again whenever someone taps where nothing is, and stay when [namesStay]. */
    names: (@Composable ArtScope.() -> Unit)? = null,
    namesStay: Boolean = false,
    onTarget: (String) -> Unit,
    content: @Composable ArtScope.() -> Unit = {},
) {
    val art = LocalArt.current
    val page = remember(pageKey, inert) { art.manifest.page(pageKey).let { p -> if (inert.isEmpty()) p else p.copy(targets = p.targets.filter { it.id !in inert }) } }
    val reduced = LocalReducedMotion.current
    val dark = paperNow.dark
    val guide = LocalGlowGuide.current
    val controller = LocalGlowController.current
    val scope = rememberCoroutineScope()
    val onTargetState by rememberUpdatedState(onTarget)
    val enabledState by rememberUpdatedState(enabled)

    val glowTargets = remember(page) { page.targets.filter { it.glow } }
    val total = 520f + 120f * glowTargets.size
    val intro = remember(pageKey) { Animatable(0f) }
    var introPlaying by remember(pageKey) { mutableStateOf(false) }
    val clean = rememberArt(page.clean)
    val tags = remember(pageKey) { Animatable(0f) }
    var lost by remember(pageKey) { mutableIntStateOf(0) }   // taps on nothing: a person looking for something to touch
    LaunchedEffect(pageKey, guide, lost) {
        val first = guide && glowTargets.isNotEmpty() && controller.shouldPlay(pageKey)
        if (first || lost > 0) {
            withContext(Dispatchers.IO) { glowTargets.forEach { t -> t.layer?.let(art::read) } }
            if (names != null) launch { tags.animateTo(1f, tween(if (reduced) 0 else 320)) }
            introPlaying = true
            try { intro.snapTo(0f); intro.animateTo(1f, tween(if (reduced) 700 else total.toInt(), easing = LinearEasing)) } finally { introPlaying = false }
            if (first) controller.played(pageKey)
            if (names != null) { delay(4200); tags.animateTo(0f, tween(if (reduced) 0 else 600)) }
        } else withContext(Dispatchers.IO) { page.targets.forEach { t -> t.layer?.let(art::read) } }   // so the first touch is checked, and lights up, without a wait
    }
    val tap = remember(pageKey) { Animatable(0f) }
    var tapped by remember(pageKey) { mutableStateOf<String?>(null) }

    fun trigger(id: String) {
        if (!enabledState(id)) return
        scope.launch {
            tapped = id
            launch { tap.snapTo(1f); tap.animateTo(0f, tween(if (reduced) 250 else 520, easing = LinearEasing)) }
            delay(if (reduced) 0L else 130L)
            onTargetState(id)
        }
    }

    fun intensity(t: ArtTarget, index: Int): Float {
        var a = 0f
        if (introPlaying) {
            a = if (reduced) sin(PI * intro.value).toFloat() * 0.55f
            else { val local = ((intro.value * total - 120f * index) / 520f).coerceIn(0f, 1f); sin(PI * local).toFloat() }
        }
        if (tapped == t.id) a = maxOf(a, tap.value)
        if (t.id in glowing) a = maxOf(a, 0.7f)
        return a.coerceIn(0f, 1f)
    }

    BoxWithConstraints(modifier.fillMaxSize().background(Color(page.bg.toInt())).semantics { paneTitle = title }) {
        val density = LocalDensity.current
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val fullW = constraints.maxWidth.toFloat(); val fullH = constraints.maxHeight.toFloat()
        val top = bars.getTop(density).toFloat(); val bottom = bars.getBottom(density).toFloat()
        val place = remember(fullW, fullH, top, bottom, safe) { placeArt(fullW, fullH, top, bottom, art.manifest.aspect, safe) }
        val around = if (clean != null) art.blurred(page.clean) else null
        // a layer of its own: while something glows or gets the focus above it, the picture and all that hangs in it is not drawn anew
        Canvas(Modifier.fillMaxSize().graphicsLayer()) {
            if (clean != null) StartClock.mark("drawn $pageKey")
            drawArtPage(clean, around, place)
            if (clean != null) dress?.let { d -> withTransform({ translate(place.x, place.y); scale(place.w / 841f, place.w / 841f, Offset.Zero) }) { d() } }
            light?.invoke(this) ?: if (dark) lampLight() else Unit
            edgeShade(top, bottom)
        }
        // exactly as large as the picture, even where the picture is taller than the screen, so touches land on what is seen
        Box(Modifier.offset { IntOffset(place.x.toInt(), place.y.toInt()) }.wrapContentSize(Alignment.TopStart, unbounded = true).size(with(density) { place.w.toDp() }, with(density) { place.h.toDp() })) {
            val scopeObj = remember(page, place, density, fullW) { ArtScope(page, place.w, place.h, density, fullW) }
            // illumination
            Canvas(Modifier.fillMaxSize()) {
                page.targets.forEach { t ->
                    if (!t.glow) return@forEach
                    val a = intensity(t, glowTargets.indexOf(t))
                    if (a > 0.01f) glow(t, t.layer?.let { art.ready(it) }, a, reduced)
                }
            }
            // one tap layer: resolves whole physical objects (cutout alpha first, generous region second)
            Box(Modifier.fillMaxSize().pointerInput(page) {
                detectTapGestures { off -> art.resolve(page, off.x / size.width, off.y / size.height)?.let { trigger(it.id) } ?: run { lost++ } }
            })
            // accessibility + keyboard nodes (no pointer handling; the layer above resolves touches)
            page.targets.forEach { t ->
                var focused by remember { mutableStateOf(false) }
                val live = intensity(t, 0) > 0.05f
                // the touch area ends where the screen does, for anyone who finds their way by screen reader or keyboard
                val l = maxOf(t.hit.x * place.w, -place.x); val u = maxOf(t.hit.y * place.h, -place.y)
                val r = minOf((t.hit.x + t.hit.w) * place.w, fullW - place.x); val d = minOf((t.hit.y + t.hit.h) * place.h, fullH - place.y)
                Box(
                    Modifier
                        .offset { IntOffset(l.toInt(), u.toInt()) }
                        .size(with(density) { (r - l).coerceAtLeast(1f).toDp() }, with(density) { (d - u).coerceAtLeast(1f).toDp() })
                        .testTag("art:${t.id}")
                        .semantics(mergeDescendants = true) {
                            contentDescription = describe(t) ?: t.label
                            role = Role.Button
                            if (live) stateDescription = "Highlighted"
                            if (!enabledState(t.id)) disabled()
                            onClick(label = t.hint) { trigger(t.id); true }
                        }
                        .onFocusChanged { focused = it.isFocused }
                        .onKeyEvent { e ->
                            if (e.type == KeyEventType.KeyUp && (e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.Spacebar || e.key == Key.DirectionCenter)) { trigger(t.id); true } else false
                        }
                        .focusable()
                        .then(if (focused) Modifier.border(3.dp, Color.White, RoundedCornerShape(10.dp)).padding(3.dp).border(2.dp, Color(0xFF1F4D3A), RoundedCornerShape(8.dp)) else Modifier)
                )
            }
            if (names != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (namesStay) 1f else tags.value }.clearAndSetSemantics { }) { if (namesStay || tags.value > 0f || introPlaying) names(scopeObj) }
            scopeObj.content()
        }
    }
}

/** So much of a picture's height, from its top edge, shows nothing but background: no lettering, no buttons, no tip of a leaf. The iPhone app uses the same part. */
internal const val BARE_TOP = 0.0086f

/** The page itself, the same scene out of focus where the screen is wider. Where the screen goes on above or below it, its outermost rows are drawn out, so nothing painted is seen twice. */
internal fun DrawScope.drawArtPage(clean: ImageBitmap?, around: ImageBitmap?, at: ArtPlace) {
    if (clean == null) return
    val whole = IntSize(clean.width, clean.height)
    if (around != null && (at.x > 0.5f || at.y > 0.5f || at.y + at.h < size.height - 0.5f)) {
        val k = maxOf(size.width / around.width, size.height / around.height)
        val w = around.width * k; val h = around.height * k
        drawImage(around, dstOffset = IntOffset(((size.width - w) / 2).toInt(), ((size.height - h) / 2).toInt()), dstSize = IntSize(w.toInt() + 1, h.toInt() + 1), filterQuality = FilterQuality.High)
        if (at.x > 0.5f) drawRect(Color.Black.copy(alpha = 0.22f))
    }
    val dst = IntSize(at.w.toInt() + 1, at.h.toInt() + 1); val x = at.x.toInt(); val foot = at.y + at.h
    melting(at.x, at.w) {
        drawnOut(clean, BARE_TOP, x, at.y, dst.width)
        if (foot < size.height - 0.5f) withTransform({ scale(1f, -1f, Offset(0f, foot)) }) {
            val n = (clean.height * 0.0022f).toInt().coerceAtLeast(1); val rows = size.height - foot
            drawImage(clean, IntOffset(0, clean.height - n), IntSize(clean.width, n), IntOffset(x, (foot - rows).toInt()), IntSize(dst.width, rows.toInt() + 1), filterQuality = FilterQuality.High)
        }
        drawImage(clean, IntOffset.Zero, whole, IntOffset(x, at.y.toInt()), dst, filterQuality = FilterQuality.High)
    }
}

/** Above a picture that begins at [y]: its first rows (at most [bare] of its height), turned over and drawn out to the edge of the screen. The scene simply goes on, and nothing painted in it shows twice. */
internal fun DrawScope.drawnOut(img: ImageBitmap, bare: Float, x: Int, y: Float, w: Int) {
    if (y <= 0.5f) return
    val n = (y * img.width / w).toInt().coerceIn(1, (img.height * bare).toInt().coerceAtLeast(1))
    withTransform({ scale(1f, -1f, Offset(0f, y)) }) { drawImage(img, IntOffset.Zero, IntSize(img.width, n), IntOffset(x, y.toInt()), IntSize(w, y.toInt() + 1), filterQuality = FilterQuality.High) }
}

/** A little shade where the phone writes its clock, and under the navigation buttons on phones that have them, so both stay readable on the picture. */
internal fun DrawScope.edgeShade(top: Float, bottom: Float) {
    val black = Color.Black
    if (top > 0f) drawRect(Brush.verticalGradient(0f to black.copy(alpha = 0.42f), 0.55f to black.copy(alpha = 0.26f), 1f to Color.Transparent, startY = 0f, endY = top * 1.7f), size = androidx.compose.ui.geometry.Size(size.width, top * 1.7f))
    if (bottom > 36.dp.toPx()) drawRect(Brush.verticalGradient(0f to Color.Transparent, 0.5f to black.copy(alpha = 0.3f), 1f to black.copy(alpha = 0.46f), startY = size.height - bottom * 1.5f, endY = size.height), Offset(0f, size.height - bottom * 1.5f), androidx.compose.ui.geometry.Size(size.width, bottom * 1.5f))
}

/** On a screen wider than the picture its sides melt into what lies behind them, instead of ending at a line. */
internal fun DrawScope.melting(x: Float, w: Float, draw: DrawScope.() -> Unit) {
    if (x <= 1f) { draw(); return }
    // layer and mask reach past the picture on every side: a column of pixels the mask covers only in part stays behind as a bright line
    val over = 3f; val all = androidx.compose.ui.geometry.Rect(kotlin.math.floor(x) - over, -over, kotlin.math.ceil(x + w) + over, size.height + over)
    drawContext.canvas.saveLayer(all, androidx.compose.ui.graphics.Paint())
    draw()
    val soft = minOf(46.dp.toPx() / w, 0.2f)
    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, soft to Color.Black, 1f - soft to Color.Black, 1f to Color.Transparent, startX = x + 1f, endX = x + w - 1f), all.topLeft, all.size, blendMode = BlendMode.DstIn)
    drawContext.canvas.restore()
}

/** One object lighting up; drawn in the coordinates of the artwork's own box. */
internal fun DrawScope.glow(t: ArtTarget, img: ImageBitmap?, a: Float, reduced: Boolean) {
    val bx = t.box.x * size.width; val by = t.box.y * size.height; val bw = t.box.w * size.width; val bh = t.box.h * size.height
    if (img != null) {
        val grow = if (reduced) 0f else 0.05f * a
        drawImage(img, dstOffset = IntOffset((bx - bw * grow).toInt(), (by - bh * grow).toInt()),
            dstSize = IntSize((bw * (1 + 2 * grow)).toInt(), (bh * (1 + 2 * grow)).toInt()), alpha = a * 0.5f,
            colorFilter = ColorFilter.tint(Gold, BlendMode.SrcAtop), blendMode = BlendMode.Plus)
        drawImage(img, dstOffset = IntOffset(bx.toInt(), by.toInt()), dstSize = IntSize(bw.toInt(), bh.toInt()),
            alpha = a * 0.45f, colorFilter = ColorFilter.tint(Gold, BlendMode.SrcAtop), blendMode = BlendMode.Plus)
    } else {
        val r = CornerRadius(14f * size.width / 841f)
        drawRoundRect(Gold.copy(alpha = a * 0.28f), Offset(bx, by), Size(bw, bh), r)
        drawRoundRect(Gold.copy(alpha = a * 0.9f), Offset(bx, by), Size(bw, bh), r, style = Stroke(3f * size.width / 841f))
    }
}
