package com.mundymorning.touchrecipe.data

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.core.timer.OnTime
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager
import java.time.Duration

/** A kitchen timer has to ring on time, also on a new phone where nobody has allowed exact alarms. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TimerAlarmTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val shown get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications.map { it.channelId }

    @Before fun allow() { shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS); TimerAlarm.cancelAll(app) }
    @After fun tidy() { ShadowAlarmManager.setCanScheduleExactAlarms(false); TimerAlarm.cancelAll(app) }

    /** Android's own rule: not sooner than in five seconds, and later by up to three quarters of the time left, unless that is less than ten seconds. */
    private fun arrival(now: Long, asked: Long, late: Double): Long { val from = maxOf(asked, now + 5_000); return if (from - now < 10_000) from else from + ((from - now) * 0.75 * late).toLong() }

    @Test fun howeverLateAndroidIsTheBellIsOnTime() {
        for (minutes in listOf(0.2, 0.5, 1.0, 3.0, 10.0, 40.0, 100.0, 480.0, 1440.0)) for (late in listOf(0.0, 0.1, 0.5, 0.9, 1.0)) {
            val due = (minutes * 60_000).toLong(); var now = 0L; val came = mutableListOf<Long>()
            while (due - now > OnTime.WAIT) { now = arrival(now, OnTime.askAt(now, due), late); came += now }
            assertTrue("$minutes min, late $late: ${now - due} ms after it was due", now <= due)
            assertTrue("$minutes min, late $late: a sleeping phone lets seven an hour through, these are ${came.count { due - it < 3_600_000 }}", came.count { due - it < 3_600_000 } <= 7)
        }
        assertTrue("without this, 40 minutes could become an hour and ten", arrival(0, 2_400_000, 1.0) == 4_200_000L)
    }

    @Test fun anAlarmThatComesEarlyIsSetAgainAndTheLastSecondsAreWaitedFor() {
        val now = System.currentTimeMillis(); val due = now + 10 * 60_000
        TimerAlarm.schedule(app, "k", "Biscuits", due); val first = alarms.scheduledAlarms.single().triggerAtMs
        assertTrue("asked for early: ${due - first} ms before", first in now + 5 * 60_000..due - 4 * 60_000); assertEquals(listOf(COUNTING_CHANNEL), shown)
        var held = 0; val hold = { held++; { held-- ; Unit } }
        TimerAlarm.arrived(app, "k", first, hold); assertEquals("still counting", listOf(COUNTING_CHANNEL), shown); assertEquals(0, held)
        val second = alarms.scheduledAlarms.single().triggerAtMs; assertTrue(second in first + 1..due - 1)
        TimerAlarm.arrived(app, "k", due - 3_000, hold); assertEquals("the phone stays awake", 1, held); assertEquals(listOf(COUNTING_CHANNEL), shown)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_900)); assertEquals(listOf(COUNTING_CHANNEL), shown)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200)); assertEquals(listOf(BELL_CHANNEL), shown); assertEquals("and may sleep again", 0, held); assertTrue(TimerAlarm.running(app).isEmpty())
    }

    @Test fun twoTimersThatEndCloseTogetherBothRingOnTime() {
        val now = System.currentTimeMillis(); var held = 0; val rung = { TimerAlarm.running(app).map { it.title } }
        TimerAlarm.schedule(app, "a", "Peas", now + 20_000); TimerAlarm.schedule(app, "b", "Rice", now + 22_000); TimerAlarm.schedule(app, "c", "Roast", now + 60_000)
        TimerAlarm.arrived(app, "a", now) { held++; { held-- ; Unit } }                       // the alarm of the rice is held back until this one is done
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20_100)); assertEquals(listOf("Rice", "Roast"), rung()); assertEquals(1, held)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000)); assertEquals(listOf("Roast"), rung()); assertEquals(0, held)
        TimerAlarm.arrived(app, "b", now + 22_100) { fail("nothing is left to wait for"); {} }; assertEquals(listOf("Roast"), rung())
    }

    @Test fun aTimerStoppedOrSetAnewInTheLastSecondsDoesNotRingTooEarly() {
        val now = System.currentTimeMillis(); val end = {}
        TimerAlarm.schedule(app, "k", "Biscuits", now + 5_000); TimerAlarm.arrived(app, "k", now) { end }; TimerAlarm.cancel(app, "k")
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6)); assertTrue(shown.isEmpty())
        TimerAlarm.schedule(app, "k", "Biscuits", now + 5_000); TimerAlarm.arrived(app, "k", now) { end }; TimerAlarm.schedule(app, "k", "Biscuits", now + 300_000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6)); assertEquals("the new time counts", listOf(COUNTING_CHANNEL), shown)
    }

    @Test fun withPermissionTheAlarmIsSetForTheVeryMoment() {
        ShadowAlarmManager.setCanScheduleExactAlarms(true); val due = System.currentTimeMillis() + 40 * 60_000
        TimerAlarm.schedule(app, "k", "Roast", due); assertEquals(due, alarms.scheduledAlarms.single().triggerAtMs)
        TimerReceiver().onReceive(app, Intent().putExtra("key", "k")); assertEquals("delivered early all the same: set again", due, alarms.scheduledAlarms.single().triggerAtMs)
    }
}
