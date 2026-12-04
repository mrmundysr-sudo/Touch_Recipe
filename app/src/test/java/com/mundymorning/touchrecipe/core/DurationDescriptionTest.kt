package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.Durations
import com.mundymorning.touchrecipe.core.importer.WebRecipeExtractor
import org.junit.Assert.*
import org.junit.Test

class DurationDescriptionTest {
    @Test fun aDescriptionThatIsOnlyATimeIsRecognisedAndARealOneIsNot() {
        for (t in listOf("20 Mins", "20 mins", "1 hr 5 mins", "Total Time: 15 minutes", "Prep 5 min, Cook 10 min", "PT20M", "1 hour and 30 minutes", "45 min.", "1½ hours", "15-20 minutes")) assertTrue(t, Durations.isOnlyDuration(t))
        for (t in listOf("", "Quick 20 minute dinner", "Ready in 20 minutes with only five ingredients.", "Sausages wrapped in crescent dough.", "Serves 4")) assertFalse(t, Durations.isOnlyDuration(t))
        assertEquals("", Durations.descriptionOrBlank("20 Mins")); assertEquals("Sausages in dough.", Durations.descriptionOrBlank("Sausages in dough.")); assertEquals("", Durations.descriptionOrBlank(null))
    }

    private fun page(desc: String, meta: String = "") = """<html><head><title>Pigs in a Blanket</title>$meta<script type="application/ld+json">{"@context":"https://schema.org","@type":"Recipe","name":"Sausage Pigs in a Blanket","description":"$desc","prepTime":"PT5M","cookTime":"PT10M","recipeIngredient":["1 package cocktail links","2 cans crescent dough"],"recipeInstructions":[{"@type":"HowToStep","text":"Wrap each sausage in dough."},{"@type":"HowToStep","text":"Bake 10 minutes."}]}</script></head><body></body></html>"""

    @Test fun anImportedRecipeKeepsNoTimeOnlyDescription() {
        assertEquals("", WebRecipeExtractor.extract(page("20 Mins"), "https://example.com/pigs").recipe.description)
        assertEquals("Smoky sausages baked in buttery crescent dough.", WebRecipeExtractor.extract(page("20 Mins", """<meta name="description" content="Smoky sausages baked in buttery crescent dough.">"""), "https://example.com/pigs").recipe.description)
        assertEquals("Smoky sausages in dough.", WebRecipeExtractor.extract(page("Smoky sausages in dough."), "https://example.com/pigs").recipe.description)
    }
}
