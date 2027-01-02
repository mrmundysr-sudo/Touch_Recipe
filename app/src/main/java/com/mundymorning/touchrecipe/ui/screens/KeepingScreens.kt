package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.Kept
import com.mundymorning.touchrecipe.core.model.KeptVersion
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.model.RecipeCompare
import com.mundymorning.touchrecipe.core.model.SourceKind
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "Today, 3:41 PM" or "December 24, 2026, 3:41 PM". */
fun momentText(at: Long): String {
    val t = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
    // "December 20," and "2:40 PM" each stay on one line
    return dayText(t.toLocalDate().toString()).replaceFirst(' ', '\u00A0') + ", " + t.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.getDefault())).replace(' ', '\u00A0')
}

/** The same inside a sentence: “Deleted today, 3:41 PM”, but “Deleted December 24, 2026, 3:41 PM”. */
fun momentInside(at: Long): String = momentText(at).let { t -> if (t.startsWith("Today") || t.startsWith("Yesterday")) t.replaceFirstChar { it.lowercase() } else t }

/** A page with a back button, its name in the magazine's lettering, and a list. */
@Composable
fun PlainPage(title: String, onBack: () -> Unit, corner: String? = "sage_sprig", cornerWidth: androidx.compose.ui.unit.Dp = 96.dp, bottomBar: (@Composable () -> Unit)? = null, backTag: String = "page-back", scrolled: (() -> Int)? = null, content: @Composable BoxScope.() -> Unit) =
    PageFrame(title, corner = corner.takeIf { !largeText }, cornerWidth = cornerWidth, scrolled = scrolled, topBar = {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 18.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = headLine) {
            SealButton(Glyph.Back, "Back", onBack, Modifier.testTag(backTag)); Spacer(Modifier.width(13.dp))
            Text(title, Modifier.weight(1f).padding(end = if (corner != null && !largeText) (cornerWidth - 34.dp).coerceIn(0.dp, 62.dp) else 0.dp).wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 29.sp, color = paperNow.heading)
        }
    }, bottomBar = bottomBar, content = content)

/** Beside a title that runs over several lines at very large text, Back stays at the top: always in the same place, and never under a message. */
internal val headLine: Alignment.Vertical @Composable get() = if (largeText) Alignment.Top else Alignment.CenterVertically

/** When there is nothing to show: the kitchen cat, one sentence, and at most one thing to do. */
@Composable
fun EmptyPage(title: String, text: String, modifier: Modifier = Modifier, art: String = "kitchen_cat", action: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, artWidth: androidx.compose.ui.unit.Dp = 210.dp, onAction: () -> Unit = {}) {
    val p = paperNow
    Column(modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ArtPiece(art, Modifier.width(artWidth))
        Text(title, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp, color = p.heading, textAlign = TextAlign.Center)
        Text(text, color = p.soft, fontSize = 17.sp, lineHeight = 24.sp, textAlign = TextAlign.Center)
        if (action != null) PaintedButton(action, onAction, Modifier.padding(top = 6.dp), icon = icon)
    }
}

/** Every earlier version of one recipe. Going back to one keeps today's as another, so nothing here can lose anything. */
@Composable
fun VersionsScreen(c: AppContainer, nav: NavController, id: String) {
    val p = paperNow; val lasting = rememberLastingScope(); val snack = LocalSnack.current
    val versions by remember(id) { c.repo.versions(id) }.collectAsState(initial = null)
    val now by remember(id) { c.repo.recipe(id) }.collectAsState(initial = null)
    var open by remember { mutableStateOf<KeptVersion?>(null) }
    val place = rememberLazyListState()
    PlainPage("Earlier versions", { nav.goBackOr(Routes.detail(id)) }, scrolled = place::moved) {
        val list = versions ?: return@PlainPage; val current = now ?: return@PlainPage
        if (list.isEmpty()) EmptyPage("Nothing has changed yet", "When this recipe is changed, the way it was is kept here.", Modifier.align(Alignment.Center))
        else LazyColumn(Modifier.fillMaxSize().testTag("versions"), place, contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("“${current.title}” as it was before each change, newest first. The last ${com.mundymorning.touchrecipe.data.Repository.KEEP_VERSIONS} are kept.", color = p.soft, fontSize = 16.sp, lineHeight = 22.sp) }
            itemsIndexed(list, key = { _, v -> v.id }) { i, v ->
                val next = if (i == 0) current else list[i - 1].recipe
                Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = v.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = "Shows this version", role = Role.Button) { open = v }.padding(16.dp).testTag("version:$i")) {
                    Text((if (v.kind == Kept.REPLACED) "Replaced " else "Changed ") + momentInside(v.at), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = p.heading)
                    RecipeCompare.differences(v.recipe, next).ifEmpty { listOf("Small changes") }.take(5).forEach { Text("· $it", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp) }
                    Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { Text("See how it was", color = p.accent, fontWeight = FontWeight.SemiBold, fontSize = 15.sp); Ink(Glyph.Chevron, p.accent, 17.dp) }
                }
            }
        }
    }
    open?.let { v ->
        PaperSheet(v.recipe.title.ifBlank { "Untitled recipe" }, { open = null }, "As it was before the change ${momentInside(v.at)}") {
            PaintedButton("Go back to this version", {
                open = null
                lasting.launch { val before = now; c.repo.returnTo(v.id); snack.undoable("This version is the recipe again") { before?.let { c.repo.saveRecipe(it) } } }
            }, Modifier.fillMaxWidth().testTag("version-restore"), icon = Glyph.History)
            Text("Today’s version is kept here too.", color = p.soft, fontSize = 15.sp)
            RecipeGlance(v.recipe, c)
        }
    }
}

/** A recipe to look at, not to change: used for earlier versions, deleted recipes and recipes someone has sent. */
@Composable
fun RecipeGlance(r: Recipe, c: AppContainer? = null) {
    val p = paperNow; var n = 0
    if (r.photo != null && c != null && c.photos.exists(r.photo)) PhotoImage(c.photos, r.photo, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(10.dp)), r.title, 1000, "Photo of ${r.title}")
    r.family?.byLineOnPage?.takeIf { it.isNotEmpty() }?.let { Handwritten(it, size = 23.sp) }
    val calm = TextStyle(fontFamily = StoryFont, fontSize = 16.sp, lineHeight = 23.sp, color = p.ink, lineBreak = CalmLines)
    if (r.description.isNotBlank()) Text(r.description, style = calm)
    metaLine(r).takeIf { it.isNotEmpty() }?.let { Text(it, color = p.soft, fontSize = 15.sp) }
    if (r.ingredients.isNotEmpty()) SectionHeading("Ingredients", size = 20.sp)
    r.ingredients.forEach { if (it.header) Text(it.text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 17.sp) else Text(boldAmount(it.text), Modifier.fillMaxWidth().ruled(p.line).padding(vertical = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp) }
    if (r.directions.isNotEmpty()) SectionHeading("Directions", size = 20.sp)
    r.directions.forEach { d -> if (d.header) Text(d.text, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, color = p.heading, fontSize = 17.sp) else Row(Modifier.padding(vertical = 4.dp)) { NumberSeal(++n, size = 27.dp); Spacer(Modifier.width(10.dp)); Text(d.text, color = p.ink, fontSize = 16.sp, lineHeight = 23.sp) } }
    if (r.notes.isNotBlank()) { SectionHeading("Notes", size = 20.sp); Text(r.notes, style = calm) }
    r.family?.story?.takeIf { it.isNotBlank() }?.let { SectionHeading("The story behind it", size = 20.sp); Text(it, style = calm) }
}

/** Deleted recipes wait here until someone removes them on purpose. They never disappear by themselves. */
@Composable
fun DeletedScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val scope = rememberCoroutineScope(); val snack = LocalSnack.current
    val list by remember { c.repo.deletedRecipes() }.collectAsState(initial = null)
    var open by remember { mutableStateOf<KeptVersion?>(null) }
    var forget by remember { mutableStateOf<List<KeptVersion>?>(null) }
    fun back(k: KeptVersion) = scope.launch {
        val r = c.repo.bringBack(k.id)
        if (r != null) { val a = snack.also { it.currentSnackbarData?.dismiss() }.showSnackbar("“${r.title}” is back in your collection.", "Open", true); if (a == androidx.compose.material3.SnackbarResult.ActionPerformed) nav.navigate(Routes.detail(r.id)) }
    }
    val place = rememberLazyListState()
    MovesWith(list?.size)
    PlainPage("Recently deleted", { nav.goBackOr(Routes.DRAWER) }, scrolled = place::moved) {
        val l = list ?: return@PlainPage
        if (l.isEmpty()) EmptyPage("Nothing here", "A recipe you delete waits here, with its story and photos, until you remove it for good.", Modifier.align(Alignment.Center))
        else LazyColumn(Modifier.fillMaxSize().testTag("deleted-list"), place, contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { Text("These stay until you remove them. Nothing is deleted by itself.", color = p.soft, fontSize = 16.sp, lineHeight = 22.sp) }
            items(l, key = { it.id }) { k ->
                Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = k.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).padding(14.dp).testTag("deleted:${k.recipeId}")) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Shows this recipe", role = Role.Button) { open = k }, verticalAlignment = Alignment.CenterVertically) {
                        DishPicture(c, k.photo, k.title, k.recipe.categoryIds, k.recipeId, Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)), 300)
                        Spacer(Modifier.width(13.dp))
                        Column(Modifier.weight(1f)) {
                            Text(k.title.ifBlank { "Untitled recipe" }, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 22.sp, color = p.heading)
                            Text("Deleted ${momentInside(k.at)}", color = p.soft, fontSize = 14.sp)
                        }
                    }
                    Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PaintedButton("Bring back", { back(k) }, Modifier.weight(1f).testTag("bring-back"), Tone.GREEN, Glyph.Undo, fontSize = 16.sp, minHeight = 48.dp)
                        PaintedButton("Remove for good", { forget = listOf(k) }, Modifier.weight(1f).testTag("remove-for-good"), Tone.PAPER, fontSize = 16.sp, minHeight = 48.dp)
                    }
                }
            }
            if (l.size > 1) item { InkLink("Remove all ${l.size} for good", { forget = l }, icon = Glyph.Trash, color = p.error) }
        }
    }
    open?.let { k -> PaperSheet(k.title.ifBlank { "Untitled recipe" }, { open = null }) { PaintedButton("Bring back", { open = null; back(k) }, Modifier.fillMaxWidth().testTag("bring-back-now"), Tone.GREEN, Glyph.Undo); RecipeGlance(k.recipe, c) } }
    forget?.let { l ->
        ConfirmDialog(if (l.size == 1) "Remove “${l[0].title}” for good?" else "Remove ${l.size} recipes for good?", "The recipe, its story, its photos and the original card are deleted from this phone. This can’t be undone.".let { if (l.size == 1) it else it.replace("The recipe, its story, its photos and the original card are", "The recipes, their stories, their photos and the original cards are") },
            "Remove for good", destructive = true, onDismiss = { forget = null }, onConfirm = { forget = null; scope.launch { withContext(Dispatchers.IO) { c.housekeeping.removeForGood(l.map { it.id }) }; snack.say(if (l.size == 1) "Removed for good." else "${l.size} recipes removed for good.") } })
    }
}

/** Everything that was begun and not finished: a page still open in the editor, an import nobody has looked over yet, and what was put aside for later. */
@Composable
fun UnfinishedScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val tick by c.drafts.changes.collectAsState(); val open by c.editor.open.collectAsState(); val waiting by c.importSession.draft.collectAsState()
    val drafts = remember(tick) { c.drafts.all() }
    var deleting by remember { mutableStateOf<RescueDraft?>(null) }; val scope = rememberCoroutineScope(); val snack = LocalSnack.current
    // an import that waits comes first on the page for new recipes, so it moves to this list before another one is opened there
    fun open(e: com.mundymorning.touchrecipe.data.OpenEdit) {
        val other = e.editId == null && waiting?.let { !e.isOf(it) } == true
        if (other && draftFromImport(c) == null) scope.launch { snack.say("It can’t be opened right now. The phone may be full. Nothing was lost.") } else nav.navigate(Routes.review(e.editId))
    }
    val place = rememberLazyListState()
    MovesWith(drafts.size)
    PlainPage("Unfinished Recipes", { nav.goBackOr(Routes.IMPORT) }, scrolled = place::moved) {
        if (drafts.isEmpty() && open == null && waiting == null) EmptyPage("Nothing is waiting", "When you put a recipe aside before it is finished, it is kept here together with its original.", Modifier.align(Alignment.Center).testTag("unfinished-empty"))
        else LazyColumn(Modifier.fillMaxSize().testTag("unfinished-list"), place, contentPadding = PaddingValues(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            open?.takeIf { !it.isEmpty }?.let { e ->
                item(key = "open") {
                    Begun(c, e.recipe, if (e.editId != null) "Changes that are not saved yet" else "Still being written", momentText(e.savedAt), null, "Carry on writing", Modifier.testTag("unfinished-open")) { open(e) }
                }
            }
            waiting?.takeIf { open?.isOf(it) != true }?.let { d ->
                item(key = "waiting") { Begun(c, d.recipe.copy(photo = c.importSession.photoFile ?: d.recipe.photo), "Just brought in, not looked over yet", null, null, "Look it over", Modifier.testTag("unfinished-waiting")) { nav.navigate(Routes.review()) } }
            }
            items(drafts, key = { it.id }) { d ->
                val from = when (d.source.kind) { SourceKind.WEB -> "From a website"; SourceKind.PDF -> "From a PDF"; SourceKind.IMAGE -> "From a photo or scan"; SourceKind.TEXT -> "From pasted text"; else -> null }
                Begun(c, d.recipe, listOfNotNull(from, "changes to a saved recipe".takeIf { d.recipeId != null }).joinToString(", ").replaceFirstChar { it.uppercase() }, momentText(d.updatedAt),
                    if (d.openQuestions > 0) "${count(d.openQuestions, "question")} for the family" else null, "Carry on", Modifier.testTag("unfinished:${d.id}"), d.source.files.firstOrNull().takeIf { d.source.kind == SourceKind.IMAGE }, { deleting = d }) { nav.navigate(Routes.rescue(d.id)) }
            }
            item(key = "room") { Text("The pages, photos and PDFs your recipes came from take up ${sizeText(c.originals.bytesUsed())} on this phone. They go only when you remove them.", Modifier.padding(top = 6.dp).testTag("originals-usage"), color = p.soft, fontSize = 15.sp, lineHeight = 21.sp) }
        }
    }
    deleting?.let { d ->
        ConfirmDialog("Delete “${d.recipe.title.ifBlank { "Untitled recipe" }}”?", "The unfinished work is removed, and so is the stored copy of its original (${sizeText(c.originals.bytesOf(d.source.allFiles))}) unless a saved recipe uses it. This cannot be undone.", "Delete", destructive = true,
            onDismiss = { deleting = null }, onConfirm = { c.drafts.delete(d.id); c.originals.deleteUnreferenced(d.source.allFiles, c.drafts); deleting = null })
    }
}

/** One recipe that was begun: how far it is, where it came from, and the way back into it. */
@Composable
private fun Begun(c: AppContainer, r: Recipe, state: String, at: String?, asks: String?, go: String, modifier: Modifier = Modifier, page: String? = null, onDelete: (() -> Unit)? = null, onOpen: () -> Unit) {
    val p = paperNow; val lines = r.ingredients.count { !it.header && it.text.isNotBlank() }; val steps = r.directions.count { !it.header && it.text.isNotBlank() }
    Column(modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = r.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = go, role = Role.Button, onClick = onOpen).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val photo = r.photo?.takeIf { c.photos.exists(it) }; val card = page?.takeIf { photo == null && c.originals.exists(it) }
            if (card != null) OriginalThumb(c, card, Modifier.size(64.dp).clip(RoundedCornerShape(9.dp))) else DishPicture(c, photo, r.title, r.categoryIds, r.id, Modifier.size(64.dp).clip(RoundedCornerShape(9.dp)), 300)
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                RecipeName(r.title, 18.sp, 23.sp, if (largeText) 4 else 2)
                Text(if (lines + steps == 0) "No ingredients or steps yet" else if (steps == 0) "${count(lines, "ingredient")}, no steps yet" else if (lines == 0) "${count(steps, "step")}, no ingredients yet" else "${count(lines, "ingredient")}, ${count(steps, "step")}", color = p.ink, fontSize = 15.sp, lineHeight = 20.sp)
                listOfNotNull(state.ifBlank { null }, at).forEach { Text(it, color = p.soft, fontSize = 14.sp, lineHeight = 19.sp) }
                if (asks != null) Text(asks, color = p.accent, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            InkLink(go, onOpen, Modifier.weight(1f), Glyph.Forward)
            if (onDelete != null) IconButtonBox("Delete this unfinished recipe", Glyph.Trash, p.soft, iconSize = 20.dp) { onDelete() }
        }
    }
}

/** A small look at a scanned page. */
@Composable
private fun OriginalThumb(c: AppContainer, file: String, modifier: Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    @Suppress("ProduceStateDoesNotAssignValue")
    val bmp by produceState<android.graphics.Bitmap?>(null, file) { value = withContext(Dispatchers.IO) { runCatching { com.mundymorning.touchrecipe.data.ImageLoader.decode(context, android.net.Uri.fromFile(c.originals.file(file)), 300) }.getOrNull() } }
    Box(modifier.paper(paperNow.lifted)) { bmp?.let { androidx.compose.foundation.Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) } }
}
