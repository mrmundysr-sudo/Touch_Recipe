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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.theme.BodyFont
import com.mundymorning.touchrecipe.ui.theme.StoryFont

/** A sheet of the same paper sliding up over the page. It scrolls when large text needs the room. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaperSheet(title: String?, onDismiss: () -> Unit, subtitle: String? = null, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) =
    PaperSheet(title, onDismiss, rememberModalBottomSheetState(skipPartiallyExpanded = true), subtitle, scroll, content)

/** The same, for a sheet that decides for itself whether it may be swiped away. */
@ExperimentalMaterial3Api
@Composable
fun PaperSheet(title: String?, onDismiss: () -> Unit, state: SheetState, subtitle: String? = null, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val p = paperNow
    ModalBottomSheet(
        onDismiss, sheetState = state, containerColor = p.card, contentColor = p.ink, shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
        dragHandle = { Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp), contentAlignment = Alignment.Center) { Box(Modifier.size(44.dp, 5.dp).clip(RoundedCornerShape(3.dp)).background(p.rule.copy(alpha = 0.6f)).clearAndSetSemantics { }) } },
    ) {
        Column(Modifier.fillMaxWidth().then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = 20.dp).padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
            Text(label, color = tint, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
        }
    }
}

/** A labelled field on paper. The label stays visible while typing, and the whole box is the touch target. */
@Composable
fun PaperField(value: String, onValue: (String) -> Unit, label: String, modifier: Modifier = Modifier, example: String = "", lines: Int = 1, story: Boolean = false, keyboard: KeyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), error: String? = null, fieldTag: String? = null) {
    val p = paperNow
    Column(modifier.fillMaxWidth()) {
        Text(label, color = p.heading, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp).clearAndSetSemantics { })
        OutlinedTextField(
            value, onValue, Modifier.fillMaxWidth().semantics { contentDescription = label }.then(if (fieldTag != null) Modifier.testTag(fieldTag) else Modifier), singleLine = lines == 1, minLines = lines, isError = error != null,
            placeholder = if (example.isEmpty()) null else ({ Text(example, color = p.soft.copy(alpha = 0.75f), fontFamily = if (story) StoryFont else BodyFont, fontSize = 17.sp) }),
            supportingText = error?.let { { Text(it, fontSize = 14.sp) } }, keyboardOptions = keyboard, shape = RoundedCornerShape(12.dp),
            textStyle = TextStyle(fontFamily = if (story) StoryFont else BodyFont, fontSize = if (story) 18.sp else 17.sp, lineHeight = if (story) 28.sp else 24.sp, color = p.ink),
            colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = p.lifted, unfocusedContainerColor = p.lifted, errorContainerColor = p.lifted, focusedBorderColor = p.accent, unfocusedBorderColor = p.rule.copy(alpha = 0.55f), cursorColor = p.accent),
        )
    }
}
