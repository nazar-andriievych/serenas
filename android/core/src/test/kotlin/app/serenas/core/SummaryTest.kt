package app.serenas.core

import java.time.LocalDate
import java.time.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SummaryTest {

    private val h = 3_600_000L
    private val dayMs = 24 * h

    /** Day N of November 2026, ending at (N + 1) * dayMs. */
    private fun day(n: Int, lived: Long, longest: Long = h, final: Boolean = true, complete: Boolean = true) = LedgerDay(
        DayReport(
            date = LocalDate.of(2026, 11, n), start = n * dayMs, end = (n + 1) * dayMs, complete = complete,
            byKind = mapOf(Kind.JUST_LIVED to lived - 10 * 60_000, Kind.CALL to 10 * 60_000L, Kind.PHONE to 5 * h),
            longestLived = longest, sleepFromHealthConnect = true,
        ),
        final,
    )

    @Test
    fun `baseline uses days before installation (D19)`() {
        val days = (1..9).map { day(it, it * h) }
        val b = Summary.baseline(days, installedAt = 10 * dayMs)
        assertEquals(9, b.days)
        assertEquals(0, b.filledAfterInstall)
        assertEquals(5 * h, b.averageLived)
        assertTrue(b.ready)
    }

    @Test
    fun `short history is filled with days after installation and flagged (D19)`() {
        val days = (1..10).map { day(it, 8 * h) }
        val b = Summary.baseline(days, installedAt = 5 * dayMs)  // days 1..4 ended before install
        assertEquals(7, b.days)
        assertEquals(3, b.filledAfterInstall)
    }

    @Test
    fun `comparison waits for 7 days and excludes baseline days (D19)`() {
        val before = (1..7).map { day(it, 8 * h) }
        val after = (8..10).map { day(it, 10 * h) }
        val c = Summary.compare(before + after, installedAt = 8 * dayMs)
        assertNotNull(c)
        assertEquals(8 * h, c.before.averageLived)
        assertEquals(10 * h, c.nowAverage)
        assertEquals(3, c.nowDays)
        assertNull(Summary.compare((1..3).map { day(it, h) }, installedAt = 2 * dayMs))
    }

    @Test
    fun `month counts final days only, so it never goes down (D21, D37)`() {
        val days = listOf(day(2, 8 * h), day(3, 9 * h), day(20, 5 * h, final = false))
        val m = Summary.month(days, YearMonth.of(2026, 11))
        assertEquals(17 * h, m.values.sum())
        assertEquals(20 * 60_000L, m[Kind.CALL])
        assertFalse(Kind.PHONE in m)
    }

    @Test
    fun `week runs Monday to today (D23)`() {
        // 2026-11-16 is a Monday, 2026-11-22 a Sunday.
        val days = (14..22).map { day(it, h) }
        val w = Summary.week(days, today = LocalDate.of(2026, 11, 22))
        assertEquals((16..22).toList(), w.map { it.date.dayOfMonth })
    }

    @Test
    fun `record appears only after a week of history and only when new (D21)`() {
        val days = (1..7).map { day(it, 8 * h, longest = 2 * h) } +
            day(8, 8 * h, longest = 3 * h) + day(9, 8 * h, longest = 90 * 60_000L)
        val r = Summary.newRecord(days, today = LocalDate.of(2026, 11, 9))
        assertNotNull(r)
        assertEquals(LocalDate.of(2026, 11, 8), r.date)
        assertEquals(2 * h, r.previous)
        // A week later the record is old news.
        assertNull(Summary.newRecord(days, today = LocalDate.of(2026, 11, 20)))
        // D44: a non-final day with Health Connect sleep counts at once; with estimated sleep it waits.
        val live = days + day(10, 8 * h, longest = 4 * h, final = false)
        assertEquals(LocalDate.of(2026, 11, 10), Summary.newRecord(live, today = LocalDate.of(2026, 11, 10))?.date)
        val estimated = days + LedgerDay(day(10, 8 * h, longest = 4 * h, final = false).report.copy(sleepFromHealthConnect = false), false)
        assertEquals(LocalDate.of(2026, 11, 8), Summary.newRecord(estimated, today = LocalDate.of(2026, 11, 10))?.date)
        // In the first week nothing is a record.
        assertNull(Summary.newRecord((1..7).map { day(it, h, longest = it * h) }, today = LocalDate.of(2026, 11, 7)))
    }

    @Test
    fun previousWeekAverageUsesTheWholeLastWeekAndSkipsMissingDays() {
        // Week of Monday 16 Nov; last week is 9-15 Nov. Days of this week and earlier weeks are ignored.
        val lived = mapOf(
            LocalDate.of(2026, 11, 8) to 20 * h,
            LocalDate.of(2026, 11, 9) to 8 * h,
            LocalDate.of(2026, 11, 12) to 10 * h,
            LocalDate.of(2026, 11, 15) to 12 * h,
            LocalDate.of(2026, 11, 16) to 1 * h,
        )
        assertEquals(10 * h, Summary.previousWeekAverage(LocalDate.of(2026, 11, 16)) { lived[it] })
        // No data last week: no line.
        assertNull(Summary.previousWeekAverage(LocalDate.of(2026, 11, 9)) { if (it.dayOfMonth >= 9) lived[it] else null })
    }
}
