package com.mundymorning.touchrecipe.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.mundymorning.touchrecipe.core.importer.WebRecipeExtractor
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.core.rescue.RescueState
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.components.toggleable
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------------------------------------------------
// Recipe Rescue: the original on one side, the recipe on the other, on the same paper as every other page.
// ---------------------------------------------------------------------------------------------------------------------

/** Turns the import that is waiting for review into an unfinished recipe, so it can be repaired now or later. Null when there is none, or when it could not be stored; then it still waits. */
fun draftFromImport(c: AppContainer): RescueDraft? {
    val d = c.importSession.draft.value ?: return null
    val draft = Rescue.fromImport(d, c.importSession.photoFile, c.clock()).copy(id = newId())
    if (!c.drafts.save(draft)) return null
    c.importSession.clear(); return draft
}

class RescueViewModel(private val c: AppContainer, private val draftId: String) : ViewModel() {
    val state = MutableStateFlow<RescueState?>(null)
    val missing = MutableStateFlow(false)
    /** A change could not be written: the phone is full. */
    val unkept = MutableStateFlow(false)
    private val pending = MutableStateFlow<RescueDraft?>(null)
    private var closed = false
    private var left = false

    init {
        val d = c.drafts.get(draftId)
        if (d == null) missing.value = true else state.value = RescueState(if (d.recipeId == null) d else Rescue.withOriginal(d, c.originals.forRecipe(d.recipeId), c.clock()))
        // every change is written a moment later; flush() writes at once when the screen is left or the app is stopped
        viewModelScope.launch(Dispatchers.IO) { pending.collectLatest { d2 -> if (d2 != null) { delay(300); keep(d2) } } }
    }

    fun update(f: (RescueState) -> RescueState) {
        val s = state.value ?: return
        val n = f(s)
        if (n == s) return
        val out = if (n.draft != s.draft) n.copy(draft = n.draft.copy(updatedAt = maxOf(c.clock(), s.draft.updatedAt + 1))) else n
        state.value = out
        if (out.draft != s.draft) pending.value = out.draft
    }

    private fun keep(d: RescueDraft): Boolean { if (closed || c.drafts.save(d)) return true; unkept.value = true; return false }
    /** Writes it to the phone. False when it could not be kept. */
    fun flush(): Boolean = state.value?.let { keep(it.draft) } != false
    /** The page is being left, and not only put aside by Android. [keep]: "Later", so it waits among the unfinished recipes even if nothing is different yet. False when what was changed could not be kept. */
    fun leave(keep: Boolean): Boolean { if (keep) update { it.copy(draft = it.draft.copy(updatedAt = it.draft.updatedAt + 1)) } else left = true; return flush() }
    /** Whoever opened a saved recipe only to compare it with its original leaves nothing unfinished behind. It goes only when the collection has every word of it. */
    override fun onCleared() {
        flush(); closed = true
        if (left) c.scope.launch(Dispatchers.IO) { c.drafts.get(draftId)?.let { d -> if (d.holdsNothingNew(d.recipeId?.let { c.repo.getRecipe(it) })) c.drafts.delete(draftId) } }
    }

    /**
     * The original was worked on: a page straightened, its text read again, the dish cut out. A straightened copy this replaces goes, unless the saved recipe still shows it: whoever
     * stops here without saving finds the recipe as it was. The photo itself is never touched.
     */
    fun changeSource(src: OriginalSource) {
        val was = state.value?.draft?.source ?: return
        update { x -> x.copy(draft = x.draft.copy(source = src)) }
        letGo(was, src)
    }
    private fun letGo(was: OriginalSource?, now: OriginalSource) {
        val gone = (was?.cleaned.orEmpty() + listOfNotNull(was?.dishPhoto)).filter { it.isNotBlank() && it !in now.allFiles }; if (gone.isEmpty()) return
        flush(); c.scope.launch(Dispatchers.IO) { c.originals.deleteUnreferenced(gone, c.drafts) }
    }

    /** Sends text from the original into one field. Returns what happened, in words, for the user. */
    fun transfer(target: String, text: String): String {
        val before = state.value?.recipe ?: return ""
        update { st -> when (target) {
            "ingredients" -> Rescue.addIngredients(st, text); "steps" -> Rescue.addSteps(st, text); "title" -> Rescue.setTitle(st, text); "notes" -> Rescue.addNotes(st, text)
            "servings" -> Rescue.setServings(st, text); "prep", "cook", "total" -> Rescue.setTime(st, target, text); "description" -> Rescue.setDescription(st, text); else -> st
        } }
        val after = state.value!!.recipe
        return when {
            after == before -> "Nothing in the selected text could be used there."
            target == "ingredients" -> (after.ingredients.size - before.ingredients.size).let { "Added $it ingredient line${if (it == 1) "" else "s"}." }
            target == "steps" -> (after.directions.size - before.directions.size).let { "Added $it step${if (it == 1) "" else "s"}." }
            target == "title" -> "Title set."
            target == "notes" -> "Added to the notes."
            target == "servings" -> "Servings set to ${after.servings}."
            target == "description" -> "Description set."
            else -> "Time set."
        }
    }

    private var saving = false
    /** Saves the finished recipe. A new import becomes a new recipe; a repair goes onto the recipe it was opened from, as that is now. */
    fun saveRecipe(onFailed: () -> Unit, onDone: (String) -> Unit) {
        val d = state.value?.draft ?: return
        if (saving) return; saving = true   // tapped twice: it is being saved already
        viewModelScope.launch {
            // a backup can bring an unfinished recipe back that has long become one: then it is saved beside that one, not over it
            val id = d.recipeId ?: d.recipe.id.let { if (c.repo.getRecipe(it) != null) newId() else it }
            val r = Rescue.cleaned(d.recipe).let { it.copy(id = id, rawSource = d.source.text.take(60_000).ifBlank { null }, sourceUrl = it.sourceUrl ?: d.source.url) }
            // The original and any open questions stay with the recipe, and are put there first: until both are safe the unfinished recipe stays as it is.
            val before = withContext(Dispatchers.IO) { c.originals.forRecipe(r.id) }; val (source, notes) = Rescue.originalOf(d, before)
            val saved = runCatching {
                withContext(Dispatchers.IO) { check(c.originals.link(r.id, source, notes)) }
                d.recipeId?.let { id -> c.repo.editRecipe(id) { now -> Rescue.onto(now, r, d.fromEditor) } } ?: c.repo.saveRecipe(r)
            }.getOrNull()
            if (saved == null) { saving = false; onFailed(); return@launch }
            closed = true; pending.value = null
            c.drafts.delete(d.id); letGo(before?.source, source)
            onDone(saved.id)
        }
    }

    /** Deletes the draft. Its original files go too unless a saved recipe still uses them. */
    fun deleteDraft() {
        val d = state.value?.draft ?: return
        closed = true; pending.value = null
        c.drafts.delete(d.id)
        c.originals.deleteUnreferenced(d.source.allFiles, c.drafts)
    }
}

private fun Context.findActivity(): Activity? { var x: Context? = this; while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }; return null }

internal val fieldText: TextStyle @Composable get() = TextStyle(fontFamily = BodyFont, fontSize = 17.sp, lineHeight = 23.sp, color = paperNow.ink)
internal val paneHead: TextStyle @Composable get() = TextStyle(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, color = paperNow.heading, fontFeatureSettings = "lnum")

/** A text field that hands its text over when it is left or when Done is pressed: one edit, one undo step.
 *  With [onSplit] an Enter key splits the line at the cursor; with [onJoin] Backspace at the very start joins the line onto the one above.
 *  (A hidden marker character sits in front of the text so a soft keyboard's Backspace at the start can be told apart from any other edit.)
 *  It does so, too, when Android puts the app away, for it may be closed there; the cursor then stays where it is. */
@Composable
private fun CommitField(
    value: String, onCommit: (String) -> Unit, modifier: Modifier = Modifier, hint: String = "", style: TextStyle = fieldText,
    singleLine: Boolean = false, keyboardType: KeyboardType = KeyboardType.Text, tag: String? = null, label: String? = null,
    onSplit: ((String, String) -> Unit)? = null, onJoin: ((String) -> Unit)? = null,
) {
    val mark = if (onJoin != null) "\u200B" else ""
    val last = remember { arrayOfNulls<TextFieldValue>(1) }
    var tfv by remember(value) { mutableStateOf(last[0]?.takeIf { it.text == mark + value }?.copy(composition = null) ?: TextFieldValue(mark + value, TextRange((mark + value).length))) }
    SideEffect { last[0] = tfv }
    val text = tfv.text.removePrefix(mark)
    var focused by remember { mutableStateOf(false) }
    val commit by rememberUpdatedState(onCommit)
    val split by rememberUpdatedState(onSplit)
    val join by rememberUpdatedState(onJoin)
    val putAway by rememberUpdatedState(fun() { if (focused && text.isNotBlank() && text != value) commit(text) }); val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP) putAway() }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    val shape = RoundedCornerShape(10.dp); val p = paperNow
    BasicTextField(
        tfv,
        { nv ->
            val n = nv.text
            if (mark.isNotEmpty() && !n.startsWith(mark)) {
                if (n == tfv.text.removePrefix(mark)) join?.invoke(n) // only the marker went: Backspace at the start
                else tfv = TextFieldValue(mark + n, TextRange((mark + n).length))
            } else if (split != null && n.contains('\n')) {
                val k = n.indexOf('\n')
                split?.invoke(n.substring(0, k).removePrefix(mark), n.substring(k + 1))
            } else {
                val sel = if (mark.isNotEmpty() && nv.selection.start < 1) TextRange(1, maxOf(1, nv.selection.end)) else nv.selection
                tfv = nv.copy(selection = sel)
            }
        },
        modifier.then(if (tag != null) Modifier.testTag(tag) else Modifier).semantics { if (label != null) contentDescription = label }
            .onFocusChanged { f -> if (focused && !f.isFocused && text != value) commit(text); focused = f.isFocused },
        textStyle = style, singleLine = singleLine, cursorBrush = SolidColor(p.accent),
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = if (singleLine) ImeAction.Done else ImeAction.Default),
        keyboardActions = KeyboardActions(onDone = { if (text != value) commit(text) }),
        decorationBox = { inner ->
            Box(Modifier.fillMaxWidth().clip(shape).background(p.lifted).border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.rule.copy(alpha = 0.6f), shape).padding(horizontal = 10.dp, vertical = 9.dp)) {
                if (text.isEmpty()) Text(hint, style = style, color = p.soft.copy(alpha = 0.8f))
                inner()
            }
        },
    )
}

/** A small painted control for the narrow bars of this page. */
@Composable
internal fun SmallButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tag: String? = null, enabled: Boolean = true, strong: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) =
    PaintedButton(label, onClick, modifier.then(if (tag != null) Modifier.testTag(tag) else Modifier), if (strong) Tone.GREEN else Tone.PAPER, icon, enabled, minHeight = 48.dp, fontSize = 15.sp, maxLines = 2, padding = 8.dp)

/** The round butter-coloured mark for something the family still has to answer. */
@Composable
internal fun QuestionMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 27.dp) {
    val p = paperNow
    Box(modifier.size(size).clip(CircleShape).background(if (p.dark) p.apricot else p.butter).border(1.8.dp, p.heading, CircleShape), contentAlignment = Alignment.Center) {
        Text("?", fontWeight = FontWeight.ExtraBold, fontFamily = DisplayFont, color = p.heading, fontSize = with(LocalDensity.current) { (size * 0.6f).toSp() }, lineHeight = with(LocalDensity.current) { (size * 0.7f).toSp() })
    }
}

/** A note pinned to the page: what a check found, or what is still open. */
@Composable
internal fun PinnedNote(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = paperNow
    Column(modifier.fillMaxWidth().tornPaper(p.butter, p.fiber, seed = 23, corner = 10.dp).padding(horizontal = 13.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
}

// ---------------------------------------------------------------------------------------------------------------------
// The recipe (right side)
// ---------------------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditorPane(c: AppContainer, vm: RescueViewModel, s: RescueState, modifier: Modifier) {
    val r = s.recipe
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    var rowMenu by remember { mutableStateOf<String?>(null) }
    var helpFor by remember { mutableStateOf<String?>(null) }
    var photoMenu by remember { mutableStateOf(false) }
    var candidateIndex by rememberSaveable { mutableIntStateOf(0) }
    val pickers = rememberPhotoPickers({ uri -> scope.launch { c.photos.saveFromUri(uri)?.let { f -> vm.update { st -> Rescue.setPhoto(st, f) } } ?: snack.say("That photo couldn’t be used.") } }, { scope.launch { snack.say(it) } })
    val numbers = remember(r.directions) { var n = 0; r.directions.map { if (it.header) 0 else ++n } }

    @Composable fun selectBox(key: String) {
        if (s.selecting) Box(Modifier.size(48.dp).toggleable(key in s.selection, role = Role.Checkbox, onValueChange = { vm.update { st -> Rescue.toggle(st, key) } }).testTag("select:$key"), contentAlignment = Alignment.Center) { PaperCheck(key in s.selection) }
    }
    @Composable fun flag(key: String) {
        val open = Rescue.helpFor(s, key)
        if (open.isNotEmpty()) Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Show the question", role = Role.Button) { helpFor = key }.semantics { contentDescription = "Needs help: ${open.first().text}" }.testTag("help-flag:$key"), contentAlignment = Alignment.Center) { QuestionMark() }
    }
    @Composable fun options(key: String, label: String, says: String) =
        Box(Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button) { rowMenu = key }.semantics { contentDescription = says }.testTag("row-menu:$key"), contentAlignment = Alignment.Center) { Ink(Glyph.MoreVertical, paperNow.soft, 22.dp) }

    // choosing lines starts at the lines
    val list = rememberLazyListState()
    LaunchedEffect(s.selecting) { if (s.selecting && s.selection.isEmpty()) list.animateScrollToItem(4 + (if (s.draft.findings.isNotEmpty()) 1 else 0)) }
    LazyColumn(modifier.testTag("rescue-editor"), state = list, contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item(key = "head") {
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Your recipe", Modifier.weight(1f).wholeWords().semantics { heading() }, style = paneHead)
                if (!s.selecting) InkLink("Select lines", { vm.update { x -> Rescue.startSelecting(x) } }, Modifier.testTag("rescue-select"), Glyph.Check, hint = "Lets you remove or replace several lines at once", size = 15.sp)
            }
        }
        if (s.draft.findings.isNotEmpty()) item(key = "findings") {
            PinnedNote(Modifier.testTag("rescue-findings")) {
                Text("Worth a look", style = paneHead.copy(fontSize = 18.sp))
                s.draft.findings.take(8).forEach { Text("• $it", style = fieldText.copy(fontSize = 15.sp, lineHeight = 20.sp)) }
                if (s.draft.findings.size > 8) Text("…and ${s.draft.findings.size - 8} more", style = fieldText.copy(fontSize = 15.sp))
                InkLink("Put this note away", { vm.update { st -> st.copy(draft = st.draft.copy(findings = emptyList())) } }, icon = Glyph.Close, size = 15.sp)
            }
        }
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                selectBox(Rescue.TITLE)
                CommitField(r.title, { v -> vm.update { st -> Rescue.setTitle(st, v) } }, Modifier.weight(1f), hint = "Recipe title", style = fieldText.copy(fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 28.sp), tag = "rescue-title", label = "Recipe title")
                flag(Rescue.TITLE)
            }
        }
        item(key = "photo") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                selectBox(Rescue.PHOTO)
                if (r.photo != null) PhotoImage(c.photos, r.photo, Modifier.size(96.dp, 72.dp).clip(RoundedCornerShape(10.dp)), r.title, description = "Recipe picture")
                PaintedButton(if (r.photo == null) "Add a picture" else "Change picture", { photoMenu = true }, Modifier.testTag("rescue-photo"), Tone.PAPER, Glyph.Picture, minHeight = 48.dp, fontSize = 15.sp)
            }
        }
        item(key = "meta") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                selectBox(Rescue.SERVINGS)
                Column(Modifier.weight(1f)) { Text("Servings", Modifier.wholeWords(true), fontSize = 14.sp, color = paperNow.soft, maxLines = 1); CommitField(r.servings?.toString().orEmpty(), { v -> vm.update { st -> if (v.isBlank()) Rescue.clearServings(st) else Rescue.setServings(st, v) } }, singleLine = true, keyboardType = KeyboardType.Number, hint = "—", tag = "rescue-servings", label = "Servings") }
                selectBox(Rescue.TIMES)
                listOf(Triple("prep", "Prep min", r.prepMinutes), Triple("cook", "Cook min", r.cookMinutes), Triple("total", "Total min", r.totalMinutes)).forEach { (k, label, v) ->
                    Column(Modifier.weight(1f)) { Text(label, Modifier.wholeWords(true), fontSize = 14.sp, color = paperNow.soft, maxLines = 1); CommitField(v?.toString().orEmpty(), { t -> vm.update { st -> Rescue.setTime(st, k, t) } }, singleLine = true, keyboardType = KeyboardType.Number, hint = "—", tag = "rescue-$k", label = label) }
                }
            }
        }
        item(key = "ing-head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Ingredients (${r.ingredients.count { !it.header }})", Modifier.weight(1f).wholeWords().semantics { heading() }, style = paneHead)
                InkLink("Add line", { vm.update { st -> Rescue.edit(st) { x -> x.copy(ingredients = x.ingredients + Ingredient(text = "")) } } }, Modifier.testTag("rescue-add-ingredient"), Glyph.Plus, size = 15.sp)
            }
        }
        if (r.ingredients.isEmpty()) item(key = "ing-empty") { Text("No ingredients yet. Under Text, tap their lines in the original and send them here, or add a line yourself.", style = fieldText.copy(fontSize = 15.sp, lineHeight = 21.sp), color = paperNow.soft) }
        itemsIndexed(r.ingredients, key = { _, i -> "i:" + i.id }) { _, ing ->
            Row(Modifier.testTag("rescue-ing:${ing.id}"), verticalAlignment = Alignment.CenterVertically) {
                selectBox(ing.id)
                CommitField(ing.text, { v -> vm.update { st -> Rescue.editIngredient(st, ing.id, v) } }, Modifier.weight(1f), hint = "Ingredient", style = if (ing.header) fieldText.copy(fontWeight = FontWeight.Bold, color = paperNow.heading) else fieldText, label = if (ing.header) "Ingredient heading" else "Ingredient",
                    onSplit = { bf, af -> vm.update { st -> Rescue.splitLine(st, ing.id, bf, af, newId()) } }, onJoin = { cur -> vm.update { st -> Rescue.joinPrev(st, ing.id, cur)?.state ?: st } })
                flag(ing.id)
                options(ing.id, "Line options", "Options for ${ing.text.ifBlank { "this line" }}")
            }
        }
        item(key = "dir-head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Steps (${r.directions.count { !it.header }})", Modifier.weight(1f).wholeWords().semantics { heading() }, style = paneHead)
                InkLink("Add step", { vm.update { st -> Rescue.edit(st) { x -> x.copy(directions = x.directions + Direction(text = "")) } } }, Modifier.testTag("rescue-add-step"), Glyph.Plus, size = 15.sp)
            }
        }
        if (r.directions.isEmpty()) item(key = "dir-empty") { Text("No steps yet. Under Text, tap their lines in the original and send them here, or add a step yourself.", style = fieldText.copy(fontSize = 15.sp, lineHeight = 21.sp), color = paperNow.soft) }
        itemsIndexed(r.directions, key = { _, d -> "d:" + d.id }) { i, d ->
            Row(Modifier.testTag("rescue-step:${d.id}"), verticalAlignment = Alignment.Top) {
                selectBox(d.id)
                if (!d.header) NumberSeal(numbers.getOrElse(i) { 0 }, Modifier.padding(top = 6.dp, end = 8.dp), 30.dp)
                CommitField(d.text, { v -> vm.update { st -> Rescue.editStep(st, d.id, v) } }, Modifier.weight(1f), hint = "Describe this step", style = if (d.header) fieldText.copy(fontWeight = FontWeight.Bold, color = paperNow.heading) else fieldText, label = if (d.header) "Step heading" else "Step",
                    onSplit = { bf, af -> vm.update { st -> Rescue.splitLine(st, d.id, bf, af, newId()) } }, onJoin = { cur -> vm.update { st -> Rescue.joinPrev(st, d.id, cur)?.state ?: st } })
                flag(d.id)
                options(d.id, "Step options", "Options for this step")
            }
        }
        item(key = "notes") {
            Column {
                Text("Notes", style = paneHead, modifier = Modifier.semantics { heading() })
                Row(verticalAlignment = Alignment.Top) {
                    selectBox(Rescue.NOTES)
                    CommitField(r.notes, { v -> vm.update { st -> Rescue.setNotes(st, v) } }, Modifier.weight(1f).heightIn(min = 72.dp), hint = "Notes, tips, where it came from", tag = "rescue-notes", label = "Notes")
                    flag(Rescue.NOTES)
                }
            }
        }
        if (s.draft.helpNotes.isNotEmpty()) item(key = "questions") {
            PinnedNote(Modifier.testTag("rescue-questions")) {
                MovesWith(s.draft.helpNotes.size)
                Text("Questions for the family", style = paneHead.copy(fontSize = 18.sp))
                Text(if (s.draft.openQuestions == 0) "All answered" else "${s.draft.openQuestions} still open", style = fieldText.copy(fontSize = 15.sp), color = paperNow.soft)
                s.draft.helpNotes.forEach { q ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(48.dp).toggleable(q.resolved, role = Role.Checkbox, onValueChange = { v -> vm.update { st -> Rescue.resolveHelp(st, q.id, v) } }).semantics { contentDescription = "Answered" }.testTag("question-done:${q.id}"), contentAlignment = Alignment.Center) { PaperCheck(q.resolved) }
                        Text(q.text, Modifier.weight(1f), style = fieldText.copy(fontSize = 15.sp, textDecoration = if (q.resolved) androidx.compose.ui.text.style.TextDecoration.LineThrough else null))
                        IconButtonBox("Remove this question", Glyph.Close, paperNow.soft, iconSize = 18.dp) { vm.update { st -> Rescue.deleteHelp(st, q.id) } }
                    }
                }
                Text("Tick a question once it is answered. Open questions stay with the recipe when you save it.", style = fieldText.copy(fontSize = 14.sp, lineHeight = 19.sp), color = paperNow.soft)
            }
        }
    }

    rowMenu?.let { id ->
        val isIng = r.ingredients.any { it.id == id }
        val header = r.ingredients.firstOrNull { it.id == id }?.header ?: r.directions.firstOrNull { it.id == id }?.header ?: false
        PaperSheet(if (isIng) "Ingredient line" else "Step", { rowMenu = null }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PaintedButton("Move up", { vm.update { st -> Rescue.move(st, id, -1) } }, Modifier.weight(1f), Tone.PAPER, Glyph.Up, minHeight = 50.dp, fontSize = 16.sp)
                PaintedButton("Move down", { vm.update { st -> Rescue.move(st, id, 1) } }, Modifier.weight(1f), Tone.PAPER, Glyph.Down, minHeight = 50.dp, fontSize = 16.sp)
            }
            SheetAction(Glyph.Help, "Ask the family", { rowMenu = null; helpFor = id }, Modifier.testTag("row-help"), "Leaves a question that stays with the recipe until it is answered.")
            SheetAction(Glyph.Undo, "Join with the line above", { rowMenu = null; val cur = r.ingredients.firstOrNull { it.id == id }?.text ?: r.directions.firstOrNull { it.id == id }?.text.orEmpty()
                if (vm.state.value?.let { Rescue.joinPrev(it, id, cur) } != null) { vm.update { st -> Rescue.joinPrev(st, id, cur)?.state ?: st }; scope.launch { snack.undoable("Joined with the line above") { vm.update { st -> Rescue.undo(st) } } } } else scope.launch { snack.say("There is no line above to join with") } },
                Modifier.testTag("row-join"))
            SheetAction(Glyph.Quill, if (header) "Make it a normal line" else "Make it a section heading", { rowMenu = null; vm.update { st -> Rescue.toggleHeader(st, id) } }, note = if (header) null else "Like “For the sauce”.")
            SheetAction(Glyph.Check, "Select this and others", { rowMenu = null; vm.update { st -> Rescue.toggle(st, id) } })
            SheetAction(Glyph.Trash, "Remove this line", { rowMenu = null; vm.update { st -> Rescue.delete(st, id) }; scope.launch { snack.undoable("Line removed") { vm.update { st -> Rescue.undo(st) } } } }, Modifier.testTag("row-delete"), danger = true)
        }
    }
    helpFor?.let { key ->
        val existing = Rescue.helpFor(s, key).firstOrNull()
        var text by remember(key) { mutableStateOf(existing?.text.orEmpty()) }
        PaperSheet("Ask the family", { helpFor = null }, "Write what needs checking. It stays with this recipe until you tick it off. Nothing is guessed for you.") {
            PaperField(text, { text = it }, "Your question", example = "Ask Mom whether this says 1 cup or 1/2 cup.", lines = 2, fieldTag = "help-text")
            PaintedButton("Keep the question", { vm.update { st -> if (existing != null) Rescue.editHelp(st, existing.id, text) else Rescue.addHelp(st, key, text) }; helpFor = null }, Modifier.fillMaxWidth().testTag("help-save"), Tone.GREEN, enabled = text.isNotBlank())
            if (existing != null) InkLink("It is answered", { vm.update { st -> Rescue.resolveHelp(st, existing.id) }; helpFor = null }, Modifier.align(Alignment.CenterHorizontally), Glyph.Check)
        }
    }
    if (photoMenu) PaperSheet("The recipe’s picture", { photoMenu = false }) {
        val firstImage = s.draft.source.files.firstOrNull { s.draft.source.kind == SourceKind.IMAGE && c.originals.exists(it) }
        if (firstImage != null) SheetAction(Glyph.Copies, "Use the original photo", { photoMenu = false; scope.launch { c.photos.saveBytes(withContext(Dispatchers.IO) { c.originals.file(firstImage).readBytes() })?.let { f -> vm.update { st -> Rescue.setPhoto(st, f) } } ?: snack.say("That picture couldn’t be used.") } })
        SheetAction(Glyph.Picture, "Choose from your photos", { photoMenu = false; pickers.gallery() })
        SheetAction(Glyph.Camera, "Take a photo", { photoMenu = false; pickers.camera() })
        val others = s.draft.imageCandidates
        if (others.size > 1 || (others.size == 1 && r.photo == null)) SheetAction(Glyph.Globe, "Try another picture from the page", { photoMenu = false; scope.launch {
            candidateIndex = (candidateIndex + 1) % others.size
            c.importer.fetchPhoto(listOf(others[candidateIndex]), s.draft.source.url)?.let { f -> vm.update { st -> Rescue.setPhoto(st, f) } } ?: snack.say("That picture couldn’t be downloaded.")
        } }, Modifier.testTag("rescue-next-picture"))
        if (r.photo != null) SheetAction(Glyph.Trash, "Take the picture off", { photoMenu = false; vm.update { st -> Rescue.setPhoto(st, null) } }, danger = true)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
// The screen
// ---------------------------------------------------------------------------------------------------------------------

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RescueScreen(c: AppContainer, nav: NavController, draftId: String) {
    val vm = vmOf("rescue-$draftId") { RescueViewModel(c, draftId) }
    val st by vm.state.collectAsState()
    val missing by vm.missing.collectAsState()
    val scope = rememberCoroutineScope(); val lasting = rememberLastingScope()   // the second also outlives the page, for what is said when it closes
    val snack = LocalSnack.current
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current
    val owner = LocalLifecycleOwner.current
    var menu by remember { mutableStateOf(false) }
    var freshOpen by remember { mutableStateOf(false) }
    var pasteOpen by remember { mutableStateOf(false) }
    var replaceOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmUpdate by remember { mutableStateOf(false) }
    var pagePlan by remember { mutableStateOf<Rescue.PastePlan?>(null) }
    var pinAt by remember { mutableStateOf<Triple<Int, Float, Float>?>(null) }
    var split by rememberSaveable { mutableFloatStateOf(0.42f) }

    // this screen alone may turn sideways: the artwork pages stay upright
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
        onDispose { vm.flush(); activity?.requestedOrientation = before ?: ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
    }
    // leaving the app in any way writes the draft at once
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP || e == Lifecycle.Event.ON_PAUSE) vm.flush() }
        owner.lifecycle.addObserver(obs); onDispose { owner.lifecycle.removeObserver(obs) }
    }
    var losing by remember { mutableStateOf(false) }; val unkept by vm.unkept.collectAsState()
    /** Leaves the page, unless that would cost what was changed: then it asks. */
    fun leave(keep: Boolean = false, then: () -> Unit = {}) { focus.clearFocus(); if (vm.leave(keep)) { nav.popBackStack(); then() } else losing = true }
    BackHandler { leave() }
    LaunchedEffect(unkept) { if (unkept) snack.say("What you change can’t be kept as you go right now. The phone may be full. Please save the recipe soon.") }
    if (losing) AlertDialog({ losing = false }, title = { Text("This can’t be kept right now") }, text = { Text("The phone may be full, so what you changed last is only on this page. You can save the recipe, or make some room on the phone first.") },
        confirmButton = { TextButton({ losing = false }) { Text("Stay here") } }, dismissButton = { TextButton({ losing = false; nav.popBackStack() }) { Text("Leave anyway", color = MaterialTheme.colorScheme.error) } })

    if (missing) { UtilityPage("Recipe Rescue", { nav.popBackStack() }) { Text("This unfinished recipe is no longer here. It may have been saved or deleted.") }; return }
    val s = st ?: return

    fun save() {
        focus.clearFocus()
        val now = vm.state.value ?: return
        val problems = Rescue.problems(now.recipe)
        if (problems.isNotEmpty()) { scope.launch { snack.say(problems.first()) }; return }
        if (now.draft.recipeId != null && !confirmUpdate) { confirmUpdate = true; return }
        confirmUpdate = false
        vm.saveRecipe({ scope.launch { snack.say("This couldn’t be saved. The phone may be out of space. Your work is still here.") } }) { id -> nav.navigate(Routes.detail(id)) { popUpTo(Routes.HUB) }; lasting.launch { snack.say(if (now.draft.recipeId != null) "Recipe updated" else "Saved to your collection") } }
    }

    val p = paperNow; val orig = rememberOriginalState(c, s.draft.source)
    val sending = !s.selecting && orig.tab == 1 && orig.picked.isNotEmpty()
    Box(Modifier.fillMaxSize().paper(p.page).semantics { paneTitle = "Recipe Rescue" }) {
        BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout)).imePadding()) {
            val wide = maxWidth > maxHeight
            val totalPx = with(LocalDensity.current) { maxHeight.toPx() }.coerceAtLeast(1f)
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SealButton(Glyph.Back, "Back", { leave() }, Modifier.testTag("rescue-back"), hint = "Leave; your work is kept")
                    Text("Recipe Rescue", Modifier.weight(1f).padding(start = 3.dp).wholeWords(true).semantics { heading() }, style = paneHead.copy(fontSize = 23.sp, lineHeight = 28.sp), maxLines = 1)
                    SealButton(Glyph.Undo, "Undo", { focus.clearFocus(); vm.update { x -> Rescue.undo(x) } }, Modifier.testTag("rescue-undo"), enabled = s.canUndo)
                    SealButton(Glyph.Undo, "Redo", { vm.update { x -> Rescue.redo(x) } }, Modifier.testTag("rescue-redo"), enabled = s.canRedo, iconModifier = Modifier.graphicsLayer { scaleX = -1f })
                    SealButton(Glyph.More, "More", { menu = true }, Modifier.testTag("rescue-more"))
                }
                val original: @Composable (Modifier) -> Unit = { m ->
                    OriginalPane(c, s.draft.source, s.draft.helpNotes, orig, m, picking = true,
                        onAskAbout = { p, x, y -> pinAt = Triple(p, x, y) },
                        onEditSource = vm::changeSource,
                        onCover = { name -> vm.update { x -> Rescue.setPhoto(x, name) } },
                        onReadPage = { html, url ->
                            val d = WebRecipeExtractor.extract(html, url); val r = d.recipe
                            // keep what the page showed, so it can be compared offline next time
                            vm.update { x -> if (x.draft.source.text.isBlank()) x.copy(draft = x.draft.copy(source = x.draft.source.copy(text = Rescue.pageText(html).take(300_000)))) else x }
                            if (r.ingredients.isEmpty() && r.directions.isEmpty()) scope.launch { snack.say("No recipe could be read from this page. Select the text you want and send it across instead.") }
                            else pagePlan = Rescue.PastePlan(r.title, r.ingredients, r.directions, r.servings, r.prepMinutes, r.cookMinutes, r.totalMinutes, r.notes, d.unplaced)
                        })
                }
                if (wide) Row(Modifier.weight(1f).fillMaxWidth()) {
                    original(Modifier.weight(1f).fillMaxHeight())
                    Box(Modifier.fillMaxHeight().width(3.dp).background(p.rule.copy(alpha = 0.7f)))
                    EditorPane(c, vm, s, Modifier.weight(1f).fillMaxHeight())
                } else Column(Modifier.weight(1f).fillMaxWidth()) {
                    original(Modifier.weight(split).fillMaxWidth())
                    // drag the bar to give either side more room
                    Box(Modifier.fillMaxWidth().height(26.dp).background(p.card).drawBehind { val y = 0.75.dp.toPx(); for (e in listOf(y, size.height - y)) drawLine(p.rule, Offset(0f, e), Offset(size.width, e), 1.5.dp.toPx()) }
                        .draggable(rememberDraggableState { dy -> split = (split + dy / totalPx).coerceIn(0.15f, 0.8f) }, Orientation.Vertical)
                        .clickable(onClickLabel = "Change how the screen is shared", role = Role.Button) { split = when { split < 0.3f -> 0.42f; split < 0.5f -> 0.62f; else -> 0.22f } }
                        .semantics { contentDescription = "Divider. Drag or tap to resize." }.testTag("rescue-divider"), contentAlignment = Alignment.Center) { Box(Modifier.size(52.dp, 6.dp).clip(RoundedCornerShape(3.dp)).background(p.rule)) }
                    EditorPane(c, vm, s, Modifier.weight(1f - split).fillMaxWidth())
                }
                Column(Modifier.fillMaxWidth().shadow(8.dp, ambientColor = Color(0x553A2A14), spotColor = Color(0x553A2A14)).paper(p.card).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.selecting) {
                        // every selection action stays on screen at any width: nothing hides off the edge
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("All ingredients", { vm.update { x -> Rescue.selectAllIngredients(x) } }, Modifier.weight(1.5f).fillMaxHeight(), tag = "rescue-all-ingredients")
                            SmallButton("All steps", { vm.update { x -> Rescue.selectAllSteps(x) } }, Modifier.weight(1f).fillMaxHeight(), tag = "rescue-all-steps")
                            SmallButton("Done", { vm.update { x -> Rescue.cancelSelection(x) } }, Modifier.weight(0.75f).fillMaxHeight(), tag = "rescue-cancel-selection")
                        }
                        Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            SmallButton("Remove (${s.selection.size})", { vm.update { x -> Rescue.removeSelected(x) }; scope.launch { snack.undoable("Removed") { vm.update { x -> Rescue.undo(x) } } } }, Modifier.weight(1f).fillMaxHeight(), tag = "rescue-remove-selected", enabled = s.selection.isNotEmpty(), strong = s.selection.isNotEmpty())
                            SmallButton("Replace…", { replaceOpen = true }, Modifier.weight(1f).fillMaxHeight(), tag = "rescue-replace-selected", enabled = s.selection.any { k -> !k.startsWith("f:") })
                        }
                    } else if (sending || (orig.tab == 0 && s.draft.source.kind == SourceKind.WEB)) TransferBar(s.draft.source, orig) { target, text -> vm.transfer(target, text) }
                    if (!s.selecting && !sending) Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PaintedButton("Later", { leave(keep = true) { lasting.launch { snack.say("Kept in Unfinished recipes") } } }, Modifier.weight(0.8f).fillMaxHeight().testTag("rescue-later"), Tone.PAPER, Glyph.Clock, hint = "Keeps it with the unfinished recipes", minHeight = 50.dp, fontSize = 17.sp)
                        PaintedButton(if (s.draft.recipeId != null) "Update recipe" else "Save recipe", { save() }, Modifier.weight(1.2f).fillMaxHeight().testTag("rescue-save"), Tone.MAIN, minHeight = 50.dp, fontSize = 17.sp)
                    }
                }
            }
        }
    }

    if (menu) PaperSheet("Recipe Rescue", { menu = false }, "Everything you do here is kept as you go. Turn the phone sideways to see the original and the recipe side by side.") {
        SheetAction(Glyph.Note, "Smart Paste", { menu = false; pasteOpen = true }, Modifier.testTag("rescue-paste"), "Sorts copied text into ingredients and steps.")
        SheetAction(Glyph.Help, "Ask the family", { menu = false; pinAt = Triple(0, -1f, -1f) }, note = "Leaves a question with this recipe.")
        SheetAction(Glyph.Repeat, "Start fresh", { menu = false; freshOpen = true }, Modifier.testTag("rescue-fresh"), "Clears the fields you choose. Undo brings them back.")
        SheetAction(Glyph.Trash, "Delete this unfinished recipe", { menu = false; confirmDelete = true }, danger = true)
    }
    if (freshOpen) {
        val fields = listOf(Rescue.TITLE to "Title", Rescue.PHOTO to "Picture", Rescue.SERVINGS to "Servings", Rescue.TIMES to "Times", Rescue.INGREDIENTS to "Ingredients", Rescue.DIRECTIONS to "Steps", Rescue.NOTES to "Notes")
        var keep by remember { mutableStateOf(setOf<String>()) }
        PaperSheet("Start fresh?", { freshOpen = false }, "This clears the recipe so you can rebuild it from the original. The original is not touched, and Undo brings everything back.") {
            Text("Keep", style = paneHead.copy(fontSize = 18.sp))
            Column {
                fields.forEach { (k, label) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).toggleable(k in keep, role = Role.Checkbox, onValueChange = { keep = if (k in keep) keep - k else keep + k }).testTag("fresh-keep:$k"), verticalAlignment = Alignment.CenterVertically) { PaperCheck(k in keep); Spacer(Modifier.width(12.dp)); Text(label, style = fieldText) }
                }
            }
            PaintedButton(if (keep.isEmpty()) "Clear everything" else "Clear the rest", { freshOpen = false; vm.update { x -> Rescue.startFresh(x, keep) }; scope.launch { snack.undoable("Fields cleared") { vm.update { x -> Rescue.undo(x) } } } }, Modifier.fillMaxWidth().testTag("fresh-confirm"))
        }
    }
    if (pasteOpen) {
        var text by remember { mutableStateOf("") }
        var plan by remember { mutableStateOf<Rescue.PastePlan?>(null) }
        PaperSheet("Smart Paste", { pasteOpen = false }, if (plan == null) "Paste recipe text from anywhere. You see what would be added before anything changes." else null) {
            val p2 = plan
            if (p2 == null) {
                PaperField(text, { text = it }, "Recipe text", lines = 5, maxLines = 10, fieldTag = "paste-text")
                InkLink("Paste what I copied", { text = clipboard.getText()?.text.orEmpty() }, icon = Glyph.Copies)
                PaintedButton("Look at it first", { plan = Rescue.planSmartPaste(text) }, Modifier.fillMaxWidth().testTag("paste-preview"), Tone.GREEN, enabled = text.isNotBlank())
            } else {
                if (p2.isEmpty) Text("Nothing usable was found in that text.", style = fieldText)
                else {
                    if (p2.title.isNotBlank()) Text("${p2.title}${if (s.recipe.title.isNotBlank()) " (not used: the recipe already has a title)" else ""}", style = paneHead)
                    Text("${count(p2.ingredients.count { !it.header }, "ingredient line")}, ${count(p2.directions.count { !it.header }, "step")}", Modifier.testTag("paste-summary"), style = fieldText)
                    p2.ingredients.take(4).forEach { Text("• ${it.text}", style = fieldText.copy(fontSize = 15.sp)) }
                    if (p2.ingredients.size > 4) Text("…", style = fieldText.copy(fontSize = 15.sp))
                    listOfNotNull(p2.servings?.let { "serves $it" }, p2.prep?.let { "prep $it min" }, p2.cook?.let { "cook $it min" }).takeIf { it.isNotEmpty() }?.let { Text(it.joinToString(", "), style = fieldText) }
                    Text("What the recipe already has stays as it is.", style = fieldText.copy(fontSize = 15.sp), color = paperNow.soft)
                }
                PaintedButton(if (p2.isEmpty) "Close" else "Add to the recipe", { if (!p2.isEmpty) vm.update { x -> Rescue.applySmartPaste(x, p2) }; pasteOpen = false }, Modifier.fillMaxWidth().testTag("paste-apply"), Tone.GREEN)
            }
        }
    }
    pagePlan?.let { p ->
        AlertDialog({ pagePlan = null }, title = { Text("Read from the page") },
            text = { Text("Found ${p.ingredients.count { !it.header }} ingredient lines and ${p.directions.count { !it.header }} steps${if (p.title.isNotBlank()) " for “${p.title}”" else ""}. Add them to the recipe? Fields that already have a value are left as they are.") },
            confirmButton = { TextButton({ vm.update { x -> Rescue.applySmartPaste(x, p) }; pagePlan = null }) { Text("Add to recipe") } },
            dismissButton = { TextButton({ pagePlan = null }) { Text("Cancel") } })
    }
    if (replaceOpen) {
        var text by remember { mutableStateOf("") }
        PaperSheet("Replace the selected lines", { replaceOpen = false }, "Type or paste what should stand there instead. Each line becomes one entry, in the same place.") {
            PaperField(text, { text = it }, "New lines", lines = 4, maxLines = 10, fieldTag = "replace-text")
            InkLink("Paste what I copied", { text = clipboard.getText()?.text.orEmpty() }, icon = Glyph.Copies)
            PaintedButton("Replace", { replaceOpen = false; vm.update { x -> Rescue.replaceSelected(x, text) } }, Modifier.fillMaxWidth().testTag("replace-confirm"), Tone.GREEN, enabled = text.isNotBlank())
        }
    }
    pinAt?.let { (p, x, y) ->
        var text by remember { mutableStateOf("") }
        PaperSheet("Ask the family", { pinAt = null }, if (x >= 0f) "A mark is left at this spot on the original." else "The question is kept with this recipe until you tick it off.") {
            PaperField(text, { text = it }, "Your question", example = "What does this word say?", lines = 2, fieldTag = "pin-text")
            PaintedButton("Keep the question", { vm.update { st2 -> if (x >= 0f) Rescue.addHelp(st2, "source", text, p, x, y) else Rescue.addHelp(st2, "recipe", text) }; pinAt = null }, Modifier.fillMaxWidth().testTag("pin-save"), Tone.GREEN, enabled = text.isNotBlank())
        }
    }
    if (confirmDelete) ConfirmDialog("Delete this unfinished recipe?", "The work on it is removed, and so is the stored copy of its original unless a saved recipe uses it. This cannot be undone.", "Delete", destructive = true,
        onDismiss = { confirmDelete = false }, onConfirm = { confirmDelete = false; vm.deleteDraft(); nav.popBackStack() })
    if (confirmUpdate) ConfirmDialog("Update the saved recipe?", "“${s.recipe.title}” in your collection will be replaced by this repaired version.", "Update",
        onDismiss = { confirmUpdate = false }, onConfirm = { save() })
}
