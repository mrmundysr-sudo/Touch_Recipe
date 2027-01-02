package com.mundymorning.touchrecipe.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.rememberUnsaved
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.CalmLines
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "Today", "Yesterday", or the date written out as people write it here. "" when nobody remembers. */
fun dayText(iso: String, today: LocalDate = LocalDate.now()): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    return when (d) { today -> "Today"; today.minusDays(1) -> "Yesterday"; else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(Locale.getDefault())) }
}

private fun Recipe.withStory(f: (FamilyStory) -> FamilyStory) = copy(family = f(family ?: FamilyStory()).takeIf { !it.isEmpty })

/**
 * The page a family keeps with a recipe: whose it was, the story, old photographs, the card it was written on, and what has happened
 * around it since. Nothing here is asked for when an ordinary recipe is added.
 */
@Composable
fun FamilyScreen(c: AppContainer, nav: NavController, id: String) {
    val p = paperNow
    var loaded by remember { mutableStateOf(false) }
    val recipe by produceState<Recipe?>(null, id) { c.repo.recipe(id).collect { value = it; loaded = true } }
    val scope = rememberScope(); val lasting = rememberLastingScope()   // the second also outlives the page, for Undo after something was removed
    val snack = LocalSnack.current
    val tick by c.originals.changes.collectAsState()
    val original by produceState<RecipeOriginal?>(null, id, tick) { value = withContext(Dispatchers.IO) { c.originals.forRecipe(id) } }
    var editing by remember { mutableStateOf(false) }
    var memory by remember { mutableStateOf<Memory?>(null) }
    var newMemory by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var askPhoto by remember { mutableStateOf(false) }
    var askCard by remember { mutableStateOf(false) }

    suspend fun keep(f: (FamilyStory) -> FamilyStory) { c.repo.editRecipe(id) { it.withStory(f) } }
    fun change(f: (FamilyStory) -> FamilyStory) = scope.launch { keep(f) }
    val photoPick = rememberPhotoPickers({ uri ->
        scope.launch {
            val name = withContext(Dispatchers.IO) { c.photos.saveFromUri(uri) }
            if (name == null) snack.say("That photo couldn’t be used.")
            else { c.repo.editRecipe(id) { it.withStory { f -> f.copy(photos = f.photos + FamilyPhoto(name)) } }; viewing = name }
        }
    }, { scope.launch { snack.say(it) } })
    val cardPick = rememberPhotoPickers({ uri ->
        scope.launch {
            val ok = withContext(Dispatchers.IO) { c.originals.copyFromUri(uri, "jpg")?.let { c.originals.addPictures(id, listOf(it), c.clock()) } ?: false }
            snack.say(if (ok) "The card is kept with this recipe, exactly as you photographed it." else "That picture couldn’t be kept with this recipe.")
        }
    }, { scope.launch { snack.say(it) } })

    val r = recipe
    val place = rememberLazyListState()
    PageFrame("Family page", corner = "blossom_corner", cornerWidth = 172.dp, scrolled = place::moved, topBar = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SealButton(Glyph.Back, "Back", { nav.goBackOr(Routes.detail(id)) }, Modifier.testTag("family-back"))
        }
    }) {
        if (r == null) { if (loaded) Text("This recipe is no longer in your collection.", Modifier.align(Alignment.Center), color = p.ink, fontSize = 18.sp); return@PageFrame }
        val f = r.family ?: FamilyStory()
        val card = original?.source?.takeIf { it.kind == SourceKind.IMAGE && it.files.isNotEmpty() }
        val canKeepCard = original?.source.let { it == null || it.isEmpty || it.kind == SourceKind.IMAGE }
        LazyColumn(Modifier.fillMaxSize().testTag("family-page"), place, contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "head") {
                Column(Modifier.fillMaxWidth().padding(end = if (largeText) 0.dp else 96.dp)) {
                    Text("The story of", color = p.soft, fontFamily = StoryFont, fontSize = 17.sp)
                    val size = if (r.title.length > 40 || largeText) 25.sp else 30.sp
                    Text(r.title.ifBlank { "this recipe" }, Modifier.wholeWords().semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = size, lineHeight = size * 1.13f, color = p.heading)
                }
            }
            if (f.isEmpty && card == null) item(key = "invite") {
                Column(Modifier.fillMaxWidth().padding(top = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ArtPiece("kitchen_cat", Modifier.width(230.dp))
                    Text("Every recipe came from someone.", Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, color = p.heading, textAlign = TextAlign.Center)
                    Text("Write down who taught it to you and when it’s made, while someone still remembers. Everything is optional, and it stays on this phone until you choose to share it.", color = p.ink, fontFamily = StoryFont, fontSize = 17.sp, lineHeight = 25.sp, textAlign = TextAlign.Center)
                    PaintedButton("Write its story", { editing = true }, Modifier.fillMaxWidth().testTag("story-write"), icon = Glyph.Quill)
                    PaintedButton("Add a family photo", { askPhoto = true }, Modifier.fillMaxWidth().testTag("story-photo"), Tone.PAPER, Glyph.Picture)
                    if (canKeepCard) PaintedButton("Keep the handwritten card", { askCard = true }, Modifier.fillMaxWidth().testTag("story-card-add"), Tone.PAPER, Glyph.Card)
                }
            } else {
                item(key = "who") {
                    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        if (f.byLine().isNotEmpty()) Handwritten(f.byLineOnPage, size = 32.sp)
                        FlowFacts(listOf(Glyph.Calendar to f.occasion, Glyph.Pin to f.place))
                    }
                }
                item(key = "photos") { PhotoWall(c, f.photos, onOpen = { viewing = it }, onAdd = { askPhoto = true }) }
                item(key = "story") {
                    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                        if (f.story.isNotBlank()) Text(raisedInitial(f.story.trim(), p.accent), Modifier.testTag("story-text"), style = TextStyle(fontFamily = StoryFont, fontSize = 19.sp, lineHeight = 30.sp, color = p.ink, lineBreak = CalmLines))
                        PaintedButton(if (f.story.isBlank() && f.from.isBlank()) "Write its story" else "Edit the story", { editing = true }, Modifier.padding(top = 14.dp).testTag("story-write"), Tone.PAPER, Glyph.Quill, fontSize = 16.sp, minHeight = 48.dp)
                    }
                }
                if (card != null || canKeepCard) item(key = "card") {
                    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                        SectionHeading("In their own hand") { if (card != null) InkLink("Add", { askCard = true }, Modifier.testTag("story-card-add"), Glyph.Plus) }
                        if (card != null) {
                            CardThumb(c, card, Modifier.padding(vertical = 10.dp).align(Alignment.CenterHorizontally).fillMaxWidth(0.82f).clickable(onClickLabel = "Opens the original", role = Role.Button) { nav.navigate(Routes.original(id)) }.testTag("story-card"), 1400, 1.2f)
                            Text(if (card.files.size > 1) "${card.files.size} pictures, kept exactly as photographed. Tap to look closely." else "Kept exactly as photographed. Tap to look closely.", Modifier.align(Alignment.CenterHorizontally), color = p.soft, fontSize = 15.sp, textAlign = TextAlign.Center)
                        } else InviteRow(Glyph.Card, "Keep the handwritten card", "Photograph the card or the page. The recipe can be typed or read later; the handwriting is kept as it is.", Modifier.testTag("story-card-add")) { askCard = true }
                    }
                }
                item(key = "memories") {
                    Column(Modifier.fillMaxWidth().padding(top = 22.dp)) {
                        SectionHeading("Memories") { if (f.memories.isNotEmpty()) InkLink("Add", { newMemory = true }, Modifier.testTag("memory-add"), Glyph.Plus) }
                        if (f.memories.isEmpty()) InviteRow(Glyph.HeartFull, "Add the first memory", "The day it was made, who was there, what went wrong.", Modifier.testTag("memory-add")) { newMemory = true }
                    }
                }
                items(f.memories.sortedByDescending { it.date }, key = { "m:" + it.id }) { m -> MemoryRow(c, m, onEdit = { memory = m }) }
            }
        }
    }

    if (r != null && editing) StorySheet(c, id, r.family ?: FamilyStory(), { editing = false }) { s -> keep { it.copy(from = s.from.trim(), since = s.since.trim(), place = s.place.trim(), occasion = s.occasion.trim(), story = s.story.trim()) }; editing = false }
    if (askPhoto) PhotoSheet("Add a family photo", { askPhoto = false }, photoPick, "The people, the kitchen, the table. You can write who is in it next.")
    if (askCard) PhotoSheet("Keep the handwritten card", { askCard = false }, cardPick, "Lay it flat in good light. The picture is stored exactly as you take it.")
    if (newMemory) MemorySheet(c, null, { newMemory = false }) { m -> keep { it.copy(memories = it.memories + m) }; newMemory = false }
    memory?.let { m ->
        MemorySheet(c, m, { memory = null }, onDelete = {
            memory = null
            lasting.launch { c.repo.editRecipe(id) { it.withStory { f -> f.copy(memories = f.memories.filter { x -> x.id != m.id }) } }; snack.undoable("Memory removed") { c.repo.editRecipe(id) { it.withMemory(m) } } }
        }) { n -> keep { it.copy(memories = it.memories.map { x -> if (x.id == n.id) n else x }) }; memory = null }
    }
    val photos = r?.family?.photos.orEmpty()
    viewing?.let { name ->
        if (photos.any { it.file == name }) PhotoViewer(c, photos, name, { viewing = null }, onCaption = { file, text -> change { it.copy(photos = it.photos.map { x -> if (x.file == file) x.copy(caption = text.trim()) else x }) } }, onRemove = { x ->
            viewing = null; val at = photos.indexOf(x)
            lasting.launch { c.repo.editRecipe(id) { it.withStory { f -> f.copy(photos = f.photos - x) } }; snack.undoable("Photo removed") { c.repo.editRecipe(id) { it.withStory { f -> f.copy(photos = f.photos.toMutableList().also { l -> l.add(at.coerceIn(0, l.size), x) }) } } } }
        })
    }
}

/** "Once upon a time" with a large first letter, as in a storybook. */
private fun raisedInitial(text: String, color: Color) = buildAnnotatedString {
    val first = text.firstOrNull()
    if (first == null || !first.isLetter()) append(text)
    else { withStyle(SpanStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 38.sp, color = color)) { append(first) }; append(text.drop(1)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowFacts(facts: List<Pair<ImageVector, String>>) {
    val p = paperNow; val known = facts.filter { it.second.isNotBlank() }
    if (known.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        known.forEach { (icon, text) -> Row(verticalAlignment = Alignment.CenterVertically) { Ink(icon, p.rule, 20.dp); Spacer(Modifier.width(7.dp)); Text(text, color = p.ink, fontFamily = StoryFont, fontSize = 17.sp, lineHeight = 23.sp) } }
    }
}

@Composable
private fun InviteRow(icon: ImageVector, title: String, note: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = paperNow
    Row(modifier.fillMaxWidth().dashed(p.rule).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = title, role = Role.Button, onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Ink(icon, p.accent, 26.dp); Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) { Text(title, Modifier.wholeWords(), color = p.heading, fontWeight = FontWeight.SemiBold, fontSize = 17.sp); Text(note, color = p.soft, fontSize = 15.sp, lineHeight = 20.sp) }
    }
}

/** An empty place waiting for something: a dashed line, as around a photo corner. */
fun Modifier.dashed(color: Color, corner: androidx.compose.ui.unit.Dp = 12.dp): Modifier = drawBehind {
    val s = 1.6.dp.toPx()
    drawRoundRect(color, Offset(s / 2, s / 2), Size(size.width - s, size.height - s), CornerRadius(corner.toPx()), Stroke(s, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 5.dp.toPx()))))
}

/** Family photographs laid out as they would be on a kitchen table: one large, or two to a row, each a little askew. */
@Composable
private fun PhotoWall(c: AppContainer, photos: List<FamilyPhoto>, onOpen: (String) -> Unit, onAdd: () -> Unit) {
    val p = paperNow; val turns = listOf(-2.4f, 1.9f, 1.4f, -1.7f, -1.2f, 2.3f)
    Column(Modifier.fillMaxWidth().padding(top = 14.dp).testTag("photo-wall"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        if (photos.size == 1) PhotoPrint(c.photos, photos[0].file, Modifier.fillMaxWidth(0.84f).testTag("family-photo:0"), turns[0], photos[0].caption, onClick = { onOpen(photos[0].file) }, onClickLabel = "Opens the photo")
        else photos.chunked(2).forEachIndexed { r, row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                row.forEachIndexed { i, ph -> PhotoPrint(c.photos, ph.file, Modifier.weight(1f).testTag("family-photo:${r * 2 + i}"), turns[(r * 2 + i) % turns.size], ph.caption, ratio = 1f, onClick = { onOpen(ph.file) }, onClickLabel = "Opens the photo") }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (photos.isEmpty()) InviteRow(Glyph.Picture, "Add a family photo", "The people behind it, or the table it was served at.", Modifier.testTag("story-photo"), onAdd)
        else InkLink("Add another photo", onAdd, Modifier.testTag("story-photo"), Glyph.Plus, p.accent)
    }
}

/** The handwritten original as a print; loaded from the originals store, never altered. */
@Composable
fun CardThumb(c: AppContainer, source: OriginalSource, modifier: Modifier = Modifier, maxEdge: Int = 700, turn: Float = -2.2f) {
    val name = (0 until source.files.size).firstNotNullOfOrNull { i -> source.best(i)?.takeIf { c.originals.exists(it) } }
    Box(modifier.rotate(turn).shadow(5.dp, RoundedCornerShape(3.dp), ambientColor = Color(0x883A2A14), spotColor = Color(0x883A2A14)).background(Color(0xFFFFFCF5)).padding(7.dp).semantics { contentDescription = "The original card" }) {
        if (name != null) FileImage(c.originals.file(name), Modifier.fillMaxWidth(), maxEdge)
        else Box(Modifier.fillMaxWidth().aspectRatio(1.4f), contentAlignment = Alignment.Center) { Ink(Glyph.Card, LightPaper.soft, 34.dp) }
    }
}

@Composable
fun MemoryRow(c: AppContainer, m: Memory, onEdit: (() -> Unit)? = null) {
    val p = paperNow
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).then(if (onEdit != null) Modifier.clickable(onClickLabel = "Edit this memory", role = Role.Button, onClick = onEdit) else Modifier).padding(vertical = 10.dp).testTag("memory:${m.id}"), verticalAlignment = Alignment.CenterVertically) {
        if (m.photo != null) PhotoPrint(c.photos, m.photo, Modifier.width(108.dp).padding(end = 0.dp), if (m.id.hashCode() % 2 == 0) -2.5f else 2f, ratio = 1f, description = "Photo from ${dayText(m.date).ifEmpty { "this memory" }}")
        else Box(Modifier.size(38.dp).clip(CircleShape).background(p.sage), contentAlignment = Alignment.Center) { Ink(Glyph.HeartFull, p.accent, 19.dp) }
        Spacer(Modifier.width(if (m.photo != null) 17.dp else 13.dp))
        Column(Modifier.weight(1f)) {
            if (m.date.isNotBlank()) Handwritten(dayText(m.date), size = 22.sp)
            if (m.text.isNotBlank()) Text(m.text, style = TextStyle(fontFamily = StoryFont, fontSize = 17.sp, lineHeight = 25.sp, color = p.ink, lineBreak = CalmLines))
            if (m.by.isNotBlank()) Text("Remembered by ${m.by}", color = p.soft, fontSize = 14.sp)
        }
    }
}

@Composable
private fun PhotoSheet(title: String, onDismiss: () -> Unit, pick: PhotoPickers, note: String) = PaperSheet(title, onDismiss, note) {
    SheetAction(Glyph.Camera, "Take a photo", { onDismiss(); pick.camera() })
    SheetAction(Glyph.Picture, "Choose from gallery", { onDismiss(); pick.gallery() })
}

/** The questions someone would ask at the kitchen table. All of them can be left empty. */
@Composable
private fun StorySheet(c: AppContainer, id: String, now: FamilyStory, onDismiss: () -> Unit, onSave: suspend (FamilyStory) -> Unit) {
    val saving = rememberSaving()
    val words = remember(now) { now.copy(photos = emptyList(), memories = emptyList()) }
    val s = rememberUnsaved(c.unsaved, "story:$id", words, FamilyStory.serializer())
    PaperSheet("Its story", onDismiss, if (s.continued) null else "Answer what you know, in your own words. Leave the rest empty.") {
        if (s.continued) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(paperNow.butter).padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Here is what you were writing.", Modifier.weight(1f).padding(vertical = 10.dp), color = paperNow.ink, fontSize = 16.sp); InkLink("Start over", { s.startOver() })
        }
        PaperField(s.value.from, { s.value = s.value.copy(from = it) }, "Whose recipe is it?", Modifier.testTag("story-from"), "Grandma Rose", keyboard = Words)
        PaperField(s.value.since, { s.value = s.value.copy(since = it) }, "Since when?", Modifier.testTag("story-since"), "around 1962")
        PaperField(s.value.occasion, { s.value = s.value.copy(occasion = it) }, "When is it made?", Modifier.testTag("story-occasion"), "Every Christmas Eve")
        PaperField(s.value.place, { s.value = s.value.copy(place = it) }, "Where does it come from?", Modifier.testTag("story-place"), "Her kitchen in Galway", keyboard = Words)
        PaperField(s.value.story, { s.value = s.value.copy(story = it) }, "The story", Modifier.testTag("story-words"), "She never measured the flour. I stood beside her with a cup and a pencil, and this is what I caught…", 6, story = true)
        NotKeptYet(saving)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton("Cancel", { s.done(); onDismiss() }, Modifier.weight(1f), Tone.PAPER)
            PaintedButton("Save", { val words = s.value; saving { onSave(words); s.done() } }, Modifier.weight(1.4f).testTag("story-save"))
        }
    }
}
private val Words = androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Words)

/** A few words and perhaps a photo about one time it was made. [onSave] closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MemorySheet(c: AppContainer, existing: Memory?, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, onSave: suspend (Memory) -> Unit) {
    val p = paperNow; val scope = rememberScope(); val saving = rememberSaving(); val snack = LocalSnack.current
    val today = remember { Instant.ofEpochMilli(c.clock()).atZone(ZoneId.systemDefault()).toLocalDate() }
    val s = rememberUnsaved(c.unsaved, "memory:${existing?.id ?: "new"}", existing ?: Memory(id = "", date = today.toString()), Memory.serializer())
    var picking by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    val pick = rememberPhotoPickers({ uri: Uri -> scope.launch { val n = withContext(Dispatchers.IO) { c.photos.saveFromUri(uri) }; if (n != null) { s.value = s.value.copy(photo = n); problem = null } else problem = "That photo couldn’t be used." } }, { problem = it })
    PaperSheet(if (existing == null) "Keep a memory" else "This memory", onDismiss) {
        val m = s.value
        if (m.photo != null) Box(Modifier.align(Alignment.CenterHorizontally).fillMaxWidth(0.62f).padding(vertical = 6.dp)) {
            PhotoPrint(c.photos, m.photo, Modifier.fillMaxWidth(), -1.8f, description = "Photo for this memory")
            SealButton(Glyph.Close, "Remove the photo", { s.value = m.copy(photo = null) }, Modifier.align(Alignment.TopEnd).offset(12.dp, (-10).dp))
        } else FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PaintedButton("Take a photo", { pick.camera() }, tone = Tone.SAGE, icon = Glyph.Camera, fontSize = 16.sp, minHeight = 50.dp)
            PaintedButton("From gallery", { pick.gallery() }, tone = Tone.SAGE, icon = Glyph.Picture, fontSize = 16.sp, minHeight = 50.dp)
        }
        PaperField(m.text, { s.value = s.value.copy(text = it); problem = null }, "What happened?", Modifier.testTag("memory-text"), "Everyone came for Mum’s 70th. Not a crumb left.", 3, story = true)
        Text("When?", color = p.heading, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Chip("Today", m.date == today.toString(), { s.value = s.value.copy(date = today.toString()) })
            val other = m.date.isNotBlank() && m.date != today.toString()
            Chip(if (other) dayText(m.date, today) else "Another day", other, { picking = true }, Modifier.testTag("memory-date"), Glyph.Calendar)
            Chip("Nobody remembers", m.date.isBlank(), { s.value = s.value.copy(date = "") })
        }
        PaperField(m.by, { s.value = s.value.copy(by = it) }, "Who remembers it?", Modifier.testTag("memory-by"), "Your name", keyboard = Words)
        problem?.let { Text(it, color = p.error, fontSize = 15.sp, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
        NotKeptYet(saving)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (onDelete != null) PaintedButton("Remove", { s.done(); onDelete() }, Modifier.weight(1f).testTag("memory-delete"), Tone.PAPER)
            else PaintedButton("Cancel", { s.done(); onDismiss() }, Modifier.weight(1f), Tone.PAPER)
            PaintedButton("Save", {
                if (s.value.text.isBlank() && s.value.photo == null) problem = "Write a few words or add a photo first."
                else { val m = s.value.copy(id = s.value.id.ifBlank { newId() }, text = s.value.text.trim(), by = s.value.by.trim()); saving { onSave(m); s.done() } }
            }, Modifier.weight(1.4f).testTag("memory-save"))
        }
    }
    if (picking) {
        val start = runCatching { LocalDate.parse(s.value.date) }.getOrDefault(today)
        val state = rememberDatePickerState(start.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), yearRange = 1900..today.year)
        DatePickerDialog({ picking = false }, confirmButton = { NotTappedTwice(); TextButton({ state.selectedDateMillis?.let { s.value = s.value.copy(date = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }; picking = false }) { Text("Choose") } }, dismissButton = { TextButton({ picking = false }) { Text("Cancel") } }) { DatePicker(state) }
    }
}

/** One photograph at a time on a dark table, with room underneath to write who is in it. */
@Composable
private fun PhotoViewer(c: AppContainer, photos: List<FamilyPhoto>, first: String, onDismiss: () -> Unit, onCaption: (String, String) -> Unit, onRemove: (FamilyPhoto) -> Unit) {
    val pager = rememberPagerState(photos.indexOfFirst { it.file == first }.coerceAtLeast(0)) { photos.size }
    val at = photos.getOrNull(pager.currentPage) ?: return
    var text by remember(at.file) { mutableStateOf(at.caption) }
    fun keep() { if (text.trim() != at.caption) onCaption(at.file, text) }
    val shows by c.prefs.fridgePhoto.collectAsState(); var pinned by remember { mutableStateOf(c.prefs.fridgePinned) }; val up = shows && pinned == at.file
    LaunchedEffect(text) { if (text.trim() != at.caption) { kotlinx.coroutines.delay(700); keep() } }
    WholeScreen({ keep(); onDismiss() }, dark = true) {
        Column(Modifier.namedForTests().fillMaxSize().background(Color(0xFF1B1712)).windowInsetsPadding(WindowInsets.safeDrawing).testTag("photo-viewer"), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CompositionLocalProvider(LocalPaper provides LightPaper) {
                    SealButton(Glyph.Back, "Close the photo", { keep(); onDismiss() }, Modifier.testTag("viewer-close"))
                    Text(if (photos.size > 1) "${pager.currentPage + 1} of ${photos.size}" else "", Modifier.weight(1f), color = Color(0xFFEFE3CB), textAlign = TextAlign.Center, fontSize = 16.sp)
                    SealButton(Glyph.Trash, "Remove this photo", { onRemove(at) }, Modifier.testTag("viewer-remove"), tint = LightPaper.error)
                }
            }
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { photos.getOrNull(it)?.file ?: it }) { i -> photos.getOrNull(i)?.let { PhotoImage(c.photos, it.file, Modifier.fillMaxSize().padding(horizontal = 12.dp), "", 2048, it.caption.ifBlank { "Family photo" }, ContentScale.Fit) } }
            Box(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(14.dp)) { CompositionLocalProvider(LocalPaper provides LightPaper) {
                Column(Modifier.fillMaxWidth().tornPaper(LightPaper.card, LightPaper.fiber, seed = 12).padding(16.dp)) { 
                    PaperField(text, { text = it }, "Who is this, and when?", Modifier.testTag("photo-caption"), "Rose and Billy, Galway, 1962", 2)
                    InkLink(if (up) "On the fridge. Take it down" else "Put it on the fridge", {
                        pinned = if (up) "" else at.file; c.prefs.fridgePinned = pinned; if (pinned.isNotEmpty()) c.prefs.setFridgePhoto(true)
                    }, Modifier.testTag("photo-fridge"), if (up) Glyph.Check else Glyph.Pin, hint = "Shows this photo on the refrigerator of the Kitchen Hub")
                }
            } }
        }
    }
}
