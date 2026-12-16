package app.serenas.notify

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.serenas.R
import app.serenas.core.DayReport
import app.serenas.data.Repository
import app.serenas.ui.MainActivity
import app.serenas.ui.formatDuration
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * D10, D26: one positive notification a week, Sunday evening (~19:00), with this week's total
 * and the best day. Sunday itself is not over yet at that time. Can be turned off in the app's
 * settings (D76) or in the system notification settings.
 */
object WeeklyNotifier {
    private const val CHANNEL = "weekly"
    private const val PREFS = "weekly"
    private const val KEY_NEXT = "next"
    private const val WINDOW_MS = 15 * 60_000L
    private const val LATE_MS = 3 * 3_600_000L
    private const val NOTIFICATION_ID = 7
    private val TIME: LocalTime = LocalTime.of(19, 0)

    /**
     * Schedules the next Sunday 19:00 with an inexact alarm (D95: no WorkManager, which brought
     * three install-time permissions the app does not need). Without [replace] an already
     * scheduled time is kept, and one that came due less than [LATE_MS] ago (the process started
     * before the alarm was delivered, or the phone was rebooted) fires right away.
     * Android drops alarms on reboot; the process start after it (BootReceiver) calls this again.
     */
    fun schedule(context: Context, replace: Boolean = false) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!app.serenas.Prefs.weeklyEnabled(context)) {
            alarms.cancel(intent(context))
            prefs.edit().remove(KEY_NEXT).apply()
            return
        }
        val nowMs = System.currentTimeMillis()
        val stored = prefs.getLong(KEY_NEXT, 0L)
        val at = when {
            !replace && stored > nowMs -> stored
            !replace && stored > 0 && nowMs - stored < LATE_MS -> nowMs
            else -> {
                val now = ZonedDateTime.now()
                var next = now.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).with(TIME)
                if (!next.isAfter(now)) next = next.plusWeeks(1)
                next.toInstant().toEpochMilli().also { prefs.edit().putLong(KEY_NEXT, it).apply() }
            }
        }
        // A window instead of an exact time: needs no exact-alarm permission.
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW_MS, intent(context))
    }

    private fun intent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, WeeklyReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Posts the weekly summary now. Returns false when there is nothing to say or no permission. */
    suspend fun post(context: Context): Boolean {
        val snapshot = Repository.get(context).refresh("weekly") ?: return false
        val today = snapshot.today ?: return false
        val week = thisWeek(snapshot.days.map { it.report } + today, today.date)
        if (week.isEmpty()) return false
        // Whole minutes per day, as in the app, so the numbers match what the person sees there.
        val totalMinutes = week.sumOf { it.lived / 60_000 }
        val best = week.maxBy { it.lived }

        val weekdays = context.resources.getStringArray(R.array.weekdays_accusative)
        val title = context.getString(R.string.weekly_title, (totalMinutes / 60).toInt())
        val text = context.getString(
            R.string.weekly_text, weekdays[best.date.dayOfWeek.value - 1], formatDuration(context, best.lived),
        )
        ensureChannel(context)
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val open = PendingIntent.getActivity(
            context, 1, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_lived)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        return true
    }

    private fun thisWeek(days: List<DayReport>, today: LocalDate): List<DayReport> {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return days.filter { !it.date.isBefore(monday) && !it.date.isAfter(today) }.distinctBy { it.date }
    }

    private fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.weekly_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = context.getString(R.string.weekly_channel_description)
            }
        )
    }
}

class WeeklyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appContext = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                if (app.serenas.Prefs.weeklyEnabled(appContext)) runCatching { WeeklyNotifier.post(appContext) }
            } finally {
                WeeklyNotifier.schedule(appContext, replace = true)
                pending.finish()
            }
        }
    }

    private companion object {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
