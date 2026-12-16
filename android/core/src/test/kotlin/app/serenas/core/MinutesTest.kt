package app.serenas.core

import kotlin.test.Test
import kotlin.test.assertEquals

class MinutesTest {
    private fun ms(min: Int, sec: Int) = (min * 60L + sec) * 1000

    @Test
    fun partsAddUpToTheHeadline() {
        // 7 h 30 min 50 s + 40 s = 7 h 31 min 30 s: the headline says 7 h 31 min.
        val shares = minuteShares(listOf(ms(450, 50), ms(0, 40)))
        assertEquals(listOf(451L, 0L), shares)
    }

    @Test
    fun lostMinuteGoesToTheLargestRemainder() {
        val shares = minuteShares(listOf(ms(10, 20), ms(5, 50), ms(2, 10)))
        assertEquals(18L, shares.sum())
        assertEquals(listOf(10L, 6L, 2L), shares)
    }

    @Test
    fun exactMinutesStayAsTheyAre() {
        assertEquals(listOf(3L, 0L, 2L), minuteShares(listOf(ms(3, 0), 0, ms(2, 0))))
    }
}
