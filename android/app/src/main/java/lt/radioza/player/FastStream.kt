package lt.radioza.player

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.os.SystemClock
import lt.radioza.RadioLog
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlin.concurrent.thread

/**
 * Greitas interneto radijo grotuvas (2026-12-03): MediaPlayer prieš grodamas kaupia ~64 KB (3–11 s tyla),
 * o Icecast serveriai prisijungus iškart atsiunčia kelių sekundžių atsargą. Čia: HTTP → MP3 / ADTS kadrai →
 * MediaCodec → AudioTrack, groti pradedama sukaupus ~0,5 s garso.
 *
 * Dvi gijos: tinklas skaito kiek gauna į [ByteQueue] (per serverį – iškart ~12 s atsarga), dekoderis groja iš jos.
 * Per serverį ([Relay]) nutrūkus ryšiui jungiamasi iš naujo nuo to paties baito, kol telefone dar yra atsargos –
 * garsas nenutrūksta. Tiesiai iš stoties – kaip anksčiau: klaida → [Listener.onFail].
 * [listener] kviečiamas iš fono gijų (StreamPlayer perkelia į pagrindinę giją).
 */
class FastStream(private val url: String, private val listener: Listener) {
    interface Listener {
        fun onPlaying(info: String)
        fun onBuffering(on: Boolean)
        /** [fallback] – formatas netinka greitam keliui (HLS, ICY, nežinomas): verta bandyti MediaPlayer. */
        fun onFail(why: String, fallback: Boolean)
    }

    private class Unsupported(msg: String) : Exception(msg)

    @Volatile private var stopped = false
    @Volatile private var conn: HttpURLConnection? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var duck = 1f
    @Volatile var lastDataAt = 0L
        private set
    /** Nuo kada dekoderis laukia duomenų iš [queue] (0 – nelaukia) ir ar AudioTrack jau groja – [poll] tylai aptikti. */
    @Volatile private var waitingSince = 0L
    @Volatile private var trackPlaying = false
    private val underrun = java.util.concurrent.atomic.AtomicBoolean(false)
    private val watch = SilenceWatch()

    private val relay = Relay.isRelay(url)
    /** Telefono atsarga: ~1 MB ≈ 60 s 128 kbps garso (serveris iš karto atiduoda ~12 s). */
    private val queue = ByteQueue(1 shl 20)
    /** Serverio „epocha“ ir kito laukiamo baito pozicija – tęsimui po trūkio. */
    @Volatile private var epoch: String? = null
    @Volatile private var nextPos = 0L

    fun start() {
        thread(name = "fast-stream", isDaemon = true) { run() }
    }

    fun stop() {
        stopped = true
        queue.close()
        try { conn?.disconnect() } catch (_: Exception) {}
        // Užstrigęs blokuojantis AudioTrack.write() grįžta tik sustabdžius takelį – kitaip grojimo gija liktų kabėti.
        try { track?.pause() } catch (_: Exception) {}
    }

    /**
     * Kas sekundę iš [StreamPlayer] (pagrindinė gija): tyla, kurios grojimo gija pati nepastebi ([SilenceWatch]).
     * Laukiant duomenų – [Listener.onBuffering] (StreamPlayer po 8 s jungiasi iš naujo); užstrigus garso išvesčiai –
     * grąžinama priežastis, StreamPlayer tai laiko klaida.
     */
    fun poll(): String? {
        if (stopped) return null
        val t = track
        val head = if (trackPlaying && t != null) {
            try { t.playbackHeadPosition.toLong() and 0xFFFFFFFFL } catch (_: Exception) { null }
        } else null
        val now = SystemClock.elapsedRealtime()
        val w = waitingSince
        return when (watch.check(now, w, head)) {
            SilenceWatch.Verdict.STARVED -> { startUnderrun("duomenų nėra ${(now - w) / 1000} s"); null }
            SilenceWatch.Verdict.FROZEN -> "garso išvestis nejuda (AudioTrack užstrigo)"
            null -> null
        }
    }

    private fun startUnderrun(why: String) {
        if (underrun.compareAndSet(false, true)) {
            RadioLog.i("FAST", "strigimas: $why, atsargoje ${queue.available / 1024} KB")
            listener.onBuffering(true)
        }
    }

    private fun endUnderrun() {
        if (underrun.compareAndSet(true, false)) listener.onBuffering(false)
    }

    /** Tinklas pasikeitė (Wi-Fi ↔ mobilus): per serverį – iškart naujas ryšys nuo to paties baito, nelaukiant laiko ribos. */
    fun kick() {
        if (relay && !stopped) try { conn?.disconnect() } catch (_: Exception) {}
    }

    fun setDuck(f: Float) { duck = f; applyVolume() }

    private fun applyVolume() {
        try { track?.setVolume(duck) } catch (e: Throwable) { RadioLog.e("FAST", "garsumas", e) }
    }

    private fun open(from: String = url): HttpURLConnection {
        var u = from
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 8000
            // Serveris siunčia nuolat – 6 s tylos reiškia nutrūkusį ryšį (jungiamasi iš naujo, garsas groja iš atsargos).
            c.readTimeout = if (relay) 6_000 else 10_000
            c.setRequestProperty("User-Agent", "AZRadio/0.16")
            if (relay) Relay.authorize(c)
            c.setRequestProperty("Icy-MetaData", "0")
            conn = c
            val code = try { c.responseCode } catch (e: java.io.IOException) {
                // Seni SHOUTcast atsako „ICY 200 OK“ – HttpURLConnection jo nesupranta, MediaPlayer supranta.
                if (e.message?.contains("ICY", true) == true || e.message?.contains("status line", true) == true) throw Unsupported("ICY atsakymas")
                throw e
            }
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: throw Exception("nukreipimas be adreso")
                c.disconnect()
                u = URI(u).resolve(loc).toString()
                return@repeat
            }
            if (code == 401 && relay) Relay.rejected()
            if (code != 200) throw Exception("HTTP $code")
            if (relay) {
                epoch = c.getHeaderField("X-Radioza-Epoch")
                nextPos = c.getHeaderField("X-Radioza-Pos")?.toLongOrNull() ?: 0L
            }
            return c
        }
        throw Exception("per daug nukreipimų")
    }

    private fun run() {
        val t0 = SystemClock.elapsedRealtime()
        var codec: MediaCodec? = null
        try {
            val c = open()
            val type = c.contentType
            if (type != null && type.contains("mpegurl", true)) throw Unsupported("HLS")
            val prefer = AudioFrames.kindFromContentType(type)
            thread(name = "fast-net", isDaemon = true) { reader(c) }
            val inp = queue.input()
            val buf = ByteArray(64 * 1024)
            var len = 0
            fun fill(): Boolean {
                if (len == buf.size) return true
                waitingSince = SystemClock.elapsedRealtime()
                val n = try { inp.read(buf, len, buf.size - len) } finally { waitingSince = 0L }
                if (n < 0) return false
                if (n > 0) { len += n; lastDataAt = SystemClock.elapsedRealtime() }
                return true
            }

            // 1. Pirmas patikimas kadras
            var first: Pair<Int, AudioFrames.Header>? = null
            while (!stopped && first == null) {
                if (!fill()) throw Exception("srautas baigėsi prieš pirmą kadrą")
                first = AudioFrames.sync(buf, 0, len, prefer)
                if (first == null && len >= 48 * 1024) throw Unsupported("kadrų nerasta (${type ?: "be tipo"})")
            }
            if (stopped) return
            var (pos, h) = first!!
            val kind = h.kind

            // 2. Dekoderis
            val mime = if (kind == AudioFrames.Kind.MP3) MediaFormat.MIMETYPE_AUDIO_MPEG else MediaFormat.MIMETYPE_AUDIO_AAC
            val fmt = MediaFormat.createAudioFormat(mime, h.sampleRate, h.channels)
            if (kind == AudioFrames.Kind.ADTS) fmt.setInteger(MediaFormat.KEY_IS_ADTS, 1)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(fmt, null, null, 0)
            codec.start()
            val info = MediaCodec.BufferInfo()
            var outRate = h.sampleRate
            var outCh = h.channels
            var written = 0L // PCM baitai į AudioTrack
            var playing = false
            var pts = 0L
            var framesIn = 0

            fun newTrack() {
                track?.let { try { it.release() } catch (_: Exception) {} }
                val mask = if (outCh == 1) AudioFormat.CHANNEL_OUT_MONO else AudioFormat.CHANNEL_OUT_STEREO
                val min = AudioTrack.getMinBufferSize(outRate, mask, AudioFormat.ENCODING_PCM_16BIT)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(outRate).setChannelMask(mask).build())
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(min, outRate * outCh * 2)) // ~1 s
                    .build()
                track = t
                written = 0
                playing = false
                trackPlaying = false
                applyVolume()
            }
            newTrack()
            val startAfter = { outRate * outCh * 2 / 2 } // ~0,5 s PCM

            fun drain() {
                while (true) {
                    val oi = codec.dequeueOutputBuffer(info, 0)
                    when {
                        oi >= 0 -> {
                            val ob = codec.getOutputBuffer(oi)
                            if (ob != null && info.size > 0) {
                                ob.position(info.offset); ob.limit(info.offset + info.size)
                                val t = track!!
                                if (!playing && written + info.size >= startAfter()) {
                                    t.play(); playing = true; trackPlaying = true
                                    listener.onPlaying("${kind.name} ${outRate / 1000} kHz ${if (outCh == 1) "mono" else "stereo"}, " +
                                        "groja po ${SystemClock.elapsedRealtime() - t0} ms" +
                                        if (relay) ", per serverį (atsarga ${queue.available / 1024} KB)" else "")
                                }
                                // Kol negroja, rašome be blokavimo į buferį; grojant – blokuojant (tempą diktuoja garsas).
                                val n = t.write(ob, info.size, if (playing) AudioTrack.WRITE_BLOCKING else AudioTrack.WRITE_NON_BLOCKING)
                                // Neigiamas – takelis neveikia (pvz. ERROR_DEAD_OBJECT pasikeitus garso išvesčiai): anksčiau
                                // ignoruota, dekoderis „grojo“ tylą be galo. Klaida → StreamPlayer jungiasi iš naujo su nauju takeliu.
                                if (n < 0 && !stopped) throw Exception("AudioTrack klaida $n")
                                if (n > 0) written += n
                            }
                            codec.releaseOutputBuffer(oi, false)
                        }
                        oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val f = codec.outputFormat
                            val r = f.getInteger(MediaFormat.KEY_SAMPLE_RATE); val ch = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (r != outRate || ch != outCh) { outRate = r; outCh = ch; newTrack() } // pvz. HE-AAC: 24 → 48 kHz
                        }
                        else -> return
                    }
                }
            }

            // 3. Kadrai → dekoderis → AudioTrack
            while (!stopped) {
                // Visi pilni kadrai buferyje
                while (!stopped) {
                    val hh = AudioFrames.parse(buf, pos, len, kind)
                    if (hh == null) {
                        // Sinchronizacija prarasta (pvz. ICY metaduomenys ar sugadintas kadras): ieškome kitos antraštės.
                        if (len - pos < 7) break
                        var j = pos + 1
                        while (j < len - 7 && AudioFrames.parse(buf, j, len, kind) == null) j++
                        pos = j
                        if (len - pos < 7) break
                        continue
                    }
                    if (pos + hh.length > len) break
                    var ii = codec.dequeueInputBuffer(5_000)
                    while (ii < 0 && !stopped) { drain(); ii = codec.dequeueInputBuffer(5_000) }
                    if (stopped) break
                    codec.getInputBuffer(ii)!!.apply { clear(); put(buf, pos, hh.length) }
                    codec.queueInputBuffer(ii, 0, hh.length, pts, 0)
                    pts += hh.samples * 1_000_000L / hh.sampleRate
                    pos += hh.length
                    drain()
                    // 2026-12-04 M-1 Plius aacp64: dekoderis kadrus atmeta („Invalid AAC stream“), garso nėra, o anksčiau
                    // laukta 25 s. ~300 kadrų (5–7 s garso) be grojimo – greitas kelias netinka: MediaPlayer / kitas srautas.
                    if (!playing && ++framesIn > 300) throw Unsupported("dekoderis negrąžina garso ($kind)")
                }
                // Perkelti likutį į pradžią ir skaityti daugiau
                if (pos > 0) { System.arraycopy(buf, pos, buf, 0, len - pos); len -= pos; pos = 0 }
                val before = SystemClock.elapsedRealtime()
                if (!fill()) throw Exception("srautas baigėsi")
                // Ilgas skaitymas grojant – buferis greičiausiai ištuštėjo
                val waited = SystemClock.elapsedRealtime() - before
                if (playing && waited > 1500) startUnderrun("laukta ${waited / 1000} s")
                else if (waited < 200) endUnderrun()
            }
        } catch (e: Unsupported) {
            if (!stopped) listener.onFail(e.message ?: "netinka", true)
        } catch (e: Throwable) {
            if (!stopped) listener.onFail("${e.javaClass.simpleName}: ${e.message}", false)
        } finally {
            stopped = true
            queue.close()
            try { conn?.disconnect() } catch (_: Exception) {}
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            track?.let { try { it.pause(); it.flush(); it.release() } catch (_: Exception) {} }
            track = null
        }
    }

    /**
     * Tinklo gija: viskas, kas ateina, – į [queue]. Per serverį nutrūkus – jungiamasi iš naujo nuo [nextPos]
     * (tol, kol sustabdyta; jei atsarga baigiasi, StreamPlayer po 8 s buferizavimo pats sustabdo ir Player jungiasi iš naujo).
     */
    private fun reader(first: HttpURLConnection) {
        try {
            readLoop(first)
        } catch (t: Throwable) { // netikėta klaida neturi nuversti programos – dekoderis gaus ją kaip srauto klaidą
            if (!stopped) queue.close(java.io.IOException("${t.javaClass.simpleName}: ${t.message}", t))
        }
    }

    private fun readLoop(first: HttpURLConnection) {
        var c = first
        val b = ByteArray(16 * 1024)
        while (!stopped) {
            try {
                val inp = c.inputStream
                while (!stopped) {
                    val n = inp.read(b)
                    if (n < 0) throw java.io.EOFException("srautas baigėsi")
                    if (n == 0) continue
                    lastDataAt = SystemClock.elapsedRealtime()
                    nextPos += n
                    if (!queue.write(b, 0, n)) return
                }
            } catch (e: java.io.IOException) {
                if (stopped) return
                try { c.disconnect() } catch (_: Exception) {}
                if (!relay) { queue.close(e); return }
                RadioLog.i("FAST", "ryšys su serveriu nutrūko (${e.javaClass.simpleName}) – tęsiama nuo $nextPos B, atsargoje ${queue.available / 1024} KB")
                var tries = 0
                while (!stopped) {
                    Thread.sleep(if (tries++ == 0) 200L else 1000L)
                    try {
                        c = open(Relay.resumeUrl(url, epoch, nextPos))
                        val resumed = c.getHeaderField("X-Radioza-Resumed") == "1"
                        RadioLog.i("FAST", if (resumed) "tęsiama be praradimų (bandymas $tries)" else "tęsti nepavyko – dalis praleista (bandymas $tries)")
                        break
                    } catch (e2: Exception) {
                        if (stopped) return
                        if (tries % 5 == 1) RadioLog.i("FAST", "jungiamasi prie serverio iš naujo: ${e2.javaClass.simpleName} ${e2.message ?: ""}")
                    }
                }
            }
        }
    }
}
