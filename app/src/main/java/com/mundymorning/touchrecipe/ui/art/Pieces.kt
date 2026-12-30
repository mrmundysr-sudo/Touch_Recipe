package com.mundymorning.touchrecipe.ui.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Single decorations lifted out of the owner's page art (tools/build_pieces.py). A piece carries no words and no
 * behaviour: replacing its file in assets/art/pieces changes the look and nothing else, and a missing one is simply
 * not drawn.
 */
object Pieces {
    data class Info(val width: Int, val height: Int, val dial: List<Float>? = null) { val ratio get() = width.toFloat() / height }

    private val images = ConcurrentHashMap<String, ImageBitmap>()
    @Volatile private var known: Map<String, Info>? = null

    fun info(context: Context, name: String): Info? = (known ?: read(context).also { known = it })[name]

    private fun read(context: Context): Map<String, Info> = runCatching {
        val all = JSONObject(context.assets.open("art/pieces/pieces.json").bufferedReader().use { it.readText() }).getJSONObject("pieces")
        all.keys().asSequence().associateWith { k ->
            val o = all.getJSONObject(k); val s = o.getJSONArray("size"); val d = o.optJSONArray("dial")
            Info(s.getInt(0), s.getInt(1), d?.let { a -> List(a.length()) { a.getDouble(it).toFloat() } })
        }
    }.getOrDefault(emptyMap())

    fun ready(name: String): ImageBitmap? = images[name]

    fun load(context: Context, name: String): ImageBitmap? = images[name] ?: ArtLoader.busy { read(context, name) }

    /** A picture as wide as the page: kept with the pages' art, which is given back when the phone runs short of memory. */
    fun isScene(context: Context, name: String): Boolean = (info(context, name)?.width ?: 0) >= 800
    fun path(name: String) = "art/pieces/$name.webp"

    private fun read(context: Context, name: String): ImageBitmap? = runCatching {
        context.assets.open("art/pieces/$name.webp").use { BitmapFactory.decodeStream(it) }!!
            .let { if (name == GRAIN) speckle(it) else it }.asImageBitmap()
    }.getOrNull()?.also { images[name] = it }

    /** Read while the opening picture is up, so no page ever waits for its decorations. */
    fun loadAll(context: Context) { info(context, GRAIN); known?.keys?.filterNot { isScene(context, it) }?.forEach { load(context, it) } }

    const val GRAIN = "paper_grain"

    /** Grey grain turned into darker and lighter flecks that can be laid over paper of any colour. */
    private fun speckle(grey: Bitmap): Bitmap {
        val w = grey.width; val h = grey.height; val px = IntArray(w * h); grey.getPixels(px, 0, w, 0, 0, w, h)
        for (i in px.indices) { val v = (px[i] and 0xff) - 128; px[i] = if (v < 0) (minOf(255, -v * 2) shl 24) else (minOf(255, v * 2) shl 24) or 0xffffff }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
}

@Composable
fun rememberPiece(name: String): ImageBitmap? {
    val context = LocalContext.current
    if (Pieces.isScene(context, name)) return rememberArt(Pieces.path(name))
    val image by produceState(Pieces.ready(name), name) { if (value == null) value = withContext(Dispatchers.IO) { Pieces.load(context.applicationContext, name) } }
    return image
}

/** Draws a decoration at the width it is given; its height follows. Invisible to screen readers and to touch. */
@Composable
fun ArtPiece(name: String, modifier: Modifier = Modifier, mirror: Boolean = false, alpha: Float = 1f) {
    val context = LocalContext.current
    val info = Pieces.info(context, name) ?: return
    val image = rememberPiece(name)
    Box(modifier.aspectRatio(info.ratio).clearAndSetSemantics { }) {
        if (image != null) Image(image, null, Modifier.fillMaxSize().graphicsLayer { if (mirror) scaleX = -1f; this.alpha = alpha }, contentScale = ContentScale.FillBounds, filterQuality = FilterQuality.High)
    }
}
