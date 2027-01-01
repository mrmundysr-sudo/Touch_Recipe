package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.importer.Durations
import com.mundymorning.touchrecipe.core.importer.Facts
import com.mundymorning.touchrecipe.core.importer.TextRecipeParser
import com.mundymorning.touchrecipe.core.importer.WebAddress
import com.mundymorning.touchrecipe.core.markup.Markup
import com.mundymorning.touchrecipe.core.markup.MarkupDocs
import com.mundymorning.touchrecipe.core.model.ImportMethod
import com.mundymorning.touchrecipe.core.rescue.Rescue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** What the app reads out of words, and what a pasted text is colored like at the start. The same examples as on the iPhone: tests/reading.test.mjs, tests/fixtures/reading.json. */
class ReadingTest {
    private val shared = Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("reading.json")!!.use { it.readBytes().decodeToString() }).jsonObject
    private fun rows(key: String) = shared.getValue(key).jsonArray.map { it.jsonArray }.also { check(it.isNotEmpty()) }
    private fun recipes(key: String) = shared.getValue(key).jsonArray.map { it.jsonObject }.also { check(it.isNotEmpty()) }
    private val JsonElement?.text get() = (this as? JsonPrimitive)?.contentOrNull
    private val JsonElement?.number get() = (this as? JsonPrimitive)?.intOrNull
    private fun texts(e: JsonElement?) = e!!.jsonArray.map { it.jsonPrimitive.content }
    /** Every example that is read otherwise, all of them at once. */
    private fun same(wrong: List<Triple<Any?, Any?, Any?>>) = assertEquals(emptyList<Any>(), wrong.filter { it.second != it.third }.map { "${it.first}: ${it.second}, not ${it.third}" })

    @Test fun timesAreReadTheWayPeopleWriteThem() {
        same(rows("minutes").map { Triple(it[0].text, Durations.looseMinutes(it[0].text!!), it[1].number) })
        same(rows("timers").map { Triple(it[0].text, Durations.timerSeconds(it[0].text!!), it[1].number) })
    }

    @Test fun helpingsAreACountOfPeopleOrPiecesNeverASizeOrAVolume() = same(rows("servings").map { Triple(it[0].text, Facts.servingsIn(it[0].text), it[1].number) })

    @Test fun aLineIsAFactOnlyWhenItHoldsNothingElse() {
        same(rows("facts").map { Triple(it[0].text, Facts.factsIn(it[0].text!!)?.associate { f -> f.key to f.value }, (it[1] as? JsonObject)?.mapValues { e -> e.value.number }) })
        same(rows("across").map { Triple("${it[0].text} / ${it[1].text}", Facts.factAcross(it[0].text!!, it[1].text), it[2].text) })
    }

    @Test fun webAddressesLoseWhatTheSentencePutAroundThem() = same(rows("addresses").map { (line, url, site) ->
        val r = TextRecipeParser.parse("Apple Cake\n${line.text}\nIngredients\n2 cups flour\n3 apples\n1 cup sugar\nDirections\nMix everything well and bake for 40 minutes.").recipe
        Triple(line.text, listOf(r.sourceUrl, r.sourceName), listOf(url.text, site.text))
    })

    @Test fun aWrappedStepJoinsTheOneAboveAndSmallLettersDoNotGlueStepsTogether() = same(rows("steps").map { Triple(it[0], Rescue.stepLines(texts(it[0]).joinToString("\n")), texts(it[1])) })

    @Test fun everyIngredientAndEveryStepArrivesEachInItsPlace() {
        for (x in recipes("recipes")) {
            val about = x["about"].text; val text = texts(x["lines"]).joinToString("\n"); val r = TextRecipeParser.parse(text).recipe
            assertEquals(about, listOf(x["title"].text) + listOf("prep", "cook", "total", "servings").map { x[it].number }, listOf(r.title, r.prepMinutes, r.cookMinutes, r.totalMinutes, r.servings))
            assertEquals(about, texts(x["ingredients"]), r.ingredients.map { (if (it.header) "#" else "") + it.text.trim() })
            assertEquals(about, texts(x["steps"]), r.directions.map { (if (it.header) "#" else "") + it.text.trim() })
            (x["timers"] as? JsonArray)?.let { t -> assertEquals(about, t.map { it.number }, r.directions.map { it.timerSeconds }) }
            (x["kept"] as? JsonArray)?.let { k -> val l = TextRecipeParser.recipeLines(text)!!; assertEquals(about, k.flatMap { r -> r.jsonArray.let { (a, b) -> a.number!!..b.number!! } }, (listOf(l.name) + l.rows).distinct().sorted()) }
        }
        for (x in recipes("picked")) {
            val r = TextRecipeParser.parse(texts(x["lines"]).joinToString("\n"), ImportMethod.OCR, picked = true).recipe
            assertEquals(x["about"].text, listOf(x["title"].text, texts(x["ingredients"]), texts(x["steps"])), listOf(r.title, r.ingredients.map { it.text.trim() }, r.directions.map { it.text.trim() }))
        }
    }

    private fun start(lines: List<String>) = MarkupDocs.fromText(lines.joinToString("\n"), letters = 40f)

    @Test fun theNameOfARecipeIsNeverWhatThePageWroteAboveIt() {
        val x = shared.getValue("names").jsonObject; val below = texts(x["below"])
        fun both(lines: List<String>) = listOf(
            TextRecipeParser.parse((lines + below).joinToString("\n")).recipe.title,
            TextRecipeParser.parse(Markup.linesToText(Markup.assembleLines(Markup.resolve(start(lines + below), emptyList(), 390f))), ImportMethod.OCR, picked = true).recipe.title,
        )
        val above = listOf(emptyList<String>()) + x["above"]!!.jsonArray.map { texts(it) }
        same(texts(x["names"]).flatMap { name -> above.map { Triple(it + name, both(it + name), listOf(name, name)) } } + texts(x["alone"]).map { Triple(it, both(listOf(it)), listOf(it, it)) })
    }

    @Test fun aPageThatComesAsOneEndlessLineOrAsThousandsOfTinyOnesNeitherHangsTheAppNorStopsIt() {
        var wrong: Throwable? = null
        val worker = Thread(null, {
            try {
                for (bit in texts(shared["endless"])) {
                    val long = bit.repeat(12000 / bit.length); val lines = listOf("Cake", "Prep Time: 10 min", "Ingredients", "1 cup $long", "2 eggs", "Directions", "1. Mix $long")
                    TextRecipeParser.parse(long); TextRecipeParser.parse(lines.joinToString("\n")); Rescue.stepLines(long); Durations.timerSeconds(long); Durations.toMinutes(long)
                    assertEquals(bit, "Cake", TextRecipeParser.parse(Markup.linesToText(Markup.assembleLines(Markup.resolve(start(lines), emptyList(), 390f))), ImportMethod.OCR, picked = true).recipe.title)
                }
            } catch (e: Throwable) { wrong = e }
        }, "worker", 1_040_000L)   // as little room as Android gives such a thread
        worker.start(); worker.join(240_000); wrong?.let { throw AssertionError("$it", it) }; assertEquals("it takes too long", false, worker.isAlive)
    }

    @Test fun aPastedTextStartsWithTheRecipeColoredAndWithEverythingWhenNothingLooksLikeOne() {
        for (x in recipes("starts")) {
            val above = texts(x["above"]); val times = x["times"].number!!; val lines = above + List(times) { x["talk"].text!! } + texts(x["below"]); val n = above.size
            val kept = start(lines).pages.flatMap { it.lines }.filter { it.bubbled }.map { it.of }.distinct().sorted(); val k = x["kept"] as? JsonArray
            assertEquals(x["about"].text, lines.indices.filter { if (k == null) it < n || it >= n + times else it in k[0].number!!..k[1].number!! }, kept)
        }
    }

    @Test fun aSharedLinkWithSignsJavaRefusesIsStillAnAddress() {
        assertEquals("https://example.com/cake?ad=a%7Cb&x=%7B1%7D", WebAddress.clean("https://example.com/cake?ad=a|b&x={1}")); assertEquals("https://example.com/a%20b?x=1%25", WebAddress.clean("https://example.com/a%20b?x=1%"))
        assertEquals("example.com", WebAddress.siteOf("https://www.Example.com:8080/cake?ad=a|b")); assertEquals("nothing but a word", null, WebAddress.siteOf("cake"))
    }
}
