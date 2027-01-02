package com.mundymorning.touchrecipe.ui.art

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.IntrinsicMeasurable
import androidx.compose.ui.layout.IntrinsicMeasureScope
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.EvenLines
import com.mundymorning.touchrecipe.ui.theme.HandFont
import com.mundymorning.touchrecipe.ui.theme.LocalReducedMotion
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * A page whose content decides its own length: a pinned top bar, a pinned bottom bar and, between them, whatever
 * scrolling content the screen provides. Nothing here is placed by artwork coordinates, so a recipe with 5
 * ingredients makes a short page and one with 40 makes a long one. The page is a sheet of the current theme's paper;
 * decorations are separate [ArtPiece]s that a screen adds where it wants them (docs/ART_WIRING.md).
 */
@Composable
fun PageFrame(
    title: String, modifier: Modifier = Modifier, corner: String? = null, cornerWidth: Dp = 150.dp, maxWidth: Dp = 640.dp, scrolled: (() -> Int)? = null,
    topBar: @Composable () -> Unit, bottomBar: (@Composable () -> Unit)? = null, content: @Composable BoxScope.() -> Unit,
) {
    val p = paperNow; val edges = WindowInsets.systemBars.union(WindowInsets.displayCutout); val bar = remember { mutableIntStateOf(0) }
    Box(modifier.fillMaxSize().paper(p.page).semantics { paneTitle = title }) {
        if (corner != null) { ArtPiece(corner, Modifier.align(Alignment.TopEnd).width(cornerWidth).then(if (scrolled == null) Modifier else Modifier.makesRoom(scrolled) { (edges.getTop(this) + bar.intValue).toFloat() })); ClockVeil() }
        Column(Modifier.fillMaxSize().windowInsetsPadding(edges.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.widthIn(max = maxWidth).fillMaxWidth().onSizeChanged { bar.intValue = it.height }) { topBar() }
            Box(Modifier.weight(1f).widthIn(max = maxWidth).fillMaxWidth().padding(horizontal = 18.dp), content = content)
            if (bottomBar != null) PinnedBar { Box(Modifier.widthIn(max = maxWidth).fillMaxWidth()) { bottomBar() } }
            else Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

/** A sprig in the corner hangs a little below the title. As soon as the page moves, that part makes room for the words passing there; what stands beside the title stays. */
private fun Modifier.makesRoom(scrolled: () -> Int, end: Density.() -> Float) =
    graphicsLayer { compositingStrategy = if (scrolled() > 0) CompositingStrategy.Offscreen else CompositingStrategy.Auto }.drawWithContent {
        drawContent(); val gone = (scrolled() / 48.dp.toPx()).coerceIn(0f, 1f)
        if (gone > 0f) drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Black.copy(alpha = 1f - gone), startY = end() - 16.dp.toPx(), endY = end()), blendMode = BlendMode.DstIn)
    }

/** How far a list has moved. Once its first line is out of sight that is far enough for everything that asks. */
fun LazyListState.moved(): Int = if (firstVisibleItemIndex > 0) 10_000 else firstVisibleItemScrollOffset

/** Where a sprig or a blossom reaches the top of the screen, a breath of paper lies over it, so that the phone's clock and signal stay readable. [shown]: how much of it, for a page that scrolls under the clock; words that pass there may not be read through the time, so that veil is a close one. */
@Composable
fun BoxScope.ClockVeil(page: Color = paperNow.page, shown: (androidx.compose.ui.unit.Density.() -> Float)? = null) {
    Box(Modifier.align(Alignment.TopCenter).then(if (shown == null) Modifier else Modifier.graphicsLayer { alpha = shown() }).fillMaxWidth().windowInsetsTopHeight(WindowInsets.statusBars).background(if (shown == null) Brush.verticalGradient(0f to page.copy(alpha = 0.84f), 0.72f to page.copy(alpha = 0.72f), 1f to page.copy(alpha = 0f)) else Brush.verticalGradient(0f to page, 0.8f to page.copy(alpha = 0.97f), 1f to page.copy(alpha = 0f))))
}

/** The bar at the bottom of a page: a second sheet of paper lying over the first, down to the edge of the screen. */
@Composable
fun PinnedBar(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val p = paperNow
    Box(
        modifier.fillMaxWidth().testTag("pinned-bar").shadow(10.dp, ambientColor = Color(0x553A2A14), spotColor = Color(0x553A2A14)).paper(p.card)
            .drawBehind { drawLine(p.rule.copy(alpha = 0.55f), Offset(0f, 0.5.dp.toPx()), Offset(size.width, 0.5.dp.toPx()), 1.dp.toPx()) }
            .navigationBarsPadding(), contentAlignment = Alignment.TopCenter,
    ) { content() }
}

/** A press that feels like pushing something real; nothing moves when the person asked for less motion. */
@Composable
internal fun Modifier.pressed(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val still = LocalReducedMotion.current
    val s by animateFloatAsState(if (down && !still) 0.965f else 1f, tween(90), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s }
}

enum class Tone { MAIN, GREEN, PAPER, SAGE, APRICOT }

/** A control painted on the page: tomato for the one main action, green or paper for the others. */
@Composable
fun PaintedButton(
    label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tone: Tone = Tone.MAIN, icon: ImageVector? = null, enabled: Boolean = true,
    description: String? = null, hint: String? = null, minHeight: Dp = 54.dp, fontSize: TextUnit = 18.sp, maxLines: Int = 3, trailing: ImageVector? = null, labelModifier: Modifier = Modifier, padding: Dp = 14.dp,
) {
    val p = paperNow; val source = remember { MutableInteractionSource() }
    val (fill, ink) = when (tone) {
        Tone.MAIN -> p.button to p.onButton; Tone.GREEN -> p.green to p.onGreen; Tone.PAPER -> p.lifted to p.heading; Tone.SAGE -> p.sage to p.heading; Tone.APRICOT -> p.apricot to p.heading
    }
    ButtonFace(
        icon != null, label.isNotEmpty(), trailing != null, maxLines == 1,
        modifier.asWideAsItsWords().pressed(source).tour().heightIn(min = minHeight).graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .painted(fill, seed = label.length * 7 + tone.ordinal, lift = if (tone == Tone.MAIN || tone == Tone.GREEN) 1.5.dp else 1.dp, strength = if (tone == Tone.MAIN || tone == Tone.GREEN) 0.55f else 0.4f, pool = if (tone == Tone.MAIN || tone == Tone.GREEN) 0.075f else 0.022f)
            .then(if (tone == Tone.PAPER) Modifier.border(1.2.dp, p.rule, TornShape(label.length * 7 + tone.ordinal, 1.1.dp, 14.dp)) else Modifier)
            .clip(RoundedCornerShape(14.dp))
            .clickable(source, LocalIndication.current, enabled = enabled, onClickLabel = hint ?: label, role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description }
            .padding(horizontal = padding, vertical = 9.dp),
    ) {
        if (icon != null) Ink(icon, ink, 22.dp)
        if (label.isNotEmpty()) Text(label, labelModifier.wholeWords(line = maxLines == 1), color = ink, fontWeight = FontWeight.SemiBold, fontSize = fontSize, lineHeight = fontSize * 1.18f, textAlign = TextAlign.Center, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        if (trailing != null) Ink(trailing, ink, 22.dp)
    }
}

/** A button's picture, words and arrow, in the middle. The picture stays away where the words would have to go on two lines because of it, or be drawn smaller than they must. */
@Composable
private fun ButtonFace(picture: Boolean, words: Boolean, arrow: Boolean, oneLine: Boolean, modifier: Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { all, c ->
    val gap = 9.dp.roundToPx(); val free = c.copy(minWidth = 0, minHeight = 0); val label = if (words) all[if (picture) 1 else 0] else null
    // widths are asked for, not read off what was measured: a row that wants to know the height beforehand gets no real widths
    val before = if (picture) all.first().maxIntrinsicWidth(Constraints.Infinity) + gap else 0; val beside = if (arrow) all.last().maxIntrinsicWidth(Constraints.Infinity) + gap else 0
    val one = label?.maxIntrinsicWidth(Constraints.Infinity) ?: 0; val longest = if (oneLine) one else label?.minIntrinsicWidth(Constraints.Infinity) ?: 0; val room = c.maxWidth - beside
    val shown = if (picture && (label == null || !c.hasBoundedWidth || one + before <= room || (one > room && longest + before <= room))) all.first().measure(free) else null
    val last = if (arrow) all.last().measure(free) else null
    val said = label?.measure(if (c.hasBoundedWidth) free.copy(maxWidth = (c.maxWidth - beside - (if (shown != null) before else 0)).coerceAtLeast(0)) else free)
    val row = listOfNotNull(shown, said, last); val wide = row.sumOf { it.width } + gap * (row.size - 1).coerceAtLeast(0); val high = row.maxOfOrNull { it.height } ?: 0
    layout(c.constrainWidth(wide), c.constrainHeight(high)) { var x = (c.constrainWidth(wide) - wide) / 2; row.forEach { it.placeRelative(x, (c.constrainHeight(high) - it.height) / 2); x += it.width + gap } }
}

/** In a row that scrolls sideways there is no width to share out, and a label that only takes its share would get none: there the button is as wide as its words. */
private fun Modifier.asWideAsItsWords() = layout { m, c ->
    val r = m.measure(if (c.hasBoundedWidth) c else c.copy(maxWidth = m.maxIntrinsicWidth(c.maxHeight).coerceAtLeast(c.minWidth)))
    layout(r.width, r.height) { r.place(0, 0) }
}

/** A round control on a small paper seal: back, more, favourite. Always at least 48 dp to touch. */
@Composable
fun SealButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, hint: String? = null, tint: Color? = null, size: Dp = 48.dp, enabled: Boolean = true, iconModifier: Modifier = Modifier) {
    val p = paperNow; val source = remember { MutableInteractionSource() }
    Box(
        modifier.size(size).pressed(source).tour(size / 2).graphicsLayer { alpha = if (enabled) 1f else 0.4f }.shadow(3.dp, CircleShape, ambientColor = Color(0x663A2A14), spotColor = Color(0x663A2A14)).clip(CircleShape).background(p.lifted).border(1.dp, p.rule.copy(alpha = 0.6f), CircleShape)
            .clickable(source, LocalIndication.current, enabled = enabled, onClickLabel = hint ?: label, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Ink(icon, tint ?: p.heading, size * 0.5f, iconModifier) }
}

/**
 * A pinned control. It keeps the id of the artwork target it stands in for (`art:<id>`), so a cutout that replaces it
 * later, and every test that presses it, address the same control.
 */
@Composable
fun ArtButton(
    id: String, label: String, modifier: Modifier = Modifier, primary: Boolean = false, round: Boolean = false, enabled: Boolean = true, icon: ImageVector? = null,
    description: String? = null, hint: String? = null, tone: Tone = if (primary) Tone.MAIN else Tone.PAPER, tint: Color? = null, iconModifier: Modifier = Modifier, minHeight: Dp = 54.dp, fontSize: TextUnit = 17.sp, trailing: ImageVector? = null, onClick: () -> Unit,
) {
    if (round) SealButton(icon ?: Glyph.More, description ?: label, onClick, modifier.testTag("art:$id"), hint, tint, enabled = enabled, iconModifier = iconModifier)
    else PaintedButton(label, onClick, modifier.testTag("art:$id"), tone, icon, enabled, description ?: label, hint, minHeight, fontSize, trailing = trailing)
}

/** Numbers that stand on the line, all one height. The display face's own figures dip below it, which reads well in a title and badly across a kitchen. */
val LiningFigures = TextStyle(fontFamily = BodyFont, fontFeatureSettings = "lnum")

/** A heading in the magazine's display face. The words take all the room they need; a leaf and a brass rule fill what is left of the line. */
@Composable
fun SectionHeading(text: String, modifier: Modifier = Modifier, size: TextUnit = 25.sp, sprig: Boolean = true, action: (@Composable () -> Unit)? = null) {
    val p = paperNow; val leaf = if (sprig) rememberPiece("leaf") else null
    var end by remember(text) { mutableFloatStateOf(Float.NaN) }
    Row(modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).drawBehind {
            if (end.isNaN()) return@drawBehind
            var x = end + 10.dp.toPx(); val y = this.size.height / 2
            if (leaf != null && this.size.width - x > 72.dp.toPx()) {
                val w = 30.dp.toPx(); val h = w * leaf.height / leaf.width
                drawImage(leaf, dstOffset = androidx.compose.ui.unit.IntOffset(x.toInt(), (y - h / 2).toInt()), dstSize = androidx.compose.ui.unit.IntSize(w.toInt(), h.toInt()), filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
                x += w + 10.dp.toPx()
            }
            val to = this.size.width - 10.dp.toPx()
            if (to - x > 20.dp.toPx()) brassRule(p.rule, x, to, y)
        }, contentAlignment = Alignment.CenterStart) {
            Text(text, Modifier.wholeWords().semantics { heading() }, onTextLayout = { l -> end = if (l.lineCount == 1) l.getLineRight(0) else l.size.width.toFloat() }, style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.2f, color = p.heading, lineBreak = EvenLines, fontFeatureSettings = "lnum"))
        }
        action?.invoke()
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.brassRule(color: Color, from: Float, to: Float, y: Float) {
    drawLine(color.copy(alpha = 0.75f), Offset(from, y), Offset(to, y), 1.dp.toPx(), StrokeCap.Round)
    drawLine(color.copy(alpha = 0.55f), Offset(from + (to - from) * 0.12f, y), Offset(from + (to - from) * 0.7f, y), 1.7.dp.toPx(), StrokeCap.Round)
}

/**
 * Words are never broken in the middle and never cut off with dots: when even one word is wider than the room there is, the text is
 * drawn a little smaller instead. [line] keeps the whole text on one line the same way.
 * Nothing that people write gets too small to read that way. A word without end, such as a web address as a name, stays large and goes on in the next line.
 * A [line] of theirs is not drawn smaller than [least], a share of its size: then it goes on in the next line too, or ends after a whole word ([Excerpt]).
 */
fun Modifier.wholeWords(line: Boolean = false, least: Float = 0f): Modifier = layout { m, c ->
    val need = if (line) m.maxIntrinsicWidth(Constraints.Infinity) else m.minIntrinsicWidth(Constraints.Infinity)
    val fits = if (!c.hasBoundedWidth || need <= c.maxWidth || c.maxWidth == 0) 1f else c.maxWidth.toFloat() / need; val end = if (line) least else 0.55f / fontScale.coerceAtLeast(1f)
    if (fits == 1f || (fits < end && !line)) { val r = m.measure(c); layout(r.width, r.height) { r.place(0, 0) } }
    else {
        val s = maxOf(fits, end)
        val r = m.measure(Constraints(maxWidth = if (fits < end) (c.maxWidth / s).toInt() else need))
        layout((r.width * s).toInt().coerceAtMost(c.maxWidth), (r.height * s).toInt()) { r.placeWithLayer(0, 0) { scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f) } }
    }
}

/** A thin line that swells and fades like one drawn with a pen. */
@Composable
fun BrassRule(modifier: Modifier = Modifier, color: Color = paperNow.rule) {
    Canvas(modifier.fillMaxWidth().height(3.dp).clearAndSetSemantics { }) { brassRule(color, 0f, size.width, size.height / 2) }
}

/** A quiet text action with a full-size touch area. */
@Composable
fun InkLink(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, color: Color? = null, hint: String? = null, size: TextUnit = 16.sp) {
    val tint = color ?: paperNow.accent
    val small = size.value < 15   // several beside each other: closer together, so that they fit in one row
    Row(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = hint ?: label, role = Role.Button, onClick = onClick).padding(horizontal = if (small) 5.dp else 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (small) 5.dp else 7.dp)) {
        if (icon != null) Ink(icon, tint, if (small) 17.dp else 20.dp)
        Text(label, color = tint, fontSize = size, lineHeight = size * 1.25f, fontWeight = FontWeight.SemiBold)
    }
}

/** A box ticked with a pen. The tick is drawn on as it is made. */
@Composable
fun PaperCheck(checked: Boolean, modifier: Modifier = Modifier, size: Dp = 27.dp) {
    val p = paperNow; val still = LocalReducedMotion.current
    val t by animateFloatAsState(if (checked) 1f else 0f, tween(if (still) 0 else 220), label = "tick")
    Canvas(modifier.size(size).clearAndSetSemantics { }) {
        val w = this.size.width; val s = 1.9.dp.toPx(); val r = androidx.compose.ui.geometry.CornerRadius(w * 0.24f)
        val box = androidx.compose.ui.geometry.Size(w - s, w - s)
        drawRoundRect(p.lifted, Offset(s / 2, s / 2), box, r)
        if (t > 0f) drawRoundRect(p.green.copy(alpha = t), Offset(s / 2, s / 2), box, r)
        drawRoundRect(if (checked) p.green else p.heading.copy(alpha = 0.75f), Offset(s / 2, s / 2), box, r, style = androidx.compose.ui.graphics.drawscope.Stroke(s))
        if (t > 0f) {
            val a = Offset(w * 0.24f, w * 0.54f); val b = Offset(w * 0.43f, w * 0.72f); val c = Offset(w * 0.79f, w * 0.29f)
            val first = (t / 0.4f).coerceAtMost(1f); val second = ((t - 0.4f) / 0.6f).coerceIn(0f, 1f); val pen = 2.7.dp.toPx()
            drawLine(p.onGreen, a, Offset(a.x + (b.x - a.x) * first, a.y + (b.y - a.y) * first), pen, StrokeCap.Round)
            if (second > 0) drawLine(p.onGreen, b, Offset(b.x + (c.x - b.x) * second, b.y + (c.y - b.y) * second), pen, StrokeCap.Round)
        }
    }
}

/** A step's number on a spot of terracotta paint. */
@Composable
fun NumberSeal(n: Int, modifier: Modifier = Modifier, size: Dp = 34.dp, done: Boolean = false) {
    val p = paperNow
    Box(modifier.size(size).painted(if (done) p.green else p.button, seed = n * 13 + 3, corner = size / 2, strength = 0.5f), contentAlignment = Alignment.Center) {
        if (done) Ink(Glyph.Check, p.onGreen, size * 0.6f)
        else Text("$n", style = LiningFigures, color = p.onButton, fontWeight = FontWeight.Bold, fontFamily = DisplayFont, fontSize = with(androidx.compose.ui.platform.LocalDensity.current) { (size * (if (n > 9) 0.44f else 0.52f)).toSp() }, maxLines = 1, softWrap = false)
    }
}

/**
 * "Prep 20 min · Cook 3 hr 20 min". A row may end between two facts, never inside one, and where it ends the dot between them goes too.
 * Facts beyond the last of [rows] are left out, and a single row stays empty where the first fact has no room.
 */
@Composable
fun FactLine(facts: List<String>, modifier: Modifier = Modifier, color: Color = paperNow.soft, size: TextUnit = 15.sp, weight: FontWeight? = null, rows: Int = Int.MAX_VALUE, hand: Boolean = false) {
    val line = size * if (hand) 1.08f else 1.34f; val style = LocalTextStyle.current.merge(TextStyle(color = color, fontSize = size, lineHeight = line, fontWeight = weight, fontFamily = if (hand) HandFont else null))
    Layout({
        facts.forEach { if (rows in 2..9) Excerpt(it, rows, style) else Text(it, maxLines = if (rows == 1) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis, style = style) }
        repeat(facts.size - 1) { Text("·", Modifier.clearAndSetSemantics { }, style = style.copy(fontWeight = FontWeight.Bold)) }
    }, modifier.semantics(mergeDescendants = true) { }) { all, given ->
        if (rows == 1 && all[0].maxIntrinsicWidth(Constraints.Infinity) > given.maxWidth) return@Layout layout(given.minWidth, 0) { }
        val free = given.copy(minWidth = 0, minHeight = 0); val laid = all.map { it.measure(free) }; val words = laid.take(facts.size); val dots = laid.drop(facts.size); val gap = (size.toPx() * 0.3f).toInt()
        var x = 0; var y = 0; var row = 0; var widest = 0; var above = 0; val places = ArrayList<Triple<androidx.compose.ui.layout.Placeable, Int, Int>>()
        fun lines(high: Int) = (high / line.toPx()).roundToInt().coerceAtLeast(1)          // a long fact can take more than one
        for ((i, w) in words.withIndex()) {
            if (i > 0) dots[i - 1].let { d -> if (x + d.width + 2 * gap + w.width <= given.maxWidth) { places += Triple(d, x + gap, y); x += d.width + 2 * gap } else { x = 0; y += row; above += lines(row); row = 0 } }
            if (above + lines(w.height) > rows) break
            places += Triple(w, x, y); x += w.width; row = maxOf(row, w.height); widest = maxOf(widest, x)
        }
        layout(maxOf(widest, given.minWidth), y + row) { places.forEach { (p, left, top) -> p.placeRelative(left, top) } }
    }
}

/** A line in the family's own handwriting. */
@Composable
fun Handwritten(text: String, modifier: Modifier = Modifier, size: TextUnit = 24.sp, color: Color? = null, align: TextAlign? = null, maxLines: Int = Int.MAX_VALUE, instead: List<String> = emptyList()) {
    val style = TextStyle(color = color ?: paperNow.accent, fontFamily = HandFont, fontSize = size, lineHeight = size * 1.08f, textAlign = align ?: TextAlign.Unspecified, lineBreak = EvenLines)
    if (maxLines == Int.MAX_VALUE) Text(text, modifier, style = style) else Excerpt(text, maxLines, style, modifier, instead)
}

/** What to try when something is too long, a word less each time: "Brown the beef well…", "Brown the beef…". */
internal fun shorter(text: String): Sequence<String> = generateSequence(text.trimEnd()) { it.substringBeforeLast(' ', "").trimEnd() }.drop(1).takeWhile { it.isNotEmpty() }.map(::andMore)
private fun andMore(words: String) = words.trimEnd('.', ',', ';', ':', '·', '-', '–', '—', ' ') + "…"

/** The words that fit, if they end where a word ends; then a word less each time. */
internal fun beginnings(text: String, end: Int): Sequence<String> = (if (end in 1 until text.length && (text[end].isWhitespace() || text[end - 1].isWhitespace())) sequenceOf(andMore(text.take(end))) else emptySequence()) + shorter(text.take(end))

/** The beginning of something longer, or the first of [instead] that fits whole. It ends after a whole word, never in the middle of one, and shows whole lines only: where there is no room for one, nothing. A screen reader still reads all of it. */
@Composable
fun Excerpt(text: String, lines: Int, style: TextStyle, modifier: Modifier = Modifier, instead: List<String> = emptyList()) {
    val measurer = rememberTextMeasurer(8); val full = LocalTextStyle.current.merge(style); var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    val words = asWideAsWords({ measurer.measure(text, full).multiParagraph }, { w -> measurer.measure(text, full, maxLines = lines, constraints = Constraints(maxWidth = w)).size.height }) { c ->
        val most = if (c.hasBoundedHeight && full.lineHeight.isSp) minOf(lines.toFloat(), (c.maxHeight + 1) / full.lineHeight.toPx()).toInt() else lines
        if (most < 1) { laid = null; return@asWideAsWords layout(c.minWidth, c.minHeight) { } }
        val room = Constraints(minWidth = c.minWidth, maxWidth = c.maxWidth); fun set(t: String, s: TextStyle = full) = measurer.measure(t, s, maxLines = most, constraints = room)
        val all = set(text, full.copy(lineBreak = LineBreak.Simple))
        val r = if (!all.hasVisualOverflow) set(text)
        else instead.firstNotNullOfOrNull { t -> set(t).takeIf { !it.hasVisualOverflow } }
            ?: beginnings(text, all.getLineEnd(most - 1, visibleEnd = true)).map { set(it, full.copy(lineBreak = LineBreak.Simple)) }.firstOrNull { !it.hasVisualOverflow } ?: all
        laid = r; layout(r.size.width, r.size.height) { }
    }
    Layout(modifier.semantics { this.text = AnnotatedString(text) }.drawBehind { laid?.let { drawText(it) } }, words)
}

/** Tells whoever asks beforehand how wide the longest word is and how wide all of them are, as plain text does; [set] does the rest. */
private fun asWideAsWords(words: () -> androidx.compose.ui.text.MultiParagraph, high: (Int) -> Int, set: MeasureScope.(Constraints) -> MeasureResult) = object : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints) = set(constraints)
    override fun IntrinsicMeasureScope.minIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = ceil(words().minIntrinsicWidth).toInt()
    override fun IntrinsicMeasureScope.maxIntrinsicWidth(measurables: List<IntrinsicMeasurable>, height: Int) = ceil(words().maxIntrinsicWidth).toInt()
    override fun IntrinsicMeasureScope.minIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = high(width)
    override fun IntrinsicMeasureScope.maxIntrinsicHeight(measurables: List<IntrinsicMeasurable>, width: Int) = high(width)
}

/** A recipe's name: in even lines when it fits, and as many whole words of it as there is room for when it does not. A word wider than its place is drawn smaller. */
@Composable
fun RecipeName(name: String, size: TextUnit, lineHeight: TextUnit, maxLines: Int, modifier: Modifier = Modifier, weight: FontWeight = FontWeight.Bold) =
    Excerpt(name.ifBlank { "Untitled recipe" }, maxLines, TextStyle(color = paperNow.heading, fontFamily = DisplayFont, fontWeight = weight, fontSize = size, lineHeight = lineHeight, lineBreak = EvenLines), modifier.wholeWords())
