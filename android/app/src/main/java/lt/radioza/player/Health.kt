package lt.radioza.player

import android.content.Context
import android.content.SharedPreferences
import lt.radioza.Network
import lt.radioza.RadioLog
import lt.radioza.catalog.Same
import lt.radioza.catalog.Station
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Neveikiančios stotys (serveris `/v1/dead`, docs/api.md): programa praneša, ar stotis pradėjo groti, ar visi jos
 * srautai nepavyko (`/v1/health`); kelis kartus per ilgesnį laiką niekam negrojusi stotis sąrašuose nerodoma.
 * Ta pati radija skirtingais pavadinimais
 * (`/v1/same`, [Same]) rodoma vieną kartą. Biblioteka (mėgstamos, grojaraščiai) nefiltruojama.
 */
object Health {
    private const val REFRESH_MS = 30 * 60_000L
    private const val SAME_REFRESH_MS = 24 * 3600_000L
    private const val REPORT_EVERY_MS = 10 * 60_000L
    private lateinit var prefs: SharedPreferences
    @Volatile private var dead: Set<String> = emptySet()
    @Volatile private var loadedAt = 0L
    private lateinit var sameFile: File
    @Volatile private var same = Same()
    @Volatile private var sameAt = 0L
    private val sent = ConcurrentHashMap<String, Long>()

    fun init(c: Context) {
        prefs = c.getSharedPreferences("health", Context.MODE_PRIVATE)
        dead = prefs.getStringSet("dead", emptySet()).orEmpty().toSet()
        sameFile = File(c.filesDir, "same.json")
        refresh()
        thread(name = "same", isDaemon = true) {
            try { if (sameFile.exists() && same.size == 0) same = Same.parse(sameFile.readText()) } catch (_: Throwable) {}
        }
    }

    /** Pasirinktas kitas serveris – sąrašai iš jo (be serverio lieka paskutiniai). */
    fun serverChanged() { loadedAt = 0; sameAt = 0; sent.clear(); refresh() }

    /** Sąrašas be neveikiančių stočių, ta pati radija – vieną kartą. */
    fun visible(l: List<Station>?): List<Station>? {
        refresh()
        val d = dead
        return if (l == null) null else same.collapse(if (d.isEmpty()) l else l.filterNot { it.uuid in d })
    }

    private fun get(path: String): String {
        val c = URL(Relay.base + path).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        Relay.api(c)
        if (c.responseCode == 401) Relay.rejected()
        if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun refreshSame(now: Long) {
        if (now - sameAt < SAME_REFRESH_MS) return
        try {
            val raw = get("/v1/same")
            same = Same.parse(raw)
            sameAt = now
            File(sameFile.path + ".tmp").apply { writeText(raw); renameTo(sameFile) }
            RadioLog.i("HEALTH", "tos pačios radijos įrašų: ${same.size}")
        } catch (t: Throwable) {
            RadioLog.i("HEALTH", "dublių sąrašo gauti nepavyko: ${t.javaClass.simpleName}")
        }
    }

    private fun refresh() {
        val now = System.currentTimeMillis()
        if (!Relay.enabled || !Network.up || now - loadedAt < REFRESH_MS) return
        loadedAt = now
        thread(name = "dead", isDaemon = true) {
            try {
                refreshSame(now)
                val a = JSONObject(get("/v1/dead")).getJSONArray("ids")
                val s = (0 until a.length()).map { a.getString(it) }.toSet()
                dead = s
                prefs.edit().putStringSet("dead", s).apply()
                RadioLog.i("HEALTH", "neveikiančių stočių: ${s.size}")
            } catch (t: Throwable) {
                loadedAt = System.currentTimeMillis() - REFRESH_MS + 5 * 60_000L // vėl po 5 min
                RadioLog.i("HEALTH", "sąrašo gauti nepavyko: ${t.javaClass.simpleName}")
            }
        }
    }

    /** Galutinis bandymo rezultatas; ta pati stotis ir rezultatas – ne dažniau kaip kas 10 min. */
    fun report(uuid: String, ok: Boolean) {
        if (!Relay.enabled) return
        val k = "$uuid$ok"
        val now = System.currentTimeMillis()
        if (now - (sent[k] ?: 0L) < REPORT_EVERY_MS) return
        sent[k] = now
        if (ok && uuid in dead) dead = dead - uuid
        thread(name = "health", isDaemon = true) {
            try {
                val c = URL("${Relay.base}/v1/health?id=$uuid&ok=${if (ok) 1 else 0}").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.connectTimeout = 8000
                c.readTimeout = 8000
                Relay.api(c)
                c.responseCode
                c.disconnect()
            } catch (_: Throwable) {}
        }
    }
}
