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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.core.speech.*
import com.mundymorning.touchrecipe.ui.theme.Palette

/** The step text with the word being read (and any time amounts) marked. Joined, the pieces are exactly the text. */
fun highlightedStep(text: String, range: Spoken.Range?, wholeStep: Boolean): AnnotatedString = buildAnnotatedString {
    for (p in VoiceCommands.segments(text, range)) {
        val style = SpanStyle(
            fontWeight = if (p.time) FontWeight.Bold else null, color = if (p.time) Palette.Tomato else Color.Unspecified,
            background = if (p.spoken) Palette.Brass.copy(alpha = 0.55f) else if (wholeStep) Palette.Brass.copy(alpha = 0.25f) else Color.Unspecified,
        )
        withStyle(style) { append(p.text) }
    }
}

/** Read aloud and voice control controls for Cook Mode. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CookAudioBar(st: AudioState, onPlayPause: () -> Unit, onRepeat: () -> Unit, onVoices: () -> Unit, onToggleVoice: () -> Unit, onDismiss: () -> Unit, compact: Boolean = false) {
    var details by rememberSaveable { mutableStateOf(false) }   // the voice feedback is one line; tapping it shows the rest
    val fs = if (compact) 13.sp else 15.sp; val pad = PaddingValues(horizontal = if (compact) 8.dp else 12.dp)
    Column(Modifier.fillMaxWidth().padding(top = 2.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val playLabel = when (st.speech) { "speaking" -> "Pause"; "paused" -> "Resume"; else -> "Read aloud" }
            FilledTonalButton(onPlayPause, Modifier.heightIn(min = 48.dp).testTag("audio-play"), contentPadding = pad) { Text(if (st.speech == "speaking") "⏸ $playLabel" else "▶ $playLabel", fontSize = fs) }
            OutlinedButton(onRepeat, Modifier.heightIn(min = 48.dp).testTag("audio-repeat"), contentPadding = pad) { Text("↻ Repeat", fontSize = fs) }
            OutlinedButton(onVoices, Modifier.heightIn(min = 48.dp).testTag("audio-voices"), contentPadding = pad) { Text("Voice", fontSize = fs) }
            val on = st.voiceOn
            OutlinedButton(onToggleVoice, Modifier.heightIn(min = 48.dp).semantics { role = Role.Switch; stateDescription = if (on) "On" else "Off" }.testTag("voice-toggle"),
                colors = if (on) ButtonDefaults.outlinedButtonColors(containerColor = Palette.Forest, contentColor = Palette.Cream) else ButtonDefaults.outlinedButtonColors(), contentPadding = pad) {
                Text(if (on) (if (compact) "🎙 On" else "🎙 Voice control: on") else (if (compact) "🎙 Off" else "🎙 Voice control: off"), fontSize = fs)
            }
        }
        if (st.voiceOn) {
            val line = st.status ?: when {
                !st.listening -> "Voice control paused"
                else -> "Listening for “Recipe” — say “Recipe, next step”"
            }
            val color = when (st.statusKind) { "ok" -> Palette.Forest; "warn" -> Palette.Tomato; "armed" -> Palette.Forest; else -> Palette.Ink }
            Text(line, color = color, fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, fontWeight = if (st.statusKind == "idle") FontWeight.Normal else FontWeight.Bold,
                modifier = Modifier.padding(top = 2.dp).clickable(onClickLabel = if (details) "Hide voice details" else "Show voice details") { details = !details }.semantics { liveRegion = LiveRegionMode.Polite }.testTag("voice-status"))
            if (details && st.heard.isNotBlank()) Text("Heard: ${st.heard}", color = Palette.Ink.copy(alpha = 0.7f), fontSize = 13.sp, modifier = Modifier.testTag("voice-heard"))
            if (details) Text(buildString {
                append(if (st.onDevice == true) "On this phone" else if (st.onDevice == false) "May use Google’s speech service" else "")
                if (st.headphones) append(" · headphones")
                st.note?.let { append(" · $it") }
            }.trimStart(' ', '·', ' '), color = Palette.Ink.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.testTag("voice-info"))
        }
        st.message?.let { m ->
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(m, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.testTag("audio-message"), color = Palette.Tomato, fontSize = 14.sp)
                TextButton(onDismiss) { Text("OK", color = Palette.Forest) }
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
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (picked == v.id) Palette.CreamDeep else Color.Transparent)
                    .selectable(picked == v.id, role = Role.RadioButton) { picked = v.id }.padding(horizontal = 8.dp).testTag("voice-pick:${v.id.ifEmpty { "auto" }}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                        Text(v.name, fontWeight = FontWeight.SemiBold)
                        Text(if (v.id.isEmpty()) "Best voice installed on this phone" else "${quality[v.quality] ?: "Standard"} · ${v.language}", fontSize = 13.sp, color = Palette.Ink.copy(alpha = 0.7f))
                    }
                    TextButton({ onPreview(v.id) }, Modifier.semantics { contentDescription = "Preview ${v.name}" }) { Text("Preview") }
                }
            }
            Text("For a more natural voice, install a higher-quality voice in the phone’s Settings > System > Languages > Text-to-speech output (the exact path varies by phone). It will appear here.", fontSize = 13.sp, color = Palette.Ink.copy(alpha = 0.7f))
        }
    }, confirmButton = { TextButton({ onUse(picked) }) { Text("Use this voice") } }, dismissButton = { TextButton(onDismiss) { Text("Cancel") } })
}
