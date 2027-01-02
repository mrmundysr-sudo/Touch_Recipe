package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.markup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.PdfPages
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.vmOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

sealed interface MarkupState {
    data class Loading(val message: String) : MarkupState
    data class Ready(val doc: MDoc, val bitmaps: Map<String, Bitmap>) : MarkupState
    data class Failed(val message: String) : MarkupState
}

/** The word-by-word review of a picture, a PDF or pasted text: the page, the app's first guess, and the person's swipes and boxes on top. */
class MarkupViewModel(private val c: AppContainer, val draft: ImportDraft, private val look: Lettering) : ViewModel() {
    val state = androidx.compose.runtime.mutableStateOf<MarkupState>(MarkupState.Loading("Opening the pages…"))
    var actions by mutableStateOf(listOf<MAction>()); private set
    var redo by mutableStateOf(listOf<MAction>()); private set
    var pickerBox by mutableStateOf<String?>(null)

    init { viewModelScope.launch { state.value = withContext(Dispatchers.Default) { build() } } }

    private fun decode(path: java.io.File, maxEdge: Int = 1800): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path.path, b)
        var sample = 1; while (max(b.outWidth, b.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        val raw = BitmapFactory.decodeFile(path.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return@runCatching null
        // a photo taken sideways carries a rotation tag: show and read it the way the phone's own gallery does
        val deg = runCatching { androidx.exifinterface.media.ExifInterface(path.path).rotationDegrees }.getOrDefault(0)
        if (deg == 0) raw else Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, android.graphics.Matrix().apply { postRotate(deg.toFloat()) }, true)
    }.getOrNull()

    private fun turn(b: Bitmap, deg: Float): Bitmap = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(deg) }, true)
    private fun letters(l: List<TextLine>) = l.sumOf { t -> t.text.count { it.isLetter() } }

    /** Reads a picture the right way up: a photo taken with the book turned on its side has its lines running down the picture, so it is turned until the text reads across. */
    private suspend fun readUpright(bmp: Bitmap, page: Int): Pair<Bitmap, List<TextLine>> {
        val first = c.ocr.recognizeLines(bmp, page)
        val long = first.filter { it.text.length >= 8 }
        val sideways = long.size >= 3 && long.count { it.height > it.width * 1.5f } * 2 >= long.size
        if (!sideways && letters(first) >= 150) return bmp to first
        var best = bmp to first; var score = letters(first)
        for (deg in (if (sideways) listOf(90f, 270f) else listOf(90f, 270f, 180f))) {
            val r = turn(bmp, deg); val l = c.ocr.recognizeLines(r, page); val sc = letters(l)
            if (sc > score * 1.4f + 40) { best = r to l; score = sc }
        }
        return best
    }

    private suspend fun build(): MarkupState {
        val src = draft.source
        return try {
            when (src.kind) {
                SourceKind.TEXT -> MarkupState.Ready(MarkupDocs.fromText(src.text, letters = look.size, measure = look.measure), emptyMap())
                SourceKind.IMAGE -> {
                    val pages = ArrayList<MarkupDocs.PageIn>(); val bmps = HashMap<String, Bitmap>()
                    src.files.indices.forEach { i ->
                        val name = src.best(i) ?: return@forEach
                        val bmp = decode(c.originals.file(name)) ?: return@forEach
                        val (upright, lines) = readUpright(bmp, i)
                        pages.add(MarkupDocs.PageIn("p$i", upright.width, upright.height, lines)); bmps["p$i"] = upright
                    }
                    if (pages.isEmpty()) MarkupState.Failed("The pictures could not be opened.") else MarkupState.Ready(MarkupDocs.fromPages(pages), bmps)
                }
                SourceKind.PDF -> {
                    val f = src.files.firstOrNull()?.let { c.originals.file(it) }?.takeIf { it.isFile } ?: return MarkupState.Failed("The PDF could not be opened.")
                    val n = min(PdfPages.pageCount(f), PdfPages.MAX_OCR_PAGES)
                    val pages = ArrayList<MarkupDocs.PageIn>(); val bmps = HashMap<String, Bitmap>()
                    for (i in 0 until n) {
                        val full = PdfPages.renderPage(f, i) ?: continue
                        val (up, lines) = readUpright(full, i)
                        val shown = if (max(up.width, up.height) > 1600) Bitmap.createScaledBitmap(up, up.width * 1600 / max(up.width, up.height), up.height * 1600 / max(up.width, up.height), true) else up
                        pages.add(MarkupDocs.PageIn("p$i", up.width, up.height, lines)); bmps["p$i"] = shown
                    }
                    if (pages.isEmpty()) MarkupState.Failed("The PDF pages could not be read.") else MarkupState.Ready(MarkupDocs.fromPages(pages), bmps)
                }
                else -> MarkupState.Failed("This kind of import has no page to pick words from.")
            }
        } catch (e: Exception) { MarkupState.Failed("The page could not be read just now. You can use the automatic reading instead.") }
    }

    fun act(a: MAction) { actions = actions + a; redo = emptyList() }
    fun undo() { val l = actions.lastOrNull() ?: return; actions = actions.dropLast(1); redo = redo + l; if ((l as? MAction.Box)?.id == pickerBox) pickerBox = null }
    fun redoIt() { val l = redo.lastOrNull() ?: return; redo = redo.dropLast(1); actions = actions + l }

    /** Of several recipes on the pages the next one, and after the last the first again; a step of the history, like everything else. */
    fun otherRecipe(doc: MDoc) {
        val nth = ((actions.lastOrNull { it is MAction.Recipe } as? MAction.Recipe)?.nth ?: 0).let { (it + 1) % doc.recipes.size }
        pickerBox = null; act(MAction.Recipe(nth, MarkupDocs.linesOf(doc, nth)))
    }

    /** The category the picker shows for [boxId] now (its own, or the one the person last picked for it). */
    fun categoryOfBox(boxId: String): String = (actions.lastOrNull { it is MAction.Cat && it.boxId == boxId } as? MAction.Cat)?.cat ?: (actions.firstOrNull { it is MAction.Box && it.id == boxId } as? MAction.Box)?.cat ?: "title"

    /** What this page holds right now, for when something else takes its place: the recipe made of the words as they are picked, or the automatic reading as long as nothing was changed. */
    fun asItIs(): ImportDraft = (state.value as? MarkupState.Ready)?.takeIf { actions.isNotEmpty() }?.let { finish(Markup.resolve(it.doc, actions, 1000f)) } ?: draft

    /** The draft made from the words the person kept: the same parser as every import, with the original kept. */
    fun finish(res: Resolved): ImportDraft? {
        val text = Markup.linesToText(Markup.assembleLines(res)); if (text.isBlank()) return null
        val made = TextRecipeParser.parse(text, ImportMethod.OCR, picked = true).withTidyAmounts()
        val keep = draft.warnings.filter { it.field == "photo" }
        return made.copy(source = draft.source, suggestedPhoto = draft.suggestedPhoto, imageCandidates = draft.imageCandidates,
            warnings = made.warnings.filter { it.field != "recipe" } + keep + ImportWarning("recipe", "Made from the words you picked. Please check quantities and steps.", Severity.INFO))
    }
}

private fun nowId() = newId()

internal enum class Ic { BACK, BOX, ERASE, PAGE, UNDO, REDO, MORE }

/** The small vector icons of the tool row (drawn here, so they stay crisp at any size and need no extra library). */
@Composable
internal fun ToolIcon(ic: Ic, label: String, tag: String, enabled: Boolean = true, on: Boolean = false, touch: androidx.compose.ui.unit.Dp = 48.dp, onClick: () -> Unit) {
    val paper = paperNow; val fg = if (on) paper.onButton else paper.heading
    Box(Modifier.size(touch).clip(CircleShape).background(if (on) paper.button else Color.Transparent).clickable(enabled = enabled, onClickLabel = label, role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label; if (ic == Ic.BOX) stateDescription = if (on) "On" else "Off" }.testTag(tag).alpha(if (enabled) 1f else 0.3f), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(26.dp)) {
            val sw = 2.2.dp.toPx(); val st = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val w = size.width; val h = size.height
            when (ic) {
                Ic.BACK -> { val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.62f, h * 0.2f); lineTo(w * 0.3f, h * 0.5f); lineTo(w * 0.62f, h * 0.8f) }; drawPath(p, fg, style = st) }
                Ic.BOX -> drawRoundRect(fg, Offset(w * 0.12f, h * 0.2f), Size(w * 0.76f, h * 0.6f), CornerRadius(4.dp.toPx()), style = Stroke(sw, pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(7f, 6f))))
                Ic.ERASE -> { val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.22f, h * 0.65f); lineTo(w * 0.6f, h * 0.27f); lineTo(w * 0.82f, h * 0.49f); lineTo(w * 0.5f, h * 0.81f); lineTo(w * 0.34f, h * 0.81f); close() }
                    drawPath(p, fg, style = st); drawLine(fg, Offset(w * 0.5f, h * 0.81f), Offset(w * 0.88f, h * 0.81f), sw, androidx.compose.ui.graphics.StrokeCap.Round) }
                Ic.PAGE -> { val p = androidx.compose.ui.graphics.Path().apply { moveTo(w * 0.28f, h * 0.12f); lineTo(w * 0.58f, h * 0.12f); lineTo(w * 0.76f, h * 0.3f); lineTo(w * 0.76f, h * 0.88f); lineTo(w * 0.28f, h * 0.88f); close() }
                    drawPath(p, fg, style = st); drawLine(fg, Offset(w * 0.4f, h * 0.5f), Offset(w * 0.64f, h * 0.74f), sw, androidx.compose.ui.graphics.StrokeCap.Round); drawLine(fg, Offset(w * 0.64f, h * 0.5f), Offset(w * 0.4f, h * 0.74f), sw, androidx.compose.ui.graphics.StrokeCap.Round) }
                Ic.UNDO, Ic.REDO -> { val m = if (ic == Ic.UNDO) 1f else -1f; val cx = w * 0.5f
                    val p = androidx.compose.ui.graphics.Path().apply { moveTo(cx - m * w * 0.28f, h * 0.38f); lineTo(cx - m * w * 0.28f, h * 0.2f); moveTo(cx - m * w * 0.28f, h * 0.38f); lineTo(cx - m * w * 0.1f, h * 0.38f)
                        moveTo(cx - m * w * 0.28f, h * 0.38f); cubicTo(cx - m * w * 0.1f, h * 0.2f, cx + m * w * 0.3f, h * 0.2f, cx + m * w * 0.3f, h * 0.6f); cubicTo(cx + m * w * 0.3f, h * 0.78f, cx + m * w * 0.1f, h * 0.84f, cx - m * w * 0.02f, h * 0.84f) }
                    drawPath(p, fg, style = st) }
                Ic.MORE -> for (k in 0..2) drawCircle(fg, 2.4.dp.toPx(), Offset(w * (0.2f + 0.3f * k), h * 0.5f))
            }
        }
    }
}

@Composable
fun MarkupScreen(c: AppContainer, nav: NavController) {
    val draft by c.markup.request.collectAsState()
    val d = draft
    val hadRequest = remember { c.markup.request.value != null }
    // finishing clears the request and pops this page itself; only a page opened with nothing waiting (after the app was restarted) leaves on its own
    if (d == null) { if (!hadRequest) LaunchedEffect(Unit) { nav.goBackOr(Routes.IMPORT) }; return }
    val base = LocalDensity.current; val context = LocalContext.current; val wide = LocalConfiguration.current.screenWidthDp
    val vm = vmOf("markup-${d.recipe.id}") { MarkupViewModel(c, d, lettering(context, base.fontScale, wide)) }
    val st = vm.state.value
    var leave by remember { mutableStateOf(false) }
    fun useAutomatic() { c.importSession.draft.value = d; c.markup.request.value = null; nav.popBackStack() }
    // something else arrives from another app: this page makes room for it, and what it holds so far waits like every recipe that was brought in
    val share by c.pendingShare.collectAsState()
    LaunchedEffect(share) { if (share != null && c.markup.request.value === d) { c.importSession.draft.value = vm.asItIs(); c.markup.request.value = null; nav.popBackStack() } }
    // the tools keep one size however large the phone's text setting is: this is a drawing surface, not a page of reading
    CompositionLocalProvider(LocalDensity provides androidx.compose.ui.unit.Density(base.density, 1f)) {
        Box(Modifier.fillMaxSize().paper(paperNow.page).semantics { paneTitle = "Pick the words" }.statusBarsPadding().navigationBarsPadding()) {
            when (st) {
                is MarkupState.Loading -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(color = paperNow.accent); Spacer(Modifier.height(14.dp)); Text(st.message, color = paperNow.ink, fontSize = 19.sp) }
                is MarkupState.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(st.message, color = paperNow.ink, fontSize = 19.sp, lineHeight = 26.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center); PaintedButton("Use the automatic reading", { useAutomatic() }, Modifier.testTag("markup-auto"), Tone.GREEN)
                    InkLink("Back", { leave = true })
                }
                is MarkupState.Ready -> MarkupWorkspace(vm, st, onLeave = { leave = true }, onAutomatic = { useAutomatic() },
                    onDone = { res -> val made = vm.finish(res); if (made != null) { c.importSession.draft.value = made; c.markup.request.value = null; nav.popBackStack() }; made != null })
            }
        }
    }
    if (leave) AlertDialog(onDismissRequest = { leave = false }, title = { Text("Leave without making a recipe?") },
        text = { Text("Nothing is saved. You can instead use the automatic reading and fix it on the next screen.") },
        confirmButton = { TextButton({ leave = false; c.markup.request.value = null; c.importSession.clear(); nav.popBackStack() }) { Text("Leave") } },
        dismissButton = { Row { TextButton({ leave = false; useAutomatic() }) { Text("Use automatic reading") }; TextButton({ leave = false }) { Text("Stay") } } })
}

/** A short message at the lower edge. [other]: with the way to another recipe of the page, and time to read both. */
private class Note(val text: String, val other: Boolean = false)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MarkupWorkspace(vm: MarkupViewModel, st: MarkupState.Ready, onLeave: () -> Unit, onAutomatic: () -> Unit, onDone: (Resolved) -> Boolean) {
    val density = LocalDensity.current; val paper = paperNow
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var boxMode by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<MAction?>(null) }
    var trail by remember { mutableStateOf(listOf<Pt>()) }
    var boxRect by remember { mutableStateOf<PxRect?>(null) }
    val several = st.doc.recipes.size > 1
    var toast by remember { mutableStateOf<Note?>(Note(MarkupDocs.opening(st.doc), several)) }
    var more by remember { mutableStateOf(false) }
    var typeDialog by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var viewport by remember { mutableFloatStateOf(1000f) }
    fun say(m: String) { toast = Note(m) }
    LaunchedEffect(toast) { toast?.let { kotlinx.coroutines.delay(if (it.other) 15_000L else maxOf(3500L, it.text.length * 75L)); toast = null } }   // long enough to read it

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // a pasted page is read like a page of a book: on a tablet it keeps a book's width
        val narrow = maxWidth < 352.dp
        val w = constraints.maxWidth.toFloat().let { if (st.doc.pages.all { p -> p.isText }) min(it, with(density) { BOOK_PAGE.dp.toPx() }) else it }
        val res = remember(st, vm.actions, preview, w) { Markup.resolve(st.doc, vm.actions + listOfNotNull(preview), w) }
        val resNow by rememberUpdatedState(res)
        val boxModeNow by rememberUpdatedState(boxMode)
        val centre = scroll.value + viewport / 2
        val frames = res.layout.frames
        val target = frames.maxByOrNull { f -> max(0f, min(f.top + f.height, scroll.value + viewport) - max(f.top, scroll.value.toFloat())) - abs((f.top + f.height / 2) - centre) * 0.0001f }
        val targetFi = target?.fi
        val context = LocalContext.current; val paint = remember { pagePen(context) }
        val endShown = scroll.value + viewport >= res.layout.height - 4f

        fun markAction(pts: List<Pt>): MAction {
            val m = Markup.finalize(MAction.Mark(pts), resNow) as MAction.Mark
            if (m.mode == "remove" || m.ids.isNullOrEmpty()) return m
            val cat = if (!resNow.chosen) MarkupGuess.guessBoxCategory(Markup.linesOfIds(resNow, m.ids), null, resNow.medianH.toDouble()).id else resNow.active
            return m.copy(cat = cat)
        }
        fun boxAction(id: String, r: PxRect, y0: Float): MAction.Box {
            val raw = Markup.finalize(MAction.Box(id, r, y0, "title"), resNow) as MAction.Box
            if (raw.ids.orEmpty().isEmpty()) return raw
            return raw.copy(cat = MarkupGuess.guessBoxCategory(Markup.linesOfIds(resNow, raw.ids.orEmpty()), if (resNow.chosen) resNow.active else null, resNow.medianH.toDouble()).id)
        }
        fun otherRecipe() { boxMode = false; vm.otherRecipe(st.doc) }
        // another recipe of the page was asked for, or that was undone: which one is colored now, brought into view
        val asked = vm.actions.lastOrNull { it is MAction.Recipe } as? MAction.Recipe; var shown by remember { mutableStateOf(asked) }
        LaunchedEffect(asked) {
            if (asked === shown) return@LaunchedEffect
            shown = asked; toast = Note(MarkupDocs.coloredNow(st.doc, asked?.nth ?: 0), true)
            resNow.view.lines.values.filter { l -> l.words.any { resNow.kept(it.id) } }.mapNotNull { resNow.layout.linePx[it.id]?.y }.minOrNull()?.let { top -> scroll.animateScrollTo(max(0f, top - with(density) { 60.dp.toPx() }).toInt()) }
        }
        fun finishNow() { if (res.keptWords == 0) say("Nothing is selected yet. Drag to the right along the recipe words, or use the box tool.") else onDone(res) }

        Column(Modifier.fillMaxSize()) {
            val tool = if (narrow) 44.dp else 48.dp   // seven of them stand beside each other, on the narrowest phones too
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = if (narrow) 4.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
                ToolIcon(Ic.BACK, "Back", "markup-back", touch = tool, onClick = onLeave)
                ToolIcon(Ic.BOX, "Box tool", "markup-box", on = boxMode, touch = tool) { boxMode = !boxMode; trail = emptyList(); if (boxMode) { vm.pickerBox = null; say("Draw a box around the words you want.") } }
                ToolIcon(Ic.ERASE, "Clear everything picked on this page", "markup-erase", targetFi != null, touch = tool) {
                    val fi = targetFi ?: return@ToolIcon
                    if (res.view.words.values.any { it.fi == fi && res.kept(it.id) }) { boxMode = false; vm.act(MAction.EraseFrame(fi)) } else say("Nothing is picked on this page.")
                }
                ToolIcon(Ic.PAGE, "Remove this page", "markup-delete", targetFi != null, touch = tool) {
                    val fi = targetFi ?: return@ToolIcon
                    if (res.view.frames.size <= 1) say("That’s the only page.") else { boxMode = false; vm.act(MAction.DeleteFrame(fi)); say("Page removed. Undo brings it back.") }
                }
                Spacer(Modifier.weight(1f))
                ToolIcon(Ic.UNDO, "Undo", "markup-undo", vm.actions.isNotEmpty(), touch = tool) { vm.undo() }
                ToolIcon(Ic.REDO, "Redo", "markup-redo", vm.redo.isNotEmpty(), touch = tool) { vm.redoIt() }
                ToolIcon(Ic.MORE, "More", "markup-more", touch = tool) { more = true }
            }
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewport = it.height.toFloat() }) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = !boxMode)) {
                    Box(Modifier.align(Alignment.CenterHorizontally).width(with(density) { w.toDp() }).height(with(density) { res.layout.height.toDp() }).testTag("markup-pages")
                        .pointerInput(boxMode) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                if (!boxModeNow) {
                                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                                    var pts = listOf(Pt(start.x, start.y), Pt(first.position.x, first.position.y)); trail = pts; preview = markAction(pts)
                                    val ended = horizontalDrag(first.id) { ch -> ch.consume(); pts = pts + Pt(ch.position.x, ch.position.y); trail = pts
                                        val a = markAction(pts) as MAction.Mark; val cur = preview as? MAction.Mark; if (cur == null || cur.ids != a.ids || cur.mode != a.mode || cur.cat != a.cat) preview = a }
                                    trail = emptyList(); preview = null
                                    if (ended && pts.size > 1 && abs(pts.last().x - pts.first().x) >= 14f) { val a = markAction(pts) as MAction.Mark; if (!a.ids.isNullOrEmpty()) vm.act(a) }
                                } else {
                                    val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                                    var cur = first.position
                                    fun rect() = PxRect(min(start.x, cur.x), min(start.y, cur.y), abs(cur.x - start.x), abs(cur.y - start.y))
                                    boxRect = rect(); preview = boxAction("preview", rect(), start.y)
                                    val ended = drag(first.id) { ch -> ch.consume(); cur = ch.position; boxRect = rect()
                                        val a = boxAction("preview", rect(), start.y); val p = preview as? MAction.Box; if (p == null || p.ids != a.ids || p.cat != a.cat) preview = a }
                                    val r = rect(); boxRect = null; preview = null
                                    if (ended && r.w >= 12f && r.h >= 12f) {
                                        boxMode = false   // one box, then back to normal
                                        val id = nowId(); val a = boxAction(id, r, start.y)
                                        if (a.ids.orEmpty().isEmpty()) say("No words in that box.")
                                        else { vm.act(a); vm.pickerBox = id; say("${Cats.of(a.cat).label}? Swipe the label to change it.") }
                                    }
                                }
                            }
                        }.semantics { contentDescription = "Recipe pages. Swipe right on a line to keep its words, left to drop them." }) {
                        Canvas(Modifier.fillMaxSize()) {
                            val s = scroll.value.toFloat()
                            val native = drawContext.canvas.nativeCanvas
                            for (fl in frames) {
                                if (fl.top + fl.height < s - 60f || fl.top > s + viewport + 60f) continue
                                val f = res.view.frames.first { it.fi == fl.fi }
                                val bmp = st.bitmaps[f.page.id]
                                if (f.page.isText || bmp == null) drawRect(paper.card, Offset(0f, fl.top), Size(w, fl.height))
                                else drawImage(bmp.asImageBitmap(), dstOffset = IntOffset(0, fl.top.toInt()), dstSize = IntSize(w.toInt(), fl.height.toInt()))
                                for (l in f.lines) {
                                    // plain words of a typed or pasted page are drawn as text; every unbroken run of kept words of one category is one rounded bubble behind its words
                                    if (f.page.isText) for (wd in l.words) if (!res.kept(wd.id)) { val r = res.layout.wordPx[wd.id] ?: continue; drawWord(native, paint, wd.text, r, paper.ink.toArgb()) }
                                    var i = 0
                                    while (i < l.words.size) {
                                        val cat = res.cats[l.words[i].id]; if (cat == null) { i++; continue }
                                        var j = i; while (j + 1 < l.words.size && res.cats[l.words[j + 1].id] == cat) j++
                                        val a = res.layout.wordPx[l.words[i].id]; val b = res.layout.wordPx[l.words[j].id]
                                        if (a != null && b != null) {
                                            val lr = res.layout.linePx[l.id] ?: a
                                            drawRoundRect(Color(Cats.of(cat).color), Offset(a.x - 4f, lr.y - 3f), Size(b.x + b.w - a.x + 8f, lr.h + 6f), CornerRadius(max(7f, lr.h * 0.2f)))
                                            for (k in i..j) res.layout.wordPx[l.words[k].id]?.let { r -> drawWord(native, paint, l.words[k].text, r, android.graphics.Color.WHITE) }
                                        }
                                        i = j + 1
                                    }
                                }
                                if (fl.fi != targetFi && frames.size > 1) drawRect(paper.page.copy(alpha = 0.38f), Offset(0f, fl.top), Size(w, fl.height))
                                if (fl != frames.last()) drawRect(Color(0xFF8C7A5B), Offset(0f, fl.top + fl.height), Size(w, Markup.SEAM_GAP), alpha = 0.55f)
                            }
                            if (trail.size > 1) {
                                val removing = Markup.swipeMode(trail) == "remove"
                                val pe = if (removing) androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(2f, 14f)) else null
                                val path = androidx.compose.ui.graphics.Path().apply { moveTo(trail[0].x, trail[0].y); for (k in 1 until trail.size) lineTo(trail[k].x, trail[k].y) }
                                drawPath(path, if (removing) Color.White.copy(alpha = 0.9f) else Color(0xFF7CC4FF).copy(alpha = 0.55f), style = Stroke(12.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round, pathEffect = pe))
                            }
                            boxRect?.let {
                                drawRect(Color(0xFF7CC4FF).copy(alpha = 0.16f), Offset(it.x, it.y), Size(it.w, it.h))
                                drawRect(Color(0xFF7CC4FF).copy(alpha = 0.95f), Offset(it.x, it.y), Size(it.w, it.h), style = Stroke(2.5.dp.toPx(), pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(24f, 18f))))
                            }
                        }
                    }
                    // room below the last row, so that it can be moved out from under the button, the label and the message
                    Spacer(Modifier.height(200.dp))
                }
                // the thin scroll bar on the right edge: drag it to move through the pages
                if (res.layout.height > viewport) Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(22.dp).alpha(if (boxMode) 0.35f else 1f)
                    .pointerInput(boxMode) { if (!boxMode) detectVerticalDragGestures { change, _ -> change.consume(); scope.launch { scroll.scrollTo(((change.position.y / size.height).coerceIn(0f, 1f) * scroll.maxValue).toInt()) } } }.testTag("markup-scrub")) {
                    val thumbH = max(36f, viewport * viewport / res.layout.height)
                    Box(Modifier.align(Alignment.TopEnd).offset { IntOffset(-4, if (scroll.maxValue > 0) ((viewport - thumbH) * scroll.value / scroll.maxValue).toInt() else 0) }.width(8.dp).height(with(density) { thumbH.toDp() }).clip(RoundedCornerShape(4.dp)).background(paper.green.copy(alpha = 0.6f)))
                }
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = if (endShown) 104.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // a short message for what just happened: at the lower edge, because reading and picking start at the top
                    toast?.let { m -> Box(Modifier.align(Alignment.CenterHorizontally).shadow(5.dp, RoundedCornerShape(12.dp)).background(paper.card, RoundedCornerShape(12.dp)).border(1.dp, paper.rule.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("markup-toast")) {
                        Column { Text(m.text, color = paper.ink, fontSize = 16.sp, lineHeight = 21.sp); if (m.other) InkLink(if (st.doc.recipes.size > 2) "Use the next one" else "Use the other one", { otherRecipe() }, Modifier.align(Alignment.End).testTag("markup-other")) }
                    } }
                    // which page the tools act on, and moving it
                    val n = frames.indexOfFirst { it.fi == targetFi }
                    if (frames.size > 1 && n >= 0 && vm.pickerBox == null) Row(Modifier.align(Alignment.Start).shadow(4.dp, RoundedCornerShape(24.dp)).background(paper.card, RoundedCornerShape(24.dp)).alpha(if (boxMode) 0.5f else 1f).testTag("markup-pager"), verticalAlignment = Alignment.CenterVertically) {
                        IconButtonBox("Move this page up", Glyph.Up, if (n > 0 && !boxMode) paper.heading else paper.rule, modifier = Modifier.testTag("markup-up")) { if (n > 0 && !boxMode) targetFi?.let { fi -> vm.act(MAction.MovePage(fi, -1)) } }
                        Text("Page ${n + 1} of ${frames.size}", fontSize = 16.sp, color = paper.ink, modifier = Modifier.padding(horizontal = 2.dp).semantics { liveRegion = LiveRegionMode.Polite })
                        IconButtonBox("Move this page down", Glyph.Down, if (n < frames.size - 1 && !boxMode) paper.heading else paper.rule, modifier = Modifier.testTag("markup-down")) { if (n < frames.size - 1 && !boxMode) targetFi?.let { fi -> vm.act(MAction.MovePage(fi, 1)) } }
                    }
                    // the floating category picker for the latest box: swipe the label or tap an arrow to change it, tap the label to accept
                vm.pickerBox?.let { bid ->
                    val cat = Cats.of(vm.categoryOfBox(bid))
                    Row(Modifier.align(Alignment.CenterHorizontally).shadow(6.dp, RoundedCornerShape(50)).background(paper.card, RoundedCornerShape(50)).border(1.2.dp, paper.rule, RoundedCornerShape(50)).padding(horizontal = 4.dp).testTag("markup-picker"),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButtonBox("Previous category", Glyph.ChevronLeft, paper.heading) { vm.act(MAction.Cat(bid, Cats.cycle(cat.id, -1))) }
                        Box(Modifier.weight(1f, fill = false).heightIn(min = 48.dp).clip(RoundedCornerShape(50)).background(Color(cat.color)).clickable(onClickLabel = "Accept ${cat.label}") { vm.pickerBox = null }
                            .pointerInput(bid) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                                    var dx = first.position.x - down.position.x
                                    horizontalDrag(first.id) { ch -> ch.consume(); dx = ch.position.x - down.position.x }
                                    if (abs(dx) > 40f) vm.act(MAction.Cat(bid, Cats.cycle(Cats.of(vm.categoryOfBox(bid)).id, if (dx < 0) 1 else -1)))
                                }
                            }.padding(horizontal = 18.dp, vertical = 8.dp).testTag("markup-picker-label"), contentAlignment = Alignment.Center) { Text(cat.label, Modifier.wholeWords(), textAlign = TextAlign.Center, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp) }
                        IconButtonBox("Next category", Glyph.Chevron, paper.heading) { vm.act(MAction.Cat(bid, Cats.cycle(cat.id, 1))) }
                    }
                }
                }
                // the check shows once the end of the last page is on screen: it accepts everything that is picked and makes the recipe
                if (endShown) Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Brush.verticalGradient(listOf(paper.page.copy(alpha = 0f), paper.page, paper.page))).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 12.dp), contentAlignment = Alignment.Center) {
                    PaintedButton("Make my recipe", { finishNow() }, Modifier.widthIn(max = 420.dp).fillMaxWidth().alpha(if (res.keptWords == 0) 0.45f else 1f).testTag("markup-done"), Tone.MAIN, Glyph.Check, hint = "Takes the words you picked and makes the recipe", minHeight = 60.dp, fontSize = 20.sp)
                }
            }
        }
        if (more) PaperSheet("Pick the words", { more = false }, "Swipe right along a line to keep its words, left to drop them. With the box tool you draw around a block and say what it is; swipe the label that appears to change it.") {
            SheetAction(Glyph.Check, "Make my recipe", { more = false; finishNow() }, Modifier.testTag("markup-make"))
            if (several) SheetAction(Glyph.Book, if (st.doc.recipes.size > 2) "Use the next recipe on the page" else "Use the other recipe on the page", { more = false; otherRecipe() }, Modifier.testTag("markup-more-other"))
            SheetAction(Glyph.Pencil, "Type something onto this page", { more = false; typeDialog = true }, Modifier.testTag("markup-type"), "For words the page doesn’t show.")
            SheetAction(Glyph.Repeat, "Use the automatic reading instead", { more = false; onAutomatic() }, Modifier.testTag("markup-auto"))
        }
        if (typeDialog) PaperSheet("Type onto this page", { typeDialog = false }) {
            PaperField(typed, { typed = it }, "One line per row", lines = 3, maxLines = 10, fieldTag = "markup-type-field")
            PaintedButton("Add", {
                val fl = frames.firstOrNull { it.fi == targetFi }
                if (targetFi != null && fl != null && typed.isNotBlank()) vm.act(MAction.Typed(targetFi, nowId(), typed.trim(), ((centre - fl.top) / fl.height).coerceIn(0.02f, 0.95f)))
                typed = ""; typeDialog = false
            }, Modifier.fillMaxWidth(), Tone.GREEN, enabled = typed.isNotBlank())
        }
    }
}

/** The letters of these pages: the same face as everywhere in the app. */
private fun pagePen(context: android.content.Context) = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
    typeface = runCatching { context.resources.getFont(R.font.source_sans_3) }.getOrNull() ?: android.graphics.Typeface.SANS_SERIF; fontVariationSettings = "'wght' 600"
}
private const val BOOK_PAGE = 640
/** The letters of a pasted page follow the text size, like everything else a person reads. ([wide] and the 15 are dp; the page is counted in thousandths of its width.) */
private fun lettering(context: android.content.Context, scale: Float, wide: Int): Lettering {
    val pen = pagePen(context).apply { textSize = 100f }
    return Lettering((15f * min(scale, 1.9f) / min(wide, BOOK_PAGE) * 1000f).coerceIn(34f, 90f)) { pen.measureText(it) / 100f }
}

private fun drawWord(canvas: android.graphics.Canvas, paint: Paint, text: String, r: PxRect, color: Int) {
    paint.color = color; paint.textSize = (r.h * 0.78f).coerceAtLeast(8f); paint.textScaleX = 1f
    val mw = paint.measureText(text); if (mw > 0f) paint.textScaleX = (r.w / mw).coerceIn(0.45f, 1.8f)
    canvas.drawText(text, r.x, r.y + r.h * 0.8f, paint)
}
