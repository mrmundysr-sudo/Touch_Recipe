package com.mundymorning.touchrecipe.shop

import android.app.Activity
import android.os.Bundle
import android.speech.SpeechRecognizer
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowSpeechRecognizer

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[34])
class VoiceAddTest {
    private fun idle()=shadowOf(android.os.Looper.getMainLooper()).idle()
    private fun views(v:View):Sequence<View> = sequence {
        yield(v)
        if(v is ViewGroup) for(i in 0 until v.childCount) yieldAll(views(v.getChildAt(i)))
    }
    private fun said(vararg text:String)=Bundle().apply{putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,arrayListOf(*text))}
    private fun texts()=views(ShadowDialog.getLatestDialog().window!!.decorView).filterIsInstance<TextView>()
    private fun tap(label:String) { texts().first{it.text.toString()==label || it.contentDescription?.toString()==label}.performClick();idle() }
    private val more="Keep this entry and listen for the next"

    @Test fun entriesAreKeptSeparatelyAndLateResultsIgnored() {
        val v=VoiceEntries()
        assertFalse(v.keep())
        v.hear("squash",1);assertTrue(v.keep())
        v.hear("squash",1);assertEquals("",v.current)
        v.hear("rice",2);v.hear("salt and pepper",3)
        assertEquals(listOf("squash","rice","salt and pepper"),v.inputs().map{it.original.lowercase()})
    }

    @Test fun plusKeepsTheEntryAndListensAgain() {
        val a=Robolectric.buildActivity(Activity::class.java).setup().get()
        a.setTheme(com.mundymorning.touchrecipe.R.style.Sheet)
        var found=emptyList<String>()
        val made=mutableListOf<ShadowSpeechRecognizer>()
        VoiceAdd(a,Ui(a),review={list->found=list.map{it.original.lowercase()}},nothing={},unavailable={},create={
            SpeechRecognizer.createSpeechRecognizer(a).also{made+=shadowOf(it)}
        }).show();idle()
        made.last().triggerOnPartialResults(said("squash"));idle()
        assertTrue(texts().any{it.text.toString()=="squash"})
        tap(more)
        assertEquals(2,made.size)
        assertTrue(texts().any{it.text.toString()=="✓ Squash"})
        made.last().triggerOnResults(said("milk"));idle()
        tap("Review items")
        assertEquals(listOf("squash","milk"),found)
    }
}
