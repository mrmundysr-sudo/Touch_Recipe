package com.mundymorning.touchrecipe.ui.components

import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.Window
import androidx.compose.foundation.selection.toggleable as switched
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.hypot

/**
 * Many people tap twice, everywhere. When the first tap opens a page, a sheet or a question, or makes a list close up, the second one lands on
 * something nobody has seen yet, let alone aimed at: it pressed a button of the new page, or closed the question again. That tap is left out. So is
 * the one that would take the first back at once: a tick, an opened answer, a timer that has just been started. Nor does a third or a fourth one
 * count, as children tap. Whatever else stays in its place may be tapped as quickly as one likes.
 * Only taps are meant: a finger that slides or scrolls is heard at once, and the tap after it is a first one. (iPhone: www/js/ui/secondtap.js)
 */
object SecondTap {
    private const val QUICK = 500L     // milliseconds from one touch to the next
    private const val RHYTHM = 1200L   // milliseconds from the tap that counted: whoever still goes on tapping after that means it
    private var at = 0L
    private var touched = 0L
    private var x = 0f
    private var y = 0f
    private var fromX = 0f
    private var fromY = 0f
    private var window = 0
    private var moved = false
    private var dropping = false

    /** Something else lies under the finger now than a moment ago. A window of its own need not say so. */
    fun moved() { moved = true }

    /** Whether [e], on its way to the window [to], belongs to such a tap. [near]: how far apart two taps of one finger may lie. */
    fun drops(e: MotionEvent, to: Int, near: Float): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            dropping = (moved || to != window) && e.eventTime - touched in 0 until QUICK && e.eventTime - at < RHYTHM && hypot(e.rawX - x, e.rawY - y) <= near
            touched = e.eventTime; fromX = e.rawX; fromY = e.rawY
            if (!dropping) { moved = false; window = to; at = e.eventTime; x = e.rawX; y = e.rawY }
        } else if (e.pointerCount > 1 || hypot(e.rawX - fromX, e.rawY - fromY) > near * 2 / 3) { dropping = false; touched = -QUICK }   // no tap: a finger slides, or there are two
        return dropping
    }
}

/** Keeps such taps out of this window. */
fun Window.withoutSecondTaps() {
    val inner = callback ?: return
    if (inner !is Sieve) callback = Sieve(inner, 30 * context.resources.displayMetrics.density)
}

private class Sieve(private val inner: Window.Callback, private val near: Float) : Window.Callback by inner {
    private var held: MotionEvent? = null   // how a touch began that is left out as long as it may be a tap

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) { held?.recycle(); held = null }
        if (SecondTap.drops(event, System.identityHashCode(this), near)) { if (held == null) held = MotionEvent.obtain(event); return true }
        held?.let { held = null; inner.dispatchTouchEvent(it); it.recycle() }   // it slides: the page gets the whole of it after all
        return inner.dispatchTouchEvent(event)
    }

    // added to Android later, with a beginning of their own: those are not handed on by themselves
    override fun onPointerCaptureChanged(hasCapture: Boolean) = inner.onPointerCaptureChanged(hasCapture)
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = inner.onProvideKeyboardShortcuts(data, menu, deviceId)
}

/** For a page whose rows move up when one of them goes, or down when one is added: whenever [what] is another. */
@Composable
fun MovesWith(what: Any?) = LaunchedEffect(what) { SecondTap.moved() }

/** Something to tick, or to switch on. */
fun Modifier.toggleable(value: Boolean, enabled: Boolean = true, role: Role? = null, onValueChange: (Boolean) -> Unit) = switched(value, enabled, role) { SecondTap.moved(); onValueChange(it) }

/** First thing inside a sheet or a question, which lie in a window of their own. */
@Composable
fun NotTappedTwice() {
    val view = LocalView.current
    DisposableEffect(view) { (view.parent as? DialogWindowProvider)?.window?.withoutSecondTaps(); onDispose { } }
}

/** A question over the page. The tap that follows the one that asked it neither answers the question nor closes it. */
@Composable
fun AlertDialog(
    onDismissRequest: () -> Unit, confirmButton: @Composable () -> Unit, modifier: Modifier = Modifier, dismissButton: @Composable (() -> Unit)? = null, icon: @Composable (() -> Unit)? = null,
    title: @Composable (() -> Unit)? = null, text: @Composable (() -> Unit)? = null, properties: DialogProperties = DialogProperties(),
) = androidx.compose.material3.AlertDialog(onDismissRequest, { NotTappedTwice(); confirmButton() }, modifier, dismissButton, icon, title, text, properties = properties)
