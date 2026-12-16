package app.serenas.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

/** "Before" (D19): average lived per day from history the app did not influence. */
data class Baseline(
    val averageLived: Long,
    val days: Int,
    /** Days added after installation because history was short (D19); these are biased. */
    val filledAfterInstall: Int,
) {
    /** The before/now comparison appears once 7 days are collected (D19). */
    val ready: Boolean get() = days >= Summary.MIN_DAYS
}

data class Comparison(val before: Baseline, val nowAverage: Long, val nowDays: Int)

data class Record(val date: LocalDate, val longest: Long, val previous: Long)

object Summary {
    const val MIN_DAYS = 7

    /**
     * D85: the dashed line on week charts is the average of the previous calendar week (Monday to
     * Sunday before [monday]), so it stays put all week. Days without data are skipped, not zero.
     */
    fun previousWeekAverage(monday: LocalDate, lived: (LocalDate) -> Long?): Long? {
        val values = (1..7).mapNotNull { lived(monday.minusDays(it.toLong())) }
        return if (values.isEmpty()) null else values.sum() / values.size
    }

    /**
     * D19: complete days that ended before [installedAt]; if fewer than 7, the earliest complete
     * days after installation fill the gap and are flagged as biased.
     */
    fun baseline(days: Collection<LedgerDay>, installedAt: Long): Baseline {
        val complete = days.map { it.report }.filter { it.complete }.sortedBy { it.date }
        val before = complete.filter { it.end <= installedAt }
        val fill = if (before.size >= MIN_DAYS) emptyList()
        else complete.filter { it.end > installedAt }.take(MIN_DAYS - before.size)
        val used = before + fill
        val avg = if (used.isEmpty()) 0L else used.sumOf { it.lived } / used.size
        return Baseline(avg, used.size, fill.size)
    }

    /** D18/D19: average per day after the baseline period, over complete days only. */
    fun compare(days: Collection<LedgerDay>, installedAt: Long, lastDays: Int? = null): Comparison? {
        val before = baseline(days, installedAt)
        if (!before.ready) return null
        val complete = days.map { it.report }.filter { it.complete }.sortedBy { it.date }
        val baselineDates = (complete.filter { it.end <= installedAt } +
            complete.filter { it.end > installedAt }.take(before.filledAfterInstall)).map { it.date }.toSet()
        var after = complete.filter { it.end > installedAt && it.date !in baselineDates }
        if (lastDays != null) after = after.takeLast(lastDays)
        if (after.isEmpty()) return null
        return Comparison(before, after.sumOf { it.lived } / after.size, after.size)
    }

    /** D23: "this week" (Monday to Sunday) including today's day in progress. */
    fun week(days: Collection<LedgerDay>, today: LocalDate): List<DayReport> {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return days.map { it.report }.filter { !it.date.isBefore(monday) && !it.date.isAfter(today) }.sortedBy { it.date }
    }

    /** D21 + D37: this month's total and categories use only final days, so they never go down. */
    fun month(days: Collection<LedgerDay>, month: YearMonth): Map<Kind, Long> {
        val out = HashMap<Kind, Long>()
        for (d in days) if (d.final && YearMonth.from(d.report.date) == month) {
            d.report.byKind.forEach { (k, v) -> if (k.lived) out.merge(k, v, Long::plus) }
        }
        return out
    }

    /**
     * D21: personal record of the longest stretch without the phone, shown only when it is new.
     * D44: a day counts at once (even today, in progress) if its sleep came from Health Connect;
     * a day with estimated sleep counts only once final, since an unknown nap could be inside the
     * stretch. Only after [MIN_DAYS] days of history, otherwise every early day would be a record.
     * Returns the latest record day within [withinDays] of [today].
     */
    fun newRecord(days: Collection<LedgerDay>, today: LocalDate, withinDays: Long = 7): Record? {
        val eligible = days.filter { it.final || it.report.sleepFromHealthConnect }.map { it.report }.sortedBy { it.date }
        var best = 0L
        var latest: Record? = null
        for ((i, d) in eligible.withIndex()) {
            if (i >= MIN_DAYS && d.longestLived > best) latest = Record(d.date, d.longestLived, best)
            best = maxOf(best, d.longestLived)
        }
        return latest?.takeIf { !it.date.isBefore(today.minusDays(withinDays)) }
    }
}
