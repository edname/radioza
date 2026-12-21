package lt.radioza.player

import android.os.Handler
import android.os.Looper
import lt.radioza.Changes
import lt.radioza.RadioLog
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * „Kas groja“: serveris skaito stoties ICY `StreamTitle` ir siunčia SSE (`/v1/events`). Sekama tik grojanti stotis;
 * pasikeitus dainai – [Changes.emit] (grotuvas, pranešimas, Android Auto).
 */
object Live {
    private val h = Handler(Looper.getMainLooper())

    /** Dabar grojanti daina („Atlikėjas - Daina“) arba tuščia. Sustabdžius lieka paskutinė (pasižiūrėti, nusifotografuoti). */
    @Volatile var title = ""; private set
    /** Stotis, kuriai priklauso [title]. */
    @Volatile private var titleOf: String? = null
    @Volatile private var uuid: String? = null
    @Volatile private var conn: HttpURLConnection? = null
    private var gen = 0

    /** Neseniai grota daina: kada (unix ms) ir pavadinimas. */
    data class Song(val t: Long, val title: String)

    /**
     * Sekamos stoties dainų istorija, naujausia pirma (serveris `GET /v1/songs/<uuid>`). Atnaujinama paleidus stotį ir pasikeitus dainai.
     */
    @Volatile var history: List<Song> = emptyList(); private set
    @Volatile private var historyOf: String? = null

    /** Kiek laiko rodoma paskutinė žinoma daina, kol stotis nepasakė dabartinės. */
    private const val LAST_MS = 30 * 60_000L

    /**
     * Paskutinė žinoma daina, kai stotis dabartinės dar neatsiuntė (pvz. „0R - …“ pavadinimą siunčia tik prasidėjus
     * kitai dainai – iki tol tuščia).
     */
    fun lastSong(): Song? {
        if (title.isNotEmpty() || uuid == null || historyOf != uuid) return null
        return history.firstOrNull()?.takeIf { System.currentTimeMillis() - it.t < LAST_MS }
    }

    /** Stoties dainos (blokuoja; null – nėra ryšio ar serverio klaida). */
    fun songs(id: String): List<Song>? = try {
        val c = URL(Relay.songsUrl(id)).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 10_000
        Relay.api(c)
        if (c.responseCode != 200) null
        else {
            val a = JSONObject(c.inputStream.bufferedReader().use { it.readText() }).optJSONArray("songs") ?: JSONArray()
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { o -> o.optString("title").trim().takeIf { it.isNotEmpty() }?.let { Song(o.optLong("t"), it) } }
            }
        }
    } catch (t: Throwable) {
        RadioLog.i("LIVE", "dainų istorija: ${t.javaClass.simpleName} ${t.message ?: ""}"); null
    }

    private fun loadHistory(id: String, my: Int) {
        thread(name = "songs", isDaemon = true) {
            val l = songs(id) ?: return@thread
            h.post { if (my == gen) { history = l; historyOf = id; Changes.emit() } }
        }
    }

    /** Sekti stotį [id] (null – nustoti, paskutinė daina lieka). Kviečiama pagrindinėje gijoje. */
    fun follow(id: String?) {
        if (id == uuid) return
        uuid = id
        val my = ++gen
        try { conn?.disconnect() } catch (_: Exception) {}
        if (id != null && id != titleOf && title.isNotEmpty()) { title = ""; titleOf = null; Changes.emit() }
        if (id != null && id != historyOf && history.isNotEmpty()) { history = emptyList(); historyOf = null }
        if (id == null || !Relay.enabled) return
        thread(name = "live", isDaemon = true) { loop(id, my) }
        loadHistory(id, my)
    }

    private fun loop(id: String, my: Int) {
        var fails = 0
        while (my == gen) {
            try {
                val c = URL(Relay.eventsUrl(id)).openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 60_000 // serveris kas 25 s siunčia „: ping“
                Relay.api(c)
                conn = c
                if (c.responseCode == 401) Relay.rejected()
                if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
                fails = 0
                c.inputStream.bufferedReader().useLines { lines ->
                    for (l in lines) {
                        if (my != gen) break
                        if (l.startsWith("data:")) onData(id, my, l.substring(5).trim())
                    }
                }
            } catch (t: Throwable) {
                if (my == gen) RadioLog.i("LIVE", "SSE nutrūko: ${t.javaClass.simpleName} ${t.message ?: ""}")
            }
            if (my != gen) return
            fails++
            Thread.sleep(minOf(30_000L, 2_000L * fails))
        }
    }

    private fun onData(id: String, my: Int, json: String) {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (o.optString("id") != id) return
        val t = o.optString("title").trim()
        h.post {
            if (my != gen || t == title) return@post
            title = t
            titleOf = id
            RadioLog.i("LIVE", "groja: $t")
            Changes.emit()
            if (t.isNotEmpty()) loadHistory(id, my) // serveris dainą įrašo prieš pranešdamas
        }
    }
}
