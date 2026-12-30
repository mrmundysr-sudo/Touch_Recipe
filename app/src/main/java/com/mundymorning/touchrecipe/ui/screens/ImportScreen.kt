package com.mundymorning.touchrecipe.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BrowserRequest
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.ImportFailure
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val MARKUP_WAIT = "Opening the page so you can pick the words…"
const val BROWSER_WAIT = "Opening the page in the browser so you can pick the recipe's words…"

sealed interface ImportUi {
    data object Idle : ImportUi
    data class Working(val message: String) : ImportUi
    data class Done(val draft: ImportDraft) : ImportUi
    data class Failed(val message: String, val retryable: Boolean, val offline: Boolean, val blocked: Boolean) : ImportUi
}

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    val ui = MutableStateFlow<ImportUi>(c.importSession.draft.value?.let { ImportUi.Done(it) } ?: ImportUi.Idle)
    private var last: ImportInput? = null
    /** The web address of the last attempt, so a page that would not import can be opened and read on screen instead. */
    val lastUrl: String? get() = (last as? ImportInput.Url)?.url
    /** The pictures of the last attempt: a card nobody's reader can make out can still be kept and typed in by hand. */
    val lastPictures: List<android.net.Uri> get() = when (val l = last) { is ImportInput.Image -> listOf(l.uri); is ImportInput.Images -> l.uris; else -> emptyList() }
    /** A card is kept and waits in the editor, where it stays in view while its words are typed. */
    val cardKept = MutableStateFlow(false)
    private var job: Job? = null

    fun start(input: ImportInput) {
        last = input; job?.cancel()
        c.importSession.clear()
        ui.value = ImportUi.Working("Starting…")
        job = viewModelScope.launch {
            try {
                var draft = c.importer.import(input) { m -> ui.value = ImportUi.Working(m) }
                if (draft.recipe.title.isBlank() && draft.recipe.ingredients.isEmpty() && draft.recipe.directions.isEmpty() && draft.warnings.any { it.severity == Severity.ERROR }) {
                    ui.value = ImportUi.Failed(draft.warnings.first { it.severity == Severity.ERROR }.message, retryable = input is ImportInput.Url, offline = false, blocked = input is ImportInput.Url)
                    return@launch
                }
                if (draft.suggestedPhoto != null) c.importSession.photoFile = draft.suggestedPhoto   // cut from the source itself (PDF picture or dish photo on a page)
                else if (draft.imageCandidates.isNotEmpty()) {
                    ui.value = ImportUi.Working("Fetching the photo…")
                    c.importSession.photoFile = c.importer.fetchPhoto(draft.imageCandidates, draft.recipe.sourceUrl)
                    // an available photo that could not be fetched is said plainly, never dropped quietly
                    if (c.importSession.photoFile == null) draft = draft.copy(warnings = draft.warnings + ImportWarning("photo", "This recipe has a photo, but it could not be downloaded. You can try again later from the recipe, or add your own.", Severity.WARNING))
                }
                if (needsBrowser(input, draft)) {
                    // no recipe data on the page: open it in the in-app browser and pick the recipe's own words on it (the page may also be a saved HTML file)
                    val html = if (input is ImportInput.File) draft.source.files.firstOrNull()?.let { runCatching { c.originals.file(it).readText() }.getOrNull() } else null
                    openBrowser(BrowserRequest(draft.source.url ?: (input as? ImportInput.Url)?.url.orEmpty(), html, draft))
                    return@launch
                }
                if (markupEligible(draft)) {
                    // the picture, PDF or pasted text opens on the page so the words can be picked (swipe right to keep, left to drop, Box for a block)
                    c.markup.request.value = draft; ui.value = ImportUi.Working(MARKUP_WAIT)
                    return@launch
                }
                c.importSession.draft.value = draft
                ui.value = ImportUi.Done(draft)
            } catch (e: CancellationException) { throw e
            } catch (e: ImportFailure) {
                // a site that asks for a browser check cannot be read by a plain fetch: a real browser can show it
                if (e.blocked && input is ImportInput.Url) openBrowser(BrowserRequest(input.url)) else ui.value = ImportUi.Failed(e.userMessage, e.retryable, e.offline, e.blocked)
            } catch (e: Exception) { ui.value = ImportUi.Failed("Something went wrong while importing. Nothing was saved.", true, false, false) }
        }
    }
    /** Keeps pictures of a card as they are and hands them to the editor. */
    fun keepCard(uris: List<android.net.Uri>) {
        job?.cancel(); c.importSession.clear(); last = if (uris.size == 1) ImportInput.Image(uris[0]) else ImportInput.Images(uris)
        ui.value = ImportUi.Working("Keeping the card…")
        job = viewModelScope.launch {
            try { c.importSession.draft.value = c.importer.keepPictures(uris); cardKept.value = true; ui.value = ImportUi.Idle }
            catch (e: ImportFailure) { ui.value = ImportUi.Failed(e.userMessage, e.retryable, false, false) }
        }
    }

    /** The page has no recipe data of its own (no JSON-LD or microdata and no complete read of it): the person picks the words on the live page. */
    private fun needsBrowser(input: ImportInput, d: ImportDraft): Boolean {
        if (d.source.kind != SourceKind.WEB || !(input is ImportInput.Url || input is ImportInput.File)) return false
        if (d.method == ImportMethod.JSON_LD || d.method == ImportMethod.MICRODATA) return false
        val complete = d.confidence != Confidence.LOW && d.recipe.ingredients.any { !it.header } && d.recipe.directions.any { !it.header }
        return !complete
    }
    /** Opens the in-app browser; the import screen goes there and takes the result back. */
    fun openBrowser(req: BrowserRequest) { c.browser.request.value = req; ui.value = ImportUi.Working(BROWSER_WAIT) }
    private fun markupEligible(d: ImportDraft) = c.prefs.markupReview.value && when (d.source.kind) {
        SourceKind.IMAGE, SourceKind.PDF -> d.source.files.isNotEmpty()
        SourceKind.TEXT -> d.source.text.isNotBlank()
        else -> false
    }
    fun retry() { last?.let(::start) }
    fun cancel() { job?.cancel(); ui.value = ImportUi.Idle }
    fun dismiss() { if (ui.value !is ImportUi.Done) ui.value = ImportUi.Idle }
    fun discard() { c.importSession.clear(); ui.value = ImportUi.Idle }

    /** Source lines that could not be placed go into the recipe's notes on the way to Review, so nothing found is ever lost. */
    fun keepUnplaced() {
        val d = c.importSession.draft.value ?: return
        if (d.unplaced.isEmpty()) return
        val block = "From the original (not placed automatically):\n" + d.unplaced.joinToString("\n") { "• $it" }
        val updated = d.copy(recipe = d.recipe.copy(notes = listOf(d.recipe.notes, block).filter { it.isNotBlank() }.joinToString("\n\n")), unplaced = emptyList())
        c.importSession.draft.value = updated; ui.value = ImportUi.Done(updated)
    }
}

/** One way of bringing a recipe in, for the plain page. The ids are those of the painted objects. */
private class Way(val id: String, val icon: ImageVector, val name: String, val note: String)
private val ways = listOf(
    Way("url", Glyph.Globe, "Paste a web address", "From a recipe you found online"),
    Way("text", Glyph.Quill, "Write or paste a recipe", "Fill in a blank card, or paste words you copied"),
    Way("scan", Glyph.Camera, "Scan a recipe", "A cookbook page, a clipping or a handwritten card"),
    Way("file", Glyph.Folder, "Import a PDF or file", "Something already on this phone"),
    Way("browse", Glyph.Search, "Browse for a recipe", "Look on the web without leaving the kitchen"),
    Way("share", Glyph.Share, "Share to Touch Recipe", "How to send recipes here from other apps"),
)

@Composable
fun ImportScreen(c: AppContainer, nav: NavController) {
    val vm = vmOf { ImportViewModel(c) }
    val ui by vm.ui.collectAsState()
    val share by c.pendingShare.collectAsState()
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    var urlSheet by remember { mutableStateOf(false) }
    var textSheet by remember { mutableStateOf(false) }
    var scanSheet by remember { mutableStateOf(false) }
    var shareHelp by remember { mutableStateOf(false) }
    var resultOpen by remember { mutableStateOf(ui !is ImportUi.Idle) }

    // the word-by-word review ("Pick the words") is its own page: go there while an import waits for it, and take its result back
    val markupReq by c.markup.request.collectAsState()
    val browserReq by c.browser.request.collectAsState()
    val sessionDraft by c.importSession.draft.collectAsState()
    val cardKept by vm.cardKept.collectAsState()
    LaunchedEffect(markupReq, browserReq, sessionDraft, ui) {
        val cur = ui
        if (markupReq != null) { if (nav.currentDestination?.route != Routes.MARKUP) nav.navigate(Routes.MARKUP) }
        else if (browserReq != null) { if (nav.currentDestination?.route != Routes.BROWSER) nav.navigate(Routes.BROWSER) }
        else if (cur is ImportUi.Working && (cur.message == MARKUP_WAIT || cur.message == BROWSER_WAIT)) vm.ui.value = sessionDraft?.let { ImportUi.Done(it) } ?: ImportUi.Idle
    }
    LaunchedEffect(cardKept) { if (cardKept) { vm.cardKept.value = false; resultOpen = false; nav.navigate(Routes.review()) } }
    LaunchedEffect(share) { share?.let { vm.start(it); resultOpen = true; c.pendingShare.value = null } }
    LaunchedEffect(ui) { if (ui !is ImportUi.Idle) resultOpen = true }

    // pictures of a recipe: several can be chosen from the gallery at once, and the camera adds one page at a time
    var cameraPages by remember { mutableStateOf(listOf<android.net.Uri>()) }
    // a handwritten card is kept and typed in, not read
    var byHand by remember { mutableStateOf(false) }
    fun take(uris: List<android.net.Uri>) { if (byHand) vm.keepCard(uris) else vm.start(if (uris.size == 1) ImportInput.Image(uris[0]) else ImportInput.Images(uris)) }
    val pickers = rememberPageImagePickers(onGallery = { take(it) }, onCamera = { cameraPages = cameraPages + it }, onError = { scope.launch { snack.showSnackbar(it) } })
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val types = uris.map { c.context.contentResolver.getType(it) }
        if (uris.size > 1) {
            // several files: pictures together are the pages of one recipe; anything else is one file at a time
            if (types.all { it?.startsWith("image/") == true }) vm.start(ImportInput.Images(uris))
            else scope.launch { snack.showSnackbar("Choose several pictures together, or one PDF or file at a time.") }
        }
        else uris.firstOrNull()?.let { uri -> vm.start(c.context.contentResolver.getType(uri).let { t -> if (t == "application/pdf") ImportInput.Pdf(uri) else if (t?.startsWith("image/") == true) ImportInput.Image(uri) else ImportInput.File(uri, t) }) }
    }

    val go: (String) -> Unit = { id ->
        when (id) {
            "back" -> nav.goBackOr(Routes.HUB)
            "url" -> urlSheet = true
            "text" -> textSheet = true
            "scan" -> { byHand = false; scanSheet = true }
            "file" -> filePicker.launch(arrayOf("application/pdf", "image/*", "text/plain", "text/html"))
            "share" -> shareHelp = true
            "browse" -> { vm.openBrowser(BrowserRequest("")); resultOpen = true }   // the in-app browser: find the recipe, then pick its words on the page
        }
    }
    val waiting = rememberWaiting(c, nav) { vm.keepUnplaced() }
    if (largeText) PlainPage("Import Recipe", { go("back") }, corner = "tomatoes", cornerWidth = 120.dp, backTag = "art:back") {
        // the painted page has its words in the picture; people who need large letters get the same choices as a list they can read
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (waiting != null) PaperSlip(waiting.icon, waiting.lead, waiting.title, waiting.detail, waiting.open, Modifier.padding(vertical = 8.dp), "waiting-bar")
            for (w in ways) SheetAction(w.icon, w.name, { go(w.id) }, Modifier.testTag("art:${w.id}"), w.note)
        }
    }
    else Box(Modifier.fillMaxSize()) {
        ArtScreen("import", "Import Recipe", safe = 0.014f..0.968f, onTarget = go) { }
        // a slip over the painted footer: whatever is still waiting to be finished; hidden when nothing is
        if (waiting != null) PaperSlip(waiting.icon, waiting.lead, waiting.title, waiting.detail, waiting.open, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 7.dp), "waiting-bar")
    }

    if (urlSheet) UrlSheet(clipboardText = { clipboard.getText()?.text.orEmpty() }, onDismiss = { urlSheet = false }, onImport = { urlSheet = false; vm.start(ImportInput.Url(it)) }, normalize = c.importer::normalizeUrl,
        onBrowse = { u -> urlSheet = false; vm.openBrowser(BrowserRequest(u)) })
    if (textSheet) TextSheet(clipboardText = { clipboard.getText()?.text.orEmpty() }, onDismiss = { textSheet = false }, onBlank = { textSheet = false; c.importSession.clear(); nav.navigate(Routes.review()) },
        onImport = { textSheet = false; vm.start(c.importer.classify(it).let { i -> if (i is ImportInput.Url) ImportInput.Text(it) else i }) })
    if (cameraPages.isNotEmpty()) AlertDialog(onDismissRequest = { }, title = { Text(if (cameraPages.size == 1) (if (byHand) "Got the card" else "Page 1 taken") else "${cameraPages.size} pages taken") },
        text = { Text(if (byHand) "Is there something on the back, or a second card? You can add it now." else "Add another page if the recipe goes on, or read what you have. The pages are read as one recipe, in the order taken.") },
        confirmButton = { TextButton({ val p = cameraPages; cameraPages = emptyList(); take(p) }, Modifier.testTag("camera-read")) { Text(if (byHand) "Start typing" else if (cameraPages.size == 1) "Read it" else "Read ${cameraPages.size} pages") } },
        dismissButton = { Row { TextButton({ pickers.camera() }, Modifier.testTag("camera-add")) { Text(if (byHand) "Add the back" else "Add another page") }; TextButton({ cameraPages = emptyList() }) { Text("Discard") } } })
    if (scanSheet) PaperSheet(if (byHand) "Keep a handwritten card" else "Scan a recipe", { scanSheet = false },
        subtitle = if (byHand) "Nothing tries to read it. The card is kept as a picture with the recipe, and stays in view while you type the words." else "Lay the page flat, in good light. The words are read here on your phone, and the picture is kept with the recipe.") {
        SheetAction(Glyph.Camera, "Take a photo", { scanSheet = false; pickers.camera() }, Modifier.testTag("scan-camera"), if (byHand) "Front first; you can add the back" else "A cookbook page or a clipping")
        SheetAction(Glyph.Picture, "Choose photos", { scanSheet = false; pickers.gallery() }, Modifier.testTag("scan-gallery"), if (byHand) "Front and back can be chosen together" else "Several pages can be chosen together")
        if (!byHand) SheetAction(Glyph.Quill, "It’s a handwritten card", { byHand = true }, Modifier.testTag("scan-hand"), "Keep the card, and type it in yourself")
        InkLink("Write or paste it instead", { scanSheet = false; textSheet = true })
    }
    if (shareHelp) PaperSheet("Share to Touch Recipe", { shareHelp = false }) {
        listOf("Find a recipe in your browser, or in any other app." to Glyph.Globe, "Tap Share, then choose “Import to Touch Recipe”." to Glyph.Share, "It opens here, and you look it over before anything is saved." to Glyph.Check).forEachIndexed { i, (words, icon) ->
            Row(verticalAlignment = Alignment.CenterVertically) { NumberSeal(i + 1); Text(words, Modifier.weight(1f).padding(horizontal = 14.dp), color = paperNow.ink, fontSize = 17.sp, lineHeight = 23.sp); Ink(icon, paperNow.soft, 24.dp) }
        }
        Text("Photos and PDFs from your gallery or files can be shared here the same way.", color = paperNow.soft, fontSize = 15.sp, lineHeight = 21.sp)
        PaintedButton("Got it", { shareHelp = false }, Modifier.fillMaxWidth())
    }
    if (resultOpen && ui !is ImportUi.Idle) ResultSheet(c, ui, onCancel = { vm.cancel(); resultOpen = false }, onRetry = vm::retry,
        onClose = { resultOpen = false; vm.dismiss() }, onPasteInstead = { resultOpen = false; vm.dismiss(); textSheet = true },
        onContinue = { resultOpen = false; vm.keepUnplaced(); nav.navigate(Routes.review()) }, onDiscard = { resultOpen = false; vm.discard() },
        onRescue = { resultOpen = false; draftFromImport(c)?.let { d -> vm.discard(); nav.navigate(Routes.rescue(d.id)) } },
        onLater = { resultOpen = false; if (draftFromImport(c) != null) { vm.discard(); scope.launch { snack.say("Kept in Unfinished Recipes") } } },
        onOpenPage = vm.lastUrl?.let { u -> { resultOpen = false; vm.openBrowser(BrowserRequest(u)) } },
        onKeepCard = vm.lastPictures.ifEmpty { null }?.let { p -> { byHand = true; vm.keepCard(p) } })
}

/** What is still to be finished, if anything: an import nobody looked over, a recipe left open in the editor, or unfinished recipes. */
private class Waiting(val icon: ImageVector, val lead: String, val title: String, val detail: String, val open: () -> Unit)
@Composable
private fun rememberWaiting(c: AppContainer, nav: NavController, before: () -> Unit): Waiting? {
    val arrived by c.importSession.draft.collectAsState(); val open by c.editor.open.collectAsState(); val tick by c.drafts.changes.collectAsState()
    val kept by produceState(0, tick) { value = withContext(Dispatchers.IO) { c.drafts.count() } }
    val more = if (kept > 0) "and $kept more unfinished" else ""
    val a = arrived; val o = open
    return when {
        a != null -> Waiting(Glyph.Note, "Just brought in", a.recipe.title.ifBlank { "A new recipe" }, more.ifEmpty { "look it over and save it" }) { before(); nav.navigate(Routes.review()) }
        o != null -> Waiting(Glyph.Pencil, "Still being written", o.recipe.title.ifBlank { "A new recipe" }, more) { nav.navigate(Routes.review(o.editId)) }
        kept > 0 -> Waiting(Glyph.Folder, "To finish", count(kept, "unfinished recipe"), "") { nav.navigate(Routes.UNFINISHED) }
        else -> null
    }
}

private val webAddress = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)

@Composable
private fun UrlSheet(clipboardText: () -> String, onDismiss: () -> Unit, onImport: (String) -> Unit, normalize: (String) -> String?, onBrowse: (String) -> Unit = {}) {
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val go: ((String) -> Unit) -> Unit = { f -> normalize(url)?.let(f) ?: run { error = if (url.isBlank()) "Paste or type the address of the recipe’s page first." else "That doesn’t look like a web address." } }
    PaperSheet("From a web page", onDismiss, subtitle = "Copy the recipe’s address in your browser and paste it here. Touch Recipe opens that one page and looks for the recipe. Nothing about you is sent.") {
        PaperField(url, { url = it; error = null }, "Web address of the recipe", example = "https://", error = error, fieldTag = "url-field",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), onDone = { go(onImport) })
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // copied text often has words around the address: only the address is wanted
            PaintedButton("Paste", { url = clipboardText().trim().let { t -> webAddress.find(t)?.value ?: t }; error = null }, Modifier.weight(1f), Tone.PAPER, Glyph.Copies)
            PaintedButton("Import", { go(onImport) }, Modifier.weight(1.2f).testTag("url-import"))
        }
        // for sites that only show the recipe in a browser: open the page inside the app and pick what is on screen
        InkLink("Open the page and let me pick the words", { go(onBrowse) }, Modifier.testTag("url-browse"), Glyph.Globe, paperNow.heading)
    }
}

@Composable
private fun TextSheet(clipboardText: () -> String, onDismiss: () -> Unit, onBlank: () -> Unit, onImport: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    PaperSheet("Write or paste a recipe", { if (text.length > 40) asking = true else onDismiss() }) {
        SheetAction(Glyph.Quill, "Fill in a blank recipe card", onBlank, Modifier.testTag("write-blank"), "Title, ingredients and steps, one line at a time")
        BrassRule()
        PaperField(text, { text = it }, "Or paste the words here", example = "Everything at once: title, ingredients, directions. It is sorted for you.", lines = if (largeText) 3 else 6, maxLines = 9, fieldTag = "text-field")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton("Paste", { text = clipboardText() }, Modifier.weight(1f), Tone.PAPER, Glyph.Copies)
            PaintedButton("Continue", { onImport(text) }, Modifier.weight(1.2f).testTag("text-import"), enabled = text.isNotBlank())
        }
    }
    if (asking) ConfirmDialog("Close without keeping this text?", "What you pasted or typed here is not a recipe yet.", "Close", destructive = true, onDismiss = { asking = false }, onConfirm = { asking = false; onDismiss() })
}

@Composable
private fun ResultSheet(c: AppContainer, ui: ImportUi, onCancel: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit, onPasteInstead: () -> Unit, onContinue: () -> Unit, onDiscard: () -> Unit,
                        onRescue: () -> Unit = {}, onLater: () -> Unit = {}, onOpenPage: (() -> Unit)? = null, onKeepCard: (() -> Unit)? = null) {
    val p = paperNow
    PaperSheet(null, onClose) {
        Column(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag("import-result"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (ui) {
                is ImportUi.Working -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ArtPiece("dutch_oven", Modifier.width(92.dp))
                        Column(Modifier.padding(start = 16.dp)) { Handwritten("One moment…", size = 27.sp); Text(ui.message, Modifier.testTag("import-status"), color = p.ink, fontSize = 17.sp, lineHeight = 23.sp) }
                    }
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = p.accent, trackColor = p.line)
                    PaintedButton("Cancel", onCancel, Modifier.fillMaxWidth(), Tone.PAPER)
                }
                is ImportUi.Failed -> {
                    SectionHeading(if (ui.offline) "You seem to be offline" else if (ui.blocked) "This page wouldn't open for us" else "We couldn't import that", size = 22.sp)
                    Text(ui.message, Modifier.testTag("import-error"), color = p.ink, fontSize = 17.sp, lineHeight = 23.sp)
                    Text("Nothing was saved, and your other recipes are untouched.", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp)
                    if (ui.retryable) PaintedButton("Try again", onRetry, Modifier.fillMaxWidth(), icon = Glyph.Repeat)
                    // a card is worth keeping even when nothing can read it
                    if (onKeepCard != null) PaintedButton("Keep the picture and type it in", onKeepCard, Modifier.fillMaxWidth().testTag("result-keep-card"), if (ui.retryable) Tone.PAPER else Tone.MAIN, Glyph.Quill)
                    // the page can still be opened on screen and read from there, the way a browser shows it
                    if (onOpenPage != null && !ui.offline) PaintedButton("Open the page here and pick the recipe's words", onOpenPage, Modifier.fillMaxWidth().testTag("result-open-page"), Tone.PAPER, Glyph.Globe)
                    PaintedButton("Paste or type the recipe instead", onPasteInstead, Modifier.fillMaxWidth(), if (ui.retryable || onKeepCard != null) Tone.PAPER else Tone.MAIN)
                    InkLink("Close", onClose, Modifier.align(Alignment.CenterHorizontally), color = p.heading)
                }
                is ImportUi.Done -> Found(c, ui.draft, onContinue, onRescue, onLater, onDiscard)
                ImportUi.Idle -> {}
            }
        }
    }
}

/** What an import found, as a small recipe card, with whatever needs a second look said plainly. */
@Composable
private fun ColumnScope.Found(c: AppContainer, d: ImportDraft, onContinue: () -> Unit, onRescue: () -> Unit, onLater: () -> Unit, onDiscard: () -> Unit) {
    val p = paperNow; val r = d.recipe
    val findings = d.warnings.filter { it.severity != Severity.INFO }
    val missing = findings.any { it.field == "ingredients" || it.field == "directions" || it.field == "title" } || d.unplaced.isNotEmpty()
    SectionHeading(if (missing) "This import may be incomplete" else if (d.confidence == Confidence.HIGH) "We found a recipe" else "We found some of a recipe", Modifier.testTag("result-headline"), size = 22.sp)
    val facts = listOfNotNull(count(r.ingredients.count { !it.header }, "ingredient"), count(r.directions.count { !it.header }, "step"), r.servings?.let { "serves $it" }).joinToString(" · ")
    Row(Modifier.fillMaxWidth().tornPaper(p.lifted, p.fiber, seed = 9), verticalAlignment = Alignment.CenterVertically) {
        (c.importSession.photoFile ?: d.suggestedPhoto)?.let { f -> PhotoImage(c.photos, f, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp).size(84.dp).clip(RoundedCornerShape(8.dp)), maxEdge = 400) }
        Column(Modifier.weight(1f).padding(14.dp)) {
            Text(r.title.ifBlank { "Untitled recipe" }, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 25.sp, color = p.heading, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(facts, Modifier.padding(top = 3.dp), color = p.soft, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
    Text(when (d.confidence) {
        Confidence.HIGH -> "This came from the page's own recipe data, but nothing is read perfectly. Please give it a quick look."
        Confidence.MEDIUM -> "Some parts were worked out from the layout. Please check the details before saving."
        Confidence.LOW -> "This was guessed from the words alone, so mistakes are likely. Everything can be changed on the next page."
    }, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    findings.forEach { f -> Row { Ink(Glyph.Warn, p.error, 20.dp, Modifier.padding(top = 2.dp)); Text(f.message, Modifier.weight(1f).padding(start = 10.dp).testTag("result-finding"), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp) } }
    if (d.unplaced.isNotEmpty()) {
        Text("Also on the page, but not placed (${d.unplaced.size})", color = p.heading, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Column(Modifier.testTag("result-unplaced")) {
            d.unplaced.take(12).forEach { Text("• $it", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp) }
            if (d.unplaced.size > 12) Text("…and ${d.unplaced.size - 12} more", color = p.soft, fontSize = 15.sp)
        }
        Text("These lines go into the recipe’s notes, so nothing is lost. You can move or delete them on the next page.", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp)
    }
    d.warnings.filter { it.severity == Severity.INFO && (it.field == "ingredients" || it.field == "directions" || (it.field == "photo" && !it.message.startsWith("No photo"))) }.forEach { Text(it.message, color = p.soft, fontSize = 15.sp, lineHeight = 21.sp) }
    PaintedButton("Look it over and save", onContinue, Modifier.fillMaxWidth().testTag("result-continue"))
    PaintedButton("Compare with the original", onRescue, Modifier.fillMaxWidth().testTag("result-rescue"), Tone.PAPER, Glyph.Eye)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        InkLink("Save for later", onLater, Modifier.testTag("result-later"), color = p.heading)
        InkLink("Discard", onDiscard, color = p.error, hint = "Discards this import")
    }
}
