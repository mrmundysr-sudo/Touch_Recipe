package com.mundymorning.touchrecipe.data

import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.core.model.*
import com.mundymorning.touchrecipe.core.planner.*
import com.mundymorning.touchrecipe.ui.sampleRecipe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MealRemindersTest {
    private val app get() = ApplicationProvider.getApplicationContext<Context>() as TouchRecipeApplication
    private val alarms get() = shadowOf(app.getSystemService(AlarmManager::class.java))
    private val posted get() = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
    private val day = LocalDate.now()

    @Before fun clean() {
        shadowOf(app as Application).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { app.container.db.meals().clear(); app.container.db.meals().clearNotes() }
        app.container.prefs.setReminders(emptyMap())
        app.getSystemService(NotificationManager::class.java).cancelAll()
    }

    private fun dueAt(hour: Int) = day.atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun title(n: android.app.Notification) = n.extras.getCharSequence("android.title").toString()
    private fun text(n: android.app.Notification) = n.extras.getCharSequence("android.bigText").toString()

    @Test fun theNextTimeIsLaterTodayOrTomorrow() {
        val noon = LocalDateTime.of(2026, 12, 31, 12, 0)
        assertEquals(LocalDateTime.of(2026, 12, 31, 16, 30), Reminders.next(noon, 990))
        assertEquals(LocalDateTime.of(2027, 1, 1, 7, 30), Reminders.next(noon, 450))
        assertEquals(LocalDateTime.of(2027, 1, 1, 12, 0), Reminders.next(noon, 720))
        val times = mapOf(ReminderKind.DINNER to 990, ReminderKind.TOMORROW to 1200)
        assertEquals(times, Reminders.decode(Reminders.encode(times)))
        assertTrue(Reminders.decode("NOPE=1,DINNER=abc,LUNCH=9999,").isEmpty())
    }

    @Test fun switchingRemindersOnAndOffSetsAndCancelsAlarms() {
        MealReminders.sync(app, mapOf(ReminderKind.DINNER to 990, ReminderKind.LUNCH to 690))
        assertEquals(2, alarms.scheduledAlarms.size)
        MealReminders.sync(app, mapOf(ReminderKind.DINNER to 990))
        assertEquals(1, alarms.scheduledAlarms.size)
        // the phone restarting sets them again from what was saved
        app.container.prefs.setReminders(mapOf(ReminderKind.BREAKFAST to 450, ReminderKind.DINNER to 990))
        ReminderRescheduleReceiver().onReceive(app, android.content.Intent(android.content.Intent.ACTION_BOOT_COMPLETED))
        assertEquals(2, alarms.scheduledAlarms.size)
        MealReminders.sync(app, emptyMap())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    /** Android may be late by three quarters of the time that is left, so the alarm is asked for early; one that comes early is asked for again and says nothing yet. */
    @Test fun aReminderThatComesEarlyWaitsForItsTime() = runBlocking {
        app.container.prefs.setReminders(mapOf(ReminderKind.DINNER to 960)); val due = dueAt(16)
        app.container.repo.addMeals(listOf(MealEntry(day.toString(), title = "Garlic bread")))
        MealReminders.deliver(app, ReminderKind.DINNER, due, due - 7 * 60_000)
        assertTrue("nothing is said seven minutes early", posted.isEmpty()); assertEquals("four minutes from then", due - 3 * 60_000, alarms.scheduledAlarms.single().triggerAtMs)
        MealReminders.deliver(app, ReminderKind.DINNER, due, due - 20_000)
        assertEquals("Garlic bread", text(posted.single())); assertTrue("the next one is tomorrow's, not a second one in 20 seconds", alarms.scheduledAlarms.single().triggerAtMs > due + 60 * 60_000)
    }

    @Test fun aReminderNamesWhatIsPlannedAndStaysQuietOtherwise() = runBlocking {
        app.container.prefs.setReminders(mapOf(ReminderKind.DINNER to 990, ReminderKind.TOMORROW to 1200))
        MealReminders.deliver(app, ReminderKind.DINNER, dueAt(16), dueAt(16))
        assertTrue("nothing planned, nothing sent", posted.isEmpty())
        assertEquals("but tomorrow's alarm is set", 1, alarms.scheduledAlarms.size)
        val r = app.container.repo.saveRecipe(sampleRecipe("remind", "Lentil Stew"))
        val stew = app.container.repo.addMeal(day, r, 4)
        app.container.repo.addMeals(listOf(MealEntry(day.toString(), title = "Garlic bread"), MealEntry(day.plusDays(1).toString(), slot = "BREAKFAST", title = "Pancakes")))
        app.container.repo.setNote(day.plusDays(1), "Thaw the chicken")
        MealReminders.deliver(app, ReminderKind.DINNER, dueAt(16), dueAt(16))
        assertEquals("Dinner today", title(posted.single()))
        assertEquals("Lentil Stew, Garlic bread", text(posted.single()))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        MealReminders.deliver(app, ReminderKind.TOMORROW, dueAt(20), dueAt(20))
        assertEquals("Breakfast: Pancakes\nNote: Thaw the chicken", text(posted.single()))
        app.getSystemService(NotificationManager::class.java).cancelAll()
        // a reminder that arrives hours late, or for a meal already cooked, is dropped
        MealReminders.deliver(app, ReminderKind.DINNER, dueAt(10), dueAt(16))
        assertTrue(posted.isEmpty())
        app.container.repo.removeMeals(app.container.repo.mealsFor(day, day).filter { it.id != stew.id })
        app.container.repo.updateMeal(stew.copy(cooked = true))
        MealReminders.deliver(app, ReminderKind.DINNER, dueAt(16), dueAt(16))
        assertTrue(posted.isEmpty())
    }
}
