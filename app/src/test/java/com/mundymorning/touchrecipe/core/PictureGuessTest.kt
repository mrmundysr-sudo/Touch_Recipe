package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.*
import com.mundymorning.touchrecipe.core.model.ImportMethod
import com.mundymorning.touchrecipe.core.quantity.Quantities
import org.junit.Assert.*
import org.junit.Test

class PictureGuessTest {
    @Test fun aMisreadOneBecomesOneOnlyBeforeAnAmountWord() {
        assertEquals("1 cup sugar", Quantities.fixMisreadOne("I cup sugar")); assertEquals("1 cup sugar", Quantities.tidyAmounts("l cup sugar"))
        assertEquals("- 1 tablespoon salt", Quantities.fixMisreadOne("- | tablespoon salt")); assertEquals("1½ cups milk", Quantities.tidyAmounts("I ½ cups milk").replace("1 ½", "1½"))
        assertEquals("I love this soup", Quantities.fixMisreadOne("I love this soup")); assertEquals("1 egg", Quantities.fixMisreadOne("l egg"))
        assertEquals("1/2 cup milk", Quantities.fixMisreadOne("l/2 cup milk")); assertEquals("1-2 tbsp honey", Quantities.fixMisreadOne("I-2 tbsp honey")); assertEquals("1 onion, chopped", Quantities.fixMisreadOne("l onion, chopped"))
        assertEquals("1 cup butter", Quantities.fixMisreadOne("| cup butter")); assertEquals("1 1/2 cups sugar", Quantities.fixMisreadOne("| 1/2 cups sugar")); assertEquals("10 oz chocolate", Quantities.fixMisreadOne("lO oz chocolate"))
        for (x in listOf("| 1/2 cup sugar", "| ½ tsp salt", "| 2 cups flour", "l2 oz penne", "lo mein noodles", "I onion", "I like it sweet", "low-fat milk")) assertEquals("a frame, or nothing that is sure", x, Quantities.fixMisreadOne(x))
    }

    /** The same ingredients as tests/tidyamounts.test.mjs. */
    @Test fun anIngredientThatBeginsWithAMisreadOneIsAnIngredientOfItsOwnAndKeepsItsAmount() {
        val read = listOf("3 cups flour", "l cup butter", "| cup milk", "l/2 tsp salt", "I½ cups sugar", "| 1/2 cup nuts", "l onion", "l2 oz chocolate", "l0 oz cream", "2 eggs,", "beaten")
        val draft = TextRecipeParser.parse("Pound Cake\nIngredients\n${read.joinToString("\n")}\nDirections\nMix everything and bake for an hour.", ImportMethod.OCR)
        assertEquals(listOf("3 cups flour", "1 cup butter", "1 cup milk", "1/2 tsp salt", "1½ cups sugar", "1/2 cup nuts", "1 onion", "l2 oz chocolate", "10 oz cream", "2 eggs, beaten"), draft.recipe.ingredients.map { it.text })
        assertEquals("½ tsp salt", draft.withTidyAmounts().recipe.ingredients[3].text)
    }

    @Test fun phoneFurnitureIsRecognisedOnlyWhereItBelongs() {
        assertTrue(PictureGuess.isDeviceChrome("12 of 340")); assertTrue(PictureGuess.isDeviceChrome("Page 1 (1/2)"))
        assertTrue(PictureGuess.isDeviceChrome("9:41", 0.01, 0.03)); assertFalse("a time in the middle of the page is the recipe's", PictureGuess.isDeviceChrome("9:41", 0.5, 0.52))
        assertTrue(PictureGuess.isDeviceChrome("Share", 0.95, 0.97)); assertFalse(PictureGuess.isDeviceChrome("Share with friends", 0.95, 0.97))
        assertFalse(PictureGuess.isDeviceChrome("2 cups flour", 0.01, 0.03))
        val ls = listOf(TextLine("9:41", 0f, 0f, 50f, 20f), TextLine("Pancakes", 0f, 200f, 200f, 240f), TextLine("2 cups flour", 0f, 300f, 300f, 330f), TextLine("84%", 0f, 970f, 40f, 1000f))
        assertEquals(listOf("Pancakes", "2 cups flour"), PictureGuess.dropChrome(ls, mapOf(0 to 1000f)).map { it.text })
    }

    @Test fun creditLinesAreRecognised() {
        assertTrue(PictureGuess.looksLikeCredit("Carmen & Bill Biddle")); assertTrue(PictureGuess.looksLikeCredit("by Anna Lee")); assertTrue(PictureGuess.looksLikeCredit("Recipe from Aunt May"))
        assertFalse(PictureGuess.looksLikeCredit("2 cups flour")); assertFalse(PictureGuess.looksLikeCredit("Mix well and bake.")); assertFalse(PictureGuess.looksLikeCredit("Lobster"))
    }

    @Test fun aCreditUnderTheTitleGoesToNotesNotTheDescription() {
        val d = TextRecipeParser.parse("Applesauce Cake\nCarmen & Bill Biddle\nIngredients\n2 cups flour\n1 cup sugar\n1 cup applesauce\nDirections\nMix everything together. Bake 40 minutes at 350 degrees.", ImportMethod.OCR)
        assertEquals("Applesauce Cake", d.recipe.title); assertTrue(d.recipe.notes.contains("Carmen & Bill Biddle")); assertFalse(d.recipe.description.contains("Carmen"))
    }

    @Test fun aPictureWithTwoRecipesIsFlagged() {
        val text = "Pancakes\nPrep time: 10 minutes\n2 cups flour\n1 cup milk\n2 eggs\nMix the batter and fry the pancakes in butter until golden brown on both sides.\nWaffles\nPrep time: 5 minutes\n2 cups flour\n1 cup milk\n2 eggs\nMix and cook in the waffle iron."
        val d = TextRecipeParser.parse(text, ImportMethod.OCR)
        assertTrue(d.warnings.any { it.message.contains("more than one recipe") })
        val single = TextRecipeParser.parse("Pancakes\nPrep time: 10 minutes\n2 cups flour\n1 cup milk\n2 eggs\nMix the batter and fry the pancakes in butter until golden brown on both sides.", ImportMethod.OCR)
        assertFalse(single.warnings.any { it.message.contains("more than one recipe") })
    }
}
