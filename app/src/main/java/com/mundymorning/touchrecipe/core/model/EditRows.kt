package com.mundymorning.touchrecipe.core.model

import com.mundymorning.touchrecipe.core.importer.Durations

/** One line of a list while it is being edited: an ingredient, a step, or the title of a section. */
data class EditRow(val id: String, val text: String, val header: Boolean = false)

/** What Enter, Backspace and a pasted list do to the lines being edited. A line never holds a line break. */
object EditRows {
    /** The new lines, and where the cursor goes. */
    data class Result(val rows: List<EditRow>, val focus: String, val caret: Int)

    /**
     * [text] is what line [id] holds now, with one or more line breaks in it. Enter cuts the line at the cursor and what follows becomes a
     * new line below. A pasted list becomes one line for each of its own; its blank lines are left out.
     */
    fun split(rows: List<EditRow>, id: String, text: String, newId: () -> String = ::newId): Result {
        val i = rows.indexOfFirst { it.id == id }; val all = text.replace("\r\n", "\n").replace('\r', '\n').split('\n').map { it.trim() }
        if (i < 0 || all.size < 2) return Result(rows, id, text.length)
        val typed = all.size == 2
        val pieces = if (typed) all else all.filter { it.isNotEmpty() }.ifEmpty { listOf("") }
        val added = pieces.drop(1).map { EditRow(newId(), it) }
        val out = rows.toMutableList(); out[i] = rows[i].copy(text = pieces[0]); out.addAll(i + 1, added)
        val last = added.lastOrNull() ?: return Result(out, id, pieces[0].length)
        return Result(out, last.id, if (typed) 0 else last.text.length)
    }

    /** Backspace at the very start of a line joins it onto the one above, with one space between. Section titles and the first line are left alone: null. */
    fun join(rows: List<EditRow>, id: String): Result? {
        val i = rows.indexOfFirst { it.id == id }
        if (i <= 0 || rows[i].header || rows[i - 1].header) return null
        val up = rows[i - 1]; val rest = rows[i].text.trim()
        val gap = if (up.text.isEmpty() || rest.isEmpty() || up.text.last().let { it.isWhitespace() || it == '-' }) "" else " "
        val out = rows.toMutableList(); out[i - 1] = up.copy(text = up.text + gap + rest); out.removeAt(i)
        return Result(out, up.id, up.text.length + gap.length)
    }

    fun move(rows: List<EditRow>, from: Int, to: Int): List<EditRow> = if (from == to || from !in rows.indices || to !in rows.indices) rows else rows.toMutableList().also { val x = it.removeAt(from); it.add(to, x) }
    fun toggleHeader(rows: List<EditRow>, id: String): List<EditRow> = rows.map { if (it.id == id) it.copy(header = !it.header) else it }
}

fun Recipe.ingredientRows(): List<EditRow> = ingredients.map { EditRow(it.id, it.text, it.header) }
fun Recipe.directionRows(): List<EditRow> = directions.map { EditRow(it.id, it.text, it.header) }

/** The edited lines put back into the recipe. What a line had besides its words (a tick) stays with it. */
fun Recipe.withIngredientRows(rows: List<EditRow>): Recipe {
    val old = ingredients.associateBy { it.id }
    return copy(ingredients = rows.map { (old[it.id] ?: Ingredient(it.id, "")).copy(text = it.text.trim(), header = it.header) })
}

/** A step keeps its picture whatever happens to its words. Its timer follows the time its words name, unless the words did not change. */
fun Recipe.withDirectionRows(rows: List<EditRow>): Recipe {
    val old = directions.associateBy { it.id }
    return copy(directions = rows.map { row ->
        val was = old[row.id]; val text = row.text.trim()
        (was ?: Direction(row.id, "")).copy(text = text, header = row.header, timerSeconds = if (row.header) null else if (was != null && was.text == text && !was.header) was.timerSeconds else Durations.timerSeconds(text))
    })
}
