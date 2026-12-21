package lt.radioza.library

import lt.radioza.Lang
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import lt.radioza.Changes
import lt.radioza.Network
import lt.radioza.RadioLog
import lt.radioza.catalog.Station
import lt.radioza.player.Relay
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Bibliotekos sinchronizacijos dokumentas – tas pats formatas kaip serverio `accounts.Library` ir web (docs/accounts.md):
 * `favorites` / `recent` (stoties uuid →), `playlists` (id →) ir `follows` (sekamo viešo grojaraščio id →);
 * kiekvienas įrašas su pakeitimo laiku `t` (ms),
 * ištrynimas – irgi įrašas (`del`). Sujungiant laimi naujesnis, lygūs – b. Stotys laikomos kaip JSON (Radio Browser laukai).
 */
class SyncDoc(
    val favorites: MutableMap<String, JSONObject> = LinkedHashMap(),
    val playlists: MutableMap<String, JSONObject> = LinkedHashMap(),
    val recent: MutableMap<String, JSONObject> = LinkedHashMap(),
    val follows: MutableMap<String, JSONObject> = LinkedHashMap(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("favorites", JSONObject(favorites as Map<*, *>))
        .put("playlists", JSONObject(playlists as Map<*, *>))
        .put("recent", JSONObject(recent as Map<*, *>))
        .put("follows", JSONObject(follows as Map<*, *>))

    /** Sekami vieši grojaraščiai (id) – naujausias sekimas pirmas (kaip web). */
    fun followIds(): List<String> = follows.filter { !it.value.optBoolean("del") }.entries
        .sortedByDescending { it.value.optLong("t") }.map { it.key }

    /** Mėgstamos – seniausia pirma (kaip programa jas kaupia). */
    fun favoriteStations(): List<Station> = stations(favorites.values.filter { !it.optBoolean("del") && it.has("station") }
        .sortedBy { it.optLong("t") }.map { it.getJSONObject("station") })

    /** Neseniai klausytos – naujausia pirma. */
    fun recentStations(): List<Station> = stations(recent.values.filter { it.has("station") }
        .sortedByDescending { it.optLong("t") }.map { it.getJSONObject("station") })

    /** Grojaraščio pakeitimas telefone: nežinomi laukai (iš naujesnio web) išlaikomi; „public“ rašomas visada. */
    fun putPlaylist(p: UserPlaylist, t: Long) {
        val old = playlists[p.id]
        playlists[p.id] = playlistJson(p, t).also { j ->
            if (old != null && !old.optBoolean("del")) old.keys().forEach { k -> if (!j.has(k)) j.put(k, old.get(k)) }
        }
    }

    fun userPlaylists(): List<UserPlaylist> = playlists.filter { !it.value.optBoolean("del") }.map { (id, p) ->
        UserPlaylist(id, p.optString("name").ifEmpty { Lang.t("Grojaraštis", "Playlist") },
            Station.listFromJson(p.optJSONArray("stations")?.toString() ?: "[]"),
            p.optLong("created").takeIf { it > 0 } ?: p.optLong("t"), p.optBoolean("public"))
    }.sortedBy { it.created }

    companion object {
        const val RECENT_MAX = 50

        fun parse(s: String): SyncDoc {
            val o = JSONObject(s)
            fun section(k: String): MutableMap<String, JSONObject> {
                val m = LinkedHashMap<String, JSONObject>()
                val x = o.optJSONObject(k) ?: return m
                x.keys().forEach { id -> x.optJSONObject(id)?.let { m[id] = it } }
                return m
            }
            return SyncDoc(section("favorites"), section("playlists"), section("recent"), section("follows"))
        }

        /** LWW – kaip serverio accounts.Merge ir web merge(): naujesnis laimi, lygūs – [b]; neseniai klausytų lieka 50. */
        fun merge(a: SyncDoc, b: SyncDoc): SyncDoc {
            fun m(x: Map<String, JSONObject>, y: Map<String, JSONObject>): MutableMap<String, JSONObject> {
                val out = LinkedHashMap(x)
                y.forEach { (k, v) -> val o = out[k]; if (o == null || v.optLong("t") >= o.optLong("t")) out[k] = v }
                return out
            }
            val rec = m(a.recent, b.recent).entries.sortedByDescending { it.value.optLong("t") }.take(RECENT_MAX)
            return SyncDoc(m(a.favorites, b.favorites), m(a.playlists, b.playlists), LinkedHashMap(rec.associate { it.key to it.value }),
                m(a.follows, b.follows))
        }

        /** Pirmas kartas (iki 0.22 sinchronizacijos nebuvo): esamos mėgstamos, neseniai klausytos ir grojaraščiai → dokumentas. */
        fun from(favorites: List<Station>, recent: List<Station>, playlists: List<UserPlaylist>, now: Long): SyncDoc {
            val d = SyncDoc()
            favorites.forEachIndexed { i, s -> d.favorites[s.uuid] = JSONObject().put("t", now - (favorites.size - i)).put("station", s.toJson()) }
            recent.forEachIndexed { i, s -> d.recent[s.uuid] = JSONObject().put("t", now - i).put("station", s.toJson()) }
            playlists.forEach { d.playlists[it.id] = playlistJson(it, now) }
            return d
        }

        fun playlistJson(p: UserPlaylist, t: Long): JSONObject = JSONObject().put("t", t).put("name", p.name)
            .put("created", if (p.created > 0) p.created else t).put("public", p.public)
            .put("stations", JSONArray(Station.listToJson(p.stations)))

        private fun stations(l: List<JSONObject>) = Station.listFromJson(JSONArray(l).toString())
    }
}

/**
 * RadioZA paskyra (el. paštas + slaptažodis, docs/accounts.md): prisijungus įrenginio mėgstamos, grojaraščiai ir neseniai
 * klausytos sujungiamos su paskyros (web, kiti telefonai), toliau kiekvienas pakeitimas siunčiamas serveriui.
 * Sesijos žetonas – prefs „radio“ (`account_token`), siunčiamas antraštėje `X-Radioza-Session`.
 * [Library] ir [Playlists] praneša apie pakeitimus; serverio atsakymas (sujungta) perrašo jų sąrašus.
 */
object Account {
    private const val DEBOUNCE_MS = 2000L
    private const val RESUME_MS = 60_000L

    private val h = Handler(Looper.getMainLooper())
    private val lock = Any()
    private lateinit var prefs: SharedPreferences
    private var file: File? = null
    private var doc = SyncDoc()
    /** Didėja su kiekvienu vietiniu pakeitimu – jei keitėsi siuntimo metu, siunčiama dar kartą. */
    private var version = 0

    @Volatile var email: String? = null; private set
    /** Rodomas vardas prie viešų grojaraščių (ne el. paštas); tuščias – dar nepasirinktas. */
    @Volatile var name: String = ""; private set
    /** Savo viešų grojaraščių id pradžia (serveris accounts.PublicPrefix) – viešas id „<prefiksas>-<grojaraščio id>“. */
    @Volatile var pubPrefix: String = ""; private set
    /** Sekami vieši grojaraščiai (naujausias pirmas). */
    @Volatile var follows: List<String> = emptyList(); private set
    @Volatile private var token: String? = null
    @Volatile var syncing = false; private set
    @Volatile var lastSync = 0L; private set
    @Volatile var lastError: String? = null; private set

    val signedIn: Boolean get() = token != null
    /** Be serverio paskyros neveikia (kaip ir srautai per serverį) – biblioteka lieka tik telefone. */
    val available: Boolean get() = Relay.enabled

    /** Po [Library.init] ir [Playlists.init]. */
    fun init(c: Context) {
        prefs = c.getSharedPreferences("radio", Context.MODE_PRIVATE)
        token = prefs.getString("account_token", null)
        email = prefs.getString("account_email", null)
        name = prefs.getString("account_name", null).orEmpty()
        pubPrefix = prefs.getString("account_pub", null).orEmpty()
        val f = File(c.applicationContext.filesDir, "library-sync.json")
        file = f
        doc = try { if (f.exists()) SyncDoc.parse(f.readText()) else null } catch (t: Throwable) {
            RadioLog.e("ACCOUNT", "library-sync.json", t); null
        } ?: SyncDoc.from(Library.favorites, Library.recent, Playlists.all, System.currentTimeMillis()).also { save(it) }
        Playlists.adoptPublic(doc.userPlaylists().filter { it.public }.map { it.id }.toSet())
        follows = doc.followIds()
        if (signedIn) syncSoon(500)
    }

    // ------------------------------------------------------------------ vietiniai pakeitimai (Library, Playlists)

    fun favoriteChanged(st: Station, on: Boolean) = change {
        doc.favorites[st.uuid] = if (on) JSONObject().put("t", now()).put("station", st.toJson()) else JSONObject().put("t", now()).put("del", true)
    }

    fun played(st: Station) = change {
        doc.recent[st.uuid] = JSONObject().put("t", now()).put("station", st.toJson())
        if (doc.recent.size > SyncDoc.RECENT_MAX) doc = SyncDoc.merge(doc, SyncDoc())
    }

    fun playlistChanged(p: UserPlaylist) = change { doc.putPlaylist(p, now()) }

    fun playlistDeleted(id: String) = change { doc.playlists[id] = JSONObject().put("t", now()).put("del", true) }

    /** Sekti / nebesekti kito žmogaus viešo grojaraščio (saugoma paskyroje, matoma ir web). */
    fun follow(publicId: String, on: Boolean) {
        change { doc.follows[publicId] = if (on) JSONObject().put("t", now()) else JSONObject().put("t", now()).put("del", true) }
        follows = synchronized(lock) { doc.followIds() }
        Changes.emit()
    }

    fun isFollowing(publicId: String) = publicId in follows

    /** Savo grojaraščio viešas id (nuorodai); be paskyros profilio – null. */
    fun publicId(playlistId: String): String? = pubPrefix.takeIf { it.isNotEmpty() }?.let { "$it-$playlistId" }

    private fun change(f: () -> Unit) {
        val d = synchronized(lock) { f(); version++; doc }
        save(d)
        if (signedIn) syncSoon(DEBOUNCE_MS)
    }

    private var lastT = 0L
    /** Pakeitimo laikas – kiekvienas vis didesnis (du greiti pakeitimi tą pačią ms nesusilygina). Kviečiama su [lock]. */
    private fun now(): Long = maxOf(System.currentTimeMillis(), lastT + 1).also { lastT = it }

    // ------------------------------------------------------------------ prisijungimas

    /** [done] – pagrindinėje gijoje: null (pavyko) arba klaidos tekstas vartotojui. */
    fun signIn(register: Boolean, mail: String, password: String, done: (String?) -> Unit) {
        thread(name = "account", isDaemon = true) {
            val body = JSONObject().put("email", mail.trim()).put("password", password).toString()
            val r = call("POST", if (register) "/v1/account/register" else "/v1/account/login", body, null)
            val err = when {
                r == null -> Lang.t("Nepavyko susisiekti su serveriu – patikrink internetą.", "Couldn't reach the server – check your internet connection.")
                r.first == 200 -> {
                    val o = runCatching { JSONObject(r.second) }.getOrNull()
                    val tok = o?.optString("token").orEmpty()
                    if (tok.isEmpty()) Lang.t("Serverio atsakymas be sesijos.", "The server response had no session.") else {
                        token = tok
                        email = o!!.optString("email", mail.trim())
                        prefs.edit().putString("account_token", tok).putString("account_email", email).apply()
                        profile(o)
                        RadioLog.i("ACCOUNT", if (register) "registracija" else "prisijungta")
                        null
                    }
                }
                else -> errorText(r)
            }
            if (err == null) sync()
            h.post { Changes.emit(); done(err) }
        }
    }

    /** Atsijungus šio įrenginio biblioteka išvaloma (lieka paskyroje) – kaip web; kitas prisijungęs jos nepaveldi. */
    fun signOut(done: () -> Unit) {
        val tok = token
        clearLocal()
        RadioLog.i("ACCOUNT", "atsijungta, biblioteka išvalyta")
        Changes.emit()
        done()
        if (tok != null) thread(name = "account", isDaemon = true) { call("POST", "/v1/account/logout", "{}", tok) }
    }

    /**
     * Paskyra ištrinama visam laikui (POST /v1/account/delete, patvirtinama slaptažodžiu; Google Play reikalauja
     * ištrynimo programoje). Pavyko – kaip atsijungus. [done] – pagrindinėje gijoje: null arba klaida.
     */
    fun delete(password: String, done: (String?) -> Unit) {
        val tok = token ?: return done(Lang.t("Prisijunk", "Please sign in"))
        thread(name = "account", isDaemon = true) {
            val r = call("POST", "/v1/account/delete", JSONObject().put("password", password).toString(), tok)
            val err = when {
                r == null -> Lang.t("Nepavyko susisiekti su serveriu – patikrink internetą.", "Couldn't reach the server – check your internet connection.")
                r.first == 200 -> null
                else -> errorText(r)
            }
            h.post {
                if (err == null) {
                    clearLocal()
                    RadioLog.i("ACCOUNT", "paskyra ištrinta")
                }
                Changes.emit()
                done(err)
            }
        }
    }

    /** Šio įrenginio paskyros duomenys ir biblioteka išvalomi (kitas prisijungęs jų nepaveldi). */
    private fun clearLocal() {
        token = null; email = null; lastSync = 0; lastError = null; name = ""; pubPrefix = ""; follows = emptyList()
        prefs.edit().remove("account_token").remove("account_email").remove("account_name").remove("account_pub").apply()
        val empty = SyncDoc()
        synchronized(lock) { doc = empty; version++ }
        Public.clear()
        save(empty)
        Library.replace(emptyList(), emptyList())
        Playlists.replace(emptyList())
    }

    /** Profilis iš prisijungimo ar GET /v1/account atsakymo: rodomas vardas, viešų grojaraščių prefiksas. */
    private fun profile(o: JSONObject) {
        name = o.optString("name")
        pubPrefix = o.optString("pubPrefix")
        prefs.edit().putString("account_name", name).putString("account_pub", pubPrefix).apply()
    }

    /** Rodomas vardas prie viešų grojaraščių (POST /v1/account/name); [done] – pagrindinėje gijoje: null arba klaida. */
    fun setName(n: String, done: (String?) -> Unit) {
        val tok = token ?: return done(Lang.t("Prisijunk", "Please sign in"))
        thread(name = "account", isDaemon = true) {
            val r = call("POST", "/v1/account/name", JSONObject().put("name", n.trim()).toString(), tok)
            val err = when {
                r == null -> Lang.t("Nepavyko susisiekti su serveriu – patikrink internetą.", "Couldn't reach the server – check your internet connection.")
                r.first == 200 -> { runCatching { profile(JSONObject(r.second)) }; null }
                else -> errorText(r)
            }
            h.post { Changes.emit(); done(err) }
        }
    }

    // ------------------------------------------------------------------ kitas serveris

    /**
     * Pasirinkti serverį [b] (tuščias – be serverio). Paskyra priklauso serveriui, todėl atsijungiama, bet – kitaip negu
     * [signOut] – stotys ir grojaraščiai lieka telefone: prisijungus naujame serveryje jie į jį perkeliami. Sekami
     * grojaraščiai lieka senajame, viešumas nepernešamas (kitur niekas nepaskelbiama be žmogaus žinios).
     * [done] – pagrindinėje gijoje.
     */
    fun changeServer(b: String, done: () -> Unit) {
        thread(name = "server", isDaemon = true) {
            synchronized(this) { // palaukti, kol baigsis vykstanti sinchronizacija
                val tok = token
                token = null // nuo čia senos sesijos niekam nesiunčiame
                if (tok != null && Network.up) call("POST", "/v1/account/logout", "{}", tok)
                Relay.use(b)
            }
            h.post {
                email = null; lastSync = 0; lastError = null; name = ""; pubPrefix = ""; follows = emptyList()
                prefs.edit().remove("account_token").remove("account_email").remove("account_name").remove("account_pub").apply()
                Playlists.adoptPublic(emptySet())
                val d = SyncDoc.from(Library.favorites, Library.recent, Playlists.all, System.currentTimeMillis())
                synchronized(lock) { doc = d; version++ }
                save(d)
                Public.clear()
                lt.radioza.player.Links.clear()
                lt.radioza.player.Health.serverChanged()
                lt.radioza.player.Player.serverChanged()
                Changes.emit()
                done()
            }
        }
    }

    // ------------------------------------------------------------------ sinchronizacija

    private val syncTask = Runnable { thread(name = "account-sync", isDaemon = true) { sync() } }

    fun syncSoon(delay: Long = DEBOUNCE_MS) {
        h.removeCallbacks(syncTask)
        h.postDelayed(syncTask, delay)
    }

    /** Programa grįžo į priekį – jei seniai sinchronizuota, parsisiųsti kitų įrenginių pakeitimus. */
    fun resumed() {
        if (signedIn && !syncing && System.currentTimeMillis() - lastSync > RESUME_MS) syncSoon(300)
    }

    /** Blokuoja (ne pagrindinėje gijoje). Siunčia visą dokumentą, perima sujungtą. */
    @Synchronized fun sync() {
        val tok = token ?: return
        if (!Network.up || !available) return
        syncing = true
        Changes.emit()
        try {
            // Vardas ir prefiksas – kartą per paleidimą (prisijungta iki 0.29 arba vardas pakeistas web).
            if (lastSync == 0L) call("GET", "/v1/account", null, tok)?.takeIf { it.first == 200 }
                ?.let { runCatching { profile(JSONObject(it.second)) } }
            val (sent, v) = synchronized(lock) { doc.toJson().toString() to version }
            val r = call("POST", "/v1/library", sent, tok)
            when {
                r == null -> lastError = Lang.t("Nėra ryšio su serveriu", "No connection to the server")
                r.first == 401 -> {
                    // Sesija nebegalioja (atsijungta kitur ar pasibaigė) – biblioteka lieka telefone.
                    RadioLog.i("ACCOUNT", "sesija nebegalioja")
                    token = null; email = null
                    prefs.edit().remove("account_token").remove("account_email").apply()
                    lastError = Lang.t("Prisijunk iš naujo", "Please sign in again")
                }
                r.first != 200 -> lastError = errorText(r)
                else -> {
                    val server = SyncDoc.parse(r.second)
                    val (merged, again) = synchronized(lock) {
                        // Pakeitimai, padaryti siuntimo metu, lieka (naujesni arba lygūs – vietiniai).
                        doc = SyncDoc.merge(server, doc)
                        doc to (version != v)
                    }
                    save(merged)
                    apply(merged)
                    Public.refreshFollowed(merged.followIds())
                    lastSync = System.currentTimeMillis()
                    lastError = null
                    RadioLog.i("ACCOUNT", "sinchronizuota: ${merged.favoriteStations().size} mėgst., ${merged.userPlaylists().size} grojaraščiai")
                    if (again) syncSoon(DEBOUNCE_MS)
                }
            }
        } catch (t: Throwable) {
            RadioLog.e("ACCOUNT", "sinchronizacija", t)
            lastError = Lang.t("Sinchronizuoti nepavyko", "Sync failed")
        } finally {
            syncing = false
            Changes.emit()
        }
    }

    /** Sujungtas dokumentas → programos sąrašai (pagrindinėje gijoje, kad ekranai nematytų pusinės būsenos). */
    private fun apply(d: SyncDoc) {
        val fav = d.favoriteStations()
        val rec = d.recentStations()
        val pls = d.userPlaylists()
        val fol = d.followIds()
        h.post {
            Library.replace(fav, rec)
            Playlists.replace(pls)
            follows = fol
            Changes.emit()
        }
    }

    private fun save(d: SyncDoc) {
        val f = file ?: return
        try {
            val s = synchronized(lock) { d.toJson().toString() }
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(s)
            if (!tmp.renameTo(f)) { f.writeText(s); tmp.delete() }
        } catch (t: Throwable) {
            RadioLog.e("ACCOUNT", "library-sync.json įrašymas", t)
        }
    }

    // ------------------------------------------------------------------ tinklas

    private fun errorText(r: Pair<Int, String>): String =
        runCatching { JSONObject(r.second).optString("error") }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?.replaceFirstChar { it.uppercase() }
            ?: if (r.first == 429) Lang.t("Per daug bandymų – pabandyk po 15 min.", "Too many attempts – try again in 15 min.")
            else Lang.t("Serverio klaida (${r.first})", "Server error (${r.first})")

    /** Užklausa su sesija, jei prisijungta (vieši grojaraščiai – [Public]). */
    internal fun get(path: String): Pair<Int, String>? = call("GET", path, null, token)

    /** (HTTP kodas, atsakymas) arba null – nėra ryšio. */
    private fun call(method: String, path: String, body: String?, session: String?): Pair<Int, String>? {
        val base = Relay.base
        if (base.isEmpty()) return null
        val r = request(base, method, path, body, session)
        // 401 be JSON – serveris nepriėmė programos (sesijos), ne paskyros: prisistatyti iš naujo.
        if (r?.first != 401 || r.second.startsWith("{")) return r
        Relay.rejected()
        return request(base, method, path, body, session)
    }

    private fun request(base: String, method: String, path: String, body: String?, session: String?): Pair<Int, String>? = try {
        val c = URL(base + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 8000
        c.readTimeout = 20_000
        c.useCaches = false
        Relay.api(c) // + X-Radioza-Lang: serverio klaidos ir laiškai – programos kalba
        if (session != null) c.setRequestProperty("X-Radioza-Session", session)
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        try {
            val code = c.responseCode
            val text = (if (code < 400) c.inputStream else c.errorStream)?.bufferedReader()?.readText().orEmpty()
            code to text
        } finally {
            c.disconnect()
        }
    } catch (t: Throwable) {
        RadioLog.i("ACCOUNT", "$path: ${t.javaClass.simpleName}")
        null
    }
}
