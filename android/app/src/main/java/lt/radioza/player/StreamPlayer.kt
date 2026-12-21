package lt.radioza.player

import android.media.AudioAttributes
import android.media.MediaPlayer
import lt.radioza.RadioLog
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * Interneto srautas. Pirmiausia greitas kelias [FastStream] (MP3 / AAC, startas < 1 s); HLS, „ICY“ ir nežinomi
 * formatai – android.media.MediaPlayer (jis prieš grodamas kaupia ~64 KB, todėl startuoja per 3–11 s).
 * Būsenos: PREPARING → PLAYING (pirmasis garsas) ↔ BUFFERING; bet kuri klaida ar per ilgas laukimas → onFail.
 * [onPlaying] kviečiamas, kai garsas tikrai eina.
 */
class StreamPlayer(
    private val onPlaying: () -> Unit,
    private val onFail: (String) -> Unit,
    /** Grojant garsas sustojo (buferis ištuštėjo) – [Player] gali sumažinti kokybę. */
    private val onStall: () -> Unit = {},
    private val prepareTimeoutMs: Long = 25_000, // 2026-12-03: 56–88 kbps srautai MediaPlayer'iui ruošiasi > 15 s
    private val bufferingTimeoutMs: Long = 8_000,
) {
    enum class St { IDLE, PREPARING, PLAYING, BUFFERING }

    private val h = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null
    private var duck = 1f
    private var gen = 0
    var state = St.IDLE
        private set
    var url: String? = null
        private set
    private var stateSince = 0L
    var bufferingEvents = 0
        private set
    private var fast: FastStream? = null
    /** Kuriuo keliu groja: „greitas …“ arba „MediaPlayer“. */
    var engine = ""
        private set

    private fun isHls(u: String) = u.contains(".m3u8", ignoreCase = true)

    fun start(u: String) {
        stop()
        val my = ++gen
        url = u
        bufferingEvents = 0
        set(St.PREPARING)
        RadioLog.i("STREAM", "jungiamasi: ${if (Relay.isRelay(u)) "per serverį → ${Relay.original(u)}" else u}")
        if (!isHls(u)) startFast(u, my) else startMp(u, my)
        watchdog(my)
    }

    private fun startFast(u: String, my: Int) {
        engine = "greitas"
        val f = FastStream(u, object : FastStream.Listener {
            override fun onPlaying(info: String) = h.post {
                if (my != gen) return@post
                engine = "greitas $info"
                set(St.PLAYING)
                RadioLog.i("STREAM", "groja – $info")
                onPlaying()
            }.let { }

            override fun onBuffering(on: Boolean) = h.post {
                if (my != gen) return@post
                if (on) { bufferingEvents++; set(St.BUFFERING); RadioLog.i("STREAM", "buferizuoja (greitas)"); onStall() }
                else if (state == St.BUFFERING) { set(St.PLAYING); RadioLog.i("STREAM", "buferis atsistatė") }
            }.let { }

            override fun onFail(why: String, fallback: Boolean) = h.post {
                if (my != gen) return@post
                fast = null
                if (fallback && Relay.isRelay(u)) fail("per serverį netinka ($why)") // MediaPlayer sesijos nesiunčia – Player bandys tiesiai
                else if (fallback) {
                    RadioLog.i("STREAM", "greitas kelias netinka ($why) – MediaPlayer")
                    startMp(u, my)
                } else fail("greitas: $why")
            }.let { }
        })
        fast = f
        f.setDuck(duck)
        f.start()
    }

    private fun startMp(u: String, my: Int) {
        engine = "MediaPlayer"
        val p = MediaPlayer()
        mp = p
        try {
            p.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            p.setOnPreparedListener { if (my == gen) { it.start(); applyVolume(); set(St.PLAYING); RadioLog.i("STREAM", "groja"); onPlaying() } }
            p.setOnInfoListener { _, what, _ ->
                if (my == gen) when (what) {
                    MediaPlayer.MEDIA_INFO_BUFFERING_START -> { bufferingEvents++; set(St.BUFFERING); RadioLog.i("STREAM", "buferizuoja"); onStall() }
                    MediaPlayer.MEDIA_INFO_BUFFERING_END -> { set(St.PLAYING); RadioLog.i("STREAM", "buferis atsistatė") }
                }
                false
            }
            p.setOnErrorListener { _, what, extra -> if (my == gen) fail("MediaPlayer klaida $what/$extra"); true }
            p.setOnCompletionListener { if (my == gen) fail("srautas baigėsi") }
            p.setDataSource(u)
            p.prepareAsync()
        } catch (t: Throwable) {
            fail("${t.javaClass.simpleName}: ${t.message}")
        }
    }

    private fun watchdog(my: Int) {
        h.postDelayed({
            if (my != gen) return@postDelayed
            val waited = SystemClock.elapsedRealtime() - stateSince
            // Greitas kelias: tyla, kurios grojimo gija pati nepastebi (duomenų neateina / garso išvestis užstrigo).
            val stuck = if (state == St.PLAYING || state == St.BUFFERING) fast?.poll() else null
            when {
                stuck != null -> fail(stuck)
                state == St.PREPARING && waited > prepareTimeoutMs -> fail("neprisijungė per ${prepareTimeoutMs / 1000} s")
                state == St.BUFFERING && waited > bufferingTimeoutMs -> fail("buferizuoja ilgiau nei ${bufferingTimeoutMs / 1000} s")
                else -> watchdog(my)
            }
        }, 1000)
    }

    private fun set(s: St) {
        state = s
        stateSince = SystemClock.elapsedRealtime()
    }

    private fun fail(why: String) {
        RadioLog.i("STREAM", "nepavyko: $why")
        stop()
        onFail(why)
    }

    /** Tinklas pasikeitė – per serverį grojantis srautas jungiasi iš naujo nuo to paties baito. */
    fun kick() { fast?.kick() }

    /** Trumpam pritildyti (navigacijos pranešimas): 1 – normaliai. */
    fun setDuck(f: Float) { duck = f; fast?.setDuck(f); applyVolume() }

    private fun applyVolume() {
        try { mp?.setVolume(duck, duck) } catch (t: Throwable) { RadioLog.e("STREAM", "garsumas", t) }
    }

    fun stop() {
        gen++
        h.removeCallbacksAndMessages(null)
        fast?.stop()
        fast = null
        mp?.let { p ->
            try { p.reset() } catch (_: Exception) {}
            try { p.release() } catch (_: Exception) {}
        }
        mp = null
        if (state != St.IDLE) RadioLog.i("STREAM", "sustabdyta")
        set(St.IDLE)
    }
}
