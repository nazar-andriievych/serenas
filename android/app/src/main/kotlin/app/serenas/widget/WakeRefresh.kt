package app.serenas.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import app.serenas.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Refreshes the widget when the screen turns on.
 *
 * USER_PRESENT can only be registered at runtime, and since Android 14 such broadcasts wait in a
 * queue while the process is cached, so they arrive with the next background job instead of at
 * the unlock. A non-wakeup alarm has the opposite property we need: it never wakes a sleeping
 * phone, and the alarms that came due meanwhile are delivered as soon as the screen turns on.
 * Its receiver is in the manifest, so it starts the process if it is not running.
 *
 * The alarm repeats every minute; while the phone stays awake that costs only a process wakeup.
 * A full refresh happens only after a gap (the phone slept) or when a new day starts; otherwise
 * the widget is just redrawn every [AWAKE_REFRESH_MS].
 */
class WakeRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!WakeRefresh.hasWidgets(context)) {
            WakeRefresh.cancel(context)
            return
        }
        if (!context.getSystemService(PowerManager::class.java).isInteractive) return

        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = SystemClock.elapsedRealtime()
        val lastAlarm = prefs.getLong(KEY_LAST_ALARM, 0L)
        val lastRefresh = prefs.getLong(KEY_LAST_REFRESH, 0L)
        val woke = lastAlarm == 0L || now < lastAlarm || now - lastAlarm > SLEEP_GAP_MS
        val stale = lastRefresh == 0L || now < lastRefresh || now - lastRefresh > WakeRefresh.AWAKE_REFRESH_MS
        val edit = prefs.edit().putLong(KEY_LAST_ALARM, now)
        if (!woke && !stale) {
            edit.apply()
            return
        }
        edit.putLong(KEY_LAST_REFRESH, now).apply()

        // D81: while the phone is in use the lived time does not grow, so only the "now" point of
        // the pace line moves: redraw the stored data. A new day (04:00) still needs a full refresh.
        val wall = System.currentTimeMillis()
        val dayOver = WidgetData.load(context)?.let { wall >= it.dayStart + DAY_MS } ?: true
        if (woke || dayOver) {
            WakeRefresh.refreshAsync(goAsync(), context, if (woke) SOURCE_WAKE else SOURCE_NEW_DAY)
        } else {
            WidgetUpdater.redrawAt(context, wall)
            Repository.get(context.applicationContext).store.logRun(SOURCE_REDRAW, true)
        }
    }

    private companion object {
        const val PREFS = "wake_refresh"
        const val KEY_LAST_ALARM = "lastAlarm"
        const val KEY_LAST_REFRESH = "lastRefresh"
        /** More than this between two deliveries of a one-minute alarm means the phone was asleep. */
        const val SLEEP_GAP_MS = 100_000L
        const val SOURCE_WAKE = "wake"
        const val SOURCE_NEW_DAY = "newday"
        const val SOURCE_REDRAW = "redraw"
        const val DAY_MS = 24 * 3_600_000L
    }
}

/**
 * Android drops all alarms on reboot (and on an app update), and nothing else starts the process
 * now that the periodic job is gone (D80): set the screen-on alarm again.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> WakeRefresh.schedule(context)
        }
    }
}

object WakeRefresh {
    private const val INTERVAL_MS = 60_000L
    const val AWAKE_REFRESH_MS = 5 * 60_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** A full refresh from a broadcast receiver; [pending] keeps the process alive until it ends. */
    fun refreshAsync(pending: BroadcastReceiver.PendingResult, context: Context, source: String) {
        scope.launch {
            try {
                Repository.get(context.applicationContext).refresh(source)
            } catch (_: Exception) {
                // Logged by the repository where possible; the next screen-on retries.
            } finally {
                pending.finish()
            }
        }
    }

    /** Safe to call repeatedly: the same PendingIntent replaces the previous alarm. */
    fun schedule(context: Context) {
        if (!hasWidgets(context)) return
        val alarms = context.getSystemService(AlarmManager::class.java)
        // RTC, not RTC_WAKEUP: the alarm must never wake the phone by itself.
        alarms.setRepeating(AlarmManager.RTC, System.currentTimeMillis() + INTERVAL_MS, INTERVAL_MS, intent(context))
    }

    fun cancel(context: Context) {
        context.getSystemService(AlarmManager::class.java).cancel(intent(context))
    }

    fun hasWidgets(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context)
        return WidgetEntry.entries.any { manager.getAppWidgetIds(ComponentName(context, it.provider)).isNotEmpty() }
    }

    private fun intent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 0, Intent(context, WakeRefreshReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
