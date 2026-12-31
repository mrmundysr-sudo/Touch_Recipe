package com.mundymorning.touchrecipe.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.AppContainer
import com.mundymorning.touchrecipe.data.TimerAlarm
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.components.PaperSheet
import com.mundymorning.touchrecipe.ui.components.SheetAction
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The owner's brass kitchen clock with a dial that really counts: the red part is the time left. */
@Composable
fun BrassClock(left: Float, modifier: Modifier = Modifier) {
    val info = Pieces.info(LocalContext.current, "brass_clock") ?: return
    val dial = info.dial ?: return
    Box(modifier.aspectRatio(info.ratio).clearAndSetSemantics { }) {
        ArtPiece("brass_clock", Modifier.fillMaxSize())
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width * dial[0], size.height * dial[1]); val r = size.width * dial[2]
            fun at(turn: Float, d: Float) = Offset(c.x + sin(turn * 2 * PI.toFloat()) * r * d, c.y - cos(turn * 2 * PI.toFloat()) * r * d)
            drawCircle(Color(0xFFFBF3E0), r, c)
            val f = left.coerceIn(0f, 1f)
            if (f > 0f) drawArc(Color(0xFFD5492B), -90f, 360f * f, true, Offset(c.x - r * 0.86f, c.y - r * 0.86f), Size(r * 1.72f, r * 1.72f), alpha = 0.9f)
            for (i in 0 until 12) drawLine(Color(0xFF4A3A22), at(i / 12f, 0.97f), at(i / 12f, if (i % 3 == 0) 0.78f else 0.87f), r * (if (i % 3 == 0) 0.07f else 0.045f), StrokeCap.Round)
            drawLine(Color(0xFF2A2118), c, at(f, 0.72f), r * 0.09f, StrokeCap.Round)
            drawCircle(Color(0xFFB58A3C), r * 0.13f, c); drawCircle(Color(0xFF6B4A1C), r * 0.13f, c, style = Stroke(r * 0.035f))
        }
    }
}

/** Covers Cook Mode so wet hands and a cloth can't press anything. Timers, voice control and the volume buttons keep working. */
@Composable
fun SplashLock(onOpen: () -> Unit) {
    val p = paperNow; val fill = remember { Animatable(0f) }; val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize().testTag("splash-lock").pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } } }, contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 22.dp).tornPaper(p.lifted, p.fiber, seed = 77, lift = 5.dp).padding(horizontal = 26.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(78.dp).semantics { contentDescription = "Unlock the screen"; role = Role.Button; onClick("Unlock") { onOpen(); true } }.testTag("splash-unlock")
                    .pointerInput(Unit) { awaitEachGesture {
                        awaitFirstDown().consume()
                        val job = scope.launch { fill.animateTo(1f, tween(700, easing = LinearEasing)); onOpen() }
                        waitForUpOrCancellation()?.consume()
                        if (fill.value < 1f) { job.cancel(); scope.launch { fill.animateTo(0f, tween(160)) } }
                    } },
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val s = 6.dp.toPx(); val box = Size(size.width - s, size.height - s)
                    drawCircle(p.sage); drawArc(p.rule.copy(alpha = 0.4f), 0f, 360f, false, Offset(s / 2, s / 2), box, style = Stroke(s))
                    drawArc(p.accent, -90f, 360f * fill.value, false, Offset(s / 2, s / 2), box, style = Stroke(s, cap = StrokeCap.Round))
                }
                Ink(Glyph.Lock, p.heading, 34.dp)
            }
            Text("Press and hold to unlock", Modifier.padding(top = 8.dp), color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A switch with its meaning written beside it; the whole row is the touch target. */
/** How long the screen stays on when nobody touches the recipe, turns a step or speaks to it. */
const val AWAKE_MS = 3_600_000L

/** The screen stays on while someone is cooking. A recipe forgotten on the counter must not empty the battery overnight: an hour after the last of [uses] the phone may sleep as always. */
@Composable
fun AwakeWhileUsed(on: Boolean, vararg uses: Any?) {
    val view = androidx.compose.ui.platform.LocalView.current
    LaunchedEffect(view, on, *uses) { view.keepScreenOn = on; if (on) { kotlinx.coroutines.delay(AWAKE_MS); view.keepScreenOn = false } }
    DisposableEffect(view) { onDispose { view.keepScreenOn = false } }
}

@Composable
fun SwitchRow(icon: ImageVector?, label: String, on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, note: String? = null) {
    val p = paperNow
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).clip(RoundedCornerShape(12.dp)).toggleable(on, role = Role.Switch, onValueChange = onChange).padding(horizontal = 4.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) { Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(p.sage.copy(alpha = if (p.dark) 1f else 0.65f)), contentAlignment = Alignment.Center) { Ink(icon, p.heading, 22.dp) }; Spacer(Modifier.width(14.dp)) }
        Column(Modifier.weight(1f)) {
            Text(label, color = p.heading, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, color = p.soft, fontSize = 14.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(on, null, colors = SwitchDefaults.colors(checkedTrackColor = p.green, checkedThumbColor = p.onGreen, uncheckedTrackColor = p.card, uncheckedThumbColor = p.soft, uncheckedBorderColor = p.soft))
    }
}

/** What makes cooking with messy hands easier, in one place. */
@Composable
fun CookComforts(c: AppContainer, voiceOn: Boolean, onVoice: () -> Unit, onVoices: () -> Unit, onLock: () -> Unit, onDismiss: () -> Unit) {
    val awake by c.prefs.keepAwake.collectAsState(); val volume by c.prefs.volumeSteps.collectAsState(); val buzz by c.prefs.timerVibrate.collectAsState()
    val context = LocalContext.current; var onTime by remember { mutableStateOf(TimerAlarm.canRingOnTime(context)) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) { val o = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) onTime = TimerAlarm.canRingOnTime(context) }; owner.lifecycle.addObserver(o); onDispose { owner.lifecycle.removeObserver(o) } }
    PaperSheet("While you cook", onDismiss) {
        SwitchRow(Glyph.Eye, "Keep the screen on", awake, { c.prefs.setKeepAwake(it) }, note = "Until it’s left alone for an hour")
        SwitchRow(Glyph.Speaker, "Volume buttons turn the steps", volume, { c.prefs.setVolumeSteps(it) }, Modifier.testTag("volume-steps"), "Down for the next step, up for the one before. Press with a knuckle when your hands are messy.")
        SwitchRow(Glyph.Mic, "Voice control", voiceOn, { onVoice() }, note = "Say “Recipe, next step”.")
        SwitchRow(Glyph.Bell, "Vibrate when a timer ends", buzz, { c.prefs.setTimerVibrate(it) })
        SheetAction(Glyph.Lock, "Lock the screen against splashes", onLock, note = "For wet hands or wiping the screen. Press and hold to unlock.")
        SheetAction(Glyph.Speaker, "Choose the reading voice", onVoices)
        if (!onTime) SheetAction(Glyph.Timer, "Let timers ring exactly on time", { TimerAlarm.askToRingOnTime(context) }, note = "Android may delay them while the phone is asleep. Turn on “Alarms & reminders” for Touch Recipe.")
    }
}
