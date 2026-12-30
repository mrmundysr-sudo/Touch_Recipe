package com.mundymorning.touchrecipe.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.BrowserRequest
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.ImportFailure
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.ArtScreen
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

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

@OptIn(ExperimentalMaterial3Api::class)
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

    val draftTick by c.drafts.changes.collectAsState()
    val draftCount = remember(draftTick) { c.drafts.count() }
    // the word-by-word review ("Pick the words") is its own page: go there while an import waits for it, and take its result back
    val markupReq by c.markup.request.collectAsState()
    val browserReq by c.browser.request.collectAsState()
    val sessionDraft by c.importSession.draft.collectAsState()
    LaunchedEffect(markupReq, browserReq, sessionDraft, ui) {
        val cur = ui
        if (markupReq != null) { if (nav.currentDestination?.route != Routes.MARKUP) nav.navigate(Routes.MARKUP) }
        else if (browserReq != null) { if (nav.currentDestination?.route != Routes.BROWSER) nav.navigate(Routes.BROWSER) }
        else if (cur is ImportUi.Working && (cur.message == MARKUP_WAIT || cur.message == BROWSER_WAIT)) vm.ui.value = sessionDraft?.let { ImportUi.Done(it) } ?: ImportUi.Idle
    }
    LaunchedEffect(share) { share?.let { vm.start(it); resultOpen = true; c.pendingShare.value = null } }
    LaunchedEffect(ui) { if (ui !is ImportUi.Idle) resultOpen = true }

    // pictures of a recipe: several can be chosen from the gallery at once, and the camera adds one page at a time
    var cameraPages by remember { mutableStateOf(listOf<android.net.Uri>()) }
    val pickers = rememberPageImagePickers(onGallery = { uris -> vm.start(if (uris.size == 1) ImportInput.Image(uris[0]) else ImportInput.Images(uris)) }, onCamera = { cameraPages = cameraPages + it }, onError = { scope.launch { snack.showSnackbar(it) } })
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val types = uris.map { c.context.contentResolver.getType(it) }
        if (uris.size > 1) {
            // several files: pictures together are the pages of one recipe; anything else is one file at a time
            if (types.all { it?.startsWith("image/") == true }) vm.start(ImportInput.Images(uris))
            else scope.launch { snack.showSnackbar("Choose several pictures together, or one PDF or file at a time.") }
        }
        else uris.firstOrNull()?.let { uri -> vm.start(c.context.contentResolver.getType(uri).let { t -> if (t == "application/pdf") ImportInput.Pdf(uri) else if (t?.startsWith("image/") == true) ImportInput.Image(uri) else ImportInput.File(uri, t) }) }
    }

    ArtScreen("import", "Import Recipe", safe = 0.014f..0.968f, onTarget = { id ->
        when (id) {
            "back" -> nav.goBackOr(Routes.HUB)
            "url" -> urlSheet = true
            "text" -> textSheet = true
            "scan" -> scanSheet = true
            "file" -> filePicker.launch(arrayOf("application/pdf", "image/*", "text/plain", "text/html"))
            "share" -> shareHelp = true
            "browse" -> { vm.openBrowser(BrowserRequest("")); resultOpen = true }   // the in-app browser: find the recipe, then pick its words on the page
        }
    }) {
        // coded status bar over the baked footer: an import in progress, else saved unfinished recipes; hidden when there is neither
        val waiting = c.importSession.draft.collectAsState().value != null
        if (waiting || draftCount > 0) {
            val label = if (waiting) "Recipe waiting \u00B7 Continue to Review \u203A" else "$draftCount unfinished ${if (draftCount == 1) "recipe" else "recipes"} \u00B7 Open \u203A"
            Box(Modifier.region(com.mundymorning.touchrecipe.ui.art.NRect(0.08f, 0.915f, 0.84f, 0.07f)).clip(androidx.compose.foundation.shape.RoundedCornerShape(50)).background(androidx.compose.ui.graphics.Color(0xFFFBF4E6))
                .border(1.5.dp, com.mundymorning.touchrecipe.ui.theme.Palette.Forest, androidx.compose.foundation.shape.RoundedCornerShape(50))
                .clickable(onClickLabel = if (waiting) "Continues to Review" else "Opens Unfinished Recipes", role = Role.Button) {
                    if (waiting) { vm.keepUnplaced(); nav.navigate(Routes.review()) } else nav.navigate(Routes.UNFINISHED)
                }.testTag("waiting-bar"), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, color = com.mundymorning.touchrecipe.ui.theme.Palette.Forest, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
                    if (waiting && draftCount > 0) Text("$draftCount saved unfinished", color = com.mundymorning.touchrecipe.ui.theme.Palette.Ink, fontSize = 11.sp, maxLines = 1)
                }
            }
        }
    }

    if (urlSheet) UrlSheet(clipboardText = { clipboard.getText()?.text.orEmpty() }, onDismiss = { urlSheet = false }, onImport = { urlSheet = false; vm.start(ImportInput.Url(it)) }, normalize = c.importer::normalizeUrl,
        onBrowse = { u -> urlSheet = false; vm.openBrowser(BrowserRequest(u)) })
    if (textSheet) TextSheet(clipboardText = { clipboard.getText()?.text.orEmpty() }, onDismiss = { textSheet = false }, onImport = { textSheet = false; vm.start(c.importer.classify(it).let { i -> if (i is ImportInput.Url) ImportInput.Text(it) else i }) })
    if (cameraPages.isNotEmpty()) AlertDialog(onDismissRequest = { cameraPages = emptyList() }, title = { Text(if (cameraPages.size == 1) "Page 1 taken" else "${cameraPages.size} pages taken") },
        text = { Text("Add another page if the recipe goes on, or read what you have. The pages are read as one recipe, in the order taken.") },
        confirmButton = { TextButton({ val p = cameraPages; cameraPages = emptyList(); vm.start(if (p.size == 1) ImportInput.Image(p[0]) else ImportInput.Images(p)) }, Modifier.testTag("camera-read")) { Text(if (cameraPages.size == 1) "Read it" else "Read ${cameraPages.size} pages") } },
        dismissButton = { Row { TextButton({ pickers.camera() }, Modifier.testTag("camera-add")) { Text("Add another page") }; TextButton({ cameraPages = emptyList() }) { Text("Discard") } } })
    if (scanSheet) ModalBottomSheet({ scanSheet = false }) {
        Column(Modifier.padding(20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Scan a recipe", style = MaterialTheme.typography.headlineSmall)
            Text("Take a clear, well-lit photo of a cookbook page or recipe card, or choose several photos for a recipe that runs over more than one page. Touch Recipe opens your camera app, then reads the text on this device. The photo isn't uploaded anywhere. Handwriting and busy layouts may need corrections.")
            BigButton("Take a photo", { scanSheet = false; pickers.camera() }, Modifier.fillMaxWidth())
            BigButton("Choose photos", { scanSheet = false; pickers.gallery() }, Modifier.fillMaxWidth(), primary = false)
            TextButton({ scanSheet = false; textSheet = true }, Modifier.fillMaxWidth()) { Text("Type or paste instead") }
        }
    }
    if (shareHelp) ModalBottomSheet({ shareHelp = false }) {
        Column(Modifier.padding(20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Share to Touch Recipe", style = MaterialTheme.typography.headlineSmall)
            Text("From your browser or any app: tap Share, then choose “Import to Touch Recipe”. The link or text arrives here, ready for you to review before anything is saved.")
            Text("Photos and PDFs you share from your gallery or Files app work the same way.")
            BigButton("Got it", { shareHelp = false }, Modifier.fillMaxWidth())
        }
    }
    if (resultOpen && ui !is ImportUi.Idle) ResultSheet(ui, onCancel = { vm.cancel(); resultOpen = false }, onRetry = vm::retry,
        onClose = { resultOpen = false; vm.dismiss() }, onPasteInstead = { resultOpen = false; vm.dismiss(); textSheet = true },
        onContinue = { resultOpen = false; vm.keepUnplaced(); nav.navigate(Routes.review()) }, onDiscard = { resultOpen = false; vm.discard() },
        onRescue = { resultOpen = false; draftFromImport(c)?.let { d -> vm.discard(); nav.navigate(Routes.rescue(d.id)) } },
        onLater = { resultOpen = false; if (draftFromImport(c) != null) { vm.discard(); scope.launch { snack.say("Kept in Unfinished Recipes") } } },
        onOpenPage = vm.lastUrl?.let { u -> { resultOpen = false; vm.openBrowser(BrowserRequest(u)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UrlSheet(clipboardText: () -> String, onDismiss: () -> Unit, onImport: (String) -> Unit, normalize: (String) -> String?, onBrowse: (String) -> Unit = {}) {
    var url by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    ModalBottomSheet(onDismiss) {
        Column(Modifier.padding(20.dp).padding(bottom = 20.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Paste Recipe URL", style = MaterialTheme.typography.headlineSmall)
            Text("Touch Recipe will fetch this one page from the internet and look for the recipe. Nothing else is sent.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(url, { url = it; error = null }, Modifier.fillMaxWidth().testTag("url-field"), label = { Text("Recipe web address") }, singleLine = true, isError = error != null,
                supportingText = { error?.let { Text(it) } },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = androidx.compose.ui.text.input.ImeAction.Go),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onGo = { normalize(url)?.let(onImport) ?: run { error = "That doesn't look like a web address." } }))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Paste from clipboard", { url = clipboardText().trim(); error = null }, Modifier.weight(1f), primary = false)
                BigButton("Import", { normalize(url)?.let(onImport) ?: run { error = "That doesn't look like a web address." } }, Modifier.weight(1f).testTag("url-import"))
            }
            // for sites that only show the recipe in a browser: open the page inside the app and import what is on screen
            BigButton("Skip the check and pick the recipe's words on the page", { normalize(url)?.let(onBrowse) ?: run { error = "That doesn't look like a web address." } }, Modifier.fillMaxWidth().testTag("url-browse"), primary = false)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TextSheet(clipboardText: () -> String, onDismiss: () -> Unit, onImport: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(20.dp).padding(bottom = 20.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Paste or type a recipe", style = MaterialTheme.typography.headlineSmall)
            Text("Paste a recipe from anywhere, or type one in. Headings such as Ingredients and Directions help; you can fix everything on the next screen.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 320.dp).testTag("text-field"), label = { Text("Recipe text") })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BigButton("Paste from clipboard", { text = clipboardText() }, Modifier.weight(1f), primary = false)
                BigButton("Continue", { onImport(text) }, Modifier.weight(1f).testTag("text-import"), enabled = text.isNotBlank())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultSheet(ui: ImportUi, onCancel: () -> Unit, onRetry: () -> Unit, onClose: () -> Unit, onPasteInstead: () -> Unit, onContinue: () -> Unit, onDiscard: () -> Unit,
                        onRescue: () -> Unit = {}, onLater: () -> Unit = {}, onOpenPage: (() -> Unit)? = null) {
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(20.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }.testTag("import-result"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (ui) {
                is ImportUi.Working -> {
                    Text("Importing…", style = MaterialTheme.typography.headlineSmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(ui.message, Modifier.testTag("import-status"))
                    BigButton("Cancel", onCancel, Modifier.fillMaxWidth(), primary = false)
                }
                is ImportUi.Failed -> {
                    Text(if (ui.offline) "You seem to be offline" else if (ui.blocked) "This page wouldn't open for us" else "We couldn't import that", style = MaterialTheme.typography.headlineSmall)
                    Text(ui.message, Modifier.testTag("import-error"))
                    Text("Nothing was saved. Your other recipes are untouched.", style = MaterialTheme.typography.bodySmall)
                    if (ui.retryable) BigButton("Try again", onRetry, Modifier.fillMaxWidth())
                    // the page can still be opened on screen and read from there, the way a browser shows it
                    if (onOpenPage != null && !ui.offline) BigButton("Open the page here and pick the recipe's words", onOpenPage, Modifier.fillMaxWidth().testTag("result-open-page"), primary = false)
                    BigButton("Paste or type the recipe instead", onPasteInstead, Modifier.fillMaxWidth(), primary = !ui.retryable)
                    TextButton(onClose, Modifier.fillMaxWidth()) { Text("Close") }
                }
                is ImportUi.Done -> {
                    val d = ui.draft; val r = d.recipe
                    val findings = d.warnings.filter { it.severity != Severity.INFO }
                    val missing = findings.any { it.field == "ingredients" || it.field == "directions" || it.field == "title" } || d.unplaced.isNotEmpty()
                    Text(if (missing) "This import may be incomplete" else if (d.confidence == Confidence.HIGH) "We found a recipe" else "We found some of a recipe", Modifier.testTag("result-headline"), style = MaterialTheme.typography.headlineSmall)
                    Text(r.title.ifBlank { "Untitled recipe" }, style = MaterialTheme.typography.titleLarge)
                    Text("${r.ingredients.count { !it.header }} ingredients · ${r.directions.count { !it.header }} directions" + (r.servings?.let { " · serves $it" } ?: ""))
                    Text(when (d.confidence) {
                        Confidence.HIGH -> "This came from the page's own recipe data, but extraction is never perfect. Please give it a quick check."
                        Confidence.MEDIUM -> "Some parts were interpreted automatically. Please check the details before saving."
                        Confidence.LOW -> "This was guessed from text or layout, so mistakes are likely. Please check carefully; everything can be edited."
                    }, style = MaterialTheme.typography.bodyMedium)
                    if (findings.isNotEmpty()) Text("Please check:", style = MaterialTheme.typography.titleSmall)
                    findings.forEach { Text("⚠ ${it.message}", Modifier.testTag("result-finding"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
                    if (d.unplaced.isNotEmpty()) {
                        Text("Found in the original but not placed (${d.unplaced.size}):", style = MaterialTheme.typography.titleSmall)
                        Column(Modifier.testTag("result-unplaced")) {
                            d.unplaced.take(12).forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                            if (d.unplaced.size > 12) Text("…and ${d.unplaced.size - 12} more", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("These lines will be added to the recipe's notes so nothing is lost. You can move or delete them on the next screen.", style = MaterialTheme.typography.bodySmall)
                    }
                    d.warnings.filter { it.severity == Severity.INFO && (it.field == "ingredients" || it.field == "directions" || (it.field == "photo" && !it.message.startsWith("No photo"))) }.forEach { Text(it.message, style = MaterialTheme.typography.bodySmall) }
                    BigButton("Continue to Review", onContinue, Modifier.fillMaxWidth().testTag("result-continue"))
                    BigButton("Compare with the original (Recipe Rescue)", onRescue, Modifier.fillMaxWidth().testTag("result-rescue"), primary = false)
                    BigButton("Save for later", onLater, Modifier.fillMaxWidth().testTag("result-later"), primary = false)
                    TextButton(onDiscard, Modifier.fillMaxWidth()) { Text("Discard this import") }
                }
                ImportUi.Idle -> {}
            }
        }
    }
}
