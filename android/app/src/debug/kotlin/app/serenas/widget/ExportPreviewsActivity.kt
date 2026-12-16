package app.serenas.widget

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.util.SizeF
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Debug builds only: renders every widget with sample data into files/previews. Files named
 * widget_preview_* are the pictures for the widget picker (res/drawable-nodpi), the rest
 * cover edge cases for a visual check. See android/update-widget-previews.sh.
 */
class ExportPreviewsActivity : Activity() {
    private val hour = 3_600_000L

    /** Surface, ink and accent, as in res/values and res/values-night colors.xml. */
    private val LIGHT = intArrayOf(0xFFF3ECDF.toInt(), 0xFF2B2622.toInt(), 0xFF53712F.toInt())
    private val DARK = intArrayOf(0xFF1F1B17.toInt(), 0xFFF3ECDF.toInt(), 0xFF8FAE69.toInt())
    private val minute = 60_000L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dir = File(filesDir, "previews").apply { deleteRecursively(); mkdirs() }
        val ahead = sample(aheadOfUsual = true)
        for (e in WidgetEntry.entries) {
            save(dir, "widget_preview_${e.name.lowercase()}", e.kind, ahead, e.size)
            save(dir, "check_behind_${e.name.lowercase()}", e.kind, sample(aheadOfUsual = false), e.size)
        }
        val cases = mapOf(
            "long" to ahead.copy(today = 12 * hour + 38 * minute, week = ahead.week.map { it?.plus(5 * hour) }),
            "first_day" to ahead.copy(week = listOf(2 * hour) + List(6) { null }, todayIndex = 0, weekAverage = null, usualSoFar = null, usualCurve = emptyList()),
            "night" to ahead.copy(at = ahead.dayStart + 10 * minute, today = 0L, todayCurve = listOf(0L)),
            "empty" to null,
        )
        for ((name, data) in cases) {
            for (e in WidgetEntry.entries) save(dir, "check_${name}_${e.name.lowercase()}", e.kind, data, e.size)
        }
        for (kind in listOf(WidgetKind.WEEK, WidgetKind.PACE)) {
            save(dir, "check_3x1_${kind.name.lowercase()}", kind, ahead, SizeF(295f, 97f))
        }
        File(dir, "done").createNewFile()
        finish()
    }

    private fun save(dir: File, name: String, kind: WidgetKind, data: WidgetData?, size: SizeF) {
        // Two pixels per dp is enough for the picker.
        val layers = WidgetRenderer.draw(this, kind, data, size, maxPixels = (size.width * size.height * 4).toInt())
        // The picker layouts tint white masks, as the widget itself does.
        png(File(dir, "${name}_ink.png"), layers.ink)
        png(File(dir, "${name}_accent.png"), layers.accent)
        // Composite for a visual check in both themes.
        for ((suffix, colors) in listOf("light" to LIGHT, "dark" to DARK)) {
            val out = Bitmap.createBitmap(layers.ink.width, layers.ink.height, Bitmap.Config.ARGB_8888)
            Canvas(out).apply {
                drawColor(colors[0])
                drawBitmap(layers.accent, 0f, 0f, Paint().apply { color = colors[2] })
                drawBitmap(layers.ink, 0f, 0f, Paint().apply { color = colors[1] })
            }
            File(dir, "check_${suffix}_$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    private fun png(file: File, mask: Bitmap) {
        val white = Bitmap.createBitmap(mask.width, mask.height, Bitmap.Config.ARGB_8888)
        Canvas(white).drawBitmap(mask, 0f, 0f, Paint().apply { color = Color.WHITE })
        file.outputStream().use { white.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Thursday, 18:10. */
    private fun sample(aheadOfUsual: Boolean): WidgetData {
        val start = LocalDate.of(2026, 11, 26).atTime(LocalTime.of(4, 0)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // Lived minutes in each hour from 04:00.
        val usual = listOf(0, 0, 0, 0, 14, 22, 28, 26, 24, 30, 28, 22, 26, 34, 38, 36, 30, 28, 26, 22, 16, 8, 0, 0)
        val today = if (aheadOfUsual) listOf(0, 0, 0, 0, 20, 36, 42, 18, 30, 48, 40, 22, 35, 46) else listOf(0, 0, 0, 0, 0, 6, 28, 30, 10, 14, 32, 20, 12, 8)
        fun curve(minutes: List<Int>): List<Long> {
            val out = arrayListOf(0L)
            for (m in minutes) repeat(2) { out += out.last() + m * minute / 2 }
            return out
        }
        val todayCurve = curve(today)
        val now = todayCurve.last() + 5 * minute
        val usualCurve = curve(usual)
        return WidgetData(
            at = start + 14 * hour + 10 * minute,
            today = now,
            week = listOf(7 * hour + 40 * minute, 9 * hour + 10 * minute, 8 * hour + 5 * minute, now, null, null, null),
            todayIndex = 3,
            weekAverage = 8 * hour + 18 * minute,
            usualSoFar = usualCurve[28],
            usualCurve = usualCurve,
            todayCurve = todayCurve,
            dayStart = start,
        )
    }
}
