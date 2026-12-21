package lt.radioza.player

import lt.radioza.catalog.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QualityTest {
    @Test
    fun bestFirst() {
        val mp3128 = Stream("http://a/128", "MP3", 128)
        val aac64 = Stream("http://a/64", "AAC+", 64)
        val mp3320 = Stream("http://a/320", "MP3", 320)
        val aac128 = Stream("http://a/aac128", "AAC", 128)
        val unknown = Stream("http://a/x", "", 0)
        val hls = Stream("http://a/live.m3u8", "", 0)
        // lygiaverčiai (MP3 128, AAC 128) – pradinė (populiarumo) tvarka
        assertEquals(listOf(mp3320, mp3128, aac128, unknown, aac64, hls), Quality.order(listOf(hls, mp3128, aac64, unknown, mp3320, aac128)))
    }

    @Test
    fun equalScoreKeepsPopularityOrder() {
        val a = Stream("http://a/1", "MP3", 128)
        val b = Stream("http://b/1", "MP3", 128)
        assertEquals(listOf(a, b), Quality.order(listOf(a, b, a)))
    }

    @Test
    fun lowersAfterTwoStallsInWindow() {
        val now = 1_000_000L
        assertFalse(Quality.shouldLower(listOf(now - 1000), now))
        assertTrue(Quality.shouldLower(listOf(now - 100_000, now - 1000), now))
        assertFalse(Quality.shouldLower(listOf(now - 200_000, now - 1000), now)) // senas strigimas nesiskaito
    }
}
