package com.mundymorning.touchrecipe.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import com.mundymorning.touchrecipe.data.PhotoStore
import com.mundymorning.touchrecipe.ui.art.paperNow
import com.mundymorning.touchrecipe.ui.theme.DisplayFont
import com.mundymorning.touchrecipe.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/** A share of what this phone gives the app, so a large tablet keeps a whole page of photos and an old phone never runs out. */
private val bitmapCache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 6).coerceIn(16L * 1024 * 1024, 96L * 1024 * 1024).toInt()) { override fun sizeOf(key: String, value: Bitmap) = value.byteCount }

private class Shown(val bitmap: Bitmap?, val done: Boolean)

/** Recipe photo with a safe placeholder: missing or unreadable files never break layout, and nothing flashes while a photo is being read. */
@Composable
fun PhotoImage(store: PhotoStore, name: String?, modifier: Modifier, fallbackText: String = "", maxEdge: Int = 700, description: String? = null, scale: ContentScale = ContentScale.Crop, instead: (@Composable () -> Unit)? = null) {
    val key = name?.let { "$it@$maxEdge" }
    var shown by remember(key) { mutableStateOf(key?.let { bitmapCache.get(it) }?.let { Shown(it, true) } ?: Shown(null, name == null)) }
    LaunchedEffect(key) { if (!shown.done) shown = Shown(load(key!!, maxEdge) { store.file(name!!) }, true) }
    val m = if (description != null) modifier.semantics { contentDescription = description } else modifier
    val image = shown.bitmap
    if (image != null) Image(image.asImageBitmap(), null, m, contentScale = scale)
    else if (shown.done && instead != null) Box(m) { instead() }
    else Box(m.background(if (shown.done) Palette.Forest.copy(alpha = 0.88f) else paperNow.line.copy(alpha = 0.5f)), contentAlignment = Alignment.Center) {
        if (shown.done) Text(fallbackText.trim().take(1).uppercase().ifEmpty { "✦" }, color = Palette.Cream, fontFamily = DisplayFont, fontSize = 34.sp)
    }
}

/** A photo to draw by hand on something: null until it has been read, and when there is none. */
@Composable
fun rememberPhoto(store: PhotoStore, name: String?, maxEdge: Int): androidx.compose.ui.graphics.ImageBitmap? {
    val key = name?.let { "$it@$maxEdge" }
    var bitmap by remember(key) { mutableStateOf(key?.let { bitmapCache.get(it) }) }
    LaunchedEffect(key) { if (bitmap == null && key != null) bitmap = load(key, maxEdge) { store.file(name) } }
    return bitmap?.asImageBitmap()
}

/** Reads a photo ahead of time, for a page that is about to turn to it. */
suspend fun warmPhoto(store: PhotoStore, name: String, maxEdge: Int) { val key = "$name@$maxEdge"; if (bitmapCache.get(key) == null) load(key, maxEdge) { store.file(name) } }

/** A picture from any file (an original card, a page), upright and at its own proportions. */
@Composable
fun FileImage(file: java.io.File, modifier: Modifier = Modifier, maxEdge: Int = 900, description: String? = null, scale: ContentScale = ContentScale.Fit) {
    val key = "${file.path}@$maxEdge"
    var shown by remember(key) { mutableStateOf(bitmapCache.get(key)?.let { Shown(it, true) } ?: Shown(null, false)) }
    LaunchedEffect(key) { if (!shown.done) shown = Shown(load(key, maxEdge) { file }, true) }
    val image = shown.bitmap; val m = if (description != null) modifier.semantics { contentDescription = description } else modifier
    // cropped, it fills the space it is given; otherwise the space takes the picture's own shape
    val own = scale != ContentScale.Crop
    if (image != null) Image(image.asImageBitmap(), null, if (own) m.aspectRatio(image.width.toFloat() / image.height.coerceAtLeast(1)) else m, contentScale = scale)
    else Box((if (own) m.aspectRatio(1.45f) else m).background(paperNow.line.copy(alpha = 0.5f)))
}

/**
 * A picture to read from: a photographed card or page fills the width, and can be pinched, dragged and double-tapped to look closer.
 */
@Composable
fun ZoomPicture(file: java.io.File, description: String, modifier: Modifier = Modifier, maxEdge: Int = 2600) {
    val key = "${file.path}@$maxEdge"
    var shown by remember(key) { mutableStateOf(bitmapCache.get(key)?.let { Shown(it, true) } ?: Shown(null, false)) }
    LaunchedEffect(key) { if (!shown.done) shown = Shown(load(key, maxEdge) { file }, true) }
    val image = shown.bitmap
    BoxWithConstraints(modifier.clipToBounds().background(androidx.compose.ui.graphics.Color(0xFF2A241C)).semantics { contentDescription = description }) {
        if (image == null) return@BoxWithConstraints
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat(); val tall = w * image.height / image.width.coerceAtLeast(1)
        var zoom by remember(key) { mutableFloatStateOf(1f) }
        var at by remember(key, h) { mutableStateOf(Offset(0f, if (tall < h) (h - tall) / 2 else 0f)) }
        fun kept(o: Offset, z: Float) = Offset(o.x.coerceIn(w - w * z, 0f), if (tall * z < h) (h - tall * z) / 2 else o.y.coerceIn(h - tall * z, 0f))
        fun closer(z: Float, around: Offset) { val n = z.coerceIn(1f, 6f); at = kept(around - (around - at) * (n / zoom), n); zoom = n }
        Image(image.asImageBitmap(), null, Modifier.fillMaxSize()
            .pointerInput(key, h) { detectTransformGestures { centre, pan, by, _ -> closer(zoom * by, centre); at = kept(at + pan, zoom) } }
            .pointerInput(key, h) { detectTapGestures(onDoubleTap = { closer(if (zoom < 1.8f) 2.6f else 1f, it) }) }
            .graphicsLayer { transformOrigin = TransformOrigin(0f, 0f); scaleX = zoom; scaleY = zoom; translationX = at.x; translationY = at.y },
            alignment = Alignment.TopStart, contentScale = ContentScale.FillWidth)
    }
}

private suspend fun load(key: String, maxEdge: Int, from: () -> java.io.File): Bitmap? = bitmapCache.get(key) ?: withContext(Dispatchers.IO) { runCatching { upright(from(), maxEdge) }.getOrNull() }?.also { bitmapCache.put(key, it) }

private fun upright(f: java.io.File, maxEdge: Int): Bitmap? {
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, b)
    var sample = 1
    while (max(b.outWidth, b.outHeight) / (sample * 2) >= maxEdge) sample *= 2
    val bmp = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val turn = runCatching { androidx.exifinterface.media.ExifInterface(f).rotationDegrees }.getOrDefault(0)
    return if (turn == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, true)
}

/** Frees decoded pictures when Android asks for memory. They are read again when needed. */
fun forgetPictures() = bitmapCache.evictAll()
