package lt.radioza.library

import lt.radioza.Lang
import android.content.Context
import lt.radioza.Changes
import lt.radioza.RadioLog
import lt.radioza.catalog.Station
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import kotlin.concurrent.thread

/** Viešas grojaraštis, kaip jį mato kiti (serverio accounts.PublicPlaylist; sąraše – tik 4 stotys viršeliui). */
data class PubList(
    val id: String,
    val name: String,
    val author: String,
    val count: Int,
    val followers: Int,
    val stations: List<Station> = emptyList(),
    val mine: Boolean = false,
    val t: Long = 0,
    /** Nebėra (ištrintas ar padarytas privačiu) – sekamam rodoma „Pašalinti iš bibliotekos“. */
    val gone: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("name", name).put("author", author).put("count", count)
        .put("followers", followers).put("t", t).put("gone", gone).put("stations", JSONArray(Station.listToJson(stations)))

    companion object {
        fun parse(o: JSONObject): PubList? {
            val id = o.optString("id").ifEmpty { return null }
            return PubList(id, o.optString("name").ifEmpty { Lang.t("Grojaraštis", "Playlist") }, o.optString("author"), o.optInt("count"),
                o.optInt("followers"), Station.listFromJson(o.optJSONArray("stations")?.toString() ?: "[]"),
                o.optBoolean("mine"), o.optLong("t"), o.optBoolean("gone"))
        }

        fun parseList(s: String): List<PubList> {
            val a = JSONObject(s).optJSONArray("playlists") ?: return emptyList()
            return (0 until a.length()).mapNotNull { i -> a.optJSONObject(i)?.let { parse(it) } }
        }
    }
}

/**
 * Klausytojų (vieši) grojaraščiai – serverio GET /v1/playlists?q= ir /v1/playlists/<id> (docs/api.md). Sekamų grojaraščių
 * visos stotys laikomos `files/public-cache.json`, kad pradžios ekranas ir Android Auto juos rodytų ir be tinklo.
 */
object Public {
    private const val REFRESH_MS = 30 * 60_000L

    private val lock = Any()
    private var file: File? = null
    private val cache = LinkedHashMap<String, PubList>()
    private val fetchedAt = HashMap<String, Long>()

    fun init(c: Context) {
        val f = File(c.applicationContext.filesDir, "public-cache.json")
        file = f
        try {
            if (f.exists()) {
                val a = JSONArray(f.readText())
                synchronized(lock) { for (i in 0 until a.length()) PubList.parse(a.getJSONObject(i))?.let { cache[it.id] = it } }
            }
        } catch (t: Throwable) {
            RadioLog.e("PUBLIC", "public-cache.json", t)
        }
    }

    fun cached(id: String): PubList? = synchronized(lock) { cache[id] }

    /** Sekami grojaraščiai iš kešo (dar neparsisiųstas – su laikinu pavadinimu). */
    fun followed(): List<PubList> = Account.follows.map { id -> cached(id) ?: PubList(id, Lang.t("Grojaraštis", "Playlist"), "", 0, 0) }

    /** Paieška / populiariausi (blokuoja); null – nėra ryšio ar serverio klaida. */
    fun list(q: String = "", limit: Int = 30): List<PubList>? {
        val path = "/v1/playlists?limit=$limit" + if (q.isNotBlank()) "&q=" + URLEncoder.encode(q.trim(), "UTF-8") else ""
        val r = Account.get(path) ?: return null
        if (r.first != 200) { RadioLog.i("PUBLIC", "sąrašas: HTTP ${r.first}"); return null }
        return runCatching { PubList.parseList(r.second) }.getOrNull()
    }

    /** Vienas su visomis stotimis (blokuoja); gone=true – nebėra; null – nėra ryšio. Sekami įrašomi į kešą. */
    fun fetch(id: String): PubList? {
        val r = Account.get("/v1/playlists/" + URLEncoder.encode(id, "UTF-8")) ?: return null
        val p = when (r.first) {
            200 -> runCatching { PubList.parse(JSONObject(r.second)) }.getOrNull() ?: return null
            404 -> (cached(id) ?: PubList(id, Lang.t("Grojaraštis nerastas", "Playlist not found"), "", 0, 0)).copy(gone = true, stations = emptyList(), count = 0)
            else -> { RadioLog.i("PUBLIC", "$id: HTTP ${r.first}"); return null }
        }
        remember(p)
        return p
    }

    /** Peržiūrėtas ar sekamas – į kešą (laikomi tik sekami, kiti – iki kito įrašymo). */
    fun remember(p: PubList) {
        synchronized(lock) { cache[p.id] = p; fetchedAt[p.id] = System.currentTimeMillis() }
        save()
        Changes.emit()
    }

    /** Po sinchronizacijos: sekamų grojaraščių stotys atnaujinamos (ne dažniau kaip kas 30 min.). */
    fun refreshFollowed(ids: List<String>) {
        val now = System.currentTimeMillis()
        val due = synchronized(lock) { ids.filter { now - (fetchedAt[it] ?: 0) > REFRESH_MS } }
        if (due.isEmpty()) return
        thread(name = "public", isDaemon = true) { due.forEach { fetch(it) } }
    }

    /** Atsijungus – kitas prisijungęs nepaveldi. */
    fun clear() {
        synchronized(lock) { cache.clear(); fetchedAt.clear() }
        save()
    }

    private fun save() {
        val f = file ?: return
        try {
            val keep = Account.follows.toSet()
            val s = synchronized(lock) { JSONArray().apply { cache.values.filter { it.id in keep }.forEach { put(it.toJson()) } }.toString() }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(s)
            if (!tmp.renameTo(f)) { f.writeText(s); tmp.delete() }
        } catch (t: Throwable) {
            RadioLog.e("PUBLIC", "public-cache.json įrašymas", t)
        }
    }
}
