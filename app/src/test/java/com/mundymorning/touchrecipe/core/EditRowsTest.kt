package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.model.*
import org.junit.Assert.*
import org.junit.Test

/** What Enter, Backspace and a pasted list do to the lines of a recipe being written. (JavaScript: tests/atwork.test.mjs, tools/e2e-review.cjs) */
class EditRowsTest {
    private val rows = listOf(EditRow("a", "2 cups flour"), EditRow("b", "1 tsp salt"), EditRow("t", "For the fry mix", header = true), EditRow("c", "3 eggs"))
    private fun split(id: String, text: String, from: List<EditRow> = rows): EditRows.Result { var n = 0; return EditRows.split(from, id, text) { "new${++n}" } }
    private fun EditRows.Result.words() = rows.map { it.text }

    @Test fun enterStartsANewLineBelowOnEveryLine() {
        for ((i, r) in rows.withIndex()) {
            val s = split(r.id, r.text + "\n")
            assertEquals(rows.size + 1, s.rows.size); assertEquals(r, s.rows[i]); assertEquals(EditRow("new1", ""), s.rows[i + 1]); assertEquals("the cursor goes into the new line", "new1" to 0, s.focus to s.caret)
            assertEquals("the others stay as they are", rows, s.rows - s.rows[i + 1])
        }
    }

    @Test fun enterInTheMiddleTakesTheRestAlong() {
        val s = split("b", "1 tsp\n salt")
        assertEquals(listOf("2 cups flour", "1 tsp", "salt", "For the fry mix", "3 eggs"), s.words()); assertEquals("new1" to 0, s.focus to s.caret)
        assertEquals("at the very start an empty line comes above", listOf("2 cups flour", "", "1 tsp salt", "For the fry mix", "3 eggs"), split("b", "\n1 tsp salt").words())
        val t = split("t", "For the\n fry mix"); assertTrue("a title stays a title", t.rows[2].header); assertFalse("what follows is an ordinary line", t.rows[3].header)
    }

    @Test fun aPastedListBecomesItsLinesAndNoLineHoldsABreak() {
        val s = split("b", "1 tsp salt\r\n\r\n2 tbsp butter\r1 onion\n\n")
        assertEquals(listOf("2 cups flour", "1 tsp salt", "2 tbsp butter", "1 onion", "For the fry mix", "3 eggs"), s.words())
        assertEquals("the cursor stands after the last word", "new2" to "1 onion".length, s.focus to s.caret); assertEquals(s.rows.size, s.rows.map { it.id }.toSet().size)
        assertTrue(s.rows.none { '\n' in it.text || '\r' in it.text }); assertEquals(listOf("2 cups flour", "", "For the fry mix", "3 eggs"), split("b", "\n\n\n").words())
    }

    @Test fun backspaceAtTheStartJoinsTheLineAbove() {
        val j = EditRows.join(rows, "b")!!
        assertEquals(listOf("2 cups flour 1 tsp salt", "For the fry mix", "3 eggs"), j.words()); assertEquals("the cursor stays at the join", "a" to "2 cups flour ".length, j.focus to j.caret)
        assertNull("the first line has none above", EditRows.join(rows, "a")); assertNull("a title is left alone", EditRows.join(rows, "t")); assertNull("nothing is added to a title", EditRows.join(rows, "c")); assertNull(EditRows.join(rows, "gone"))
    }

    @Test fun joiningAddsOneSpaceAndOnlyWhereOneBelongs() {
        fun joined(up: String, down: String) = EditRows.join(listOf(EditRow("1", up), EditRow("2", down)), "2")!!.let { it.rows.single().text to it.caret }
        assertEquals("1 cup flour" to 6, joined("1 cup", "flour")); assertEquals("1 cup flour" to 6, joined("1 cup ", " flour")); assertEquals("half-and-half" to 5, joined("half-", "and-half"))
        assertEquals("flour" to 0, joined("", "flour")); assertEquals("an empty line just goes", "1 cup" to 5, joined("1 cup", ""))
    }

    @Test fun enterAndBackspaceUndoEachOther() {
        val s = split("b", "1 tsp\n salt"); assertEquals(rows, EditRows.join(s.rows, s.focus)!!.rows)
    }

    @Test fun aLineCanBecomeATitleAndBackAndKeepsItsWords() {
        val once = EditRows.toggleHeader(rows, "c"); assertEquals(EditRow("c", "3 eggs", header = true), once[3]); assertEquals(rows, EditRows.toggleHeader(once, "c"))
        assertEquals(listOf("b", "t", "a", "c"), EditRows.move(rows, 0, 2).map { it.id }); assertEquals(rows, EditRows.move(rows, 0, 9))
    }

    /** What a line had besides its words comes through all of it: ticks, a step's picture, its timer. */
    @Test fun theRecipeKeepsWhatItsLinesHad() {
        val r = Recipe(title = "Fried onions", ingredients = listOf(Ingredient("a", "1 onion"), Ingredient("t", "For the fry mix", header = true), Ingredient("b", "2 cups flour")), directions = listOf(Direction("1", "Mix it.", image = "bowl.jpg"), Direction("2", "Fry for 5 minutes.", timerSeconds = 240)))
        assertEquals(r, r.withIngredientRows(r.ingredientRows()).withDirectionRows(r.directionRows()))
        val s = r.withDirectionRows(split("1", "Mix\nit.", r.directionRows()).rows).directions
        assertEquals(listOf("Mix", "it.", "Fry for 5 minutes."), s.map { it.text }); assertEquals("bowl.jpg", s[0].image); assertNull(s[1].image); assertEquals("a timer set by hand stays while the words do", 240, s[2].timerSeconds)
        val i = r.withIngredientRows(split("b", "2 cups flour\n1 tsp paprika", r.ingredientRows()).rows).ingredients
        assertEquals(listOf(false, true, false, false), i.map { it.header }); assertEquals("1 tsp paprika", i.last().text)
    }
}
