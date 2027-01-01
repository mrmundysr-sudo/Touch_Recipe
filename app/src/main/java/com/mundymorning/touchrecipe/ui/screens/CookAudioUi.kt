package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.core.speech.*
import com.mundymorning.touchrecipe.ui.components.AlertDialog
import com.mundymorning.touchrecipe.ui.art.*

/** The step text with the word being read (and any time amounts) marked. Joined, the pieces are the text, letter for letter; only a time is kept on one line. */
fun highlightedStep(text: String, range: Spoken.Range?, wholeStep: Boolean, time: Color, mark: Color): AnnotatedString = buildAnnotatedString {
    val shown = VoiceCommands.together(text); var at = 0
    for (p in VoiceCommands.segments(text, range)) {
        val style = SpanStyle(
            fontWeight = if (p.time) FontWeight.Bold else null, color = if (p.time) time else Color.Unspecified,
            background = if (p.spoken) mark.copy(alpha = 0.55f) else if (wholeStep) mark.copy(alpha = 0.22f) else Color.Unspecified,
        )
        withStyle(style) { append(shown, at, at + p.text.length) }; at += p.text.length
    }
}

@Composable
private fun AudioPill(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier, on: Boolean = false, words: Boolean = true) {
    val p = paperNow; val ink = if (on) p.onGreen else p.heading
    Row(
        modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) p.green else p.sage).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Ink(icon, ink, 20.dp)
        if (words) Text(label, Modifier.weight(1f, fill = false).wholeWords(line = true), color = ink, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

/** Read aloud and voice control controls for Cook Mode: one row, however large the text. For large text the timer stands in this row too ([lead]), so the step keeps its room. */
@Composable
fun CookAudioBar(st: AudioState, onPlayPause: () -> Unit, onRepeat: () -> Unit, onVoices: () -> Unit, onToggleVoice: () -> Unit, onDismiss: () -> Unit, compact: Boolean = false, lead: (@Composable RowScope.() -> Unit)? = null) {
    val p = paperNow
    var details by rememberSaveable { mutableStateOf(false) }   // the voice feedback is one line; tapping it shows the rest
    Column(Modifier.fillMaxWidth()) {
        val words = !largeText; val playLabel = when (st.speech) { "speaking" -> "Pause"; "paused" -> "Resume"; else -> "Read aloud" }
        if (lead != null) Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            lead()
            SealButton(if (st.speech == "speaking") Glyph.Pause else Glyph.Speaker, playLabel, onPlayPause, Modifier.testTag("audio-play"))
            SealButton(Glyph.Repeat, "Repeat the step", onRepeat, Modifier.testTag("audio-repeat"))
            SealButton(Glyph.Mic, "Voice control", onToggleVoice, Modifier.semantics { role = Role.Switch; stateDescription = if (st.voiceOn) "On" else "Off" }.testTag("voice-toggle"), tint = if (st.voiceOn) p.accent else null)
        }
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            AudioPill(playLabel, if (st.speech == "speaking") Glyph.Pause else Glyph.Speaker, onPlayPause, Modifier.weight(if (words && !compact) 1.32f else 1.5f).semantics { contentDescription = playLabel }.testTag("audio-play"), words = words)
            AudioPill("Repeat", Glyph.Repeat, onRepeat, Modifier.weight(1f).semantics { contentDescription = "Repeat the step" }.testTag("audio-repeat"), words = words && !compact)
            val on = st.voiceOn
            AudioPill("Voice", Glyph.Mic, onToggleVoice, Modifier.weight(1f).semantics { contentDescription = "Voice control"; role = Role.Switch; stateDescription = if (on) "On" else "Off" }.testTag("voice-toggle"), on, words && !compact)
        }
        if (st.voiceOn) {
            val line = st.status ?: when {
                !st.listening -> "Voice control paused"
                else -> "Listening for “Recipe” — say “Recipe, next step”"
            }
            val color = when (st.statusKind) { "ok" -> p.heading; "warn" -> p.accent; "armed" -> p.heading; else -> p.soft }
            Text(line, color = color, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (st.statusKind == "idle") FontWeight.Normal else FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp).clickable(onClickLabel = if (details) "Hide voice details" else "Show voice details") { details = !details }.semantics { liveRegion = LiveRegionMode.Polite }.testTag("voice-status"))
            if (details && st.heard.isNotBlank()) Text("Heard: ${st.heard}", color = p.soft, fontSize = 13.sp, modifier = Modifier.testTag("voice-heard"))
            if (details) Text(buildString {
                append(if (st.onDevice == true) "On this phone" else if (st.onDevice == false) "May use Google’s speech service" else "")
                if (st.headphones) append(" · headphones")
                st.note?.let { append(" · $it") }
            }.trimStart(' ', '·', ' '), color = p.soft, fontSize = 13.sp, modifier = Modifier.testTag("voice-info"))
            if (details) InkLink("Choose the reading voice", onVoices, Modifier.testTag("audio-voices"), Glyph.Speaker, p.heading, size = 14.sp)
        }
        st.message?.let { m ->
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("audio-message"), color = p.accent, fontSize = 14.sp, lineHeight = 18.sp)
                InkLink("OK", onDismiss, color = p.heading)
            }
        }
    }
}

/** Pick the reading voice, with a preview for each. [voices] come from the phone; "Automatic" uses the best one. */
@Composable
fun VoiceChooserDialog(voices: List<VoiceInfo>, current: String, onPreview: (String) -> Unit, onUse: (String) -> Unit, onDismiss: () -> Unit) {
    var picked by remember { mutableStateOf(current) }
    val quality = mapOf("standard" to "Standard", "enhanced" to "Enhanced", "premium" to "Premium")
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Reading voice") }, text = {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (voices.isEmpty()) Text("No other voices are available to choose on this phone.")
            val rows = if (voices.isEmpty()) emptyList() else listOf(VoiceInfo("", "Automatic", "", "")) + voices
            for (v in rows) {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (picked == v.id) paperNow.sage else Color.Transparent)
                    .selectable(picked == v.id, role = Role.RadioButton) { picked = v.id }.padding(horizontal = 8.dp).testTag("voice-pick:${v.id.ifEmpty { "auto" }}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(v.name, fontWeight = FontWeight.SemiBold)
                        Text(if (v.id.isEmpty()) "Best voice installed on this phone" else "${quality[v.quality] ?: "Standard"} · ${v.language}", fontSize = 13.sp, color = paperNow.soft)
                    }
                    TextButton({ onPreview(v.id) }, Modifier.semantics { contentDescription = "Preview ${v.name}" }) { Text("Preview") }
                }
            }
            Text("For a more natural voice, install a higher-quality voice in the phone’s Settings > System > Languages > Text-to-speech output (the exact path varies by phone). It will appear here.", fontSize = 13.sp, color = paperNow.soft)
        }
    }, confirmButton = { TextButton({ onUse(picked) }) { Text("Use this voice") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
