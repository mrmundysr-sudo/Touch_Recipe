package com.mundymorning.touchrecipe.ui.screens

import android.annotation.SuppressLint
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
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
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*

/** Messages the page script sends to the app (window.webkit.messageHandlers.trLive on the iPhone; this object on Android). */
class LiveBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun post(json: String?) { if (json != null && json.length < 4000) main.post { onMessage(json) } }
}

private const val SHIM = "window.webkit=window.webkit||{};window.webkit.messageHandlers=window.webkit.messageHandlers||{};window.webkit.messageHandlers.trLive={postMessage:function(m){try{TouchRecipeLive.post(JSON.stringify(m));}catch(e){}}};\n"

/** Whether the open page carries a complete recipe in its own data, the way most recipe sites do for search engines. Answers "yes" or "". */
internal const val HAS_RECIPE = """(function(){try{var s=document.querySelectorAll('script[type*="ld+json"]');for(var i=0;i<s.length;i++){if(/"@type"\s*:\s*(\[[^\]]*)?"Recipe"/.test(s[i].textContent))return 'yes';}return document.querySelector('[itemtype*="schema.org/Recipe"]')?'yes':'';}catch(e){return ''}})()"""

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
    val context = LocalContext.current; val scope = rememberCoroutineScope(); val focus = LocalFocusManager.current
    var leave by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(r.url) }
    var canUndo by remember { mutableStateOf(false) }; var canRedo by remember { mutableStateOf(false) }
    var boxOn by remember { mutableStateOf(false) }; var selected by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var page by remember { mutableIntStateOf(0) }           // counts finished pages
    var whole by remember { mutableStateOf(false) }         // this page carries the recipe as data
    var reading by remember { mutableStateOf(false) }; var tried by remember { mutableStateOf(false) }
    val liveJs = remember { runCatching { context.assets.open("livepage.js").bufferedReader().readText() }.getOrDefault("") }
    LaunchedEffect(toast) { if (toast != null) { delay(3500); toast = null } }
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
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme !in setOf("http", "https", "about")   // only web pages: never an app link or a file
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { loading = true; whole = false; canUndo = false; canRedo = false; boxOn = false; selected = 0; if (url != null && url.startsWith("http")) address = url }
                override fun onPageFinished(view: WebView, url: String?) { loading = false; page++; if (liveJs.isNotEmpty()) view.evaluateJavascript(SHIM + liveJs, null) }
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
        webView.loadUrl(u)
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
    LaunchedEffect(page) {
        if (page == 0) return@LaunchedEffect
        // many pages add their data a moment after they appear
        for (wait in listOf(0L, 1200L, 2500L)) { delay(wait); if (whole) break; webView.evaluateJavascript(HAS_RECIPE) { if (it?.contains("yes") == true) whole = true } }
    }
    LaunchedEffect(whole) { if (whole && r.readIt && !tried) { tried = true; bringIn(false) } }
    fun finish() {
        webView.evaluateJavascript("JSON.stringify(window.__trLive ? window.__trLive.result() : null)") { raw ->
            val json = runCatching { Json.parseToJsonElement(raw).jsonPrimitive.contentOrNull }.getOrNull()
            val res = LiveSelection.parse(json)
            val draft = res?.let { LiveSelection.toDraft(it, r.base, c.clock()) }
            if (draft == null) toast = "Nothing is selected yet. Swipe right along the recipe's words, or use the box tool."
            else { c.importSession.draft.value = draft; c.browser.request.value = null; nav.popBackStack() }
        }
    }
    BackHandler { if (webView.canGoBack()) webView.goBack() else leave = true }

    BrowserFrame(address, { address = it }, { go(address) }, { leave = true }, loading, toast,
        bar = {
            BrowserBar(whole && selected == 0, reading, selected, canUndo, canRedo, boxOn, onWhole = { bringIn(true) }, onBox = { js("window.__trLive&&window.__trLive.setBox(!window.__trLive.boxMode)") },
                onUndo = { js("window.__trLive&&window.__trLive.undo()") }, onRedo = { js("window.__trLive&&window.__trLive.redo()") }, onDone = { finish() })
        }) { AndroidView({ webView }, Modifier.fillMaxSize().testTag("browser-web")) }

    if (leave) AlertDialog(onDismissRequest = { leave = false }, title = { Text("Close the browser?") },
        text = { Text(if (r.base != null) "Nothing is saved. You can use the automatic reading of this page instead." else "Nothing is saved.") },
        confirmButton = { TextButton({ leave = false; c.browser.request.value = null; nav.popBackStack() }) { Text("Close") } },
        dismissButton = { Row { if (r.base != null) TextButton({ leave = false; useAutomatic() }) { Text("Use automatic reading") }; TextButton({ leave = false }) { Text("Stay") } } })
}

/** The browser's own controls keep a size that leaves the page its room; the page has its own letters. */
@Composable
private fun BrowserFrame(address: String, onAddress: (String) -> Unit, onGo: () -> Unit, onClose: () -> Unit, loading: Boolean, toast: String?, bar: @Composable () -> Unit, page: @Composable () -> Unit) {
    val p = paperNow; val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(base.density, base.fontScale.coerceAtMost(1.35f))) {
        Column(Modifier.fillMaxSize().paper(p.page).windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).imePadding()) {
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
            PinnedBar { bar() }
        }
    }
}

@Composable
internal fun BrowserBar(whole: Boolean, reading: Boolean, selected: Int, canUndo: Boolean, canRedo: Boolean, boxOn: Boolean, onWhole: () -> Unit, onBox: () -> Unit, onUndo: () -> Unit, onRedo: () -> Unit, onDone: () -> Unit) {
    val p = paperNow
    if (whole || reading) Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 9.dp).testTag("browser-whole"), verticalAlignment = Alignment.CenterVertically) {
        ArtPiece("brand_sprig", Modifier.width(44.dp))
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(if (reading) "Reading the recipe…" else "Recipe found", Modifier.wholeWords(), color = p.heading, fontFamily = DisplayFont, fontWeight = FontWeight.Bold, fontSize = 17.sp, lineHeight = 21.sp)
            if (!reading) Text("Or swipe right along words to pick them.", color = p.soft, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        PaintedButton("Bring it in", onWhole, Modifier.testTag("browser-recipe"), enabled = !reading, minHeight = 50.dp, fontSize = 17.sp)
    } else Row(Modifier.widthIn(max = 640.dp).fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        ToolIcon(Ic.BOX, "Box tool", "browser-box", on = boxOn, onClick = onBox)
        ToolIcon(Ic.UNDO, "Undo", "browser-undo", canUndo, onClick = onUndo)
        ToolIcon(Ic.REDO, "Redo", "browser-redo", canRedo, onClick = onRedo)
        PaintedButton(if (selected > 0) "Use $selected words" else "Pick the words", onDone, Modifier.weight(1f).padding(start = 8.dp).testTag("browser-done"), if (selected > 0) Tone.MAIN else Tone.PAPER, minHeight = 50.dp, fontSize = 17.sp)
    }
}
