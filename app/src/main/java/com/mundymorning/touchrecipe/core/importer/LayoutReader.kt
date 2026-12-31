package com.mundymorning.touchrecipe.core.importer

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One recognised word with its place on the page (same units as the line). */
data class WordBox(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float)

/** A piece of text with its place on a page (any consistent unit; y grows downward). Comes from a PDF text layer or from OCR. */
data class TextLine(val text: String, val left: Float, val top: Float, val right: Float, val bottom: Float, val page: Int = 0, val confidence: Float? = null, val words: List<WordBox> = emptyList(),
    /** Several rows that were put together already and must stay together; the text holds one row per line. */
    val table: Boolean = false) {
    val height get() = bottom - top
    val width get() = right - left
    val midX get() = (left + right) / 2
    val midY get() = (top + bottom) / 2
}

/** What a page says, in reading order. [notes] are things the person should be told, [extra] is the text of another recipe that was left out. */
class PageText(val text: String, val notes: List<String> = emptyList(), val extra: String = "")

/**
 * Puts positioned text back into reading order. Columns are read one after the other (never interleaved), rows of a table
 * ("2 cups | flour") stay together, and paragraph gaps become blank lines. The same as www/js/engine/layout.js; both apps read
 * the pages in tests/fixtures/layout.
 */
object LayoutReader {
    fun read(lines: List<TextLine>): String = readWithNotes(lines).text

    private class Work(var applied: Boolean = false) { val other = mutableListOf<List<TextLine>>(); val notes = mutableListOf<String>() }

    fun readWithNotes(lines: List<TextLine>): PageText {
        val out = mutableListOf<String>(); val work = Work()
        val pages = lines.filter { it.text.isNotBlank() }.groupBy { it.page }.toSortedMap().mapValues { facts(mergeRows(prepare(it.value))) }
        // running headers and footers: the same line (page numbers aside) at the edge of most pages
        val edgeKeys = pages.values.map { rows -> val s = rows.sortedBy { it.top }; (s.take(2) + s.takeLast(2)).map { furnitureKey(it.text) }.toSet() }
        val furniture = if (pages.size < 2) emptySet() else edgeKeys.flatten().groupingBy { it }.eachCount().filter { it.value >= maxOf(2, (pages.size * 0.6).toInt()) && it.key.length >= 4 }.keys
        val dropped = mutableListOf<String>()
        for ((_, allRows) in pages) {
            val sortedRows = allRows.sortedBy { it.top }
            val edge = (sortedRows.take(2) + sortedRows.takeLast(2)).filter { furnitureKey(it.text) in furniture }.toSet()
            dropped += edge.map { it.text }
            val rows = allRows.filter { it !in edge }
            if (rows.isEmpty()) continue
            val h = median(rows.filter { !it.table }.map { it.height }).coerceAtLeast(0.001f)
            val ordered = mutableListOf<List<TextLine>>()
            cut(rows, h, ordered, 0, work)
            emit(ordered, h, out)
        }
        // a web address printed in the footer is the recipe's source: keep it once, on its own line
        Regex("""https?://\S+""").find(dropped.joinToString(" "))?.value?.let { out += ""; out += it }
        val extra = mutableListOf<String>()
        if (work.other.isNotEmpty()) { emit(work.other, 14f, extra); work.notes += "This page shows more than one recipe. The first one was read; the other was left out (it is kept with the original)." }
        fun tidy(l: List<String>) = l.joinToString("\n").replace(Regex("""\n{3,}"""), "\n\n").trim()
        return PageText(tidy(out), work.notes, tidy(extra))
    }

    /** One page's lines in reading order (columns one after the other, rows kept together), with each line's words kept. For the word-by-word review. */
    fun readingOrder(lines: List<TextLine>): List<TextLine> {
        val rows = mergeRows(lines.filter { it.text.isNotBlank() }); if (rows.isEmpty()) return emptyList()
        val h = median(rows.map { it.height }).coerceAtLeast(0.001f)
        val ordered = mutableListOf<List<TextLine>>(); cut(rows, h, ordered, 0, Work(applied = true))
        return ordered.flatten()
    }

    private val sectionWord = Regex("""^\W*(ingredients?|directions?|instructions?|method|preparation|steps|notes?)\b""", RegexOption.IGNORE_CASE)

    /** Writes blocks of lines as text: a paragraph gap becomes a blank line, and a heading that wrapped onto several lines is joined. */
    private fun emit(blocks: List<List<TextLine>>, h: Float, out: MutableList<String>) {
        fun big(l: TextLine) = !l.table && l.height >= h * 1.6f
        for (block in blocks) {
            // the space between two ordinary lines here; airy pages have a lot of it, and a paragraph gap is clearly more
            val gaps = block.zipWithNext { a, b -> b.top - a.bottom }.filter { it > 0 }.sorted(); val usual = gaps.getOrElse(gaps.size / 4) { 0f }
            var prev: TextLine? = null; var last = -1
            for (l in block) {
                val p = prev; val gap = if (p == null) 0f else l.top - p.bottom
                val goesOn = p != null && last >= 0 && big(p) && big(l) && abs(l.height - p.height) <= p.height * 0.2f && gap <= l.height * 0.7f && p.text.trim().last() !in ".:;!?" && !sectionWord.containsMatchIn(l.text)
                if (goesOn) out[last] = out[last] + " " + l.text.trim()
                else { if (p != null && gap > h * 0.9f && (gap > usual * 1.35f || gap > h * 2.5f)) out += ""; out += l.text.trim(); last = out.lastIndex }
                prev = l
            }
            out += ""
        }
    }

    private fun furnitureKey(s: String) = s.replace(Regex("""\d+"""), "#").replace(Regex("""\s+"""), " ").trim().lowercase()

    private fun median(v: List<Float>): Float = if (v.isEmpty()) 0f else v.sorted()[v.size / 2]
    private fun inReadingOrder(l: List<TextLine>) = l.sortedWith(compareBy({ it.midY }, { it.left }))
    private fun bands(l: List<TextLine>, h: Float): List<List<TextLine>> {
        val out = mutableListOf<MutableList<TextLine>>()
        for (x in inReadingOrder(l)) { val band = out.lastOrNull(); if (band != null && abs(band.first().midY - x.midY) < h * 0.45f) band += x else out += mutableListOf(x) }
        return out
    }
    private fun joined(a: TextLine, b: TextLine, text: String) =
        TextLine(text, a.left, min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom), a.page, listOfNotNull(a.confidence, b.confidence).minOrNull(), a.words + b.words)

    /** A few capitals on their own. A heading set in spaced capitals arrives as such crumbs: "P", "R", "E", "P T", "I" … */
    private fun crumb(s: String) = s.trim().let { it.length in 1..5 && it.split(' ').all { w -> w.length in 1..3 && w.all { c -> c.isUpperCase() } } }

    /** Joins fragments that sit on one baseline with only a word gap between them. Wider gaps stay separate cells. */
    private fun mergeRows(all: List<TextLine>): List<TextLine> {
        val src = all.filter { !it.table }; val out = all.filter { it.table }.toMutableList()
        if (src.isEmpty()) return out
        val h = median(src.map { it.height }).coerceAtLeast(0.001f)
        for (band in bands(src, h)) {
            var cur: TextLine? = null; var tail = ""
            for (l in band.sortedBy { it.left }) {
                val c = cur
                cur = if (c != null && l.left - c.right < h * 1.2f) {
                    val gap = l.left - c.right; val spelled = crumb(tail) && crumb(l.text) && gap < h * 0.3f
                    val spaced = c.text.endsWith(' ') || l.text.startsWith(' ') || (gap > h * 0.15f && !spelled)
                    joined(c, l, if (spaced) c.text.trimEnd() + " " + l.text.trimStart() else c.text + l.text)
                } else { if (c != null) out += c; l }
                tail = l.text
            }
            cur?.let { out += it }
        }
        return out
    }

    /** Recursive XY-cut: split a region at a clear vertical gutter (columns) or else at a wide horizontal gap. */
    private fun cut(lines: List<TextLine>, h: Float, out: MutableList<List<TextLine>>, depth: Int, work: Work) {
        if (lines.isEmpty()) return
        val hasTable = lines.any { it.table }
        if ((lines.size <= 2 && !hasTable) || depth > 12) { out += rowsInOrder(lines, h); return }
        val gutter = verticalGutter(lines, h)
        if (gutter != null) {
            val (left, right) = lines.partition { (it.left + it.right) / 2 < gutter }
            if (left.isNotEmpty() && right.isNotEmpty() && !isTable(left, right, h)) {
                cut(left, h, out, depth + 1, work)
                // two complete recipe cards side by side: the first is the recipe, the second is kept apart (never mixed into it)
                if (!work.applied && isRecipeCard(left) && isRecipeCard(right)) { work.applied = true; cut(right, h, work.other, depth + 1, work) }
                else cut(right, h, out, depth + 1, work)
                return
            }
        }
        if (hasTable) { around(lines, h, out, depth, work); return }
        // horizontal cut at a wide gap that leaves a part which can then be cut into columns
        val byTop = lines.sortedBy { it.top }
        val gaps = mutableListOf<Pair<Float, Int>>(); var bottom = byTop.first().bottom
        for (i in 1 until byTop.size) {
            val gap = byTop[i].top - bottom
            if (gap > h * 0.6f) gaps += gap to i
            bottom = max(bottom, byTop[i].bottom)
        }
        val widest = gaps.sortedByDescending { it.first }
        for ((_, at) in widest.take(8)) {
            val upper = byTop.subList(0, at); val lower = byTop.subList(at, byTop.size)
            if (verticalGutter(upper, h) != null || verticalGutter(lower, h) != null) { cut(upper, h, out, depth + 1, work); cut(lower, h, out, depth + 1, work); return }
        }
        // columns with a title above and more text below need two cuts: the tallest part between two gaps that has a gutter
        val edges = listOf(0) + widest.take(12).map { it.second }.sorted() + listOf(byTop.size); var from = 0; var to = 0
        for (i in edges.indices) for (j in i + 1 until edges.size) if (edges[j] - edges[i] > to - from && verticalGutter(byTop.subList(edges[i], edges[j]), h) != null) { from = edges[i]; to = edges[j] }
        if (to > from) { cut(byTop.subList(0, from), h, out, depth + 1, work); cut(byTop.subList(from, to), h, out, depth + 1, work); cut(byTop.subList(to, byTop.size), h, out, depth + 1, work); return }
        out += rowsInOrder(lines, h)
    }

    /** x position of a gap that no line crosses, with at least three lines on each side. */
    private fun verticalGutter(lines: List<TextLine>, h: Float): Float? {
        if (lines.size < 6) return null
        val minX = lines.minOf { it.left }; val maxX = lines.maxOf { it.right }
        val spans = lines.map { it.left to it.right }.sortedBy { it.first }
        var reach = spans.first().second; var best: Float? = null; var bestW = h * 1.5f
        for (s in spans.drop(1)) {
            if (s.first > reach) {
                val w = s.first - reach; val x = (s.first + reach) / 2
                val l = lines.count { it.right <= x }; val r = lines.count { it.left >= x }
                if (w > bestW && l >= 3 && r >= 3 && x > minX + (maxX - minX) * 0.15f && x < minX + (maxX - minX) * 0.85f) { bestW = w; best = x }
            }
            reach = max(reach, s.second)
        }
        return best
    }

    /** True when the two sides are cells of the same rows (amount | ingredient) rather than independent columns. */
    private fun isTable(left: List<TextLine>, right: List<TextLine>, h: Float): Boolean {
        val paired = left.count { l -> right.any { abs(it.midY - l.midY) < h * 0.45f } }
        val l = left.map { it.text.length }.average(); val r = right.map { it.text.length }.average()
        val longer = if (l >= r) left else right
        // cells are short on both sides and are not sentences; a list beside running text is two columns, not a table
        return paired >= left.size * 0.7 && paired >= right.size * 0.6 && min(l, r) <= 14 && max(l, r) <= 30 && longer.count { it.text.trimEnd().endsWith(".") } < longer.size * 0.3
    }

    private fun rowsInOrder(lines: List<TextLine>, h: Float): List<TextLine> {
        val out = mutableListOf<TextLine>()
        for (l in inReadingOrder(lines)) {
            val p = out.lastOrNull()
            if (p != null && !p.table && !l.table && abs(p.midY - l.midY) < h * 0.45f && l.left >= p.right) out[out.lastIndex] = joined(p, l, p.text.trimEnd() + " " + l.text.trimStart())
            else out += l
        }
        return out
    }

    // ---- facts: a small label with its number above or below it --------------------------------

    private val factLabel = Regex("""^(serves|servings?|yields?|makes|(?:prep(?:aration)?|cook(?:ing)?|bak(?:e|ing)|total|active|chill(?:ing)?|rest(?:ing)?)(?: time)?|ready in|in all)\s*:?$""", RegexOption.IGNORE_CASE)
    private val factValue = Regex("""^(?:about |approx\.? |~ ?)?[\d¼½¾⅓⅔].{0,23}$""", RegexOption.IGNORE_CASE)

    /** "SERVES  PREP TIME  COOK TIME" over "4  15 min  30 min" is what many recipe cards print. Row by row that reads as nonsense; here every label gets its own number. */
    private fun facts(rows: List<TextLine>): List<TextLine> {
        val plain = rows.filter { !it.table }; val labels = plain.filter { factLabel.matches(it.text.trim()) }
        if (labels.size < 2) return rows
        val h = median(plain.map { it.height }).coerceAtLeast(0.001f); val values = plain.filter { factValue.matches(it.text.trim()) }
        val gone = HashSet<TextLine>(); val made = mutableListOf<TextLine>()
        for (band in bands(labels, h)) {
            if (band.size < 2) continue
            fun partners(below: Boolean): Map<TextLine, TextLine> {
                val taken = HashSet<TextLine>()
                return band.mapNotNull { l ->
                    values.filter { v -> v !in taken && v !in gone && (if (below) v.midY > l.midY && v.top - l.bottom < h * 1.6f else v.midY < l.midY && l.top - v.bottom < h * 1.6f) && abs(v.midY - l.midY) > h * 0.45f &&
                        (abs(v.left + v.right - l.left - l.right) / 2 < max(l.width, v.width) / 2 + h * 0.5f || abs(v.left - l.left) < h * 0.6f) }
                        .minByOrNull { v -> abs(v.midY - l.midY) * 4 + abs(v.left + v.right - l.left - l.right) }?.let { taken += it; l to it }
                }.toMap()
            }
            val pairs = partners(true).takeIf { it.size >= 2 } ?: partners(false).takeIf { it.size >= 2 } ?: continue
            val cells = pairs.keys + pairs.values; gone += cells
            val text = pairs.entries.sortedBy { it.key.left }.joinToString("\n") { (l, v) -> l.text.trim().trimEnd(':', ' ').let { if (it.equals("in all", true)) "Total time" else it } + ": " + v.text.trim() }
            made += TextLine(text, cells.minOf { it.left }, cells.minOf { it.top }, cells.maxOf { it.right }, cells.maxOf { it.bottom }, band.first().page, table = true)
        }
        return if (made.isEmpty()) rows else rows.filter { it !in gone } + made
    }

    // ---- fraction pieces and amount columns -----------------------------------------------------

    /** A region that holds a whole recipe: an Ingredients heading and a Directions heading (a table carries its heading in its first line). */
    private fun isRecipeCard(lines: List<TextLine>): Boolean {
        fun marks(re: Regex) = lines.any { l -> l.text.lines().any { re.containsMatchIn(it.trim()) } }
        return marks(Regex("""^ingredients\b""", RegexOption.IGNORE_CASE)) && marks(Regex("""^(directions|instructions|method|preparation)\b""", RegexOption.IGNORE_CASE))
    }

    private fun prepare(pieces: List<TextLine>): List<TextLine> {
        val h = median(pieces.map { it.height }).coerceAtLeast(0.001f)
        var cur = joinStepNumbers(joinFractionPieces(pieces, h), h)
        repeat(6) { cur = peelTable(cur, h) ?: return cur }
        return cur
    }

    private val fractionPiece = Regex("""^[\d⁄/]{1,2}$"""); private val fraction = Regex("""^\d+\s*[⁄/]\s*\d+$""")
    /** PDF files often draw 1⁄2 as three loose pieces (number, slash, number, at different heights): back together as 1/2. */
    private fun joinFractionPieces(pieces: List<TextLine>, h: Float): List<TextLine> {
        val tiny = pieces.filter { !it.table && it.width <= h && fractionPiece.matches(it.text.trim()) }.sortedBy { it.left }
        val used = HashSet<TextLine>(); val made = mutableListOf<TextLine>()
        for ((i, first) in tiny.withIndex()) {
            if (first in used) continue
            val group = mutableListOf(first)
            for (n in tiny.subList(i + 1, tiny.size)) { val last = group.last(); if (n !in used && n.left - last.right <= h * 0.25f && n.top < last.bottom && last.top < n.bottom) group += n }
            val text = group.joinToString("") { it.text.trim() }
            if (group.size >= 2 && fraction.matches(text)) { used += group; made += group.reduce { a, b -> joined(a, b, "") }.copy(text = text.replace('⁄', '/')) }
        }
        return wholeAndPart(if (used.isEmpty()) pieces else pieces.filter { it !in used } + made, h)
    }

    /** "1" and "1/2" a word space apart are one amount: "1 1/2". */
    private fun wholeAndPart(pieces: List<TextLine>, h: Float): List<TextLine> {
        val part = Regex("""^(?:\d+\s*[⁄/]\s*\d+|[½⅓⅔¼¾⅛⅜⅝⅞])$"""); val whole = Regex("""^\d{1,2}$""")
        val wholes = pieces.filter { !it.table && whole.matches(it.text.trim()) }; if (wholes.isEmpty()) return pieces
        val used = HashSet<TextLine>(); val made = mutableListOf<TextLine>()
        for (f in pieces) {
            if (f.table || !part.matches(f.text.trim())) continue
            val n = wholes.firstOrNull { it !in used && f.left - it.right in -h * 0.1f..h * 0.7f && min(it.bottom, f.bottom) - max(it.top, f.top) >= min(it.height, f.height) * 0.4f } ?: continue
            used += n; used += f; made += joined(n, f, n.text.trim() + " " + f.text.trim())
        }
        return if (made.isEmpty()) pieces else pieces.filter { it !in used } + made
    }

    private class Numbered(val piece: TextLine, val value: Int, val alone: Boolean, val words: List<TextLine>) { val text = (if (alone) "" else piece.text.trim().substringAfter(' ') + " ") + words.joinToString(" ") { it.text.trim() } }
    private val numberAlone = Regex("""^(\d{1,2})[.):]?$"""); private val numberFirst = Regex("""^(\d{1,2})\s+\p{Lu}.*$""")
    private val stepsHeading = Regex("""^\W*(directions?|instructions?|method|preparation|steps)\b.{0,12}$""", RegexOption.IGNORE_CASE)

    /**
     * Many recipes print the step numbers in a column of their own, beside the text and without a full stop. Each number goes back
     * in front of its step ("1. Season the roast"), so it is neither read as an amount nor as a column. Only numbers that count up,
     * one below the other, next to sentences or under a Directions heading are taken; "1 | cup flour" stays an amount.
     */
    private fun joinStepNumbers(pieces: List<TextLine>, h: Float): List<TextLine> {
        val plain = pieces.filter { !it.table }
        /** the words that go on to the right of [from], up to the first clear gap */
        fun after(from: TextLine, first: Float): List<TextLine> {
            val out = mutableListOf<TextLine>(); var at = from; var reach = first
            for (o in plain.filter { it !== from && it.left >= from.right - h * 0.1f && abs(it.midY - from.midY) < h * 0.45f }.sortedBy { it.left }) { if (o.left - at.right > reach) break; out += o; at = o; reach = h * 1.2f }
            return out
        }
        val found = plain.mapNotNull { l ->
            val t = l.text.trim(); val alone = numberAlone.find(t); val v = (alone ?: numberFirst.find(t))?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
            if (alone == null) return@mapNotNull Numbered(l, v, false, after(l, h * 1.2f))
            if (l.width > h * 3.2f) return@mapNotNull null
            val near = plain.filter { it !== l && it.left >= l.right - h * 0.1f && it.left - l.right <= h * 4 && it.midY > l.top - h * 0.6f && it.midY < l.bottom + h * 0.6f }
            val edge = near.minOfOrNull { it.left } ?: return@mapNotNull null
            // a number as tall as the text belongs to the words on its own line, however close the line above is; a large one can stand beside the first
            // two lines of its step, and then the upper one is where the step begins
            val beside = if (l.height < h * 1.35f) near.filter { abs(it.midY - l.midY) < h * 0.45f }.minByOrNull { it.left } else null
            val first = beside ?: near.filter { it.left <= edge + h * 0.6f }.minBy { it.midY }
            Numbered(l, v, true, listOf(first) + after(first, h * 1.2f))
        }.sortedBy { it.piece.top }
        val made = HashMap<TextLine, TextLine>(); val gone = HashSet<TextLine>(); val seen = HashSet<Numbered>()
        for (start in found) {
            if (start in seen) continue
            fun centre(n: Numbered) = if (n.alone) n.piece.midX else n.piece.left + h * 0.35f
            val run = mutableListOf(start)
            // the same number once more means that another list begins there: the "1" of "1 cup sugar" does not open the steps "1. 2. 3." further down
            for (n in found.filter { it !in seen && it.piece.top > start.piece.top && abs(centre(it) - centre(start)) <= h * 0.9f }) {
                if (n.piece.top <= run.last().piece.top) continue
                if (n.value == run.last().value) break
                if (n.value == run.last().value + 1) run += n
            }
            seen += run
            if (run.size < 2) continue
            val under = start.value == 1 && plain.any { stepsHeading.matches(it.text.trim()) && it.bottom <= start.piece.top + h * 0.2f && start.piece.top - it.bottom <= h * 4 && abs(it.left - start.piece.left) <= h * 6 }
            val sentences = run.count { n -> n.text.trim().split(' ').size >= 5 && (n.text.trimEnd().endsWith(".") || n.text.length >= 45) }
            if (!under && sentences * 2 < run.size) continue
            for (n in run) {
                if (!n.alone) { made[n.piece] = n.piece.copy(text = "${n.value}. " + n.piece.text.trim().substringAfter(' ').trimStart()); continue }
                val first = n.words.first(); gone += n.piece
                // the word stays on its line: as tall as a large number it would stand between two lines, and the rest of its own line would come before it
                made[first] = first.copy(text = "${n.value}. " + first.text.trimStart(), left = min(n.piece.left, first.left), confidence = listOfNotNull(n.piece.confidence, first.confidence).minOrNull(), words = n.piece.words + first.words)
            }
        }
        return if (made.isEmpty()) pieces else pieces.filter { it !in gone }.map { made[it] ?: it }
    }

    private val amount = Regex("""^(?:\d+\s+)?\d+\s*[⁄/]\s*\d+$|^\d+(?:[.,]\d+)?(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?$|^(?:\d+\s*)?[½⅓⅔¼¾⅛⅜⅝⅞]$""")

    private class Block(val lines: MutableList<TextLine>, val top: Float, var bottom: Float) { val middle get() = (top + bottom) / 2 }

    /**
     * Recipe sites print ingredients as a table: an amount column, then the ingredient text. The amount is centred on its
     * ingredient, so with a two- or three-line ingredient it sits beside the middle line, and no plain row-by-row reading pairs
     * them up. Here a stack of short numeric pieces whose edge lines up, each with text a clear gap to its right, is read as that
     * table: ingredient lines are grouped into blocks and each amount goes to the block it overlaps. The whole table then travels
     * through the column cut as one piece, so the column beside it can never be mixed into its rows.
     */
    private fun peelTable(pieces: List<TextLine>, h: Float): List<TextLine>? {
        val tol = h * 0.25f
        val amounts = pieces.filter { !it.table && it.width <= h * 4 && amount.matches(it.text.trim()) }
        if (amounts.size < 3) return null
        val stacks = mutableListOf<List<TextLine>>()
        for (edge in listOf<(TextLine) -> Float>({ it.right }, { it.left })) {
            var run = mutableListOf<TextLine>()
            for (a in amounts.sortedBy(edge)) { if (run.isNotEmpty() && edge(a) - edge(run.last()) > tol) { if (run.size >= 3) stacks += run.sortedBy { it.top }; run = mutableListOf() }; run += a }
            if (run.size >= 3) stacks += run.sortedBy { it.top }
        }
        fun overlap(aTop: Float, aBottom: Float, bTop: Float, bBottom: Float) = min(aBottom, bBottom) - max(aTop, bTop)
        for (stack in stacks.sortedByDescending { it.size }) {
            val members = stack.toSet(); val others = pieces.filter { it !in members && !it.table }
            // the ingredient text to the right of each amount, a clear gap away (a word space is not enough: that is an ordinary "2 cups flour")
            val near = stack.mapNotNull { a -> others.filter { o -> o.left >= a.right + h * 0.5f && o.left <= a.right + h * 3.2f && overlap(a.top, a.bottom, o.top, o.bottom) >= a.height * 0.4f }.minByOrNull { it.left } }
            if (near.size < 3 || near.size < stack.size * 0.6f) continue
            val column = median(near.map { it.left })
            if (near.count { abs(it.left - column) <= tol } < near.size * 0.7f) continue
            val band = others.filter { it.left >= column - tol && it.bottom >= stack.first().top - h * 4 && it.top <= stack.last().bottom + h * 4 }.sortedBy { it.left }
            // the text column ends at the first clear gap to the right
            var reach = Float.NEGATIVE_INFINITY; var end = Float.POSITIVE_INFINITY
            for (o in band) { if (reach > Float.NEGATIVE_INFINITY && o.left - reach >= h * 1.2f) { end = reach; break }; reach = max(reach, o.right) }
            val words = band.filter { it.right <= end + 0.01f }
            val rows = bands(words, h).map { b -> b.sortedBy { it.left }.reduce { x, y -> joined(x, y, x.text.trim() + " " + y.text.trim()) } }
            if (rows.isEmpty()) continue
            // how much space may there be inside one ingredient? The right answer is the one where every amount has a block of its own and sits at its middle
            fun blocksAt(limit: Float): List<Block> {
                val out = mutableListOf<Block>()
                for (l in rows) { val b = out.lastOrNull(); if (b != null && l.top - b.bottom <= limit) { b.lines += l; b.bottom = max(b.bottom, l.bottom) } else out += Block(mutableListOf(l), l.top, l.bottom) }
                return out
            }
            fun give(blocks: List<Block>): Map<Block, List<TextLine>> = stack.mapNotNull { a ->
                val best = blocks.sortedWith(compareByDescending<Block> { overlap(a.top, a.bottom, it.top, it.bottom) }.thenBy { abs(it.middle - a.midY) }).first()
                if (overlap(a.top, a.bottom, best.top, best.bottom) > -h * 0.5f) best to a else null
            }.groupBy({ it.first }, { it.second })
            var blocks = blocksAt(h * 0.4f); var given = give(blocks); var off = Float.MAX_VALUE; var own = -1
            for (limit in (listOf(h * 0.4f) + rows.zipWithNext { a, b -> b.top - a.bottom }.filter { it > h * 0.4f && it < h * 1.6f }.map { it * 1.02f }.distinct().sorted())) {
                val b = blocksAt(limit); val g = give(b); val o = g.entries.sumOf { (k, v) -> v.sumOf { abs(k.middle - it.midY).toDouble() } }.toFloat()
                if (g.size > own || (g.size == own && o < off - h * 0.2f)) { blocks = b; given = g; own = g.size; off = o }
            }
            if (given.size < 3) continue
            val used = blocks.filter { b -> b.bottom >= given.keys.minOf { it.top } && b.top <= given.keys.maxOf { it.bottom } }
            val text = used.map { b -> ((given[b].orEmpty().sortedBy { it.left }.joinToString(" ") { it.text.trim() }) + " " + b.lines.fold("") { t, l -> if (t.isEmpty()) l.text else if (t.endsWith("-")) t + l.text else t + " " + l.text }).trim() }
            val top = used.minOf { it.top }; val bottom = used.maxOf { it.bottom }; val taken = given.values.flatten()
            val body = words.filter { it.bottom >= top - 0.5f && it.top <= bottom + 0.5f }; val left = min(taken.minOf { it.left }, column)
            // a short heading right above the table (Ingredients) belongs to it
            val above = others.filter { o -> o !in body && o.bottom <= top + 0.5f && o.right <= end + 0.01f && (if (sectionWord.containsMatchIn(o.text)) top - o.bottom <= h * 3 && o.right > left && o.left >= left - h * 6 else top - o.bottom <= h * 1.5f && o.left >= left - tol) }.sortedByDescending { it.bottom }
            val heading = above.filter { abs(it.midY - above.first().midY) < h * 0.45f }.takeIf { it.size <= 4 }.orEmpty().sortedBy { it.left }
            val parts = body + heading + taken; val gone = parts.toSet()
            val table = TextLine((listOf(heading.joinToString(" ") { it.text.trim() }) + text).filter { it.isNotEmpty() }.joinToString("\n"),
                parts.minOf { it.left }, parts.minOf { it.top }, parts.maxOf { it.right }, parts.maxOf { it.bottom }, stack.first().page, table = true)
            return pieces.filter { it !in gone } + table
        }
        return null
    }

    /** A table is a column of its own: what is above it, what is beside it on the left and right, and what is below it are read in that order. */
    private fun around(lines: List<TextLine>, h: Float, out: MutableList<List<TextLine>>, depth: Int, work: Work) {
        val t = lines.filter { it.table }.minBy { it.top }; val rest = lines.filter { it !== t }
        val (above, others) = rest.partition { it.midY < t.top }; val (below, beside) = others.partition { it.midY > t.bottom }
        val (left, right) = beside.partition { (it.left + it.right) / 2 < (t.left + t.right) / 2 }
        cut(above, h, out, depth + 1, work); cut(left, h, out, depth + 1, work)
        out += listOf(t)
        cut(right, h, out, depth + 1, work); cut(below, h, out, depth + 1, work)
    }
}
