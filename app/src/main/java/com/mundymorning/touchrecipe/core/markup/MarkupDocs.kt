package com.mundymorning.touchrecipe.core.markup

import com.mundymorning.touchrecipe.core.importer.LayoutReader
import com.mundymorning.touchrecipe.core.importer.TextLine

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
        val flat = doc.pages.flatMapIndexed { pi, p -> p.lines.map { l -> MarkupGuess.GLine(l.id, l.text, l.box.y.toDouble(), l.box.h.toDouble(), pi) } }
        val (ids, _) = MarkupGuess.guessRecipe(flat)
        return MDoc(doc.pages.map { p -> MPage(p.id, p.width, p.height, p.lines.map { it.copy(bubbled = it.id in ids) }, p.isText) })
    }

    /** How many recipes the app saw on these pages (for a "this picture may hold more than one recipe" note). */
    fun recipeCount(doc: MDoc): Int = MarkupGuess.guessRecipe(doc.pages.flatMap { p -> p.lines.map { l -> MarkupGuess.GLine(l.id, l.text, l.box.y.toDouble(), l.box.h.toDouble()) } }).second

    private fun max1(v: Int) = if (v < 1) 1 else v

    // ------------------------------------------------------------------------------------------------ typed or pasted text
    const val TEXT_W = 1000; const val TEXT_H = 1400
    private const val PAD = 0.06f; private const val LINE_H = 0.026f; private const val STEP_Y = 0.034f; private const val CHARS = 46

    /** Lays pasted text out as text pages: one row per line (long lines wrap), 40 rows to a page, each word given a box along its row. */
    fun fromText(text: String, guess: Boolean = true, maxPages: Int = 14): MDoc {
        val rows = ArrayList<String>()
        for (raw in text.lines()) {
            val t = raw.trim(); if (t.isEmpty()) continue
            val words = t.split(Regex("""\s+""")); var cur = StringBuilder()
            for (w in words) { if (cur.isNotEmpty() && cur.length + 1 + w.length > CHARS) { rows.add(cur.toString()); cur = StringBuilder() }; if (cur.isNotEmpty()) cur.append(' '); cur.append(w) }
            if (cur.isNotEmpty()) rows.add(cur.toString())
        }
        val perPage = 26
        val pages = rows.chunked(perPage).take(maxPages).mapIndexed { pi, chunk ->
            val id = "t$pi"
            val lines = chunk.mapIndexed { li, row ->
                val lid = "$id.l$li"; val wFrac = (0.88f * row.length / CHARS).coerceIn(0.05f, 0.88f)
                val box = NBox(PAD, 0.05f + li * STEP_Y, wFrac, LINE_H)
                MLine(lid, row, box, Markup.splitWords(lid, row, box))
            }
            MPage(id, TEXT_W, TEXT_H, lines, isText = true)
        }
        return withGuess(MDoc(pages), guess)
    }
}
