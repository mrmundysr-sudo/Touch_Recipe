package com.mundymorning.touchrecipe.ui.components

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import com.mundymorning.touchrecipe.core.timer.CookTimer
import com.mundymorning.touchrecipe.ui.art.*
import com.mundymorning.touchrecipe.ui.theme.Palette
import com.mundymorning.touchrecipe.data.BackupManager
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Snackbar access for undo actions anywhere in the UI. */
val LocalSnack = staticCompositionLocalOf<SnackbarHostState> { SnackbarHostState() }

/** Minds the work that pages begin: on a full phone a heart, a planned meal or the next step in Cook Mode cannot be written down. The app goes on and says so. */
val LocalMinder = staticCompositionLocalOf<CoroutineExceptionHandler?> { null }
/** For what a tap begins on a page. Compose's own scope ends with the first thing that fails in it, and every later tap would do nothing. */
@Composable fun rememberScope(minder: CoroutineExceptionHandler? = LocalMinder.current): CoroutineScope {
    val own: CoroutineScope = rememberCoroutineScope()
    return remember(own, minder) { if (minder == null) own else CoroutineScope(own.coroutineContext + SupervisorJob(own.coroutineContext[Job]) + minder) }
}

/** Lives as long as the app is on screen: for a message, and its Undo, about something done on a page the person has already left. */
val LocalAppScope = staticCompositionLocalOf<CoroutineScope?> { null }
@Composable fun rememberLastingScope(): CoroutineScope { val own = rememberScope(); return LocalAppScope.current ?: own }

/** Runs what a tap begins. Another tap while that is going on, or right after it, before the page shows what came of it, does nothing: many people tap twice. */
class Once(private val scope: CoroutineScope) {
    private var running: Job? = null
    operator fun invoke(work: suspend () -> Unit) { if (running?.isActive != true) running = scope.launch { work(); delay(CookTimer.DOUBLE_TAP_MS) } }
}
@Composable fun rememberOnce(scope: CoroutineScope = rememberScope()): Once = remember(scope) { Once(scope) }

/** "Save" below words that were written in a sheet. The sheet closes when they are on the phone. On a full phone it stays open with them, and [NotKeptYet] says why. */
class Saving(private val scope: CoroutineScope) {
    private var running: Job? = null
    var failed by mutableStateOf(false); private set
    operator fun invoke(work: suspend () -> Unit) {
        if (running?.isActive != true) running = scope.launch { failed = false; try { work(); delay(CookTimer.DOUBLE_TAP_MS) } catch (e: Exception) { if (!BackupManager.notWritten(e)) throw e; failed = true } }
    }
}
@Composable fun rememberSaving(): Saving { val scope = rememberLastingScope(); return remember(scope) { Saving(scope) } }
@Composable fun NotKeptYet(saving: Saving) {
    if (saving.failed) Text("This couldn’t be saved. The phone may be full. What you wrote is still here.", Modifier.padding(vertical = 4.dp).semantics { liveRegion = LiveRegionMode.Polite }.testTag("not-kept-yet"), color = paperNow.error, fontSize = 15.sp, lineHeight = 21.sp)
}

/** Shows a message now: an older message never blocks a newer, more relevant one. A long one stays longer, so it can be read to its end.
 *  It goes when its coroutine does. Said on a page that is closing, or from an effect whose own key changes, it needs [rememberLastingScope]. */
suspend fun SnackbarHostState.say(message: String) { currentSnackbarData?.dismiss(); showSnackbar(message, duration = if (message.length > 70) SnackbarDuration.Long else SnackbarDuration.Short) }

suspend fun SnackbarHostState.undoable(message: String, onUndo: suspend () -> Unit) {
    currentSnackbarData?.dismiss()
    val r = showSnackbar(message, actionLabel = "Undo", withDismissAction = true, duration = SnackbarDuration.Long)
    if (r == SnackbarResult.ActionPerformed) onUndo()
}

/** Keeps the place of something whose words are still being read: it is neither seen nor spoken before they are true. A button must be disabled until then as well. */
fun Modifier.onceKnown(known: Boolean): Modifier = if (known) this else graphicsLayer { alpha = 0f }.clearAndSetSemantics { }

/** Softly fades the bottom edge of a scrolling region so a row cut off by the artwork frame dissolves instead of being sliced in half. */
fun Modifier.fadeBottom(height: androidx.compose.ui.unit.Dp = 30.dp): Modifier = this
    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        val h = height.toPx().coerceAtMost(size.height / 2)
        drawRect(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - h, endY = size.height),
            topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - h), size = androidx.compose.ui.geometry.Size(size.width, h), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
        )
    }

/** Text that shrinks (down to [minScale]) to stay inside a fixed artwork region instead of clipping. */
@Composable
fun FitText(
    text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1, minScale: Float = 0.55f,
    color: Color = style.color, textAlign: androidx.compose.ui.text.style.TextAlign? = null,
) {
    var scale by remember(text, style.fontSize) { mutableFloatStateOf(1f) }
    Text(
        text, modifier = modifier, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, textAlign = textAlign,
        style = style.copy(fontSize = style.fontSize * scale, lineHeight = if (style.lineHeight.isSpecified) style.lineHeight * scale else style.lineHeight),
        onTextLayout = { if (it.hasVisualOverflow && scale > minScale) scale = (scale * 0.9f).coerceAtLeast(minScale) },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, destructive: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(text) },
        confirmButton = { TextButton(onClick = { onConfirm() }, colors = if (destructive) ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error) else ButtonDefaults.textButtonColors()) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Large, text-labelled action with a generous touch target. */
@Composable
fun BigButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, primary: Boolean = true, icon: ImageVector? = null) =
    PaintedButton(label, onClick, modifier, if (primary) Tone.MAIN else Tone.PAPER, icon, enabled, fontSize = 17.sp)

/** 48dp touch target with a drawn icon and an accessibility label. */
@Composable
fun IconButtonBox(label: String, icon: ImageVector, tint: Color, size: Dp = 48.dp, iconSize: Dp = 24.dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(size).clip(CircleShape).clickable(onClickLabel = label, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Ink(icon, tint, iconSize) }
}

@Composable
fun Chip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, small: Boolean = false) {
    // selection is conveyed by a check mark and weight, never by colour alone
    val p = paperNow
    FilterChip(
        selected, { SecondTap.moved(); onClick() }, label = { Text(label, Modifier.padding(vertical = 5.dp), fontSize = if (small) 14.5.sp else 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = if (selected) androidx.compose.ui.text.font.FontWeight.SemiBold else null) },
        leadingIcon = if (selected || icon != null) ({ Ink(if (selected) Glyph.Check else icon!!, if (selected) p.onGreen else p.soft, 18.dp) }) else null,
        modifier = modifier.heightIn(min = 44.dp).semantics { this.selected = selected }, shape = RoundedCornerShape(12.dp),
        colors = FilterChipDefaults.filterChipColors(containerColor = p.lifted, labelColor = p.ink, selectedContainerColor = p.green, selectedLabelColor = p.onGreen),
        border = FilterChipDefaults.filterChipBorder(enabled = true, selected = selected, borderColor = p.rule.copy(alpha = 0.7f), selectedBorderColor = p.green),
    )
}

/** Back control for pages whose artwork has no back arrow (Collection, Planner). Code-rendered so it stays accessible. */
@Composable
fun BackChip(onClick: () -> Unit, modifier: Modifier = Modifier) = SealButton(Glyph.Back, "Back", onClick, modifier.testTag("back-chip"), hint = "Go back")

/**
 * Five tappable stars. [rating] 0 = not rated; tapping the star that is already the rating clears it ([onRate] gets 0).
 * Each star is a 48dp touch target.
 */
@Composable
fun StarRating(rating: Int, onRate: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = paperNow
    Row(modifier.semantics { contentDescription = if (rating > 0) "Rating: $rating of 5 stars" else "Not rated" }.testTag("star-rating"), verticalAlignment = Alignment.CenterVertically) {
        for (n in 1..5) {
            Box(
                Modifier.size(45.dp, 48.dp).clickable(onClickLabel = if (n == rating) "Clear the rating" else "Rate $n of 5 stars", role = Role.Button) { onRate(com.mundymorning.touchrecipe.core.model.nextRating(rating, n)) }
                    .semantics { contentDescription = "$n star${if (n > 1) "s" else ""}"; selected = n <= rating }.testTag("star:$n"),
                contentAlignment = Alignment.Center,
            ) { Ink(if (n <= rating) Glyph.StarFull else Glyph.Star, if (n <= rating) p.rule else p.soft.copy(alpha = 0.7f), 33.dp) }
        }
    }
}

/** Small read-only stars for recipe cards (nothing is drawn when unrated). */
@Composable
fun StarsMini(rating: Int, modifier: Modifier = Modifier, size: Dp = 14.dp, tint: Color = Palette.Brass) {
    if (rating <= 0) return
    Row(modifier.clearAndSetSemantics { }.testTag("stars-mini"), horizontalArrangement = Arrangement.spacedBy(1.dp)) { for (n in 1..5) Ink(if (n <= rating) Glyph.StarFull else Glyph.Star, if (n <= rating) tint else tint.copy(alpha = 0.6f), size) }
}
