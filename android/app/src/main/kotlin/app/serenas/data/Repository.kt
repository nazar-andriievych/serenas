package app.serenas.data

import android.content.Context
import app.serenas.core.Calculator
import app.serenas.core.DayLedger
import app.serenas.core.DayReport
import app.serenas.core.LedgerDay
import app.serenas.core.Result
import app.serenas.widget.WidgetUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** Everything the UI needs after one refresh. */
data class Snapshot(
    val at: Long,
    val result: Result,
    /** Newest first; includes stored days older than Android's event history. */
    val days: List<LedgerDay>,
    val today: DayReport?,
    val dataFrom: Long?,
    val health: HealthData,
    val healthFresh: Boolean,
    /** First run of the app on any phone (D93): the "before" for D19 is everything that ended earlier. */
    val installedAt: Long,
)

class Repository private constructor(private val context: Context) {

    val usage = UsageSource(context)
    val health = HealthSource(context)
    val store = Store(context)
    private val mutex = Mutex()

    /** Reads Android and Health Connect, recalculates, stores, updates the widget. */
    suspend fun refresh(source: String): Snapshot? = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (!usage.hasAccess()) {
                    store.logRun(source, false, "no usage access")
                    return@withContext null
                }
                val zone = ZoneId.systemDefault()
                val now = System.currentTimeMillis()
                val began = android.os.SystemClock.elapsedRealtime()
                val events = usage.read(now - Duration.ofDays(UsageSource.HISTORY_DAYS).toMillis(), now)
                // Health Connect sometimes hangs in the background (once 40 s): the widget must not wait for it.
                val fresh = withTimeoutOrNull(HEALTH_TIMEOUT_MS) {
                    health.read(Instant.ofEpochMilli(now).minus(Duration.ofDays(HealthSource.HISTORY_DAYS)), now)
                }
                if (fresh != null) store.saveHealth(fresh)
                val hc = fresh ?: store.loadHealth() ?: HealthData.EMPTY

                val services = AndroidServiceCatalog(context)
                val result = Calculator(zone, services = services).compute(events, hc.sleep, hc.workouts, now)
                val (looked, visible) = services.visibility()
                val days = DayLedger.merge(store.loadDays(), result.days, now)
                store.saveDays(days)

                val today = result.days.lastOrNull()
                if (today != null) {
                    val week = widgetWeek(days, today)
                    val monday = today.date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
                    val lastWeek = app.serenas.core.Summary.previousWeekAverage(monday) { days[it]?.report?.lived }
                    val pace = app.serenas.core.PaceCalc.compute(result.segments, result.days, today, now)
                    WidgetUpdater.update(context, app.serenas.widget.WidgetData(
                        at = now, today = today.lived, week = week.days, todayIndex = week.todayIndex,
                        weekAverage = lastWeek,
                        usualSoFar = pace?.usualSoFar,
                        usualCurve = pace?.usualCurve.orEmpty(), todayCurve = pace?.todayCurve.orEmpty(),
                        dayStart = today.start,
                    ))
                }
                store.logRun(source, true, "events=${events.size} svc=$visible/$looked hc=${if (fresh != null) "fresh" else "cached"} ms=${android.os.SystemClock.elapsedRealtime() - began}")
                Snapshot(
                    at = now,
                    result = result,
                    days = days.values.sortedByDescending { it.report.date },
                    today = today,
                    dataFrom = events.firstOrNull()?.time,
                    health = hc,
                    healthFresh = fresh != null,
                    installedAt = store.firstRun(),
                )
            } catch (t: Throwable) {
                // Class name only: a message could carry a path or a package name into the problem report.
                store.logRun(source, false, t.javaClass.simpleName)
                throw t
            }
        }
    }

    /** Monday..Sunday lived time for the widget bars (D46); future days are null. */
    private class WidgetWeek(val days: List<Long?>, val todayIndex: Int)

    private fun widgetWeek(days: Map<java.time.LocalDate, LedgerDay>, today: DayReport): WidgetWeek {
        val monday = today.date.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY))
        val values = (0..6).map { i ->
            val date = monday.plusDays(i.toLong())
            if (date == today.date) today.lived else days[date]?.report?.lived
        }
        return WidgetWeek(values, (today.date.dayOfWeek.value - 1))
    }

    companion object {
        private const val HEALTH_TIMEOUT_MS = 10_000L
        @Volatile private var instance: Repository? = null

        fun get(context: Context): Repository =
            instance ?: synchronized(this) { instance ?: Repository(context.applicationContext).also { instance = it } }
    }
}
