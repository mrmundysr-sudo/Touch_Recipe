package com.mundymorning.touchrecipe.data

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.mundymorning.touchrecipe.core.speech.SpeechIn
import com.mundymorning.touchrecipe.core.speech.SpeechOut
import com.mundymorning.touchrecipe.core.speech.VoiceInfo
import java.util.Locale

/** Reads aloud with the phone's own text-to-speech engine. Started only when the person first asks for it. */
class AndroidSpeechOut(context: Context) : SpeechOut {
    private val main = Handler(Looper.getMainLooper())
    override var listener: SpeechOut.Listener? = null
    private var ready = false
    private var failed = false
    private var pending: (() -> Unit)? = null
    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        main.post {
            if (status == TextToSpeech.SUCCESS) { ready = true; pending?.invoke() } else { failed = true; pending?.let { _ -> failPending() } }
            pending = null
        }
    }
    private var pendingId = 0

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { id(utteranceId)?.let { main.post { listener?.onState(it, "speaking") } } }
            override fun onDone(utteranceId: String?) { id(utteranceId)?.let { main.post { listener?.onState(it, "idle") } } }
            @Deprecated("Deprecated in Java") override fun onError(utteranceId: String?) { id(utteranceId)?.let { main.post { listener?.onState(it, "error") } } }
            override fun onStop(utteranceId: String?, interrupted: Boolean) { id(utteranceId)?.let { main.post { listener?.onState(it, "idle") } } }
            override fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) { id(utteranceId)?.let { main.post { listener?.onRange(it, start, maxOf(1, end - start)) } } }
        })
    }
    private fun id(s: String?) = s?.toIntOrNull()
    private fun failPending() { listener?.onState(pendingId, "error") }

    private fun voiceById(id: String): Voice? = if (id.isBlank()) null else runCatching { tts.voices?.firstOrNull { it.name == id } }.getOrNull()

    override fun speak(text: String, id: Int, voiceId: String) {
        val go = {
            val v = voiceById(voiceId) ?: bestVoice()
            if (v != null) runCatching { tts.voice = v }
            val r = tts.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle.EMPTY, id.toString())
            if (r != TextToSpeech.SUCCESS) listener?.onState(id, "error")
        }
        when { failed -> listener?.onState(id, "error"); ready -> go(); else -> { pendingId = id; pending = go } }
    }

    override fun stop() { pending = null; if (ready) runCatching { tts.stop() } }

    /** On-device voices in the phone's language, best first. Voices that need the network are left out: nothing is sent off the phone. */
    private fun usable(): List<Voice> {
        val lang = Locale.getDefault().language
        return runCatching { tts.voices.orEmpty() }.getOrDefault(emptySet())
            .filter { !it.isNetworkConnectionRequired && it.locale.language == lang && !it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) }
            .sortedWith(compareByDescending<Voice> { it.quality }.thenBy { it.name })
    }
    private fun bestVoice(): Voice? = usable().firstOrNull() ?: runCatching { tts.defaultVoice }.getOrNull()

    override fun voices(): List<VoiceInfo> = usable().map {
        VoiceInfo(it.name, prettyName(it), it.locale.getDisplayName(Locale.getDefault()), when { it.quality >= Voice.QUALITY_VERY_HIGH -> "premium"; it.quality >= Voice.QUALITY_HIGH -> "enhanced"; else -> "standard" })
    }
    private fun prettyName(v: Voice): String = v.name.replace('_', ' ').replace('-', ' ').split(' ').joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

    override fun shutdown() { runCatching { tts.stop(); tts.shutdown() } }
}

/**
 * Listens with Android's speech recognizer (on-device when this phone offers it). Android ends each request after a pause, so this starts the next
 * one straight away; every request is a new `session`, which the command reader knows how to carry an armed "Recipe" across.
 */
class AndroidSpeechIn(private val context: Context) : SpeechIn {
    private val main = Handler(Looper.getMainLooper())
    override var listener: SpeechIn.Listener? = null
    private var rec: SpeechRecognizer? = null
    private var running = false
    private var session = 0
    private var failures = 0
    override var onDevice: Boolean = false; private set
    private val restartRunnable = Runnable { if (running) begin() }

    companion object {
        fun available(context: Context) = SpeechRecognizer.isRecognitionAvailable(context)
        fun hasHeadphones(context: Context): Boolean = runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_USB_HEADSET) }
        }.getOrDefault(false)
    }

    private fun create(): SpeechRecognizer {
        if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) { onDevice = true; return SpeechRecognizer.createOnDeviceSpeechRecognizer(context) }
        onDevice = false
        return SpeechRecognizer.createSpeechRecognizer(context)
    }

    private val rl = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) { failures = 0 }
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) { listener?.onLevel(rmsdB) }
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onPartialResults(partialResults: Bundle?) { text(partialResults)?.let { failures = 0; listener?.onTranscript(it, session, false) } }
        override fun onResults(results: Bundle?) { text(results)?.let { listener?.onTranscript(it, session, true) }; schedule(120) }
        override fun onEvent(eventType: Int, params: Bundle?) {}
        override fun onError(error: Int) {
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> schedule(120)   // nothing was said: normal
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> { listener?.onNote("Recognizer busy; retrying", true); schedule(700) }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> giveUp("Voice control needs the microphone permission. You can allow it in the phone’s Settings > Apps > Touch Recipe.")
                else -> {
                    failures++
                    listener?.onNote("Recognizer error $error", failures < 3)
                    if (failures >= 4) giveUp(if (error == SpeechRecognizer.ERROR_NETWORK || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || error == SpeechRecognizer.ERROR_SERVER)
                        "Voice control stopped because this phone’s speech recognition needs an internet connection that is not available. The buttons on this screen keep working."
                    else "Voice control stopped because speech recognition failed. Tap the microphone to try again.")
                    else { recreate(); schedule(400L * failures) }
                }
            }
        }
        private fun text(b: Bundle?): String? = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }
    }

    private fun giveUp(message: String) { running = false; main.removeCallbacks(restartRunnable); destroyRecognizer(); listener?.onListening(false, "error", message) }
    private fun schedule(ms: Long) { main.removeCallbacks(restartRunnable); if (running) main.postDelayed(restartRunnable, ms) }
    private fun destroyRecognizer() { runCatching { rec?.cancel(); rec?.destroy() }; rec = null }
    private fun recreate() { destroyRecognizer() }

    private fun begin() {
        if (!running) return
        val r = rec ?: runCatching { create().also { it.setRecognitionListener(rl); rec = it } }.getOrNull() ?: return giveUp("Voice control is not available on this phone.")
        session++
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        runCatching { r.startListening(i) }.onFailure { failures++; if (failures >= 4) giveUp("Voice control could not start.") else { recreate(); schedule(500) } }
    }

    override fun start(): Boolean {
        if (!available(context)) return false
        running = true; failures = 0
        main.post { listener?.onListening(true, null, null) }
        begin(); return true
    }
    override fun restart() { if (!running) return; main.removeCallbacks(restartRunnable); runCatching { rec?.cancel() }; schedule(60) }
    override fun stop() { running = false; main.removeCallbacks(restartRunnable); destroyRecognizer() }
    override fun shutdown() = stop()
}
