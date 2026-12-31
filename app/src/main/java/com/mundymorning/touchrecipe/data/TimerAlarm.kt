package com.mundymorning.touchrecipe.data

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.mundymorning.touchrecipe.MainActivity
import com.mundymorning.touchrecipe.R
import com.mundymorning.touchrecipe.core.timer.OnTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.text.DateFormat
import java.util.Date

/** Rings when a timer ends. Its sound uses the phone's alarm volume, so a silenced ringer does not silence the kitchen. */
const val BELL_CHANNEL = "timer_bell"
/** The quiet countdown shown while a timer runs. */
const val COUNTING_CHANNEL = "timer_counting"

/** A timer that is counting: enough to ring it, to show it counting, and to set it again after the phone restarts. */
@Serializable
data class RunningTimer(val key: String, val title: String, val endAt: Long, val route: String? = null)

/**
 * Timers that still ring when the app is closed. Every running timer is written down here, because Android forgets its alarms when the
 * phone restarts; [sync] sets them again.
 */
object TimerAlarm {
    private val json = Json { ignoreUnknownKeys = true }
    private fun book(context: Context) = context.getSharedPreferences("touch_recipe_alarms", Context.MODE_PRIVATE)
    fun running(context: Context): List<RunningTimer> = book(context).getString("running", null)?.let { runCatching { json.decodeFromString(ListSerializer(RunningTimer.serializer()), it) }.getOrNull() }.orEmpty()
    @Synchronized private fun write(context: Context, f: (List<RunningTimer>) -> List<RunningTimer>) { book(context).edit().putString("running", json.encodeToString(ListSerializer(RunningTimer.serializer()), f(running(context)))).commit() }

    private fun alarm(context: Context, key: String): PendingIntent =
        PendingIntent.getBroadcast(context, key.hashCode(), Intent(context, TimerReceiver::class.java).putExtra("key", key), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    private fun open(context: Context, t: RunningTimer): PendingIntent =
        PendingIntent.getActivity(context, t.key.hashCode(), Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK).apply { t.route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) } },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /** [route] is the page a tap on the notification opens, as in [MainActivity.EXTRA_ROUTE]. */
    fun schedule(context: Context, key: String, title: String, endAtMs: Long, route: String? = null) {
        val t = RunningTimer(key, title, endAtMs, route)
        write(context) { l -> l.filter { it.key != key } + t }
        set(context, t); showCounting(context, t)
    }

    fun cancel(context: Context, key: String) {
        manager(context).cancel(alarm(context, key))
        context.getSystemService(NotificationManager::class.java).cancel(key.hashCode())
        if (running(context).any { it.key == key }) write(context) { l -> l.filter { it.key != key } }
    }
    /** The timer ended while its own page was on the screen, which rings by itself. */
    fun rangHere(context: Context, key: String) = cancel(context, key)
    fun cancelAll(context: Context) = running(context).forEach { cancel(context, it.key) }

    private fun manager(context: Context) = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    /** Android 12 and later let the person decide whether an app may ring at an exact time; new installs start without it. */
    fun canRingOnTime(context: Context): Boolean = Build.VERSION.SDK_INT < 31 || manager(context).canScheduleExactAlarms()
    fun askToRingOnTime(context: Context) {
        if (Build.VERSION.SDK_INT >= 31) runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    private fun set(context: Context, t: RunningTimer, now: Long = System.currentTimeMillis()) {
        val am = manager(context); val pi = alarm(context, t.key)
        // an "alarm clock" alarm is the only kind a sleeping phone never puts off; without permission it is asked for early, see OnTime
        val exact = canRingOnTime(context) && runCatching { am.setAlarmClock(AlarmManager.AlarmClockInfo(t.endAt, open(context, t)), pi) }.isSuccess
        if (!exact) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, OnTime.askAt(now, t.endAt), pi)
    }

    /**
     * The alarm is here. If it came early, it is set again for what is left. The last seconds are waited for, together with any other timer that
     * ends in them, because Android holds back the next alarm until this one is dealt with. [hold] keeps the phone awake until the function it
     * returns is called.
     */
    internal fun arrived(context: Context, key: String, now: Long = System.currentTimeMillis(), hold: () -> () -> Unit) {
        val t = running(context).firstOrNull { it.key == key } ?: return
        if (t.endAt - now > OnTime.WAIT) { set(context, t, now); return }
        if (t.endAt <= now) { ring(context, key); return }
        val soon = running(context).filter { it.endAt <= now + OnTime.WAIT }; val done = hold(); val main = Handler(Looper.getMainLooper())
        soon.forEach { s -> main.postDelayed({ if (running(context).any { it.key == s.key && it.endAt == s.endAt }) ring(context, s.key) }, maxOf(0, s.endAt - now)) }
        main.postDelayed({ done() }, soon.maxOf { it.endAt } - now)
    }

    /** After a restart, an update, a clock change, or a new permission: set every running timer again, and ring those that ended meanwhile. */
    fun sync(context: Context, now: Long = System.currentTimeMillis()) = running(context).forEach { if (it.endAt > now) { set(context, it); showCounting(context, it) } else ring(context, it.key) }

    private fun allowed(context: Context) = Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.deleteNotificationChannel("cook_timer")   // before 1.6 timers used the phone's ordinary notification sound
        if (nm.getNotificationChannel(BELL_CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(BELL_CHANNEL, context.getString(R.string.timer_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(Uri.parse("android.resource://${context.packageName}/${R.raw.kitchen_bell}"), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            enableVibration(true); vibrationPattern = longArrayOf(0, 400, 200, 400, 200, 600); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
        if (nm.getNotificationChannel(COUNTING_CHANNEL) == null) nm.createNotificationChannel(NotificationChannel(COUNTING_CHANNEL, context.getString(R.string.counting_channel), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false); lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC })
    }

    private fun base(context: Context, channel: String, t: RunningTimer) = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_stat_timer).setColor(0xFF1F4D3A.toInt()).setContentIntent(open(context, t)).setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

    /** A countdown Android draws by itself, so it costs no battery. On Android 16 and later it may also appear as a live chip at the top of the screen. */
    private fun showCounting(context: Context, t: RunningTimer) {
        if (!allowed(context)) return
        ensureChannels(context)
        val n = base(context, COUNTING_CHANNEL, t).setContentTitle(t.title).setContentText(context.getString(R.string.timer_rings_at, DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(t.endAt))))
            .setWhen(t.endAt).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true).setOngoing(true).setOnlyAlertOnce(true).setSilent(true).setCategory(NotificationCompat.CATEGORY_STOPWATCH).setRequestPromotedOngoing(true).build()
        runCatching { context.getSystemService(NotificationManager::class.java).notify(t.key.hashCode(), n) }
    }

    internal fun ring(context: Context, key: String) {
        val t = running(context).firstOrNull { it.key == key } ?: return
        write(context) { l -> l.filter { it.key != key } }
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.cancel(key.hashCode())
        if (!allowed(context)) return
        ensureChannels(context)
        val n = base(context, BELL_CHANNEL, t).setContentTitle(context.getString(R.string.timer_done_title)).setContentText(t.title).setWhen(t.endAt).setShowWhen(true).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_ALARM).setPriority(NotificationCompat.PRIORITY_HIGH).build()
        runCatching { nm.notify(key.hashCode(), n) }
    }
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { intent.getStringExtra("key")?.let { key -> TimerAlarm.arrived(context, key) { val awake = goAsync(); { awake?.finish() } } } }
}

/** The bell for a timer that ends while its page is open. It rings for up to a minute, or until someone answers it. */
object KitchenBell {
    private var player: MediaPlayer? = null
    private var left = 0

    @Synchronized fun ring(context: Context, times: Int = 6) {
        stop(); left = times
        val p = MediaPlayer(); player = p
        val ok = runCatching {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            context.resources.openRawResourceFd(R.raw.kitchen_bell).use { p.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
            p.setOnCompletionListener { again(it) }
            p.prepare(); p.start()
        }.isSuccess
        if (!ok) stop()
    }
    @Synchronized private fun again(p: MediaPlayer) { if (p !== player) return; if (--left > 0) runCatching { p.start() } else stop() }
    @Synchronized fun stop() { player?.let { p -> runCatching { p.stop() }; runCatching { p.release() } }; player = null }
}
