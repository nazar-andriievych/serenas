package app.serenas.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.SizeF
import app.serenas.R
import app.serenas.core.PaceCalc
import app.serenas.ui.formatDuration
import java.time.Instant
import java.time.ZoneId
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The widget content as two alpha masks; the layout tints them with theme colors, so a theme switch needs no redraw. */
class WidgetLayers(val ink: Bitmap, val accent: Bitmap)

/**
 * Draws the whole widget content for its exact size (D57); the background is a separate drawable.
 * Text, grid, the usual line and other days go to the ink layer; today (bar, line) to the accent layer (D65).
 * Every format has its own composition instead of a cropped big one:
 * one row - number on the left, chart on the right; narrow - number above a small chart;
 * wide - number above a chart with an hour axis; tall overview - both charts.
 * The dashed line (usual day, or last week on week charts, D85) carries no label: it reads by itself (D79). All units are dp.
 */
object WidgetRenderer {
    private const val HOUR = 3_600_000L
    private const val DAY = 24 * HOUR
    private const val MIN_ACTIVE = 5 * 60_000L

    // Only the alpha matters: the layers are tinted in the layout.
    private const val WHITE = 0xFFFFFFFF.toInt()
    private const val MUTED = 0xB3FFFFFF.toInt()
    /** Other days are faint ink, which reads as sand on both widget backgrounds. */
    private const val OTHER_DAY = 0x29FFFFFF
    private const val GRID = 0x24FFFFFF

    private const val CAPTION_GAP = 12f
    private const val PADDING = 16f

    /** The week scale is at least this, so that a short Monday morning does not look like a full day. */
    private const val MIN_WEEK_SCALE = 6 * HOUR

    /** Below this height there is room for one row only. */
    private const val ROW_HEIGHT = 130f

    /** Below this width a chart does not fit next to the number, and an axis takes too much space. */
    private const val NARROW_WIDTH = 260f

    /** From this height the overview shows both charts. */
    private const val TALL_HEIGHT = 280f

    /** [maxPixels] limits each layer; a layer takes one byte per pixel. */
    fun draw(context: Context, kind: WidgetKind, data: WidgetData?, size: SizeF, maxPixels: Int): WidgetLayers {
        val density = context.resources.displayMetrics.density
        val scale = min(density, sqrt(maxPixels / (size.width * size.height)))
        fun layer() = Bitmap.createBitmap(
            (size.width * scale).roundToInt().coerceAtLeast(1),
            (size.height * scale).roundToInt().coerceAtLeast(1),
            Bitmap.Config.ALPHA_8,
        )
        val layers = WidgetLayers(layer(), layer())
        Painter(context, Canvas(layers.ink).apply { scale(scale, scale) }, Canvas(layers.accent).apply { scale(scale, scale) }, data)
            .widget(kind, size.width, size.height)
        return layers
    }

    private class Painter(
        private val context: Context,
        private val c: Canvas,
        private val accent: Canvas,
        private val data: WidgetData?,
    ) {
        private val fontScale = context.resources.configuration.fontScale.coerceIn(0.85f, 1.2f)
        private val value = data?.today?.let { formatDuration(context, it) } ?: context.getString(R.string.widget_empty)
        private val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = MUTED
            style = Paint.Style.STROKE
            strokeWidth = 2f
            pathEffect = DashPathEffect(floatArrayOf(5f, 4f), 0f)
        }

        private fun text(size: Float, color: Int = MUTED, bold: Boolean = false) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            textSize = size * fontScale
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

        /** Shrinks [paint] until [s] fits into [width]. */
        private fun fit(s: String, paint: Paint, width: Float): Paint {
            val w = paint.measureText(s)
            if (w > width) paint.textSize *= width / w
            return paint
        }

        private fun capHeight(p: Paint) = p.textSize * 0.71f

        // ---------------- Compositions ----------------

        fun widget(kind: WidgetKind, w: Float, h: Float) {
            val narrow = w < NARROW_WIDTH
            // One padding on every side and in every format, as with the system widget radius.
            val area = RectF(PADDING, PADDING, w - PADDING, h - PADDING)
            if (data == null) {
                // No data yet (just installed or no permission): a lone dash looks like a loading error.
                val hint = context.getString(R.string.widget_hint)
                val paint = fit(hint, text(16f, WHITE), area.width())
                c.drawText(hint, area.centerX() - paint.measureText(hint) / 2, area.centerY() + capHeight(paint) / 2, paint)
                return
            }
            when {
                kind == WidgetKind.TODAY || (h < ROW_HEIGHT && narrow) -> number(area, center = true)
                h < ROW_HEIGHT -> row(kind, area)
                else -> {
                    val below = number(area, center = false)
                    val rest = RectF(area.left, below + 12f, area.right, area.bottom)
                    when {
                        kind == WidgetKind.OVERVIEW && h >= TALL_HEIGHT -> {
                            val half = (rest.height() - 18f) / 2
                            val top = RectF(rest.left, rest.top, rest.right, rest.top + half)
                            val bottom = RectF(rest.left, rest.bottom - half, rest.right, rest.bottom)
                            // Both charts on one grid step, so the hour numbers on the right read alike.
                            minStep = maxOf(stepOf(WidgetKind.PACE, top, narrow), stepOf(WidgetKind.WEEK, bottom, narrow))
                            chart(WidgetKind.PACE, top, narrow)
                            chart(WidgetKind.WEEK, bottom, narrow)
                        }
                        else -> chart(kind, rest, narrow)
                    }
                }
            }
        }

        /** The smallest grid step a chart may take; the overview raises it to share one step. */
        private var minStep = 0L
        private var measureOnly = false
        private var lastStep = 0L

        /** The grid step [chart] would choose, without drawing. */
        private fun stepOf(kind: WidgetKind, r: RectF, small: Boolean): Long {
            measureOnly = true
            lastStep = 0L
            try { chart(kind, r, small) } finally { measureOnly = false }
            return lastStep
        }

        private fun chart(kind: WidgetKind, r: RectF, small: Boolean, row: Boolean = false) {
            if (data == null) return
            if (kind == WidgetKind.WEEK) week(data, r, small, row) else pace(data, r, small)
        }

        /** Today's number with a short caption; returns the bottom of the block. */
        private fun number(r: RectF, center: Boolean): Float {
            val big = fit(value, text(28f, WHITE, bold = true), r.width())
            // The caption says what the number is in every format, with a chart or without.
            val caption = context.getString(R.string.widget_caption)
            val small = fit(caption, text(13f), r.width())
            if (!center) {
                val base = r.top + capHeight(big) + 2f
                c.drawText(value, r.left, base, big)
                c.drawText(caption, r.left, base + CAPTION_GAP + capHeight(small), small)
                return base + CAPTION_GAP + capHeight(small)
            }
            val total = capHeight(big) + CAPTION_GAP + capHeight(small)
            val base = r.centerY() - total / 2 + capHeight(big)
            c.drawText(value, r.left, base, big)
            c.drawText(caption, r.left, base + CAPTION_GAP + capHeight(small), small)
            return base + CAPTION_GAP + capHeight(small)
        }

        /** 3x1, 4x1 and wider: the number on the left, a chart on the right. */
        private fun row(kind: WidgetKind, r: RectF) {
            val numberWidth = text(28f, bold = true).measureText(value).coerceAtLeast(120f).coerceAtMost(r.width() * 0.45f)
            number(RectF(r.left, r.top, r.left + numberWidth, r.bottom), center = true)
            chart(kind, RectF(r.left + numberWidth + 20f, r.top, r.right, r.bottom), small = true, row = true)
        }

        // ---------------- Charts ----------------

        private inner class Plot(val area: RectF, val max: Long, minGap: Float) {
            val step: Long = listOf(2, 4, 6, 8, 12).map { it * HOUR }.filter { it >= minStep }
                .firstOrNull { area.height() * it / max.coerceAtLeast(1L) >= minGap } ?: (12 * HOUR)

            // End on a grid line only when it is close, otherwise the space above the data is wasted.
            val scale: Long = ((max + step - 1) / step * step).coerceAtLeast(step)
                .let { if (max < step || it <= max * 115 / 100) it else max * 105 / 100 }

            fun y(v: Long) = area.bottom - area.height() * v / scale

            /** Grid with hour numbers in the right gutter. */
            fun grid(labelRight: Float, paint: Paint) {
                val line = Paint().apply { color = GRID; strokeWidth = 1f }
                for (v in 0L..scale step step) {
                    c.drawLine(area.left, y(v), area.right, y(v), line)
                    if (v == 0L) continue
                    val s = (v / HOUR).toString()
                    c.drawText(s, labelRight - paint.measureText(s), y(v) + capHeight(paint) / 2, paint)
                }
            }
        }

        private fun below(s: String, center: Float, r: RectF, paint: Paint) {
            val w = paint.measureText(s)
            c.drawText(s, (center - w / 2).coerceIn(r.left, (r.right - w).coerceAtLeast(r.left)), r.bottom, paint)
        }

        /**
         * Today is solid and the other days are lighter, as on the main screen (D52).
         * Wide: an hour axis and the average line. Small: whole hours above the bars instead of the axis,
         * and the average line only when there is height for it: in one row it would run through the hours (D84).
         */
        private fun week(data: WidgetData, r: RectF, small: Boolean, row: Boolean) {
            val names = context.resources.getStringArray(R.array.weekdays_short)
            val textSize = if (small) 11f else 13f
            val normal = text(textSize)
            val strong = text(textSize, WHITE, bold = true)
            val average = data.weekAverage?.takeIf { !row && it > 0 }
            val gutter = if (small) 0f else normal.measureText("12") + 8f
            val top = if (small) capHeight(normal) + 4f else capHeight(normal) / 2 + 1f
            val area = RectF(r.left, r.top + top, r.right - gutter, r.bottom - capHeight(normal) - 8f)
            if (area.height() <= 0 || area.width() <= 0) return
            val max = maxOf(data.week.filterNotNull().maxOrNull() ?: 0L, average ?: 0L, MIN_WEEK_SCALE)
            val plot = Plot(area, max, minGap = 26f)
            lastStep = plot.step
            if (measureOnly) return
            // Without an axis the tallest bar can take all the height.
            fun y(v: Long) = if (small) area.bottom - area.height() * v / max.coerceAtLeast(1L) else plot.y(v)
            if (!small) plot.grid(r.right, normal)
            // Hours above the bars are drawn last, over the dashed line.
            val hourLabels = mutableListOf<() -> Unit>()

            val slot = area.width() / 7
            val labels = if (names.maxOf { strong.measureText(it) } + 5f <= slot) names.toList() else names.map { it.take(1) }
            val barW = min(26f, slot * 0.6f)
            // A semicircle on top, flat bottom: the shape of the gnomon in the app icon, as in the app (D67).
            val radius = barW / 2
            val bar = Paint(Paint.ANTI_ALIAS_FLAG)
            for (i in 0 until 7) {
                val cx = area.left + slot * (i + 0.5f)
                val isToday = i == data.todayIndex
                val paint = if (isToday) strong else normal
                val v = data.week.getOrNull(i)
                if (v != null && v > 0) {
                    bar.color = if (isToday) WHITE else OTHER_DAY
                    // At least the semicircle, so a short day is a small dome, not a squashed blob.
                    val topY = min(y(v), area.bottom - radius)
                    val corners = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
                    val rect = RectF(cx - barW / 2, topY, cx + barW / 2, area.bottom)
                    (if (isToday) accent else c).drawPath(Path().apply { addRoundRect(rect, corners, Path.Direction.CW) }, bar)
                    val hours = (v.toDouble() / HOUR).roundToInt()
                    // "0" above a bar would deny the minutes that are there.
                    if (small && hours > 0) hourLabels += {
                        val w = paint.measureText(hours.toString())
                        // A gap in the dashed line around the number.
                        c.drawRect(RectF(cx - w / 2 - 3f, topY - 4f - capHeight(paint) - 3f, cx + w / 2 + 3f, topY - 1f),
                            Paint().apply { blendMode = BlendMode.CLEAR })
                        c.drawText(hours.toString(), cx - paint.measureText(hours.toString()) / 2, topY - 4f, paint)
                    }
                }
                below(labels[i], cx, r, paint)
            }
            if (average != null) {
                val ay = y(average)
                c.drawPath(Path().apply { moveTo(area.left, ay); lineTo(area.right, ay) }, dash)
            }
            hourLabels.forEach { it() }
        }

        /** Cumulative lived time: solid for today up to now, dashed for a usual whole day. */
        private fun pace(data: WidgetData, r: RectF, small: Boolean) {
            val now = (data.at - data.dayStart).coerceIn(0L, DAY)
            val todayPoints = data.todayCurve.mapIndexed { i, v -> i * PaceCalc.STEP_MS to v }.filter { it.first < now } +
                listOfNotNull(data.today?.let { now to it })
            val usualPoints = data.usualCurve.mapIndexed { i, v -> i * PaceCalc.STEP_MS to v }
            val hasUsual = usualPoints.size > 1

            val normal = text(if (small) 11f else 13f)
            val gutter = normal.measureText("12") + 8f
            val top = capHeight(normal) / 2 + 1f
            val area = RectF(r.left, r.top + top, r.right - gutter, r.bottom - capHeight(normal) - 8f)
            if (area.height() <= 0 || area.width() <= 0) return
            val plot = Plot(area, maxOf(data.usualCurve.lastOrNull() ?: 0L, data.today ?: 0L), minGap = if (small) 20f else 26f)
            lastStep = plot.step
            if (measureOnly) return
            plot.grid(r.right, normal)

            // Skip the night: start at the last even hour before either line leaves zero.
            val active = data.usualCurve.indices.firstOrNull { i ->
                data.usualCurve[i] >= MIN_ACTIVE || (data.todayCurve.getOrNull(i) ?: 0L) >= MIN_ACTIVE
            } ?: 0
            val from = min((active - 1).coerceAtLeast(0) * PaceCalc.STEP_MS, now) / (2 * HOUR) * (2 * HOUR)
            // Lines start half a label in, so the first hour sits centred under its tick like the others.
            val inset = normal.measureText("00") / 2
            fun x(t: Long) = area.left + inset + (area.width() - inset) * (t - from) / (DAY - from)

            val labelStep = if (area.width() * (4 * HOUR) / (DAY - from) >= 30f) 4 * HOUR else 8 * HOUR
            for (t in from until DAY step labelStep) {
                val hour = Instant.ofEpochMilli(data.dayStart + t).atZone(ZoneId.systemDefault()).hour
                below("%02d".format(hour), x(t), r, normal)
            }

            fun line(points: List<Pair<Long, Long>>) = Path().apply {
                points.filter { it.first >= from }.forEachIndexed { i, (t, v) ->
                    if (i == 0) moveTo(x(t), plot.y(v)) else lineTo(x(t), plot.y(v))
                }
            }
            if (todayPoints.size > 1) {
                val fill = line(todayPoints).apply {
                    lineTo(x(now), area.bottom)
                    lineTo(x(from), area.bottom)
                    close()
                }
                accent.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(0f, area.top, 0f, area.bottom, 0x66FFFFFF, 0x14FFFFFF, Shader.TileMode.CLAMP)
                })
            }
            if (hasUsual) {
                c.drawPath(line(usualPoints), dash)
            }
            if (todayPoints.size > 1) {
                accent.drawPath(line(todayPoints), Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = WHITE
                    style = Paint.Style.STROKE
                    strokeWidth = if (small) 2.5f else 3.5f
                    strokeJoin = Paint.Join.ROUND
                    strokeCap = Paint.Cap.ROUND
                })
            }
            todayPoints.lastOrNull()?.let { (t, v) ->
                accent.drawCircle(x(t), plot.y(v), if (small) 4f else 5.5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
            }
        }
    }
}
