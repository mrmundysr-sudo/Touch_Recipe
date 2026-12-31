package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.kitchen.*
import com.mundymorning.touchrecipe.core.model.*
import java.time.LocalDate
import java.time.LocalDateTime
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class KitchenNotesTest {
    private val evening = LocalDateTime.of(2026, 12, 18, 16, 0)
    private val roast = Recipe(id = "roast", title = "Sunday Pot Roast", photo = "a.jpg", prepMinutes = 20, cookMinutes = 180, directions = listOf(Direction(text = "Brown"), Direction(text = "Braise")))
    private val cookies = Recipe(id = "cookies", title = "Molasses Cookies", photo = "b.jpg", family = FamilyStory(from = "Grandma Rose", occasion = "Every Christmas Eve"))

    @Test fun holidaysFallOnTheRightDays() {
        // published dates
        assertEquals(LocalDate.of(2027, 3, 28), Holiday.easter(2027)); assertEquals(LocalDate.of(2028, 4, 16), Holiday.easter(2028)); assertEquals(LocalDate.of(2038, 4, 25), Holiday.easter(2038))
        assertEquals(LocalDate.of(2026, 9, 12), Holiday.ROSH_HASHANAH.on(2026)); assertEquals(LocalDate.of(2027, 10, 2), Holiday.ROSH_HASHANAH.on(2027))
        assertEquals("the first evening", LocalDate.of(2026, 12, 4), Holiday.HANUKKAH.on(2026)); assertEquals(LocalDate.of(2027, 12, 24), Holiday.HANUKKAH.on(2027))
        assertEquals("the first evening", LocalDate.of(2026, 4, 1), Holiday.PASSOVER.on(2026)); assertEquals(LocalDate.of(2027, 4, 21), Holiday.PASSOVER.on(2027))
        assertEquals(LocalDate.of(2026, 11, 26), Holiday.THANKSGIVING.on(2026)); assertEquals(LocalDate.of(2026, 10, 12), Holiday.THANKSGIVING.on(2026, "CA"))
        assertEquals(LocalDate.of(2027, 5, 9), Holiday.MOTHER.on(2027)); assertEquals(LocalDate.of(2027, 3, 7), Holiday.MOTHER.on(2027, "GB")); assertEquals(LocalDate.of(2027, 6, 20), Holiday.FATHER.on(2027))
        assertTrue(Holiday.EID.on(2027)!! in LocalDate.of(2027, 3, 8)..LocalDate.of(2027, 3, 11))
    }

    private fun shared(name: String) = Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream(name)!!.readBytes().decodeToString()).jsonObject
    private fun JsonObject.word(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull

    /** tests/fixtures/holidays.json was made with other people's calendar code (pyluach, hijridate, dateutil), so it checks both apps from outside. */
    @Test fun holidaysFallOnTheDaysCalendarsSay() {
        var n = 0
        for ((year, row) in shared("holidays.json")) for ((what, day) in row.jsonObject) {
            val name = what.substringBefore(" in "); val mine = Holiday.valueOf(name).on(year.toInt(), what.substringAfter(" in ", "US")); val theirs = LocalDate.parse(day.jsonPrimitive.content); n++
            if (name == "EID") assertTrue("$year: $mine, not $theirs; tables differ by a day at most", kotlin.math.abs(mine!!.toEpochDay() - theirs.toEpochDay()) <= 1) else assertEquals("$what $year", theirs, mine)
        }
        assertTrue(n > 300)
    }

    /** tests/fixtures/counter.json is read by both apps, so a family with two kinds of phones is told the same. */
    @Test fun theSlipSaysWhatTheSlipOnAnIPhoneSays() {
        val file = shared("counter.json"); val json = Json { ignoreUnknownKeys = true }; val all = file.getValue("recipes").jsonArray.map { json.decodeFromJsonElement(Recipe.serializer(), it) }.associateBy { it.id }
        val cases = file.getValue("cases").jsonArray.map { it.jsonObject }
        for (c in cases) {
            fun day(k: String) = c.word(k)?.let { LocalDate.parse(it) }
            val hide = c["hide"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            val n = Counter.choose(CounterFacts(LocalDateTime.parse(c.word("now")), c.getValue("use").jsonArray.map { all.getValue(it.jsonPrimitive.content) }, c["meals"]?.jsonArray?.map { json.decodeFromJsonElement(MealEntry.serializer(), it) }.orEmpty(),
                c.word("copied")?.toLong(), c.word("cooking"), c.word("step")?.toInt() ?: 0, c.word("writing")?.let { Recipe(id = "w", title = it) }, c.word("checking")?.let { Recipe(id = "c", title = it) }, c.word("unsaved")?.toInt() ?: 0, day("backedUp"), day("firstRecipe")) { it.kind.name in hide })
            val e = c.getValue("expect") as? JsonObject
            assertEquals("${c.word("now")} $e", e?.let { listOf("kind", "key", "lead", "title", "detail", "recipeId", "query").map { k -> it.word(k) } }, n?.let { listOf(it.kind.name, it.key, it.lead, it.title, it.detail, it.recipeId, it.query) })
        }
        assertTrue(cases.size >= 25)
    }

    @Test fun aRecipeBelongsToAHolidayByItsOwnWords() {
        assertTrue(Holiday.CHRISTMAS.isIn("Every Christmas Eve")); assertTrue(Holiday.CHRISTMAS.isIn("XMAS morning")); assertTrue(Holiday.EASTER.isIn("easter sunday"))
        assertFalse("a north-easterly is not Easter", Holiday.EASTER.isIn("northeastern")); assertFalse("eider is not Eid", Holiday.EID.isIn("Eider duck")); assertTrue(Holiday.EID.isIn("For Eid."))
        assertEquals(listOf(Holiday.CHRISTMAS), Holiday.soon(LocalDate.of(2026, 12, 18), 10).map { it.first })
        assertEquals("over the turn of the year", listOf(Holiday.NEW_YEAR), Holiday.soon(LocalDate.of(2026, 12, 28), 10).map { it.first })
    }

    @Test fun theSlipSaysTheOneThingThatMattersMost() {
        val all = listOf(roast, cookies)
        val dinner = MealEntry("2026-12-18", "roast", slot = "DINNER", id = "m")
        assertEquals("On the stove", Counter.choose(CounterFacts(evening, all, listOf(dinner), cookingId = "roast", cookingStep = 1))!!.lead)
        assertEquals("Step 2 of 2", Counter.choose(CounterFacts(evening, all, listOf(dinner), cookingId = "roast", cookingStep = 1))!!.detail)
        val tonight = Counter.choose(CounterFacts(evening, all, listOf(dinner)))!!
        assertEquals("Tonight", tonight.lead); assertEquals("Sunday Pot Roast", tonight.title); assertEquals("Takes 3 hr 20 min", tonight.detail); assertEquals("roast", tonight.recipeId)
        val holiday = Counter.choose(CounterFacts(evening, all))!!
        assertEquals("Christmas is in 7 days", holiday.lead); assertEquals("Molasses Cookies", holiday.title); assertEquals("Every Christmas Eve", holiday.detail)
        assertNull("a cooked dinner needs no reminder, and a slip put away stays away", Counter.choose(CounterFacts(evening, all, listOf(dinner.copy(cooked = true)), hidden = { it.kind == CounterNote.Kind.HOLIDAY })))
        assertNull(Counter.choose(CounterFacts(evening, listOf(roast))))
    }

    @Test fun mealsFollowTheDay() {
        val meals = listOf(MealEntry("2026-12-18", title = "Oatmeal", slot = "BREAKFAST"), MealEntry("2026-12-18", "roast", slot = "DINNER"), MealEntry("2026-12-18", title = "Peas", slot = "DINNER", position = 1), MealEntry("2026-12-19", "cookies", slot = "BREAKFAST"))
        fun at(h: Int) = Counter.choose(CounterFacts(LocalDateTime.of(2026, 12, 18, h, 5), listOf(roast), meals))
        assertEquals("For breakfast", at(7)!!.lead); assertEquals("Oatmeal", at(7)!!.title)
        assertEquals("no lunch is planned, so the next meal", "Tonight", at(12)!!.lead); assertEquals("With Peas, takes 3 hr 20 min", at(18)!!.detail)
    }

    @Test fun memoriesComeBackOnTheirDay() {
        val r = roast.copy(family = FamilyStory(memories = listOf(Memory("m1", "2024-12-18", "Snowed in, all twelve of us.\nWe sang."), Memory("m2", "2025-12-17", "x"), Memory("m3", "", "undated"), Memory("m4", "2026-12-18", "today"))))
        val n = Counter.choose(CounterFacts(evening, listOf(r)))!!
        assertEquals("2 years ago today", n.lead); assertEquals("Snowed in, all twelve of us.", n.detail)
    }

    @Test fun theBackupReminderIsRareAndHonest() {
        val dinner = MealEntry("2026-12-18", "roast", slot = "DINNER")
        fun note(unsaved: Int, last: LocalDate?, first: LocalDate) = Counter.choose(CounterFacts(evening, listOf(roast), listOf(dinner), unsaved = unsaved, backedUp = last, firstRecipe = first))!!.kind
        val long = LocalDate.of(2026, 9, 1)
        assertEquals(CounterNote.Kind.BACKUP, note(9, null, long)); assertEquals("a new kitchen is left in peace", CounterNote.Kind.MEAL, note(9, null, LocalDate.of(2026, 12, 18)))
        assertEquals(CounterNote.Kind.MEAL, note(9, LocalDate.of(2026, 12, 10), long)); assertEquals(CounterNote.Kind.BACKUP, note(9, LocalDate.of(2026, 12, 1), long))
        assertEquals(CounterNote.Kind.MEAL, note(3, LocalDate.of(2026, 12, 1), long)); assertEquals("a few changes matter after two months", CounterNote.Kind.BACKUP, note(3, LocalDate.of(2026, 10, 1), long))
        assertEquals(CounterNote.Kind.MEAL, note(0, LocalDate.of(2020, 1, 1), long))
    }

    @Test fun theFrontCardChangesEveryDay() {
        val d = LocalDate.of(2026, 12, 18); val all = listOf(roast.copy(favorite = true), cookies, Recipe(id = "plain", title = "No picture"))
        assertEquals("what is planned tonight", "roast", Counter.dishOfTheDay(d, all, listOf(MealEntry("2026-12-18", "roast")))!!.id)
        assertEquals(setOf("roast", "cookies"), (0L..3L).map { Counter.dishOfTheDay(d.plusDays(it), all, emptyList())!!.id }.toSet())
        assertNull(Counter.dishOfTheDay(d, listOf(all[2]), emptyList()))
    }

    @Test fun aCaptionThatIsTooLongEndsWhereItStillSoundsFinished() {
        fun short(s: String) = com.mundymorning.touchrecipe.ui.screens.shortened(s.split(" ")).toList()
        assertEquals(listOf("Easter at the long", "Easter"), short("Easter at the long table"))
        assertEquals(listOf("Rose’s"), short("Rose’s kitchen"))
        assertEquals("never nothing, even when only small words are left", listOf("The"), short("The one"))
    }

    /** tests/fixtures/stills.json is read by both apps (the iPhone app in tests/family.test.mjs), so a shared recipe keeps its picture. */
    @Test fun aRecipeWithoutAPhotographShowsAPaintingThatFitsIt() {
        val examples = Json.parseToJsonElement(javaClass.classLoader!!.getResourceAsStream("stills.json")!!.readBytes().toString(Charsets.UTF_8)).jsonArray.map { it.jsonObject }
        fun JsonObject.word(k: String) = getValue(k).jsonPrimitive.content
        val wrong = examples.map { e -> Triple(e.word("title"), e.word("piece"), StillLife.of(e.word("title"), e.getValue("categories").jsonArray.map { it.jsonPrimitive.content }, e.word("id")).piece) }.filter { it.second != it.third }
        assertEquals("title, expected, chosen", emptyList<Any>(), wrong); assertTrue(examples.size > 25)
    }
}
