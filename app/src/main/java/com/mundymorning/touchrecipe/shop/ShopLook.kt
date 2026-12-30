package com.mundymorning.touchrecipe.shop

import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.data.Prefs
import com.mundymorning.touchrecipe.data.ThemeMode

/** What makes the shopping screens part of Touch Recipe: its theme choice, fonts, artwork and safe areas. */
internal object ShopLook {
    /** Honours the light/dark choice made in Touch Recipe's Themes page. */
    fun themed(base: Context): Context {
        val night = when (Prefs(base).theme.value) {
            ThemeMode.SYSTEM -> return base
            ThemeMode.DARK, ThemeMode.BERRY -> Configuration.UI_MODE_NIGHT_YES
            else -> Configuration.UI_MODE_NIGHT_NO
        }
        val config = Configuration(base.resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or night
        return base.createConfigurationContext(config)
    }

    fun night(context: Context) =
        context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /**
     * What Back does on a page, for the button and for the swipe from the edge. From Android 16 on, apps made for it are no longer asked
     * through `onBackPressed`, so every page has to say here what it does.
     */
    fun onBack(a: ComponentActivity, go: () -> kotlin.Unit) =
        a.onBackPressedDispatcher.addCallback(a, object : OnBackPressedCallback(true) { override fun handleOnBackPressed() = go() })

    /** Android 15 draws apps behind the system bars; keep controls clear of them and of the keyboard. */
    fun fitSystemBars(a: Activity) {
        val content = a.findViewById<View>(android.R.id.content) ?: return
        a.window.setBackgroundDrawable(ColorDrawable(a.getColor(R.color.dark)))
        ViewCompat.setOnApplyWindowInsetsListener(content) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    /** A part of the grocery page artwork, given in the art's own 841 x 1870 pixels so replaced art still lines up. */
    fun art(context: Context, left: Int, top: Int, right: Int, bottom: Int): Bitmap? = runCatching {
        context.assets.open("art/grocery/clean.webp").use { stream ->
            val all = BitmapFactory.decodeStream(stream) ?: return null
            val sx = all.width / 841f; val sy = all.height / 1870f
            Bitmap.createBitmap(all, (left * sx).toInt(), (top * sy).toInt(), ((right - left) * sx).toInt(), ((bottom - top) * sy).toInt())
        }
    }.getOrNull()

    /** A bitmap stretched to the view's bounds, dimmed at night. */
    class Fill(private val bitmap: Bitmap, dim: Boolean) : Drawable() {
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG).apply {
            if (dim) colorFilter = PorterDuffColorFilter(0xFF8C8C8C.toInt(), PorterDuff.Mode.MULTIPLY)
        }
        override fun draw(canvas: Canvas) = canvas.drawBitmap(bitmap, null, bounds, paint)
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { paint.colorFilter = filter }
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
    }

    /** A picture with children placed by their position on the artwork. */
    class Stage(context: Context, private val artWidth: Int, private val artHeight: Int) : ViewGroup(context) {
        private val places = HashMap<View, Rect>()
        fun place(child: View, left: Int, top: Int, right: Int, bottom: Int) { places[child] = Rect(left, top, right, bottom); addView(child) }
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            val width = MeasureSpec.getSize(widthSpec)
            val scale = width / artWidth.toFloat()
            for ((view, r) in places) view.measure(
                MeasureSpec.makeMeasureSpec((r.width() * scale).toInt(), MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec((r.height() * scale).toInt(), MeasureSpec.EXACTLY))
            setMeasuredDimension(width, (artHeight * scale).toInt())
        }
        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val scale = (r - l) / artWidth.toFloat()
            for ((view, p) in places) {
                val x = (p.left * scale).toInt(); val y = (p.top * scale).toInt()
                view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
            }
        }
    }
}
