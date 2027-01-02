package com.mundymorning.touchrecipe.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.importer.WebAddress
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.data.OpenEdit
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The recipe as it is being written: numbers are still text, and empty lines are allowed. */
data class ReviewState(
    val title: String = "", val description: String = "", val notes: String = "", val cuisine: String = "",
    /** A website, a cookbook, a friend; or a web address typed or pasted here. */
    val sourceText: String = "", val sourceUrl: String = "", val from: String = "",
    val photo: String? = null, val ingredients: List<EditRow> = emptyList(), val directions: List<EditRow> = emptyList(),
    val prep: String = "", val cook: String = "", val total: String = "", val servings: String = "", val categories: Set<String> = emptySet(),
    val warnings: List<ImportWarning> = emptyList(), val confidence: Confidence? = null, val candidates: List<String> = emptyList(), val candidateIndex: Int = 0,
    val showErrors: Boolean = false, val dirty: Boolean = false,
    /** This was being written when the app closed, and is back. */
    val restored: Boolean = false,
)

class ReviewViewModel(private val c: AppContainer, private val editId: String?) : ViewModel() {
    /** What is written on the page. Read and written at once, not through a flow: words that come back a moment later meet a fast keyboard halfway, and letters are doubled or lost. */
    val state = mutableStateOf(ReviewState())
    val ready = MutableStateFlow(false)
    val saved = MutableStateFlow<String?>(null)
    val failed = MutableStateFlow(false)
    /** What has to be said about keeping the words on this page: the phone is full. */
    val trouble = MutableStateFlow<String?>(null)
    private var told = false
    /** The recipe this began as. Everything the page does not show (its story, step pictures, ticks, rating) stays as it is there. */
    private var base = Recipe()
    var source = OriginalSource(); private set
    /** The recipe is saved, discarded or handed on: nothing may write it to the phone as unfinished any more. */
    private var closed = false
    private var gone = false
    /** From the tap on Save until the recipe is stored. */
    var saving = false; private set
    private val typed = MutableStateFlow(0)
    /** As far as this [typed] is on the phone. */
    private var kept = 0

    init {
        viewModelScope.launch { load(c.editor.find(editId)); ready.value = true }
        // what is being written is on the phone a moment after every change, so a phone call or a flat battery costs nothing
        viewModelScope.launch(Dispatchers.IO) { typed.collectLatest { if (it > 0) { delay(400); flush() } } }
    }

    private suspend fun load(open: OpenEdit?) {
        val arrived = if (editId == null) c.importSession.draft.value else null
        // the app can be closed while an import is being looked over: then both are here, and what was corrected counts
        val back = open.takeIf { arrived == null || it?.isOf(arrived) == true }
        // something else was still being written: it moves to the unfinished recipes
        if (back == null && !c.editor.setAside()) trouble.value = "The recipe you were writing before could not be put aside, so it is still open. The phone may be full."
        val s = when {
            back != null -> { base = editId?.let { c.repo.getRecipe(it) } ?: back.recipe; source = back.source; read(back.recipe).copy(sourceText = back.sourceText, candidates = back.imageCandidates, warnings = arrived?.warnings.orEmpty(), confidence = arrived?.confidence, dirty = true, restored = true) }
            arrived != null -> { base = arrived.recipe.copy(photo = c.importSession.photoFile ?: arrived.recipe.photo); source = arrived.source; read(base).copy(warnings = arrived.warnings, confidence = arrived.confidence, candidates = arrived.imageCandidates, dirty = true) }
            else -> { base = editId?.let { c.repo.getRecipe(it) } ?: Recipe(); source = OriginalSource(); read(base) }
        }
        state.value = s.copy(ingredients = s.ingredients.ifEmpty { listOf(EditRow(newId(), "")) }, directions = s.directions.ifEmpty { listOf(EditRow(newId(), "")) })
        if (arrived != null) flush(always = true)
    }

    private fun read(r: Recipe) = ReviewState(
        title = r.title, description = r.description, notes = r.notes, cuisine = r.cuisine.orEmpty(), sourceText = r.sourceName ?: r.sourceUrl.orEmpty(), sourceUrl = r.sourceUrl.orEmpty(), from = r.family?.from.orEmpty(),
        photo = r.photo, ingredients = r.ingredientRows(), directions = r.directionRows(),
        prep = r.prepMinutes?.toString().orEmpty(), cook = r.cookMinutes?.toString().orEmpty(), total = r.totalMinutes?.toString().orEmpty(), servings = r.servings?.toString().orEmpty(), categories = r.categoryIds.toSet(),
    )

    /** Puts what was written into [r], leaving everything else about it alone. */
    private fun ReviewState.into(r: Recipe, blankLines: Boolean = false): Recipe {
        val where = sourceText.trim(); val typedLink = where.startsWith("http://", true) || where.startsWith("https://", true)
        val link = if (typedLink && where != r.sourceUrl) where else sourceUrl.trim()
        return r.copy(
            title = title.trim(), description = description.trim(), notes = notes.trim(), cuisine = cuisine.trim().ifEmpty { null }, photo = photo,
            sourceUrl = link.ifEmpty { null }, sourceName = if (typedLink) (r.sourceName?.takeIf { link == r.sourceUrl } ?: WebAddress.siteOf(link)) else where.ifEmpty { null },
            prepMinutes = prep.toIntOrNull(), cookMinutes = cook.toIntOrNull(), totalMinutes = total.toIntOrNull(), servings = servings.toIntOrNull()?.takeIf { it > 0 }, categoryIds = categories.toList(),
            family = (r.family ?: FamilyStory()).copy(from = from.trim()).takeIf { !it.isEmpty },
        ).withIngredientRows(ingredients.filter { blankLines || it.text.isNotBlank() }).withDirectionRows(directions.filter { blankLines || it.text.isNotBlank() })
    }
    fun written(): Recipe = state.value.into(base)

    fun edit(f: (ReviewState) -> ReviewState) { state.value = f(state.value).copy(dirty = true); typed.value++ }
    fun showErrors() { state.value = state.value.copy(showErrors = true) }
    fun seenRestored() { state.value = state.value.copy(restored = false) }
    private fun snapshot() = state.value.let { OpenEdit(editId, it.into(base, blankLines = true), it.sourceText, source, it.candidates, c.clock()) }
    /**
     * Writes the page to the phone: only what was typed since the last time, for another page may have put the rest with the unfinished recipes by now, and it would be there twice.
     * [always]: whatever became of it. False when it could not be kept; that is said once.
     */
    @Synchronized fun flush(always: Boolean = false): Boolean {
        val now = typed.value
        if (closed || !state.value.dirty || (now == kept && !always)) return true
        if (c.editor.save(snapshot())) { kept = now; return true }
        if (!told) { told = true; trouble.value = "What you write can’t be kept as you go right now. The phone may be full. Please save the recipe soon." }
        return false
    }
    override fun onCleared() { flush(); gone = true }

    fun problems(s: ReviewState = state.value): List<String> = buildList {
        if (s.title.isBlank()) add("Add a title.")
        if (s.ingredients.none { it.text.isNotBlank() && !it.header } && s.directions.none { it.text.isNotBlank() && !it.header }) add("Add at least one ingredient or direction.")
    }

    suspend fun duplicateOf(r: Recipe): Recipe? = if (editId != null) null else c.repo.recipes().first().firstOrNull { (r.sourceUrl != null && it.sourceUrl == r.sourceUrl) || it.title.equals(r.title, true) }

    fun save() = viewModelScope.launch {
        if (saving) return@launch; saving = true   // tapped twice: it is being saved already
        val s = state.value; closed = true
        val kept = runCatching {
            // onto the recipe as it is now, so a memory added or an ingredient ticked meanwhile is not undone
            if (editId != null) c.repo.editRecipe(editId) { s.into(it) } ?: c.repo.saveRecipe(s.into(base).copy(id = editId))
            else {
                val r = s.into(base).let { if (c.repo.getRecipe(it.id) != null) it.copy(id = newId()) else it }
                // The original stays with the recipe, and is put there first: should the phone stop in between, this page still has both and nothing is kept twice.
                if (!source.isEmpty) withContext(Dispatchers.IO) { check(c.originals.link(r.id, source, emptyList())) }
                c.repo.saveRecipe(r)
            }
        }.getOrNull()
        if (kept == null) { saving = false; closed = false; told = true; failed.value = true; flush(); return@launch }
        c.editor.clear(); c.importSession.clear(); saved.value = kept.id
    }

    /** Leaves it with the unfinished recipes (or, for a saved recipe, ready to go on with when it is edited next). False when it could not be written; then it is still here. */
    fun keepForLater(): Boolean { told = true; if (!flush(always = true)) return false; closed = true; if (editId == null) c.importSession.clear(); return true }
    /** What was thrown away, so it can be brought back. */
    fun discard(): OpenEdit { val was = snapshot(); closed = true; c.editor.clear(); if (editId == null) c.importSession.clear(); return was }
    /** Back to how it was before anything was typed. [then] gets what was written, so that it can be had once more. */
    fun startOver(then: (OpenEdit) -> Unit = {}) = viewModelScope.launch { val was = snapshot(); c.editor.clear(); load(null); then(was) }
    /** What was written before "Start over" is on the page again. False when the page has been left since. */
    fun takeBack(was: OpenEdit): Boolean { if (closed || gone) return false; viewModelScope.launch { c.editor.clear(); c.editor.save(was); load(was) }; return true }

    /** Goes on in Recipe Rescue with everything corrected here. Nothing joins the collection until it is saved there. */
    fun toRescue(): String? {
        val r = written(); val now = c.clock()
        val src = if (source.isEmpty) OriginalSource(if (r.rawSource.isNullOrBlank()) SourceKind.NONE else SourceKind.TEXT, r.sourceUrl, emptyList(), r.rawSource.orEmpty(), now) else source
        val d = RescueDraft(recipe = r.copy(rawSource = null), source = src.copy(text = src.text.take(300_000)), findings = state.value.warnings.filter { it.severity != Severity.INFO }.map { it.message }, imageCandidates = state.value.candidates, createdAt = now, updatedAt = now)
        if (!c.drafts.save(d)) { failed.value = true; return null }
        closed = true; c.editor.clear(); c.importSession.clear()
        return d.id
    }

    suspend fun nextCandidate(): Boolean {
        val s = state.value
        if (s.candidates.size < 2) return false
        val next = (s.candidateIndex + 1) % s.candidates.size
        val file = c.importer.fetchPhoto(listOf(s.candidates[next]), s.sourceUrl.takeIf { it.startsWith("http") }) ?: return false
        edit { it.copy(photo = file, candidateIndex = next) }; return true
    }
}

@Composable
private fun WarnBadge(label: String, messages: List<String>, modifier: Modifier = Modifier) {
    if (messages.isEmpty()) return
    val p = paperNow; var open by remember { mutableStateOf(false) }
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Show what to check", role = Role.Button) { open = true }.semantics { contentDescription = "Needs a look: $label" }.testTag("warn:$label"), contentAlignment = Alignment.Center) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(p.apricot), contentAlignment = Alignment.Center) { Ink(Glyph.Warn, p.accent, 24.dp) }
    }
    if (open) AlertDialog({ open = false }, title = { Text("Please check: $label") }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { messages.forEach { Text("• $it") } } }, confirmButton = { TextButton({ open = false }) { Text("OK") } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReviewScreen(c: AppContainer, nav: NavController, editId: String?) {
    val vm = vmOf("review-${editId ?: "new"}") { ReviewViewModel(c, editId) }
    val s by vm.state
    val ready by vm.ready.collectAsState()
    val saved by vm.saved.collectAsState()
    val failed by vm.failed.collectAsState()
    val trouble by vm.trouble.collectAsState()
    val cats by remember { c.repo.categories() }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope(); val lasting = rememberLastingScope(); val snack = LocalSnack.current; val p = paperNow
    var asking by remember { mutableStateOf(false) }
    var catsOpen by remember { mutableStateOf(false) }
    var photoMenu by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<Recipe?>(null) }
    var peek by remember { mutableStateOf(false) }
    var family by remember { mutableStateOf(false) }
    var newRow by remember { mutableStateOf<String?>(null) }
    val scroll = rememberScrollState(); var detailsAt by remember { mutableFloatStateOf(0f) }
    val pickers = rememberPhotoPickers({ uri -> scope.launch { c.photos.saveFromUri(uri)?.let { f -> vm.ready.first { it }; vm.edit { it.copy(photo = f) } } ?: snack.showSnackbar("That photo couldn’t be used.") } }, { scope.launch { snack.showSnackbar(it) } })

    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) vm.flush() }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    LaunchedEffect(saved) {
        val id = saved ?: return@LaunchedEffect
        nav.navigate(Routes.detail(id)) { popUpTo(Routes.HUB) }   // never make the user wait for the toast
        lasting.launch { snack.say(if (editId != null) "Saved" else "Saved to your collection") }
    }
    LaunchedEffect(failed) { if (failed) { vm.failed.value = false; lasting.launch { snack.say("It couldn’t be saved. The phone may be full. What you wrote is still here.") } } }
    LaunchedEffect(trouble) { trouble?.let { vm.trouble.value = null; lasting.launch { snack.say(it) } } }
    LaunchedEffect(ready) { if (ready && !s.restored && s.confidence != null && s.confidence != Confidence.HIGH) snack.showSnackbar("Some parts were guessed. Look for the marks that say what to check.") }

    fun leave() { if (s.dirty && saved == null) asking = true else nav.popBackStack() }
    /** "Undo" after this page was left. Another recipe may be open by now: it waits with the unfinished ones. */
    fun reopen(was: com.mundymorning.touchrecipe.data.OpenEdit) {
        if (c.editor.setAside() && c.editor.save(was)) nav.navigate(Routes.review(editId)) else lasting.launch { snack.say("It couldn’t be brought back. The phone may be full.") }
    }
    BackHandler { leave() }
    fun warn(vararg fields: String) = s.warnings.filter { it.field in fields && (it.severity != Severity.INFO || it.field in listOf("photo", "servings", "times", "source")) }.map { it.message }
    fun trySave() {
        val problems = vm.problems()
        if (problems.isNotEmpty()) { vm.showErrors(); scope.launch { launch { scroll.animateScrollTo(0) }; snack.say(problems.first()) }; return }
        scope.launch { val dup = vm.duplicateOf(vm.written()); if (vm.saving) return@launch; if (dup != null) duplicate = dup else vm.save() }
    }
    fun addRow(directions: Boolean) { val r = EditRow(newId(), ""); vm.edit { if (directions) it.copy(directions = it.directions + r) else it.copy(ingredients = it.ingredients + r) }; newRow = r.id }

    val pageTitle = if (editId != null) "Edit recipe" else if (s.confidence == null && !s.restored && vm.source.isEmpty) "New recipe" else "Review and save"
    val rowStyle = TextStyle(fontSize = 17.sp, lineHeight = 24.sp, color = p.ink, fontFamily = com.mundymorning.touchrecipe.ui.theme.BodyFont)
    // the picture the words were read from can stay in view while they are corrected
    val pages = remember(ready) { vm.source.let { src -> if (src.kind != SourceKind.IMAGE && src.kind != SourceKind.PDF && src.kind != SourceKind.TEXT) emptyList() else src.files.indices.mapNotNull { src.best(it) }.filter { n -> c.originals.exists(n) && n.substringAfterLast('.') in listOf("jpg", "jpeg", "png", "webp", "heic") } } }
    LaunchedEffect(ready) { if (ready && pages.isNotEmpty() && s.title.isBlank() && s.ingredients.none { it.text.isNotBlank() }) peek = true }   // a card kept as a picture: it is what the person types from
    val small = LocalConfiguration.current.screenHeightDp < 720 && WindowInsets.isImeVisible   // a small phone with its keyboard open needs the room

    PageFrame(pageTitle, corner = if (largeText) null else "lemon_corner", cornerWidth = 128.dp, scrolled = scroll::value,
        topBar = {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = headLine) {
                ArtButton("back", "Back", round = true, icon = Glyph.Back, onClick = { leave() })
                Text(pageTitle, Modifier.weight(1f).padding(start = 14.dp, end = if (largeText) 8.dp else 96.dp).wholeWords().semantics { heading() }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 29.sp, color = p.heading, maxLines = 2)
            }
        },
        bottomBar = if (small) null else ({
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ArtButton("details", "Details", Modifier.weight(1f).fillMaxHeight(), icon = Glyph.Pencil.takeIf { !largeText }, hint = "Goes to times, servings, notes and description", onClick = { scope.launch { scroll.animateScrollTo(detailsAt.toInt()) } })
                ArtButton("save", "Save Recipe", Modifier.weight(1.5f).fillMaxHeight(), primary = true, icon = Glyph.Check.takeIf { !largeText }, onClick = { trySave() })
            }
        }),
    ) {
        if (!ready) return@PageFrame
        Column(Modifier.fillMaxSize()) {
            if (peek && pages.isNotEmpty()) OriginalPeek(c, pages) { peek = false }
            // one page as long as the recipe: every ingredient and every direction is on it, nothing sits in a small window
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = 28.dp).testTag("review-scroll"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (s.restored) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.sage).padding(start = 14.dp, end = 4.dp).testTag("restored"), verticalAlignment = Alignment.CenterVertically) {
                    Text("Here is what you were writing. Nothing was lost.", Modifier.weight(1f).padding(vertical = 10.dp), color = p.heading, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
                    InkLink("Start over", { vm.startOver { was -> lasting.launch { snack.undoable("Started over") { if (!vm.takeBack(was)) reopen(was) } } } }, Modifier.testTag("start-over"))
                    IconButtonBox("Hide this message", Glyph.Close, p.heading, iconSize = 18.dp) { vm.seenRestored() }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PhotoFrame(c, s.photo, s.title, Modifier.weight(1f)) { photoMenu = true }
                    WarnBadge("photo", warn("photo"))
                }
                TitleField(s.title, s.showErrors && s.title.isBlank(), warn("title")) { v -> vm.edit { it.copy(title = v) } }
                Row(verticalAlignment = Alignment.Bottom) {
                    PaperField(s.sourceText, { v -> vm.edit { it.copy(sourceText = v) } }, "Where is it from?", Modifier.weight(1f), "A website, a cookbook, a neighbor", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next), fieldTag = "source-field")
                    WarnBadge("source", warn("source"))
                }
                if (family || s.from.isNotBlank()) PaperField(s.from, { v -> vm.edit { it.copy(from = v) } }, "Whose recipe is it?", example = "Grandma Rose", story = true, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next), fieldTag = "family-from")
                else InkLink("It’s a family recipe", { SecondTap.moved(); family = true }, Modifier.testTag("family-recipe"), Glyph.Quill, p.heading, "Adds whose recipe it is")
                if (pages.isNotEmpty() && !peek) PaintedButton("Show the original while I check", { peek = true }, Modifier.fillMaxWidth().testTag("show-original"), Tone.APRICOT, Glyph.Picture, fontSize = 16.sp)

                SectionHeading("Ingredients (${s.ingredients.count { it.text.isNotBlank() && !it.header }})", Modifier.padding(top = 6.dp)) { WarnBadge("ingredients", warn("ingredients", "amounts")) }
                EditableRows(
                    s.ingredients, { r -> vm.edit { it.copy(ingredients = r) } }, onDelete = { row, i ->
                        val before = s.ingredients
                        vm.edit { it.copy(ingredients = before.filter { x -> x.id != row.id }.ifEmpty { listOf(EditRow(newId(), "")) }) }
                        scope.launch { snack.undoable("Removed ingredient ${i + 1}") { vm.edit { it.copy(ingredients = before) } } }
                    },
                    Modifier.fillMaxWidth(), hint = "Ingredient, e.g. 2 cups flour", compact = true, tag = "ing-rows", textStyle = rowStyle, page = scroll,
                    onJoined = { before -> scope.launch { snack.undoable("Joined with the line above") { vm.edit { it.copy(ingredients = before) } } } }, focusRow = newRow?.takeIf { id -> s.ingredients.any { it.id == id } }, onFocused = { newRow = null },
                )
                ArtButton("add_ingredient", "Add an ingredient", Modifier.fillMaxWidth(), icon = Glyph.Plus, tone = Tone.SAGE, minHeight = 50.dp, onClick = { addRow(false) })

                SectionHeading("Directions (${s.directions.count { it.text.isNotBlank() && !it.header }})", Modifier.padding(top = 10.dp)) { WarnBadge("directions", warn("directions")) }
                EditableRows(
                    s.directions, { r -> vm.edit { it.copy(directions = r) } }, onDelete = { row, i ->
                        val before = s.directions
                        vm.edit { it.copy(directions = before.filter { x -> x.id != row.id }.ifEmpty { listOf(EditRow(newId(), "")) }) }
                        scope.launch { snack.undoable("Removed step ${i + 1}") { vm.edit { it.copy(directions = before) } } }
                    },
                    Modifier.fillMaxWidth(), numbered = true, hint = "Describe this step", compact = true, tag = "dir-rows", textStyle = rowStyle, page = scroll,
                    onJoined = { before -> scope.launch { snack.undoable("Joined with the line above") { vm.edit { it.copy(directions = before) } } } }, focusRow = newRow?.takeIf { id -> s.directions.any { it.id == id } }, onFocused = { newRow = null },
                )
                ArtButton("add_direction", "Add a step", Modifier.fillMaxWidth(), icon = Glyph.Plus, tone = Tone.SAGE, minHeight = 50.dp, onClick = { addRow(true) })

                SectionHeading("Details", Modifier.padding(top = 10.dp).onGloballyPositioned { detailsAt = it.positionInParent().y }.testTag("review-details")) { WarnBadge("times and servings", warn("servings", "times", "prep", "cook", "total")) }
                val number = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next)
                @Composable fun num(label: String, v: String, tag: String, example: String, m: Modifier, set: (ReviewState, String) -> ReviewState) = PaperField(v, { t -> vm.edit { set(it, t.filter(Char::isDigit).take(4)) } }, label, m, example, keyboard = number, fieldTag = tag)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    num("Serves", s.servings, "servings-field", "4", Modifier.weight(1f)) { x, t -> x.copy(servings = t) }
                    num("Prep, minutes", s.prep, "prep-field", "15", Modifier.weight(1f)) { x, t -> x.copy(prep = t) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    num("Cook, minutes", s.cook, "cook-field", "30", Modifier.weight(1f)) { x, t -> x.copy(cook = t) }
                    num("Total, minutes", s.total, "total-field", ((s.prep.toIntOrNull() ?: 0) + (s.cook.toIntOrNull() ?: 0)).takeIf { it > 0 }?.toString() ?: "45", Modifier.weight(1f)) { x, t -> x.copy(total = t) }
                }
                PaperField(s.notes, { v -> vm.edit { it.copy(notes = v) } }, "Notes", example = "Substitutions, tips, what to serve it with", lines = 3, story = true, fieldTag = "notes-field")
                PaperField(s.description, { v -> vm.edit { it.copy(description = v) } }, "A few words about it", lines = 2, story = true, fieldTag = "description-field")
                PaperField(s.cuisine, { v -> vm.edit { it.copy(cuisine = v) } }, "Cuisine", example = "Italian, Southern, Mexican", keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
                PaperField(s.sourceUrl, { v -> vm.edit { it.copy(sourceUrl = v.trim()) } }, "Web address", example = "https://", keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done), fieldTag = "link-field")

                SectionHeading("Categories", Modifier.padding(top = 10.dp))
                FlowRow(Modifier.fillMaxWidth().testTag("review-categories"), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    cats.filter { it.enabled || it.id in s.categories }.forEach { cat -> Chip(cat.name, cat.id in s.categories, { vm.edit { it.copy(categories = if (cat.id in it.categories) it.categories - cat.id else it.categories + cat.id) } }) }
                }
                ArtButton("add_category", "Add a category", Modifier.fillMaxWidth(), icon = Glyph.Plus, tone = Tone.SAGE, minHeight = 50.dp, onClick = { catsOpen = true })

                if (editId == null && !vm.source.isEmpty) PaintedButton("Compare with the original (Recipe Rescue)", { vm.toRescue()?.let { id -> nav.navigate(Routes.rescue(id)) { popUpTo(Routes.IMPORT) } } }, Modifier.fillMaxWidth().padding(top = 8.dp).testTag("review-rescue"), Tone.PAPER, Glyph.Copies, fontSize = 16.sp)
                val infos = s.warnings.filter { it.severity == Severity.INFO }
                if (infos.isNotEmpty()) { Text("About this import", Modifier.padding(top = 6.dp).semantics { heading() }, color = p.heading, fontSize = 17.sp, fontWeight = FontWeight.SemiBold); infos.forEach { Text("• ${it.message}", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp) } }
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.Start) { ArtPiece("parsley_left", Modifier.width(74.dp).offset(x = (-18).dp)) }
            }
        }
    }

    // ---- sheets ----
    if (catsOpen) AddCategorySheet(c, s.categories, onSelect = { id, on -> vm.edit { it.copy(categories = if (on) it.categories + id else it.categories - id) } }, onDismiss = { catsOpen = false })
    if (photoMenu) PaperSheet("Recipe photo", { photoMenu = false }) {
        SheetAction(Glyph.Picture, "Choose from gallery", { photoMenu = false; pickers.gallery() })
        SheetAction(Glyph.Camera, "Take a photo", { photoMenu = false; pickers.camera() })
        if (s.candidates.size > 1) SheetAction(Glyph.Globe, "Try another picture from the page", { photoMenu = false; scope.launch { if (!vm.nextCandidate()) snack.showSnackbar("That picture couldn’t be downloaded.") } })
        if (s.photo != null) SheetAction(Glyph.Trash, "Remove photo", { val was = s.photo; photoMenu = false; vm.edit { it.copy(photo = null) }; scope.launch { snack.undoable("Photo removed") { vm.edit { it.copy(photo = was) } } } })
    }
    if (asking) {
        fun away() { asking = false; nav.popBackStack() }
        fun discard() { val was = vm.discard(); away(); lasting.launch { snack.undoable("Discarded") { reopen(was) } } }
        fun keep() { if (vm.keepForLater()) { away(); lasting.launch { snack.say("Kept for later") } } else { asking = false; scope.launch { snack.say("It couldn’t be kept for later. The phone may be full. What you wrote is still here.") } } }
        AlertDialog({ asking = false }, title = { Text(if (editId != null) "Save your changes?" else "Leave without saving?") },
            text = { Text(if (editId != null) "You changed this recipe and haven’t saved it yet." else "You can keep it and finish it another time. It will wait for you on the Import Recipe page.") },
            confirmButton = { if (editId != null) TextButton({ asking = false; trySave() }) { Text("Save") } else TextButton({ keep() }, Modifier.testTag("keep-for-later")) { Text("Keep for later") } },
            dismissButton = { Row { TextButton({ discard() }) { Text("Discard", color = MaterialTheme.colorScheme.error) }; TextButton({ asking = false }) { Text("Keep writing") } } })
    }
    duplicate?.let { d ->
        AlertDialog({ duplicate = null }, title = { Text("You may already have this") }, text = { Text("“${d.title}” is already in your collection. Save this as a separate recipe, or look at the one you have?") },
            confirmButton = { TextButton({ duplicate = null; vm.save() }) { Text("Save as new") } },
            dismissButton = { TextButton({ duplicate = null; vm.flush(); nav.navigate(Routes.detail(d.id)) }) { Text("Open existing") } })
    }
}

/** A frame waiting for a photo of the dish, or the photo. */
@Composable
private fun PhotoFrame(c: AppContainer, photo: String?, title: String, modifier: Modifier, onClick: () -> Unit) {
    val p = paperNow
    if (photo != null) Box(modifier.padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.CenterStart) {
        PhotoPrint(c.photos, photo, Modifier.fillMaxWidth(0.78f).testTag("review-photo"), -1.6f, "", "Photo of ${title.ifBlank { "the recipe" }}. Tap to change it.", 1.45f, onClick, "Changes the recipe photo")
    } else Box(modifier.fillMaxWidth().heightIn(min = 128.dp).clip(RoundedCornerShape(14.dp)).background(p.card.copy(alpha = 0.6f)).dashed(p.rule, 14.dp).clickable(onClickLabel = "Adds a photo of the dish", role = Role.Button, onClick = onClick).testTag("review-photo")) {
        if (!largeText) ArtPiece("sage_sprig", Modifier.align(Alignment.BottomEnd).padding(8.dp).width(74.dp))
        Column(Modifier.align(Alignment.Center).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Ink(Glyph.Camera, p.heading, 38.dp)
            Text("Add a photo", Modifier.padding(top = 5.dp), color = p.heading, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun TitleField(value: String, invalid: Boolean, warnings: List<String>, onValue: (String) -> Unit) {
    val p = paperNow; val style = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 28.sp, lineHeight = 34.sp, color = p.heading)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            BasicTextField(
                value, { onValue(it.replace('\n', ' ')) }, Modifier.fillMaxWidth().testTag("title-field").semantics { contentDescription = "Recipe title" }, textStyle = style, cursorBrush = SolidColor(p.accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
                decorationBox = { inner -> Box(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 7.dp)) { if (value.isEmpty()) Text(if (invalid) "It needs a title" else "What’s it called?", style = style, color = if (invalid) MaterialTheme.colorScheme.error else p.soft.copy(alpha = 0.65f)); inner() } },
            )
            BrassRule(color = if (invalid) MaterialTheme.colorScheme.error else p.rule)
        }
        WarnBadge("title", warnings)
    }
}

/** The card or page the words were read from, kept above the lines while they are corrected. */
@Composable
private fun OriginalPeek(c: AppContainer, pages: List<String>, onClose: () -> Unit) {
    val p = paperNow; var at by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("original-peek")) {
        ZoomPicture(c.originals.file(pages[at.coerceIn(pages.indices)]), "The original, page ${at + 1} of ${pages.size}. Pinch to look closer.", Modifier.fillMaxWidth().height((LocalConfiguration.current.screenHeightDp * 0.3f).dp).clip(RoundedCornerShape(12.dp)))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (pages.size > 1) "Page ${at + 1} of ${pages.size}" else "Pinch to look closer", Modifier.weight(1f), color = p.soft, fontSize = 15.sp)
            if (pages.size > 1) { IconButtonBox("Page before", Glyph.ChevronLeft, p.heading) { at = (at - 1 + pages.size) % pages.size }; IconButtonBox("Next page", Glyph.Chevron, p.heading) { at = (at + 1) % pages.size } }
            InkLink("Hide", onClose, color = p.heading)
        }
    }
}
