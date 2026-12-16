package app.serenas.ui

import android.content.Context
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.SleepSessionRecord
import app.serenas.Prefs
import app.serenas.data.HealthSource
import app.serenas.data.Repository
import app.serenas.widget.WakeRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * D82: a plain-text report the person sends to the developer themselves through the share sheet
 * (the app has no internet access). Technical, so in English: device, permissions and the refresh
 * log. No app names and no day totals.
 */
object ProblemReport {
    private const val LOG_HOURS = 72L
    private val time = DateTimeFormatter.ofPattern("MM-dd HH:mm")

    suspend fun build(context: Context, repo: Repository): String = withContext(Dispatchers.IO) {
        val version = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
        val granted = repo.health.granted()
        val zone = ZoneId.systemDefault()
        val since = System.currentTimeMillis() - LOG_HOURS * 3_600_000L
        val runs = repo.store.runs().filter { it.time >= since }
        val health = repo.store.loadHealth()

        buildString {
            appendLine("App: ${context.packageName} $version")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("Time zone: $zone")
            appendLine("Usage access: ${yes(repo.usage.hasAccess())}")
            appendLine("Health Connect: ${if (repo.health.available()) "available" else "unavailable"}")
            appendLine("  sleep: ${yes(HealthPermission.getReadPermission(SleepSessionRecord::class) in granted)}, " +
                "workouts: ${yes(HealthPermission.getReadPermission(ExerciseSessionRecord::class) in granted)}, " +
                "background: ${yes(HealthSource.BACKGROUND_PERMISSION in granted)}")
            health?.let { appendLine("  stored: ${it.sleep.size} sleep, ${it.workouts.size} workouts, read ${format(it.fetchedAt, zone)}") }
            appendLine("Widgets placed: ${yes(WakeRefresh.hasWidgets(context))}")
            appendLine("Weekly notification: ${if (Prefs.weeklyEnabled(context)) "on" else "off"}, " +
                "notifications allowed: ${yes(NotificationManagerCompat.from(context).areNotificationsEnabled())}")
            appendLine()
            appendLine("Refreshes, last $LOG_HOURS h (${runs.size}):")
            for (run in runs) {
                append(format(run.time, zone)).append(' ').append(run.source)
                if (!run.ok) append(" FAIL")
                if (run.note.isNotEmpty()) append(' ').append(run.note)
                appendLine()
            }
        }
    }

    private fun yes(value: Boolean) = if (value) "yes" else "no"

    private fun format(millis: Long, zone: ZoneId) = time.format(Instant.ofEpochMilli(millis).atZone(zone))
}
