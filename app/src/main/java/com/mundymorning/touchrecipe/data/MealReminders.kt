package com.mundymorning.touchrecipe.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.mundymorning.touchrecipe.MainActivity
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.TouchRecipeApplication
import com.mundymorning.touchrecipe.core.planner.ReminderKind
import com.mundymorning.touchrecipe.core.planner.Reminders
import com.mundymorning.touchrecipe.core.timer.OnTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

const val MEAL_CHANNEL = "meal_reminders"

/**
 * Daily meal reminders. They use inexact, permission-free alarms, asked for early enough to be on time all the same (see [OnTime]).
 * Each alarm reads the plan when it goes off, so changing the plan needs no rescheduling.
 */
object MealReminders {
    private const val EXTRA_KIND = "kind"
    private const val EXTRA_DUE = "due"
    /** A reminder delivered later than this (the phone was off) is no longer useful. */
    private const val STALE_MS = 3 * 60 * 60 * 1000L
    /** Nobody minds a reminder that comes a little early. */
    private const val SOON_MS = 60_000L

    private fun alarm(context: Context, kind: ReminderKind, due: Long): PendingIntent = PendingIntent.getBroadcast(
        context, 7100 + kind.ordinal, Intent(context, MealReminderReceiver::class.java).putExtra(EXTRA_KIND, kind.name).putExtra(EXTRA_DUE, due),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun schedule(context: Context, kind: ReminderKind, minutes: Int, now: LocalDateTime) {
        fun ms(t: LocalDateTime) = t.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        ask(context, kind, ms(Reminders.next(now, minutes)), ms(now))
    }
    private fun ask(context: Context, kind: ReminderKind, due: Long, now: Long) =
        context.getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, OnTime.askAt(now, due), alarm(context, kind, due))

    /** Makes the phone's alarms match the reminders that are switched on. Safe to call at any time. */
    fun sync(context: Context, times: Map<ReminderKind, Int>, now: LocalDateTime = LocalDateTime.now()) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        ReminderKind.entries.forEach { kind ->
            val minutes = times[kind]
            if (minutes == null) alarms.cancel(alarm(context, kind, 0)) else schedule(context, kind, minutes, now)
        }
    }

    /** False when notifications are switched off for the app, or for meal reminders, in Android's settings. */
    fun canNotify(context: Context): Boolean {
        ensureChannel(context)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        return context.getSystemService(NotificationManager::class.java).getNotificationChannel(MEAL_CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(MEAL_CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(MEAL_CHANNEL, context.getString(R.string.meal_channel), NotificationManager.IMPORTANCE_DEFAULT))
    }

    /** Reads the plan and posts the reminder that was due at [due], if there is something to say. */
    suspend fun deliver(context: Context, kind: ReminderKind, due: Long, now: Long = System.currentTimeMillis()) {
        val app = context.applicationContext as TouchRecipeApplication
        val c = app.container
        val times = c.prefs.reminders.value
        val minutes = times[kind] ?: return
        if (due - now > SOON_MS) { ask(context, kind, due, now); return }   // it came early: ask again for the rest
        schedule(context, kind, minutes, LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(maxOf(now, due)), ZoneId.systemDefault()))
        if (now - due > STALE_MS || !canNotify(context)) return
        val dueDate = java.time.Instant.ofEpochMilli(due).atZone(ZoneId.systemDefault()).toLocalDate()
        val day: LocalDate = Reminders.about(kind, dueDate)
        val entries = c.repo.mealsFor(day, day)
        val note = c.repo.notes(day, day).first().firstOrNull()
        val recipes = c.repo.allRecipes().associateBy { it.id }
        val message = Reminders.message(kind, entries, note, recipes) ?: return
        val open = PendingIntent.getActivity(
            context, 7200 + kind.ordinal,
            Intent(context, MainActivity::class.java).setAction("com.mundymorning.touchrecipe.OPEN_PLAN").putExtra(MainActivity.EXTRA_ROUTE, "planner/$day")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, MEAL_CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_meal).setContentTitle(message.title).setContentText(message.text.replace("\n", " · "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message.text))
            .setAutoCancel(true).setContentIntent(open).setCategory(NotificationCompat.CATEGORY_REMINDER).build()
        try { context.getSystemService(NotificationManager::class.java).notify(7300 + kind.ordinal, notification) } catch (_: SecurityException) { }
    }

    internal fun read(intent: Intent): Pair<ReminderKind, Long>? {
        val kind = ReminderKind.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_KIND) } ?: return null
        return kind to intent.getLongExtra(EXTRA_DUE, 0L)
    }
}

class MealReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val (kind, due) = MealReminders.read(intent) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try { MealReminders.deliver(context, kind, due) } catch (_: Exception) { } finally { pending?.finish() }
        }
    }
}

/** Alarms are forgotten on restart and go wrong when the clock or time zone changes: set them again. */
class ReminderRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)) return
        TimerAlarm.sync(context)
        MealReminders.sync(context, Prefs(context).reminders.value)
    }
}
