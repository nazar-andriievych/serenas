package app.serenas.core

import java.time.LocalDate

/** A stored day. [final] days never change again (D37). */
data class LedgerDay(val report: DayReport, val final: Boolean)

/**
 * D37: late Health Connect data may refine a day for [refineMs] after it ends; then the day
 * is final. Days outside Android's event history survive only in the ledger.
 */
object DayLedger {
    const val REFINE_MS = 3 * 24 * 3_600_000L

    fun merge(
        stored: Map<LocalDate, LedgerDay>,
        fresh: List<DayReport>,
        now: Long,
        refineMs: Long = REFINE_MS,
    ): Map<LocalDate, LedgerDay> {
        val out = stored.toSortedMap()
        val current = fresh.lastOrNull()
        for (d in fresh) {
            if (out[d.date]?.final == true) continue
            // The first day of the event history is usually partial: never store it over a better copy.
            if (!d.complete && d !== current) continue
            out[d.date] = LedgerDay(d, final = d.complete && now - d.end > refineMs)
        }
        return out
    }

    /** Cumulative numbers (D8, D21) use only final days, so they never go down. */
    fun finalLived(days: Collection<LedgerDay>): Long = days.filter { it.final }.sumOf { it.report.lived }
}
