package lt.radioza.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import kotlin.concurrent.thread

class ByteQueueTest {
    @Test
    fun wrapsAroundAndKeepsOrder() {
        val q = ByteQueue(8)
        q.write("abcdef".toByteArray(), 0, 6)
        val b = ByteArray(4)
        assertEquals(4, q.read(b, 0, 4))
        q.write("ghijk".toByteArray(), 0, 5) // persivynioja
        val out = q.input().readNBytes(7)
        assertArrayEquals("efghijk".toByteArray(), out)
    }

    @Test
    fun writerWaitsForSpaceAndReaderForData() {
        val q = ByteQueue(4)
        val data = ByteArray(1000) { it.toByte() }
        val t = thread { q.write(data, 0, data.size); q.close() }
        val got = q.input().readBytes()
        t.join()
        assertArrayEquals(data, got)
    }

    @Test
    fun errorAfterRemainingData() {
        val q = ByteQueue(16)
        q.write(byteArrayOf(1, 2), 0, 2)
        q.close(IOException("nutrūko"))
        val b = ByteArray(8)
        assertEquals(2, q.read(b, 0, 8)) // pirmiau – likę duomenys
        try { q.read(b, 0, 8); fail() } catch (e: IOException) { assertEquals("nutrūko", e.message) }
        assertFalse(q.write(byteArrayOf(3), 0, 1))
    }
}
