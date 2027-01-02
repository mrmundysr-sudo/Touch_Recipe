package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Matrix as Bend
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.mundymorning.touchrecipe.core.kitchen.CounterNote
import com.mundymorning.touchrecipe.data.Repository
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.theme.*
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as NameStyle
import java.util.Locale
import kotlin.math.PI
import kotlinx.coroutines.delay
import kotlin.math.sin

/**
 * What a family's own day adds to the owner's kitchen: their dish on the Rolodex, this month on the wall, what is left to
 * buy on the grocery bag, a family photo on the fridge, steam over the pot while something cooks. All of it is drawn on
 * the artwork in the artwork's own pixels (841 wide), moves with it, and is simply absent when there is nothing to show.
 */
class KitchenDress(
    val today: LocalDate, val sundayFirst: Boolean, val planned: Set<LocalDate>, val dish: ImageBitmap?, val toBuy: Int,
    val fridge: ImageBitmap?, val fridgeCaption: String, val magnet: ImageBitmap?,
)

private val CardInk = Color(0xFF3B342B)
private val CardRed = Color(0xFFB3321C)
private val CardPaper = Color(0xFFF6EFE2)

@Composable
fun rememberKitchenDress(d: KitchenDress): DrawScope.() -> Unit {
    val measure = rememberTextMeasurer(cacheSize = 60)
    return remember(d, measure) {
        {
            wallCalendar(d, measure)
            if (d.toBuy > 0) bagTag(d.toBuy, measure)
            d.fridge?.let { fridgePhoto(it, d.fridgeCaption, d.magnet, measure) }
            d.dish?.let { frontCard(it) }
        }
    }
}

/** Draws [body], laid out flat in a [w] by [h] rectangle, onto four corners of the picture. */
private fun DrawScope.onto(w: Float, h: Float, tl: Offset, tr: Offset, br: Offset, bl: Offset, body: DrawScope.() -> Unit) {
    val m = Bend().apply { setPolyToPoly(floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0, floatArrayOf(tl.x, tl.y, tr.x, tr.y, br.x, br.y, bl.x, bl.y), 0, 4) }
    drawIntoCanvas { c -> c.nativeCanvas.save(); c.nativeCanvas.concat(m); body(); c.nativeCanvas.restore() }
}

/** Words at a size given in the artwork's pixels, whatever the text size of the phone. */
internal fun DrawScope.words(measure: TextMeasurer, text: String, px: Float, font: FontFamily, weight: FontWeight, color: Color, maxWidth: Float = 4000f): TextLayoutResult =
    measure.measure(text, TextStyle(color = color, fontSize = px.toSp(), fontFamily = font, fontWeight = weight, fontFeatureSettings = "lnum"), overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = maxWidth.toInt().coerceAtLeast(1)))

internal fun DrawScope.centred(t: TextLayoutResult, x: Float, y: Float) = drawText(t, topLeft = Offset(x - t.size.width / 2f, y - t.size.height / 2f))

/** A centre-crop of [img] into [at]. */
private fun DrawScope.photo(img: ImageBitmap, at: Rect) {
    val k = maxOf(at.width / img.width, at.height / img.height); val sw = (at.width / k).toInt().coerceIn(1, img.width); val sh = (at.height / k).toInt().coerceIn(1, img.height)
    drawImage(img, IntOffset((img.width - sw) / 2, (img.height - sh) / 2), IntSize(sw, sh), IntOffset(at.left.toInt(), at.top.toInt()), IntSize(at.width.toInt(), at.height.toInt()), filterQuality = FilterQuality.High)
}

private fun DrawScope.wallCalendar(d: KitchenDress, measure: TextMeasurer) = onto(448f, 316f, Offset(344f, 331f), Offset(567f, 324f), Offset(568f, 486f), Offset(344f, 486f)) {
    drawRect(Color(0xFFF7F1E7), Offset.Zero, Size(448f, 316f))
    drawRect(Brush.verticalGradient(listOf(Color(0x22000000), Color.Transparent), 0f, 26f), Offset.Zero, Size(448f, 26f))
    val month = YearMonth.from(d.today); val first = month.atDay(1)
    val lead = Math.floorMod(first.dayOfWeek.value - (if (d.sundayFirst) DayOfWeek.SUNDAY else DayOfWeek.MONDAY).value, 7)
    centred(words(measure, first.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())), 40f, DisplayFont, FontWeight.Bold, CardInk, 430f), 224f, 27f)
    val rows = (lead + month.lengthOfMonth() + 6) / 7; val col = 448f / 7; val top = 54f; val row = (316f - top - 4f) / rows
    val line = Color(0xFFCFC3AE)
    for (r in 0..rows) drawLine(line, Offset(8f, top + r * row), Offset(440f, top + r * row), 1.6f)
    for (c in 1 until 7) drawLine(line, Offset(c * col, top), Offset(c * col, top + rows * row), 1.6f)
    for (n in 1..month.lengthOfMonth()) {
        val day = month.atDay(n); val i = lead + n - 1; val x = (i % 7 + 0.5f) * col; val y = top + (i / 7 + 0.5f) * row
        val isToday = day == d.today
        if (isToday) drawCircle(CardRed, minOf(row, col) * 0.47f, Offset(x, y))
        else if (day in d.planned) drawCircle(Color(0xFF2F6B4C), 4.6f, Offset(x + col * 0.33f, y - row * 0.26f))
        centred(words(measure, "$n", if (rows > 5) 27f else 30f, StoryFont, if (isToday) FontWeight.Bold else FontWeight.SemiBold, if (isToday) Color(0xFFFFF7EA) else if (day.dayOfWeek == DayOfWeek.SUNDAY) CardRed else CardInk), x, y)
    }
    drawRect(Color(0x14A06A20), Offset.Zero, Size(448f, 316f))
}

/** A label tied to the bag: how many things are still to be bought. */
private fun DrawScope.bagTag(n: Int, measure: TextMeasurer) {
    val number = words(measure, if (n > 99) "99+" else "$n", 38f, DisplayFont, FontWeight.Bold, CardRed); val rest = words(measure, "to buy", 25f, BodyFont, FontWeight.SemiBold, CardInk)
    val w = number.size.width + rest.size.width + 58f; val h = 54f; val hole = Offset(436f, 668f)
    val string = Path().apply { moveTo(430f, 622f); quadraticTo(420f, 648f, hole.x, hole.y); moveTo(452f, 624f); quadraticTo(450f, 650f, hole.x, hole.y) }
    drawPath(string, Color(0x66301C08), style = Stroke(4.4f)); drawPath(string, Color(0xFFE9D9B8), style = Stroke(2.6f, cap = StrokeCap.Round))
    rotate(-4f, hole) {
        val box = Rect(hole.x - w / 2, hole.y - 13f, hole.x + w / 2, hole.y - 13f + h + 12f)
        drawRoundRect(Color(0x55200F00), box.topLeft + Offset(3f, 5f), box.size, CornerRadius(11f))
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFFFFF8EA), Color(0xFFF1E3C6)), box.top, box.bottom), box.topLeft, box.size, CornerRadius(11f))
        drawRoundRect(Color(0xFFC7AE7C), box.topLeft + Offset(1f, 1f), Size(box.width - 2f, box.height - 2f), CornerRadius(10f), style = Stroke(1.6f))
        drawCircle(Color(0xFF8A6A3A), 5.5f, hole); drawCircle(Color(0xFF3E2A12), 3.4f, hole)
        val y = box.bottom - 27f; val x = box.center.x - (number.size.width + 9f + rest.size.width) / 2
        drawText(number, topLeft = Offset(x, y - number.size.height / 2f)); drawText(rest, topLeft = Offset(x + number.size.width + 9f, y - rest.size.height / 2f + 2f))
    }
}

private val leaning = setOf("a", "an", "the", "at", "in", "on", "of", "and", "or", "with", "for", "to", "from", "by", "our", "my", "her", "his", "their", "your", "&", "+")

/** Shorter and shorter beginnings of a caption that still sound finished: "Easter at the long table" becomes "Easter at the long", then "Easter", never "Easter at the". */
internal fun shortened(words: List<String>): Sequence<String> = (words.size - 1 downTo 1).asSequence()
    .filter { n -> words[n - 1].lowercase().trim(',', ';', '.', ':') !in leaning || n == 1 }.map { n -> words.take(n).joinToString(" ").trimEnd(',', ';', '.', ':', '-', '–') }

/** A print under a magnet on the fridge's lower door. */
private fun DrawScope.fridgePhoto(img: ImageBitmap, caption: String, magnet: ImageBitmap?, measure: TextMeasurer) = rotate(2.6f, Offset(738f, 880f)) {
    val box = Rect(658f, 866f, 818f, 1062f)
    for (i in 0..3) drawRoundRect(Color(0x16301C08), box.topLeft + Offset(2f + i, 4f + i * 2), box.size, CornerRadius(5f))
    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFFFFCF5), Color(0xFFF1E8D8)), box.topLeft, box.bottomRight), box.topLeft, box.size, CornerRadius(4f))
    photo(img, Rect(box.left + 10f, box.top + 10f, box.right - 10f, box.top + 152f))
    drawRect(Color(0x1FB06A20), Offset(box.left + 10f, box.top + 10f), Size(140f, 142f))
    if (caption.isNotBlank()) {   // as many whole words as fit under the print, a little smaller if that lets all of them in
        fun line(t: String, px: Float) = words(measure, t, px, HandFont, FontWeight.SemiBold, Color(0xFF4A4034))
        val all = caption.trim().split(Regex("\\s+")); val whole = line(caption.trim(), 24f)
        val shown = if (whole.size.width <= 148) line(caption.trim(), (30f * 146f / line(caption.trim(), 30f).size.width.coerceAtLeast(1)).coerceIn(24f, 30f))
            else shortened(all).map { line(it, 28f) }.firstOrNull { it.size.width <= 148 }
        if (shown != null) centred(shown, box.center.x, box.bottom - 23f)
    }
    if (magnet != null) { val w = 44f; drawImage(magnet, dstOffset = IntOffset((box.center.x - w / 2).toInt(), (box.top - 18f).toInt()), dstSize = IntSize(w.toInt(), (w * magnet.height / magnet.width).toInt()), filterQuality = FilterQuality.High) }
    else { drawCircle(Color(0x55301C08), 12f, Offset(box.center.x + 2f, box.top + 5f)); drawCircle(Brush.radialGradient(listOf(Color(0xFFF7DC95), Color(0xFF9A6B22)), Offset(box.center.x - 4f, box.top - 2f), 16f), 11.5f, Offset(box.center.x, box.top + 2f)) }
}

/** The front card of the Rolodex carries a photograph of one of the family's own dishes. */
private fun DrawScope.frontCard(img: ImageBitmap) = onto(620f, 330f, Offset(212f, 1371f), Offset(521f, 1435f), Offset(478f, 1608f), Offset(169f, 1524f)) {
    val card = Path().apply { addRoundRect(RoundRect(0f, 0f, 620f, 330f, CornerRadius(34f))) }
    drawPath(card, CardPaper)
    clipPath(Path().apply { addRoundRect(RoundRect(24f, 22f, 596f, 308f, CornerRadius(18f))) }) { photo(img, Rect(24f, 22f, 596f, 308f)) }
    drawPath(card, Brush.linearGradient(listOf(Color(0x33FFE9C0), Color.Transparent, Color(0x33301A08)), Offset.Zero, Offset(620f, 330f)))
    drawPath(card, Color(0x55FFFFFF), style = Stroke(2.5f))
}

/**
 * Steam over the pot while something cooks: it rises slowly, or hangs still for people who asked for less motion. It has a small layer of its own, so the kitchen behind it is drawn once and then
 * rests, and it moves some twenty-five times a second, which is plenty for steam and easy on the battery.
 */
@Composable
internal fun ArtScope.Steam(faint: Boolean) {
    val t = remember { mutableFloatStateOf(0.3f) }
    if (!LocalReducedMotion.current) LaunchedEffect(Unit) {
        val from = withInfiniteAnimationFrameMillis { it } - 1560
        while (true) { delay(34); withInfiniteAnimationFrameMillis { t.floatValue = ((it - from) % 5200) / 5200f } }
    }
    val box = Rect(-56f, 296f, 190f, 656f)
    Canvas(Modifier.offset { IntOffset((box.left * k).toInt(), (box.top * k).toInt()) }.size(dp(box.width), dp(box.height)).graphicsLayer { alpha = if (faint) 0.55f else 1f }.testTag("steam")) {
        withTransform({ scale(k, k, Offset.Zero); translate(-box.left, -box.top) }) { steam(t.floatValue) }
    }
}
private fun DrawScope.steam(t: Float) {
    for (i in 0..6) {
        val life = (t + i / 7f) % 1f; val y = 628f - life * 250f; val sway = sin((life * 2.2f + i * 0.7f) * PI.toFloat()) * (8f + 22f * life)
        val a = sin(life * PI.toFloat()) * 0.8f; val r = 24f + 50f * life; val at = Offset(66f + (i % 3 - 1) * 17f + sway, y)
        drawCircle(Brush.radialGradient(0f to Color.White.copy(alpha = a), 0.45f to Color.White.copy(alpha = a * 0.5f), 1f to Color.White.copy(alpha = 0f), center = at, radius = r), r, at)
    }
}

/** The kitchen in the evening: blue at the window, and lamps over the stove and the counter. */
fun DrawScope.eveningKitchen() {
    val k = size.width / 384f; val whole = Rect(Offset.Zero, size)
    drawIntoCanvas { c ->
        c.saveLayer(whole, Paint().apply { blendMode = BlendMode.Multiply })
        drawRect(Color(0xFF465069))
        drawCircle(Brush.radialGradient(listOf(Color(0xFFB08250), Color(0x66805E3A), Color.Transparent), Offset(58f * k, 300f * k), 235f * k), 235f * k, Offset(58f * k, 300f * k), blendMode = BlendMode.Plus)
        drawCircle(Brush.radialGradient(listOf(Color(0xFFB48A5C), Color(0x77866542), Color.Transparent), Offset(196f * k, size.height * 0.76f), 300f * k), 300f * k, Offset(196f * k, size.height * 0.76f), blendMode = BlendMode.Plus)
        c.restore()
    }
}

/** A paper name tag beside an object, centred at a point of the artwork and kept on the page. */
@Composable
fun ArtScope.NameTag(text: String, x: Float, y: Float) {
    val p = paperNow; val edge = 6.dp
    // large letters, but not so large that the tags cover each other and the things they name
    val size = with(androidx.compose.ui.platform.LocalDensity.current) { minOf(14.sp.toPx(), 48f * k).toSp() }
    Box(Modifier.layout { m, _ ->
        val t = m.measure(Constraints()); val pad = edge.roundToPx()
        layout(0, 0) { t.place((x * k - t.width / 2).toInt().coerceIn(pad, maxOf(pad, (widthPx - t.width - pad).toInt())), (y * k - t.height / 2).toInt()) }
    }) {
        Box(Modifier.shadow(5.dp, RoundedCornerShape(9.dp)).paper(p.lifted, 0.4f).padding(horizontal = 10.dp, vertical = 4.dp)) {
            Text(text, color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.28f, maxLines = 1, softWrap = false)
        }
    }
}

/** The slip on the counter. */
@Composable
fun CounterSlip(note: CounterNote, running: Repository.CookSession?, onOpen: () -> Unit, onHide: (() -> Unit)?, modifier: Modifier = Modifier) {
    val left = running?.takeIf { note.kind == CounterNote.Kind.COOKING }?.let { countdownOf(it) }
    val details = listOfNotNull(left, note.detail.ifBlank { null })   // the clock first: if there is no room for both, the step goes
    val icon = when (note.kind) {
        CounterNote.Kind.COOKING -> Glyph.PotFull; CounterNote.Kind.COPIED -> Glyph.Globe; CounterNote.Kind.WRITING -> Glyph.Pencil; CounterNote.Kind.CHECKING -> Glyph.Note; CounterNote.Kind.BACKUP -> Glyph.Shield
        CounterNote.Kind.MEAL -> Glyph.ForkKnife; CounterNote.Kind.MEMORY -> Glyph.Quill; CounterNote.Kind.HOLIDAY -> Glyph.Calendar; CounterNote.Kind.BOOK -> Glyph.Book
    }
    PaperSlip(icon, note.lead, note.title, details, onOpen, modifier, "counter-note", onHide)
}

/** A slip of paper with one thing worth knowing. Touching it goes there. Of several details, one that has no room is left out as a whole. */
@Composable
fun PaperSlip(icon: androidx.compose.ui.graphics.vector.ImageVector, lead: String, title: String, details: List<String>, onOpen: () -> Unit, modifier: Modifier = Modifier, tag: String = "slip", onHide: (() -> Unit)? = null) {
    val p = paperNow; val source = remember { MutableInteractionSource() }
    Box(modifier.widthIn(max = 460.dp).fillMaxWidth().rotate(-0.7f).pressed(source).tornPaper(p.lifted, p.fiber, seed = 4)) {
        Row(Modifier.fillMaxWidth().clickable(source, null, onClickLabel = "Open", role = Role.Button, onClick = onOpen).semantics(mergeDescendants = true) { contentDescription = "$lead: $title. ${details.joinToString(", ")}" }.testTag(tag)
            .padding(start = 14.dp, end = if (onHide == null) 14.dp else 46.dp, top = 6.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Ink(icon, p.accent, 25.dp)
            val below = largeText && details.size > 1   // a clock that runs is never left out
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Handwritten(lead, Modifier.wholeWords(line = true), size = 18.sp, maxLines = 1)
                    val beside = Modifier.weight(1f).padding(start = 9.dp, top = 2.dp)
                    if (details.any { it.isNotEmpty() } && !below) FactLine(details, beside, size = 13.sp, rows = 1)
                }
                if (below) FactLine(details, size = 13.sp, rows = 1)
                if (largeText) RecipeName(title, 14.5.sp, 17.5.sp, 2) else RecipeName(title, 17.5.sp, 21.sp, 2)   // large enough there, and more of the name has room
            }
            if (onHide == null) Ink(Glyph.Chevron, p.soft, 20.dp)
        }
        if (onHide != null) com.mundymorning.touchrecipe.ui.components.IconButtonBox("Put this note away", Glyph.Close, p.soft, iconSize = 17.dp, modifier = Modifier.align(Alignment.TopEnd).testTag("counter-note-hide")) { com.mundymorning.touchrecipe.ui.components.SecondTap.moved(); onHide() }
    }
}

/** What the soonest cooking timer still has to run, counting while the page is open. */
@Composable
private fun countdownOf(s: Repository.CookSession): String? {
    val end = (listOfNotNull(s.timer?.endAtMs) + s.others.mapNotNull { it.endAtMs }).minOrNull() ?: return null
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(end) { while (now < end) { kotlinx.coroutines.delay(1000L - System.currentTimeMillis() % 1000L); now = System.currentTimeMillis() } }
    val left = (end - now + 999) / 1000
    return if (left <= 0) "The timer is done" else if (left >= 3600) "%d:%02d:%02d left".format(left / 3600, left / 60 % 60, left % 60) else "%d:%02d left".format(left / 60, left % 60)
}

/** "Wednesday, December 30", for screen readers on the wall calendar. */
internal fun spokenDay(d: LocalDate): String = "${d.dayOfWeek.getDisplayName(NameStyle.FULL, Locale.getDefault())}, ${d.format(DateTimeFormatter.ofPattern("MMMM d", Locale.getDefault()))}"
