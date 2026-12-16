package app.serenas.ui

import app.serenas.core.DayReport
import app.serenas.core.Interval
import app.serenas.core.Kind
import app.serenas.core.LedgerDay
import app.serenas.core.Result
import app.serenas.core.Segment
import app.serenas.core.SleepBlock
import app.serenas.data.HealthData
import app.serenas.data.Snapshot
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.random.Random

/**
 * Made-up data for marketing screenshots: three weeks of plausible days built from simple
 * day plans. Nothing here comes from a real phone.
 */
object MockData {
    val zone: ZoneId = ZoneId.of("Europe/Kyiv")
    private const val MIN = 60_000L

    /** Last day of the data; "now" is late in its evening. */
    val today: LocalDate = LocalDate.of(2026, 12, 13) // a Sunday
    val now: Long = today.atTime(LocalTime.of(22, 40)).atZone(zone).toInstant().toEpochMilli()
    private val firstDay: LocalDate = today.minusDays(20) // Monday three weeks back

    /** A piece of a day plan: a single kind, or a stretch of phone use broken by short pauses. */
    private sealed interface Part { val minutes: Int }
    private data class Run(val kind: Kind, override val minutes: Int) : Part
    private data class Mixed(override val minutes: Int, val phoneShare: Double) : Part

    private fun dayStart(date: LocalDate): Long = date.atTime(4, 0).atZone(zone).toInstant().toEpochMilli()

    /** Phone load per weekday (1.0 is about 4 h of phone); earlier weeks a little heavier. */
    private val load = mapOf(1 to 1.4, 2 to 0.9, 3 to 1.9, 4 to 0.8, 5 to 1.7, 6 to 0.85, 7 to 1.2)

    private fun plan(date: LocalDate, r: Random): List<Part> {
        fun v(base: Int, spread: Int) = base + r.nextInt(-spread, spread + 1)
        val weekend = date.dayOfWeek.value >= 6
        val weeksAgo = java.time.temporal.ChronoUnit.WEEKS.between(date, today)
        val f = load.getValue(date.dayOfWeek.value) * (1 + 0.25 * weeksAgo) * (1 + r.nextDouble(-0.1, 0.1))
        fun m(base: Int, spread: Int) = (v(base, spread) * f).toInt()
        val wake = if (weekend) v(270, 30) else v(195, 20)
        val workout = date.dayOfWeek.value in setOf(2, 4, 6) || date == today
        val parts = mutableListOf<Part>(
            Run(Kind.SLEEP, wake),
            Mixed(m(35, 10), 0.6),
            Run(Kind.JUST_LIVED, 55),
            // A short look at the phone, so the next activity reads as its own stretch.
            Mixed(m(12, 4), 0.7),
        )
        // On weekends: a workout with music after it; on weekdays: a podcast on the way.
        if (workout && weekend) parts += listOf(Run(Kind.WORKOUT, v(70, 10)), Run(Kind.AUDIO, v(25, 5)))
        else parts += Run(Kind.AUDIO, v(35, 10))
        parts += listOf(
            Mixed(m(55, 15), 0.55),
            Run(Kind.JUST_LIVED, 130),
            Run(Kind.CALL, v(25, 10)),
            Mixed(m(50, 15), 0.7),
            Run(Kind.JUST_LIVED, 100),
            Mixed(m(45, 15), 0.6),
        )
        if (workout && !weekend) parts += Run(Kind.WORKOUT, v(60, 10))
        parts += listOf(
            Run(Kind.JUST_LIVED, 90),
            Mixed(m(50, 20), 0.5),
            Run(if (date.dayOfWeek.value == 6) Kind.DEVICE_OFF else Kind.JUST_LIVED, 75),
            Mixed(m(85, 25), 0.8),
            Run(Kind.AUDIO, v(30, 10)),
        )
        if (weekend) parts += Run(Kind.CALL, v(20, 5))
        parts += Mixed(m(30, 10), 0.85)

        // Stretches without the screen take whatever is left until bedtime.
        val bedtime = if (weekend) v(1215, 20) else v(1170, 20)
        val free = parts.filter { it is Run && it.kind in FLEX }
        val fixed = parts.sumOf { it.minutes } - free.sumOf { it.minutes }
        val scale = (bedtime - fixed).toDouble() / free.sumOf { it.minutes }
        return parts.map { if (it is Run && it.kind in FLEX) it.copy(minutes = maxOf(20, (it.minutes * scale).toInt())) else it }
    }

    private val FLEX = setOf(Kind.JUST_LIVED, Kind.DEVICE_OFF)

    /** Segments of one day, 04:00 to 04:00; the last sleep fills the rest of the day. */
    private fun segments(date: LocalDate, r: Random): List<Segment> {
        val start = dayStart(date)
        val end = dayStart(date.plusDays(1))
        val out = ArrayList<Segment>()
        var t = start
        fun add(kind: Kind, ms: Long) {
            if (ms <= 0) return
            out += Segment(t, t + ms, kind)
            t += ms
        }
        for (p in plan(date, r)) when (p) {
            is Run -> add(p.kind, p.minutes * MIN)
            is Mixed -> {
                // Phone use in short bursts with pauses under the 15 min that would make them a block of their own.
                val stop = t + p.minutes * MIN
                while (t < stop) {
                    val phone = (r.nextInt(3, 10) * MIN * p.phoneShare / 0.6).toLong()
                    add(Kind.PHONE, minOf(phone, stop - t))
                    val pause = (r.nextInt(2, 8) * MIN * (1 - p.phoneShare) / 0.4).toLong()
                    add(Kind.JUST_LIVED, minOf(pause, stop - t))
                }
            }
        }
        add(Kind.SLEEP, end - t)
        return out
    }

    private fun report(date: LocalDate, segs: List<Segment>, complete: Boolean): DayReport {
        val byKind = HashMap<Kind, Long>()
        segs.forEach { byKind.merge(it.kind, it.duration, Long::plus) }
        var longest = 0L
        var run = 0L
        for (s in segs) {
            run = if (s.kind.lived) run + s.duration else 0L
            longest = maxOf(longest, run)
        }
        return DayReport(date, dayStart(date), dayStart(date.plusDays(1)), complete, byKind, longest, sleepFromHealthConnect = true)
    }

    fun snapshot(): Snapshot {
        val r = Random(20261213)
        val all = ArrayList<Segment>()
        val reports = ArrayList<DayReport>()
        var d = firstDay
        while (!d.isAfter(today)) {
            var segs = segments(d, r)
            val complete = d != today
            if (!complete) segs = segs.filter { it.start < now }.map { if (it.end > now) it.copy(end = now) else it }
            all += segs
            reports += report(d, segs, complete)
            d = d.plusDays(1)
        }
        val sleep = all.filter { it.kind == Kind.SLEEP }
        val todayReport = reports.last()
        return Snapshot(
            at = now,
            result = Result(all, reports, sleep.map { SleepBlock(it.start, it.end, estimated = false) }),
            days = reports.map { LedgerDay(it, final = now - it.end > 3 * 24 * 3_600_000L) }.sortedByDescending { it.report.date },
            today = todayReport,
            dataFrom = all.first().start,
            health = HealthData(sleep.map { Interval(it.start, it.end) }, emptyList(), now),
            healthFresh = true,
            installedAt = dayStart(firstDay),
        )
    }
}
