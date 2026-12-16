package app.serenas.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import app.serenas.R
import app.serenas.ui.MainActivity
import app.serenas.ui.formatDuration

/** Shared behavior: the content is drawn for the exact widget size, so a resize needs a redraw. */
abstract class BaseWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // Show the last known values at once, then recalculate (a new widget, or after a reboot).
        WidgetUpdater.redraw(context)
        WakeRefresh.schedule(context)
        // Every provider gets its own update after a reboot or an app update: refresh once.
        val now = android.os.SystemClock.elapsedRealtime()
        if (lastRefresh != 0L && now - lastRefresh in 0 until DEDUP_MS) return
        lastRefresh = now
        WakeRefresh.refreshAsync(goAsync(), context, SOURCE)
    }

    private companion object {
        const val SOURCE = "widget"
        const val DEDUP_MS = 30_000L
        @Volatile var lastRefresh = 0L
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        WidgetUpdater.redraw(context)
    }
}

// One provider per entry in the widget picker (D57). The size is only a default:
// after a resize every widget switches to the composition that fits.
// The first two names must stay: widgets already placed on the home screen refer to them.
class LivedWidgetProvider : BaseWidgetProvider()
class PaceWidgetProvider : BaseWidgetProvider()
class WeekRowWidgetProvider : BaseWidgetProvider()
class WeekSquareWidgetProvider : BaseWidgetProvider()
class PaceRowWidgetProvider : BaseWidgetProvider()
class PaceSquareWidgetProvider : BaseWidgetProvider()
class TodayWidgetProvider : BaseWidgetProvider()
class OverviewWidgetProvider : BaseWidgetProvider()

enum class WidgetKind { TODAY, WEEK, PACE, OVERVIEW }

/** Picker entries; [size] (dp) is the default size on a 4-column grid, used for previews. */
enum class WidgetEntry(val kind: WidgetKind, val provider: Class<out AppWidgetProvider>, val size: SizeF) {
    PACE_ROW(WidgetKind.PACE, PaceRowWidgetProvider::class.java, SizeF(401f, 97f)),
    WEEK_ROW(WidgetKind.WEEK, WeekRowWidgetProvider::class.java, SizeF(401f, 97f)),
    PACE_WIDE(WidgetKind.PACE, PaceWidgetProvider::class.java, SizeF(401f, 219f)),
    WEEK_WIDE(WidgetKind.WEEK, LivedWidgetProvider::class.java, SizeF(401f, 219f)),
    PACE_SQUARE(WidgetKind.PACE, PaceSquareWidgetProvider::class.java, SizeF(190f, 219f)),
    WEEK_SQUARE(WidgetKind.WEEK, WeekSquareWidgetProvider::class.java, SizeF(190f, 219f)),
    TODAY(WidgetKind.TODAY, TodayWidgetProvider::class.java, SizeF(190f, 97f)),
    OVERVIEW(WidgetKind.OVERVIEW, OverviewWidgetProvider::class.java, SizeF(401f, 341f)),
}

/** Everything the widgets show; kept in preferences so a redraw needs no calculation. */
data class WidgetData(
    val at: Long,
    val today: Long?,
    /** Monday..Sunday lived time; null means no data (future day). */
    val week: List<Long?>,
    val todayIndex: Int,
    /** Average of the previous calendar week: the dashed line (D85). */
    val weekAverage: Long?,
    val usualSoFar: Long?,
    /** Cumulative lived time in equal steps, see [app.serenas.core.Pace]. */
    val usualCurve: List<Long>,
    val todayCurve: List<Long>,
    val dayStart: Long,
) {
    fun save(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong("at", at)
            .putLong("today", today ?: -1)
            .putString("week", week.joinToString(",") { it?.toString().orEmpty() })
            .putInt("todayIndex", todayIndex)
            .putLong("weekAverage", weekAverage ?: -1)
            .putLong("usualSoFar", usualSoFar ?: -1)
            .putString("usualCurve", usualCurve.joinToString(","))
            .putString("todayCurve", todayCurve.joinToString(","))
            .putLong("dayStart", dayStart)
            .apply()
    }

    companion object {
        private const val PREFS = "widget2"

        fun load(context: Context): WidgetData? {
            val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // "dayStart" is missing in data saved by older versions: wait for the next refresh.
            if (!p.contains("dayStart")) return null
            fun opt(key: String) = p.getLong(key, -1).takeIf { it >= 0 }
            fun curve(key: String) = p.getString(key, null).orEmpty().split(',').mapNotNull { it.toLongOrNull() }
            return WidgetData(
                at = p.getLong("at", 0),
                today = opt("today"),
                week = p.getString("week", null).orEmpty().split(',').map { it.toLongOrNull() },
                todayIndex = p.getInt("todayIndex", 0),
                weekAverage = opt("weekAverage"),
                usualSoFar = opt("usualSoFar"),
                usualCurve = curve("usualCurve"),
                todayCurve = curve("todayCurve"),
                dayStart = p.getLong("dayStart", 0),
            )
        }
    }
}

object WidgetUpdater {
    /** Portrait and landscape; every size carries its own bitmap. */
    private const val MAX_SIZES = 2

    fun update(context: Context, data: WidgetData) {
        data.save(context)
        draw(context, data)
    }

    fun redraw(context: Context) = draw(context, WidgetData.load(context))

    /**
     * Draws the stored data as of [time] without reading anything: the lived time has not grown
     * while the screen was on, only the "now" point and the usual-so-far value move (D81).
     */
    fun redrawAt(context: Context, time: Long) {
        val data = WidgetData.load(context) ?: return
        if (time <= data.at) return
        val step = ((time - data.dayStart) / app.serenas.core.PaceCalc.STEP_MS).toInt()
        draw(context, data.copy(at = time, usualSoFar = data.usualCurve.getOrNull(step) ?: data.usualSoFar))
    }

    /** Same views as on the home screen, for the in-app preview. */
    fun preview(context: Context, kind: WidgetKind, size: SizeF): RemoteViews =
        build(context, kind, WidgetData.load(context), size)

    private fun draw(context: Context, data: WidgetData?) {
        val manager = AppWidgetManager.getInstance(context)
        for (entry in WidgetEntry.entries) {
            for (id in manager.getAppWidgetIds(ComponentName(context, entry.provider))) {
                val sizes = sizes(manager.getAppWidgetOptions(id)).ifEmpty { listOf(entry.size) }
                val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    RemoteViews(sizes.associateWith { build(context, entry.kind, data, it) })
                } else build(context, entry.kind, data, sizes.first())
                manager.updateAppWidget(id, views)
            }
        }
    }

    /** Actual sizes reported by the launcher (dp); empty when it reports none. */
    private fun sizes(options: Bundle): List<SizeF> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val exact = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                .orEmpty().filter { it.width > 0 && it.height > 0 }.distinct().take(MAX_SIZES)
            if (exact.isNotEmpty()) return exact
        }
        // Portrait: the minimum width goes with the maximum height.
        val w = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        val h = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
        return if (w > 0 && h > 0) listOf(SizeF(w.toFloat(), h.toFloat())) else emptyList()
    }

    private fun build(context: Context, kind: WidgetKind, data: WidgetData?, size: SizeF): RemoteViews {
        // Android rejects an update whose bitmaps exceed 1.5 screens in total (4 bytes per pixel);
        // two one-byte layers for two sizes stay well below that.
        val screen = context.resources.displayMetrics.let { it.widthPixels * it.heightPixels }
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return RemoteViews(context.packageName, R.layout.widget).apply {
            val layers = WidgetRenderer.draw(context, kind, data, size, maxPixels = screen / 10 * 6)
            setImageViewBitmap(R.id.widget_ink, layers.ink)
            setImageViewBitmap(R.id.widget_accent, layers.accent)
            setContentDescription(android.R.id.background, description(context, kind, data))
            setOnClickPendingIntent(android.R.id.background, open)
        }
    }

    /** The content is a picture, so the numbers are spelled out for screen readers. */
    private fun description(context: Context, kind: WidgetKind, data: WidgetData?): String {
        val today = data?.today?.let { formatDuration(context, it) } ?: context.getString(R.string.widget_empty)
        val average = data?.weekAverage?.takeIf { kind == WidgetKind.WEEK || kind == WidgetKind.OVERVIEW }
        val usual = data?.usualSoFar?.takeIf { kind == WidgetKind.PACE || kind == WidgetKind.OVERVIEW }
        return listOfNotNull(
            context.getString(R.string.widget_label) + " " + today,
            usual?.let { context.getString(R.string.widget_usual, formatDuration(context, it)) },
            average?.let { context.getString(R.string.widget_average, formatDuration(context, it)) },
        ).joinToString(", ")
    }
}
