package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.mundymorning.touchrecipe.core.cook.StepFit
import com.mundymorning.touchrecipe.core.speech.Spoken
import com.mundymorning.touchrecipe.ui.components.fadeBottom
import com.mundymorning.touchrecipe.ui.art.paperNow

/**
 * The top half of Cook Mode: the step as large as it can be while still fitting (44 down to 22, scaled by the Text size setting because the sizes are
 * sp; a little less where that saves scrolling). A step that does not fit even so scrolls at the smallest size, with a fade and a scroll bar; the word being read is kept in view while it is
 * read aloud, but not while the person is touching it or has just scrolled it.
 */
@Composable
fun StepTextArea(text: String, range: Spoken.Range?, wholeStep: Boolean, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var lastTouch by remember { mutableLongStateOf(0L) }
    BoxWithConstraints(modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); lastTouch = System.currentTimeMillis() } } }) {
        val padPx = with(density) { 10.dp.roundToPx() }
        val availW = (constraints.maxWidth - 2 * padPx).coerceAtLeast(1)
        val availH = (constraints.maxHeight - 2 * padPx).coerceAtLeast(1)
        val p = paperNow
        val plain = remember(text) { highlightedStep(text, null, false, p.accent, p.rule) }
        fun styleFor(sp: Int) = TextStyle(fontFamily = com.mundymorning.touchrecipe.ui.theme.BodyFont, fontSize = sp.sp, lineHeight = (sp * StepFit.LINE_HEIGHT).sp)
        // the whole step has room, and no word is broken in the middle because it is wider than the page
        fun fits(sp: Int) = measurer.measure(plain, styleFor(sp), constraints = Constraints(maxWidth = availW), density = density).let { it.size.height <= availH && it.multiParagraph.minIntrinsicWidth <= availW }
        // recomputed whenever something that changes the fit changes: the step, the area, the Text size setting
        val least = StepFit.smallest(density.fontScale)
        val fitSp = remember(text, availW, availH, density.fontScale, density.density) { StepFit.largest(min = least, tight = StepFit.tight(density.fontScale), fits = ::fits) }
        val overflow = remember(text, availW, availH, density.fontScale, density.density) { measurer.measure(plain, styleFor(fitSp), constraints = Constraints(maxWidth = availW), density = density).size.height > availH }
        val shown = highlightedStep(text, range, wholeStep, p.accent, p.rule)
        Box(Modifier.fillMaxSize(), contentAlignment = if (overflow) Alignment.TopStart else Alignment.CenterStart) {
            Text(shown, Modifier.fillMaxWidth()
                .then(if (overflow) Modifier.fadeBottomWhenMore(scroll).verticalScroll(scroll) else Modifier)
                .padding(10.dp).testTag("step-text"),
                color = p.ink, style = styleFor(fitSp), onTextLayout = { layout = it })
            if (overflow && scroll.maxValue > 0) {
                val barColor = p.heading.copy(alpha = 0.5f)
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(5.dp).drawBehind {
                    val viewport = size.height; val total = viewport + scroll.maxValue
                    val thumb = (viewport * viewport / total).coerceAtLeast(24f)
                    val top = (viewport - thumb) * (scroll.value.toFloat() / scroll.maxValue)
                    drawRoundRect(barColor, Offset(0f, top), Size(size.width, thumb), CornerRadius(size.width / 2))
                })
            }
        }
        // keep the spoken word in view, unless the person is (or has just been) scrolling it
        LaunchedEffect(range, overflow) {
            val l = layout; val r = range
            if (!overflow || l == null || r == null || System.currentTimeMillis() - lastTouch < 4000 || text.isEmpty()) return@LaunchedEffect
            val box = runCatching { l.getBoundingBox(r.start.coerceIn(0, text.length - 1)) }.getOrNull() ?: return@LaunchedEffect
            val top = box.top - scroll.value; val bottom = box.bottom - scroll.value
            if (top < 0f) scroll.animateScrollBy(top - availH * 0.25f)
            else if (bottom > availH - padPx) scroll.animateScrollBy(bottom - availH * 0.75f)
        }
    }
}

/** A fade at the bottom edge while there is more text below. */
private fun Modifier.fadeBottomWhenMore(scroll: androidx.compose.foundation.ScrollState): Modifier = if (scroll.value < scroll.maxValue) this.fadeBottom() else this
