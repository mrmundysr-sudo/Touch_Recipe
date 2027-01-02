package com.mundymorning.touchrecipe.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.BuildConfig
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont

/** In builds for trying out, the names used in tests are visible to the scripts that press real buttons (tools/device/walk.py). The store build has none of it. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.namedForTests(): Modifier = if (BuildConfig.BUILD_TYPE == "release") this else semantics { testTagsAsResourceId = true }

/** A sheet of the same paper sliding up over the page. It scrolls when large text needs the room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperSheet(title: String?, onDismiss: () -> Unit, subtitle: String? = null, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    PaperSheet(title, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true), subtitle, scroll, content)

/** The same, for a sheet that decides for itself whether it may be swiped away. */
@ExperimentalMaterial3Api
@Composable
fun PaperSheet(title: String?, onDismiss: () -> Unit, state: SheetState, subtitle: String? = null, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val p = paperNow; val clock = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()   // a tall sheet ends below the clock
    ModalBottomSheet(
        onDismiss, Modifier.padding(top = clock + 10.dp), sheetState = state, containerColor = p.card, contentColor = p.ink, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = { Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(p.rule.copy(alpha = 0.6f)).clearAndSetSemantics { }) } },
    ) {
        NotTappedTwice()
        Column(Modifier.namedForTests().fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) SectionHeading(title, size = 22.sp)
            if (subtitle != null) Text(subtitle, color = p.soft, fontSize = 15.sp, lineHeight = 21.sp)
            content()
        }
    }
}

/** One choice in a sheet: an icon, what it does, and a few plain words when the name alone may not be enough. */
@Composable
fun SheetAction(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, note: String? = null, danger: Boolean = false) {
    val p = paperNow; val tint = if (danger) p.error else p.heading
    Row(modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(12.dp)).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).padding(horizontal = 4.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.65f)), contentAlignment = Alignment.Center) { Ink(icon, tint, 22.dp) }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, Modifier.wholeWords(), color = tint, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}

/** One of the few things done most often. [tag] names it for tests; [note] is only needed when the letters are so large that it becomes a line of its own. */
class SheetTile(val icon: ImageVector, val label: String, val tag: String? = null, val note: String? = null, val go: () -> Unit)

/** Up to four of them side by side at the top of a sheet, so the list below stays short. */
@Composable
fun SheetTiles(tiles: List<SheetTile>) {
    val p = paperNow
    if (largeText) tiles.forEach { SheetAction(it.icon, it.label, it.go, if (it.tag == null) Modifier else Modifier.testTag(it.tag), it.note) }
    else Row(Modifier.fillMaxWidth().padding(bottom = 2.dp).height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEach { t ->
            Column(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.65f)).clickable(onClickLabel = t.label, role = Role.Button, onClick = t.go)
                    .then(if (t.tag == null) Modifier else Modifier.testTag(t.tag)).padding(horizontal = 5.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Ink(t.icon, p.heading, 25.dp)
                Text(t.label, Modifier.padding(top = 6.dp).wholeWords(), color = p.heading, fontSize = 14.sp, lineHeight = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
    }
}

/** A labelled field on paper. The label stays visible while typing, and the whole box is the touch target. */
@Composable
fun PaperField(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, example: String = "", lines: Int = 1, story: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), error: String? = null, fieldTag: String? = null, maxLines: Int = if (lines == 1) 1 else Int.MAX_VALUE, onDone: (() -> Unit)? = null) {
    val p = paperNow
    Column(modifier.fillMaxWidth()) {
        Text(label, color = p.heading, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp).clearAndSetSemantics { })
        OutlinedTextField(
            value, onValue, Modifier.fillMaxWidth().semantics { contentDescription = label }.then(if (fieldTag != null) Modifier.testTag(fieldTag) else Modifier), singleLine = lines == 1, minLines = lines, maxLines = maxLines, keyboardActions = if (onDone == null) androidx.compose.foundation.text.KeyboardActions.Default else androidx.compose.foundation.text.KeyboardActions { onDone() }, isError = error != null,
            placeholder = if (example.isEmpty()) null else ({ Text(example, color = p.soft.copy(alpha = 0.75f), fontFamily = if (story) StoryFont else BodyFont, fontSize = 17.sp) }),
            supportingText = error?.let { { Text(it, fontSize = 14.sp) } }, keyboardOptions = keyboard, shape = RoundedCornerShape(12.dp),
            textStyle = TextStyle(fontFamily = if (story) StoryFont else BodyFont, fontSize = if (story) 18.sp else 17.sp, lineHeight = if (story) 28.sp else 24.sp, color = p.ink),
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.lifted, unfocusedContainerColor = p.lifted, errorContainerColor = p.lifted, focusedBorderColor = p.accent, unfocusedBorderColor = p.rule.copy(alpha = 0.55f), cursorColor = p.accent),
        )
    }
}

/** One line to search by, with a magnifier and a cross to empty it. */
@Composable
fun SearchField(value: String, onValue: (String) -> Unit, example: String, modifier: Modifier = Modifier, tag: String = "search-field", focus: Boolean = false) {
    val p = paperNow; val asker = remember { androidx.compose.ui.focus.FocusRequester() }; var has by remember { mutableStateOf(false) }
    val keys = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { if (focus) runCatching { asker.requestFocus() } }
    Row(modifier.fillMaxWidth().heightIn(min = 50.dp).clip(RoundedCornerShape(25.dp)).background(p.lifted).border(if (has) 2.dp else 1.dp, if (has) p.accent else p.rule.copy(alpha = 0.7f), RoundedCornerShape(25.dp)).padding(start = 15.dp), verticalAlignment = Alignment.CenterVertically) {
        Ink(Glyph.Search, p.soft, 21.dp)
        Box(Modifier.weight(1f).padding(start = 10.dp, top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text(example, Modifier.clearAndSetSemantics { }, color = p.soft, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            androidx.compose.foundation.text.BasicTextField(value, onValue, Modifier.fillMaxWidth().focusRequester(asker).onFocusChanged { has = it.isFocused }.semantics { contentDescription = "Search" }.testTag(tag), singleLine = true,
                textStyle = androidx.compose.ui.text.TextStyle(color = p.ink, fontSize = 17.sp, fontFamily = com.mundymorning.touchrecipe.ui.theme.BodyFont), cursorBrush = androidx.compose.ui.graphics.SolidColor(p.accent),
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search), keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { keys?.hide() }))
        }
        if (value.isNotEmpty()) IconButtonBox("Clear the search", Glyph.Close, p.soft, iconSize = 18.dp) { onValue("") } else Spacer(Modifier.width(14.dp))
    }
}
