package com.mundymorning.touchrecipe

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import com.mundymorning.touchrecipe.data.ImportInput
import com.mundymorning.touchrecipe.shop.openShopping
import com.mundymorning.touchrecipe.ui.TouchRecipeRoot
import com.mundymorning.touchrecipe.ui.components.withoutSecondTaps

class MainActivity : ComponentActivity() {
    companion object { const val EXTRA_ROUTE = "route" }

    private val container get() = (application as TouchRecipeApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.withoutSecondTaps()
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        com.mundymorning.touchrecipe.ui.StartClock.mark("activity")
        if (savedInstanceState == null) handleIntent(intent)
        setContent { TouchRecipeRoot(container, activity = this) }
    }

    /** Cook Mode can use the volume buttons to turn the steps. Everywhere else, and while a step is read aloud, they stay volume buttons. */
    @android.annotation.SuppressLint("RestrictedApi")   // lint mistakes the activity's own method for a library's inner one
    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val turn = container.volumeKeys
        if (turn == null || (event.keyCode != android.view.KeyEvent.KEYCODE_VOLUME_UP && event.keyCode != android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) return super.dispatchKeyEvent(event)
        if (event.action == android.view.KeyEvent.ACTION_DOWN && event.repeatCount == 0) turn(event.keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP)
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        // Tapping the app icon mid-shop: this activity is singleTask, so the list was just cleared off the top. Bring it back.
        if (intent.action == Intent.ACTION_MAIN && container.shoppingOpen) openShopping(this)
    }

    /** "Import to Touch Recipe" (Android Share): text/links, images and PDFs go to the Import screen, never straight to the library. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(EXTRA_ROUTE)?.let { container.pendingRoute.value = it; intent.removeExtra(EXTRA_ROUTE) }
        // a Touch Recipe share file (from Messages, email, Drive, ...) opens the add-recipes preview, never the web/photo importer
        val fileUri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            else -> null
        }
        if (fileUri != null && isRecipeShare(contentResolver, fileUri, intent.type, intent.action == Intent.ACTION_VIEW)) { container.pendingRecipeFile.value = fileUri; intent.action = null; return }
        val input: ImportInput? = when (intent.action) {
            Intent.ACTION_SEND -> {
                val type = intent.type.orEmpty()
                val stream: Uri? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                when {
                    stream != null && type == "application/pdf" -> ImportInput.Pdf(stream)
                    stream != null && type.startsWith("image/") -> ImportInput.Image(stream)
                    stream != null -> ImportInput.File(stream, type)
                    !text.isNullOrBlank() -> container.importer.classify(text)
                    else -> null
                }
            }
            Intent.ACTION_VIEW -> intent.data?.let { if (it.scheme == "http" || it.scheme == "https") ImportInput.Url(it.toString()) else null }
            else -> null
        }
        if (input != null) { container.pendingShare.value = input; intent.action = null }
    }
}

/** Whether a file from another app belongs on the page for shared recipes. [opened]: it was tapped, not shared to the app. */
internal fun isRecipeShare(resolver: android.content.ContentResolver, uri: Uri, type: String?, opened: Boolean): Boolean {
    if (type == com.mundymorning.touchrecipe.core.share.RecipeShare.MIME) return true
    if (opened && type == "application/octet-stream") return true   // a file without a name, tapped in an email: the page that receives it looks inside and passes on what is something else
    val ext = ".${com.mundymorning.touchrecipe.core.share.RecipeShare.EXT}"
    if (uri.lastPathSegment?.lowercase()?.endsWith(ext) == true) return true
    if (uri.scheme != "content") return false
    return runCatching { resolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.lowercase()?.endsWith(ext) else false } }.getOrNull() == true
}
