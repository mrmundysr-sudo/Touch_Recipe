package com.mundymorning.touchrecipe.print

import android.content.Context
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** Turns finished pages into a PDF file, and hands them to the phone's print service. */
object Printing {
    /** Sharp at arm's length and still a file that can be mailed; a print shop's book gets [BOOK]. */
    const val HOME = 240
    const val BOOK = 300

    /**
     * Writes [leaves] to [target]. Letters and lines are written first, as letters and lines. The photographs are added to that file one
     * at a time as JPEG, so a book with hundreds of them neither fills the memory nor becomes hundreds of megabytes.
     */
    suspend fun write(context: Context, leaves: List<Leaf>, title: String, target: File, dpi: Int = HOME, said: (Int, Int) -> Unit = { _, _ -> }): File = withContext(Dispatchers.IO) {
        val letters = File.createTempFile("letters", ".pdf", context.cacheDir)
        try { letters(leaves, letters); photographs(context, letters, leaves, title, target, dpi, said) } finally { letters.delete() }
    }

    private suspend fun letters(leaves: List<Leaf>, target: File) {
        val doc = PdfDocument()
        try {
            leaves.forEachIndexed { i, leaf ->
                coroutineContext.ensureActive()
                val page = doc.startPage(PdfDocument.PageInfo.Builder(leaf.sheet.width.roundToInt(), leaf.sheet.height.roundToInt(), i + 1).create()); leaf.letters(page.canvas); doc.finishPage(page)
            }
            target.outputStream().buffered().use(doc::writeTo)
        } finally { doc.close() }
    }

    internal suspend fun photographs(context: Context, letters: File, leaves: List<Leaf>, title: String, target: File, dpi: Int = HOME, said: (Int, Int) -> Unit = { _, _ -> }): File {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(letters, MemoryUsageSetting.setupTempFileOnly().setTempDir(context.cacheDir)).use { pdf ->
            pdf.documentInformation.apply { this.title = title; creator = "Touch Recipe" }
            leaves.forEachIndexed { i, leaf ->
                coroutineContext.ensureActive(); said(i + 1, leaves.size)
                if (leaf.shots.isNotEmpty()) PDPageContentStream(pdf, pdf.getPage(i), PDPageContentStream.AppendMode.APPEND, true, true).use { page ->
                    for (s in leaf.shots) leaf.jpeg(s, dpi)?.let { (bytes, w, h) -> page.drawImage(PDImageXObject(pdf, ByteArrayInputStream(bytes), COSName.DCT_DECODE, w, h, 8, PDDeviceRGB.INSTANCE), s.x, leaf.sheet.height - s.y - s.h, s.w, s.h) }
                }
            }
            target.parentFile?.mkdirs(); target.outputStream().buffered().use { pdf.save(it) }
        }
        return target
    }

    /** Opens the phone's print page, which can also save a PDF. [make] sets the pages again when someone picks other paper there. */
    fun print(context: Context, title: String, sheet: Sheet, scope: CoroutineScope, make: suspend (Sheet) -> List<Leaf>) {
        val size = when { sheet.small -> PrintAttributes.MediaSize.NA_INDEX_4X6.asLandscape(); sheet.width == Sheet.A4.width -> PrintAttributes.MediaSize.ISO_A4; else -> PrintAttributes.MediaSize.NA_LETTER }
        val wanted = PrintAttributes.Builder().setMediaSize(size).setMinMargins(PrintAttributes.Margins.NO_MARGINS).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
        (context.getSystemService(Context.PRINT_SERVICE) as PrintManager).print(title, PaperAdapter(context.applicationContext, title, scope, make), wanted)
    }

    /** A file name from a title: letters, digits and spaces, never empty. */
    fun fileName(title: String): String = title.replace(Regex("[^\\p{L}\\p{N} '’&-]"), " ").replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { "Recipe" } + ".pdf"
}

private class PaperAdapter(private val context: Context, private val title: String, private val scope: CoroutineScope, private val make: suspend (Sheet) -> List<Leaf>) : PrintDocumentAdapter() {
    private var sheet: Sheet? = null; private var leaves: List<Leaf> = emptyList()

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, cancel: CancellationSignal?, done: LayoutResultCallback, extras: Bundle?) {
        val size = new.mediaSize ?: PrintAttributes.MediaSize.NA_LETTER; val m = new.minMargins; fun points(mils: Int) = (mils * 72 / 1000f)
        val next = Sheet.of(points(size.widthMils).rounded(), points(size.heightMils).rounded(), points(maxOf(m?.leftMils ?: 0, m?.topMils ?: 0, m?.rightMils ?: 0, m?.bottomMils ?: 0)))
        if (next == sheet && leaves.isNotEmpty()) { done.onLayoutFinished(info(), false); return }
        val job = scope.launch {
            try { val set = withContext(Dispatchers.Default) { make(next) }; leaves = set; sheet = next; if (set.isEmpty()) done.onLayoutFailed("There is nothing to print.") else done.onLayoutFinished(info(), true) }
            catch (e: CancellationException) { done.onLayoutCancelled(); throw e } catch (e: Exception) { done.onLayoutFailed("These pages couldn’t be made.") }
        }
        cancel?.setOnCancelListener { job.cancel() }
    }
    private fun Float.rounded() = roundToInt().toFloat()
    private fun info() = PrintDocumentInfo.Builder(Printing.fileName(title)).setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(leaves.size).build()

    override fun onWrite(pages: Array<out PageRange>?, to: ParcelFileDescriptor, cancel: CancellationSignal?, done: WriteResultCallback) {
        val job = scope.launch {
            val file = File.createTempFile("print", ".pdf", context.cacheDir)
            try {
                Printing.write(context, leaves, title, file)
                withContext(Dispatchers.IO) { ParcelFileDescriptor.AutoCloseOutputStream(to).use { out -> file.inputStream().use { it.copyTo(out) } } }
                done.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
            } catch (e: CancellationException) { done.onWriteCancelled(); throw e } catch (e: Exception) { done.onWriteFailed("These pages couldn’t be written.") } finally { file.delete() }
        }
        cancel?.setOnCancelListener { job.cancel() }
    }
}
