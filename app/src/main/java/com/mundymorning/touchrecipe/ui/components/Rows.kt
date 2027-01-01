package com.mundymorning.touchrecipe.ui.components

import android.os.Handler
import android.os.Looper
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.mundymorning.touchrecipe.core.model.EditRow
import com.mundymorning.touchrecipe.core.model.EditRows
import com.mundymorning.touchrecipe.ui.art.*

/**
 * A keyboard on the screen reports Backspace at the very start of a field only to Android: nothing was deleted, so the field itself never
 * hears of it. This listens for exactly that. (Keys of a real keyboard arrive as key events instead.)
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun BackspaceAtStart(act: (() -> Unit)?, content: @Composable () -> Unit) {
    val now by rememberUpdatedState(act)
    val interceptor = remember {
        PlatformTextInputInterceptor { request, next ->
            next.startInputMethod(object : PlatformTextInputMethodRequest {
                override fun createInputConnection(outAttributes: EditorInfo): InputConnection = StartListener(request.createInputConnection(outAttributes)) { now?.invoke() }
            })
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}

private class StartListener(target: InputConnection, private val onStart: () -> Unit) : InputConnectionWrapper(target, false) {
    private val main = Handler(Looper.getMainLooper())
    private fun atStart() = getTextBeforeCursor(1, 0).isNullOrEmpty() && getSelectedText(0).isNullOrEmpty()
    private fun heard(before: Int, after: Int): Boolean { if (before <= 0 || after != 0 || !atStart()) return false; main.post(onStart); return true }
    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) = heard(beforeLength, afterLength) || super.deleteSurroundingText(beforeLength, afterLength)
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) = heard(beforeLength, afterLength) || super.deleteSurroundingTextInCodePoints(beforeLength, afterLength)
}

/** The words of one line. The cursor can be put somewhere by the list ([caret]) after a line was split or joined. */
@Composable
private fun RowField(row: EditRow, label: String, hint: String, invalid: Boolean, style: TextStyle, caret: Int?, onCaretSet: () -> Unit, onText: (String) -> Unit, onBreak: (String) -> Unit, onJoin: () -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier) {
    val p = paperNow; val focus = remember { FocusRequester() }
    var typed by remember { mutableStateOf(TextFieldValue(row.text, TextRange(row.text.length))) }
    // the list can change the words itself (Undo, a join): show those, with the cursor kept inside them
    val shown = if (typed.text == row.text) typed else TextFieldValue(row.text, TextRange(typed.selection.end.coerceAtMost(row.text.length)))
    val atStart by rememberUpdatedState(shown.selection.collapsed && shown.selection.start == 0)
    LaunchedEffect(caret) { if (caret != null) { typed = TextFieldValue(row.text, TextRange(caret.coerceIn(0, row.text.length))); runCatching { focus.requestFocus() }; onCaretSet() } }
    BackspaceAtStart(onJoin) {
        BasicTextField(
            shown, { v -> if ('\n' in v.text) onBreak(v.text) else { typed = v; if (v.text != row.text) onText(v.text) } },
            modifier.focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }
                .onPreviewKeyEvent { e -> if (e.type == KeyEventType.KeyDown && e.key == Key.Backspace && atStart) { onJoin(); true } else false }
                .semantics { contentDescription = label },
            textStyle = if (row.header) style.copy(fontWeight = FontWeight.Bold, color = p.heading) else style, cursorBrush = SolidColor(p.accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Default),
            decorationBox = { inner -> Box { if (row.text.isEmpty()) Text(if (invalid) "$hint (can’t be empty)" else hint, style = style, color = if (invalid) MaterialTheme.colorScheme.error else p.soft.copy(alpha = 0.8f)); inner() } },
        )
    }
}

/**
 * Lines that can be written, split with Enter, joined with Backspace, dragged by their handle, turned into a section title and removed.
 * A pasted list becomes one line for each of its own. The line being edited shows its own small tools, so the others stay quiet; screen
 * readers get the same tools as actions on every line.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditableRows(
    rows: List<EditRow>, onRows: (List<EditRow>) -> Unit, onDelete: (EditRow, Int) -> Unit, modifier: Modifier = Modifier,
    numbered: Boolean = false, hint: String, showErrors: Boolean = false, compact: Boolean = false,
    textStyle: TextStyle = TextStyle(fontSize = 17.sp, lineHeight = 23.sp, color = paperNow.ink), rowBackground: Color = paperNow.lifted, tag: String = "rows",
    /** A page that scrolls as a whole passes its own scrolling here: every line is laid out, and the page follows a line dragged to its edge. */
    page: ScrollState? = null,
    /** Two lines were joined: a moment to offer Undo. */
    onJoined: ((before: List<EditRow>) -> Unit)? = null,
    /** A line to put the cursor in, for example one that was just added. */
    focusRow: String? = null, onFocused: () -> Unit = {},
) {
    val p = paperNow; val list = rememberLazyListState(); val gap = if (compact) 5.dp else 6.dp; val gapPx = with(LocalDensity.current) { gap.toPx() }
    MovesWith(rows.map { it.id })   // the line below comes up when one goes
    val latest = remember { arrayOf(rows) }; latest[0] = rows   // read by gestures, which can move twice before the page is drawn again
    val push by rememberUpdatedState(onRows)
    fun change(next: List<EditRow>) { latest[0] = next; push(next) }
    var dragged by remember { mutableStateOf<String?>(null) }
    var delta by remember { mutableFloatStateOf(0f) }
    val heights = remember { HashMap<String, Int>() }; val tops = remember { HashMap<String, Float>() }
    var active by remember { mutableStateOf<String?>(null) }
    var caret by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(focusRow) { val id = focusRow ?: return@LaunchedEffect; caret = id to (rows.firstOrNull { it.id == id }?.text?.length ?: 0); onFocused() }
    LaunchedEffect(caret) {
        val at = caret ?: return@LaunchedEffect
        if (page == null) latest[0].indexOfFirst { it.id == at.first }.takeIf { it >= 0 }?.let { i -> if (list.layoutInfo.visibleItemsInfo.none { it.index == i }) list.scrollToItem(i) }
    }
    fun apply(r: EditRows.Result) { change(r.rows); caret = r.focus to r.caret }
    fun move(from: Int, to: Int) { if (to in latest[0].indices) change(EditRows.move(latest[0], from, to)) }
    /** The dragged line changes places with a neighbour once it covers more than half of it. */
    fun settle() {
        val l = latest[0]; val i = l.indexOfFirst { it.id == dragged }; if (i < 0) return
        val to = if (delta > 0) i + 1 else i - 1; val h = (heights[l.getOrNull(to)?.id] ?: return) + gapPx
        if (kotlin.math.abs(delta) < h * 0.6f) return
        if (page == null && (i == list.firstVisibleItemIndex || to == list.firstVisibleItemIndex)) list.requestScrollToItem(list.firstVisibleItemIndex, list.firstVisibleItemScrollOffset)
        move(i, to); delta -= if (to > i) h else -h
    }
    val screenHeight = LocalView.current.height; val edge = with(LocalDensity.current) { 110.dp.toPx() }
    // a line held near the edge of the screen pulls the rest of the list along
    LaunchedEffect(dragged) {
        while (dragged != null) {
            withFrameNanos { }
            val id = dragged ?: break; val h = heights[id] ?: continue; val top: Float; val from: Float; val until: Float
            if (page != null) { top = (tops[id] ?: continue) + delta; from = edge; until = screenHeight - edge }
            else { val at = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: continue; top = at.offset + delta; from = edge / 3; until = list.layoutInfo.viewportEndOffset - edge / 3 }
            val pull = when { top < from -> (top - from) / 9; top + h > until -> (top + h - until) / 9; else -> 0f }.coerceIn(-26f, 26f)
            if (pull != 0f) { delta += if (page != null) page.scrollBy(pull) else list.scrollBy(pull); settle() }
        }
    }

    var number = 0
    val numbers = rows.map { if (it.header) 0 else ++number }
    val line: @Composable (Int, EditRow) -> Unit = { index, row ->
        val dragging = dragged == row.id; val invalid = showErrors && row.text.isBlank()
        val name = if (row.header) "Section title" else if (numbered) "Step ${numbers[index]}" else "Item ${numbers[index]}"
        val shape = RoundedCornerShape(12.dp)
        Column(
            Modifier.fillMaxWidth().onSizeChanged { heights[row.id] = it.height }.onGloballyPositioned { tops[row.id] = it.positionInRoot().y }
                .zIndex(if (dragging) 1f else 0f).graphicsLayer { translationY = if (dragging) delta else 0f; shadowElevation = if (dragging) 14f else 0f; this.shape = shape; clip = true }
                .background(if (row.header) p.sage.copy(alpha = if (p.dark) 1f else 0.55f) else rowBackground)
                .border(if (invalid) 2.dp else if (active == row.id) 1.6.dp else 1.dp, if (invalid) MaterialTheme.colorScheme.error else if (active == row.id) p.accent else p.rule.copy(alpha = 0.4f), shape)
                .testTag("$tag:row:$index")
                .semantics {
                    customActions = buildList {
                        if (index > 0) add(CustomAccessibilityAction("Move up") { move(index, index - 1); true })
                        if (index < latest[0].lastIndex) add(CustomAccessibilityAction("Move down") { move(index, index + 1); true })
                        add(CustomAccessibilityAction(if (row.header) "Make it a normal line" else "Make it a section title") { change(EditRows.toggleHeader(latest[0], row.id)); true })
                        add(CustomAccessibilityAction("Delete") { onDelete(row, index); true })
                    }
                },
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 48.dp else 52.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(38.dp, 48.dp).semantics { contentDescription = "Move $name. Drag, or use the actions menu." }.testTag("$tag:grip:$index")
                        .pointerInput(row.id) { detectDragGestures(onDragStart = { dragged = row.id; delta = 0f }, onDragEnd = { dragged = null; delta = 0f }, onDragCancel = { dragged = null; delta = 0f }) { change, by -> change.consume(); delta += by.y; settle() } },
                    contentAlignment = Alignment.Center,
                ) { Ink(Glyph.Grip, p.soft.copy(alpha = 0.8f), 22.dp) }
                if (numbered && !row.header) { NumberSeal(numbers[index], size = 29.dp); Spacer(Modifier.width(9.dp)) }
                RowField(
                    row, name, if (row.header) "Section title, e.g. For the sauce" else hint, invalid, textStyle, caret?.takeIf { it.first == row.id }?.second, { caret = null },
                    onText = { t -> change(latest[0].map { if (it.id == row.id) it.copy(text = t) else it }) }, onBreak = { t -> apply(EditRows.split(latest[0], row.id, t)) },
                    onJoin = { val before = latest[0]; EditRows.join(before, row.id)?.let { apply(it); if (before.first { r -> r.id == row.id }.text.isNotBlank()) onJoined?.invoke(before) } },
                    onFocus = { on -> if (on) active = row.id else if (active == row.id) active = null }, modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                )
                IconButtonBox("Delete ${name.lowercase()}", Glyph.Minus, p.accent, size = 46.dp) { onDelete(row, index) }
            }
            if (active == row.id) FlowRow(Modifier.fillMaxWidth().padding(start = 38.dp, end = 6.dp).testTag("$tag:tools"), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InkLink(if (row.header) "Make it a normal line" else "Make it a section title", { change(EditRows.toggleHeader(latest[0], row.id)) }, Modifier.testTag("$tag:title"), color = p.heading, size = 15.sp)
                if (index > 0) InkLink("Up", { move(index, index - 1) }, icon = Glyph.Up, color = p.heading, hint = "Moves this line up", size = 15.sp)
                if (index < rows.lastIndex) InkLink("Down", { move(index, index + 1) }, icon = Glyph.Down, color = p.heading, hint = "Moves this line down", size = 15.sp)
            }
        }
    }
    if (page != null) Column(modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(gap)) { rows.forEachIndexed { index, row -> key(row.id) { line(index, row) } } }
    else LazyColumn(modifier.testTag(tag), state = list, verticalArrangement = Arrangement.spacedBy(gap)) { itemsIndexed(rows, key = { _, r -> r.id }) { index, row -> line(index, row) } }
}
