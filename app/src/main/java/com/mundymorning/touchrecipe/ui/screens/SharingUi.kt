package com.mundymorning.touchrecipe.ui.screens

import com.mundymorning.touchrecipe.core.search.SearchWords
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.backup.BackupException
import com.mundymorning.touchrecipe.core.backup.ShareNote
import com.mundymorning.touchrecipe.core.model.Cookbook
import com.mundymorning.touchrecipe.core.model.Recipe
import com.mundymorning.touchrecipe.core.share.RecipeShare
import com.mundymorning.touchrecipe.core.share.RecipeShare.Choice
import com.mundymorning.touchrecipe.core.share.RecipeShare.State
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.data.Arrival
import com.mundymorning.touchrecipe.data.ShareFile
import com.mundymorning.touchrecipe.data.ShareWeight
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.components.toggleable
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun msgOf(e: Throwable) = if (e is BackupException) (e.message ?: "That didn’t work. Nothing was changed.") else "That didn’t work. Nothing was changed."
private const val MAIL_LIMIT = 20L * 1024 * 1024

/**
 * Sending recipes: choose them, sign them, and hand one file to whichever app the person likes (Quick Share, Messages, e-mail, Drive).
 * Nothing passes through a server of ours. Opened from a recipe, that recipe is already in the parcel.
 */
@Composable
fun SendScreen(c: AppContainer, nav: NavController, ids: List<String>, bookId: String = "") {
    val all by remember { c.repo.recipes() }.collectAsState(initial = null)
    var chosen by rememberSaveable { mutableStateOf(ArrayList(ids)) }
    var choosing by rememberSaveable { mutableStateOf(ids.isEmpty()) }
    val recipes = all ?: run { PlainPage("Send recipes", { nav.goBackOr(Routes.HUB) }) { }; return }
    if (bookId.isNotEmpty()) {
        val book by remember(bookId) { c.repo.cookbook(bookId) }.collectAsState(null); val by = remember(recipes) { recipes.associateBy { it.id } }
        book?.let { b -> Parcel(c, b.recipeIds.mapNotNull(by::get), { nav.goBackOr(Routes.COOKBOOKS) }, b) { nav.goBackOr(Routes.COOKBOOKS) } } ?: PlainPage("Send the cookbook", { nav.goBackOr(Routes.COOKBOOKS) }) { }
        return
    }
    val picked = remember(recipes, chosen) { val by = recipes.associateBy { it.id }; chosen.mapNotNull { by[it] } }
    BackHandler(!choosing && ids.isEmpty()) { choosing = true }
    if (choosing || picked.isEmpty()) ChooseRecipes(c, recipes, chosen.toSet(), { chosen = ArrayList(it) }, { nav.goBackOr(Routes.HUB) }) { choosing = false }
    else Parcel(c, picked, { if (ids.isEmpty()) choosing = true else nav.goBackOr(Routes.HUB) }) { choosing = true }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChooseRecipes(
    c: AppContainer, recipes: List<Recipe>, chosen: Set<String>, onChosen: (Set<String>) -> Unit, onBack: () -> Unit, title: String = "Send recipes",
    words: String = "They arrive just as they are here, with their photos and stories. Yours stay as they are.", verb: String = "Next", onNext: () -> Unit,
) {
    val p = paperNow
    var only by rememberSaveable { mutableStateOf("") }; var find by rememberSaveable { mutableStateOf("") }
    val sorted = remember(recipes) { recipes.sortedBy { it.title.trim().lowercase() } }
    val family = remember(recipes) { recipes.count { it.family?.isEmpty == false } }; val hearts = remember(recipes) { recipes.count { it.favorite } }
    val shown = remember(sorted, only, find) { val asked = SearchWords.of(find); sorted.filter { r -> (only != "family" || r.family?.isEmpty == false) && (only != "hearts" || r.favorite) && SearchWords.allIn(r.searchText, asked) } }
    val place = rememberLazyListState()
    PlainPage(title, onBack, corner = "thyme", cornerWidth = 58.dp, scrolled = place::moved, bottomBar = {
        Box(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
            PaintedButton(if (chosen.isEmpty()) "Choose recipes" else "$verb: ${count(chosen.size, "recipe")}", onNext, Modifier.fillMaxWidth().testTag("send-next"), enabled = chosen.isNotEmpty(), trailing = if (chosen.isEmpty()) null else Glyph.Forward)
        }
    }) {
        if (recipes.isEmpty()) { EmptyPage("Nothing to send yet", "Save a recipe first. Then you can send it to anyone in the family who has Touch Recipe.", Modifier.align(Alignment.Center)); return@PlainPage }
        LazyColumn(Modifier.fillMaxSize().testTag("send-list"), place, contentPadding = PaddingValues(bottom = 20.dp)) {
            item {
                Text(words, Modifier.padding(end = if (largeText) 0.dp else 44.dp), color = p.soft, fontSize = 16.sp, lineHeight = 22.sp)   // clear of the sprig in the corner
                if (recipes.size > 12) PaperField(find, { find = it }, "Title, ingredient, person…", Modifier.padding(top = 10.dp), fieldTag = "send-find")
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (family > 0 || hearts > 0) Chip("All", only == "", { only = "" })
                    if (family > 0) Chip("Family recipes", only == "family", { only = "family" }, Modifier.testTag("send-family"))
                    if (hearts > 0) Chip("Favorites", only == "hearts", { only = "hearts" })
                    val every = shown.isNotEmpty() && shown.all { it.id in chosen }
                    InkLink(if (every) "Choose none of these" else "Choose all ${shown.size}", { onChosen(if (every) chosen - shown.map { it.id }.toSet() else chosen + shown.map { it.id }) }, Modifier.testTag("send-all"))
                }
            }
            if (shown.isEmpty()) item { Text("No recipe here matches that.", Modifier.padding(vertical = 18.dp), color = p.soft, fontSize = 16.sp) }
            items(shown, key = { it.id }) { r ->
                val on = r.id in chosen
                Row(
                    Modifier.fillMaxWidth().ruled(p.line).heightIn(min = 68.dp).toggleable(on, role = Role.Checkbox) { onChosen(if (on) chosen - r.id else chosen + r.id) }.padding(vertical = 7.dp).testTag("send-row:${r.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PaperCheck(on); Spacer(Modifier.width(13.dp))
                    DishPicture(c, r, Modifier.size(54.dp).clip(RoundedCornerShape(9.dp)), 300)
                    Spacer(Modifier.width(13.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title.trim().ifEmpty { "Untitled recipe" }, Modifier.wholeWords(), color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 22.sp)
                        r.family?.fromLine()?.let { Handwritten(it, Modifier.wholeWords(line = true, least = 0.6f), size = 20.sp, maxLines = 2) }
                    }
                }
            }
        }
    }
}

/** The parcel: what is inside, who it is from, a few words, and one button. */
@Composable
private fun Parcel(c: AppContainer, recipes: List<Recipe>, onBack: () -> Unit, book: Cookbook? = null, onChange: () -> Unit) {
    val p = paperNow; val context = LocalContext.current; val scope = rememberCoroutineScope()
    var from by rememberSaveable { mutableStateOf(c.prefs.senderName) }
    var words by rememberSaveable { mutableStateOf("") }
    var story by rememberSaveable { mutableStateOf(true) }
    var smaller by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }; var problem by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val ids = remember(recipes) { recipes.map { it.id } }
    var full by remember(ids) { mutableStateOf<ShareWeight?>(null) }; var weight by remember(ids) { mutableStateOf<ShareWeight?>(null) }
    LaunchedEffect(ids, story) { weight = c.sharing.weigh(ids, story); if (full == null) full = if (story) weight else c.sharing.weigh(ids, true) }
    fun make(then: suspend (ShareFile) -> Unit) {
        busy = true; problem = false; status = null; c.prefs.senderName = from
        scope.launch {
            try {
                then(c.sharing.build(ids, story, ShareNote(from.trim(), words.trim()), smaller, book) { i, n -> if (n > 3) status = "Packing picture ${(i + 1).coerceAtMost(n)} of $n…" })
            } catch (e: CancellationException) { throw e } catch (e: Exception) { status = msgOf(e); problem = true }
            busy = false
        }
    }
    val keep = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(RecipeShare.MIME)) { to: Uri? ->
        if (to != null) make { f ->
            withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(to, "w")?.use { out -> f.file.inputStream().use { it.copyTo(out) } } ?: throw BackupException("The file could not be saved there.") }
            status = "Saved as a file."
        }
    }
    val scroll = rememberScrollState()
    PlainPage(if (book != null) "Send the cookbook" else if (recipes.size == 1) "Send this recipe" else "Send ${recipes.size} recipes", onBack, corner = "thyme", cornerWidth = 58.dp, scrolled = scroll::value, bottomBar = {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            SealButton(Glyph.Folder, "Save as a file", { keep.launch(RecipeShare.fileName(recipes, book)) }, Modifier.testTag("send-save"), hint = "Saves the parcel as a file you can send later", size = 52.dp, enabled = !busy)
            PaintedButton(if (busy) "Packing…" else "Send", { make { f -> send(context, f); status = "Sent it? You can send it to someone else too." } }, Modifier.weight(1f).testTag("send-go"), icon = Glyph.Share, enabled = !busy)
        }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("send-parcel"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            status?.let { Text(it, Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (problem) p.apricot else p.sage).padding(12.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("send-status"), color = p.heading, fontSize = 16.sp, lineHeight = 22.sp) }
            Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = 21).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val pictured = recipes.filter { c.photos.exists(it.photo) }.take(3)
                if (pictured.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)) {
                    pictured.forEachIndexed { i, r -> PhotoPrint(c.photos, r.photo, Modifier.weight(1f, fill = false).widthIn(max = if (pictured.size == 1) 230.dp else 130.dp), listOf(-3f, 1.6f, -1.2f)[i], description = "Photo of ${r.title}", ratio = if (pictured.size == 1) 4f / 3f else 1f) }
                }
                if (book != null) Text(book.title.ifBlank { "Our Family Cookbook" }, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 23.sp, lineHeight = 28.sp, color = p.heading)
                recipes.take(if (book != null) 0 else 4).forEach { r -> Text(r.title.trim().ifEmpty { "Untitled recipe" }, Modifier.wholeWords(), fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 23.sp, color = p.heading) }
                if (book != null) Text(count(recipes.size, "recipe") + ", with its cover, chapters and dedication", color = p.soft, fontSize = 16.sp)
                else if (recipes.size > 4) Text("and ${recipes.size - 4} more", color = p.soft, fontSize = 16.sp)
                if (book == null) InkLink("Change what’s in it", onChange, Modifier.testTag("send-change"), icon = Glyph.Pencil)
            }
            PaperField(from, { from = it.take(60) }, "From", example = "Mom", fieldTag = "send-from")
            PaperField(words, { words = it.take(600) }, "A few words to go with it (if you like)", example = "Dad’s favorite on Sundays.", lines = 2, story = true, fieldTag = "send-words")
            full?.takeIf { it.stories > 0 || it.cards > 0 }?.let { w ->
                val parts = listOfNotNull(count(w.stories, "family story", "family stories").takeIf { w.stories > 0 }, count(w.cards, "handwritten or printed card").takeIf { w.cards > 0 })
                SwitchRow(Glyph.Quill, "Include the family’s stories, photos and cards", story, { story = it }, Modifier.testTag("send-story"), note = if (story) parts.joinToString(" and ") else "Only the recipes and their main photos go.")
            }
            weight?.let { w ->
                if (w.bytes > MAIL_LIMIT || smaller) SwitchRow(Glyph.Picture, "Make the photos smaller", smaller, { smaller = it }, Modifier.testTag("send-smaller"),
                    note = if (smaller) "They stay sharp on a screen. Your own photos are not changed." else "This is about ${sizeText(w.bytes)}. E-mail often refuses files that big; Quick Share and Google Drive don’t.")
                else if (w.pictures > 0) Text("${count(w.pictures, "picture")}, about ${sizeText(w.bytes)}.", color = p.soft, fontSize = 15.sp)
            }
            Row(Modifier.padding(bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ink(Glyph.Lock, p.soft, 20.dp)
                Text("The file goes only to the person you send it to. They need Touch Recipe, on Android or iPhone, and choose what to add.", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp)
            }
        }
    }
}

private fun send(context: Context, f: ShareFile) {
    val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f.file)
    val send = Intent(Intent.ACTION_SEND).setType(RecipeShare.MIME).putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, if (f.recipes == 1) "A recipe from Touch Recipe" else "${f.recipes} recipes from Touch Recipe")
        .putExtra(Intent.EXTRA_TEXT, "Open this file with Touch Recipe to add the recipe${if (f.recipes == 1) "" else "s"}.")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = android.content.ClipData.newRawUri(null, uri)
    sendAway(context, send, "Send recipes")
}

/** Opens a received file as soon as it is handed over, then shows what is inside. A file that cannot be used is explained, never half added. */
@Composable
fun ReceiveShareHost(c: AppContainer, nav: NavController, ready: Boolean) {
    val uri by c.pendingRecipeFile.collectAsState()
    var opening by remember { mutableStateOf(false) }; var opened by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(opened, ready) { if (opened && ready) { opened = false; nav.navigate(Routes.BACKUP) { launchSingleTop = true } } }
    LaunchedEffect(uri) {
        val u = uri ?: return@LaunchedEffect
        opening = true
        // the marker is cleared only when reading has finished: clearing it first would restart (and cancel) this very effect
        try {
            // a PDF or a photo that was handed over as "some file" is a recipe to read, not one of ours to unwrap
            val kind = c.importer.kindOf(u)
            if (kind != null) c.pendingShare.value = ImportInput.File(u, kind)
            // the whole collection of another phone, not a few recipes: the Backup page knows what to do with it
            else if (c.backup.isBackup(u)) { c.pendingBackup.value = u; opened = true } else { val a = c.sharing.open(u); c.arrival.value?.close(); c.arrival.value = a }
        }
        catch (e: CancellationException) { throw e } catch (e: Exception) { problem = msgOf(e) }
        finally { opening = false; if (c.pendingRecipeFile.value == u) c.pendingRecipeFile.value = null }
    }
    val waiting by c.arrival.collectAsState()
    LaunchedEffect(waiting, ready) { if (waiting != null && ready && nav.currentDestination?.route != Routes.RECEIVE) nav.navigate(Routes.RECEIVE) { launchSingleTop = true } }
    if (opening) {
        val p = paperNow
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0x66000000)).clickable(enabled = false) { }, contentAlignment = Alignment.Center) {
            Row(Modifier.clip(RoundedCornerShape(16.dp)).background(p.card).padding(20.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(26.dp), color = p.accent, strokeWidth = 3.dp); Spacer(Modifier.width(14.dp)); Text("Unwrapping the recipes…", color = p.ink, fontSize = 17.sp)
            }
        }
    }
    problem?.let { AlertDialog({ problem = null }, { TextButton({ problem = null }, Modifier.testTag("receive-ok")) { Text("OK") } }, title = { Text("This file can’t be opened") }, text = { Text(it, Modifier.testTag("receive-problem")) }) }
}

/** What someone sent: who it is from, their words, and every recipe with a clear choice. Nothing is saved until the person taps the button. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReceiveScreen(c: AppContainer, nav: NavController) {
    val p = paperNow; val snack = LocalSnack.current; val lasting = rememberLastingScope()
    val waiting by c.arrival.collectAsState()
    val leave = { nav.goBackOr(Routes.HUB) }
    val a = waiting ?: run { PlainPage("Shared recipes", { leave() }) { EmptyPage("Nothing waiting here", "When someone sends you recipes, open the file from their message and they appear here.", Modifier.align(Alignment.Center)) }; return }
    val choice = remember(a) { mutableStateMapOf<String, Choice>().apply { a.rows.forEach { put(it.recipe.id, it.suggested) } } }
    var adding by remember { mutableStateOf(false) }; var problem by remember { mutableStateOf<String?>(null) }
    var look by remember { mutableStateOf<Recipe?>(null) }
    fun notNow() { leave(); a.close(); c.arrival.value = null; lasting.launch { snack.say("Nothing was added. Open the file again whenever you like.") } }
    BackHandler(!adding) { notNow() }
    val differ = a.rows.filter { it.state == State.CHANGED || it.state == State.ALIKE }
    val fresh = a.rows.count { it.state == State.NEW && choice[it.recipe.id] != Choice.SKIP } + differ.count { choice[it.recipe.id] == Choice.COPY }; val swapped = differ.count { choice[it.recipe.id] == Choice.REPLACE }
    val nothing = fresh + swapped == 0
    fun add() {
        if (adding) return
        adding = true; problem = null
        lasting.launch {
            try {
                val r = c.sharing.add(a, choice.toMap())
                a.close(); c.arrival.value = null
                val bits = listOfNotNull((r.added - r.copied).takeIf { it > 0 }?.let { "$it added" }, r.copied.takeIf { it > 0 }?.let { "$it kept beside yours" }, r.replaced.takeIf { it > 0 }?.let { "$it replaced" })
                nav.popBackStack(Routes.RECEIVE, true); nav.navigate(if (a.rows.size == 1 && r.ids.size == 1) Routes.detail(r.ids[0]) else Routes.collection()) { launchSingleTop = true }
                snack.undoable(bits.joinToString(", ") + if (r.cardsLost > 0) ". There was no room for the original card." else "") { r.undo() }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { adding = false; problem = msgOf(e) }
        }
    }
    val place = rememberLazyListState()
    PlainPage(if (a.from.isBlank()) "Shared recipes" else "From ${a.from}", { notNow() }, corner = "thyme", cornerWidth = 58.dp, scrolled = place::moved, bottomBar = {
        Row(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton(if (nothing) "Close" else "Not now", { notNow() }, Modifier.weight(1f).testTag("receive-close"), Tone.PAPER, enabled = !adding)
            if (!nothing) PaintedButton(
                if (adding) "Adding…" else listOfNotNull("Add ${count(fresh, "recipe")}".takeIf { fresh > 0 }, "${if (fresh > 0) "replace" else "Replace"} $swapped".takeIf { swapped > 0 }).joinToString(", "),
                { add() }, Modifier.weight(1.6f).testTag("receive-add"), icon = Glyph.Check, enabled = !adding)
        }
    }) {
        LazyColumn(Modifier.fillMaxSize().testTag("receive-list"), place, contentPadding = PaddingValues(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (a.message.isNotBlank()) Column(Modifier.fillMaxWidth().rotate(-0.6f).tornPaper(p.card, p.fiber, seed = 33).padding(horizontal = 18.dp, vertical = 16.dp).testTag("receive-message")) {
                        Handwritten("“${a.message}”", size = 27.sp); if (a.from.isNotBlank()) Handwritten("— ${a.from}", Modifier.align(Alignment.End).padding(top = 4.dp), 23.sp, p.soft)
                    }
                    a.book?.let { b -> Row(verticalAlignment = Alignment.CenterVertically) { Ink(Glyph.Book, p.heading, 24.dp); Spacer(Modifier.width(10.dp)); Text("The cookbook “${b.title.ifBlank { "Family cookbook" }}” comes with these recipes.", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp) } }
                    val new = a.rows.count { it.state == State.NEW }; val same = a.rows.count { it.state == State.SAME }
                    Text(listOfNotNull("$new new".takeIf { new > 0 }, "${differ.size} different from yours".takeIf { differ.isNotEmpty() }, "$same you already have".takeIf { same > 0 }).joinToString(", ") + if (nothing) ". Nothing will be added or changed." else ". Nothing is changed until you tap the button.", Modifier.testTag("receive-summary"), color = p.soft, fontSize = 16.sp, lineHeight = 22.sp)
                    if (a.missing > 0) Text("${count(a.missing, "picture")} did not come through.${if (a.unread > 0) "" else " The recipes are complete."}", color = p.error, fontSize = 16.sp, lineHeight = 22.sp)
                    if (a.unread > 0) Text(notRead(a.unread), color = p.error, fontSize = 16.sp, lineHeight = 22.sp)
                    problem?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, color = p.error, fontSize = 16.sp, lineHeight = 22.sp) }
                    if (differ.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        Text("For all ${differ.size} you have already:", color = p.ink, fontSize = 16.sp)
                        CHOICES.forEach { (k, l) -> InkLink(l, { differ.forEach { choice[it.recipe.id] = k } }, Modifier.testTag("receive-all:${k.name}")) }
                    }
                }
            }
            items(a.rows, key = { it.recipe.id }) { row -> ReceivedRow(c, a, row, choice[row.recipe.id] ?: row.suggested, { choice[row.recipe.id] = it }) { look = row.recipe } }
        }
    }
    look?.let { r -> PaperSheet(r.title.ifBlank { "Untitled recipe" }, { look = null }) { a.picture(r.photo)?.let { FileImage(it, Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(RoundedCornerShape(10.dp)), 1000, "Photo of ${r.title}") }; RecipeGlance(r) } }
}

private val CHOICES = listOf(Choice.SKIP to "Skip", Choice.COPY to "Keep both", Choice.REPLACE to "Replace mine")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReceivedRow(c: AppContainer, a: Arrival, row: RecipeShare.Row, choice: Choice, onChoice: (Choice) -> Unit, onLook: () -> Unit) {
    val p = paperNow; val r = row.recipe; val new = row.state == State.NEW; val title = r.title.ifBlank { "Untitled recipe" }
    Column(Modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = r.id.hashCode() and 0xff).clip(RoundedCornerShape(12.dp)).padding(12.dp).testTag(if (new) "receive-new" else "receive-dup")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (new) Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).toggleable(choice != Choice.SKIP, role = Role.Checkbox) { onChoice(if (it) Choice.ADD else Choice.SKIP) }.semantics { contentDescription = "Add $title" }.testTag("receive-pick:${r.id}"), contentAlignment = Alignment.Center) { PaperCheck(choice != Choice.SKIP) }
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Shows this recipe", role = Role.Button, onClick = onLook).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                val picture = a.picture(r.photo)
                if (picture != null) FileImage(picture, Modifier.size(58.dp).clip(RoundedCornerShape(9.dp)), 300, scale = androidx.compose.ui.layout.ContentScale.Crop) else DishPicture(c, null, title, r.categoryIds, r.id, Modifier.size(58.dp).clip(RoundedCornerShape(9.dp)), 300)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    RecipeName(title, 18.sp, 22.sp, if (largeText) 6 else 3)
                    r.family?.fromLine()?.let { Handwritten(it, Modifier.wholeWords(line = true, least = 0.6f), size = 20.sp, maxLines = 2) }
                    Text(when (row.state) {
                        State.NEW -> "New to you" + if (a.hasCard(r.id)) ", with the original card" else ""
                        State.SAME -> "You already have this recipe, just the same"
                        State.CHANGED -> if (row.suggested == Choice.REPLACE) "A newer version of a recipe you were sent. You haven’t changed yours." else "You already have this recipe, and it’s different"
                        State.ALIKE -> "You have another recipe with this name"
                    }, color = p.soft, fontSize = 15.sp, lineHeight = 20.sp)
                }
            }
        }
        if (row.state == State.CHANGED || row.state == State.ALIKE) {
            Column(Modifier.padding(start = 6.dp, top = 8.dp)) { row.differences.take(4).forEach { Text("• $it", color = p.ink, fontFamily = StoryFont, fontSize = 15.sp, lineHeight = 21.sp) } }
            FlowRow(Modifier.selectableGroup().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { CHOICES.forEach { (k, l) -> Chip(l, choice == k, { onChoice(k) }, Modifier.testTag("receive-${k.name.lowercase()}:${r.id}"), small = true) } }
            if (choice == Choice.REPLACE) Text("Your own memories and photos stay, and your version is kept under Earlier versions.", color = p.soft, fontSize = 14.sp, lineHeight = 19.sp)
        }
    }
}
