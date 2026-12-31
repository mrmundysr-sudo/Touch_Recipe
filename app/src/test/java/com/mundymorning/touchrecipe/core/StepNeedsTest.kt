package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.cook.Need
import com.mundymorning.touchrecipe.core.cook.StepNeeds
import com.mundymorning.touchrecipe.core.model.Direction
import com.mundymorning.touchrecipe.core.model.Ingredient
import com.mundymorning.touchrecipe.core.units.MeasureSystem
import com.mundymorning.touchrecipe.core.units.Measures
import org.junit.Assert.*
import org.junit.Test

class StepNeedsTest {
    private fun needs(ingredients: List<String>, vararg steps: String) =
        StepNeeds.forSteps(steps.map { Direction(text = it) }, ingredients.map { Ingredient(text = it) }).map { l -> l.map { it.ingredient.text } }

    @Test fun findsWhatEachStepNeeds() {
        val pasta = listOf("1 lb spaghetti", "2 tbsp olive oil", "3 cloves garlic, minced", "1 can (14 oz) crushed tomatoes", "salt to taste", "1/2 cup fresh basil leaves, torn")
        val r = needs(pasta, "Bring a large pot of salted water to a boil and cook the spaghetti for 9 minutes.", "Warm the oil and soften the garlic for 2 minutes.", "Add the tomatoes and simmer 15 minutes. Toss with the pasta and basil.")
        assertEquals(listOf("1 lb spaghetti"), r[0].filter { "salt" !in it })
        assertEquals(listOf("2 tbsp olive oil", "3 cloves garlic, minced"), r[1])
        assertEquals(listOf("1 can (14 oz) crushed tomatoes", "1/2 cup fresh basil leaves, torn"), r[2])
    }

    @Test fun tellsSimilarIngredientsApart() {
        val cake = listOf("1 cup butter, softened", "1/2 cup peanut butter", "1 cup brown sugar", "1/2 cup granulated sugar", "2 large eggs", "2 cups all-purpose flour", "1 tsp baking powder", "1 tsp baking soda", "1 tsp vanilla extract")
        val r = needs(cake, "Beat the butter, brown sugar and vanilla until pale.", "Stir in the peanut butter.", "Cream the butter and sugar.", "Whisk flour, baking powder and baking soda.", "Beat in the eggs one at a time.")
        assertEquals(listOf("1 cup butter, softened", "1 cup brown sugar", "1 tsp vanilla extract"), r[0])
        assertEquals(listOf("1/2 cup peanut butter"), r[1])
        assertTrue(r[2].containsAll(listOf("1 cup butter, softened", "1 cup brown sugar", "1/2 cup granulated sugar"))); assertFalse("1/2 cup peanut butter" in r[2])
        assertEquals(listOf("2 cups all-purpose flour", "1 tsp baking powder", "1 tsp baking soda"), r[3])
        assertEquals(listOf("2 large eggs"), r[4])
    }

    @Test fun seasoningAndSharedAmounts() {
        val l = listOf("1 red bell pepper, sliced", "1/2 tsp black pepper", "1 tsp kosher salt", "4 tbsp butter, divided")
        val r = needs(l, "Season with salt and pepper.", "Fry the bell pepper in half of the butter.", "Finish with the rest of the butter.")
        assertEquals(listOf("1/2 tsp black pepper", "1 tsp kosher salt"), r[0])
        assertEquals(listOf("1 red bell pepper, sliced", "4 tbsp butter, divided"), r[1])
        val shared = StepNeeds.forSteps(listOf("Fry in half of the butter.", "Rest.", "Finish with the rest of the butter.").map { Direction(text = it) }, listOf(Ingredient(text = "4 tbsp butter, divided")))
        assertEquals("an amount used twice says so", listOf(3), shared[0].single().alsoIn); assertEquals(listOf(1), shared[2].single().alsoIn); assertTrue(shared[1].isEmpty())
        assertEquals(listOf("in all; also step 3", "in all; also steps 1 and 3", "in all; also steps 1, 3 and 4", "in all; also steps 1, 2, 3 and more"), listOf(listOf(3), listOf(1, 3), listOf(1, 3, 4), listOf(1, 2, 3, 4)).map { Need(Ingredient(text = "salt"), it).also })
    }

    @Test fun staysQuietWhenAStepNamesNothing() {
        assertEquals(listOf(emptyList<String>(), emptyList(), emptyList()), needs(listOf("1 cup flour", "1 cup milk"), "Preheat the oven to 350F.", "Mix all the ingredients.", "Let it cool completely."))
        assertEquals(listOf(emptyList<String>()), needs(emptyList(), "Add the flour."))
    }

    @Test fun amountsForBoldType() {
        fun lead(s: String) = s.substring(0, StepNeeds.amountEnd(s))
        assertEquals("1 1/2 cups", lead("1 1/2 cups flour")); assertEquals("2", lead("2 boneless, skinless chicken breasts")); assertEquals("1 (14 oz) can", lead("1 (14 oz) can tomatoes"))
        assertEquals("½ tsp", lead("½ tsp salt")); assertEquals("", lead("salt to taste")); assertEquals("8 fl oz", lead("8 fl oz milk")); assertEquals("2-3 tbsp", lead("2-3 tbsp oil"))
    }

    @Test fun measuresAreShownWithoutChangingTheRecipe() {
        val m = MeasureSystem.METRIC; val us = MeasureSystem.US
        assertEquals("240 g all-purpose flour", Measures.line("2 cups all-purpose flour", m)); assertEquals("240 ml milk", Measures.line("1 cup milk", m)); assertEquals("450 g ground beef", Measures.line("1 lb ground beef", m))
        assertEquals("spoons are the same everywhere", "2 tbsp olive oil", Measures.line("2 tbsp olive oil", m)); assertEquals("3 cloves garlic", Measures.line("3 cloves garlic", m)); assertEquals("salt to taste", Measures.line("salt to taste", m))
        assertEquals("a milk is not a flour", "240 ml almond milk", Measures.line("1 cup almond milk", m)); assertEquals("85 g chocolate chips", Measures.line("1/2 cup chocolate chips", m))
        assertEquals("1.35 kg chuck roast", Measures.line("3 lb chuck roast", m)); assertEquals("1.35 kg-1.8 kg chuck roast", Measures.line("3-4 lb chuck roast", m).replace("1.35-1.8 kg", "1.35 kg-1.8 kg"))
        assertEquals("1 lb beef mince", Measures.line("450 g beef mince", us)); assertEquals("half a kilo is more than a pound", "17 1/2 oz beef mince", Measures.line("500 g beef mince", us)); assertEquals("2 1/4 lb potatoes", Measures.line("1 kg potatoes", us)); assertEquals("3 1/2 oz butter", Measures.line("100 g butter", us)); assertEquals("1 cup milk", Measures.line("240 ml milk", us)); assertEquals("1 cup milk", Measures.line("1 cup milk", us)); assertEquals("1 cup milk", Measures.line("1 cup milk", MeasureSystem.AS_WRITTEN))
        assertEquals("Bake at 350°F (175 °C) for 30 minutes.", Measures.step("Bake at 350°F for 30 minutes.", m)); assertEquals("Heat to 180°C (355 °F).", Measures.step("Heat to 180°C.", us))
        assertEquals("Preheat oven to 425°F (220°C).", Measures.step("Preheat oven to 425°F (220°C).", m)); assertEquals("Simmer for 45 minutes.", Measures.step("Simmer for 45 minutes.", m))
    }
}
