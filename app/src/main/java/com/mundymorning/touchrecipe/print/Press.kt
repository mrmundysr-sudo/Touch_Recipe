package com.mundymorning.touchrecipe.print

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import android.text.style.LeadingMarginSpan
import android.text.style.MetricAffectingSpan
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.res.ResourcesCompat
import androidx.exifinterface.media.ExifInterface
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.ui.art.Pieces
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * A sheet of paper, in points (72 to the inch). [bleed] is the edge a printer trims off: a picture may run into it, words never do.
 * Everything on a page is placed from these numbers, so a book size for a print shop is one more line here and nothing else.
 */
data class Sheet(val label: String, val width: Float, val height: Float, val side: Float, val top: Float, val foot: Float, val bleed: Float = 0f) {
    /** A card for the recipe box: smaller letters, no pictures. */
    val small get() = min(width, height) < 400f

    companion object {
        val LETTER = Sheet("US Letter", 612f, 792f, 54f, 50f, 58f)
        val A4 = Sheet("A4", 595f, 842f, 52f, 52f, 60f)
        val CARD = Sheet("Recipe card, 4 × 6 in", 432f, 288f, 24f, 20f, 33f)
        /** What print shops bind; trimmed on all sides. Not offered on screen yet. */
        val BOOK = Sheet("Book, 8 × 10 in", 576f, 720f, 54f, 50f, 56f, bleed = 9f)
        val home = listOf(LETTER, A4, CARD)

        fun named(label: String): Sheet = (home + BOOK).firstOrNull { it.label == label } ?: usual()
        /** Letter in North and Central America, Colombia, Venezuela, Chile and the Philippines; A4 everywhere else. */
        fun usual(country: String = java.util.Locale.getDefault().country): Sheet = if (country in setOf("US", "CA", "MX", "GT", "SV", "HN", "NI", "CR", "PA", "CO", "VE", "CL", "PR", "DO", "PH")) LETTER else A4
        /** The layout for paper of this size, with at least the edge the printer cannot reach. */
        fun of(width: Float, height: Float, edge: Float = 0f): Sheet {
            val like = if (min(width, height) < 400f) CARD else if (height / width > 1.35f) A4 else LETTER
            return like.copy(label = if (width == like.width && height == like.height) like.label else "Paper", width = width, height = height, side = max(like.side, edge + 6), top = max(like.top, edge + 6), foot = max(like.foot, edge + 26))
        }
    }
}

/** A photograph on a page: which one, and its frame in points. The middle of the picture fills the frame. */
class Shot(val file: File, val x: Float, val y: Float, val w: Float, val h: Float)

/** One finished page: its letters and lines, and where its photographs go. They are read only while the page is drawn, so a book of hundreds of recipes needs no more memory than one page. */
class Leaf internal constructor(val sheet: Sheet, val name: String, private val marks: List<(Canvas) -> Unit>, val shots: List<Shot>, private val pictures: Pictures, /** The words poured onto it, for tests: nothing may be left off the paper. */ internal val told: List<String> = emptyList()) {
    /** Everything but the photographs. */
    fun letters(canvas: Canvas) = marks.forEach { it(canvas) }

    /** The page as a picture for the screen, on [paper]. */
    fun picture(width: Int, paper: Int): Bitmap {
        val scale = width / sheet.width; val b = Bitmap.createBitmap(width, (sheet.height * scale).toInt(), Bitmap.Config.ARGB_8888)
        b.eraseColor(paper); val c = Canvas(b); c.scale(scale, scale); letters(c)
        for (s in shots) pictures.cut(s.file, s.w, s.h, scale)?.let { p -> c.drawBitmap(p, null, RectF(s.x, s.y, s.x + s.w, s.y + s.h), Paint(Paint.FILTER_BITMAP_FLAG)); p.recycle() }
        return b
    }

    /** One photograph as it goes into a file for printing: cut to its frame, at [dpi]. */
    internal fun jpeg(shot: Shot, dpi: Int): Triple<ByteArray, Int, Int>? = pictures.cut(shot.file, shot.w, shot.h, dpi / 72f)?.let { b ->
        val out = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 88, out); Triple(out.toByteArray(), b.width, b.height).also { b.recycle() }
    }
}

/** The letters of the printed page: the same faces as on the screen, in sizes made for paper. */
internal class Faces(private val context: Context) {
    private val faces = HashMap<Int, Typeface>()
    private fun face(id: Int) = faces.getOrPut(id) { ResourcesCompat.getFont(context, id) ?: Typeface.SERIF }
    private fun pen(font: Int, size: Float, color: Int, heavy: Int = font) = Pen(TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG).apply {
        typeface = face(font); textSize = size * Pen.FINE; this.color = color; hinting = Paint.HINTING_OFF
    }, face(heavy))
    fun display(size: Float, color: Int = Print.GREEN) = pen(R.font.print_display, size, color)
    fun serif(size: Float, color: Int = Print.INK, heavy: Boolean = false) = pen(if (heavy) R.font.print_serif_bold else R.font.print_serif, size, color, R.font.print_serif_bold)
    fun italic(size: Float, color: Int = Print.SOFT) = pen(R.font.print_serif_italic, size, color)
    fun sans(size: Float, color: Int = Print.INK, heavy: Boolean = false) = pen(if (heavy) R.font.print_sans_bold else R.font.print_sans, size, color, R.font.print_sans_bold)
    fun hand(size: Float, color: Int = Print.PENCIL) = pen(R.font.print_hand, size, color)
    /** Small spaced capitals, for labels. Spaced wider than this, a program that reads the file takes every letter for a word ("S E R V E S"). */
    fun caps(size: Float, color: Int = Print.GREEN) = sans(size, color, heavy = true).apply { paint.letterSpacing = 0.085f }
}

/**
 * Writes in one face, size and color. Android gives every word a width of whole pixels, and on paper a pixel is a whole point: the gaps
 * between words would come out uneven. So the letters are set [FINE] times larger than they are printed, and drawn that much smaller.
 */
internal class Pen(val paint: TextPaint, val heavy: Typeface) {
    val rise: Float get() = -paint.fontMetrics.ascent / FINE
    val drop: Float get() = paint.fontMetrics.descent / FINE
    fun width(text: String): Float = paint.measureText(text) / FINE
    fun write(c: Canvas, text: String, x: Float, base: Float) = small(c, x, base) { c.drawText(text, 0f, 0f, paint) }
    /** Ends at [x]. */
    fun right(c: Canvas, text: String, x: Float, base: Float) = write(c, text, x - width(text), base)
    fun centred(c: Canvas, text: String, x: Float, base: Float) = write(c, text, x - width(text) / 2, base)
    /** As much of [text] as fits, on one line. */
    fun cut(text: String, width: Float): String = TextUtils.ellipsize(text.replace('\n', ' '), paint, max(0f, width) * FINE, TextUtils.TruncateAt.END).toString()

    companion object {
        const val FINE = 16f
        inline fun small(c: Canvas, x: Float, y: Float, draw: () -> Unit) { c.save(); c.translate(x, y); c.scale(1 / FINE, 1 / FINE); draw(); c.restore() }
    }
}

/** Heavier letters inside a line, for the amounts of a list. */
private class Heavy(private val face: Typeface) : MetricAffectingSpan() {
    override fun updateMeasureState(p: TextPaint) { p.typeface = face }
    override fun updateDrawState(p: TextPaint) = updateMeasureState(p)
}

internal object Print {
    const val INK = 0xFF2B251D.toInt(); const val SOFT = 0xFF6F6454.toInt(); const val GREEN = 0xFF17402F.toInt(); const val ACCENT = 0xFFB8391D.toInt()
    const val BRASS = 0xFFB48A3E.toInt(); const val HAIR = 0xFFD9CDB6.toInt(); const val PENCIL = 0xFF5B4A35.toInt()

    fun line(width: Float, color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = width; this.color = color; strokeCap = Paint.Cap.ROUND }
    fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    fun frame(c: Canvas, w: Float, h: Float) { c.drawRect(1.2f, 1.6f, w + 1.2f, h + 1.6f, fill(0x22000000)); c.drawRect(0f, 0f, w, h, fill(0xFFFFFFFF.toInt())); c.drawRect(0f, 0f, w, h, line(0.5f, HAIR)) }

    private val parts = mapOf("1/2" to "½", "1/4" to "¼", "3/4" to "¾", "1/3" to "⅓", "2/3" to "⅔", "1/8" to "⅛", "3/8" to "⅜", "5/8" to "⅝", "7/8" to "⅞")
    private val fraction = Regex("""(?<![\d/])(?:(\d+)[ -])?([1-7]/[2348])(?![\d/])"""); private val range = Regex("""(?<=[\d½¼¾⅓⅔⅛⅜⅝⅞]) ?- ?(?=\d)""")
    /** Amounts the way a book prints them: "1 1/2 cups" becomes "1½ cups" and "3-4 lb" becomes "3–4 lb". */
    fun amounts(text: String): String = fraction.replace(text) { m -> parts[m.groupValues[2]]?.let { m.groupValues[1] + it } ?: m.value }.replace(range, "–")

    private val amount = Regex("""^(?:about |approx\.? )?[\d¼½¾⅐-⅞][\d¼½¾⅐-⅞./,\s–-]*""")
    /** An ingredient with its amount in heavier letters, and what does not fit on the line set in a little. */
    fun ingredient(text: String, indent: Float, pen: Pen): CharSequence = SpannableString(text).apply {
        amount.find(text)?.let { m -> setSpan(Heavy(pen.heavy), 0, m.value.trimEnd().length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
        setSpan(LeadingMarginSpan.Standard(0, (indent * Pen.FINE).roundToInt()), 0, length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
    }
}

/** Something that stands in a column. [before] is the room it wants above it, unless it is the first; [keep]: never the last thing on a page. */
internal sealed class Part(val before: Float, val keep: Boolean) {
    abstract val height: Float
    open val says: String? get() = null
    abstract fun draw(canvas: Canvas)
    open fun shots(x: Float, y: Float): List<Shot> = emptyList()
    /** The same in a column of another width. */
    open fun across(width: Float): Part = this
}

internal class Thing(override val height: Float, before: Float = 0f, keep: Boolean = false, private val photo: ((Float, Float) -> Shot)? = null, override val says: String? = null, private val paint: (Canvas) -> Unit) : Part(before, keep) {
    override fun draw(canvas: Canvas) = paint(canvas)
    override fun shots(x: Float, y: Float) = listOfNotNull(photo?.invoke(x, y))
}

internal class Words(
    private val text: CharSequence, private val pen: Pen, private val width: Float, private val leading: Float, before: Float = 0f, private val indent: Float = 0f,
    keep: Boolean = false, private val align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL, private val whole: Boolean = false, private val mark: ((Canvas) -> Unit)? = null,
) : Part(before, keep) {
    private val room = max(1, ((width - indent) * Pen.FINE).toInt())
    @android.annotation.SuppressLint("WrongConstant")   // the same number under its older name: the newer one only exists since Android 10
    private fun set(room: Int): StaticLayout = StaticLayout.Builder.obtain(text, 0, text.length, pen.paint, room).setAlignment(align).setIncludePad(false)
        .setLineSpacing((leading - pen.drop - pen.rise) * Pen.FINE, 1f).setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY).setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE).build()
    val layout: StaticLayout = set(room).let { if (whole && it.lineCount in 2..4) even(it) else it }

    /** A title in lines of about the same length: "The Rose / Family Table", never "The Rose Family / Table". It is set in the narrowest column that needs no further line. */
    private fun even(wide: StaticLayout): StaticLayout {
        var low = room / wide.lineCount; var high = room
        while (high - low > Pen.FINE) { val mid = (low + high) / 2; val t = set(mid); if (t.lineCount > wide.lineCount || broken(t)) low = mid else high = mid }
        return if (high == room) wide else set(high)
    }
    private fun broken(t: StaticLayout) = (1 until t.lineCount).any { i -> t.getLineStart(i).let { it > 0 && it < text.length && !text[it - 1].isWhitespace() && text[it - 1] != '-' } }
    override val height: Float get() = layout.lineCount * leading
    override val says get() = text.toString()
    val lines: Int get() = layout.lineCount

    override fun draw(canvas: Canvas) {
        mark?.invoke(canvas)
        val aside = (room - layout.width) / Pen.FINE * (when (align) { Layout.Alignment.ALIGN_CENTER -> 0.5f; Layout.Alignment.ALIGN_OPPOSITE -> 1f; else -> 0f })
        Pen.small(canvas, indent + aside, 0f) { layout.draw(canvas) }
    }

    override fun across(width: Float): Part = Words(text, pen, width, leading, before, indent, keep, align, whole, mark)

    /** The first [n] lines and the rest. Two lines at least stay together on either side; null when it cannot be parted that way. */
    fun part(n: Int): Pair<Words, Words>? {
        val at = min(n, lines - 2)
        if (whole || at < 2) return null
        val cut = layout.getLineStart(at)
        return Words(text.subSequence(0, layout.getLineVisibleEnd(at - 1)), pen, width, leading, before, indent, false, align, false, mark) to Words(text.subSequence(cut, text.length), pen, width, leading, 0f, indent, keep, align, false, null)
    }
    fun fitting(room: Float): Int = (room / leading).toInt()
}

/** A page being made. */
internal class Page(val sheet: Sheet, val name: String, val number: Boolean = true) {
    val marks = ArrayList<(Canvas) -> Unit>(); val shots = ArrayList<Shot>(); val told = ArrayList<String>()
    fun at(x: Float, y: Float, paint: (Canvas) -> Unit) { marks += { c -> c.save(); c.translate(x, y); paint(c); c.restore() } }
    fun at(x: Float, y: Float, part: Part) { at(x, y) { c -> part.draw(c) }; shots += part.shots(x, y); part.says?.let { told += it } }
    /** A photograph as it lies in an album: a white edge and a fine line around it. */
    fun album(file: File, x: Float, y: Float, w: Float, h: Float, edge: Float = 5f) { at(x, y) { Print.frame(it, w, h) }; shots += Shot(file, x + edge, y + edge, w - 2 * edge, h - 2 * edge) }

    /** Pours [parts] into a column from [top] down to [floor] and returns where it ends. What does not fit stays in [parts]. */
    fun pour(parts: ArrayDeque<Part>, x: Float, top: Float, floor: Float, fresh: Boolean): Float {
        var y = top; var first = true
        while (parts.isNotEmpty()) {
            val part = parts.first(); val gap = if (first) 0f else part.before; val room = floor - y - gap; val must = first && fresh
            val next = parts.getOrNull(1)
            val along = if (part.keep && next != null) next.before + (if (next is Words && next.lines >= 4) next.height / next.lines * 2 else next.height) else 0f
            if (part.height + along <= room || (must && part !is Words)) { at(x, y + gap, part); y += gap + part.height; parts.removeFirst(); first = false; continue }
            val pieces = if (part is Words && !part.keep) part.part(part.fitting(room)) else null
            if (pieces != null) { at(x, y + gap, pieces.first); y += gap + pieces.first.height; parts[0] = pieces.second; return y }
            if (must) { at(x, y, part); y += part.height; parts.removeFirst(); first = false; continue }
            return y
        }
        return y
    }
}

/** Pictures for paper: read at the size they are printed, turned upright and cut to their frame, never larger than they need to be. */
internal class Pictures(private val context: Context) {
    private val sizes = HashMap<String, Pair<Int, Int>?>()
    private fun turn(file: File) = runCatching { ExifInterface(file).rotationDegrees }.getOrDefault(0)

    /** Width and height the right way up; null for something that is not a picture. */
    fun size(file: File): Pair<Int, Int>? = sizes.getOrPut(file.path) {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, o)
        if (o.outWidth <= 0 || o.outHeight <= 0) null else if (turn(file) % 180 == 0) o.outWidth to o.outHeight else o.outHeight to o.outWidth
    }

    /** The middle of the picture in a frame of [w] by [h] points, with [per] pixels to the point unless the picture itself has fewer. */
    fun cut(file: File, w: Float, h: Float, per: Float): Bitmap? = runCatching {
        val (fw, fh) = size(file) ?: return null; val scale = max(w / fw, h / fh); val px = min(per, 1 / scale); val want = scale * px
        var sample = 1; while (want * sample * 2 <= 1f) sample *= 2
        val b = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null; val turn = turn(file)
        val out = Bitmap.createBitmap((w * px).roundToInt().coerceAtLeast(1), (h * px).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888); out.eraseColor(0xFFFFFFFF.toInt())
        val m = Matrix().apply {
            postTranslate(-b.width / 2f, -b.height / 2f); postRotate(turn.toFloat()); val s = fw * want / (if (turn % 180 == 0) b.width else b.height); postScale(s, s)
            // people and plates sit a little above the middle more often than below it
            postTranslate(out.width / 2f, out.height / 2f + max(0f, fh * want - out.height) * 0.05f)
        }
        Canvas(out).drawBitmap(b, m, Paint(Paint.FILTER_BITMAP_FLAG)); b.recycle(); out
    }.getOrNull()

    /** The size of the whole picture when it is as large as it can be in [w] by [h]. */
    fun fit(file: File, w: Float, h: Float): Pair<Float, Float>? { val (fw, fh) = size(file) ?: return null; val s = min(w / fw, h / fh); return fw * s to fh * s }

    /** One of the painted ornaments, [w] points wide. */
    fun piece(c: Canvas, name: String, w: Float, mirror: Boolean = false) {
        val info = Pieces.info(context, name) ?: return; val b = Pieces.load(context, name)?.asAndroidBitmap()?.let { if (name.startsWith("aisle_")) faded(name, it) else it } ?: return
        c.save(); if (mirror) { c.translate(w, 0f); c.scale(-1f, 1f) }
        c.drawBitmap(b, null, RectF(0f, 0f, w, w / info.ratio), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)); c.restore()
    }

    /** The still lifes of the grocery aisles stand in the corner of a card, where their table ends with it. In the middle of a page the table fades into the paper instead. */
    private fun faded(name: String, b: Bitmap): Bitmap = faded.getOrPut(name) {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888); val c = Canvas(out); c.drawBitmap(b, 0f, 0f, null)
        val w = b.width.toFloat(); val h = b.height.toFloat(); val reach = w * if (name == "aisle_dairy") 0.24f else 0.075f; val foot = w * 0.075f          // the cheese goes on beyond the painting's edge
        val clear = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN) }
        clear.shader = android.graphics.LinearGradient(w - reach, 0f, w, 0f, 0xFF000000.toInt(), 0, android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, clear)
        clear.shader = android.graphics.LinearGradient(0f, h - foot, 0f, h, 0xFF000000.toInt(), 0, android.graphics.Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, clear); out
    }
    private val faded = HashMap<String, Bitmap>()
    fun high(name: String, w: Float) = Pieces.info(context, name)?.let { w / it.ratio } ?: 0f
}
