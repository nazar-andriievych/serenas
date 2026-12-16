package app.serenas.core

/**
 * D54: a day's timeline in a form a person can read. Raw segments flip every few seconds,
 * so they are grouped into blocks: sleep, long stretches without the phone (at least
 * [Timeline.MIN_LIVED_BLOCK_MS]) and everything in between as one "with the phone" block.
 */
data class TimelineBlock(
    val start: Long,
    val end: Long,
    val type: Type,
    /** Time per kind inside the block. */
    val byKind: Map<Kind, Long>,
) {
    enum class Type { SLEEP, LIVED, WITH_PHONE, UNKNOWN }

    val duration: Long get() = end - start
    fun ms(kind: Kind): Long = byKind[kind] ?: 0L

    /** For a lived block: the kind that took most of it (a call, a workout, or just no screen). */
    val mainKind: Kind
        get() = when (type) {
            Type.SLEEP -> Kind.SLEEP
            Type.WITH_PHONE -> Kind.PHONE
            Type.UNKNOWN -> Kind.UNKNOWN
            Type.LIVED -> byKind.filterKeys { it.lived }.maxByOrNull { it.value }?.key ?: Kind.JUST_LIVED
        }
}

/** Minutes of one hour of the day, by kind. */
data class HourSlice(val start: Long, val byKind: Map<Kind, Long>) {
    fun ms(kind: Kind): Long = byKind[kind] ?: 0L
}

object Timeline {
    const val MIN_LIVED_BLOCK_MS = 15 * 60_000L
    const val MIN_UNKNOWN_BLOCK_MS = 15 * 60_000L
    const val MAX_GLANCE_MS = 60_000L
    /** D71: a mixed block with at least this share of phone time reads as "phone" with breaks. */
    const val MOSTLY_PHONE_SHARE = 0.8

    /** [segments] must be sorted and clipped to the day. */
    fun blocks(segments: List<Segment>): List<TimelineBlock> {
        // 1. Runs: consecutive sleep, consecutive lived (any lived kind), or a single other segment.
        class Run(val start: Long, var end: Long, val type: TimelineBlock.Type, val byKind: HashMap<Kind, Long>)
        fun typeOf(k: Kind) = when {
            k == Kind.SLEEP -> TimelineBlock.Type.SLEEP
            k.lived -> TimelineBlock.Type.LIVED
            k == Kind.UNKNOWN -> TimelineBlock.Type.UNKNOWN
            else -> TimelineBlock.Type.WITH_PHONE
        }
        val runs = ArrayList<Run>()
        for (s in segments) {
            val t = typeOf(s.kind)
            val last = runs.lastOrNull()
            if (last != null && last.type == t && last.end == s.start) {
                last.end = s.end
                last.byKind.merge(s.kind, s.duration, Long::plus)
            } else runs += Run(s.start, s.end, t, hashMapOf(s.kind to s.duration))
        }

        // 2. Short lived runs and short gaps without data dissolve into the surrounding phone block.
        fun keeps(r: Run) = when (r.type) {
            TimelineBlock.Type.SLEEP -> true
            TimelineBlock.Type.LIVED -> r.end - r.start >= MIN_LIVED_BLOCK_MS
            TimelineBlock.Type.UNKNOWN -> r.end - r.start >= MIN_UNKNOWN_BLOCK_MS
            TimelineBlock.Type.WITH_PHONE -> false
        }
        val out = ArrayList<TimelineBlock>()
        var mixed: Run? = null
        fun flush() {
            mixed?.let { out += TimelineBlock(it.start, it.end, TimelineBlock.Type.WITH_PHONE, it.byKind) }
            mixed = null
        }
        for (r in runs) {
            if (keeps(r)) {
                flush()
                out += TimelineBlock(r.start, r.end, r.type, r.byKind)
            } else {
                val m = mixed
                if (m == null) mixed = Run(r.start, r.end, TimelineBlock.Type.WITH_PHONE, HashMap(r.byKind))
                else {
                    m.end = r.end
                    r.byKind.forEach { (k, v) -> m.byKind.merge(k, v, Long::plus) }
                }
            }
        }
        flush()
        val merged = mergeGlances(out)
        // A "phone" block with no phone time at all (only short lived bits) reads as lived.
        return merged.map { b ->
            if (b.type == TimelineBlock.Type.WITH_PHONE && b.ms(Kind.PHONE) == 0L && b.ms(Kind.UNKNOWN) < b.duration)
                b.copy(type = TimelineBlock.Type.LIVED) else b
        }
    }

    /**
     * A glance under a minute between two stretches without the phone does not split them:
     * "17:14-19:18 without the screen, phone 4 s" reads better than three rows.
     */
    private fun mergeGlances(blocks: List<TimelineBlock>): List<TimelineBlock> {
        val out = ArrayList<TimelineBlock>()
        var i = 0
        while (i < blocks.size) {
            val b = blocks[i]
            val prev = out.lastOrNull()
            val next = blocks.getOrNull(i + 1)
            if (prev != null && next != null && prev.type == TimelineBlock.Type.LIVED && next.type == TimelineBlock.Type.LIVED &&
                b.type == TimelineBlock.Type.WITH_PHONE && b.ms(Kind.PHONE) < MAX_GLANCE_MS && b.ms(Kind.UNKNOWN) == 0L
            ) {
                val byKind = HashMap(prev.byKind)
                for (x in listOf(b, next)) x.byKind.forEach { (k, v) -> byKind.merge(k, v, Long::plus) }
                out[out.size - 1] = TimelineBlock(prev.start, next.end, TimelineBlock.Type.LIVED, byKind)
                i += 2
            } else {
                out += b
                i++
            }
        }
        return out
    }

    /** Hour-by-hour split of [start]..[end] (the day), for the hourly chart. */
    fun hours(segments: List<Segment>, start: Long, end: Long, hourMs: Long = 3_600_000L): List<HourSlice> {
        val out = ArrayList<HourSlice>()
        var h = start
        while (h < end) {
            val he = minOf(h + hourMs, end)
            val byKind = HashMap<Kind, Long>()
            for (s in segments) {
                if (s.end <= h || s.start >= he) continue
                byKind.merge(s.kind, minOf(s.end, he) - maxOf(s.start, h), Long::plus)
            }
            out += HourSlice(h, byKind)
            h += hourMs
        }
        return out
    }
}
