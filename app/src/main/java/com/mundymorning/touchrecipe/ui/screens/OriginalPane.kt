package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.ImageLoader
import com.mundymorning.touchrecipe.data.PdfPages
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.components.toggleable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive

// ---------------------------------------------------------------------------------------------------------------------
// The original: the page, picture or PDF a recipe came from, and the words read from it
// ---------------------------------------------------------------------------------------------------------------------

/** Reads the text currently selected in the page. The value arrives as a JSON string literal. */
private fun WebView.selectedText(onText: (String) -> Unit) {
    evaluateJavascript("(function(){var s=window.getSelection();return s?s.toString():'';})()") { v ->
        onText(runCatching { (Json.parseToJsonElement(v ?: "\"\"") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty() }.getOrDefault(""))
    }
}

/** The picture lying on the page. Two fingers (or a double tap) bring it closer around the spot that is touched; it can be moved, but never pushed out of sight. */
@Composable
internal fun ZoomableImage(bmp: Bitmap, pins: List<HelpNote>, modifier: Modifier, onLongPress: ((Float, Float) -> Unit)?, name: String = "The original") {
    BoxWithConstraints(modifier.clipToBounds().paper(paperNow.page), contentAlignment = Alignment.TopCenter) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val tall = w * bmp.height / bmp.width.coerceAtLeast(1)
        val top = ((h - tall) / 2f).coerceAtLeast(0f); val centre = Offset(w / 2f, top + tall / 2f)
        var scale by remember(bmp) { mutableFloatStateOf(1f) }
        var offset by remember(bmp) { mutableStateOf(Offset.Zero) }
        fun within(o: Offset, k: Float): Offset {
            val x = (k - 1f) * w / 2f; val half = tall * k / 2f
            return Offset(o.x.coerceIn(-x, x), if (tall * k <= h) 0f else o.y.coerceIn(minOf(h - centre.y - half, half - centre.y), half - centre.y))
        }
        val density = LocalDensity.current
        fun zoomTo(k: Float, at: Offset) { val from = at - centre; offset = within(from - (from - offset) * (k / scale), k); scale = k }
        // the picture lies inside the box that feels the two fingers, so both get to see every touch
        Box(Modifier.fillMaxSize().pointerInput(bmp, w, h) {
            detectTransformGestures { at, pan, zoom, _ -> zoomTo((scale * zoom).coerceIn(1f, 6f), at); offset = within(offset + pan, scale) }
        }.semantics {
            stateDescription = if (scale > 1f) "Enlarged" else "Whole picture"
            customActions = listOf(CustomAccessibilityAction(if (scale > 1f) "Show the whole picture" else "Look closer") { zoomTo(if (scale > 1f) 1f else 2.5f, centre); true })
        }.testTag("orig-zoom"), contentAlignment = Alignment.TopCenter) { Box(
            Modifier.offset { androidx.compose.ui.unit.IntOffset(0, top.toInt()) }.requiredSize(with(density) { w.toDp() }, with(density) { tall.toDp() })
                .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y; shadowElevation = 5.dp.toPx() }.border(1.dp, paperNow.rule.copy(alpha = 0.45f))
                .pointerInput(bmp, onLongPress, w, h) {
                    detectTapGestures(
                        onDoubleTap = { p -> zoomTo(if (scale > 1f) 1f else 2.5f, Offset(centre.x + (p.x - w / 2f) * scale, centre.y + (p.y - tall / 2f) * scale) + offset) },
                        onLongPress = { p -> onLongPress?.invoke((p.x / size.width).coerceIn(0f, 1f), (p.y / size.height).coerceIn(0f, 1f)) },
                    )
                },
        ) {
            Image(bmp.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            pins.forEachIndexed { i, n ->
                QuestionMark(Modifier.align(BiasAlignment((n.x ?: 0.5f) * 2f - 1f, (n.y ?: 0.5f) * 2f - 1f)).semantics { contentDescription = "Question ${i + 1}: ${n.text}" })
            }
        } }
    }
}

/** What is shown and picked in the original. The pane that shows it and the bar that sends it across share this. */
@Stable
class OriginalState(tab: Int, picked: Set<Int>, editFirst: Boolean) {
    /** 0 is the page or picture itself, 1 the words read from it. */
    var tab by mutableIntStateOf(tab)
    var picked by mutableStateOf(picked)
    var editFirst by mutableStateOf(editFirst)
    internal var web by mutableStateOf<WebView?>(null)
}

@Composable
fun rememberOriginalState(c: AppContainer, source: OriginalSource): OriginalState = rememberSaveable(saver = listSaver({ listOf(it.tab, it.editFirst, it.picked.toIntArray()) }, { OriginalState(it[0] as Int, (it[2] as IntArray).toSet(), it[1] as Boolean) })) {
    val visual = c.hasVisual(source)
    OriginalState(if (visual && (source.kind == SourceKind.IMAGE || source.kind == SourceKind.PDF || source.lines.isEmpty())) 0 else 1, emptySet(), source.kind == SourceKind.IMAGE)
}
private fun AppContainer.hasVisual(source: OriginalSource) = source.files.any { originals.exists(it) } || (source.kind == SourceKind.WEB && source.url != null)

/** A small slip that floats over a picture. */
@Composable
private fun FloatingSlip(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) =
    Row(modifier.shadow(4.dp, RoundedCornerShape(24.dp)).clip(RoundedCornerShape(24.dp)).background(paperNow.card).border(1.dp, paperNow.rule.copy(alpha = 0.7f), RoundedCornerShape(24.dp)), verticalAlignment = Alignment.CenterVertically, content = content)

/** A heading with its choices beside it. Without room for both it stands above them ([above]) or steps aside: next to the recipe the picture needs the height, and the choices speak for themselves. */
@Composable
private fun HeadBeside(title: String, above: Boolean, choices: @Composable RowScope.() -> Unit) = Layout({
    Text(title, Modifier.semantics { heading() }, style = paneHead)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = choices)
}, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) { (head, row), room ->
    val loose = room.copy(minWidth = 0, minHeight = 0); val r = row.measure(loose); val left = room.maxWidth - r.width - 8.dp.roundToPx(); val beside = head.maxIntrinsicWidth(Constraints.Infinity) <= left
    val h = if (beside) head.measure(loose.copy(maxWidth = left)) else if (above) head.measure(loose) else null; val high = h?.height ?: 0
    layout(room.maxWidth, if (beside) maxOf(high, r.height) else high + r.height) {
        h?.place(0, if (beside) (maxOf(high, r.height) - high) / 2 else 0); r.place(if (h == null || !beside) 0 else room.maxWidth - r.width, if (beside) (maxOf(high, r.height) - r.height) / 2 else high)
    }
}

/**
 * Shows the original: the page, PDF or photo itself, and the text read from it as lines that can be picked when [picking] is on.
 * The picture gets the whole pane; what can be done with it sits on small slips over its lower edge.
 */
@Composable
fun OriginalPane(
    c: AppContainer, source: OriginalSource, helpNotes: List<HelpNote>, state: OriginalState, modifier: Modifier = Modifier, picking: Boolean = false,
    onAskAbout: ((Int, Float, Float) -> Unit)? = null, onReadPage: ((String, String?) -> Unit)? = null,
    onEditSource: ((OriginalSource) -> Unit)? = null, onCover: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snack = LocalSnack.current
    val lines = remember(source.text) { source.lines }
    val hasVisual = c.hasVisual(source)
    var page by rememberSaveable { mutableIntStateOf(0) }
    var savedCopy by rememberSaveable { mutableStateOf(source.url == null) }
    var showCleaned by rememberSaveable { mutableStateOf(true) }
    var tools by remember { mutableStateOf(false) }
    var hint by rememberSaveable { mutableStateOf(true) }
    var cropPage by remember { mutableStateOf<Bitmap?>(null) }      // the photo as taken, opened for marking the card's corners
    var cropDish by remember { mutableStateOf<Bitmap?>(null) }      // the page as shown, opened for cutting out the dish photo
    var confirmReread by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }

    val p = paperNow
    Column(modifier.paper(p.card)) {
        HeadBeside(if (picking) "The original" else when (source.kind) { SourceKind.WEB -> "As it was on the web"; SourceKind.PDF -> "The PDF it came from"; SourceKind.IMAGE -> if (source.files.size > 1) "The original pages" else "The original"; else -> "The words it came from" }, above = !picking) {
            if (hasVisual) Chip(when (source.kind) { SourceKind.WEB -> "Page"; SourceKind.PDF -> "PDF"; else -> "Picture" }, state.tab == 0, { state.tab = 0 }, Modifier.testTag("orig-tab-visual"))
            Chip("Text", state.tab == 1, { state.tab = 1 }, Modifier.testTag("orig-tab-text"))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.tab == 1) {
                if (lines.isEmpty()) Text("No text was read from the original. ${if (hasVisual) "Look at it under ${if (source.kind == SourceKind.WEB) "Page" else "Picture"} and type what you see into the recipe." else "Type the recipe yourself."}", Modifier.padding(16.dp), style = fieldText)
                else LazyColumn(Modifier.fillMaxSize().testTag("orig-lines"), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = 8.dp)) {
                    if (picking) item(key = "how") {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Tap lines, then say what they are.", Modifier.weight(1f), style = fieldText.copy(fontSize = 15.sp, lineHeight = 19.sp), color = p.soft)
                            InkLink(if (state.picked.size == lines.size) "None" else "All", { state.picked = if (state.picked.size == lines.size) emptySet() else lines.indices.toSet() }, Modifier.testTag("orig-select-all"), hint = if (state.picked.size == lines.size) "Unpicks every line" else "Picks every line", size = 15.sp)
                        }
                    }
                    itemsIndexed(lines) { i, line ->
                        val on = i in state.picked
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).background(if (on) p.butter else Color.Transparent)
                                .toggleable(on, enabled = picking, role = Role.Checkbox, onValueChange = { state.picked = if (on) state.picked - i else state.picked + i }).padding(horizontal = 14.dp, vertical = 5.dp).testTag("orig-line:$i"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (picking) { PaperCheck(on); Spacer(Modifier.width(12.dp)) }
                            Text(line, style = fieldText)
                        }
                    }
                }
            } else when (source.kind) {
                SourceKind.WEB -> {
                    val snapshot = source.files.firstOrNull { c.originals.exists(it) }?.let { c.originals.file(it) }
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (source.url != null) Chip("Live page", !savedCopy, { savedCopy = false })
                            if (snapshot != null) Chip("Saved copy", savedCopy, { savedCopy = true })
                            if (onReadPage != null) InkLink("Read the recipe from this page", { state.web?.evaluateJavascript("document.documentElement.outerHTML") { v ->
                                val html = runCatching { (Json.parseToJsonElement(v ?: "\"\"") as? JsonPrimitive)?.content.orEmpty() }.getOrDefault("")
                                if (html.length < 200) scope.launch { snack.say("The page hasn’t finished loading yet.") } else onReadPage(html, state.web?.url ?: source.url)
                            } }, Modifier.testTag("orig-read-page"), size = 15.sp)
                        }
                        key(savedCopy) {
                            AndroidView(modifier = Modifier.fillMaxSize().clipToBounds().testTag("orig-web"), factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.allowFileAccess = false; settings.allowContentAccess = false
                                    settings.builtInZoomControls = true; settings.displayZoomControls = false
                                    settings.loadWithOverviewMode = true; settings.useWideViewPort = true
                                    webViewClient = WebViewClient()
                                    if (!savedCopy && source.url != null) { settings.javaScriptEnabled = true; settings.domStorageEnabled = true; loadUrl(source.url) }
                                    else if (snapshot != null) { settings.javaScriptEnabled = true; loadDataWithBaseURL(source.url, runCatching { snapshot.readText() }.getOrDefault(""), "text/html", "utf-8", null) }
                                    state.web = this
                                }
                            }, onRelease = { if (state.web === it) state.web = null; it.destroy() })
                        }
                    }
                }
                SourceKind.IMAGE, SourceKind.PDF -> {
                    val pdf = source.kind == SourceKind.PDF
                    val files = source.files.filter { c.originals.exists(it) }
                    val hasCleaned = !pdf && source.cleaned.getOrNull(page)?.let { it.isNotBlank() && c.originals.exists(it) } == true
                    // a photograph has two faces: exactly as taken, and straightened for reading. Neither replaces the other.
                    val name = if (pdf) files.firstOrNull() else (if (showCleaned && hasCleaned) source.cleaned[page] else source.files.getOrNull(page))?.takeIf { c.originals.exists(it) }
                    // Lint false positive: the producer below does assign `value`.
                    @Suppress("ProduceStateDoesNotAssignValue")
                    val pageCount by produceState(if (pdf) 0 else source.files.size, files, pdf) { if (pdf) value = files.firstOrNull()?.let { PdfPages.pageCount(c.originals.file(it)) } ?: 0 }
                    // Lint false positive: the producer below does assign `value`.
                    @Suppress("ProduceStateDoesNotAssignValue")
                    val bmp by produceState<Bitmap?>(null, name, page, pdf) {
                        value = null
                        value = if (name == null) null else if (pdf) PdfPages.renderPage(c.originals.file(name), page)
                        else withContext(Dispatchers.IO) { ImageLoader.decode(context, Uri.fromFile(c.originals.file(name)), 2400) }
                    }
                    val shown = bmp; val canEdit = onEditSource != null && !pdf; val canCut = onCover != null && !pdf
                    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) { awaitPointerEventScope { awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial); hint = false } }) {
                        val roomy = maxHeight > 170.dp * LocalDensity.current.fontScale          // on a small page the hint would lie over the very words that are to be read
                        if (shown != null) ZoomableImage(shown, helpNotes.filter { !it.resolved && it.x != null && it.page == page }, Modifier.fillMaxSize().testTag("orig-image"), onAskAbout?.let { ask -> { x: Float, y: Float -> ask(page, x, y) } })
                        else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(if (name == null) "The picture is no longer stored. The text read from it is under Text." else "Opening the original…", Modifier.padding(16.dp), style = fieldText) }
                        Column(Modifier.align(Alignment.BottomCenter).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (hint && roomy && shown != null) {
                            LaunchedEffect(Unit) { kotlinx.coroutines.delay(7000); hint = false }
                            FloatingSlip { Text(if (onAskAbout != null) "Pinch to look closer, hold to leave a question" else "Pinch to look closer", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = fieldText.copy(fontSize = 15.sp, lineHeight = 19.sp)) }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            if (pageCount > 1) FloatingSlip {
                                IconButtonBox("Previous page", Glyph.ChevronLeft, if (page > 0) p.heading else p.rule) { page = (page - 1).coerceAtLeast(0) }
                                Text("${page + 1} of $pageCount", Modifier.semantics { contentDescription = "Page ${page + 1} of $pageCount" }, style = fieldText.copy(fontSize = 15.sp))
                                IconButtonBox("Next page", Glyph.Chevron, if (page < pageCount - 1) p.heading else p.rule) { page = (page + 1).coerceAtMost(pageCount - 1) }
                            } else Spacer(Modifier.width(1.dp))
                            if (busy) FloatingSlip { Text("Working…", Modifier.padding(horizontal = 16.dp, vertical = 11.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = fieldText.copy(fontSize = 15.sp)) }
                            else if (canEdit || canCut) FloatingSlip { InkLink("Picture tools", { tools = true }, Modifier.padding(horizontal = 8.dp).testTag("orig-tools"), Glyph.Picture, p.heading, "Straighten the picture, read its text again, or cut out the dish", 15.sp) }
                            else if (hasCleaned) FloatingSlip { InkLink(if (showCleaned) "As photographed" else "Straightened", { showCleaned = !showCleaned }, Modifier.padding(horizontal = 8.dp).testTag("orig-as-taken"), Glyph.Repeat, p.heading, size = 15.sp) }
                        }
                        }
                    }
                    if (tools) PaperSheet("Picture tools", { tools = false }) {
                        if (hasCleaned) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Chip("Straightened", showCleaned, { showCleaned = true; tools = false }, Modifier.testTag("orig-cleaned")); Chip("As photographed", !showCleaned, { showCleaned = false; tools = false }, Modifier.testTag("orig-as-taken"))
                        }
                        if (canEdit) {
                            SheetAction(Glyph.Pencil, if (hasCleaned) "Adjust the crop" else "Straighten and crop", { tools = false; scope.launch { val f = source.files.getOrNull(page); cropPage = if (f == null) null else withContext(Dispatchers.IO) { ImageLoader.decode(context, Uri.fromFile(c.originals.file(f)), 2400) } } }, Modifier.testTag("orig-straighten"), "Drag the corners onto the card. The photo as you took it is kept.")
                            if (shown != null) SheetAction(Glyph.Repeat, "Read the text again", { tools = false; confirmReread = shown }, Modifier.testTag("orig-reread"), "Reads the words off this picture once more.")
                        }
                        if (canCut && shown != null) SheetAction(Glyph.ForkKnife, "Cut out the dish photo", { tools = false; cropDish = shown }, Modifier.testTag("orig-dish"), "For a page that shows the finished dish. It becomes the recipe’s picture.")
                    }
                }
                else -> Text("No original is stored for this recipe.", Modifier.padding(16.dp), style = fieldText)
            }
        }
    }

    cropPage?.let { photo ->
        CropDialog(photo, remember(photo) { com.mundymorning.touchrecipe.data.PageImageTools.findDocument(photo) ?: com.mundymorning.touchrecipe.core.image.Region(0.05f, 0.05f, 0.95f, 0.95f).toQuad() },
            "Straighten and crop", "Drag the four corners onto the corners of the card or page. The photo as you took it is kept unchanged.", rectangle = false, offerSharpen = true,
            onFindEdges = { com.mundymorning.touchrecipe.data.PageImageTools.findDocument(photo) }, onDismiss = { cropPage = null },
            onApply = { q, sharpen ->
                cropPage = null; busy = true
                scope.launch {
                    val saved = withContext(Dispatchers.Default) { runCatching { c.originals.saveBytes(com.mundymorning.touchrecipe.data.PageImageTools.jpeg(com.mundymorning.touchrecipe.data.PageImageTools.enhance(com.mundymorning.touchrecipe.data.PageImageTools.warp(photo, q), sharpen)), "jpg") }.getOrNull() }
                    busy = false
                    if (saved == null) snack.say("That crop couldn’t be made. Try moving the corners.") else {
                        val list = MutableList(source.files.size) { i -> source.cleaned.getOrNull(i).orEmpty() }
                        val old = list.getOrNull(page).orEmpty(); if (page in list.indices) list[page] = saved
                        onEditSource?.invoke(source.copy(cleaned = list)); showCleaned = true
                        if (old.isNotBlank()) c.originals.file(old).delete()   // only the previous straightened copy; never the photo itself
                        snack.say("Straightened. “Picture tools” can read its text again.")
                    }
                }
            })
    }
    cropDish?.let { shownPage ->
        CropDialog(shownPage, remember(shownPage) { (com.mundymorning.touchrecipe.data.PageImageTools.findDishPhoto(shownPage) ?: com.mundymorning.touchrecipe.core.image.Region(0.15f, 0.12f, 0.85f, 0.55f)).toQuad() },
            "Cut out the dish photo", "Drag the corners around the picture of the finished dish. It becomes the recipe’s cover; the page itself is not changed.", rectangle = true, offerSharpen = false,
            onDismiss = { cropDish = null },
            onApply = { q, _ ->
                cropDish = null; busy = true
                scope.launch {
                    val bytes = withContext(Dispatchers.Default) { runCatching { com.mundymorning.touchrecipe.data.PageImageTools.jpeg(com.mundymorning.touchrecipe.data.PageImageTools.crop(shownPage, com.mundymorning.touchrecipe.core.image.Region(q.tl.x, q.tl.y, q.br.x, q.br.y)), 92) }.getOrNull() }
                    val cover = bytes?.let { c.photos.saveBytes(it) }
                    busy = false
                    if (cover == null) snack.say("That picture couldn’t be cut out.") else {
                        val kept = bytes?.let { b -> c.originals.saveBytes(b, "jpg") }; val old = source.dishPhoto
                        if (kept != null) { onEditSource?.invoke(source.copy(dishPhoto = kept)); if (old != null) c.originals.file(old).delete() }
                        onCover?.invoke(cover); snack.say("Set as the recipe’s cover picture.")
                    }
                }
            })
    }
    confirmReread?.let { picture ->
        ConfirmDialog("Read the text again?", "The original’s text is replaced by a fresh reading of this picture${if (source.files.size > 1) " (added below the other pages’ text)" else ""}. The recipe itself is not changed.", "Read again",
            onDismiss = { confirmReread = null }, onConfirm = {
                confirmReread = null; busy = true
                scope.launch {
                    val text = runCatching { com.mundymorning.touchrecipe.core.importer.LayoutReader.read(c.ocr.recognizeLines(picture, page)) }.getOrDefault("")
                    busy = false
                    if (text.isBlank()) snack.say("No text could be read from this picture.") else { onEditSource?.invoke(source.copy(text = if (source.files.size > 1) source.text + "\n\n" + text else text)); state.picked = emptySet(); state.tab = 1 }
                }
            })
    }
}

/** Says what the picked words of the original are, and sends them into the recipe. Sits in the page's own bar, in reach of the thumb. */
@Composable
fun TransferBar(source: OriginalSource, state: OriginalState, onTransfer: (String, String) -> String) {
    val p = paperNow; val scope = rememberCoroutineScope(); val snack = LocalSnack.current; val lines = remember(source.text) { source.lines }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    var more by remember { mutableStateOf(false) }
    fun put(target: String, text: String) { val msg = onTransfer(target, text); pending = null; state.picked = emptySet(); if (msg.isNotEmpty()) scope.launch { snack.say(msg) } }
    fun send(target: String, text: String) = when {
        text.isBlank() -> { scope.launch { snack.say(if (state.tab == 1) "Tap one or more lines of the original first." else "Press and hold a word on the page to select it first.") }; Unit }
        state.editFirst -> pending = target to text
        else -> put(target, text)
    }
    fun transfer(target: String) { if (state.tab == 1) send(target, state.picked.sorted().mapNotNull { lines.getOrNull(it) }.joinToString("\n")) else state.web?.selectedText { t -> send(target, t) } ?: send(target, "") }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(if (state.tab == 1) "${count(state.picked.size, "line")} picked. They are:" else "The selected words are:", Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = fieldText.copy(fontSize = 15.sp, lineHeight = 19.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold))
            Row(Modifier.clip(RoundedCornerShape(10.dp)).toggleable(state.editFirst, role = Role.Checkbox, onValueChange = { state.editFirst = it }).heightIn(min = 44.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                PaperCheck(state.editFirst, size = 23.dp); Spacer(Modifier.width(7.dp)); Text("Correct first", style = fieldText.copy(fontSize = 15.sp))
            }
        }
        @Composable fun RowScope.to(label: String, target: String, share: Float, strong: Boolean = false) =
            PaintedButton(label, { transfer(target) }, Modifier.weight(share).testTag("transfer:$target"), if (strong) Tone.GREEN else Tone.PAPER, minHeight = 48.dp, fontSize = 15.sp, maxLines = 1, padding = 7.dp)
        @Composable fun others() = Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = "Servings, times or the description", role = Role.Button) { more = true }.semantics { contentDescription = "Something else" }.testTag("transfer:more"), contentAlignment = Alignment.Center) { Ink(Glyph.More, p.heading, 24.dp) }
        if (largeText) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) { to("Ingredients", "ingredients", 1.7f, true); to("Steps", "steps", 1f, true) }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) { to("Title", "title", 1f); to("Notes", "notes", 1f); others() }
        } else Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { to("Ingredients", "ingredients", 1.8f, true); to("Steps", "steps", 1.08f, true); to("Title", "title", 0.95f); to("Notes", "notes", 1.05f); others() }
    }
    if (more) PaperSheet("The words are", { more = false }) {
        listOf(Triple("servings", "How many it serves", Glyph.People), Triple("prep", "Preparation time", Glyph.Clock), Triple("cook", "Cooking time", Glyph.Pot), Triple("total", "Total time", Glyph.Timer), Triple("description", "A few words about the dish", Glyph.Quill)).forEach { (k, label, icon) ->
            SheetAction(icon, label, { more = false; transfer(k) }, Modifier.testTag("transfer:$k"))
        }
    }
    pending?.let { (target, text) ->
        var edited by remember(target, text) { mutableStateOf(text) }
        PaperSheet("Check before adding", { pending = null }, "Correct anything that was read wrongly.${if (target == "ingredients" || target == "steps") " Each line becomes one ${if (target == "steps") "step" else "ingredient"}." else ""}") {
            PaperField(edited, { edited = it }, "Words from the original", lines = 3, maxLines = 10, fieldTag = "transfer-edit")
            PaintedButton("Add", { put(target, edited) }, Modifier.fillMaxWidth().testTag("transfer-confirm"), Tone.GREEN, enabled = edited.isNotBlank())
        }
    }
}

/** The original kept with a saved recipe, to look at, with the control to remove the stored copy. */
@Composable
fun OriginalScreen(c: AppContainer, nav: NavController, recipeId: String) {
    val tick by c.originals.changes.collectAsState(); val p = paperNow
    val o = remember(recipeId, tick) { c.originals.forRecipe(recipeId) }
    val name by remember(recipeId) { c.repo.nameOf(recipeId) }.collectAsState(initial = null)
    var confirm by remember { mutableStateOf(false) }
    PageFrame("Original", topBar = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SealButton(Glyph.Back, "Back", { nav.goBackOr(Routes.detail(recipeId)) }, Modifier.testTag("original-back"))
            Text(name?.title ?: "The original", Modifier.weight(1f).padding(horizontal = 13.dp).wholeWords(), style = paneHead.copy(fontSize = 23.sp, lineHeight = 27.sp), maxLines = if (largeText) 4 else 2, overflow = TextOverflow.Ellipsis)
            if (o != null && o.source.allFiles.isNotEmpty()) SealButton(Glyph.Trash, "Remove the stored copy", { confirm = true }, Modifier.testTag("original-remove"), tint = p.soft)
        }
    }) {
        if (o == null || o.source.isEmpty) EmptyPage("No original here", "When a recipe comes from a website, a photo or a PDF, the page it came from is kept here with it.", Modifier.align(Alignment.Center))
        else OriginalPane(c, o.source, o.helpNotes, rememberOriginalState(c, o.source), Modifier.fillMaxSize().padding(top = 4.dp, bottom = 14.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.rule.copy(alpha = 0.6f), RoundedCornerShape(12.dp)))
    }
    if (confirm && o != null) ConfirmDialog("Remove the stored original?", "The copy kept on this phone (${sizeText(c.originals.bytesOf(o.source.allFiles))}) is deleted for good. The recipe itself, its text and its web address are kept.", "Remove", destructive = true,
        onDismiss = { confirm = false }, onConfirm = { confirm = false; c.originals.link(recipeId, o.source.copy(files = emptyList(), cleaned = emptyList(), dishPhoto = null), o.helpNotes); c.originals.deleteUnreferenced(o.source.allFiles, c.drafts) })
}
