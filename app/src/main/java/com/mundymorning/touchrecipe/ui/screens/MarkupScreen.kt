package com.mundymorning.touchrecipe.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.markup.*
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.data.PdfPages
import com.mundymorning.touchrecipe.ui.Routes
import com.mundymorning.touchrecipe.ui.art.ArtButton
import com.mundymorning.touchrecipe.ui.art.PageFrame
import com.mundymorning.touchrecipe.ui.components.*
import com.mundymorning.touchrecipe.ui.theme.Palette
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
class MarkupViewModel(private val c: AppContainer, val draft: ImportDraft) : ViewModel() {
    val state = androidx.compose.runtime.mutableStateOf<MarkupState>(MarkupState.Loading("Opening the pages…"))
    var actions by mutableStateOf(listOf<MAction>()); private set
    var redo by mutableStateOf(listOf<MAction>()); private set
    var pickerBox by mutableStateOf<String?>(null)

    init { viewModelScope.launch { state.value = withContext(Dispatchers.Default) { build() } } }

    private fun decode(path: java.io.File, maxEdge: Int = 1800): Bitmap? = runCatching {
        val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(path.path, b)
        var sample = 1; while (max(b.outWidth, b.outHeight) / (sample * 2) >= maxEdge) sample *= 2
        BitmapFactory.decodeFile(path.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }.getOrNull()

    private suspend fun build(): MarkupState {
        val src = draft.source
        return try {
            when (src.kind) {
                SourceKind.TEXT -> MarkupState.Ready(MarkupDocs.fromText(src.text), emptyMap())
                SourceKind.IMAGE -> {
                    val pages = ArrayList<MarkupDocs.PageIn>(); val bmps = HashMap<String, Bitmap>()
                    src.files.indices.forEach { i ->
                        val name = src.best(i) ?: return@forEach
                        val bmp = decode(c.originals.file(name)) ?: return@forEach
                        pages.add(MarkupDocs.PageIn("p$i", bmp.width, bmp.height, c.ocr.recognizeLines(bmp, i))); bmps["p$i"] = bmp
                    }
                    if (pages.isEmpty()) MarkupState.Failed("The pictures could not be opened.") else MarkupState.Ready(MarkupDocs.fromPages(pages), bmps)
                }
                SourceKind.PDF -> {
                    val f = src.files.firstOrNull()?.let { c.originals.file(it) }?.takeIf { it.isFile } ?: return MarkupState.Failed("The PDF could not be opened.")
                    val n = min(PdfPages.pageCount(f), PdfPages.MAX_OCR_PAGES)
                    val pages = ArrayList<MarkupDocs.PageIn>(); val bmps = HashMap<String, Bitmap>()
                    for (i in 0 until n) {
                        val full = PdfPages.renderPage(f, i) ?: continue
                        val lines = c.ocr.recognizeLines(full, i)
                        val shown = if (max(full.width, full.height) > 1600) Bitmap.createScaledBitmap(full, full.width * 1600 / max(full.width, full.height), full.height * 1600 / max(full.width, full.height), true) else full
                        pages.add(MarkupDocs.PageIn("p$i", full.width, full.height, lines)); bmps["p$i"] = shown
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

    /** The category the picker shows for [boxId] now (its own, or the one the person last picked for it). */
    fun categoryOfBox(boxId: String): String = (actions.lastOrNull { it is MAction.Cat && it.boxId == boxId } as? MAction.Cat)?.cat ?: (actions.firstOrNull { it is MAction.Box && it.id == boxId } as? MAction.Box)?.cat ?: "title"

    /** The draft made from the words the person kept: the same parser as every import, with the original kept. */
    fun finish(res: Resolved): ImportDraft? {
        val text = Markup.linesToText(Markup.assembleLines(res)); if (text.isBlank()) return null
        val made = TextRecipeParser.parse(text, ImportMethod.OCR)
        val keep = draft.warnings.filter { it.field == "photo" }
        return made.copy(source = draft.source, suggestedPhoto = draft.suggestedPhoto, imageCandidates = draft.imageCandidates,
            warnings = made.warnings.filter { it.field != "recipe" } + keep + ImportWarning("recipe", "Made from the words you picked. Please check quantities and steps.", Severity.INFO))
    }
}

private fun nowId() = newId()

@Composable
fun MarkupScreen(c: AppContainer, nav: NavController) {
    val draft by c.markup.request.collectAsState()
    val d = draft
    val hadRequest = remember { c.markup.request.value != null }
    // finishing clears the request and pops this page itself; only a page opened with nothing waiting (after the app was restarted) leaves on its own
    if (d == null) { if (!hadRequest) LaunchedEffect(Unit) { nav.goBackOr(Routes.IMPORT) }; return }
    val vm = vmOf("markup-${d.recipe.id}") { MarkupViewModel(c, d) }
    val st = vm.state.value
    val snack = LocalSnack.current
    val scope = rememberCoroutineScope()
    var boxTool by remember { mutableStateOf(false) }
    var typeDialog by remember { mutableStateOf(false) }
    var leave by remember { mutableStateOf(false) }
    fun useAutomatic() { c.importSession.draft.value = d; c.markup.request.value = null; nav.popBackStack() }

    PageFrame("Pick the words",
        topBar = {
            Column(Modifier.fillMaxWidth().background(Palette.CreamDeep.copy(alpha = 0.7f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ArtButton("back", "←", round = true, description = "Back", hint = "Leaves without making a recipe", onClick = { leave = true })
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text("Pick the words", fontWeight = FontWeight.Bold, fontSize = 20.sp, color = Palette.Ink)
                        Text("Swipe right on a line to keep its words, left to drop them. Box colours a block.", fontSize = 13.sp, color = Palette.Ink.copy(alpha = 0.75f), modifier = Modifier.testTag("markup-hint"))
                    }
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (cat in Cats.ALL) Box(Modifier.clip(RoundedCornerShape(50)).background(Color(cat.color)).padding(horizontal = 10.dp, vertical = 3.dp)) { Text(cat.label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }
        },
    ) {
        when (st) {
            is MarkupState.Loading -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) { CircularProgressIndicator(); Spacer(Modifier.height(12.dp)); Text(st.message, color = Palette.Ink) }
            is MarkupState.Failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(st.message, color = Palette.Ink, fontSize = 17.sp); BigButton("Use the automatic reading", { useAutomatic() }, Modifier.testTag("markup-auto"))
            }
            is MarkupState.Ready -> MarkupWorkspace(c, vm, st, boxTool, { boxTool = it }, { typeDialog = true }, onDone = { res ->
                val made = vm.finish(res)
                if (made == null) scope.launch { snack.showSnackbar("Nothing is picked yet. Swipe right across the recipe's words, or use Box.") }
                else { c.importSession.draft.value = made; c.markup.request.value = null; nav.popBackStack() }
            }, onAutomatic = { useAutomatic() }, typeDialog = typeDialog, onTypeDismiss = { typeDialog = false })
        }
    }
    if (leave) AlertDialog(onDismissRequest = { leave = false }, title = { Text("Leave without making a recipe?") },
        text = { Text("Nothing is saved. You can instead use the automatic reading and fix it on the next screen.") },
        confirmButton = { TextButton({ leave = false; c.markup.request.value = null; c.importSession.clear(); nav.popBackStack() }) { Text("Leave") } },
        dismissButton = { Row { TextButton({ leave = false; useAutomatic() }) { Text("Use automatic reading") }; TextButton({ leave = false }) { Text("Stay") } } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MarkupWorkspace(c: AppContainer, vm: MarkupViewModel, st: MarkupState.Ready, boxTool: Boolean, setBoxTool: (Boolean) -> Unit, openType: () -> Unit,
                            onDone: (Resolved) -> Unit, onAutomatic: () -> Unit, typeDialog: Boolean, onTypeDismiss: () -> Unit) {
    val density = LocalDensity.current
    val scroll = rememberScrollState()
    var trail by remember { mutableStateOf(listOf<Pt>()) }
    var boxRect by remember { mutableStateOf<PxRect?>(null) }
    var typed by remember { mutableStateOf("") }
    var viewport by remember { mutableFloatStateOf(1000f) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val res = remember(st, vm.actions, w) { Markup.resolve(st.doc, vm.actions, w) }
        val resNow by rememberUpdatedState(res)
        val boxToolNow by rememberUpdatedState(boxTool)
        val centre = scroll.value + viewport / 2
        val activeFi = res.layout.frames.firstOrNull { centre >= it.top && centre <= it.top + it.height }?.fi ?: res.layout.frames.minByOrNull { abs((it.top + it.height / 2) - centre) }?.fi
        val paint = remember { Paint().apply { isAntiAlias = true } }
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged { viewport = it.height.toFloat() }) {
                Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = !boxTool)) {
                    Box(Modifier.fillMaxWidth().height(with(density) { res.layout.height.toDp() }).testTag("markup-pages")
                        .pointerInput(boxTool) {
                            awaitEachGesture {
                                val down = awaitFirstDown(requireUnconsumed = false)
                                val start = down.position
                                if (!boxToolNow) {
                                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                                    var pts = listOf(Pt(start.x, start.y), Pt(first.position.x, first.position.y)); trail = pts
                                    val ended = horizontalDrag(first.id) { ch -> ch.consume(); pts = pts + Pt(ch.position.x, ch.position.y); trail = pts }
                                    trail = emptyList()
                                    if (ended) vm.act(Markup.finalize(MAction.Mark(pts), resNow))
                                } else {
                                    val first = awaitTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                                    var cur = first.position
                                    fun rect() = PxRect(min(start.x, cur.x), min(start.y, cur.y), abs(cur.x - start.x), abs(cur.y - start.y))
                                    boxRect = rect()
                                    val ended = drag(first.id) { ch -> ch.consume(); cur = ch.position; boxRect = rect() }
                                    val r = rect(); boxRect = null
                                    if (ended && r.w > 6f && r.h > 6f) {
                                        val id = nowId()
                                        val raw = Markup.finalize(MAction.Box(id, r, start.y, "title"), resNow) as MAction.Box
                                        if (raw.ids.orEmpty().isNotEmpty()) {
                                            val g = MarkupGuess.guessBoxCategory(Markup.linesOfIds(resNow, raw.ids.orEmpty()), if (resNow.chosen) resNow.active else null, resNow.medianH.toDouble())
                                            vm.act(raw.copy(cat = g.id)); vm.pickerBox = id
                                        }
                                    }
                                }
                            }
                        }.semantics { contentDescription = "Recipe pages. Swipe right on a line to keep its words, left to drop them." }) {
                        Canvas(Modifier.fillMaxSize()) {
                            val s = scroll.value.toFloat()
                            for (fl in res.layout.frames) {
                                if (fl.top + fl.height < s - 60f || fl.top > s + viewport + 60f) continue
                                val f = res.view.frames.first { it.fi == fl.fi }
                                val bmp = st.bitmaps[f.page.id]
                                if (f.page.isText || bmp == null) drawRect(Color(0xFFFBF4E6), Offset(0f, fl.top), Size(w, fl.height))
                                else drawImage(bmp.asImageBitmap(), dstOffset = IntOffset(0, fl.top.toInt()), dstSize = IntSize(w.toInt(), fl.height.toInt()))
                                drawRect(Color(0xFFB9A98A), Offset(0f, fl.top), Size(w, fl.height), style = Stroke(2f))
                                val canvas = drawContext.canvas.nativeCanvas
                                for (l in f.lines) for (wd in l.words) {
                                    val r = res.layout.wordPx[wd.id] ?: continue
                                    val cat = res.cats[wd.id]
                                    if (cat == null && !f.page.isText) continue
                                    if (cat != null) drawRoundRect(Color(Cats.of(cat).color).copy(alpha = 0.92f), Offset(r.x - 1f, r.y - 1f), Size(r.w + 2f, r.h + 2f), CornerRadius(5f))
                                    paint.color = if (cat != null) android.graphics.Color.WHITE else 0xFF3A2D20.toInt()
                                    paint.textSize = (r.h * 0.78f).coerceAtLeast(8f); paint.textScaleX = 1f
                                    val mw = paint.measureText(wd.text); if (mw > 0f) paint.textScaleX = (r.w / mw).coerceIn(0.5f, 1.6f)
                                    canvas.drawText(wd.text, r.x, r.y + r.h * 0.8f, paint)
                                }
                                if (fl.fi != activeFi && res.layout.frames.size > 1) drawRect(Color.Black.copy(alpha = 0.35f), Offset(0f, fl.top), Size(w, fl.height))
                            }
                            if (trail.size > 1) for (i in 1 until trail.size) drawLine(Color(0xFFCF4A27), Offset(trail[i - 1].x, trail[i - 1].y), Offset(trail[i].x, trail[i].y), 6f)
                            boxRect?.let { drawRect(Color(0xFFCF4A27), Offset(it.x, it.y), Size(it.w, it.h), style = Stroke(4f)) }
                        }
                    }
                }
                // the floating category picker for the latest box: swipe the label or tap an arrow to change it, tap the label to accept
                vm.pickerBox?.let { bid ->
                    val cat = Cats.of(vm.categoryOfBox(bid))
                    Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).clip(RoundedCornerShape(50)).background(Palette.Cream).border(1.5.dp, Palette.Brass, RoundedCornerShape(50)).padding(horizontal = 4.dp).testTag("markup-picker"),
                        verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ vm.act(MAction.Cat(bid, Cats.cycle(cat.id, -1))) }, Modifier.semantics { contentDescription = "Previous category" }) { Text("‹", fontSize = 24.sp, color = Palette.Ink) }
                        Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(50)).background(Color(cat.color)).clickable(onClickLabel = "Accept ${cat.label}") { vm.pickerBox = null }
                            .pointerInput(bid) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    val first = awaitHorizontalTouchSlopOrCancellation(down.id) { ch, _ -> ch.consume() } ?: return@awaitEachGesture
                                    var dx = first.position.x - down.position.x
                                    horizontalDrag(first.id) { ch -> ch.consume(); dx = ch.position.x - down.position.x }
                                    if (abs(dx) > 40f) vm.act(MAction.Cat(bid, Cats.cycle(Cats.of(vm.categoryOfBox(bid)).id, if (dx < 0) 1 else -1)))
                                }
                            }.padding(horizontal = 18.dp, vertical = 8.dp).testTag("markup-picker-label"), contentAlignment = Alignment.Center) { Text(cat.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp) }
                        TextButton({ vm.act(MAction.Cat(bid, Cats.cycle(cat.id, 1))) }, Modifier.semantics { contentDescription = "Next category" }) { Text("›", fontSize = 24.sp, color = Palette.Ink) }
                    }
                }
            }
            // the tools sit below the pages, so they never cover the words
            Column(Modifier.fillMaxWidth().background(Palette.CreamDeep.copy(alpha = 0.8f)).padding(horizontal = 6.dp, vertical = 4.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ToolButton("Undo", "markup-undo", vm.actions.isNotEmpty()) { vm.undo() }
                    ToolButton("Redo", "markup-redo", vm.redo.isNotEmpty()) { vm.redoIt() }
                    ToolButton(if (boxTool) "Box: on" else "Box", "markup-box", true, selected = boxTool) { setBoxTool(!boxTool) }
                    ToolButton("Clear page", "markup-erase", activeFi != null) { activeFi?.let { vm.act(MAction.EraseFrame(it)) } }
                    ToolButton("Remove page", "markup-delete", activeFi != null && res.view.frames.size > 1) { activeFi?.let { vm.act(MAction.DeleteFrame(it)) } }
                    ToolButton("Page ↑", "markup-up", activeFi != null && res.view.frames.size > 1) { activeFi?.let { vm.act(MAction.MovePage(it, -1)) } }
                    ToolButton("Page ↓", "markup-down", activeFi != null && res.view.frames.size > 1) { activeFi?.let { vm.act(MAction.MovePage(it, 1)) } }
                    ToolButton("Type", "markup-type", activeFi != null) { openType() }
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onAutomatic, Modifier.testTag("markup-auto")) { Text("Use automatic reading", color = Palette.Forest, fontSize = 14.sp) }
                    BigButton("Make recipe", { onDone(res) }, Modifier.weight(1f).testTag("markup-done"))
                }
            }
        }
        if (typeDialog) AlertDialog(onDismissRequest = onTypeDismiss, title = { Text("Type text onto this page") },
            text = { OutlinedTextField(typed, { typed = it }, Modifier.fillMaxWidth().testTag("markup-type-field"), label = { Text("Text (one line each)") }, minLines = 3) },
            confirmButton = { TextButton({
                val fl = res.layout.frames.firstOrNull { it.fi == activeFi }
                if (activeFi != null && fl != null && typed.isNotBlank()) vm.act(MAction.Typed(activeFi, nowId(), typed.trim(), ((centre - fl.top) / fl.height).coerceIn(0.02f, 0.95f)))
                typed = ""; onTypeDismiss()
            }) { Text("Add") } }, dismissButton = { TextButton(onTypeDismiss) { Text("Cancel") } })
    }
}

@Composable
private fun ToolButton(label: String, tag: String, enabled: Boolean, selected: Boolean = false, onClick: () -> Unit) {
    val colors = if (selected) ButtonDefaults.outlinedButtonColors(containerColor = Palette.Forest, contentColor = Palette.Cream) else ButtonDefaults.outlinedButtonColors()
    OutlinedButton(onClick, Modifier.heightIn(min = 44.dp).testTag(tag), enabled = enabled, colors = colors, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label, fontSize = 14.sp) }
}
