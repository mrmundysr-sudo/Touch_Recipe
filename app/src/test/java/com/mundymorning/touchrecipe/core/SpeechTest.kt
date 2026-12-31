package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.speech.Speakable
import com.mundymorning.touchrecipe.core.speech.VoiceCommands
import com.mundymorning.touchrecipe.core.speech.VoiceCommands.Parser
import org.junit.Assert.*
import org.junit.Test

class SpeechTest {
    private fun say(t: String) = Speakable.of(t).text
    private fun found(t: String) = VoiceCommands.timeSpans(t).map { t.substring(it.start, it.end) }

    @Test fun fractionsAbbreviationsTemperaturesRangesAndSizesAreSpokenInFull() {
        assertEquals("Roll into 1 and a half-inch meatballs.", say("Roll into 1½-inch meatballs."))
        assertEquals("Add half a cup flour and a quarter teaspoon salt.", say("Add ½ cup flour and ¼ teaspoon salt."))
        assertEquals("Add half a cup flour, three quarters of a cup sugar.", say("Add 1/2 cup flour, 3/4 cup sugar."))
        assertEquals("Use 1 and a half cups of milk.", say("Use 1 1/2 cups of milk."))
        assertEquals("Stir in 2 tablespoons butter and 1 teaspoon salt.", say("Stir in 2 tbsp butter and 1 tsp salt."))
        assertEquals("Bake at 350 degrees Fahrenheit for 15 to 20 minutes.", say("Bake at 350°F for 15-20 min."))
        assertEquals("Heat to 180 degrees Celsius.", say("Heat to 180°C."))
        assertEquals("Pour into a 9 by 13 pan.", say("Pour into a 9 x 13 pan.")); assertEquals("A 9 by 13 pan", say("A 9x13 pan"))
        assertEquals("Add 250 grams flour and 1 pound butter, 2 pounds sugar.", say("Add 250g flour and 1 lb butter, 2 lbs sugar."))
        assertEquals("Salt and pepper, 5 percent cream, et cetera", say("Salt & pepper, 5% cream, etc."))
    }

    @Test fun plainTextIsLeftExactlyAsItIs() {
        for (t in listOf("Heat the oil in a large skillet over medium heat.", "Mix well, then chill for 2 hours.", "Cook 4 minutes at 380 degrees Fahrenheit.", "Take 2 of the 3 eggs.", "Serves 4-6 people.")) {
            val s = Speakable.of(t); assertEquals(t, s.text); assertFalse(s.changed); assertEquals(com.mundymorning.touchrecipe.core.speech.Spoken.Range(5, 3), s.toOriginal(5, 3))
        }
    }

    @Test fun theHighlightMapsBackToTheWordsThatAreShown() {
        val orig = "Roll 1½-inch balls, bake 15-20 min at 350°F until done."
        val s = Speakable.of(orig)
        fun shown(spokenWord: String, from: Int = 0): String { val r = s.toOriginal(s.text.indexOf(spokenWord, from), spokenWord.length); return orig.substring(r.start, r.start + r.length) }
        assertEquals("Roll", shown("Roll")); assertEquals("1½", shown("half")); assertEquals("350°F", shown("Fahrenheit"))
        assertEquals("until", shown("until")); assertEquals("done", shown("done")); assertEquals("balls", shown("balls"))
    }

    @Test fun hearingItselfDropsRunsOfTheDirectionButKeepsThePersonsWords() {
        val step = "Heat remaining olive oil in a large skillet over medium-high heat."
        val (kept, removed) = Speakable.stripEcho("olive oil in a large skillet recipe stop over medium high heat".split(" "), step)
        assertEquals(listOf("recipe", "stop"), kept); assertEquals(10, removed)
        assertEquals(0, Speakable.stripEcho("recipe next step".split(" "), step).second)
        assertEquals(0, Speakable.stripEcho("recipe the heat".split(" "), step).second)
        assertEquals(listOf("recipe", "next", "step"), Speakable.stripEcho("recipe next step".split(" "), "Go to the next step now.").first)
    }

    @Test fun timeAmountsAreFoundAndNothingElse() {
        assertEquals(listOf("5 minutes"), found("Soften for 5 minutes. Set aside."))
        assertEquals(listOf("15-20 minutes", "1 ½ hours"), found("Bake 15-20 minutes, then rest 1 ½ hours."))
        assertEquals(listOf("1 1/2 hrs", "half an hour", "a minute"), found("Simmer 1 1/2 hrs or half an hour; a minute more"))
        assertEquals(emptyList<String>(), found("Bake at 350° with 2 cups flour and a 9 x 13 pan"))
    }

    /** "5" at the end of one line and "minutes" at the beginning of the next is easily misread from across the kitchen. */
    @Test fun aNumberStaysOnOneLineWithItsMinutes() {
        fun shown(t: String) = VoiceCommands.together(t).also { assertEquals(t.length, it.length); assertEquals(t, it.replace('\u00A0', ' ')) }.replace('\u00A0', '_')
        assertEquals("Soften for 5_minutes. Set aside.", shown("Soften for 5 minutes. Set aside.")); assertEquals("Bake 15 to 20_minutes, then rest 1_½_hours.", shown("Bake 15 to 20 minutes, then rest 1 ½ hours."))
        assertEquals("Simmer 1_1/2_hrs or half_an_hour; a_minute more", shown("Simmer 1 1/2 hrs or half an hour; a minute more")); assertEquals("Bake at 350° in a 9 x 13 pan", shown("Bake at 350° in a 9 x 13 pan"))
    }

    @Test fun segmentsRebuildTheExactTextAndMarkTimesAndTheSpokenWord() {
        val t = "Soften for 5 minutes. Set aside."
        val seg = VoiceCommands.segments(t, com.mundymorning.touchrecipe.core.speech.Spoken.Range(t.indexOf("Set"), 3))
        assertEquals(t, seg.joinToString("") { it.text })
        assertEquals(listOf("5 minutes"), seg.filter { it.time }.map { it.text }); assertEquals(listOf("Set"), seg.filter { it.spoken }.map { it.text })
        assertEquals(t, VoiceCommands.segments(t, com.mundymorning.touchrecipe.core.speech.Spoken.Range(999, 4)).joinToString("") { it.text })
        assertTrue(VoiceCommands.segments("").isEmpty())
    }

    private fun run(vararg parts: String): List<String> { val p = Parser(); val out = ArrayList<String>(); var t = 0L; for (x in parts) { t += 300; p.feed(x, t).command?.let { out.add(it) } }; return out }

    @Test fun commandsWorkOnlyAfterTheWakeWordAsAGrowingTranscript() {
        assertEquals(listOf("next"), run("Recipe", "Recipe next", "Recipe next step"))
        assertEquals(listOf("previous"), run("recipe previous step")); assertEquals(listOf("repeat"), run("Recipe, repeat that!"))
        assertEquals(listOf("repeat"), run("Recipe repeat", "Recipe repeat the", "Recipe repeat the step")); assertEquals(listOf("stop"), run("Recipe stop"))
        assertEquals(listOf("next"), run("RECIPE... Next Step."))
        for (t in listOf("Recipes next step", "receipe next step", "recipie next step", "Resipe next step", "receipt next step")) assertEquals(t, listOf("next"), run(t))
        assertEquals(emptyList<String>(), run("next step", "stop", "repeat that", "previous step"))
        assertEquals(emptyList<String>(), run("this recipe is great", "this recipe is great and then stop"))
        assertEquals(emptyList<String>(), run("Recipe what time is it"))
        assertEquals(emptyList<String>(), run("rest of the step", "a reset next step", "precise next step"))
    }

    @Test fun aCommandIsReportedOnceAndTheNextOneStillWorks() {
        assertEquals(listOf("next", "stop"), run("Recipe next step", "Recipe next step and", "Recipe next step and Recipe stop"))
        assertEquals(listOf("next", "next"), run("Recipe next step", "Recipe next step Recipe next step"))
    }

    @Test fun wakeWordAndCommandAsTwoPhrasesAcrossARecognitionRestart() {
        val p = Parser(); assertEquals("armed", p.feed("Recipe", 100).event); assertNull(p.feed("Recipe", 200).event); assertEquals("next", p.feed("Recipe, next step", 3000).command)
        val q = Parser(); assertEquals("armed", q.feed("Recipe", 100).event); q.newSession(); assertTrue(q.armed); assertEquals("next", q.feed("next step", 2500).command)
        val t = Parser(); t.feed("recipe next", 0); t.newSession(); assertEquals("next", t.feed("step", 500).command)
        val u = Parser(); u.feed("next step", 0); u.newSession(); assertNull(u.feed("next step", 100).command)
        val v = Parser(); v.feed("Recipe next step", 0); v.newSession(); assertNull(v.feed("stop", 50).command)
    }

    @Test fun aRevisedPartialTranscriptDoesNotFireTwiceAndFeedbackIsShownOnce() {
        val p = Parser(); val seen = ArrayList<String>()
        for ((i, x) in listOf("recipes", "Recipe next", "Recipe, next step", "Recipe, next step.", "Recipe, next step. Thanks").withIndex()) p.feed(x, i * 200L).command?.let { seen.add(it) }
        assertEquals(listOf("next"), seen)
        val q = Parser(); assertEquals("rejected", q.feed("recipe wrong", 0).event); assertEquals("next", q.feed("recipe next step", 100).command)
        val r = Parser()
        assertNull(r.feed("hello there", 0).event); assertEquals("armed", r.feed("hello there Recipe", 10).event); assertNull(r.feed("hello there Recipe", 20).event)
        val c = r.feed("hello there Recipe next step", 30); assertEquals("command", c.event); assertEquals("recipe next step", c.heard)
        assertEquals("rejected", r.feed("hello there Recipe next step and Recipe dance", 40).event); assertNull(r.feed("hello there Recipe next step and Recipe dance now", 50).event)
    }

    @Test fun aWakeWordNeverFollowedByACommandExpires() {
        val p = Parser(1000); assertEquals("armed", p.feed("Recipe", 0).event); assertTrue(p.armed); assertTrue(p.tick(1500)); assertFalse(p.armed)
        assertEquals("stop", p.feed("Recipe Recipe stop", 2000).command)
        val q = Parser(1000); q.feed("Recipe", 0); q.newSession(); assertNull(q.feed("next step", 1500).command)
        val r = Parser(1000); r.feed("Recipe", 0); assertNull(r.feed("Recipe next step", 1500).command)
        val s = Parser(); s.feed("one two three four", 0); assertEquals(4, s.size)
    }
}
