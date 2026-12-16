package app.serenas.core

import app.serenas.core.EventType.ACTIVITY_PAUSED
import app.serenas.core.EventType.ACTIVITY_RESUMED
import app.serenas.core.EventType.ACTIVITY_STOPPED
import app.serenas.core.EventType.DEVICE_SHUTDOWN
import app.serenas.core.EventType.DEVICE_STARTUP
import app.serenas.core.EventType.FGS_START
import app.serenas.core.EventType.FGS_STOP
import app.serenas.core.EventType.KEYGUARD_HIDDEN
import app.serenas.core.EventType.KEYGUARD_SHOWN
import app.serenas.core.EventType.SCREEN_OFF
import app.serenas.core.EventType.SCREEN_ON
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.TreeSet

/**
 * Computes "lived without the phone".
 *
 * Input: Android usage events, sleep and workouts from Health Connect. Output: a timeline
 * (segments) and per-day summaries. Pure: no side effects, no Android dependencies (D32).
 */
class Calculator(
    private val zone: ZoneId,
    private val rules: Rules = Rules.DEFAULT,
    private val services: ServiceCatalog = ServiceCatalog.NONE,
) {

    fun compute(
        events: List<RawEvent>,
        healthSleep: List<Interval>,
        workouts: List<Workout>,
        until: Long,
    ): Result {
        val ev = events.filter { it.time <= until }.sortedBy { it.time }
        if (ev.isEmpty()) return Result(emptyList(), emptyList(), emptyList())
        val dataStart = ev.first().time
        val workoutIv = merge(workouts.map { Interval(it.start, minOf(it.end, until)) }.filter { it.end > it.start })

        // Pass 1 without sleep: needed to estimate sleep where Health Connect has none (D13).
        val draft = sweep(ev, dataStart, until, emptyList(), workoutIv)
        val sleep = buildSleep(healthSleep, draft, dataStart, until)
        val sleepIv = merge(sleep.map { Interval(it.start, it.end) })

        val segments = sweep(ev, dataStart, until, sleepIv, workoutIv)
        val days = buildDays(segments, sleep, dataStart, until)
        return Result(segments, days, sleep)
    }

    // ---------------- Phone state from events ----------------

    private class Service(val pkg: String, val since: Long)

    private class State {
        var unlocked = false
        var off = false
        var fg: String? = null
        val calls = HashMap<String, Service>()
        val audio = HashMap<String, Service>()
    }

    private fun sweep(
        ev: List<RawEvent>,
        from: Long,
        until: Long,
        sleep: List<Interval>,
        workouts: List<Interval>,
    ): List<Segment> {
        // Without a lock screen, unlocked == screen on.
        val hasKeyguard = ev.any { it.type == KEYGUARD_SHOWN || it.type == KEYGUARD_HIDDEN }
        val unknown = unknownGaps(ev, from)

        val points = TreeSet<Long>()
        points += from
        points += until
        for (e in ev) if (e.time in from..until) points += e.time
        for (iv in sleep + workouts + unknown) {
            if (iv.start in from..until) points += iv.start
            if (iv.end in from..until) points += iv.end
        }

        val st = State()
        val out = ArrayList<Segment>()
        var i = 0
        var prev = Long.MIN_VALUE
        for (b in points) {
            if (prev != Long.MIN_VALUE && b > prev) {
                val a = prev
                while (i < ev.size && ev[i].time <= a) apply(st, ev[i++], hasKeyguard)
                val mid = a + (b - a) / 2
                val kind = classify(st, a, inside(sleep, mid), inside(workouts, mid), inside(unknown, mid))
                val last = out.lastOrNull()
                if (last != null && last.kind == kind && last.end == a) out[out.size - 1] = last.copy(end = b)
                else out += Segment(a, b, kind)
            }
            prev = b
        }
        return out
    }

    /** Startup without a preceding shutdown means a crash; the time before it is unknown (D41). */
    private fun unknownGaps(ev: List<RawEvent>, from: Long): List<Interval> {
        val gaps = ArrayList<Interval>()
        // Until the first screen or lock event the lock state is unknown (seen on 13.11: phone in use).
        val firstScreen = ev.firstOrNull { it.type in SCREEN_TYPES }?.time
        if (firstScreen != null && firstScreen > from) gaps += Interval(from, firstScreen)
        var off = false
        var last = from
        for (e in ev) {
            when (e.type) {
                DEVICE_SHUTDOWN -> off = true
                DEVICE_STARTUP -> {
                    if (!off && e.time > last) gaps += Interval(last, e.time)
                    off = false
                }
            }
            last = e.time
        }
        return gaps
    }

    private fun apply(st: State, e: RawEvent, hasKeyguard: Boolean) {
        when (e.type) {
            SCREEN_ON -> if (!hasKeyguard) st.unlocked = true
            SCREEN_OFF -> st.unlocked = false
            KEYGUARD_HIDDEN -> st.unlocked = true
            KEYGUARD_SHOWN -> st.unlocked = false
            ACTIVITY_RESUMED -> st.fg = e.pkg
            ACTIVITY_PAUSED, ACTIVITY_STOPPED -> if (st.fg == e.pkg) st.fg = null
            FGS_START -> {
                val key = e.pkg + "/" + e.cls
                if (rules.isCallService(e.pkg, e.cls, services)) st.calls[key] = Service(e.pkg, e.time)
                else if (rules.isAudioService(e.pkg, e.cls, services)) st.audio[key] = Service(e.pkg, e.time)
            }
            FGS_STOP -> {
                val key = e.pkg + "/" + e.cls
                st.calls.remove(key)
                st.audio.remove(key)
            }
            DEVICE_SHUTDOWN -> {
                st.off = true
                reset(st)
            }
            DEVICE_STARTUP -> {
                // Do not touch the lock state: Android logs SCREEN_ON, KEYGUARD_SHOWN, KEYGUARD_HIDDEN
                // and DEVICE_STARTUP with the same timestamp, so resetting here would undo the unlock
                // (seen on the author's phone on 21.11: 5.5 h of use counted as lived).
                // SHUTDOWN has already reset the state.
                st.off = false
                st.calls.clear()
                st.audio.clear()
            }
        }
    }

    private fun reset(st: State) {
        st.unlocked = false
        st.fg = null
        st.calls.clear()
        st.audio.clear()
    }

    private fun classify(st: State, at: Long, sleep: Boolean, workout: Boolean, unknown: Boolean): Kind {
        if (unknown) return Kind.UNKNOWN
        val calls = st.calls.values.filter { at - it.since < rules.serviceCapMs }
        val inCall = calls.isNotEmpty()
        if (st.unlocked) {
            // D35: during a call only the call screen counts as lived; any other app is phone time.
            val fg = st.fg
            val callOnScreen = fg == null || rules.isCallUi(fg, services) || calls.any { it.pkg == fg }
            return if (inCall && callOnScreen) Kind.CALL else Kind.PHONE
        }
        val audio = st.audio.values.any { at - it.since < rules.serviceCapMs }
        return when {
            sleep -> Kind.SLEEP
            st.off -> Kind.DEVICE_OFF
            inCall -> Kind.CALL
            workout -> Kind.WORKOUT
            audio -> Kind.AUDIO
            else -> Kind.JUST_LIVED
        }
    }

    // ---------------- Sleep ----------------

    private fun buildSleep(health: List<Interval>, draft: List<Segment>, dataStart: Long, until: Long): List<SleepBlock> {
        val hc = merge(health.filter { it.end > it.start && it.start < until }.map { Interval(it.start, minOf(it.end, until)) })
        val blocks = hc.map { SleepBlock(it.start, it.end, estimated = false) }.toMutableList()

        var d = date(dataStart)
        val last = date(until).plusDays(1)
        while (!d.isAfter(last)) {
            val ws = at(d.minusDays(1), rules.hcNightWindowStart)
            val we = at(d, rules.hcNightWindowEnd)
            val hcNight = hc.filter { it.start in ws until we }.sumOf { it.duration }
            if (hcNight < rules.minNightSleepMs) {
                estimateNight(d, draft, dataStart, until)?.let { est ->
                    // Never overlay an estimate on existing Health Connect sleep.
                    if (hc.none { it.overlap(est.start, est.end) > 0 }) blocks += est
                }
            }
            d = d.plusDays(1)
        }
        return blocks.sortedBy { it.start }
    }

    /** D13: the longest night stretch without unlocking. Only a finished one (the person has woken up). */
    private fun estimateNight(d: LocalDate, draft: List<Segment>, dataStart: Long, until: Long): SleepBlock? {
        val ws = maxOf(at(d.minusDays(1), rules.nightWindowStart), dataStart)
        val we = minOf(at(d, rules.nightWindowEnd), until)
        if (we - ws < rules.minNightSleepMs) return null
        var best: Interval? = null
        var runStart: Long? = null
        var runEnd = 0L
        fun close() {
            val s = runStart ?: return
            if (runEnd < until && (best == null || runEnd - s > best!!.duration)) best = Interval(s, runEnd)
            runStart = null
        }
        for (seg in draft) {
            if (seg.end <= ws || seg.start >= we) continue
            val s = maxOf(seg.start, ws)
            val e = minOf(seg.end, we)
            val free = seg.kind != Kind.PHONE && seg.kind != Kind.UNKNOWN
            if (free) {
                if (runStart == null || s != runEnd) { close(); runStart = s }
                runEnd = e
            } else close()
        }
        // A stretch reaching the end of the window is finished too, once the window is over.
        if (runStart != null && runEnd >= we && we < until) {
            val s = runStart!!
            if (best == null || runEnd - s > best!!.duration) best = Interval(s, runEnd)
            runStart = null
        } else close()
        val b = best ?: return null
        return if (b.duration >= rules.minNightSleepMs) SleepBlock(b.start, b.end, estimated = true) else null
    }

    // ---------------- Days (D50, D51) ----------------

    /** Start of day [d]: a fixed hour (04:00), so days are comparable; sleep is subtracted (D51). */
    private fun boundary(d: LocalDate): Long = at(d, rules.dayBoundary)

    private fun buildDays(segments: List<Segment>, sleep: List<SleepBlock>, dataStart: Long, until: Long): List<DayReport> {
        val first = date(dataStart)
        val last = date(until).plusDays(1)
        val bounds = ArrayList<Pair<LocalDate, Long>>()
        var d = first
        while (!d.isAfter(last)) {
            val b = boundary(d)
            if (bounds.isEmpty() || b > bounds.last().second) bounds += d to b
            d = d.plusDays(1)
        }
        val days = ArrayList<DayReport>()
        for (k in 0 until bounds.size) {
            val (date, start) = bounds[k]
            val nextStart = if (k + 1 < bounds.size) bounds[k + 1].second else Long.MAX_VALUE
            if (start >= until || nextStart <= dataStart) continue
            val end = minOf(nextStart, until)
            val complete = start >= dataStart && nextStart <= until
            days += summarize(date, maxOf(start, dataStart), end, complete, segments, sleep)
        }
        return days
    }

    private fun summarize(
        date: LocalDate, start: Long, end: Long, complete: Boolean,
        segments: List<Segment>, sleep: List<SleepBlock>,
    ): DayReport {
        val byKind = HashMap<Kind, Long>()
        var longest = 0L
        var run = 0L
        var runEnd = Long.MIN_VALUE
        for (s in segments) {
            if (s.end <= start || s.start >= end) continue
            val a = maxOf(s.start, start)
            val b = minOf(s.end, end)
            byKind.merge(s.kind, b - a, Long::plus)
            if (s.kind.lived) {
                run = if (a == runEnd) run + (b - a) else b - a
                runEnd = b
                longest = maxOf(longest, run)
            } else {
                run = 0
                runEnd = Long.MIN_VALUE
            }
        }
        val fromHc = sleep.any { !it.estimated && it.end > start && it.start < end }
        return DayReport(date, start, end, complete, byKind, longest, fromHc)
    }

    // ---------------- Helpers ----------------

    private fun date(ms: Long): LocalDate = java.time.Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
    private fun at(d: LocalDate, t: LocalTime): Long = d.atTime(t).atZone(zone).toInstant().toEpochMilli()

    companion object {
        private val SCREEN_TYPES = setOf(SCREEN_ON, SCREEN_OFF, KEYGUARD_SHOWN, KEYGUARD_HIDDEN)

        fun merge(intervals: List<Interval>): List<Interval> {
            val out = ArrayList<Interval>()
            for (iv in intervals.sortedBy { it.start }) {
                val last = out.lastOrNull()
                if (last != null && iv.start <= last.end) out[out.size - 1] = Interval(last.start, maxOf(last.end, iv.end))
                else out += iv
            }
            return out
        }

        /** [sorted] must be merged and sorted. */
        fun inside(sorted: List<Interval>, t: Long): Boolean {
            var lo = 0
            var hi = sorted.size - 1
            while (lo <= hi) {
                val m = (lo + hi) ushr 1
                val iv = sorted[m]
                when {
                    t < iv.start -> hi = m - 1
                    t >= iv.end -> lo = m + 1
                    else -> return true
                }
            }
            return false
        }
    }
}
