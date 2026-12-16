package app.serenas.core

import kotlin.test.Test
import kotlin.test.assertEquals

class TimelineTest {
    private val m = 60_000L
    private fun seg(from: Int, to: Int, kind: Kind) = Segment(from * m, to * m, kind)

    @Test
    fun `short flips merge into one phone block between long stretches (D54)`() {
        val segments = listOf(
            seg(0, 240, Kind.SLEEP),
            seg(240, 242, Kind.PHONE), seg(242, 245, Kind.JUST_LIVED), seg(245, 250, Kind.PHONE),
            seg(250, 280, Kind.JUST_LIVED),
            seg(280, 281, Kind.PHONE), seg(281, 300, Kind.AUDIO),
            seg(300, 310, Kind.PHONE),
        )
        val b = Timeline.blocks(segments)
        assertEquals(
            listOf(TimelineBlock.Type.SLEEP, TimelineBlock.Type.WITH_PHONE, TimelineBlock.Type.LIVED,
                TimelineBlock.Type.WITH_PHONE, TimelineBlock.Type.LIVED, TimelineBlock.Type.WITH_PHONE),
            b.map { it.type },
        )
        assertEquals(7 * m, b[1].ms(Kind.PHONE))
        assertEquals(3 * m, b[1].ms(Kind.JUST_LIVED))
        assertEquals(Kind.AUDIO, b[4].mainKind)
        // Blocks cover the day without gaps.
        b.zipWithNext().forEach { (x, y) -> assertEquals(x.end, y.start) }
    }

    @Test
    fun `lived kinds in a row form one block`() {
        val b = Timeline.blocks(listOf(seg(0, 10, Kind.JUST_LIVED), seg(10, 20, Kind.CALL), seg(20, 30, Kind.WORKOUT)))
        assertEquals(1, b.size)
        assertEquals(TimelineBlock.Type.LIVED, b[0].type)
        assertEquals(30 * m, b[0].duration)
    }

    @Test
    fun `a glance under a minute does not split a stretch`() {
        val b = Timeline.blocks(listOf(seg(0, 20, Kind.JUST_LIVED), Segment(20 * m, 20 * m + 4_000, Kind.PHONE),
            Segment(20 * m + 4_000, 40 * m, Kind.JUST_LIVED)))
        assertEquals(1, b.size)
        assertEquals(4_000L, b[0].ms(Kind.PHONE))
    }

    @Test
    fun `hours split the day`() {
        val h = Timeline.hours(listOf(seg(0, 90, Kind.PHONE), seg(90, 120, Kind.JUST_LIVED)), 0, 120 * m)
        assertEquals(2, h.size)
        assertEquals(60 * m, h[0].ms(Kind.PHONE))
        assertEquals(30 * m, h[1].ms(Kind.PHONE))
        assertEquals(30 * m, h[1].ms(Kind.JUST_LIVED))
    }
}
