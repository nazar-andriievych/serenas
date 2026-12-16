package app.serenas.core

import java.time.LocalDate

/** `UsageEvents.Event` types used by the calculation. */
object EventType {
    const val ACTIVITY_RESUMED = 1
    const val ACTIVITY_PAUSED = 2
    const val SCREEN_ON = 15            // SCREEN_INTERACTIVE
    const val SCREEN_OFF = 16           // SCREEN_NON_INTERACTIVE
    const val KEYGUARD_SHOWN = 17
    const val KEYGUARD_HIDDEN = 18
    const val FGS_START = 19            // FOREGROUND_SERVICE_START
    const val FGS_STOP = 20             // FOREGROUND_SERVICE_STOP
    const val ACTIVITY_STOPPED = 23
    const val DEVICE_SHUTDOWN = 26
    const val DEVICE_STARTUP = 27
}

/** An event from `UsageStatsManager`. Package names live only during the calculation (D39). */
data class RawEvent(val time: Long, val type: Int, val pkg: String, val cls: String = "")

/** Time range [start, end) in epoch milliseconds. */
data class Interval(val start: Long, val end: Long) {
    init { require(end >= start) { "end < start: $start..$end" } }
    val duration: Long get() = end - start
    fun overlap(a: Long, b: Long): Long = maxOf(0L, minOf(end, b) - maxOf(start, a))
}

/** A workout session from Health Connect (D30). */
data class Workout(val start: Long, val end: Long, val exerciseType: Int = 0)

/** What was happening at a given moment. */
enum class Kind(val lived: Boolean) {
    /** Sleep from Health Connect or estimated (D13). Not lived (D51); shown separately. */
    SLEEP(false),
    /** Phone unlocked (D12) and not a voice call (D35). */
    PHONE(false),
    /** Voice call (D29, D35). */
    CALL(true),
    /** Health Connect workout with the screen off (D31). */
    WORKOUT(true),
    /** Audio playback with the screen off (D29, D42). */
    AUDIO(true),
    /** Phone switched off or battery dead (D41). */
    DEVICE_OFF(true),
    /** All other time without the phone. */
    JUST_LIVED(true),
    /** No data: before the first event or after a crash without a shutdown event (D41). Counted nowhere. */
    UNKNOWN(false),
}

data class Segment(val start: Long, val end: Long, val kind: Kind) {
    val duration: Long get() = end - start
}

/** A sleep block used by the calculation. */
data class SleepBlock(val start: Long, val end: Long, val estimated: Boolean) {
    val duration: Long get() = end - start
}

/**
 * Summary of one day: from 04:00 of [date] to 04:00 of the next date (D50), 24 h minus
 * phone time and sleep (D51). The night from 04:00 onwards belongs to this day.
 */
data class DayReport(
    val date: LocalDate,
    val start: Long,
    val end: Long,
    /** The day is over (the next night has started) and data covers all of it. */
    val complete: Boolean,
    val byKind: Map<Kind, Long>,
    /** Longest continuous stretch of lived time (D21); sleep breaks it. */
    val longestLived: Long,
    /** Whether sleep came from Health Connect (false: own estimate or no sleep at all). */
    val sleepFromHealthConnect: Boolean,
) {
    fun ms(kind: Kind): Long = byKind[kind] ?: 0L
    val sleep: Long get() = ms(Kind.SLEEP)
    val phone: Long get() = ms(Kind.PHONE)
    val unknown: Long get() = ms(Kind.UNKNOWN)
    /** The headline number: awake time without the phone (D20, D51). */
    val lived: Long get() = Kind.entries.filter { it.lived }.sumOf { ms(it) }
    /** Awake time with data. */
    val awake: Long get() = lived + phone
}

class Result(
    val segments: List<Segment>,
    val days: List<DayReport>,
    val sleep: List<SleepBlock>,
)
