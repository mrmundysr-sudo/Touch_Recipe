package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.model.ImportMethod
import com.mundymorning.touchrecipe.core.model.Severity
import com.mundymorning.touchrecipe.core.quantity.Quantities
import org.junit.Assert.*
import org.junit.Test

class QuantityTest {
    @Test fun scalesSimpleAmounts() {
        assertEquals("2 cups flour", Quantities.scale("1 cup flour", 2.0))
        assertEquals("1/2 cup flour", Quantities.scale("1 cup flour", 0.5))
        assertEquals("4 tbsp butter", Quantities.scale("2 tbsp butter", 2.0))
        assertEquals("1 clove garlic", Quantities.scale("2 cloves garlic", 0.5))
        assertEquals("3 eggs", Quantities.scale("2 eggs", 1.5))
        assertEquals("1/2 tsp salt", Quantities.scale("1 tsp salt", 0.5))
    }
    @Test fun scalesMixedAndUnicodeFractions() {
        assertEquals("3 cups milk", Quantities.scale("1 1/2 cups milk", 2.0))
        assertEquals("1 cup sugar", Quantities.scale("½ cup sugar", 2.0))
        assertEquals("3 cups rice", Quantities.scale("1½ cups rice", 2.0))
    }
    @Test fun scalesRanges() {
        assertEquals("4-6 cloves garlic", Quantities.scale("2-3 cloves garlic", 2.0))
        assertEquals("4-6 cloves garlic", Quantities.scale("2 to 3 cloves garlic", 2.0))
    }
    @Test fun leavesTextAmountsAlone() {
        assertEquals("salt to taste", Quantities.scale("salt to taste", 3.0))
        assertEquals("a pinch of nutmeg", Quantities.scale("a pinch of nutmeg", 3.0))
        assertEquals("Salt and pepper", Quantities.scale("Salt and pepper", 2.0))
    }
    @Test fun onlyScalesLeadingAmount() {
        assertEquals("2 (14 oz) cans tomatoes", Quantities.scale("1 (14 oz) cans tomatoes", 2.0))
        assertEquals("4 chicken thighs, cooked at 350F", Quantities.scale("2 chicken thighs, cooked at 350F", 2.0))
    }
    @Test fun doesNotCorruptOnBadFactor() {
        assertEquals("1 cup flour", Quantities.scale("1 cup flour", 0.0))
        assertEquals("1 cup flour", Quantities.scale("1 cup flour", Double.NaN))
    }
    @Test fun formatsFractions() {
        assertEquals("1/3", Quantities.format(1.0 / 3))
        assertEquals("2/3", Quantities.format(2.0 / 3))
        assertEquals("1 1/4", Quantities.format(1.25))
        assertEquals("12", Quantities.format(12.0))
    }
    @Test fun servingsFactor() {
        assertEquals(2.0, Quantities.factor(4, 8), 0.0001)
        assertEquals(1.0, Quantities.factor(null, 8), 0.0001)
    }
    @Test fun decimalCommaAndMalformed() {
        assertEquals("3 dl milk", Quantities.scale("1,5 dl milk", 2.0))
        assertEquals("2x4 board", Quantities.scale("2x4 board", 2.0))
    }

    /** Seen on a phone and never on a computer: "3-4 lb" for eight instead of six came out as "4-4 lb". Every kind of amount, away from the beginning of the line. */
    @Test fun everyPartOfAnAmountIsScaled() {
        for ((line, twice) in listOf(
            "3-4 lb chuck roast" to "6-8 lb chuck roast", "3 to 4 lb chuck roast" to "6-8 lb chuck roast", "1/2 cup sugar" to "1 cup sugar", "1 1/2 cups flour" to "3 cups flour", "1½ cups flour" to "3 cups flour",
            "1 ½ cups flour" to "3 cups flour", "2.5 cups milk" to "5 cups milk", "1/4-1/2 tsp salt" to "1/2-1 tsp salt", ".5 oz yeast" to "1 oz yeast", "1 1/2-2 lb beef" to "3-4 lb beef", "½ to ¾ cup oil" to "1-1 1/2 cups oil", "250g butter" to "500g butter",
        )) assertEquals(line, twice, Quantities.scale(line, 2.0).replace("cup oil", "cups oil"))
        assertEquals("4-5 1/3 lb chuck roast", Quantities.scale("3-4 lb chuck roast", 8 / 6.0)); assertEquals("2x4 board", Quantities.scale("2x4 board", 2.0)); assertEquals("350F oven", Quantities.scale("350F oven", 2.0))
    }

    /** \\G means something else on a phone, and an open brace that is not escaped cannot even be read there. */
    /** tests/fixtures/scaled.json is read by both apps (the iPhone app in tests/engine.test.mjs). */
    @Test fun scaledAmountsAreOnesAKitchenCanMeasure() {
        val all = kotlinx.serialization.json.Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("scaled.json")!!.readBytes().toString(Charsets.UTF_8)).let { it as kotlinx.serialization.json.JsonArray }
        fun kotlinx.serialization.json.JsonElement.at(k: String) = ((this as kotlinx.serialization.json.JsonObject)[k] as kotlinx.serialization.json.JsonPrimitive).content
        val wrong = all.map { Triple("${it.at("line")} × ${it.at("factor")}", it.at("says"), Quantities.scale(it.at("line"), it.at("factor").toDouble())) }.filter { it.second != it.third }
        assertTrue(all.size > 20); assertEquals(emptyList<Any>(), wrong)
    }

    /** tests/fixtures/lostline.json is read by both apps (the iPhone app in tests/engine.test.mjs). Seen on a real page: "1/2 teaspoon salt" was read as "12 teaspoon salt". */
    @Test fun anAmountThatLostTheLineOfItsFractionIsPointedOutAndNeverChanged() {
        val all = kotlinx.serialization.json.Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("lostline.json")!!.readBytes().toString(Charsets.UTF_8)) as kotlinx.serialization.json.JsonArray
        fun kotlinx.serialization.json.JsonElement.at(k: String) = ((this as kotlinx.serialization.json.JsonObject)[k] as kotlinx.serialization.json.JsonPrimitive).let { if (it is kotlinx.serialization.json.JsonNull) null else it.content }
        assertTrue(all.size > 30); assertEquals(emptyList<Any>(), all.map { Triple(it.at("line"), it.at("may"), Quantities.lostLine(it.at("line")!!)) }.filter { it.second != it.third })
        fun said(vararg lines: String): List<Pair<String, String>> {
            val d = TextRecipeParser.parse((listOf("Butter Cookies", "Ingredients") + lines + listOf("Directions", "Mix everything and bake for 10 minutes.")).joinToString("\n"), ImportMethod.OCR)
            assertEquals(lines.toList(), d.recipe.ingredients.map { it.text }); return d.warnings.filter { it.severity != Severity.INFO }.map { it.field to it.message }
        }
        assertEquals(emptyList<Any>(), said("2 cups flour", "1/2 cup milk", "12 eggs"))
        assertEquals(listOf("amounts" to "“12 teaspoon fine sea salt” may mean ½ teaspoon. Compare with the original."), said("2 cups flour", "12 teaspoon fine sea salt"))
        assertEquals(listOf("amounts" to "“12 teaspoon fine sea salt” may mean ½ teaspoon, “14 cup light brown sugar, packed well and without…” ¼ cup. Compare with the original."),
            said("12 teaspoon fine sea salt", "14 cup light brown sugar, packed well and without any lumps"))
    }

    @Test fun noPatternReadsDifferentlyOnAPhone() {
        val sources = java.io.File("src/main/java"); org.junit.Assume.assumeTrue("only where the repository lies", sources.isDirectory)
        val odd = sources.walk().filter { it.extension == "kt" }.flatMap { f -> f.readLines().mapIndexedNotNull { i, l -> if (Regex("""(Regex|toRegex|compile)\(.*\\G""").containsMatchIn(l)) "${f.name}:${i + 1}" else null } }.toList()
        assertEquals("ask with matchAt(text, from) instead of \\G", emptyList<String>(), odd)
    }
}
