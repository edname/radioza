package lt.radioza.player

import java.io.IOException
import java.io.InputStream

/**
 * Baitų eilė tarp tinklo skaitymo ir dekoderio: tinklas rašo kiek tik gauna (serverio buferio „burst“ – ~12 s iš
 * karto), dekoderis skaito realiu laiku. Taip telefone yra garso atsarga trumpiems ryšio trūkiams.
 * [write] laukia, kai pilna; [input] skaitymas laukia, kai tuščia. Gryna logika – testuojama JVM.
 */
class ByteQueue(capacity: Int) {
    private val buf = ByteArray(capacity)
    private var head = 0
    private var size = 0
    private var closed = false
    private var error: IOException? = null
    private val lock = Object()

    val available: Int get() = synchronized(lock) { size }

    /** Rašo visus baitus (laukdama vietos); false – eilė uždaryta. */
    fun write(b: ByteArray, off: Int, len: Int): Boolean {
        var o = off
        var left = len
        synchronized(lock) {
            while (left > 0) {
                while (size == buf.size && !closed) lock.wait()
                if (closed) return false
                val tail = (head + size) % buf.size
                val n = minOf(left, buf.size - size, buf.size - tail)
                System.arraycopy(b, o, buf, tail, n)
                size += n; o += n; left -= n
                lock.notifyAll()
            }
        }
        return true
    }

    /** Bent vienas baitas (laukiama); -1 – uždaryta be klaidos ir tuščia; klaida – jei uždaryta su klaida. */
    fun read(b: ByteArray, off: Int, len: Int): Int = synchronized(lock) {
        if (len == 0) return 0 // InputStream sutartis: nieko nelaukti
        while (size == 0 && !closed) lock.wait()
        if (size == 0) error?.let { throw it } ?: return -1
        val n = minOf(len, size, buf.size - head)
        System.arraycopy(buf, head, b, off, n)
        head = (head + n) % buf.size
        size -= n
        lock.notifyAll()
        n
    }

    /** Daugiau duomenų nebus; [e] – skaitytojas gaus šią klaidą, kai baigsis jau turimi duomenys. */
    fun close(e: IOException? = null) = synchronized(lock) {
        if (!closed) { closed = true; error = e; lock.notifyAll() }
    }

    fun input(): InputStream = object : InputStream() {
        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xFF
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int = this@ByteQueue.read(b, off, len)
        override fun available(): Int = this@ByteQueue.available
    }
}
