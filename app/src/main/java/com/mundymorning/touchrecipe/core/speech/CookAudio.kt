package com.mundymorning.touchrecipe.core.speech

/** One voice the phone can read with. [quality] is "standard" | "enhanced" | "premium". */
data class VoiceInfo(val id: String, val name: String, val language: String, val quality: String)

/** Text-to-speech (on the phone). Events come back on the main thread and carry the id given to [speak]. */
interface SpeechOut {
    interface Listener { fun onState(id: Int, state: String) /* "speaking" | "idle" | "error" */; fun onRange(id: Int, start: Int, length: Int) }
    var listener: Listener?
    fun speak(text: String, id: Int, voiceId: String)
    fun stop()
    fun voices(): List<VoiceInfo>
    fun shutdown()
}

/** Speech recognition. Listens in consecutive requests (Android ends a request after each pause); each request is a new `session`. */
interface SpeechIn {
    interface Listener {
        fun onListening(listening: Boolean, reason: String?, message: String?)   // reason: "error" when it gave up
        fun onTranscript(text: String, session: Int, final: Boolean)
        fun onLevel(level: Float)
        fun onNote(message: String, benign: Boolean)
    }
    var listener: Listener?
    val onDevice: Boolean
    fun start(): Boolean
    /** A fresh recognition request right now. */
    fun restart()
    fun stop()
    fun shutdown()
}

interface AudioPrefs { var ttsVoice: String; var voiceEnabled: Boolean; var voiceIntroSeen: Boolean }

data class AudioState(
    val reading: Boolean = false, val speech: String = "idle", val range: Spoken.Range? = null, val rangeSupported: Boolean = false,
    val voiceOn: Boolean = false, val listening: Boolean = false, val onDevice: Boolean? = null, val message: String? = null,
    val heard: String = "", val status: String? = null, val statusKind: String = "idle", val note: String? = null,
    val words: Int = 0, val restarts: Int = 0, val commands: Int = 0, val echoRemoved: Int = 0, val headphones: Boolean = false,
)

/**
 * Cook Mode read-aloud + optional voice control (no Android classes, so it is unit tested with fakes). Nothing starts until the person taps
 * Play or the microphone; the microphone is only on while Cook Mode is open, the app is in front and the switch is on.
 * [actions]: next()/previous() return "moved" (the screen reads the new step through stepChanged), "same" or "finish".
 */
class CookAudio(
    private val prefs: AudioPrefs, private val stepText: () -> String, private val next: () -> String, private val previous: () -> String,
    private val makeOut: () -> SpeechOut, private val inAvailable: () -> Boolean, private val makeIn: () -> SpeechIn, private val now: () -> Long = System::currentTimeMillis,
    private val headphones: () -> Boolean = { false },
) {
    var onChange: () -> Unit = {}
    var state = AudioState(); private set
    private var out: SpeechOut? = null
    private var inn: SpeechIn? = null
    private val parser = VoiceCommands.Parser()
    private var spoken: Spoken? = null
    private var token = 0
    private var baseOffset = 0
    private var spokenStart = 0
    private var resumeFrom = 0
    private var alive = true
    private var session = -1
    private var lastCmdAt = 0L; private var lastLevelAt = 0L; private var stallTries = 0; private var restarting = false
    private var lastResetAt = 0L; private var lastSpeechAt = 0L; private var lastText = ""; private var speechEndedAt = 0L
    private var statusUntil = 0L; private var wantResume = false

    companion object {
        const val COOLDOWN_MS = 1000L; const val MAX_WORDS = 40; const val STALL_MS = 3500L; const val QUIET_MS = 1000L; const val PERIODIC_MS = 10_000L
        const val SAMPLE = "Soften the onions for five minutes, then set them aside to cool."
        const val VOICE_INTRO = "Voice control lets you say ‘Recipe’ to give cooking commands such as ‘next step’ or ‘repeat that.’ Touch Recipe listens only while Cook Mode is open and voice control is enabled. You can turn it off at any time."
        const val NETWORK_NOTE = "If on-device recognition is not available on this phone, Android may send what you say to Google’s speech service to be recognised; the screen shows when that is happening."
    }

    private fun set(f: (AudioState) -> AudioState) { if (!alive) return; state = f(state); onChange() }
    private fun speaker(): SpeechOut = out ?: makeOut().also { o ->
        o.listener = object : SpeechOut.Listener {
            override fun onState(id: Int, state: String) = outState(id, state)
            override fun onRange(id: Int, start: Int, length: Int) = outRange(id, start, length)
        }
        out = o
    }

    // ------------------------------------------------------------------------------------------------ read aloud
    private fun outState(id: Int, st: String) {
        if (!alive || id != token) return
        when (st) {
            "speaking" -> set { it.copy(speech = "speaking") }
            "error" -> set { it.copy(speech = "idle", range = null, reading = false, message = "Reading aloud is not available on this phone right now. Check the phone’s text-to-speech settings.") }
            else -> { speechEndedAt = now(); set { it.copy(speech = "idle", range = null) } }
        }
    }
    private fun outRange(id: Int, start: Int, length: Int) {
        if (!alive || id != token) return
        spokenStart = start + baseOffset
        val r = spoken?.toOriginal(spokenStart, length) ?: Spoken.Range(spokenStart, length)
        set { it.copy(range = r, rangeSupported = true) }
    }
    private fun speakFrom(offset: Int) {
        val sp = spoken ?: return
        val text = sp.text.substring(offset.coerceIn(0, sp.text.length))
        if (text.isBlank()) { set { it.copy(speech = "idle", range = null) }; return }
        baseOffset = offset; spokenStart = offset; token++
        set { it.copy(speech = "speaking", message = null) }
        speaker().speak(text, token, prefs.ttsVoice)
    }
    private fun read() {
        set { it.copy(reading = true, range = null, rangeSupported = false, message = null) }
        spoken = Speakable.of(stepText())
        if (spoken!!.text.isBlank()) { set { it.copy(speech = "idle") }; return }
        speakFrom(0)
    }
    fun playPause() {
        when (state.speech) {
            "speaking" -> { resumeFrom = spokenStart; token++; out?.stop(); set { it.copy(speech = "paused") } }   // Android cannot pause speech: it stops, and resumes from the word it was on
            "paused" -> speakFrom(resumeFrom)
            else -> read()
        }
    }
    fun repeat() = read()
    /** Stop speaking, and stop reading steps on navigation until Play/Repeat or a voice command starts it again. */
    fun stop() { token++; out?.stop(); set { it.copy(reading = false, speech = "idle", range = null) } }
    /** The screen moved to another step: silence the old one, read the new one if reading is on. */
    fun stepChanged() { token++; out?.stop(); set { it.copy(speech = "idle", range = null) }; if (state.reading) read() }
    val highlightStep: Boolean get() = state.speech != "idle"
    fun voices(): List<VoiceInfo> = speaker().voices()
    fun preview(voiceId: String) { token++; set { it.copy(speech = "idle", range = null) }; speaker().speak(SAMPLE, -1, voiceId) }
    fun chooseVoice(id: String) { token++; out?.stop(); set { it.copy(speech = "idle", range = null) }; prefs.ttsVoice = id }
    fun dismissMessage() = set { it.copy(message = null) }

    // ------------------------------------------------------------------------------------------------ voice control
    val voiceSupported: Boolean get() = inAvailable()
    private fun engine(): SpeechIn? = inn ?: if (!inAvailable()) null else makeIn().also { e ->
        e.listener = object : SpeechIn.Listener {
            override fun onListening(listening: Boolean, reason: String?, message: String?) = inListening(listening, reason, message)
            override fun onTranscript(text: String, session: Int, final: Boolean) = inTranscript(text, session)
            override fun onLevel(level: Float) { lastLevelAt = now(); stallTries = 0 }
            override fun onNote(message: String, benign: Boolean) { if (!benign) set { it.copy(note = message) } }
        }
        inn = e
    }
    fun startVoice(quiet: Boolean = false): Boolean {
        val e = engine() ?: run { if (!quiet) set { it.copy(message = "Voice control is not available on this phone. You can still use every button on this screen.") }; return false }
        parser.reset(); session = -1
        set { it.copy(heard = "", note = null, message = null) }
        val ok = e.start()
        if (!ok) { prefs.voiceEnabled = false; if (!quiet) set { it.copy(voiceOn = false, listening = false, message = "Voice control could not start. Tap the microphone to try again.") }; return false }
        prefs.voiceEnabled = true
        lastLevelAt = 0; stallTries = 0; lastCmdAt = 0; lastResetAt = now(); lastSpeechAt = 0; lastText = ""
        set { it.copy(voiceOn = true, listening = true, onDevice = e.onDevice, headphones = headphones(), status = null, statusKind = "idle", words = 0, restarts = 0, commands = 0, echoRemoved = 0) }
        return true
    }
    fun disableVoice() {
        prefs.voiceEnabled = false; wantResume = false; inn?.stop()
        set { it.copy(voiceOn = false, listening = false, heard = "", status = null, statusKind = "idle", note = null) }
    }
    /** The app went to the background: release the microphone; [foreground] brings it back. */
    fun background() { if (state.voiceOn) { wantResume = true; inn?.stop(); set { it.copy(listening = false) } }; if (state.speech != "idle") stop() }
    fun foreground() { if (wantResume && state.voiceOn) { wantResume = false; parser.reset(); session = -1; if (inn?.start() == true) set { it.copy(listening = true) } else disableVoice() } }
    /** On entering Cook Mode: if the person left voice control on and the microphone is allowed, quietly turn it back on (never prompts). */
    fun resumeIfEnabled(micGranted: Boolean) { if (!prefs.voiceEnabled) return; if (micGranted && voiceSupported) startVoice(true) else prefs.voiceEnabled = false }

    private fun inListening(listening: Boolean, reason: String?, message: String?) {
        if (!alive) return
        if (listening) { set { it.copy(listening = true, message = null) }; return }
        if (reason == "error") { prefs.voiceEnabled = false; set { it.copy(voiceOn = false, listening = false, message = message ?: "Voice control stopped because speech recognition failed. Tap the microphone to try again.") } }
        else set { it.copy(listening = false) }
    }

    private fun setStatus(text: String?, kind: String, ms: Long = 0) { statusUntil = if (ms > 0) now() + ms else 0; set { it.copy(status = text, statusKind = kind) } }

    private fun inTranscript(raw: String, sess: Int) {
        if (!alive || !state.voiceOn) return
        if (sess != session) { session = sess; parser.newSession() }
        var words = raw.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val sp = spoken
        if (sp != null && (state.speech != "idle" || now() - speechEndedAt < 2500)) {
            // while the phone is reading, its own voice reaches the microphone: runs of the words it is saying are not the person
            val (kept, removed) = Speakable.stripEcho(words, sp.text)
            if (removed > 0) { words = kept; set { it.copy(echoRemoved = it.echoRemoved + removed) } }
        }
        val text = words.joinToString(" ")
        if (text != lastText) { lastText = text; lastSpeechAt = now() }
        set { it.copy(heard = if (words.isNotEmpty()) words.takeLast(9).joinToString(" ") else if (raw.isNotBlank()) "(the phone’s own voice)" else "") }
        val r = parser.feed(text, now())
        set { it.copy(words = parser.size) }
        when (r.event) {
            "command" -> {
                if (now() - lastCmdAt < COOLDOWN_MS) setStatus("Ignored a repeat command", "warn", 1500)   // one spoken command can never run twice in a row
                else { lastCmdAt = now(); set { it.copy(commands = it.commands + 1) }; setStatus("✓ ${VoiceCommands.commandLabel(r.command!!)}", "ok", 2500); command(r.command); recycle("command") }
            }
            "armed" -> setStatus("Heard “Recipe” — say a command…", "armed")
            "rejected" -> setStatus("Didn’t understand “${r.heard}” — try “Recipe, next step”", "warn", 3500)
            else -> if (parser.size > MAX_WORDS) recycle("long")   // a long transcript is restarted (never while "Recipe" is waiting for its command)
        }
    }

    private fun command(cmd: String) {
        if (cmd == "stop") return stop()
        if (cmd == "repeat") return read()
        set { it.copy(reading = true) }   // a voice command always reads the step it lands on
        val r = if (cmd == "next") next() else previous()
        if (r == "same") read()
    }

    /** Starts a new recognition request (empty transcript). Never while a wake word is waiting for its command, unless forced. */
    private fun recycle(why: String, force: Boolean = false) {
        if (restarting || !alive || !state.voiceOn || !state.listening) return
        if (parser.armed && !force) return
        restarting = true
        try {
            inn?.restart(); lastResetAt = now(); lastText = ""
            set { it.copy(restarts = it.restarts + 1, words = 0) }
            if (why == "stalled") { set { it.copy(note = "Microphone stalled; recognition was restarted.") }; lastLevelAt = if (stallTries < 3) now() else 0; stallTries++ }
        } finally { restarting = false }
    }

    /** Call about twice a second while Cook Mode is open: expires an unanswered "Recipe", clears old feedback, restarts recognition when it stalls or every 10 s of quiet. */
    fun tick() {
        if (!alive) return
        val t = now()
        if (statusUntil in 1..t) { statusUntil = 0; set { it.copy(status = if (parser.armed) "Heard “Recipe” — say a command…" else null, statusKind = if (parser.armed) "armed" else "idle") } }
        if (!state.voiceOn) return
        if (parser.tick(t)) setStatus("“Recipe” timed out — say it again", "warn", 3000)
        if (state.listening && lastLevelAt != 0L && t - lastLevelAt > STALL_MS) { lastLevelAt = t; recycle("stalled", true); return }
        if (state.listening && !parser.armed && !restarting) {
            val since = t - lastResetAt
            if (since >= PERIODIC_MS && (t - lastSpeechAt >= QUIET_MS || since >= 2 * PERIODIC_MS)) recycle("periodic")
        }
    }

    /** Leaving Cook Mode: silence everything and release the microphone. */
    fun destroy() {
        if (!alive) return
        alive = false
        runCatching { out?.stop(); out?.shutdown() }; runCatching { inn?.stop(); inn?.shutdown() }
    }
}
