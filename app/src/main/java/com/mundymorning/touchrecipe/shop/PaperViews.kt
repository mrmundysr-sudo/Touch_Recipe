package com.mundymorning.touchrecipe.shop

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.graphics.PathParser
import com.mundymorning.touchrecipe.ui.art.Pieces
import com.mundymorning.touchrecipe.ui.art.TornShape

/** The grain of the owner's paper laid over a colour once, so a view can be filled with it as with any other bitmap. */
internal object PaperTile {
    private var grain: Bitmap? = null
    private val tiles = LruCache<Long, Bitmap>(8)

    @Synchronized fun of(context: Context, color: Int, strength: Float): Shader? {
        val key = color.toLong() shl 8 or (strength * 100).toLong()
        val tile = tiles.get(key) ?: runCatching {
            val paper = grain ?: context.assets.open(Pieces.path(Pieces.GRAIN)).use { requireNotNull(BitmapFactory.decodeStream(it)) }.also { grain = it }
            Bitmap.createBitmap(paper.width, paper.height, Bitmap.Config.ARGB_8888).also { b ->
                Canvas(b).apply { drawColor(color); drawBitmap(paper, 0f, 0f, Paint().apply { alpha = (strength * 255).toInt(); xfermode = PorterDuffXfermode(PorterDuff.Mode.OVERLAY) }) }
            }
        }.getOrNull()?.also { tiles.put(key, it) } ?: return null
        return BitmapShader(tile, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR)
    }
}

/**
 * Paper and paint for what the shopping screens still build of Android views: the same slightly uneven, hand-cut edge
 * and the same grain as on the pages drawn with Compose. [corner] and [wander] are in dp.
 */
internal class PaintedDrawable(
    context: Context, color: Int, private val corner: Int = 14, private val seed: Int = 7, private val border: Int = 0, grain: Float = 0.42f, private val wander: Float = 1.1f,
    /** A sheet that comes up from the bottom has its lower edge out of sight. */
    private val topOnly: Boolean = false,
) : Drawable() {
    private val density = Density(context)
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { this.color = color; PaperTile.of(context, color, grain)?.let { shader = it } }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = density.density * (if (border == 0) 1f else 1.2f); this.color = if (border == 0) 0x1A000000 else border }
    private var path = Path()
    override fun onBoundsChange(bounds: Rect) {
        path = if (bounds.isEmpty) Path() else TornShape(seed, wander.dp, corner.dp).path(Size(bounds.width().toFloat(), bounds.height() + if (topOnly) 40 * density.density else 0f), density).asAndroidPath().apply { offset(bounds.left.toFloat(), bounds.top.toFloat()) }
    }
    override fun draw(canvas: Canvas) { if (!path.isEmpty) { canvas.drawPath(path, fill); canvas.drawPath(path, edge) } }
    override fun setAlpha(alpha: Int) { fill.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { fill.colorFilter = filter; invalidateSelf() }
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** An aisle's round sign, as on the list. */
internal class SignDrawable(context: Context, private val look: AisleLook, dark: Boolean) : Drawable() {
    private val color = (if (dark) look.dark else look.light).toArgb()
    private val disc = PaintedDrawable(context, color, corner = 200, seed = look.sign.ordinal * 5 + 2, grain = 0.4f)
    private val white = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = 0xFFFBF3E4.toInt() }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val parts = listOf(look.sign.fill, look.sign.line, look.sign.cut).map { if (it.isEmpty()) null else PathParser.createPathFromPathData(it) }
    override fun onBoundsChange(bounds: Rect) { disc.bounds = bounds }
    override fun draw(canvas: Canvas) {
        disc.draw(canvas)
        val (fill, line, cut) = parts; val at = canvas.save()
        canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(bounds.width() / 48f, bounds.height() / 48f)
        fun stroke(p: Path, width: Float, c: Int) { pen.strokeWidth = width; pen.color = c; canvas.drawPath(p, pen) }
        if (fill != null) { canvas.drawPath(fill, white); stroke(fill, 0.5f, white.color) }
        if (line != null) stroke(line, look.sign.pen, white.color)
        if (cut != null) { if ('a' in look.sign.cut) { white.color = color; canvas.drawPath(cut, white); white.color = 0xFFFBF3E4.toInt() }; stroke(cut, look.sign.knife, color) }
        canvas.restoreToCount(at)
    }
    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(filter: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
