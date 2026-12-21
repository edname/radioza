package lt.radioza.library

import lt.radioza.Lang
import android.content.Context
import lt.radioza.RadioLog
import lt.radioza.catalog.Station
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Vartotojo grojaraštis („Drum and bass“ ir pan.): stotys ta tvarka, kuria pridėtos. [public] – matomas kitiems
 * (Klausytojų grojaraščiai, docs/accounts.md „Public playlists“); skelbti galima tik prisijungus.
 */
data class UserPlaylist(val id: String, val name: String, val stations: List<Station> = emptyList(), val created: Long = 0,
                        val public: Boolean = false) {
    fun has(uuid: String) = stations.any { it.uuid == uuid }
}

/**
 * Savi grojaraščiai.
 * Saugoma `files/playlists.json` (atskirai nuo didelio `radio.xml`), įrašoma per laikiną failą ir pervadinimą –
 * kaip ir mėgstamos, išlieka po paleidimo iš naujo ir atnaujinimo; dingsta tik ištrynus programą.
 */
object Playlists {
    @Volatile var all: List<UserPlaylist> = emptyList(); private set
    private var file: File? = null

    fun init(c: Context) {
        if (file != null) return
        val f = File(c.applicationContext.filesDir, "playlists.json")
        file = f
        all = try { if (f.exists()) fromJson(f.readText()) else emptyList() } catch (t: Throwable) {
            RadioLog.e("WORLD", "playlists.json", t); emptyList()
        }
    }

    fun get(id: String) = all.firstOrNull { it.id == id }

    fun create(name: String, now: Long = System.currentTimeMillis()): UserPlaylist {
        val p = UserPlaylist("u$now", cleanName(name), emptyList(), now)
        all = all + p
        save()
        Account.playlistChanged(p)
        return p
    }

    /**
     * Naujas grojaraštis su jau esamo sąrašo stotimis (šalis, žanras…), kad būtų galima išsivalyti, ko nereikia.
     * Be dublikatų, iki 2000 (serverio riba).
     */
    fun createFrom(name: String, stations: List<Station>, now: Long = System.currentTimeMillis()): UserPlaylist {
        val p = UserPlaylist("u$now", cleanName(name), stations.distinctBy { it.uuid }.take(2000), now)
        all = all + p
        save()
        Account.playlistChanged(p)
        return p
    }

    fun rename(id: String, name: String) = change(id) { it.copy(name = cleanName(name)) }

    fun delete(id: String) { all = all.filter { it.id != id }; save(); Account.playlistDeleted(id) }

    /** Paskyros sinchronizacija arba atsijungimas – be [Account] pranešimų. */
    fun replace(l: List<UserPlaylist>) { all = l; save() }

    /** Jau esanti stotis nepridedama antrą kartą. */
    fun add(id: String, ws: Station) = change(id) { if (it.has(ws.uuid)) it else it.copy(stations = it.stations + ws) }

    /** Grąžinti stotį į tą pačią vietą („Atšaukti“ po pašalinimo). */
    fun insert(id: String, ws: Station, at: Int) = change(id) {
        if (it.has(ws.uuid)) it else it.copy(stations = it.stations.toMutableList().apply { add(at.coerceIn(0, size), ws) })
    }

    fun remove(id: String, uuid: String) = change(id) { it.copy(stations = it.stations.filter { s -> s.uuid != uuid }) }

    /**
     * Iki 0.29 telefonas „public“ nelaikė (jį išlaikydavo tik sinchronizacijos dokumente) – paleidus pažymima pagal
     * dokumentą, kad pirmas pakeitimas telefone netyčia nepadarytų web paskelbto grojaraščio privačiu.
     */
    fun adoptPublic(ids: Set<String>) {
        val l = all.map { it.copy(public = it.id in ids) }
        if (l != all) { all = l; save() }
    }

    /** Viešas (true) arba privatus; serveris jį įtraukia į viešų sąrašą po sinchronizacijos. */
    fun setPublic(id: String, on: Boolean) = change(id) { it.copy(public = on) }

    private fun change(id: String, f: (UserPlaylist) -> UserPlaylist) {
        val old = get(id) ?: return
        val new = f(old)
        if (new == old) return
        all = all.map { if (it.id == id) new else it }
        save()
        Account.playlistChanged(new)
    }

    fun cleanName(s: String) = s.replace(Regex("\\s+"), " ").trim().take(60).ifEmpty { Lang.t("Mano grojaraštis", "My playlist") }

    private fun save() {
        val f = file ?: return
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(toJson(all))
            if (!tmp.renameTo(f)) { f.writeText(tmp.readText()); tmp.delete() }
        } catch (t: Throwable) {
            RadioLog.e("WORLD", "grojaraščių įrašymas", t)
        }
    }

    // ---- grynas JSON (testuojamas JVM)

    fun toJson(l: List<UserPlaylist>): String = JSONArray().apply {
        l.forEach { p ->
            put(JSONObject().put("id", p.id).put("name", p.name).put("created", p.created).put("public", p.public)
                .put("stations", JSONArray(Station.listToJson(p.stations))))
        }
    }.toString()

    fun fromJson(s: String): List<UserPlaylist> {
        val a = JSONArray(s)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id").ifEmpty { return@mapNotNull null }
            UserPlaylist(id, o.optString("name"), Station.listFromJson(o.optJSONArray("stations")?.toString() ?: "[]"), o.optLong("created"),
                o.optBoolean("public"))
        }
    }
}
