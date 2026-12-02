package com.mundymorning.touchrecipe.core

import com.mundymorning.touchrecipe.core.speech.*
import org.junit.Assert.*
import org.junit.Test

class CookAudioTest {
    private class FakeOut : SpeechOut {
        override var listener: SpeechOut.Listener? = null
        val spoken = ArrayList<Triple<String, Int, String>>(); var stops = 0
        override fun speak(text: String, id: Int, voiceId: String) { spoken.add(Triple(text, id, voiceId)) }
        override fun stop() { stops++ }
        override fun voices() = listOf(VoiceInfo("v1", "Voice one", "English", "enhanced"))
        override fun shutdown() {}
        val lastId get() = spoken.last().second
    }
    private class FakeIn : SpeechIn {
        override var listener: SpeechIn.Listener? = null; override val onDevice = true
        var starts = 0; var restarts = 0; var stops = 0
        override fun start(): Boolean { starts++; return true }
        override fun restart() { restarts++ }
        override fun stop() { stops++ }
        override fun shutdown() {}
    }
    private class Prefs : AudioPrefs { override var ttsVoice = ""; override var voiceEnabled = false; override var voiceIntroSeen = false }

    private class Rig(var step: String = "Bake at 350°F for 15-20 min, then rest 5 minutes.") {
        var t = 1_000L; val out = FakeOut(); val inn = FakeIn(); val prefs = Prefs(); val moves = ArrayList<String>()
        val audio = CookAudio(prefs, { step }, { moves.add("next"); "moved" }, { moves.add("previous"); "moved" }, { out }, { true }, { inn }, { t })
        fun say(text: String, session: Int = 1) = inn.listener!!.onTranscript(text, session, false)
    }

    @Test fun readsTheCleanedTextAndHighlightsTheShownWord() {
        val r = Rig(); r.audio.playPause()
        assertEquals("Bake at 350 degrees Fahrenheit for 15 to 20 minutes, then rest 5 minutes.", r.out.spoken.single().first)
        r.out.listener!!.onState(r.out.lastId, "speaking"); assertEquals("speaking", r.audio.state.speech)
        val i = r.out.spoken.single().first.indexOf("Fahrenheit")
        r.out.listener!!.onRange(r.out.lastId, i, 10)
        val range = r.audio.state.range!!
        assertEquals("350°F", r.step.substring(range.start, range.start + range.length))
        r.out.listener!!.onState(r.out.lastId, "idle"); assertEquals("idle", r.audio.state.speech); assertNull(r.audio.state.range)
    }

    @Test fun pauseResumesFromTheWordItWasOn() {
        val r = Rig("Soften the onions for five minutes, then set them aside.")
        r.audio.playPause(); val id = r.out.lastId; r.out.listener!!.onState(id, "speaking")
        r.out.listener!!.onRange(id, r.step.indexOf("five"), 4)
        r.audio.playPause(); assertEquals("paused", r.audio.state.speech)
        r.out.listener!!.onState(id, "idle")   // the stopped utterance reports back: ignored
        assertEquals("paused", r.audio.state.speech)
        r.audio.playPause()
        assertEquals("five minutes, then set them aside.", r.out.spoken.last().first)
        val id2 = r.out.lastId; assertNotEquals(id, id2)
        r.out.listener!!.onRange(id2, 0, 4)
        val rg = r.audio.state.range!!; assertEquals("five", r.step.substring(rg.start, rg.start + rg.length))
    }

    @Test fun movingToAnotherStepReadsItOnlyWhileReadingIsOn() {
        val r = Rig("One."); r.audio.stepChanged(); assertTrue(r.out.spoken.isEmpty())
        r.audio.playPause(); r.step = "Two."; r.audio.stepChanged(); assertEquals("Two.", r.out.spoken.last().first)
        r.audio.stop(); r.step = "Three."; r.audio.stepChanged(); assertEquals("Two.", r.out.spoken.last().first)
    }

    @Test fun theChosenVoiceIsUsedAndRemembered() {
        val r = Rig("Hello there friend."); r.audio.chooseVoice("v1"); r.audio.playPause()
        assertEquals("v1", r.out.spoken.last().third); assertEquals("v1", r.prefs.ttsVoice)
        assertEquals(1, r.audio.voices().size)
    }

    @Test fun wakeWordCommandsMoveStepsOnceAndNeedTheWakeWord() {
        val r = Rig(); assertTrue(r.audio.startVoice()); assertTrue(r.prefs.voiceEnabled)
        r.say("next step"); assertTrue(r.moves.isEmpty())
        r.say("recipe"); assertEquals("armed", r.audio.state.statusKind)
        r.say("recipe next step"); assertEquals(listOf("next"), r.moves)
        r.say("recipe next step"); assertEquals(listOf("next"), r.moves)
        assertTrue(r.audio.state.status!!.contains("Next step")); assertEquals(1, r.audio.state.commands)
        assertEquals(1, r.inn.restarts)   // a fresh request after a command
    }

    @Test fun anArmedWakeWordIsCompletedInTheNextRequestAndAnotherCommandCannotRunTooSoon() {
        val r = Rig(); r.audio.startVoice()
        r.say("recipe", 1); r.say("next step", 2); assertEquals(listOf("next"), r.moves)
        r.say("recipe previous step", 3); assertEquals("a second command inside one second is ignored", listOf("next"), r.moves)
        r.t += 2000; r.say("recipe previous step", 4); assertEquals(listOf("next", "previous"), r.moves)
    }

    @Test fun theStopAndRepeatCommands() {
        val r = Rig("Stir the soup slowly now."); r.audio.startVoice(); r.audio.playPause()
        r.say("recipe stop"); assertFalse(r.audio.state.reading); assertEquals("idle", r.audio.state.speech)
        r.t += 2000; r.say("recipe repeat that", 2); assertTrue(r.audio.state.reading); assertEquals(2, r.out.spoken.size)
    }

    @Test fun thePhonesOwnVoiceIsNotTakenForTheCommand() {
        val r = Rig("Go to the next step now."); r.audio.startVoice(); r.audio.playPause(); r.out.listener!!.onState(r.out.lastId, "speaking")
        r.say("go to the next step now"); assertTrue(r.moves.isEmpty()); assertTrue(r.audio.state.echoRemoved > 0)
        r.say("go to the next step now recipe stop", 2); assertEquals("idle", r.audio.state.speech)
    }

    @Test fun recognitionIsRestartedEveryTenSecondsOfQuietAndNeverWhileRecipeIsWaiting() {
        val r = Rig(); r.audio.startVoice(); r.t += 5_000; r.audio.tick(); assertEquals(0, r.inn.restarts)
        r.t += 6_000; r.audio.tick(); assertEquals(1, r.inn.restarts)
        r.audio.disableVoice(); assertFalse(r.prefs.voiceEnabled); assertEquals(1, r.inn.stops)
        val q = Rig(); q.audio.startVoice(); q.t += 4_000; q.say("recipe", 2); q.t += 6_500; q.audio.tick(); assertEquals("a waiting wake word is never restarted away", 0, q.inn.restarts)
    }

    @Test fun aStalledMicrophoneIsRestartedAndAGiveUpTurnsVoiceControlOff() {
        val r = Rig(); r.audio.startVoice(); r.inn.listener!!.onLevel(1f); r.t += 4_000; r.audio.tick(); assertEquals(1, r.inn.restarts)
        r.inn.listener!!.onListening(false, "error", "boom"); assertFalse(r.audio.state.voiceOn); assertEquals("boom", r.audio.state.message); assertFalse(r.prefs.voiceEnabled)
    }

    @Test fun backgroundingReleasesTheMicrophoneAndComingBackResumes() {
        val r = Rig(); r.audio.startVoice(); r.audio.background(); assertEquals(1, r.inn.stops); assertFalse(r.audio.state.listening)
        r.audio.foreground(); assertEquals(2, r.inn.starts); assertTrue(r.audio.state.listening)
    }

    @Test fun voiceIsOffUntilTurnedOnAndOnlyResumesWithPermission() {
        val r = Rig(); r.audio.resumeIfEnabled(true); assertEquals(0, r.inn.starts)
        r.prefs.voiceEnabled = true; r.audio.resumeIfEnabled(false); assertFalse(r.prefs.voiceEnabled)
        r.prefs.voiceEnabled = true; r.audio.resumeIfEnabled(true); assertEquals(1, r.inn.starts); assertTrue(r.audio.state.voiceOn)
    }
}
