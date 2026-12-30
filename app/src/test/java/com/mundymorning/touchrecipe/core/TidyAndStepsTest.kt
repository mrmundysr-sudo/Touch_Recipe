package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.Durations
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.quantity.Quantities
import com.mundymorning.touchrecipe.core.rescue.Rescue
import com.mundymorning.touchrecipe.core.rescue.RescueDraft
import com.mundymorning.touchrecipe.core.rescue.RescueState
import org.junit.Assert.*
import org.junit.Test

/** Same rules as the iPhone app: tight fraction characters, one recipe step = one step, Backspace joins and Enter splits. */
class TidyAndStepsTest {
    private fun t(s: String) = Quantities.tidyAmounts(s)

    @Test fun longDecimalsBecomeFractions() {
        assertEquals("⅓ cup diced green bell pepper", t("0.33333334326744 cup diced green bell pepper"))
        assertEquals("⅔ cup stock", t("0.6666666 cup stock"))
        assertEquals("1¾ cups chicken stock, or as needed", t("1.75 cups chicken stock, or as needed"))
        assertEquals("½ cup diced tomatoes", t("0.5 cup diced tomatoes"))
        assertEquals("2½ pounds beef", t("2.5 pounds beef"))
        assertEquals("1 cup flour", t("1.0 cup flour"))
    }
    @Test fun slashFractionsAndSpacedGlyphsBecomeTight() {
        assertEquals("⅓ cup diced onion", t("1/3 cup diced onion"))
        assertEquals("3½ cups flour", t("3 1/2 cups flour"))
        assertEquals("1½ cups milk", t("1-1/2 cups milk"))
        assertEquals("1½ cups milk", t("1 ½ cups milk"))
        assertEquals("½-¾ cup", t("1/2-3/4 cup"))
        assertEquals("1¼ inch balls", t("1 1/4 inch balls"))
    }
    @Test fun amountsNotCloseToACommonFractionStay() {
        assertEquals("0.4 cup honey", t("0.4 cup honey")); assertEquals("1.3 cups flour", t("1.3 cups flour")); assertEquals("1/16 teaspoon", t("1/16 teaspoon"))
    }
    @Test fun temperaturesSizesDatesTimesAndPricesAreLeftAlone() {
        for (x in listOf("Bake at 350.5° for 20 minutes", "Use a 9 x 13 pan", "Preheat to 350°F", "Cook 1.5 hours", "Date 1/2/2024", "Ratio 50/50", "Costs ${'$'}2.50", "Step 2. Mix", "Serves 4-6", "Fry for 15-20 minutes", "1 teaspoon salt", "2 packages yeast", "3 tablespoons butter"))
            assertEquals(x, t(x), x)
    }
    @Test fun aHeadingInsideTheListKeepsItsOwnLine() {
        fun read(text: String) = TextRecipeParser.parse(text).recipe
        val r = read("Fried Chicken\n\nIngredients\n8 chicken thighs\n2 cups buttermilk,\nshaken\n1 tsp salt,\nFOR THE FRY MIX\n2 cups flour\n1 cup sugar,\nDIVIDED\n1 tbsp paprika FOR THE HOT HONEY\n½ cup honey\nFor the dipping sauce\n1 cup mayo\n\nDirections\nFOR THE CHICKEN\nSoak the thighs overnight.\nFor the sauce\nStir everything together.\nFor the sauce, use a small bowl.")
        assertEquals(listOf("8 chicken thighs", "2 cups buttermilk, shaken", "1 tsp salt,", "*FOR THE FRY MIX", "2 cups flour", "1 cup sugar, DIVIDED", "1 tbsp paprika", "*FOR THE HOT HONEY", "½ cup honey", "*For the dipping sauce", "1 cup mayo"), r.ingredients.map { (if (it.header) "*" else "") + it.text })
        assertEquals(listOf("*FOR THE CHICKEN", "Soak the thighs overnight.", "*For the sauce", "Stir everything together.", "For the sauce, use a small bowl."), r.directions.map { (if (it.header) "*" else "") + it.text })
        // on a page set all in capitals, capitals say nothing
        assertEquals(listOf("1 CUP BUTTER, VERY SOFT", "2 CUPS FLOUR"), read("CAKE\n\nINGREDIENTS\n1 CUP BUTTER,\nVERY SOFT\n2 CUPS FLOUR\n\nDIRECTIONS\nMIX IT ALL.").ingredients.map { it.text })
    }
    @Test fun aDecimalInARangeBeforeAUnitIsTidied() { assertEquals("1½-2 cups flour", t("1.5-2 cups flour")) }
    @Test fun runningItTwiceChangesNothingMore() { for (x in listOf("0.33333334326744 cup", "1 1/2 cups", "1.75 cups", "3½ cups flour")) assertEquals(t(x), t(t(x))) }
    @Test fun theQuantityReaderStillUnderstandsTidiedText() {
        assertEquals(1.5, Quantities.parseLeading("1½ cups flour")!!.low, 1e-9); assertEquals(2.75, Quantities.parseLeading("2¾ cups")!!.low, 1e-9)
        assertEquals("3 cups flour", Quantities.scale("1½ cups flour", 2.0))
    }
    @Test fun timersUnderstandFractions() {
        assertEquals(5400, Durations.timerSeconds("Bake 1 1/2 hours")); assertEquals(5400, Durations.timerSeconds("Bake 1½ hours"))
        assertEquals(150, Durations.timerSeconds("Simmer 2½ minutes")); assertEquals(600, Durations.timerSeconds("Cook 10 to 12 minutes"))
    }

    private val cookies = """Peanut Butter Cookies
Ingredients
1 cup butter
2 cups flour
Directions
Step 1
Make the cookie dough:
Beat the butter until creamy, 2 minutes. Add the sugar.
Step 2
Chill the dough:
Wrap dough in plastic and refrigerate at least 3 hours.
Step 3
Preheat the oven to 375°F (190°C).
Step 4
Shape the cookies:
Shape the dough into 1 1/4 inch balls. Place them 3 inches apart.
Step 5
Bake the cookies:
Bake one sheet at time on the center rack at
375°F (190°C) until light brown, about 9 to 11 minutes.
Step 6
Enjoy!"""

    @Test fun sixRecipeStepsStaySixWithHeadingsBetween() {
        val d = TextRecipeParser.parse(cookies).recipe.directions
        assertEquals(6, d.count { !it.header })
        assertEquals(listOf("Make the cookie dough", "Chill the dough", "Shape the cookies", "Bake the cookies"), d.filter { it.header }.map { it.text })
        assertTrue(d.none { Regex("""^step\s*\d""", RegexOption.IGNORE_CASE).containsMatchIn(it.text) })
        assertTrue(d.filter { it.header }.all { it.timerSeconds == null })
    }
    @Test fun aLineThatStopsMidSentenceJoinsTheNextEvenWithANumber() {
        val t = TextRecipeParser.parse(cookies).recipe.directions.map { it.text }.first { it.contains("center rack") }
        assertTrue(t, t.contains("on the center rack at 375°F (190°C) until light brown"))
    }
    @Test fun fractionsInDirectionsAreTidiedAndTemperaturesAndTimesStay() {
        val all = TextRecipeParser.parse(cookies).recipe.directions.joinToString(" | ") { it.text }
        assertTrue(all, all.contains("1¼ inch balls")); assertTrue(all.contains("375°F (190°C)")); assertTrue(all.contains("9 to 11 minutes")); assertTrue(all.contains("3 inches apart"))
    }
    @Test fun alreadyNumberedStepsAreUnchanged() {
        val r = TextRecipeParser.parse("Soup\nIngredients\n1 onion\nDirections\n1. Chop the onion.\n2. Simmer for 10 minutes.\n3. Serve.").recipe
        assertEquals(listOf("Chop the onion.", "Simmer for 10 minutes.", "Serve."), r.directions.map { it.text }); assertTrue(r.directions.none { it.header })
    }
    @Test fun aLoneStepLabelNeverBecomesAStep() {
        val r = TextRecipeParser.parse("Soup\nIngredients\n1 onion\nDirections\nStep 1\nChop the onion.\nStep 2:\nSimmer.").recipe
        assertEquals(listOf("Chop the onion.", "Simmer."), r.directions.map { it.text })
    }

    private fun state() = RescueState(RescueDraft(recipe = Recipe(
        directions = listOf(Direction("d1", "Bake one sheet at time on the center rack at"), Direction("d2", "375°F until brown, about 10 minutes."), Direction("d3", "Chill", header = true), Direction("d4", "Rest.")),
        ingredients = listOf(Ingredient("i1", "1 cup"), Ingredient("i2", "flour")))))

    @Test fun backspaceJoinsWithOneSpaceAndTheCaretAtTheJoin() {
        val s = state(); val j = Rescue.joinPrev(s, "d2", "375°F until brown, about 10 minutes.")!!
        assertEquals("Bake one sheet at time on the center rack at 375°F until brown, about 10 minutes.", j.state.recipe.directions[0].text)
        assertEquals("Bake one sheet at time on the center rack at".length + 1, j.caret); assertEquals("d1", j.prevId); assertEquals(3, j.state.recipe.directions.size)
        assertEquals(600, j.state.recipe.directions[0].timerSeconds)
        assertEquals(s.recipe.directions, Rescue.undo(j.state).recipe.directions)
    }
    @Test fun joinUsesTheTextNowInTheBoxAndIgnoresFirstLinesAndHeadings() {
        val s = state()
        assertEquals("Bake one sheet at time on the center rack at edited text", Rescue.joinPrev(s, "d2", "edited text")!!.state.recipe.directions[0].text)
        assertNull(Rescue.joinPrev(s, "d1", "x")); assertNull(Rescue.joinPrev(s, "d3", "Chill")); assertNull(Rescue.joinPrev(s, "d4", "Rest."))
    }
    @Test fun ingredientsJoinAndAnEmptyLineJustDisappears() {
        val s = state()
        assertEquals("1 cup flour", Rescue.joinPrev(s, "i2", "flour")!!.state.recipe.ingredients[0].text)
        assertEquals(1, Rescue.joinPrev(s, "i2", "")!!.state.recipe.ingredients.size)
    }
    @Test fun enterSplitsAtTheCursorInOneUndo() {
        val s = state(); val text = "Mix the flour. Add the eggs and stir for 5 minutes."
        val s2 = Rescue.editStep(s, "d4", text); val at = text.indexOf("Add")
        val n = Rescue.splitLine(s2, "d4", text.substring(0, at), text.substring(at), "new1")
        val d = n.recipe.directions
        assertEquals(listOf("Mix the flour.", "Add the eggs and stir for 5 minutes."), d.takeLast(2).map { it.text }); assertEquals("new1", d.last().id)
        assertEquals(300, d.last().timerSeconds); assertNull(d[d.size - 2].timerSeconds)
        assertEquals(s2.recipe.directions, Rescue.undo(n).recipe.directions)
    }
}
