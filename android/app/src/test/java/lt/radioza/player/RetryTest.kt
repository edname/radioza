package lt.radioza.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryTest {
    private fun again(ms: Long) = Retry.Action.Again(ms)

    @Test
    fun playedStationReconnectsInsteadOfSkipping() {
        // Grojo, trumpam dingo ryšys: ta pati stotis 2, 3, 5, 8, 10, 15 s – kita tik tada.
        val delays = (0 until 6).map { Retry.decide(playedOk = true, retries = it, netUp = true, canSkip = true) }
        assertEquals(listOf(2_000L, 3_000L, 5_000L, 8_000L, 10_000L, 15_000L).map(::again), delays)
        assertEquals(Retry.Action.Skip, Retry.decide(true, 6, netUp = true, canSkip = true))
        // Be interneto – niekada neperšokama, laukiama kas 15 s.
        assertEquals(again(15_000), Retry.decide(true, 40, netUp = false, canSkip = true))
        // Nėra kur peršokti – ilgesnė pauzė ir vėl ta pati.
        assertEquals(Retry.Action.GiveUp, Retry.decide(true, 6, netUp = true, canSkip = false))
    }

    @Test
    fun deadStationSkipsAfterOneRetry() {
        assertEquals(again(3_000), Retry.decide(playedOk = false, retries = 0, netUp = true, canSkip = true))
        assertEquals(Retry.Action.Skip, Retry.decide(false, 1, netUp = true, canSkip = true))
        // Ką tik pasirinkta, bet interneto nėra – ne kita stotis, o laukti.
        assertTrue(Retry.decide(false, 1, netUp = false, canSkip = true) is Retry.Action.Again)
    }
}
