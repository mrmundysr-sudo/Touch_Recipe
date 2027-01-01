package com.mundymorning.touchrecipe.core.markup

import com.mundymorning.touchrecipe.core.importer.LayoutReader
import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import kotlin.math.roundToInt

/** Builds the document the word-by-word review shows, and sets the app's first guess (which lines start out kept). Pure logic. */
object MarkupDocs {
    /** One page read from a picture: its pixel size and the recognised lines (with their words, when the reader supplied them). */
    class PageIn(val id: String, val width: Int, val height: Int, val lines: List<TextLine>)

    fun fromPages(pages: List<PageIn>, guess: Boolean = true): MDoc {
        val built = pages.mapIndexed { pi, p ->
            val w = max1(p.width).toFloat(); val h = max1(p.height).toFloat()
            val ordered = LayoutReader.readingOrder(p.lines)
            val lines = ordered.mapIndexed { li, tl ->
                val id = "${p.id}.l$li"
                val box = NBox((tl.left / w).coerceIn(0f, 1f), (tl.top / h).coerceIn(0f, 1f), ((tl.right - tl.left) / w).coerceIn(0.001f, 1f), ((tl.bottom - tl.top) / h).coerceIn(0.001f, 1f))
                val words = if (tl.words.isNotEmpty()) tl.words.filter { it.text.isNotBlank() }.mapIndexed { k, wb -> MWord("$id.$k", wb.text, NBox((wb.left / w).coerceIn(0f, 1f), (wb.top / h).coerceIn(0f, 1f), ((wb.right - wb.left) / w).coerceIn(0.001f, 1f), ((wb.bottom - wb.top) / h).coerceIn(0.001f, 1f))) }
                    else Markup.splitWords(id, tl.text, box)
                MLine(id, tl.text.trim(), box, words)
            }
            MPage(p.id, p.width, p.height, lines)
        }
        return withGuess(MDoc(built), guess)
    }

    /** Sets `bubbled` on the lines the app thinks are the recipe. */
    fun withGuess(doc: MDoc, guess: Boolean = true): MDoc {
        if (!guess) return doc
        val (found, lineOf) = find(doc, 0); val all = found.ids.isEmpty() && doc.pages.all { it.isText }   // nothing in a pasted text looks like a recipe: start with it all
        return MDoc(doc.pages.map { p -> p.copy(lines = p.lines.map { it.copy(bubbled = all || lineOf[it.id] in found.ids) }) }, found.names)
    }

    /** The lines of another recipe on the pages (0 is the first, which the guess colors), by their ids. */
    fun linesOf(doc: MDoc, nth: Int): Set<String> {
        val (found, lineOf) = find(doc, nth)
        return lineOf.filterValues { it in found.ids }.keys
    }

    /** A pasted text with so many lines is a whole web page, or a long recipe under headings of its own. With a list so near the top it is the recipe alone. */
    private const val PAGE = 50; private const val TOP = 12
    private fun find(doc: MDoc, nth: Int): Pair<MarkupGuess.Found, Map<String, String>> {
        val (flat, lineOf) = asWritten(doc); val written = doc.pages.all { it.isText }; val found = MarkupGuess.guessRecipe(flat, written = written, pick = nth)
        // a whole web page: the parser knows what stands around a recipe, and which of several lists is the one with the steps below it
        val page = (if (written && nth == 0 && flat.count { it.text.isNotEmpty() } >= PAGE) TextRecipeParser.recipeLines(flat.joinToString("\n") { it.text }) else null) ?: return found to lineOf
        val top = flat.take(page.rows[0]).filter { it.id in found.ids }   // what the guess found above the list: right when the text begins with the recipe
        val kept = (if (page.rows[0] <= TOP && top.isNotEmpty()) top else listOfNotNull(flat.getOrNull(page.name))) + page.rows.map { flat[it] }
        return MarkupGuess.Found(kept.mapTo(LinkedHashSet()) { it.id }, listOf(kept[0].text)) to lineOf
    }

    /** What a person reads first. Of several recipes only the first is colored, and this says so (the same words as on the iPhone). */
    fun opening(doc: MDoc): String = if (doc.recipes.size < 2) "Swipe right on a line to keep its words, left to drop them."
        else "There seem to be ${doc.recipes.size} recipes here. The first one, ${if (doc.recipes[0].isEmpty()) "at the top" else "“${doc.recipes[0]}”"}, is colored."
    /** And after they asked for another one, or undid that. */
    fun coloredNow(doc: MDoc, nth: Int): String = "${doc.recipes.getOrNull(nth).orEmpty().let { if (it.isEmpty()) "The one at the top" else "“$it”" }} is colored now."

    /**
     * The lines as somebody wrote them, for the guess, and which of them each row belongs to. A pasted line that takes several rows is judged as
     * the one line it is; its place is that of a plain page of [ROWS] rows of [CHARS] letters, so the answer doesn't depend on how large the letters are.
     */
    private fun asWritten(doc: MDoc): Pair<List<MarkupGuess.GLine>, Map<String, String>> {
        val flat = ArrayList<MarkupGuess.GLine>(); val lineOf = HashMap<String, String>(); var of = -1; var rows = 0
        doc.pages.forEachIndexed { pi, p ->
            for (l in p.lines) {
                if (l.of < 0) { val h = l.box.h.toDouble(); flat.add(MarkupGuess.GLine(l.id, l.text, l.box.y.toDouble(), h, pi, MarkupGuess.letterSize(l.words.map { it.box.h.toDouble() }, h))); lineOf[l.id] = l.id; of = -1; continue }
                if (l.of == of) { val had = flat.last(); flat[flat.lastIndex] = MarkupGuess.GLine(had.id, had.text + " " + l.text, had.y, had.h, had.page) }
                else {
                    if (of >= 0) { val had = flat.last(); rows += (had.text.length + CHARS - 1) / CHARS; if (l.of > of + 1) flat.add(MarkupGuess.GLine("", "", had.y, had.h, had.page)) }   // an empty line stood here
                    flat.add(MarkupGuess.GLine(l.id, l.text, 0.05 + (rows % ROWS) * 0.034, 0.026, rows / ROWS)); of = l.of
                }
                lineOf[l.id] = flat.last().id
            }
        }
        return flat to lineOf
    }

    private fun max1(v: Int) = if (v < 1) 1 else v

    // ------------------------------------------------------------------------------------------------ typed or pasted text
    const val TEXT_W = 1000
    private const val PAD = 60f                                    // free edge of a page, in thousandths of its width
    private const val STEP = 1.62f; private const val BOX = 1.28f  // from row to row, and the height of a row's words, in letter sizes
    private const val ROWS = 26; private const val CHARS = 46
    private val blank = Regex("""\s+""")

    private class Row(val of: Int, val words: List<Triple<String, Float, Float>>) // a word, where it begins, how wide it is

    /** One line of text in as many rows as it needs. */
    private fun rowsOf(line: String, of: Int, look: Lettering): List<Row> {
        val room = TEXT_W - 2 * PAD; val gap = look.measure(" ") * look.size
        val out = ArrayList<Row>(); var row = ArrayList<Triple<String, Float, Float>>(); var x = 0f
        for (w in line.trim().split(blank).filter { it.isNotEmpty() }) {
            val wide = (look.measure(w) * look.size).coerceIn(1f, room)
            if (row.isNotEmpty() && x + wide > room) { out.add(Row(of, row)); row = ArrayList(); x = 0f }
            row.add(Triple(w, x, wide)); x += wide + gap
        }
        if (row.isNotEmpty()) out.add(Row(of, row))
        return out
    }

    private fun lineAt(id: String, row: Row, top: Float, high: Float, look: Lettering, bubbled: Boolean = false): MLine {
        val y = (top + look.size * (STEP - BOX) / 2) / high; val h = look.size * BOX / high
        val words = row.words.mapIndexed { k, (w, x, wide) -> MWord("$id.$k", w, NBox((PAD + x) / TEXT_W, y, wide / TEXT_W, h)) }
        return MLine(id, row.words.joinToString(" ") { it.first }, NBox(PAD / TEXT_W, y, words.last().box.let { it.x + it.w } - PAD / TEXT_W, h), words, bubbled, row.of)
    }

    /**
     * Lays pasted text out as text pages, [ROWS] rows to a page. A long line takes several rows, which remember that they are one line.
     * [letters] is the size of the letters in thousandths of the page's width; [measure] says how wide a word is at a size of 1.
     */
    fun fromText(text: String, guess: Boolean = true, maxPages: Int = 40, letters: Float = 46f, measure: (String) -> Float = { it.length * 0.5f }): MDoc {
        val look = Lettering(letters, measure)
        val rows = text.lines().flatMapIndexed { of, line -> rowsOf(line, of, look) }   // an empty line takes no row, but it counts: the numbers of its neighbours lie apart
        val pages = rows.chunked(ROWS).take(maxPages).mapIndexed { pi, chunk ->
            val high = (2 * PAD + chunk.size * STEP * letters).roundToInt()
            MPage("t$pi", TEXT_W, high, chunk.mapIndexed { li, row -> lineAt("t$pi.l$li", row, PAD + li * STEP * letters, high.toFloat(), look) }, look)
        }
        return withGuess(MDoc(pages), guess)
    }

    /** A pasted page with the words somebody typed onto it below its last row: the page grows, nothing is written over anything. */
    fun grown(page: MPage, typed: List<MAction.Typed>, fi: Int): MPage {
        val look = page.letters ?: return page; var of = TYPED * (fi + 1)
        val rows = typed.flatMap { t -> t.text.lines().filter { it.isNotBlank() }.flatMap { line -> rowsOf(line, of++, look) }.mapIndexed { k, row -> "${page.id}.${t.id}.$k" to row } }
        val step = STEP * look.size; val high = (page.height + rows.size * step).roundToInt(); val k = page.height.toFloat() / high
        fun NBox.kept() = copy(y = y * k, h = h * k)
        val had = page.lines.map { l -> l.copy(box = l.box.kept(), words = l.words.map { it.copy(box = it.box.kept()) }) }
        return page.copy(height = high, lines = had + rows.mapIndexed { i, (id, row) -> lineAt(id, row, page.height - PAD + i * step, high.toFloat(), look, bubbled = true) })
    }
    private const val TYPED = 1_000_000
}
