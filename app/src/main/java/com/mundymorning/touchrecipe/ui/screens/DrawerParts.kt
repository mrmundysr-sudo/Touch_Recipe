package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.ui.art.*

/** A page of the junk drawer: its name, the way back, and cards of paper one under the other. */
@Composable
fun UtilityPage(title: String, onBack: () -> Unit, corner: String? = "sage_sprig", cornerWidth: Dp = 96.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    PlainPage(title, onBack, corner, cornerWidth, scrolled = scroll::value) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 4.dp, bottom = 28.dp).testTag("utility:$title"), verticalArrangement = Arrangement.spacedBy(16.dp), content = content)
    }
}

/** One card of paper with what belongs together on it. */
@Composable
fun PaperGroup(title: String?, modifier: Modifier = Modifier, note: String? = null, gap: Dp = 8.dp, content: @Composable ColumnScope.() -> Unit) {
    val p = paperNow
    Column(modifier.fillMaxWidth().tornPaper(p.card, p.fiber, seed = title.hashCode() and 0xff).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(gap)) {
        if (title != null) SectionHeading(title, size = 21.sp)
        if (note != null) Words(note, soft = true)
        content()
    }
}

/** A few plain sentences. */
@Composable
fun Words(text: String, modifier: Modifier = Modifier, soft: Boolean = false) = Text(text, modifier, color = if (soft) paperNow.soft else paperNow.ink, fontSize = 16.sp, lineHeight = 22.sp)

/** An icon on a round seal, for the state of something. */
@Composable
fun Seal(icon: ImageVector, good: Boolean, size: Dp = 52.dp) {
    val p = paperNow
    Box(Modifier.size(size).clip(CircleShape).background(if (good) p.sage else p.apricot).border(1.5.dp, p.rule.copy(alpha = 0.7f), CircleShape), contentAlignment = Alignment.Center) { Ink(icon, p.heading, size * 0.52f) }
}

/** One of a few answers, with a line that says what it means. */
@Composable
fun ChoiceCard(title: String, detail: String, on: Boolean, onPick: () -> Unit, modifier: Modifier = Modifier) {
    val p = paperNow
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (on) p.sage.copy(alpha = if (p.dark) 1f else 0.6f) else p.lifted).border(if (on) 2.dp else 1.dp, if (on) p.green else p.rule.copy(alpha = 0.6f), RoundedCornerShape(14.dp))
        .selectable(on, role = Role.RadioButton, onClick = onPick).padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, Modifier.wholeWords(), color = p.heading, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(detail, color = p.soft, fontSize = 15.sp, lineHeight = 20.sp)
        }
        Box(Modifier.padding(start = 12.dp).size(26.dp).clip(CircleShape).background(if (on) p.green else p.card).border(1.5.dp, if (on) p.green else p.rule, CircleShape), contentAlignment = Alignment.Center) { if (on) Ink(Glyph.Check, p.onGreen, 16.dp) }
    }
}
