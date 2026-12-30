package com.mundymorning.touchrecipe.data

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.view.textclassifier.TextClassifier

/**
 * A web address copied a moment ago. The easiest way to bring in a recipe from a website is its address, so when one was just copied the
 * app offers to use it. To offer it, only Android's own label of what lies on the clipboard is looked at ("this is a web address");
 * the copied words are read when the person says so, which is also when Android shows its notice.
 */
class CopiedLink(private val context: Context, private val clock: () -> Long) {
    private val clipboard get() = context.getSystemService(ClipboardManager::class.java)

    /** When a web address was copied, if that was within the last half hour. The moment also names the copy, so one address is offered once. */
    fun since(): Long? = runCatching {
        val d = clipboard?.primaryClipDescription ?: return null
        val at = d.timestamp; val age = clock() - at
        if (at <= 0 || age < -60_000 || age > FRESH) null else at.takeIf { isAddress(d) }
    }.getOrNull()

    private fun isAddress(d: ClipDescription): Boolean {
        if (d.hasMimeType("x-chrome/link") || d.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST)) return true
        return Build.VERSION.SDK_INT >= 31 && d.classificationStatus == ClipDescription.CLASSIFICATION_COMPLETE && d.getConfidenceScore(TextClassifier.TYPE_URL) >= 0.6f
    }

    /** Everything that was copied, as text. */
    fun text(): String = runCatching { clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.let { it.text?.toString() ?: it.uri?.toString() } }.getOrNull().orEmpty().trim()

    /** The web address in what was copied; copied text often has words around it. */
    fun address(): String? = addressIn(text())

    companion object {
        private const val FRESH = 30 * 60_000L
        private val webAddress = Regex("""https?://[^\s<>"“”]+""", RegexOption.IGNORE_CASE)
        fun addressIn(text: String): String? = webAddress.find(text)?.value?.trimEnd('.', ',', ';', ')', '!', '?')?.takeIf { it.length > 10 }
        /** Nothing but an address, or an address with a word or two: "Look at this! https://…". */
        fun isJustAnAddress(text: String): Boolean = addressIn(text)?.let { u -> text.trim().length - u.length <= 60 && text.trim().lines().size <= 3 } == true
    }
}
