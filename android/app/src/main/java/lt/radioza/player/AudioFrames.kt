package lt.radioza.player

/**
 * MP3 (MPEG-1/2/2.5 Layer III) ir AAC ADTS kadrų antraštės – greitam grotuvui (FastStream).
 * Grynos funkcijos, testuojamos JVM.
 */
object AudioFrames {
    enum class Kind { MP3, ADTS }

    data class Header(val kind: Kind, val length: Int, val sampleRate: Int, val channels: Int, val samples: Int)

    private val MP3_BR_V1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, -1)
    private val MP3_BR_V2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, -1)
    private val MP3_SR = arrayOf(intArrayOf(11025, 12000, 8000), intArrayOf(0, 0, 0), intArrayOf(22050, 24000, 16000), intArrayOf(44100, 48000, 32000))
    private val ADTS_SR = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

    private fun u(b: ByteArray, i: Int) = b[i].toInt() and 0xff

    /** Antraštė pozicijoje [i] arba null. Reikia bent 7 baitų. */
    fun parse(b: ByteArray, i: Int, end: Int, prefer: Kind? = null): Header? {
        if (end - i < 7 || u(b, i) != 0xFF) return null
        val b1 = u(b, i + 1)
        // ADTS: 12 bitų sinchronizacija, layer = 00
        if (prefer != Kind.MP3 && b1 and 0xF6 == 0xF0) {
            val b2 = u(b, i + 2); val b3 = u(b, i + 3); val b4 = u(b, i + 4); val b5 = u(b, i + 5)
            val sfi = (b2 shr 2) and 0xF
            if (sfi >= ADTS_SR.size) return null
            val ch = ((b2 and 1) shl 2) or (b3 shr 6)
            val len = ((b3 and 3) shl 11) or (b4 shl 3) or (b5 shr 5)
            val headerLen = if (b1 and 1 == 1) 7 else 9
            if (len <= headerLen || ch == 0) return null
            return Header(Kind.ADTS, len, ADTS_SR[sfi], ch, 1024)
        }
        // MP3: 11 bitų sinchronizacija, Layer III (01)
        if (prefer != Kind.ADTS && b1 and 0xE0 == 0xE0 && (b1 shr 1) and 3 == 1) {
            val ver = (b1 shr 3) and 3 // 3 = MPEG-1, 2 = MPEG-2, 0 = MPEG-2.5
            if (ver == 1) return null
            val b2 = u(b, i + 2)
            val bri = b2 shr 4; val sri = (b2 shr 2) and 3
            if (bri == 0 || bri == 15 || sri == 3) return null
            val br = (if (ver == 3) MP3_BR_V1 else MP3_BR_V2)[bri] * 1000
            val sr = MP3_SR[ver][sri]
            val pad = (b2 shr 1) and 1
            val len = (if (ver == 3) 144 else 72) * br / sr + pad
            val ch = if (u(b, i + 3) shr 6 == 3) 1 else 2
            return Header(Kind.MP3, len, sr, ch, if (ver == 3) 1152 else 576)
        }
        return null
    }

    /**
     * Pirmasis patikimas kadras [from, end) intervale: antraštė, po kurios eina dar viena tos pačios rūšies
     * antraštė (kad netyčiniai 0xFF baitai duomenyse nebūtų palaikyti kadru). Grąžina poziciją ir antraštę.
     */
    fun sync(b: ByteArray, from: Int, end: Int, prefer: Kind? = null): Pair<Int, Header>? {
        var i = from
        while (i < end - 7) {
            val h = parse(b, i, end, prefer)
            if (h != null) {
                val n = i + h.length
                if (n + 7 <= end) {
                    val h2 = parse(b, n, end, h.kind)
                    if (h2 != null && h2.sampleRate == h.sampleRate) return i to h
                } else return null // reikia daugiau duomenų patikrinti
            }
            i++
        }
        return null
    }

    fun kindFromContentType(type: String?): Kind? {
        val t = type?.lowercase() ?: return null
        return when {
            "mpeg" in t && "url" !in t -> Kind.MP3   // audio/mpeg, ne mpegurl
            "aac" in t -> Kind.ADTS                  // audio/aac, audio/aacp, audio/x-aac
            else -> null
        }
    }
}
