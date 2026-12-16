package app.serenas.core

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DayLedgerTest {

    private val day = 24 * 3_600_000L

    private fun report(date: Int, lived: Long, complete: Boolean = true, endDay: Int = date + 1) = DayReport(
        date = LocalDate.of(2026, 11, date),
        start = date * day,
        end = endDay * day,
        complete = complete,
        byKind = mapOf(Kind.JUST_LIVED to lived),
        longestLived = lived,
        sleepFromHealthConnect = true,
    )

    @Test
    fun `a day is refined for three days, then frozen (D37)`() {
        val first = DayLedger.merge(emptyMap(), listOf(report(10, 100), report(14, 5, complete = false)), now = 12 * day)
        assertFalse(first.getValue(LocalDate.of(2026, 11, 10)).final)

        // Late sleep arrives: the day is refined.
        val refined = DayLedger.merge(first, listOf(report(10, 80), report(14, 5, complete = false)), now = 13 * day)
        assertEquals(80, refined.getValue(LocalDate.of(2026, 11, 10)).report.lived)

        // More than 3 days after its end the day becomes final...
        val frozen = DayLedger.merge(refined, listOf(report(10, 80), report(15, 5, complete = false)), now = 15 * day)
        assertTrue(frozen.getValue(LocalDate.of(2026, 11, 10)).final)

        // ...and later data no longer changes it.
        val later = DayLedger.merge(frozen, listOf(report(10, 10), report(16, 5, complete = false)), now = 16 * day)
        assertEquals(80, later.getValue(LocalDate.of(2026, 11, 10)).report.lived)
    }

    @Test
    fun `partial first day of the history does not overwrite a stored day`() {
        val stored = mapOf(LocalDate.of(2026, 11, 10) to LedgerDay(report(10, 100), final = false))
        val merged = DayLedger.merge(stored, listOf(report(10, 20, complete = false), report(11, 5, complete = false)), now = 11 * day + 1)
        assertEquals(100, merged.getValue(LocalDate.of(2026, 11, 10)).report.lived)
    }

    @Test
    fun `cumulative numbers use only final days (D8)`() {
        val days = listOf(LedgerDay(report(1, 100), true), LedgerDay(report(2, 50), false))
        assertEquals(100, DayLedger.finalLived(days))
    }
}
