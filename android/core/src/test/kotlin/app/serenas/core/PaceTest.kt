package app.serenas.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class PaceTest {
    private val h = 3_600_000L

    private fun day(n: Int, start: Long, end: Long, lived: Long, complete: Boolean = true) = DayReport(
        LocalDate.of(2026, 11, n), start, end, complete, mapOf(Kind.JUST_LIVED to lived), 0L, true,
    )

    @Test
    fun `usual so far averages recent days up to the same time of day`() {
        // Day 1: lived 0-4 h and 10-14 h. Day 2: lived 2-6 h. Today: started at 48 h, now is 48 + 5 h.
        val segments = listOf(
            Segment(0, 4 * h, Kind.JUST_LIVED), Segment(4 * h, 10 * h, Kind.PHONE), Segment(10 * h, 14 * h, Kind.JUST_LIVED),
            Segment(14 * h, 24 * h, Kind.PHONE),
            Segment(24 * h, 26 * h, Kind.PHONE), Segment(26 * h, 30 * h, Kind.JUST_LIVED), Segment(30 * h, 48 * h, Kind.PHONE),
        )
        val days = listOf(day(1, 0, 24 * h, 8 * h), day(2, 24 * h, 48 * h, 4 * h))
        val today = day(3, 48 * h, 53 * h, 3 * h, complete = false)
        val pace = PaceCalc.compute(segments, days + today, today, now = 53 * h)!!
        assertEquals(2, pace.days)
        assertEquals((4 * h + 3 * h) / 2, pace.usualSoFar)  // first 5 h: 4 h and 3 h
        assertEquals(6 * h, pace.usualTotal)
        assertEquals(3 * h, pace.today)
        assertEquals(49, pace.usualCurve.size)
        assertEquals(0L, pace.usualCurve.first())
        assertEquals(pace.usualSoFar, pace.usualCurve[10])  // 5 h = 10 half-hour steps
        assertEquals(pace.usualTotal, pace.usualCurve.last())
        assertEquals(11, pace.todayCurve.size)  // the future is not drawn
    }
}
