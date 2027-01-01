package com.mundymorning.touchrecipe.ui.components

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * Something looked at closely, over the page it belongs to and up to the edges of the screen: it goes on behind Android's clock and the line at
 * the foot, which used to lie on gray strips. [dark] says how it looks, so that the clock and the signals can be read on it. What is to be read or
 * pressed keeps clear of them by itself (WindowInsets.safeDrawing, or systemBars and displayCutout).
 */
@Composable
fun WholeScreen(onDismiss: () -> Unit, dark: Boolean, content: @Composable () -> Unit) = Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
    NotTappedTwice()
    val view = LocalView.current
    DisposableEffect(view, dark) {
        (view.parent as? DialogWindowProvider)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
            if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        }
        onDispose { }
    }
    content()
}
