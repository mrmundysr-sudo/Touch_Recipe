package com.mundymorning.touchrecipe.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max

/**
 * Where the parts of the owner's Rolodex lie on this screen, in pixels. The stack and the tabs hang from the top, the
 * rings and the New Recipe tag stand on the bottom, and the card between them takes whatever height is left, so the
 * artwork reaches every edge of the screen without being pulled out of shape.
 */
class RolodexPlace(val w: Float, val h: Float, topInset: Float, bottomInset: Float, px: Float) {
    val u = w / 841f
    val top = max(0f, topInset - 6f * px)
    val foot = max(0f, bottomInset - 8f * px)
    fun y(art: Float): Float = when {
        art <= HEAD -> top + art * u
        art >= FOOT -> h - foot - (ALL - art) * u
        else -> top + HEAD * u + (art - HEAD) / (FOOT - HEAD) * (h - foot - (ALL - FOOT) * u - top - HEAD * u)
    }
    fun box(l: Float, t: Float, r: Float, b: Float) = Rect(l * u, y(t), r * u, y(b))

    /** The outline of the front card, a little wider at the foot, as the artwork draws it. */
    val card: Path by lazy {
        val r = 27f * u; val t = y(219f); val b = y(1733f); val l1 = 19f * u; val r1 = 821f * u
        Path().apply {
            moveTo(l1 + r, t); lineTo(r1 - r, t); quadraticTo(r1, t, r1, t + r); lineTo(w, b - r); quadraticTo(w, b, w - r, b)
            lineTo(r, b); quadraticTo(0f, b, 0f, b - r); lineTo(l1, t + r); quadraticTo(l1, t, l1 + r, t); close()
        }
    }

    companion object { const val HEAD = 236f; const val FOOT = 1640f; const val ALL = 1870f }
}

private fun DrawScope.drawRolodex(img: ImageBitmap, at: RolodexPlace) {
    val w = img.width; val k = w / 841f; val full = at.w.toInt() + 1
    fun strip(a: Float, b: Float, from: Float, to: Float) = drawImage(img, IntOffset(0, (a * k).toInt()), IntSize(w, max(1, ((b - a) * k).toInt())), IntOffset(0, from.toInt()), IntSize(full, max(1, to.toInt() - from.toInt())), filterQuality = FilterQuality.High)
    // above the picture only its first rows are drawn out: the pile of cards begins right below them and must not show twice
    if (at.top > 0) withTransform({ scale(1f, -1f, Offset(0f, at.top)) }) { strip(0f, minOf(at.top / at.u, 54f), at.top, at.top * 2) }
    strip(0f, RolodexPlace.HEAD, at.top, at.y(RolodexPlace.HEAD))
    strip(RolodexPlace.HEAD, RolodexPlace.FOOT, at.y(RolodexPlace.HEAD), at.y(RolodexPlace.FOOT))
    strip(RolodexPlace.FOOT, RolodexPlace.ALL, at.y(RolodexPlace.FOOT), at.h - at.foot)
    if (at.foot > 0) strip(RolodexPlace.ALL - 5, RolodexPlace.ALL - 1, at.h - at.foot, at.h)
}

/** At night the card is a dark one, so the page never lights up a dim kitchen. */
private fun DrawScope.night() = drawRect(Color(0xFF3B473F), blendMode = BlendMode.Multiply)

class RolodexScope(val at: RolodexPlace, private val density: Density) {
    fun Modifier.lie(r: Rect): Modifier = offset { IntOffset(r.left.toInt(), r.top.toInt()) }.size(with(density) { r.width.toDp() }, with(density) { r.height.toDp() })
    fun dp(px: Float): Dp = with(density) { px.toDp() }
}

/** The page: artwork, then whatever a screen writes on the card, then the rings, which hold the card and lie in front of it. */
@Composable
fun RolodexFrame(title: String, modifier: Modifier = Modifier, content: @Composable RolodexScope.() -> Unit) {
    val art = LocalArt.current; val blank = rememberPiece("rolodex_blank"); val dark = paperNow.dark
    BoxWithConstraints(modifier.fillMaxSize().semantics { paneTitle = title }) {
        val density = LocalDensity.current; val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val top = bars.getTop(density).toFloat(); val bottom = bars.getBottom(density).toFloat()
        val at = remember(w, h, top, bottom, density) { RolodexPlace(w, h, top, bottom, density.density) }
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Color(art.manifest.page("collection").bg.toInt()))
            if (blank != null) drawRolodex(blank, at)
            if (dark) night()
        }
        RolodexScope(at, density).content()
    }
}

/** Both rings, drawn over the card that is being turned. */
@Composable
fun RolodexScope.Rings() {
    val a = rememberPiece("ring_left"); val b = rememberPiece("ring_right"); val dark = paperNow.dark
    Canvas(Modifier.fillMaxSize()) {
        listOf(a to 212f, b to 564f).forEach { (img, x) ->
            if (img != null) drawImage(img, dstOffset = IntOffset((x * at.u).toInt(), at.y(1655f).toInt()), dstSize = IntSize((58f * at.u).toInt(), (91f * at.u).toInt()), filterQuality = FilterQuality.High,
                colorFilter = if (dark) ColorFilter.tint(Color(0xFF6A6457), BlendMode.Modulate) else null)
        }
    }
}

/** An object of the artwork that can be touched on a page laid out in parts: it lights up when pressed and in the first-visits guide. */
@Composable
fun RolodexScope.ArtObject(id: String, where: Rect, onClick: () -> Unit) {
    val page = LocalArt.current.manifest.page("collection"); val t = remember(id) { page.target(id) }
    val source = remember { MutableInteractionSource() }; val down by source.collectIsPressedAsState()
    val touch = with(LocalDensity.current) { 48.dp.toPx() }
    val r = Rect(where.left, minOf(where.top, where.bottom - touch), where.right, where.bottom)   // never smaller than a fingertip, and never past the edge of the screen
    val lit = if (paperNow.dark && t.layer != null) rememberArt(t.layer) else null
    if (lit != null) Canvas(Modifier.lie(where)) { drawImage(lit, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.High, colorFilter = ColorFilter.tint(Color(0xFFB9B0A2), BlendMode.Modulate)) }
    Box(Modifier.lie(r).tour(12.dp)
        .drawWithContent { drawContent(); if (down) drawRoundRect(Color(0x55FFD27A), cornerRadius = androidx.compose.ui.geometry.CornerRadius(12.dp.toPx())) }
        .clickable(source, null, onClickLabel = t.hint, role = Role.Button, onClick = onClick).semantics { contentDescription = t.label }.testTag("art:$id"))
}

/** The tab of a divider card, with the small flare where it grows out of its card. */
private fun tabPath(w: Float, h: Float, r: Float, f: Float) = Path().apply {
    moveTo(-f, h); quadraticTo(0f, h, 0f, h - f); lineTo(0f, r); quadraticTo(0f, 0f, r, 0f); lineTo(w - r, 0f); quadraticTo(w, 0f, w, r); lineTo(w, h - f); quadraticTo(w, h, w + f, h); close()
}

@Composable
fun RolodexTab(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, description: String? = null, hint: String? = null, content: (@Composable (Color) -> Unit)? = null) {
    val p = paperNow; val source = remember { MutableInteractionSource() }; val down by source.collectIsPressedAsState()
    val (hi, lo) = when { p.dark && selected -> Color(0xFF3A443B) to Color(0xFF39433A); p.dark -> Color(0xFF2B352D) to Color(0xFF222B24); selected -> Color(0xFFF7EAD2) to Color(0xFFF5E7CD); else -> Color(0xFFE9D5AD) to Color(0xFFD9C095) }
    val ink = if (selected) p.heading else p.ink.copy(alpha = 0.92f)
    Box(
        modifier.fillMaxHeight().drawBehind {
            val path = tabPath(size.width, size.height, 12.dp.toPx(), 7.dp.toPx())
            translate(1.dp.toPx(), 0f) { drawPath(path, Color.Black.copy(alpha = 0.12f), style = Stroke(2.4.dp.toPx())) }
            drawPath(path, Brush.verticalGradient(listOf(hi, lo)))
            drawPath(path, (if (p.dark) p.rule else Color.White).copy(alpha = if (p.dark) 0.4f else 0.7f), style = Stroke(1.1.dp.toPx()))
            if (selected) drawRect(lo, Offset(-6.dp.toPx(), size.height - 1.5.dp.toPx()), androidx.compose.ui.geometry.Size(size.width + 12.dp.toPx(), 3.dp.toPx()))
            if (down) drawPath(path, Color(0x55FFD27A))
        }.clickable(source, null, onClickLabel = hint ?: "Show $label recipes", role = Role.Tab, onClick = onClick).semantics { this.selected = selected; if (description != null) contentDescription = description }.padding(horizontal = 13.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (content != null) content(ink)
        else Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = ink, fontFamily = DisplayFont, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, softWrap = false)
            if (selected) Canvas(Modifier.padding(top = 3.dp).width(30.dp).height(3.dp)) { drawLine(p.accent, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), size.height, StrokeCap.Round) }
        }
    }
}

/** Which card is in front and how far the next one has been turned. A Rolodex is round, so there is always a next card. */
@Stable
class Flip(private val scope: CoroutineScope, private val haptic: HapticFeedback, private val still: Boolean, start: Int = 0) {
    var index by mutableIntStateOf(start)
    var count by mutableIntStateOf(0)
    /** 0 at rest; up to 1 while the front card falls towards you; down to -1 while the card before it is lifted back. */
    val turn = Animatable(0f)
    val next get() = if (count == 0) 0 else (index + 1) % count
    val previous get() = if (count == 0) 0 else (index - 1 + count) % count

    fun go(forward: Boolean) {
        if (count < 2 || turn.isRunning) return
        scope.launch { settle(if (forward) 1f else -1f, 430) }
    }
    internal suspend fun settle(to: Float, ms: Int) {
        if (still && to != 0f) turn.snapTo(to) else turn.animateTo(to, tween(ms, easing = FastOutSlowInEasing))
        if (to != 0f) { index = if (to > 0) next else previous; turn.snapTo(0f); haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    internal fun drag(by: Float) { if (count > 1) scope.launch { turn.snapTo((turn.value + by).coerceIn(-1f, 1f)) } }
    internal fun release(speed: Float) {
        val t = turn.value
        val to = when { count < 2 || t == 0f -> 0f; speed > 1.1f && t > 0 -> 1f; speed < -1.1f && t < 0 -> -1f; t > 0.3f -> 1f; t < -0.3f -> -1f; else -> 0f }
        scope.launch { settle(to, (90 + 340 * (1 - abs(t) * abs(to))).toInt()) }
    }
}

/**
 * Pull the front card down (or swipe it to the left) for the next one; push up (or swipe to the right) to lift the last one back.
 * The card follows the finger, so it can be peeked under and let go.
 */
fun Modifier.flips(f: Flip): Modifier = pointerInput(f) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (f.turn.isRunning) return@awaitEachGesture
        val speed = VelocityTracker(); val reach = size.height * 0.62f
        var sideways = false
        val start = awaitTouchSlopOrCancellation(down.id) { change, over -> sideways = abs(over.x) > abs(over.y); change.consume() } ?: return@awaitEachGesture
        fun part(o: Offset) = if (sideways) -o.x / (size.width * 0.8f) else o.y / reach
        speed.addPosition(start.uptimeMillis, start.position)
        val whole = drag(start.id) { c -> f.drag(part(c.positionChange())); speed.addPosition(c.uptimeMillis, c.position); c.consume() }
        val v = speed.calculateVelocity()
        f.release(if (whole) part(Offset(v.x, v.y)) else 0f)
    }
}

/** The stack of cards: the one underneath, and the one in front turning over the rings. [face] writes one card. */
@Composable
fun RolodexScope.CardStack(f: Flip, face: @Composable (Int) -> Unit) {
    val blank = rememberPiece("rolodex_blank"); val dark = paperNow.dark
    val turning by remember(f) { derivedStateOf { f.turn.value.let { if (it > 0f) 1 else if (it < 0f) -1 else 0 } } }
    val under = if (turning > 0) f.next else f.index
    val front = when { turning > 0 -> f.index; turning < 0 -> f.previous; else -> null }
    key(under) { face(under) }
    if (front != null) {
        // the shadow the turning card throws on the one beneath
        Canvas(Modifier.fillMaxSize()) { val t = f.turn.value.let { if (it > 0) it else 1 + it }; drawPath(at.card, Color.Black.copy(alpha = 0.26f * (1 - t))) }
        Box(Modifier.fillMaxSize().graphicsLayer {
            val t = f.turn.value.let { if (it > 0) it else 1 + it }
            transformOrigin = TransformOrigin(0.5f, at.y(1690f) / size.height); rotationX = -96f * t; cameraDistance = 110f
            alpha = if (t > 0.93f) (1 - t) / 0.07f else 1f
        }) {
            Canvas(Modifier.fillMaxSize()) {
                clipPath(at.card) { if (blank != null) drawRolodexCard(blank, at) else drawRect(Color(0xFFF5E7CD)); if (dark) night() }
                drawPath(at.card, Color.White.copy(alpha = if (dark) 0.12f else 0.6f), style = Stroke(1.2.dp.toPx()))
            }
            key(front) { face(front) }
            Canvas(Modifier.fillMaxSize()) { val t = f.turn.value.let { if (it > 0) it else 1 + it }; drawPath(at.card, Color(0xFF2A1A08).copy(alpha = 0.42f * t)) }
        }
    }
}

private fun DrawScope.drawRolodexCard(img: ImageBitmap, at: RolodexPlace) {
    // only the card's own paper: the rings' holes stay with the card that is at rest
    val k = img.width / 841f; val t = at.y(219f); val b = at.y(1733f)
    drawImage(img, IntOffset(0, (238 * k).toInt()), IntSize(img.width, (1410 * k).toInt()), IntOffset(0, t.toInt()), IntSize(at.w.toInt() + 1, (b - t).toInt() + 1), filterQuality = FilterQuality.High)
}
