package lt.radioza.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AudioFramesTest {
    private fun hex(s: String) = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    @Test
    fun mp3Header() {
        // MPEG-1 Layer III, 128 kbps, 44,1 kHz, stereo → 144*128000/44100 = 417 B
        val h = AudioFrames.parse(hex("ff fb 90 64 00 00 00"), 0, 7)!!
        assertEquals(AudioFrames.Kind.MP3, h.kind)
        assertEquals(417, h.length)
        assertEquals(44100, h.sampleRate)
        assertEquals(2, h.channels)
        assertEquals(1152, h.samples)
        // 192 kbps, 48 kHz su užpildu → 144*192000/48000 + 1 = 577
        assertEquals(577, AudioFrames.parse(hex("ff fb b6 44 00 00 00"), 0, 7)!!.length)
        assertNull(AudioFrames.parse(hex("ff fb f0 64 00 00 00"), 0, 7)) // bitrate 15 – blogas
    }

    @Test
    fun adtsHeader() {
        // LC, 44,1 kHz, 2 kanalai, kadras 371 B, be CRC
        val h = AudioFrames.parse(hex("ff f1 50 80 2e 7f fc"), 0, 7)!!
        assertEquals(AudioFrames.Kind.ADTS, h.kind)
        assertEquals(371, h.length)
        assertEquals(44100, h.sampleRate)
        assertEquals(2, h.channels)
        // Power Hit revma (2026-12-03): ff f1 58 80 – 24 kHz (HE-AAC, dekoderis išves 48 kHz)
        assertEquals(24000, AudioFrames.parse(hex("ff f1 58 80 36 82 14"), 0, 7)!!.sampleRate)
    }

    @Test
    fun syncNeedsTwoConsecutiveFrames() {
        val frame = ByteArray(417).also { hex("ff fb 90 64").copyInto(it) }
        val junk = hex("00 ff fb 90 64 12 34 56 ff 00") // netikra antraštė šiukšlėse
        val data = junk + frame + frame
        val s = AudioFrames.sync(data, 0, data.size)!!
        assertEquals(junk.size, s.first)
        assertNull(AudioFrames.sync(frame, 0, frame.size)) // vienas kadras – dar nežinia
    }

    @Test
    fun contentTypes() {
        assertEquals(AudioFrames.Kind.MP3, AudioFrames.kindFromContentType("audio/mpeg"))
        assertEquals(AudioFrames.Kind.ADTS, AudioFrames.kindFromContentType("audio/aacp"))
        assertNull(AudioFrames.kindFromContentType("application/vnd.apple.mpegurl"))
    }

    /** Tikri srautai (ne repo): AZ_AUDIO_SAMPLES=<aplankas su *.mp3 / *.aac>. Visi kadrai iš eilės turi atitikti antraštes. */
    @Test
    fun realStreamsIfAvailable() {
        val dir = System.getenv("AZ_AUDIO_SAMPLES")?.let(::File) ?: return
        val files = dir.listFiles { f -> f.extension == "mp3" || f.extension == "aac" } ?: return
        for (f in files) {
            val b = f.readBytes()
            val (start, first) = AudioFrames.sync(b, 0, b.size)!!
            var pos = start
            var frames = 0
            var lost = 0
            while (pos + 7 <= b.size) {
                val h = AudioFrames.parse(b, pos, b.size, first.kind)
                if (h == null) { lost++; pos++; continue }
                if (pos + h.length > b.size) break
                pos += h.length; frames++
            }
            println("${f.name}: ${first.kind} ${first.sampleRate} Hz ${first.channels} ch, pradžia $start, kadrų $frames, prarasta baitų $lost")
            assertTrue("${f.name}: per mažai kadrų", frames > 50)
            assertTrue("${f.name}: per daug sinchronizacijos praradimų", lost < 4096)
            assertNotNull(first)
        }
    }
}
