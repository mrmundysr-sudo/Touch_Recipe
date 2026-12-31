package com.mundymorning.touchrecipe.ui

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * Marks on the way from a tap on the icon to a kitchen that can be used, in milliseconds since the app's process began.
 * They are written only where someone asked for them: adb shell setprop log.tag.TRSTART DEBUG (see tools/device/measure.py).
 */
internal object StartClock {
    private const val TAG = "TRSTART"
    private val on = runCatching { Log.isLoggable(TAG, Log.DEBUG) }.getOrDefault(false)
    private val seen = HashSet<String>()

    fun mark(what: String) { if (on && synchronized(seen) { seen.add(what) }) Log.d(TAG, "$what ${SystemClock.uptimeMillis() - Process.getStartUptimeMillis()}") }
}
