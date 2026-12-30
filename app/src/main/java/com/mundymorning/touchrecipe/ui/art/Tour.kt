package com.mundymorning.touchrecipe.ui.art

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mundymorning.touchrecipe.ui.theme.LocalGlowGuide
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay

/**
 * The first-visits guide of DEC-016 for pages that are drawn by code: the controls light up one after another, from the
 * top of the page to the bottom, so nobody has to guess what can be touched. It never catches a touch, and it plays on
 * the first two visits of a page like the glow of the painted pages.
 */
@Stable
class Tour(private val reduced: Boolean) {
    private val turn = Animatable(0f)
    private val stops = mutableStateMapOf<Any, Offset>()
    private var playing by mutableStateOf(false)
    private var length = 0f

    fun at(key: Any, where: Offset) { if (!playing) stops[key] = where }
    fun leave(key: Any) { stops.remove(key) }

    suspend fun play() {
        if (stops.isEmpty()) return
        length = if (reduced) 700f else 560f + 90f * (stops.size - 1).coerceAtMost(14)
        playing = true
        try { turn.snapTo(0f); turn.animateTo(1f, tween(length.toInt(), easing = LinearEasing)) } finally { playing = false }
    }

    /** How brightly this control is lit now. Read while drawing, so only the light is drawn again, not the page. */
    fun light(key: Any): Float {
        if (!playing) return 0f
        if (reduced) return sin(PI * turn.value).toFloat() * 0.6f
        val here = stops[key] ?: return 0f
        val place = stops.values.count { it.y < here.y - 1f || (it.y <= here.y + 1f && it.x < here.x) }.coerceAtMost(14)
        return sin(PI * ((turn.value * length - 90f * place) / 560f).coerceIn(0f, 1f)).toFloat()
    }
}

val LocalTour = compositionLocalOf<Tour?> { null }

@Composable
fun TourHost(pageKey: String, content: @Composable () -> Unit) {
    val guide = LocalGlowGuide.current; val controller = LocalGlowController.current; val reduced = LocalReducedMotion.current
    val tour = remember(pageKey, reduced) { Tour(reduced) }
    LaunchedEffect(tour, guide) { if (guide && controller.shouldPlay(pageKey)) { delay(420); tour.play(); controller.played(pageKey) } }
    CompositionLocalProvider(LocalTour provides tour, content = content)
}

/** Lets a control take part in the guide of the page it is on. */
@Composable
fun Modifier.tour(corner: Dp = 14.dp): Modifier {
    val tour = LocalTour.current ?: return this
    val key = remember { Any() }
    DisposableEffect(tour) { onDispose { tour.leave(key) } }
    return onGloballyPositioned { tour.at(key, it.positionInRoot()) }.drawWithContent {
        drawContent()
        val a = tour.light(key)
        if (a > 0.01f) {
            val r = CornerRadius(minOf(corner.toPx(), size.minDimension / 2)); val s = 3.dp.toPx()
            drawRoundRect(Color(0xFFFFD27A).copy(alpha = a * 0.34f), Offset.Zero, size, r)
            drawRoundRect(Color(0xFFDC9A2E).copy(alpha = a * 0.95f), Offset(s / 2, s / 2), Size(size.width - s, size.height - s), r, style = Stroke(s))
        }
    }
}
