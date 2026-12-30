package com.mundymorning.touchrecipe.shop

import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.Drawable
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.mundymorning.touchrecipe.data.MotionPref
import com.mundymorning.touchrecipe.data.Prefs
import com.mundymorning.touchrecipe.data.ThemeMode
import com.mundymorning.touchrecipe.ui.art.PaperColors
import com.mundymorning.touchrecipe.ui.art.paperFor
import com.mundymorning.touchrecipe.ui.systemReducedMotion
import kotlin.math.min

/** What makes the shopping screens part of Touch Recipe: its theme and text size, its paper, and safe areas. */
internal object ShopLook {
    /**
     * Honours the theme and the text size chosen in Touch Recipe. Only these two are fixed here: everything else about the screen, its
     * width above all, has to go on following the phone when it is turned or unfolded.
     */
    fun themed(base: Context): Context {
        val prefs = Prefs(base); val ours = Configuration()
        when (prefs.theme.value) {
            ThemeMode.SYSTEM -> Unit
            ThemeMode.DARK, ThemeMode.BERRY -> ours.uiMode = Configuration.UI_MODE_NIGHT_YES
            else -> ours.uiMode = Configuration.UI_MODE_NIGHT_NO
        }
        ours.fontScale = min(base.resources.configuration.fontScale * prefs.textSize.value.scale, 2.2f)
        return base.createConfigurationContext(ours)
    }
    fun paper(context: Context): PaperColors = paperFor(Prefs(context).theme.value, night(context))
    /** Whether movement is to be kept to a minimum, by the app's setting or the phone's. */
    fun still(context: Context) = Prefs(context).motion.value == MotionPref.REDUCED || systemReducedMotion(context)

    fun night(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /**
     * What Back does on a page, for the button and for the swipe from the edge. From Android 16 on, apps made for it are no longer asked
     * through `onBackPressed`, so every page has to say here what it does.
     */
    fun onBack(a: ComponentActivity, go: () -> kotlin.Unit) =
        a.onBackPressedDispatcher.addCallback(a, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = go() })

    /** Android 15 draws apps behind the system bars; keep controls clear of them and of the keyboard. The paper itself goes on to the edge. */
    fun fitSystemBars(a: ComponentActivity) {
        val content = a.findViewById<View>(android.R.id.content) ?: return
        val page = paper(a)
        a.enableEdgeToEdge(if (page.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0), if (page.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0))
        a.window.setBackgroundDrawable(PaintedSheet(a, page.page.toArgb()))
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /** The page's paper from edge to edge. */
    class PaintedSheet(context: Context, color: Int) : Drawable() {
        private val paint = Paint().apply { this.color = color; PaperTile.of(context, color, 0.42f)?.let { shader = it } }
        override fun draw(canvas: Canvas) = canvas.drawRect(bounds, paint)
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }
}
