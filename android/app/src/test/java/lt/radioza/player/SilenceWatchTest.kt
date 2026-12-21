package lt.radioza.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SilenceWatchTest {
    @Test
    fun starvedWhileWaitingForDataEvenWithoutNewData() {
        val w = SilenceWatch()
        assertNull(w.check(1_000, 0, 100))
        // Dekoderis laukia nuo 2 000 ms, duomenų neateina – po 1,5 s strigimas, net jei nė vienas baitas negautas.
        assertNull(w.check(3_000, 2_000, 200))
        assertEquals(SilenceWatch.Verdict.STARVED, w.check(3_600, 2_000, 200))
        assertEquals(SilenceWatch.Verdict.STARVED, w.check(60_000, 2_000, 200))
    }

    @Test
    fun frozenOutputWhenHeadStopsWithDataAvailable() {
        val w = SilenceWatch()
        assertNull(w.check(0, 0, 0))
        assertNull(w.check(1_000, 0, 44_100))
        // Duomenų yra (nelaukiama), bet pozicija nejuda – po 6 s išvestis užstrigusi.
        assertNull(w.check(5_000, 0, 44_100))
        assertNull(w.check(7_000, 0, 44_100))
        assertEquals(SilenceWatch.Verdict.FROZEN, w.check(7_100, 0, 44_100))
    }

    @Test
    fun waitingForDataDoesNotCountAsFrozen() {
        val w = SilenceWatch()
        assertNull(w.check(0, 0, 10))
        // Trumpi laukimai (< 1,5 s) – pozicija stovi teisėtai, užstrigimo laikas skaičiuojamas iš naujo.
        assertNull(w.check(4_000, 3_000, 10))
        assertNull(w.check(9_000, 0, 10))
        assertEquals(SilenceWatch.Verdict.FROZEN, w.check(10_100, 0, 10))
    }

    @Test
    fun notPlayingYetIsNeverSilence() {
        val w = SilenceWatch()
        assertNull(w.check(0, 0, null))
        assertNull(w.check(100_000, 50_000, null))
        // Ką tik pradėjus groti – laikas skaičiuojamas nuo dabar, ne nuo seno.
        assertNull(w.check(100_500, 0, 0))
        assertNull(w.check(106_000, 0, 0))
        assertEquals(SilenceWatch.Verdict.FROZEN, w.check(106_600, 0, 0))
    }
}
