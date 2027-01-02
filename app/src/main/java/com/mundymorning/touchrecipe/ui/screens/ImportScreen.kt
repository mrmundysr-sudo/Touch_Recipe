package com.mundymorning.touchrecipe.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BrowserRequest
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.CopiedLink
import com.mundymorning.touchrecipe.data.ImportFailure
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.data.WebWords
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.HandFont
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val MARKUP_WAIT = "Opening the page so you can pick the words…"
const val BROWSER_WAIT = "Opening the page in the browser so you can pick the recipe’s words…"

sealed interface ImportUi {
    data object Idle : ImportUi
    data class Working(val message: String) : ImportUi
    data class Done(val draft: ImportDraft) : ImportUi
    data class Failed(val message: String, val retryable: Boolean, val offline: Boolean, val blocked: Boolean, val wrongAddress: Boolean = false) : ImportUi
}

/** Said when a recipe is not taken because the one before it still waits. */
const val NO_ROOM = "The recipe you brought in before still waits and couldn’t be put aside, so this one was not taken. The phone may be full. Nothing was lost."

/**
 * Another recipe is on its way: one that still waits to be looked over is kept with the unfinished recipes, never dropped; [moved] gets its title. The same page read once
 * more replaces it. False when it could not be put aside: then it still waits, and nothing may take its place.
 */
suspend fun AppContainer.makeRoom(url: String?, moved: (String) -> Unit): Boolean {
    val waiting = importSession.draft.value ?: return true; val title = waiting.recipe.title.ifBlank { "The recipe you brought in before" }
    val same = url != null && waiting.source.url != null && importer.normalizeUrl(url)?.trimEnd('/') == waiting.source.url.trimEnd('/')
    if (editor.open.value?.isOf(waiting) == true) {   // already being looked over: what was corrected is what is kept
        if (!withContext(Dispatchers.IO) { editor.setAside() }) return false
        importSession.clear(); moved(title)
    } else if (same || waiting.recipe.title.isBlank() && waiting.recipe.ingredients.isEmpty() && waiting.recipe.directions.isEmpty() && waiting.source.files.isEmpty()) importSession.clear()
    else { if (withContext(Dispatchers.IO) { draftFromImport(this@makeRoom) } == null) return false; moved(title) }
    return true
}
internal fun keptAside(title: String) = "“$title” is kept under Unfinished recipes"

class ImportViewModel(private val c: AppContainer) : ViewModel() {
    val ui = MutableStateFlow<ImportUi>(c.importSession.draft.value?.let { ImportUi.Done(it) } ?: ImportUi.Idle)
    private var last: ImportInput? = null
    /** The web address of the last attempt, so a page that would not import can be opened and read on screen instead. */
    val lastUrl: String? get() = (last as? ImportInput.Url)?.url ?: (last as? ImportInput.Page)?.url
    /** The last attempt read a picture or pasted words; a recipe from a website reads better from its address. */
    val lastWasWords: Boolean get() = last is ImportInput.Text || last is ImportInput.Image || last is ImportInput.Images
    /** The pictures of the last attempt: a card nobody's reader can make out can still be kept and typed in by hand. */
    val lastPictures: List<android.net.Uri> get() = when (val l = last) { is ImportInput.Image -> listOf(l.uri); is ImportInput.Images -> l.uris; else -> emptyList() }
    /** A card is kept and waits in the editor, where it stays in view while its words are typed. */
    val cardKept = MutableStateFlow(false)
    /** The title of an earlier import nobody had looked over yet, when it was moved to Unfinished recipes to make room. */
    val movedAside = MutableStateFlow<String?>(null)
    private var job: Job? = null

    private suspend fun makeRoom(url: String?): Boolean = c.makeRoom(url) { movedAside.value = it }.also { if (!it) ui.value = ImportUi.Failed(NO_ROOM, false, false, false) }

    /** Another recipe begins: no page on which the words of the one before it were to be picked opens by itself any more. What was read of that one waits in the import session. */
    private fun begins() { job?.cancel(); c.markup.request.value = null; c.browser.request.value = null }

    /** Makes room for a card that is written by hand. */
    fun beginBlank(then: () -> Unit) { begins(); viewModelScope.launch { if (makeRoom(null)) { ui.value = ImportUi.Idle; then() } } }

    fun start(input: ImportInput) {
        last = input; begins()
        ui.value = ImportUi.Working("Starting…")
        job = viewModelScope.launch {
            try {
                if (!makeRoom((input as? ImportInput.Url)?.url ?: (input as? ImportInput.Page)?.url)) return@launch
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
                    openBrowser(BrowserRequest(draft.source.url ?: (input as? ImportInput.Url)?.url.orEmpty(), html, draft, readIt = true))
                    return@launch
                }
                if (markupEligible(draft)) {
                    // the picture, PDF or pasted text opens on the page so the words can be picked (swipe right to keep, left to drop, Box for a block).
                    // As it was read it waits from now on like every recipe that arrives: closing the app or another import costs nothing of it
                    c.importSession.draft.value = draft; c.markup.request.value = draft; ui.value = ImportUi.Working(MARKUP_WAIT)
                    return@launch
                }
                c.importSession.draft.value = draft
                ui.value = ImportUi.Done(draft)
            } catch (e: CancellationException) { throw e
            } catch (e: ImportFailure) {
                // a site that asks for a browser check cannot be read by a plain fetch: a real browser can show it
                if (e.blocked && input is ImportInput.Url) openBrowser(BrowserRequest(input.url, readIt = true)) else ui.value = ImportUi.Failed(e.userMessage, e.retryable, e.offline, e.blocked, e.wrongAddress && input is ImportInput.Url)
            } catch (e: Exception) { ui.value = ImportUi.Failed("Something went wrong while importing. Nothing was saved.", true, false, false) }
        }
    }
    /** Keeps pictures of a card as they are and hands them to the editor. */
    fun keepCard(uris: List<android.net.Uri>) {
        begins(); last = if (uris.size == 1) ImportInput.Image(uris[0]) else ImportInput.Images(uris)
        ui.value = ImportUi.Working("Keeping the card…")
        job = viewModelScope.launch {
            try { if (!makeRoom(null)) return@launch; c.importSession.draft.value = c.importer.keepPictures(uris); cardKept.value = true; ui.value = ImportUi.Idle }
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

/**
 * A page's own recipe data, complete and without open questions: there is nothing to decide in between, so it opens for review at once
 * (the owner's rule for the iPhone app since 2026-12-01). A missing photo is said on the review page itself.
 */
internal fun ImportDraft.isSure() = source.kind == SourceKind.WEB && (method == ImportMethod.JSON_LD || method == ImportMethod.MICRODATA) && isWhole() && unplaced.isEmpty() && warnings.none { it.severity != Severity.INFO && it.field != "photo" }

/** One way of bringing a recipe in, for the plain page. The ids are those of the painted objects. */
private class Way(val id: String, val icon: ImageVector, val name: String, val note: String)
private val ways = listOf(
    Way("url", Glyph.Globe, "Paste a web address", "The easiest way when it’s on a website: the photo comes along"),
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
    val copiedAt = rememberCopiedAddress(c)
    val scope = rememberCoroutineScope(); val lasting = rememberLastingScope()
    val snack = LocalSnack.current
    var urlSheet by remember { mutableStateOf(false) }
    var toMend by remember { mutableStateOf("") }          // an address that led nowhere, to be looked at again
    var textSheet by rememberSaveable { mutableStateOf(false) }   // what is typed there is still there after Android closed the app meanwhile, and so are pages already photographed
    var scanSheet by remember { mutableStateOf(false) }
    var shareHelp by remember { mutableStateOf(false) }
    var resultOpen by remember { mutableStateOf(ui !is ImportUi.Idle) }
    var onItsWay by remember { mutableStateOf(false) }     // the review page is opening; until it is there, nothing else shows up here for a moment

    // the word-by-word review ("Pick the words") is its own page: go there while an import waits for it, and take its result back
    val markupReq by c.markup.request.collectAsState()
    val browserReq by c.browser.request.collectAsState()
    val sessionDraft by c.importSession.draft.collectAsState()
    val cardKept by vm.cardKept.collectAsState()
    LaunchedEffect(markupReq, browserReq, sessionDraft, ui) {
        val cur = ui
        if (share != null) return@LaunchedEffect   // something new has just arrived, and begins first
        if (markupReq != null) { if (nav.currentDestination?.route != Routes.MARKUP) nav.navigate(Routes.MARKUP) }
        else if (browserReq != null) { if (nav.currentDestination?.route != Routes.BROWSER) nav.navigate(Routes.BROWSER) }
        else if (cur is ImportUi.Working && (cur.message == MARKUP_WAIT || cur.message == BROWSER_WAIT)) vm.ui.value = sessionDraft?.let { ImportUi.Done(it) } ?: ImportUi.Idle
    }
    val moved by vm.movedAside.collectAsState()
    LaunchedEffect(moved) { moved?.let { vm.movedAside.value = null; lasting.launch { snack.say(keptAside(it)) } } }
    LaunchedEffect(cardKept) { if (cardKept) { vm.cardKept.value = false; resultOpen = false; onItsWay = true; nav.navigate(Routes.review()) } }
    LaunchedEffect(share) { share?.let { vm.start(it); resultOpen = true; c.pendingShare.value = null } }
    val sure = share == null && (ui as? ImportUi.Done)?.draft?.isSure() == true     // it goes straight to the review page, so its result is not shown in passing
    LaunchedEffect(ui) {
        val found = (ui as? ImportUi.Done)?.draft
        if (found != null && share == null && found.isSure()) { resultOpen = false; onItsWay = true; vm.ui.value = ImportUi.Idle; nav.navigate(Routes.review()) }
        else if (ui !is ImportUi.Idle) resultOpen = true
    }

    // pictures of a recipe: several can be chosen from the gallery at once, and the camera adds one page at a time
    var cameraPages by rememberSaveable { mutableStateOf(listOf<android.net.Uri>()) }
    // a handwritten card is kept and typed in, not read
    var byHand by rememberSaveable { mutableStateOf(false) }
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
    // a web address copied a moment ago comes first; put away, it makes room for what is still to be finished
    val left = rememberWaiting(c, nav) { vm.keepUnplaced() }
    val waiting = if (sure || onItsWay || markupReq != null) null else if (copiedAt != null) Waiting(Glyph.Globe, "You copied a web address", "Bring in its recipe?", "") { bringInCopied(c, copiedAt) } else left
    val away: (() -> Unit)? = if (copiedAt != null) ({ c.prefs.setCopiedSeen(copiedAt) }) else null
    val measure = rememberTextMeasurer(); val tag: DrawScope.() -> Unit = remember(measure) { { startHere(measure) } }
    if (largeText) PlainPage("Import Recipe", { go("back") }, corner = "lemon_corner", cornerWidth = 120.dp, backTag = "art:back") {
        // the painted page has its words in the picture; people who need large letters get the same choices as a list they can read
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (waiting != null) PaperSlip(waiting.icon, waiting.lead, waiting.title, listOf(waiting.detail), waiting.open, Modifier.padding(vertical = 8.dp), "waiting-bar", away)
            for (w in ways) SheetAction(w.icon, w.name, { go(w.id) }, Modifier.testTag("art:${w.id}"), w.note)
        }
    }
    else Box(Modifier.fillMaxSize()) {
        ArtScreen("import", "Import Recipe", safe = 0.008f..0.972f, dress = tag, describe = { t -> if (t.id == "url") "${t.label}. The easiest way when the recipe is on a website" else null }, onTarget = go) {
            // a slip over the painted phone and card, right above the envelope for web addresses. All six ways in stay as they are: a slip never lies on one of them
            if (waiting != null) PaperSlip(waiting.icon, waiting.lead, waiting.title, listOf(waiting.detail), waiting.open, Modifier.lyingAt(0.381f).padding(horizontal = 16.dp), "waiting-bar", away)
        }
    }

    if (urlSheet) UrlSheet(toMend, copied = { copiedAt?.let(c.prefs::setCopiedSeen); c.copied.text() }, onDismiss = { urlSheet = false; toMend = "" }, onImport = { urlSheet = false; toMend = ""; vm.start(ImportInput.Url(it)) }, normalize = c.importer::normalizeUrl,
        onBrowse = { u -> urlSheet = false; vm.openBrowser(BrowserRequest(u)) })
    // nothing but an address in the words: the page itself says more than its address does
    if (textSheet) TextSheet(copied = c.copied::text, onDismiss = { textSheet = false }, onBlank = { textSheet = false; vm.beginBlank { nav.navigate(Routes.review()) } }, onAddress = { textSheet = false; urlSheet = true },
        onImport = { textSheet = false; vm.start(if (CopiedLink.isJustAnAddress(it)) ImportInput.Url(CopiedLink.addressIn(it)!!) else ImportInput.Text(it.trim())) })
    if (cameraPages.isNotEmpty()) AlertDialog(onDismissRequest = { }, title = { Text(if (cameraPages.size == 1) (if (byHand) "Got the card" else "Page 1 taken") else "${cameraPages.size} pages taken") },
        text = { Text(if (byHand) "Is there something on the back, or a second card? You can add it now." else "Add another page if the recipe goes on, or read what you have. The pages are read as one recipe, in the order taken.") },
        confirmButton = { TextButton({ val p = cameraPages; cameraPages = emptyList(); take(p) }, Modifier.testTag("camera-read")) { Text(if (byHand) "Start typing" else if (cameraPages.size == 1) "Read it" else "Read ${cameraPages.size} pages") } },
        dismissButton = { Row { TextButton({ pickers.camera() }, Modifier.testTag("camera-add")) { Text(if (byHand) "Add the back" else "Add another page") }; TextButton({ cameraPages = emptyList() }) { Text("Discard") } } })
    if (scanSheet) PaperSheet(if (byHand) "Keep a handwritten card" else "Scan a recipe", { scanSheet = false },
        subtitle = if (byHand) "Nothing tries to read it. The card is kept as a picture with the recipe, and stays in view while you type the words." else "Lay the page flat, in good light. The words are read here on your phone, and the picture is kept with the recipe.") {
        SheetAction(Glyph.Camera, "Take a photo", { scanSheet = false; pickers.camera() }, Modifier.testTag("scan-camera"), if (byHand) "Front first; you can add the back" else "A cookbook page or a clipping")
        SheetAction(Glyph.Picture, "Choose photos", { scanSheet = false; pickers.gallery() }, Modifier.testTag("scan-gallery"), if (byHand) "Front and back can be chosen together" else "Several pages can be chosen together")
        if (!byHand) SheetAction(Glyph.Quill, "It’s a handwritten card", { byHand = true }, Modifier.testTag("scan-hand"), "Keep the card, and type it in yourself")
        if (byHand) InkLink("Write or paste it instead", { scanSheet = false; textSheet = true })
        else WebsiteTip("Is it on a website? Its web address brings in everything, with the photo.") { scanSheet = false; urlSheet = true }
    }
    if (shareHelp) PaperSheet("Share to Touch Recipe", { shareHelp = false }) {
        listOf("Find a recipe in your browser, or in any other app." to Glyph.Globe, "Tap Share, then choose “Import to Touch Recipe”." to Glyph.Share, "It opens here, and you look it over before anything is saved." to Glyph.Check).forEachIndexed { i, (words, icon) ->
            Row(verticalAlignment = Alignment.CenterVertically) { NumberSeal(i + 1); Text(words, Modifier.weight(1f).padding(horizontal = 14.dp), color = paperNow.ink, fontSize = 17.sp, lineHeight = 23.sp); Ink(icon, paperNow.soft, 24.dp) }
        }
        Text("Photos and PDFs from your gallery or files can be shared here the same way.", color = paperNow.soft, fontSize = 15.sp, lineHeight = 21.sp)
        PaintedButton("Got it", { shareHelp = false }, Modifier.fillMaxWidth())
    }
    val notKept: () -> Unit = { scope.launch { snack.say("It couldn’t be put aside. The phone may be full. It still waits here.") } }
    if (resultOpen && ui !is ImportUi.Idle && !sure) ResultSheet(c, ui, onCancel = { vm.cancel(); resultOpen = false }, onRetry = vm::retry,
        onMend = { toMend = vm.lastUrl.orEmpty(); resultOpen = false; vm.dismiss(); urlSheet = true },
        onClose = { resultOpen = false; vm.dismiss() }, onPasteInstead = { resultOpen = false; vm.dismiss(); textSheet = true },
        onContinue = { resultOpen = false; vm.keepUnplaced(); nav.navigate(Routes.review()) }, onDiscard = { resultOpen = false; vm.discard() },
        onRescue = { resultOpen = false; draftFromImport(c)?.let { d -> vm.discard(); nav.navigate(Routes.rescue(d.id)) } ?: notKept() },
        onLater = { resultOpen = false; if (draftFromImport(c) != null) { vm.discard(); scope.launch { snack.say("Kept in Unfinished Recipes") } } else notKept() },
        onOpenPage = vm.lastUrl?.let { u -> { resultOpen = false; vm.openBrowser(BrowserRequest(u)) } },
        onKeepCard = vm.lastPictures.ifEmpty { null }?.let { p -> { byHand = true; vm.keepCard(p) } },
        onAddress = if (vm.lastWasWords) ({ resultOpen = false; vm.dismiss(); urlSheet = true }) else null)
}

/** A web address copied a moment ago that was not used or put away yet. Looked for again whenever the app comes to the front. */
@Composable
fun rememberCopiedAddress(c: AppContainer): Long? {
    val front = LocalWindowInfo.current.isWindowFocused; val seen by c.prefs.copiedSeen.collectAsState()
    val at by produceState<Long?>(null, front) {
        if (!front) return@produceState
        value = c.copied.since(); if (value == null) { delay(700); value = c.copied.since() }   // Android needs a moment to tell what was copied
    }
    return at?.takeIf { it != seen }
}

/** Reads the copied address and starts bringing in its recipe on the import page. */
fun bringInCopied(c: AppContainer, at: Long?) {
    if (at != null) c.prefs.setCopiedSeen(at)
    c.copied.address()?.let { c.pendingShare.value = ImportInput.Url(it) }
}

/** A slip of paper on the envelope's flap, for whoever wonders where to begin; drawn on the artwork, in its own pixels. */
private fun DrawScope.startHere(measure: TextMeasurer) {
    val red = Color(0xFFB3321C); val at = Offset(226f, 744f)
    val text = words(measure, "On a website? Start here", 38f, HandFont, FontWeight.SemiBold, red, 360f)
    rotate(-2.6f, at) {
        val w = text.size.width + 44f; val h = 50f; val box = Rect(at.x - w / 2, at.y - h / 2, at.x + w / 2, at.y + h / 2)
        val slip = Path().apply {   // cut with scissors, not with a ruler
            moveTo(box.left + 3f, box.top + 2f); lineTo(box.center.x, box.top - 1f); lineTo(box.right - 2f, box.top + 1f); lineTo(box.right - 6f, box.center.y); lineTo(box.right, box.bottom - 2f)
            lineTo(box.center.x + 20f, box.bottom + 1f); lineTo(box.left, box.bottom - 1f); lineTo(box.left + 5f, box.center.y); close()
        }
        for (i in 1..3) drawPath(Path().apply { addPath(slip, Offset(i * 0.8f, i * 2f)) }, Color(0x24180C00))
        drawPath(slip, Brush.verticalGradient(listOf(Color(0xFFFFFAEE), Color(0xFFF5E8CE)), box.top, box.bottom)); drawPath(slip, Color(0x66B99A62), style = Stroke(1.2f))
        drawText(text, topLeft = Offset(at.x - text.size.width / 2f, at.y - text.size.height / 2f - 1f))
    }
    // a pen stroke from the slip to the globe
    val arrow = Path().apply { moveTo(338f, 770f); cubicTo(352f, 800f, 322f, 830f, 274f, 822f) }
    drawPath(arrow, red, style = Stroke(3.6f, cap = StrokeCap.Round)); drawLine(red, Offset(274f, 822f), Offset(289f, 811f), 3.6f, StrokeCap.Round); drawLine(red, Offset(274f, 822f), Offset(288f, 834f), 3.6f, StrokeCap.Round)
}

/** One quiet line for people who came in by another door although the recipe is on a website. */
@Composable
private fun WebsiteTip(text: String, onAddress: () -> Unit) = InkLink(text, onAddress, Modifier.testTag("use-address"), Glyph.Globe, paperNow.soft, "Opens the page for web addresses", 15.sp)

/** What is still to be finished, if anything: an import nobody looked over, a recipe left open in the editor, or unfinished recipes. */
private class Waiting(val icon: ImageVector, val lead: String, val title: String, val detail: String, val open: () -> Unit)
@Composable
private fun rememberWaiting(c: AppContainer, nav: NavController, before: () -> Unit): Waiting? {
    val arrived by c.importSession.draft.collectAsState(); val open by c.editor.open.collectAsState(); val tick by c.drafts.changes.collectAsState()
    val counted by produceState<Int?>(null, tick) { value = withContext(Dispatchers.IO) { c.drafts.count() } }
    val kept = counted ?: return null   // read in a moment; until then nobody can say whether one thing waits or several
    val o = open?.takeIf { !it.isEmpty }; val a = arrived?.takeIf { o?.isOf(it) != true }
    // one thing opens by itself; with more than one waiting, the page that lists them all is the honest place to land
    val others = kept + (if (a != null && o != null) 1 else 0); val more = if (others > 0) "$others more waiting" else ""
    val all = { before(); nav.navigate(Routes.UNFINISHED) }
    return when {
        a != null -> Waiting(Glyph.Note, "Just brought in", a.recipe.title.ifBlank { "A new recipe" }, more.ifEmpty { "look it over" }, if (others > 0) all else { { before(); nav.navigate(Routes.review()) } })
        o != null -> Waiting(Glyph.Pencil, "Still being written", o.recipe.title.ifBlank { "A new recipe" }, more, if (others > 0) all else { { nav.navigate(Routes.review(o.editId)) } })
        kept > 0 -> Waiting(Glyph.Folder, "To finish", count(kept, "unfinished recipe"), "") { nav.navigate(Routes.UNFINISHED) }
        else -> null
    }
}

@Composable
private fun UrlSheet(start: String, copied: () -> String, onDismiss: () -> Unit, onImport: (String) -> Unit, normalize: (String) -> String?, onBrowse: (String) -> Unit = {}) {
    var url by rememberSaveable { mutableStateOf(start) }
    var error by remember { mutableStateOf<String?>(null) }
    val go: ((String) -> Unit) -> Unit = { f -> normalize(url)?.let(f) ?: run { error = if (url.isBlank()) "Paste or type the address of the recipe’s page first." else "That doesn’t look like a web address." } }
    // one touch: what was copied is pasted and brought in at once
    val paste = { val t = copied(); val a = CopiedLink.addressIn(t) ?: t.takeIf { ' ' !in it }?.let(normalize); if (a != null) { url = a; onImport(a) } else { url = t.take(300); error = if (t.isBlank()) "Nothing is copied yet. Copy the address in your browser first." else "What you copied is not a web address." } }
    PaperSheet("From a website", onDismiss, subtitle = "The easiest way for a recipe you found online: the ingredients, the steps and the photo come along.") {
        PaperField(url, { url = it; error = null }, "Web address of the recipe", example = "https://", error = error, fieldTag = "url-field",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), onDone = { go(onImport) })
        PaintedButton(if (url.isBlank()) "Paste and bring it in" else "Bring in the recipe", { if (url.isBlank()) paste() else go(onImport) }, Modifier.fillMaxWidth().testTag("url-import"), icon = if (url.isBlank()) Glyph.Copies else null)
        Row(Modifier.padding(top = 4.dp)) {
            Ink(Glyph.Share, paperNow.soft, 22.dp, Modifier.padding(top = 1.dp))
            Text("In your browser, open the recipe and tap Share. “Copy link” copies its address. “Import to Touch Recipe” brings the recipe here by itself.", Modifier.weight(1f).padding(start = 12.dp), color = paperNow.soft, fontSize = 15.sp, lineHeight = 21.sp)
        }
        // for sites that only show the recipe in a browser: open the page inside the app and pick what is on screen
        if (url.isNotBlank()) InkLink("Open the page and let me pick the words", { go(onBrowse) }, Modifier.testTag("url-browse"), Glyph.Globe, paperNow.heading)
    }
}

@Composable
private fun TextSheet(copied: () -> String, onDismiss: () -> Unit, onBlank: () -> Unit, onAddress: () -> Unit, onImport: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    PaperSheet("Write or paste a recipe", { if (text.length > 40) asking = true else onDismiss() }) {
        SheetAction(Glyph.Quill, "Fill in a blank recipe card", onBlank, Modifier.testTag("write-blank"), "Title, ingredients and steps, one line at a time")
        BrassRule()
        PaperField(text, { text = it }, "Or paste the words here", example = "Everything at once: title, ingredients, directions. It is sorted for you.", lines = if (largeText) 3 else 6, maxLines = 9, fieldTag = "text-field")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PaintedButton("Paste", { text = copied() }, Modifier.weight(1f), Tone.PAPER, Glyph.Copies)
            PaintedButton("Continue", { onImport(text) }, Modifier.weight(1.2f).testTag("text-import"), enabled = text.isNotBlank())
        }
        if (text.isBlank()) WebsiteTip("Is it on a website? Its web address brings in everything, with the photo.", onAddress)
    }
    if (asking) ConfirmDialog("Close without keeping this text?", "What you pasted or typed here is not a recipe yet.", "Close", destructive = true, onDismiss = { asking = false }, onConfirm = { asking = false; onDismiss() })
}

@Composable
private fun ResultSheet(c: AppContainer, ui: ImportUi, onCancel: () -> Unit, onRetry: () -> Unit, onMend: () -> Unit, onClose: () -> Unit, onPasteInstead: () -> Unit, onContinue: () -> Unit, onDiscard: () -> Unit,
                        onRescue: () -> Unit = {}, onLater: () -> Unit = {}, onOpenPage: (() -> Unit)? = null, onKeepCard: (() -> Unit)? = null, onAddress: (() -> Unit)? = null) {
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
                    SectionHeading(if (ui.offline) "You seem to be offline" else if (ui.blocked) "This page wouldn’t open for us" else "We couldn’t import that", size = 22.sp)
                    Text(ui.message, Modifier.testTag("import-error"), color = p.ink, fontSize = 17.sp, lineHeight = 23.sp)
                    Text("Nothing was saved, and your other recipes are untouched.", color = p.soft, fontSize = 15.sp, lineHeight = 21.sp)
                    if (ui.wrongAddress) PaintedButton("Look at the address", onMend, Modifier.fillMaxWidth().testTag("result-mend"), icon = Glyph.Pencil)
                    else if (ui.retryable) PaintedButton("Try again", onRetry, Modifier.fillMaxWidth(), icon = Glyph.Repeat)
                    // a card is worth keeping even when nothing can read it
                    if (onKeepCard != null) PaintedButton("Keep the picture and type it in", onKeepCard, Modifier.fillMaxWidth().testTag("result-keep-card"), if (ui.retryable) Tone.PAPER else Tone.MAIN, Glyph.Quill)
                    // the page can still be opened on screen and read from there, the way a browser shows it
                    if (onOpenPage != null && !ui.offline && ui.message != WebWords.NO_SITE) PaintedButton(if (ui.wrongAddress) "Open the website and look for it" else "Open the page here and pick the recipe’s words", onOpenPage, Modifier.fillMaxWidth().testTag("result-open-page"), Tone.PAPER, Glyph.Globe)
                    PaintedButton("Paste or type the recipe instead", onPasteInstead, Modifier.fillMaxWidth(), if (ui.retryable || onKeepCard != null) Tone.PAPER else Tone.MAIN)
                    if (onAddress != null) WebsiteTip("Is it on a website? Try its web address.", onAddress)
                    InkLink("Close", onClose, Modifier.align(Alignment.CenterHorizontally), color = p.heading)
                }
                is ImportUi.Done -> Found(c, ui.draft, onContinue, onRescue, onLater, onDiscard, onAddress)
                ImportUi.Idle -> {}
            }
        }
    }
}

/** What an import found, as a small recipe card, with whatever needs a second look said plainly. */
@Composable
private fun ColumnScope.Found(c: AppContainer, d: ImportDraft, onContinue: () -> Unit, onRescue: () -> Unit, onLater: () -> Unit, onDiscard: () -> Unit, onAddress: (() -> Unit)?) {
    val p = paperNow; val r = d.recipe
    val findings = d.warnings.filter { it.severity != Severity.INFO }
    val missing = findings.any { it.field == "ingredients" || it.field == "directions" || it.field == "title" } || d.unplaced.isNotEmpty()
    SectionHeading(if (missing) "This import may be incomplete" else if (d.confidence == Confidence.HIGH) "We found a recipe" else "We found some of a recipe", Modifier.testTag("result-headline"), size = 22.sp)
    val facts = listOfNotNull(count(r.ingredients.count { !it.header }, "ingredient"), count(r.directions.count { !it.header }, "step"), r.servings?.let { "serves $it" })
    Row(Modifier.fillMaxWidth().tornPaper(p.lifted, p.fiber, seed = 9), verticalAlignment = Alignment.CenterVertically) {
        (c.importSession.photoFile ?: d.suggestedPhoto)?.let { f -> PhotoImage(c.photos, f, Modifier.padding(start = 12.dp, top = 12.dp, bottom = 12.dp).size(84.dp).clip(RoundedCornerShape(8.dp)), maxEdge = 400) }
        Column(Modifier.weight(1f).padding(14.dp)) {
            RecipeName(r.title, 20.sp, 25.sp, if (largeText) 6 else 3)
            FactLine(facts, Modifier.padding(top = 3.dp))
        }
    }
    Text(when (d.confidence) {
        Confidence.HIGH -> "This came from the page’s own recipe data, but nothing is read perfectly. Please give it a quick look."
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
    // read from words or a picture, and not surely: a website's own address would have done better
    if (onAddress != null && (missing || d.confidence == Confidence.LOW)) WebsiteTip("Is it on a website? Its web address reads better.", onAddress)
}
