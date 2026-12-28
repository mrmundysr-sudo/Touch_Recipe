package com.mundymorning.touchrecipe.shop

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.View
import android.widget.ScrollView
import com.mundymorning.touchrecipe.R

/**
 * What has been heard while adding by voice. Each tap on + keeps the current words as one entry and starts the next.
 * Recognition ends a request after a pause and starts another, so one entry can arrive in several pieces.
 */
internal class VoiceEntries {
    val kept=mutableListOf<String>()
    private val pieces=linkedMapOf<Int,String>()
    private var after=-1
    private var last=-1
    /** Words from recognition request [session]; late ones from before the last + are ignored. */
    fun hear(text:String,session:Int) {
        if(session<=after || text.isBlank()) return
        last=maxOf(last,session);pieces[session]=text.trim()
    }
    val current:String get()=pieces.values.joinToString(", ")
    /** False when there was nothing to keep. */
    fun keep():Boolean {
        val text=current
        if(text.isEmpty()) return false
        kept+=text;pieces.clear();after=last
        return true
    }
    /** The grocery inputs for every entry, the unkept one included. */
    fun inputs():List<Input> = (kept+current).flatMap {
        Parse.speech(it.replace(Regex("^\\s*recipe[\\s,]+",RegexOption.IGNORE_CASE),"").replace(Regex("[.?!]+$"),""))
    }
}

/** The "Add by voice" sheet: listens until Review items or Cancel. Only opened on Android 12 (API 31) and later. */
@SuppressLint("NewApi")
internal class VoiceAdd(
    private val a:Activity, private val ui:Ui,
    private val review:(List<Input>)->Unit, private val nothing:()->Unit, private val unavailable:(String)->Unit,
    private val create:()->SpeechRecognizer={SpeechRecognizer.createOnDeviceSpeechRecognizer(a)},
) {
    private val entries=VoiceEntries()
    private val main=Handler(Looper.getMainLooper())
    private var recognizer:SpeechRecognizer?=null
    private var session=0
    private var listening=false
    private var silences=0
    private var failures=0
    private var dialog:Dialog?=null
    private val kept=ui.column()
    private val heard=ui.text("",19f).apply{accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;minHeight=ui.dp(72);setPadding(0,ui.dp(10),0,0)}
    private val again=Runnable{if(listening) listen()}

    fun show() {
        val d=Dialog(a,R.style.Sheet)
        val box=ui.column().apply {
            background=GradientDrawable().apply{
                setColor(ui.card);val r=ui.dp(28).toFloat();cornerRadii=floatArrayOf(r,r,r,r,0f,0f,0f,0f)
            }
            setPadding(ui.dp(20),ui.dp(18),ui.dp(20),ui.dp(16))
        }
        box.addView(ui.text("Add by voice",20f,ui.ink,true))
        box.addView(ui.text("Tap + after each entry to keep it and say the next.",14f,ui.muted),ui.lp(top=4))
        val words=ui.column().apply{addView(kept);addView(heard)}
        box.addView(object:ScrollView(a) {
            override fun onMeasure(w:Int,h:Int) {
                super.onMeasure(w,MeasureSpec.makeMeasureSpec((a.resources.displayMetrics.heightPixels*0.45f).toInt(),MeasureSpec.AT_MOST))
            }
        }.apply{addView(words)},ui.lp(top=8))
        val actions=ui.row()
        actions.addView(ui.button("Cancel"){d.dismiss()},ui.lp(0,-2,1f))
        actions.addView(ui.button("+",true){next()}.apply{textSize=28f;contentDescription="Keep this entry and listen for the next"},ui.lp(ui.dp(1),-2,left=8,right=8).apply{width=ui.dp(64);height=ui.dp(56)})
        actions.addView(ui.button("Review items",true){
            val found=entries.inputs()
            d.dismiss()
            if(found.isEmpty()) nothing() else review(found)
        },ui.lp(0,-2,1.4f))
        box.addView(actions,ui.lp(top=12))
        d.setContentView(box)
        d.setCanceledOnTouchOutside(false)
        d.setOnDismissListener{stop()}
        d.window?.setGravity(Gravity.BOTTOM)
        dialog=d
        d.show()
        d.window?.setLayout(-1,-2)
        begin()
    }

    /** Lets go of the microphone when the screen is left; the entries stay and + carries on. */
    fun pause() {
        if(dialog?.isShowing!=true || !listening) return
        stop();draw("Listening paused. Tap + to carry on.")
    }
    fun close() { dialog?.dismiss();stop() }

    private fun next() {
        val added=entries.keep()
        if(added) ui.tick(heard)
        if(added || !listening) begin() else draw()
    }
    private fun begin() { listening=true;silences=0;failures=0;listen();if(listening) draw() }
    private fun stop() {
        listening=false;main.removeCallbacks(again)
        release()
    }
    private fun release() {
        session++   // anything still on its way from the old request is now stale
        runCatching{recognizer?.cancel();recognizer?.destroy()};recognizer=null
    }
    private fun listen() {
        main.removeCallbacks(again);release()
        val mine=session
        try {
            val r=create();recognizer=r
            r.setRecognitionListener(object:RecognitionListener {
                override fun onReadyForSpeech(p:Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(x:Float) {}
                override fun onBufferReceived(bytes:ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(i:Int,b:Bundle?) {}
                override fun onPartialResults(b:Bundle?) { if(mine==session) hear(b,mine) }
                override fun onResults(b:Bundle?) { if(mine!=session) return;hear(b,mine);restart(150) }
                override fun onError(i:Int) { if(mine==session) failed(i) }
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1))
        } catch(e:Exception) { stop();draw("Voice recognition couldn’t start.") }
    }
    private fun hear(b:Bundle?,from:Int) {
        val text=b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
        if(text.isBlank()) return
        silences=0;failures=0
        entries.hear(text,from);draw()
    }
    private fun restart(wait:Long) { main.removeCallbacks(again);if(listening) main.postDelayed(again,wait) }
    private fun failed(error:Int) {
        when(error) {
            // Nothing was said. Keep waiting for a while, then stop rather than listen forever.
            SpeechRecognizer.ERROR_NO_MATCH,SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                if(++silences<6) restart(150) else { stop();draw("Listening paused. Tap + to carry on.") }
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> if(++failures<5) restart(700) else { stop();draw("Didn’t catch that. Tap + to try again.") }
            // 12/13 are the language-not-supported / not-downloaded errors added in API 31/33.
            12,13 -> { close();unavailable("The offline speech language isn’t downloaded on this phone.") }
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> { close();unavailable("Microphone permission is off. You can turn it on in Android settings.") }
            else -> if(++failures<3) restart(400) else { stop();draw("Didn’t catch that. Tap + to try again.") }
        }
    }
    private fun draw(message:String?=null) {
        kept.removeAllViews()
        for(entry in entries.kept) {
            kept.addView(ui.text("✓ "+entry.replaceFirstChar{it.uppercase()},17f,ui.ink,true),ui.lp(top=6,bottom=6))
            kept.addView(View(a).apply{setBackgroundColor(ui.line)},ui.lp(-1,ui.dp(1)))
        }
        heard.text=message ?: entries.current.ifEmpty { if(entries.kept.isEmpty()) "Listening… say your groceries." else "Listening… say the next one." }
    }
}
