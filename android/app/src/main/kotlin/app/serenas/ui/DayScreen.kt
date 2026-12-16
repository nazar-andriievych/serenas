package app.serenas.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.serenas.R
import app.serenas.core.DayReport
import app.serenas.core.Kind
import app.serenas.core.minuteShares
import app.serenas.core.Segment
import app.serenas.core.Timeline
import app.serenas.core.TimelineBlock
import app.serenas.data.Snapshot
import java.time.Instant
import java.time.ZoneId

@Composable
fun DayScreen(day: DayReport, snapshot: Snapshot, actions: Actions) {
    val segments = snapshot.result.segments
        .filter { it.end > day.start && it.start < day.end }
        .map { Segment(maxOf(it.start, day.start), minOf(it.end, day.end), it.kind) }
    val status = if (snapshot.today?.date == day.date) stringResource(R.string.day_in_progress) else null
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    LazyColumn(
        contentPadding = PaddingValues(start = ScreenPadding, end = ScreenPadding, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Today is named as on the main screen; "ongoing" is told once, in the last timeline row (D75).
        item {
            TopBar(
                if (status != null) stringResource(R.string.today_date, formatDayMonth(day.date)) else formatLongDate(day.date),
                onBack = actions::back,
            )
        }

        item {
            SectionCard(null) {
                Text(duration(day.lived), style = MaterialTheme.typography.displaySmall)
                Text(stringResource(R.string.day_caption), style = MaterialTheme.typography.bodyMedium, color = muted)
                if (segments.isNotEmpty()) {
                    Spacer(Modifier.height(20.dp))
                    Text(stringResource(R.string.by_hour_title), style = CardLabel)
                    Spacer(Modifier.height(8.dp))
                    HourChart(segments, day.start, day.end, day)
                    Spacer(Modifier.height(8.dp))
                    HourLegend()
                }
            }
        }

        item {
            // D6 + design interviews: phone time is there for those who want it, one tap away.
            var showPhone by rememberSaveable(day.date) { mutableStateOf(false) }
            val toggle = stringResource(if (showPhone) R.string.phone_hide else R.string.phone_show)
            SectionCard(
                stringResource(if (status != null) R.string.breakdown_title_today else R.string.breakdown_title),
                footer = { CardAction(toggle, { showPhone = !showPhone }) },
            ) {
                // Whole minutes that add up to the headline number, so the rows never disagree with it.
                val minutes = minuteShares(LIVED_KINDS.map { day.byKind.shownMs(it) })
                LIVED_KINDS.forEachIndexed { i, kind ->
                    if (minutes[i] > 0) LegendRow(kind, duration(minutes[i] * 60_000))
                }
                // Not counted in the headline number: a divider, then dimmed rows.
                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
                SleepRow(day.sleep, day.sleepFromHealthConnect)
                if (showPhone) {
                    for (kind in listOf(Kind.PHONE, Kind.UNKNOWN)) {
                        val ms = day.ms(kind)
                        if (ms >= 60_000) LegendRow(kind, duration(ms), muted = true)
                    }
                }
            }
        }

        item {
            SectionCard(stringResource(R.string.timeline_title)) {
                if (segments.isEmpty()) {
                    Text(stringResource(R.string.timeline_unavailable), style = MaterialTheme.typography.bodyMedium)
                }
                val blocks = Timeline.blocks(segments)
                // D74: rows show only their start (the end is the next row's start). The last row
                // says how it ends in its detail: "until 04:00", or "ongoing" for today (D75).
                val endNote = if (status != null) stringResource(R.string.timeline_ongoing)
                else blocks.lastOrNull()?.let { stringResource(R.string.timeline_until, formatTime(it.end)) }
                for ((i, block) in blocks.withIndex()) BlockRow(block, if (i == blocks.lastIndex) endNote else null)
            }
        }
    }
}

/**
 * D54: 24 columns, one per hour of the day (04:00 to 04:00). Each column is the full hour,
 * stacked from the bottom: without the phone, sleep, phone, no data.
 */
@Composable
private fun HourChart(segments: List<Segment>, start: Long, end: Long, day: DayReport) {
    // Always draw the full day, so that an unfinished day keeps the same scale.
    val dayEnd = start + 24 * 3_600_000L
    val hours = Timeline.hours(segments, start, dayEnd)
    val lived = kindColor(Kind.JUST_LIVED)
    val sleep = sleepColor()
    val phone = kindColor(Kind.PHONE)
    val empty = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
    val measurer = rememberTextMeasurer()
    val zone = ZoneId.systemDefault()

    // Screen readers get the day's totals; the hour by hour picture is for the eye.
    val description = stringResource(
        R.string.a11y_hour_chart, duration(day.lived), duration(day.sleep), duration(day.ms(Kind.PHONE)),
    )
    Canvas(Modifier.fillMaxWidth().height(120.dp).semantics { contentDescription = description }) {
        val labelH = 18.dp.toPx()
        val chartH = size.height - labelH
        val slot = size.width / 24f
        val barW = slot * 0.7f
        val hourMs = 3_600_000f
        for ((i, h) in hours.withIndex()) {
            val x = i * slot + (slot - barW) / 2
            drawRect(empty, Offset(x, 0f), Size(barW, chartH))
            var y = chartH
            fun part(ms: Long, color: androidx.compose.ui.graphics.Color) {
                if (ms <= 0) return
                val ph = chartH * ms / hourMs
                drawRect(color, Offset(x, y - ph), Size(barW, ph))
                y -= ph
            }
            part(Kind.entries.filter { it.lived }.sumOf { h.ms(it) }, lived)
            part(h.ms(Kind.SLEEP), sleep)
            part(h.ms(Kind.PHONE), phone)
            if (i % 4 == 0) {
                val hour = Instant.ofEpochMilli(h.start).atZone(zone).hour
                val t = measurer.measure("%02d".format(hour), labelStyle)
                // Centred under the hour's bar, as the day labels under the week chart.
                val tx = (i * slot + slot / 2 - t.size.width / 2f).coerceAtLeast(0f)
                drawText(t, topLeft = Offset(tx, chartH + 4.dp.toPx()))
            }
        }
    }
}

@Composable
private fun HourLegend() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        for ((color, label) in listOf(
            kindColor(Kind.JUST_LIVED) to R.string.legend_lived,
            sleepColor() to R.string.kind_sleep,
            kindColor(Kind.PHONE) to R.string.kind_phone,
        )) {
            Swatch(color)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
    }
}

/** The kind that took most of a lived block, as the UI groups kinds (D72). */
private const val BAR_DP_PER_MIN = 0.8f
private const val BAR_MAX_DP = 144f
private const val BAR_MAX_DIMMED_DP = 48f

private fun blockMain(block: TimelineBlock): Kind =
    LIVED_KINDS.maxByOrNull { block.byKind.shownMs(it) } ?: Kind.JUST_LIVED

@Composable
private fun BlockRow(block: TimelineBlock, endNote: String? = null) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val (title, value, detail) = when (block.type) {
        TimelineBlock.Type.SLEEP -> Triple(stringResource(R.string.kind_sleep), duration(block.duration), null)
        TimelineBlock.Type.UNKNOWN -> Triple(stringResource(R.string.kind_unknown), duration(block.duration), null)
        TimelineBlock.Type.LIVED -> {
            val main = blockMain(block)
            val others = LIVED_KINDS.filter { it != main && block.byKind.shownMs(it) >= 60_000 }
                .map { stringResource(kindLabel(it)).lowercase() + " " + duration(block.byKind.shownMs(it)) }
            val phone = if (block.ms(Kind.PHONE) > 0) listOf(stringResource(R.string.block_glance, duration(block.ms(Kind.PHONE)))) else emptyList()
            val livedMs = block.byKind.filterKeys { it.lived }.values.sum()
            Triple(stringResource(kindLabel(main)), duration(livedMs), (others + phone).joinToString(" · ").ifEmpty { null })
        }
        TimelineBlock.Type.WITH_PHONE -> {
            // Mixed stretch: both parts spelled out, so neither looks like the whole.
            // Parts split with minuteShares so they add up to the total shown on the right.
            val phoneMs = block.ms(Kind.PHONE)
            val livedMs = block.byKind.filterKeys { it.lived }.values.sum()
            val (phoneMin, livedMin) = minuteShares(listOf(phoneMs, livedMs, block.duration - phoneMs - livedMs))
            fun part(min: Long, raw: Long) = if (min == 0L) raw else min * 60_000L
            // D71: a stretch that is mostly phone is called that, with the short breaks as detail.
            val mostlyPhone = phoneMs >= block.duration * Timeline.MOSTLY_PHONE_SHARE
            val split = if (mostlyPhone) stringResource(R.string.block_breaks, duration(part(livedMin, livedMs)))
            else stringResource(R.string.block_mixed_split, duration(part(phoneMin, phoneMs)), duration(part(livedMin, livedMs)))
            val extras = LIVED_KINDS.filter { it != Kind.JUST_LIVED && block.byKind.shownMs(it) >= 60_000 }
                .map { stringResource(kindLabel(it)).lowercase() + " " + duration(block.byKind.shownMs(it)) }
                .joinToString(", ")
            Triple(
                stringResource(if (mostlyPhone) R.string.kind_phone else R.string.block_mixed),
                duration(block.duration),
                if (extras.isEmpty()) split else split + "\n" + stringResource(R.string.block_mixed_of, extras),
            )
        }
    }
    val detailText = listOfNotNull(detail, endNote).joinToString(" · ").ifEmpty { null }
    val color = when (block.type) {
        TimelineBlock.Type.LIVED -> kindColor(blockMain(block))
        TimelineBlock.Type.SLEEP -> sleepColor()
        else -> kindColor(block.mainKind)
    }
    // Lived stretches carry the row; phone, sleep and gaps are dimmed and smaller, so the
    // eye finds the time without the phone first (D73, like the dimmed rows of D59).
    val lived = block.type == TimelineBlock.Type.LIVED
    val text = if (lived) MaterialTheme.colorScheme.onSurface else muted
    val titleStyle = if (lived) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium
    // D73: the bar grows with the duration, so long stretches stand out. Lived stretches are capped
    // at 3 hours; phone and sleep at 1 hour, so a long night or phone block does not take the screen.
    val barLength = (block.duration / 60_000f * BAR_DP_PER_MIN).coerceAtMost(if (lived) BAR_MAX_DP else BAR_MAX_DIMMED_DP).dp
    Row(
        Modifier.fillMaxWidth().padding(vertical = if (lived) 5.dp else 3.dp)
            .height(IntrinsicSize.Min).heightIn(min = maxOf(barLength, if (lived) 44.dp else 36.dp)),
    ) {
        // Only the start, at the top of the bar, as in a calendar (D74).
        Text(formatTime(block.start), Modifier.width(56.dp), style = MaterialTheme.typography.bodyMedium, color = text)
        // Fixed slot, so text lines up whatever the bar width.
        Box(Modifier.width(6.dp).fillMaxHeight()) {
            Box(Modifier.width(if (lived) 6.dp else 4.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(color))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // A long title may wrap to a second line rather than lose its last word.
                Text(title, Modifier.weight(1f), style = titleStyle, color = text, maxLines = 2)
                Spacer(Modifier.width(8.dp))
                Text(value, style = titleStyle, color = text, maxLines = 1)
            }
            if (detailText != null) Text(detailText, style = MaterialTheme.typography.bodySmall, color = muted)
        }
    }
}
