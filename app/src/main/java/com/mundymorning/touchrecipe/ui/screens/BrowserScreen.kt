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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.markup.LiveSelection
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.Palette
import kotlinx.serialization.json.*

/** Messages the page script sends to the app (window.webkit.messageHandlers.trLive on the iPhone; this object on Android). */
class LiveBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    @JavascriptInterface fun post(json: String?) { if (json != null && json.length < 4000) main.post { onMessage(json) } }
}

private const val SHIM = "window.webkit=window.webkit||{};window.webkit.messageHandlers=window.webkit.messageHandlers||{};window.webkit.messageHandlers.trLive={postMessage:function(m){try{TouchRecipeLive.post(JSON.stringify(m));}catch(e){}}};\n"

/**
 * The in-app browser: the page opens inside the app and the person picks the recipe's own words on it, in the five categories, with the same swipes,
 * box tool and category picker as the iPhone's live page (the page script is shared). Nothing is photographed or read by OCR.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(c: AppContainer, nav: NavController) {
    val req by c.browser.request.collectAsState()
    val r = req
    val hadRequest = remember { c.browser.request.value != null }
    if (r == null) { if (!hadRequest) LaunchedEffect(Unit) { nav.goBackOr(Routes.IMPORT) }; return }
    val context = LocalContext.current
    val snack = LocalSnack.current
    var leave by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf(r.url) }
    var canUndo by remember { mutableStateOf(false) }; var canRedo by remember { mutableStateOf(false) }
    var boxOn by remember { mutableStateOf(false) }; var selected by remember { mutableIntStateOf(0) }
    var toast by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    val liveJs = remember { runCatching { context.assets.open("livepage.js").bufferedReader().readText() }.getOrDefault("") }
    LaunchedEffect(toast) { if (toast != null) { kotlinx.coroutines.delay(3500); toast = null } }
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
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { loading = true; canUndo = false; canRedo = false; boxOn = false; selected = 0; if (url != null && url.startsWith("http")) address = url }
                override fun onPageFinished(view: WebView, url: String?) { loading = false; if (liveJs.isNotEmpty()) view.evaluateJavascript(SHIM + liveJs, null) }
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
        val u = c.importer.normalizeUrl(text) ?: ("https://www.google.com/search?q=" + java.net.URLEncoder.encode(text.trim(), "UTF-8"))
        webView.loadUrl(u)
    }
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

    val base = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(base.density, 1f)) {
        Box(Modifier.fillMaxSize().background(Palette.Parchment).statusBarsPadding().navigationBarsPadding().imePadding()) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolIcon(Ic.BACK, "Close the browser", "browser-close", onClick = { leave = true })
                    BasicTextField(address, { address = it }, Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(20.dp)).background(Palette.Cream).border(1.dp, Palette.Brass, RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 10.dp).testTag("browser-address"),
                        singleLine = true, textStyle = TextStyle(fontSize = 15.sp, color = Palette.Ink), cursorBrush = SolidColor(Palette.Forest),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { go(address) }))
                    TextButton({ go(address) }) { Text("Go", color = Palette.Forest, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = Palette.Tomato)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView({ webView }, Modifier.fillMaxSize().testTag("browser-web"))
                    toast?.let { m -> Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).clip(RoundedCornerShape(20.dp)).background(Palette.Ink.copy(alpha = 0.88f)).padding(horizontal = 16.dp, vertical = 8.dp).testTag("browser-toast")) { Text(m, color = Palette.Cream, fontSize = 14.sp) } }
                }
                Row(Modifier.fillMaxWidth().background(Palette.CreamDeep.copy(alpha = 0.9f)).padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    ToolIcon(Ic.BOX, "Box tool", "browser-box", on = boxOn) { js("window.__trLive&&window.__trLive.setBox(!window.__trLive.boxMode)") }
                    ToolIcon(Ic.UNDO, "Undo", "browser-undo", canUndo) { js("window.__trLive&&window.__trLive.undo()") }
                    ToolIcon(Ic.REDO, "Redo", "browser-redo", canRedo) { js("window.__trLive&&window.__trLive.redo()") }
                    Spacer(Modifier.weight(1f))
                    BigButton(if (selected > 0) "Use $selected words" else "Pick the recipe's words", { finish() }, Modifier.testTag("browser-done"), enabled = true)
                }
            }
        }
    }
    if (leave) AlertDialog(onDismissRequest = { leave = false }, title = { Text("Close the browser?") },
        text = { Text(if (r.base != null) "Nothing is saved. You can use the automatic reading of this page instead." else "Nothing is saved.") },
        confirmButton = { TextButton({ leave = false; c.browser.request.value = null; c.importSession.clear(); nav.popBackStack() }) { Text("Close") } },
        dismissButton = { Row { if (r.base != null) TextButton({ leave = false; useAutomatic() }) { Text("Use automatic reading") }; TextButton({ leave = false }) { Text("Stay") } } })
}
