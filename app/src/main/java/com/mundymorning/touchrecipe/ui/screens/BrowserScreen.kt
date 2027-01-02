package com.mundymorning.touchrecipe.ui.screens

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowCompat
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.systemGestureExclusion
import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.importer.WebRecipeExtractor
import com.mundymorning.touchrecipe.core.markup.LiveSelection
import com.mundymorning.touchrecipe.core.model.ImportDraft
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/** Messages the page script sends to the app (window.webkit.messageHandlers.trLive on the iPhone; this object on Android). */
class LiveBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun post(json: String?) { if (json != null && json.length < 4000) main.post { onMessage(json) } }
}

private const val SHIM = "window.webkit=window.webkit||{};window.webkit.messageHandlers=window.webkit.messageHandlers||{};window.webkit.messageHandlers.trLive={postMessage:function(m){try{TouchRecipeLive.post(JSON.stringify(m));}catch(e){}}};\n"

/** The question put to the open page: does it carry a complete recipe in its own data? It answers "yes", "wait" (the website is still making sure that a person is reading) or "". The iPhone app asks the same. */
internal fun hasRecipeScript(context: Context): String = runCatching { context.assets.open("hasrecipe.js").bufferedReader().readText() }.getOrDefault("''")

/** Does the open page speak of ingredients or steps? The pages of a search engine do too, but nobody picks a recipe there. */
private const val TELLS = "(function(){try{if(/(^|\\.)(google|duckduckgo|bing|yahoo|ecosia|startpage)\\.|^search\\./.test(location.hostname))return'';var t=document.body?(document.body.innerText||'').slice(0,60000):'';return /\\b(ingredients?|directions?|instructions?|method|preparation|you.ll need|you will need)\\b/i.test(t)?'yes':'';}catch(e){return'';}})()"

/** A page's own recipe data is good enough to skip picking the words when both halves of the recipe are there. */
internal fun ImportDraft.isWhole() = recipe.title.isNotBlank() && recipe.ingredients.any { !it.header } && recipe.directions.any { !it.header }

/**
 * The in-app browser. When the page carries its recipe as data, one tap brings all of it in. When it does not, the person picks the recipe's own
 * words on the page, in the five categories, with the same swipes, box tool and category picker as the iPhone's live page (the page script is
 * shared). Nothing is photographed or read by OCR.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(c: AppContainer, nav: NavController) {
    val req by c.browser.request.collectAsState()
    val r = req
    val hadRequest = remember { c.browser.request.value != null }
    if (r == null) { if (!hadRequest) LaunchedEffect(Unit) { nav.goBackOr(Routes.IMPORT) }; return }
    val context = LocalContext.current; val scope = rememberCoroutineScope(); val lasting = rememberLastingScope(); val snack = LocalSnack.current; val focus = LocalFocusManager.current
    var leave by remember { mutableStateOf(false) }
    var losing by remember { mutableStateOf<(() -> Unit)?>(null) }   // what was asked for while words are picked that it would lose
    var checking by remember { mutableStateOf(false) }               // the website is making sure that a person is reading
    var address by remember { mutableStateOf(r.url) }
    var canUndo by remember { mutableStateOf(false) }; var canRedo by remember { mutableStateOf(false) }
    var boxOn by remember { mutableStateOf(false) }; var selected by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var page by remember { mutableIntStateOf(0) }           // counts finished pages
    var whole by remember { mutableStateOf(false) }         // this page carries the recipe as data
    var told by remember { mutableStateOf(false) }          // this page tells its recipe in words only, so a finger is going to pick them
    var reading by remember { mutableStateOf(false) }; var tried by remember { mutableStateOf(false) }
    var handing by remember { mutableStateOf(false) }       // the picked words are on their way to the review
    val liveJs = remember { runCatching { context.assets.open("livepage.js").bufferedReader().readText() }.getOrDefault("") }
    val hasRecipe = remember { hasRecipeScript(context) }
    LaunchedEffect(toast) { toast?.let { delay(maxOf(3500L, it.length * 60L)); toast = null } }   // long enough to read it
    fun useAutomatic() { r.base?.let { c.importSession.draft.value = it }; c.browser.request.value = null; nav.popBackStack() }

    val webView = remember {
        WebView(context).apply {
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true
            settings.allowFileAccess = false; settings.allowContentAccess = false; settings.setSupportMultipleWindows(false)
            settings.builtInZoomControls = false; settings.setSupportZoom(false)
            addJavascriptInterface(LiveBridge { m ->
                val o = runCatching { Json.parseToJsonElement(m).jsonObject }.getOrNull() ?: return@LiveBridge
                when (o["type"]?.jsonPrimitive?.contentOrNull) {
                    "say" -> toast = o["text"]?.jsonPrimitive?.contentOrNull?.take(120)
                    "state" -> { canUndo = o["canUndo"]?.jsonPrimitive?.booleanOrNull == true; canRedo = o["canRedo"]?.jsonPrimitive?.booleanOrNull == true
                        boxOn = o["boxMode"]?.jsonPrimitive?.booleanOrNull == true; selected = o["selected"]?.jsonPrimitive?.intOrNull ?: 0 }
                }
            }, "TouchRecipeLive")
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (request.url.scheme !in setOf("http", "https", "about")) return true   // only web pages: never an app link or a file
                    if (selected == 0 || !request.isForMainFrame || !request.hasGesture()) return false
                    losing = { view.loadUrl(request.url.toString()) }; return true
                }
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { loading = true; whole = false; told = false; canUndo = false; canRedo = false; boxOn = false; selected = 0; if (url != null && url.startsWith("http")) address = url }
                override fun onPageFinished(view: WebView, url: String?) { loading = false; page++ }
            }
        }
    }
    DisposableEffect(webView) { onDispose { webView.stopLoading(); webView.removeJavascriptInterface("TouchRecipeLive"); webView.destroy() } }
    LaunchedEffect(r) {
        if (r.html != null) webView.loadDataWithBaseURL(r.url.ifBlank { "https://localhost/" }, r.html, "text/html", "utf-8", null)
        else webView.loadUrl(r.url.ifBlank { "https://www.google.com/" })
    }
    fun js(code: String) = webView.evaluateJavascript(code, null)
    fun go(text: String) {
        focus.clearFocus()
        val u = c.importer.normalizeUrl(text) ?: ("https://www.google.com/search?q=" + java.net.URLEncoder.encode(text.trim(), "UTF-8"))
        val load = { checking = false; webView.loadUrl(u) }
        if (selected > 0) losing = load else load()
    }
    /** Takes the page as it is open here, so a site that shows itself only to a real browser is read just as well. */
    fun bringIn(asked: Boolean) {
        if (reading) return
        reading = true; val at = webView.url?.takeIf { it.startsWith("http") } ?: address
        webView.evaluateJavascript("document.documentElement.outerHTML") { raw ->
            scope.launch {
                val html = withContext(Dispatchers.Default) { runCatching { Json.parseToJsonElement(raw).jsonPrimitive.contentOrNull }.getOrNull() }
                val good = html != null && withContext(Dispatchers.Default) { runCatching { WebRecipeExtractor.extract(html, at).isWhole() }.getOrDefault(false) }
                reading = false
                if (good) { c.pendingShare.value = ImportInput.Page(at, html!!); c.browser.request.value = null; nav.popBackStack() }
                else { whole = false; if (asked) toast = "Only part of the recipe is in the page’s data. Swipe right along its words to pick them." }
            }
        }
    }
    suspend fun ask(code: String): String = suspendCancellableCoroutine { k -> webView.evaluateJavascript(code) { if (k.isActive) k.resume(it.orEmpty()) } }
    LaunchedEffect(page) {
        if (page == 0) return@LaunchedEffect
        var ready = liveJs.isEmpty()
        // many pages add their data a moment after they appear
        for (wait in listOf(0L, 1200L, 2500L)) {
            delay(wait); if (whole) break
            val said = ask(hasRecipe); checking = "wait" in said; if ("yes" in said) whole = true
            // a website that is still making sure that a person is reading is left alone; the page it then shows gets the word picker
            if (!checking && !ready) { ready = true; webView.evaluateJavascript(SHIM + liveJs, null) }
            told = !checking && !whole && "yes" in ask(TELLS)
        }
    }
    LaunchedEffect(whole) { if (whole && r.readIt && !tried) { tried = true; bringIn(false) } }
    /** The recipe made of the words picked so far; null as long as there are none. */
    suspend fun picked(): ImportDraft? {
        val raw = ask("JSON.stringify(window.__trLive ? window.__trLive.result() : null)")
        return LiveSelection.parse(runCatching { Json.parseToJsonElement(raw).jsonPrimitive.contentOrNull }.getOrNull())?.let { LiveSelection.toDraft(it, r.base, c.clock()) }
    }
    /** From here on it waits to be looked over. When the recipe before this one could not be put aside, the picked words stay on the page: then this says false. */
    suspend fun handOver(draft: ImportDraft): Boolean {
        var moved: String? = null
        if (!c.makeRoom(draft.source.url) { moved = it }) { toast = NO_ROOM; return false }
        c.importSession.draft.value = draft; c.browser.request.value = null; nav.popBackStack()
        moved?.let { lasting.launch { snack.say(keptAside(it)) } }
        return true
    }
    fun finish() {
        if (handing) return
        handing = true
        scope.launch { val draft = picked(); if (draft == null) toast = "Nothing is selected yet. Swipe right along the recipe’s words, or use the box tool."; handing = draft != null && handOver(draft) }   // handed over once is enough, however often it is tapped
    }
    val close = { c.browser.request.value = null; nav.popBackStack(); Unit }
    // something else arrives from another app: this page makes room for it, and the words picked here so far wait like every recipe that was brought in
    val share by c.pendingShare.collectAsState()
    LaunchedEffect(share) {
        if (share == null || c.browser.request.value !== r) return@LaunchedEffect
        val draft = if (selected > 0) withTimeoutOrNull(3000) { picked() } else null
        if (draft == null) close() else if (!handOver(draft)) c.pendingShare.value = null
    }
    fun back() { if (webView.canGoBack()) webView.goBack() else if (selected > 0) close() else leave = true }
    BackHandler { if (selected > 0) losing = ::back else back() }
    val picking = !checking && (selected > 0 || boxOn || told && !whole)
    if (picking) EdgesBelongToThePage()

    // the page is kept to its own place: until its first picture is there, a web view paints white wherever it may, also over the address, the Close button and the line that says it is loading
    BrowserFrame(address, { address = it }, { go(address) }, { if (selected > 0) losing = close else leave = true }, loading, toast,
        bar = {
            if (checking) CheckingBar(r.readIt) else BrowserBar(whole && selected == 0, reading, selected, canUndo, canRedo, boxOn, onWhole = { bringIn(true) }, onBox = { js("window.__trLive&&window.__trLive.setBox(!window.__trLive.boxMode)") },
                onUndo = { js("window.__trLive&&window.__trLive.undo()") }, onRedo = { js("window.__trLive&&window.__trLive.redo()") }, onDone = { finish() })
        }) { AndroidView({ webView }, Modifier.fillMaxSize().clipToBounds().then(if (picking) Modifier.systemGestureExclusion() else Modifier).testTag("browser-web")) }

    losing?.let { go -> LosingWords(selected, { losing = null }) { losing = null; go() } }
    if (leave) AlertDialog(onDismissRequest = { leave = false }, title = { Text("Close the browser?") },
        text = { Text(if (r.base != null) "Nothing is saved. You can use the automatic reading of this page instead." else "Nothing is saved.") },
        confirmButton = { TextButton({ leave = false; close() }) { Text("Close") } },
        dismissButton = { Row { if (r.base != null) TextButton({ leave = false; useAutomatic() }) { Text("Use automatic reading") }; TextButton({ leave = false }) { Text("Stay") } } })
}

/** Leaving a page lets go of the words picked on it, so that is asked first. */
@Composable
internal fun LosingWords(words: Int, onStay: () -> Unit, onLeave: () -> Unit) = AlertDialog(onDismissRequest = onStay, title = { Text("Leave this page?") },
    text = { Text(if (words == 1) "The word you picked on it is let go." else "The $words words you picked on it are let go.") },
    confirmButton = { TextButton(onStay, Modifier.testTag("browser-stay")) { Text("Stay") } }, dismissButton = { TextButton(onLeave, Modifier.testTag("browser-leave")) { Text("Leave") } })

/**
 * A finger that picks words starts at the first letter, right where Android's own swipe from the edge means "back". Android leaves the edges to an app
 * only while the thin line at the foot of the screen has stepped aside, so it does where words can be picked and nowhere else: on every other page the
 * swipe goes back. Phones with a Back button keep it. (A phone that has never shown anything in full screen explains that once, by itself.)
 */
@Composable
private fun EdgesBelongToThePage() {
    val view = LocalView.current; val side = WindowInsets.systemGestures.getLeft(LocalDensity.current, LocalLayoutDirection.current)
    var swipes by remember { mutableStateOf(side > 0) }
    if (side > 0 && !swipes) SideEffect { swipes = true }
    DisposableEffect(swipes) {
        val window = generateSequence(view.context) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<android.app.Activity>().firstOrNull()?.window
        val bars = window?.takeIf { swipes }?.let { WindowCompat.getInsetsController(it, view) }
        bars?.apply { systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE; hide(WindowInsetsCompat.Type.navigationBars()) }
        onDispose { bars?.apply { show(WindowInsetsCompat.Type.navigationBars()); systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_DEFAULT } }
    }
}

/** In place of the picking tools while the website itself is still at the door. [byItself]: the recipe is brought in as soon as the page opens. */
@Composable
internal fun CheckingBar(byItself: Boolean) {
    val p = paperNow; var long by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(20_000); long = true }
    Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }.testTag("browser-checking"), verticalAlignment = Alignment.CenterVertically) {
        ArtPiece("brand_sprig", Modifier.width(44.dp))
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Handwritten(if (long) "This is taking long" else "One moment…", size = 22.sp)
            Text(if (long) "If the website asks you to tap a box, tap it. Otherwise open the page in your own browser, copy the recipe’s words, and paste them here."
                else "The website is making sure that a person is reading." + if (byItself) " Then the recipe comes in by itself." else "", color = p.ink, fontSize = 15.sp, lineHeight = 20.sp)
        }
    }
}

/** The browser's own controls keep a size that leaves the page its room; the page has its own letters. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BrowserFrame(address: String, onAddress: (String) -> Unit, onGo: () -> Unit, onClose: () -> Unit, loading: Boolean, toast: String?, bar: @Composable () -> Unit, page: @Composable () -> Unit) {
    val p = paperNow; val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(base.density, base.fontScale.coerceAtMost(1.35f))) {
        Column(Modifier.fillMaxSize().paper(p.page).semantics { paneTitle = "Website" }.windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).imePadding()) {
            Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 8.dp, top = 5.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SealButton(Glyph.Close, "Close the browser", onClose, Modifier.testTag("browser-close"), size = 46.dp)
                Row(Modifier.weight(1f).heightIn(min = 46.dp).clip(RoundedCornerShape(23.dp)).background(p.lifted).border(1.dp, p.rule.copy(alpha = 0.7f), RoundedCornerShape(23.dp)).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicTextField(address, onAddress, Modifier.weight(1f).padding(vertical = 11.dp).semantics { contentDescription = "Search or web address" }.testTag("browser-address"), singleLine = true,
                        textStyle = TextStyle(fontSize = 15.sp, color = p.ink), cursorBrush = SolidColor(p.accent), decorationBox = { field -> Box { if (address.isEmpty()) Text("Search, or type an address", color = p.soft, fontSize = 15.sp, maxLines = 1); field() } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { onGo() }))
                    IconButtonBox("Go", Glyph.Forward, p.accent, iconSize = 22.dp, modifier = Modifier.testTag("browser-go")) { onGo() }
                }
            }
            Box(Modifier.fillMaxWidth().height(3.dp).background(p.rule.copy(alpha = 0.35f))) { if (loading) LinearProgressIndicator(Modifier.fillMaxSize(), color = p.accent, trackColor = p.line) }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                page()
                toast?.let { m -> Text(m, Modifier.align(Alignment.TopCenter).padding(12.dp).clip(RoundedCornerShape(16.dp)).background(p.green).padding(horizontal = 16.dp, vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("browser-toast"), color = p.onGreen, fontSize = 15.sp, lineHeight = 20.sp) }
            }
            // the line at the foot of the screen may have stepped aside; its room stays free, so nothing moves and no button lies on the phone's own swipe
            PinnedBar { Box(Modifier.windowInsetsPadding(WindowInsets.navigationBarsIgnoringVisibility.exclude(WindowInsets.navigationBars).only(WindowInsetsSides.Bottom)), contentAlignment = Alignment.TopCenter) { bar() } }
        }
    }
}

@Composable
internal fun BrowserBar(whole: Boolean, reading: Boolean, selected: Int, canUndo: Boolean, canRedo: Boolean, boxOn: Boolean, onWhole: () -> Unit, onBox: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onDone: () -> Unit) {
    val p = paperNow
    val words: @Composable (Modifier) -> Unit = { m -> Column(m) {
        Text(if (reading) "Reading the recipe…" else "Recipe found", Modifier.wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp)
        if (!reading) Text("Or swipe right along words to pick them.", color = p.soft, fontSize = 13.sp, lineHeight = 17.sp)
    } }
    val button: @Composable (Modifier) -> Unit = { m -> PaintedButton("Bring it in", onWhole, m.testTag("browser-recipe"), enabled = !reading, minHeight = 50.dp, fontSize = 17.sp) }
    if ((whole || reading) && largeText) Column(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp).testTag("browser-whole"), verticalArrangement = Arrangement.spacedBy(7.dp)) { words(Modifier.fillMaxWidth()); button(Modifier.fillMaxWidth()) }
    else if (whole || reading) Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp).testTag("browser-whole"), verticalAlignment = Alignment.CenterVertically) {
        ArtPiece("brand_sprig", Modifier.width(44.dp)); words(Modifier.weight(1f).padding(horizontal = 11.dp)); button(Modifier)
    } else Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolIcon(Ic.BOX, "Box tool", "browser-box", on = boxOn, onClick = onBox)
        ToolIcon(Ic.UNDO, "Undo", "browser-undo", canUndo, onClick = onUndo)
        ToolIcon(Ic.REDO, "Redo", "browser-redo", canRedo, onClick = onRedo)
        PaintedButton(if (selected > 0) "Use $selected words" else "Pick the words", onDone, Modifier.weight(1f).padding(start = 8.dp).testTag("browser-done"), if (selected > 0) Tone.MAIN else Tone.PAPER, minHeight = 50.dp, fontSize = 17.sp)
    }
}
