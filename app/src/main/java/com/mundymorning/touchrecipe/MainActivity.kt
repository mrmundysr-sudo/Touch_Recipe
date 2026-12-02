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
import com.mundymorning.touchrecipe.ui.TouchRecipeRoot

class MainActivity : ComponentActivity() {
    private val container get() = (application as TouchRecipeApplication).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (savedInstanceState == null) handleIntent(intent)
        setContent { TouchRecipeRoot(container, activity = this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** "Import to Touch Recipe" (Android Share): text/links, images and PDFs go to the Import screen, never straight to the library. */
    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // a Touch Recipe share file (from Messages, email, Drive, ...) opens the add-recipes preview, never the web/photo importer
        val fileUri: Uri? = when (intent.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND -> if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
            else -> null
        }
        if (fileUri != null && isRecipeShare(fileUri, intent.type)) { container.pendingRecipeFile.value = fileUri; intent.action = null; return }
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

    private fun isRecipeShare(uri: Uri, type: String?): Boolean {
        if (type == com.mundymorning.touchrecipe.core.share.RecipeShare.MIME) return true
        val ext = ".${com.mundymorning.touchrecipe.core.share.RecipeShare.EXT}"
        if (uri.lastPathSegment?.lowercase()?.endsWith(ext) == true) return true
        if (uri.scheme != "content") return false
        return runCatching { contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0)?.lowercase()?.endsWith(ext) else false } }.getOrNull() == true
    }
}
