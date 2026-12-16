package app.serenas.core

/**
 * D55: how today compares with a usual day at the same time. "Usual" is the average over the
 * last finished days whose timeline is still available (Android keeps events 9-10 days).
 */
data class Pace(
    /** Lived today so far. */
    val today: Long,
    /** Average lived on recent days from the day start to the same time of day. */
    val usualSoFar: Long,
    /** Average lived on recent whole days. */
    val usualTotal: Long,
    val days: Int,
    /** Cumulative lived time every [PaceCalc.STEP_MS] from the day start, over the whole usual day. */
    val usualCurve: List<Long>,
    /** The same for today, only for steps that have already passed. */
    val todayCurve: List<Long>,
)

object PaceCalc {
    const val DAYS = 7
    const val STEP_MS = 30 * 60_000L
    private const val STEPS = 48

    fun compute(segments: List<Segment>, days: List<DayReport>, today: DayReport, now: Long, lastDays: Int = DAYS): Pace? {
        val historyStart = segments.firstOrNull()?.start ?: return null
        val offset = now - today.start
        val recent = days
            .filter { it.complete && it.date != today.date && it.start >= historyStart }
            .sortedBy { it.date }
            .takeLast(lastDays)
        if (recent.isEmpty()) return null
        val soFar = recent.map { d -> lived(segments, d.start, minOf(d.start + offset, d.end)) }
        val curves = recent.map { curve(segments, it.start, it.end, STEPS) }
        return Pace(
            today = today.lived,
            usualSoFar = soFar.sum() / recent.size,
            usualTotal = recent.sumOf { it.lived } / recent.size,
            days = recent.size,
            usualCurve = (0..STEPS).map { i -> curves.sumOf { it[i] } / recent.size },
            todayCurve = curve(segments, today.start, now, (offset / STEP_MS).toInt().coerceIn(0, STEPS)),
        )
    }

    private fun curve(segments: List<Segment>, start: Long, end: Long, steps: Int): List<Long> {
        val own = segments.filter { it.kind.lived && it.end > start && it.start < end }
        return (0..steps).map { i -> lived(own, start, minOf(start + i * STEP_MS, end)) }
    }

    private fun lived(segments: List<Segment>, from: Long, to: Long): Long =
        segments.sumOf { s -> if (s.kind.lived && s.end > from && s.start < to) minOf(s.end, to) - maxOf(s.start, from) else 0L }
}
