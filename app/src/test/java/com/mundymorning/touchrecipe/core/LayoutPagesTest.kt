package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.LayoutReader
import com.mundymorning.touchrecipe.core.importer.TextLine
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.model.ImportMethod
import com.mundymorning.touchrecipe.core.quantity.Quantities
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** The pages in tests/fixtures/layout are read by both apps (the iPhone app in tests/layout-pages.test.mjs) and must give the same recipe. */
class LayoutPagesTest {
    private val names = listOf("amount-table.json", "amounts-that-count.json", "close-rows-two-columns.json", "close-rows.json", "printed-page.json", "saved-web-page.json")
    private class Page(val name: String, val json: JsonObject) {
        val pieces = json.getValue("pieces").jsonArray.map { p -> val a = p.jsonArray; TextLine(a[0].jsonPrimitive.content, a[1].jsonPrimitive.float, a[2].jsonPrimitive.float, a[3].jsonPrimitive.float, a[4].jsonPrimitive.float, a.getOrNull(5)?.jsonPrimitive?.int ?: 0) }
        fun lines(key: String) = json.getValue(key).jsonArray.map { it.jsonPrimitive.content }
    }
    private val pages = names.map { Page(it, Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("layout/$it")!!.readBytes().toString(Charsets.UTF_8)).jsonObject) }

    @Test fun noPageIsForgotten() {
        val folder = File("../tests/fixtures/layout"); assumeTrue("only where the repository lies", folder.isDirectory)
        assertEquals(folder.list()!!.filter { it.endsWith(".json") }.sorted(), names)
    }

    /** The iPhone hands over one word at a time, in boxes as tall as the line instead of the letters. */
    private fun asWords(l: TextLine): List<TextLine> {
        val per = l.width / l.text.length; val out = mutableListOf<TextLine>()
        Regex("""\S+""").findAll(l.text).forEach { m -> out += TextLine(m.value, l.left + per * m.range.first, l.top - l.height * 0.2f, l.left + per * (m.range.last + 1), l.bottom + l.height * 0.18f, l.page) }
        return out
    }

    @Test fun everyPageIsReadInTheRightOrder() {
        assertTrue(pages.size >= 4)
        for (p in pages) {
            val got = LayoutReader.readWithNotes(p.pieces)
            assertEquals(p.name, p.lines("text").joinToString("\n"), got.text)
            assertEquals(p.name, p.lines("another"), got.extra.lines().filter { it.isNotEmpty() })
            assertEquals(p.name, p.lines("another").isNotEmpty(), got.notes.isNotEmpty())
        }
    }

    @Test fun theOrderDoesNotDependOnTheOrderInTheFile() {
        for (p in pages) assertEquals(p.name, p.lines("text").joinToString("\n"), LayoutReader.read(p.pieces.shuffled(java.util.Random(7))))
    }

    /** Pages nobody printed, with rows of every distance, step numbers of every kind, one column or two, in whole lines or single words. (iPhone: layout-pages.test.mjs) */
    @Test fun stepNumbersAndRowsOfEverySizeAndDistanceGiveTheSameRecipe() {
        val f = 10f; val w = 0.5f; var pages = 0
        val lists = listOf(listOf("1 cup sugar", "2 eggs, beaten", "3 tbsp melted butter", "4 cups flour", "Juice of 2 lemons"), listOf("2 cups flour", "1/2 cup butter", "3 eggs", "1 cup sugar", "1 pinch of salt"))
        val steps = listOf(listOf("Heat the oven to 350 F and grease", "a square pan with some butter."), listOf("Press the crust into the pan."), listOf("Whisk the eggs with the sugar and", "the juice, pour them over the", "crust and bake for 25 minutes."), listOf("Cool completely before cutting."))
        for (single in listOf(true, false)) for (k in listOf(0.7f, 1f, 1.28f)) for (pitch in listOf(1.25f, 1.5f, 1.8f)) for (extra in listOf(0f, 0.4f, 0.9f)) for (style in listOf("hanging", "column", "large", "inline")) for (beside in listOf(false, true)) for (list in lists) {
            if (style == "large" && extra < 0.4f) continue                                             // nobody prints large numbers that touch each other
            fun box(t: String, x: Float, y: Float, size: Float) = TextLine(t, x, y - size * k / 2, x + t.length * size * w, y + size * k / 2)
            fun put(t: String, x: Float, y: Float, size: Float) = if (single) Regex("""\S+""").findAll(t).map { box(it.value, x + it.range.first * size * w, y, size) }.toList() else listOf(box(t, x, y, size))
            val p = f * pitch; val all = put("Lemon Bars", 40f, 40f, 20f).toMutableList(); val col = if (beside) 300f else 40f; val text = col + mapOf("hanging" to 12f, "column" to 18f, "large" to 22f, "inline" to 14f).getValue(style); var y = 80f
            all += put("Ingredients", 40f, y, 14f); y += p + 8; for (t in list) { all += put(t, 52f, y, f); y += p + extra * f }
            y = if (beside) 80f else y + 16; all += put("Directions", col, y, 14f); y += p + 8
            steps.forEachIndexed { i, lines ->
                if (style == "inline") all += put("${i + 1}. ${lines[0]}", col + 2, y, f)
                else {
                    val t = if (style == "hanging") "${i + 1}." else "${i + 1}"; val large = style == "large"
                    all += box(t, if (style == "hanging") text - 2.7f - t.length * f * w else col, if (large && lines.size > 1) y + p / 2 else y, if (large) 22f else f); all += put(lines[0], text, y, f)
                }
                lines.drop(1).forEachIndexed { j, l -> all += put(l, text, y + (j + 1) * p, f) }; y += lines.size * p + extra * f + if (style == "large") 8 else 0
            }
            val r = TextRecipeParser.parse(LayoutReader.read(all), ImportMethod.TEXT).recipe; val about = "$single $style $k $pitch $extra $beside"; pages++
            assertEquals(about, "Lemon Bars", r.title); assertEquals(about, list, r.ingredients.map { it.text }); assertEquals(about, steps.map { it.joinToString(" ") }, r.directions.map { it.text })
        }
        assertEquals(792, pages)
    }

    @Test fun wordByWordPiecesGiveTheSameRecipe() { for (p in pages) check(p, p.pieces.flatMap(::asWords)) }

    @Test fun theRecipeIsComplete() { for (p in pages) check(p, p.pieces) }

    private fun check(p: Page, pieces: List<TextLine>) {
        val r = TextRecipeParser.parse(LayoutReader.read(pieces), ImportMethod.TEXT).recipe; val want = p.json.getValue("recipe").jsonObject
        assertEquals(p.name, want.getValue("title").jsonPrimitive.content, r.title)
        assertEquals(p.name, want.getValue("ingredients").jsonArray.map { it.jsonPrimitive.content }, r.ingredients.map { it.text })
        assertEquals(p.name, want.getValue("directions").jsonArray.map { it.jsonPrimitive.content }, r.directions.map { it.text })
        for ((key, value) in listOf("servings" to r.servings, "prep" to r.prepMinutes, "cook" to r.cookMinutes, "total" to r.totalMinutes)) assertEquals("${p.name} $key", want.getValue(key).jsonPrimitive.intOrNull, value)
        assertEquals(p.name, want.getValue("notes").jsonPrimitive.content, r.notes)
    }

    @Test fun printedFractionsAreRealAmounts() {
        val pie = pages.first { it.name == "amount-table.json" }
        val amounts = TextRecipeParser.parse(LayoutReader.read(pie.pieces), ImportMethod.TEXT).recipe.ingredients.map { Quantities.parseLeading(it.text)?.low }
        assertEquals(listOf(2.0, 1.5, 1.0, 0.5, 0.25, 2.0), amounts)
        assertEquals("3 cups turkey", Quantities.scale("1 1⁄2 cups turkey", 2.0)); assertEquals("1/2 tsp salt", Quantities.scale("1∕4 tsp salt", 2.0))
        assertEquals("1½ cups turkey", Quantities.tidyAmounts("1 1⁄2 cups turkey")); assertEquals("salt⁄pepper mix", Quantities.tidyAmounts("salt⁄pepper mix"))
    }

    @Test fun aWordAloneOnAWrappedLineIsNoHeading() {
        val r = TextRecipeParser.parse("Veg Pie\nIngredients\n2 cups peas\n1 cup milk\nDirections\n1. Combine the first two\ningredients.\n2. Cover with the top crust;\ncrimp the edges to seal.\n3. Bake for 40 minutes.", ImportMethod.TEXT).recipe
        assertEquals(listOf("Combine the first two ingredients.", "Cover with the top crust; crimp the edges to seal.", "Bake for 40 minutes."), r.directions.map { it.text })
        assertEquals(2, r.ingredients.size)
    }
}
