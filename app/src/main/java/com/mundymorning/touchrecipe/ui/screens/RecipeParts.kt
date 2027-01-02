package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.core.cook.StepNeeds
import com.mundymorning.touchrecipe.core.model.Direction
import com.mundymorning.touchrecipe.core.model.FamilyStory
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.speech.VoiceCommands
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.core.units.Measures
import com.mundymorning.touchrecipe.data.PhotoStore
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.PhotoImage
import com.mundymorning.touchrecipe.ui.components.toggleable
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.CalmLines
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.EvenLines

/** An ingredient line for the chosen servings and measures, its fractions written the way imported recipes have them: "1½ cups". */
fun shownIngredient(text: String, factor: Double, measures: MeasureSystem) = Quantities.tidyAmounts(Measures.line(Quantities.scale(text, factor), measures))

/** "**1 1/2 cups** flour": the amount stands out, because that is what a cook looks for at arm's length. */
fun boldAmount(line: String): AnnotatedString = buildAnnotatedString {
    val end = StepNeeds.amountEnd(line)
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(line.substring(0, end)) }
    append(line.substring(end))
}

/** A step with its opening words in bold when they work as a title ("Sear the beef."), and its times picked out. */
fun stepWords(text: String, accent: Color): AnnotatedString {
    val lead = Regex("""^[^.!?:]{3,32}[.:](?=\s+\S)""").find(text)?.takeIf { it.value.split(' ').size <= 5 && it.value.none { ch -> ch.isDigit() } }?.value?.length ?: 0
    return buildAnnotatedString {
        append(VoiceCommands.together(text))
        if (lead > 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), 0, lead)
        VoiceCommands.timeSpans(text).forEach { addStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent), it.start, it.end) }
    }
}

/** A photograph lying on the page: white border, soft shadow, turned a little, with its caption in handwriting. */
@Composable
fun PhotoPrint(store: PhotoStore, name: String?, modifier: Modifier = Modifier, turn: Float = -2f, caption: String = "", description: String? = null, ratio: Float = 4f / 3f, onClick: (() -> Unit)? = null, onClickLabel: String? = null) {
    Column(
        modifier.rotate(turn).shadow(5.dp, RoundedCornerShape(2.dp), ambientColor = Color(0x883A2A14), spotColor = Color(0x883A2A14)).background(Color(0xFFFFFCF5)).then(if (onClick != null) Modifier.clickable(onClickLabel = onClickLabel, role = Role.Button, onClick = onClick) else Modifier)
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = if (caption.isBlank()) 14.dp else 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        PhotoImage(store, name, Modifier.fillMaxWidth().aspectRatio(ratio), "", maxEdge = 1000, description = description ?: caption.ifBlank { "Family photo" })
        if (caption.isNotBlank()) Handwritten(caption, Modifier.padding(top = 5.dp), 19.sp, Color(0xFF3B3026), TextAlign.Center)
    }
}

data class Fact(val icon: ImageVector, val name: String, val value: String?, val color: Color)

/** Prep, cook, total and servings side by side between two thin rules; two by two when letters are large. */
@Composable
fun FactStrip(facts: List<Fact>, modifier: Modifier = Modifier) {
    val p = paperNow; val cols = if (LocalDensity.current.fontScale > 1.3f && facts.size > 2) 2 else facts.size.coerceAtLeast(1)
    Column(modifier.fillMaxWidth()) {
        BrassRule()
        facts.chunked(cols).forEachIndexed { r, row ->
            if (r > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(vertical = 9.dp)) {
                // "3 hr 20 min" needs more room than "6", but the small name below wants its one line too
                row.forEachIndexed { i, f ->
                    if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().padding(vertical = 6.dp).background(p.line))
                    Column(Modifier.weight(if (cols < facts.size) 1f else maxOf(f.value.orEmpty().length.coerceAtMost(11).toFloat(), f.name.length * 0.85f)).padding(horizontal = 3.dp).clearAndSetSemantics { contentDescription = "${f.name}: ${f.value ?: "not set"}" }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Ink(f.icon, f.color, 27.dp)
                        Text(f.value ?: "–", Modifier.padding(top = 3.dp).wholeWords(line = true), maxLines = 1, softWrap = false, color = p.ink, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                        Text(f.name, Modifier.wholeWords(), color = p.soft, fontSize = 12.sp, lineHeight = 15.sp, textAlign = TextAlign.Center)
                    }
                }
                repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        BrassRule()
    }
}

/** "− 6 +" on a slip of paper between two sprigs. */
@Composable
fun ServingStepper(value: String, onLess: () -> Unit, onMore: () -> Unit, modifier: Modifier = Modifier) {
    val p = paperNow
    Row(modifier.tornPaper(p.lifted, p.fiber, seed = 21, corner = 24.dp, lift = 2.dp).padding(horizontal = 5.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        ArtButton("serv_dec", "Fewer servings", round = true, icon = Glyph.Minus, tint = p.accent, hint = "Decreases servings and scales ingredients", onClick = onLess)
        Box(Modifier.widthIn(min = 52.dp).semantics { contentDescription = "Servings: $value"; liveRegion = LiveRegionMode.Polite }, contentAlignment = Alignment.Center) {
            Text(value, Modifier.testTag("servings-value"), style = LiningFigures, fontFamily = DisplayFont, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = p.heading, textAlign = TextAlign.Center)
        }
        ArtButton("serv_inc", "More servings", round = true, icon = Glyph.Plus, tint = p.accent, hint = "Increases servings and scales ingredients", onClick = onMore)
    }
}

/** A hairline under a row, as on ruled paper. */
fun Modifier.ruled(color: Color, start: Dp = 0.dp): Modifier = drawBehind { drawLine(color, Offset(start.toPx(), size.height - 0.5.dp.toPx()), Offset(size.width, size.height - 0.5.dp.toPx()), 1.dp.toPx()) }

@Composable
fun IngredientRow(ing: Ingredient, shown: String, onToggle: () -> Unit, modifier: Modifier = Modifier, tag: String = "ingredient:${ing.id}", fontSize: TextUnit = 17.sp) {
    val p = paperNow
    if (ing.header) Text(shown, modifier.padding(top = 14.dp, bottom = 4.dp).wholeWords().semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 19.sp, lineHeight = 24.sp)
    else Row(
        modifier.fillMaxWidth().ruled(p.line, 40.dp).heightIn(min = 50.dp).toggleable(ing.checked, role = Role.Checkbox, onValueChange = { onToggle() }).padding(vertical = 6.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PaperCheck(ing.checked)
        Spacer(Modifier.width(13.dp))
        Text(boldAmount(shown), style = TextStyle(fontFamily = BodyFont, fontSize = fontSize, lineHeight = fontSize * 1.35f, color = p.ink, lineBreak = EvenLines), textDecoration = if (ing.checked) TextDecoration.LineThrough else null, modifier = Modifier.graphicsLayer { alpha = if (ing.checked) 0.6f else 1f })
    }
}

@Composable
fun StepRow(d: Direction, number: Int, store: PhotoStore, modifier: Modifier = Modifier, measures: MeasureSystem = MeasureSystem.AS_WRITTEN) {
    val p = paperNow
    if (d.header) Text(d.text, modifier.padding(top = 14.dp, bottom = 4.dp).wholeWords().semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 19.sp, lineHeight = 24.sp)
    else Row(modifier.fillMaxWidth().padding(vertical = 9.dp).semantics(mergeDescendants = true) {}.testTag("direction:${d.id}"), verticalAlignment = Alignment.Top) {
        NumberSeal(number, Modifier.padding(top = 1.dp))
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(stepWords(Measures.step(d.text, measures), p.accent), style = TextStyle(fontFamily = BodyFont, fontSize = 17.sp, lineHeight = 25.sp, color = p.ink, lineBreak = CalmLines))
            if (d.image != null && store.exists(d.image)) PhotoImage(store, d.image, Modifier.padding(top = 9.dp).fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), "", maxEdge = 1000, description = "Photo of step $number")
        }
    }
}

/** One of the two torn cards at the foot of a recipe: a picture from the owner's page, what it does, and where it leads. */
@Composable
fun ActionCard(id: String, title: String, piece: String, color: Color, modifier: Modifier = Modifier, seed: Int = 1, note: String? = null, hint: String? = null, onClick: () -> Unit) {
    val p = paperNow; val source = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Row(
        modifier.pressed(source).tour().heightIn(min = 68.dp).tornPaper(color, p.fiber, seed = seed, corner = 11.dp, lift = 2.dp).clip(RoundedCornerShape(12.dp))
            .clickable(source, androidx.compose.foundation.LocalIndication.current, onClickLabel = hint ?: title, role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = if (note == null) title else "$title. $note" }.testTag("art:$id")
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!largeText) { val narrow = LocalConfiguration.current.screenWidthDp < 400; ArtPiece(piece, Modifier.width(if (piece == "dutch_oven") (if (narrow) 45.dp else 54.dp) else (if (narrow) 38.dp else 44.dp))); Spacer(Modifier.width(7.dp)) }
        Column(Modifier.weight(1f), horizontalAlignment = if (largeText) Alignment.CenterHorizontally else Alignment.Start) {
            Text(title, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 15.sp, lineHeight = 18.sp, textAlign = if (largeText) TextAlign.Center else null)
            if (note != null) Text(note, color = p.soft, fontSize = 12.sp, lineHeight = 15.sp)
        }
    }
}

/** Just the person: for lists, where there is no room for the year. */
fun FamilyStory.fromLine(): String? = from.trim().takeIf { it.isNotEmpty() }?.let { "From $it" }

/** The same line for a page: when it takes two lines, "Grandma Rose" stays together and "since 1962" goes below. */
val FamilyStory.byLineOnPage: String @Composable get() = byLine().let { l -> if (largeText || from.length > 22) l else l.replace(' ', '\u00A0').replace(",\u00A0", ", ") }

/** "From Grandma Rose, since 1962": as much of it as the family has written down. */
fun FamilyStory.byLine(): String = listOfNotNull(
    from.trim().takeIf { it.isNotEmpty() }?.let { "From $it" },
    since.trim().takeIf { it.isNotEmpty() }?.let { s -> if (from.isBlank()) "Since $s" else "since $s" }?.replace("ince since ", "ince ")?.replace("ince Since ", "ince "),
).joinToString(", ")
