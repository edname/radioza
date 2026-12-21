package lt.radioza.player

import lt.radioza.Lang
import lt.radioza.BuildConfig
import lt.radioza.Network
import lt.radioza.RadioLog
import lt.radioza.catalog.Station
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import kotlin.concurrent.thread

/**
 * Savas serveris (docs/server.md, docs/api.md): stotis groja per jį – serveris laiko stoties buferį,
 * todėl startas greitas, o trumpam dingus ryšiui tęsiama nuo tos pačios vietos. Neveikiant – tiesiai iš stoties.
 *
 * Kuris serveris – pasirenka žmogus:
 * numatytas [DEFAULT], savas adresas arba „be serverio“ ([base] tuščias – viskas tiesiai iš stočių).
 * Prisistatoma sesija kaip naršyklė (`POST /v1/session`, slapukas `rz`) – programoje jokio rakto nėra.
 */
object Relay {
    const val DEFAULT = BuildConfig.RELAY_BASE
    private const val P_BASE = "server"
    private const val SESSION_MS = 300L * 24 * 3600_000 // serveris išduoda 400 parų

    /** Pasirinkto serverio adresas be „/“ gale; tuščias – be serverio. */
    @Volatile var base: String = DEFAULT; private set
    /** Per ką šįkart jau grota – pakeitus serverį sena nuoroda vis tiek atpažįstama ([original]). */
    private val used = java.util.concurrent.CopyOnWriteArraySet(listOf(DEFAULT))
    private var prefs: android.content.SharedPreferences? = null

    val enabled: Boolean get() = base.isNotEmpty()

    /** Svetainė naršyklei ir nuorodoms dalintis – be serverio lieka numatytoji. */
    val web: String get() = base.ifEmpty { DEFAULT }

    /** Serverio vardas žmogui: „radioza.lt“, „192.168.1.5:8090“. */
    fun host(b: String = web): String = b.substringAfter("://")

    /** Tik [lt.radioza.library.Account.changeServer] – ten sutvarkoma paskyra. */
    internal fun use(b: String) {
        base = b
        if (b.isNotEmpty()) used += b
        prefs?.edit()?.putString(P_BASE, b)?.apply()
        RadioLog.i("RELAY", "serveris: ${b.ifEmpty { "nenaudojamas" }}")
    }

    /**
     * Įvestas adresas → „https://host[:port]“ arba null. Be https – tik vietiniame tinkle: kitaip paskyros
     * slaptažodis keliautų atviru tekstu.
     */
    fun normalize(input: String): String? {
        val t = input.trim().trimEnd('/')
        if (t.isEmpty() || t.any { it.isWhitespace() }) return null
        val hasScheme = t.contains("://")
        val u = runCatching { java.net.URI(if (hasScheme) t else "x://$t") }.getOrNull() ?: return null
        val host = u.host?.lowercase() ?: return null
        if (u.userInfo != null || !u.rawPath.isNullOrEmpty() || u.rawQuery != null || u.rawFragment != null) return null
        val local = isLocal(host)
        if (!local && !host.contains('.')) return null
        val scheme = if (hasScheme) u.scheme.lowercase() else if (local) "http" else "https"
        if (scheme != "https" && !(scheme == "http" && local)) return null
        return "$scheme://$host" + if (u.port > 0) ":${u.port}" else ""
    }

    private fun isLocal(h: String): Boolean {
        if (h == "localhost" || h.endsWith(".local") || h.endsWith(".lan") || h.endsWith(".home.arpa")) return true
        val n = h.split('.').map { it.toIntOrNull() ?: return false }
        if (n.size != 4 || n.any { it !in 0..255 }) return false
        return n[0] == 10 || n[0] == 127 || (n[0] == 192 && n[1] == 168) || (n[0] == 172 && n[1] in 16..31) || (n[0] == 169 && n[1] == 254)
    }

    /** Ar [b] – RadioZA serveris (blokuoja): null – taip, kitaip klaidos tekstas vartotojui. */
    fun check(b: String): String? {
        val ok = try {
            val c = URL("$b/v1/ping").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.instanceFollowRedirects = false
            try {
                c.responseCode == 200 && JSONObject(c.inputStream.bufferedReader().use { it.readText().take(4096) }).let { it.optBoolean("ok") && it.has("version") }
            } finally { c.disconnect() }
        } catch (_: org.json.JSONException) {
            false
        } catch (t: Throwable) {
            RadioLog.i("RELAY", "$b: ${t.javaClass.simpleName}")
            return Lang.t("Nepavyko prisijungti prie ${host(b)}", "Couldn't connect to ${host(b)}")
        }
        return if (ok) null else Lang.t("${host(b)} – ne RadioZA serveris", "${host(b)} is not a RadioZA server")
    }

    /**
     * Atsitiktinis šio įdiegimo id (`X-Radioza-Client`) – serveris pagal jį skaičiuoja klausytojus populiariausių
     * stočių sąrašui (docs/server.md „Statistics and privacy“). Atsitiktinis (be telefono duomenų), dingsta ištrynus programą; serveris jo diske nesaugo.
     */
    @Volatile private var client = ""

    fun init(c: Context) {
        val p = c.getSharedPreferences("radio", Context.MODE_PRIVATE)
        prefs = p
        base = p.getString(P_BASE, null) ?: DEFAULT
        if (base.isNotEmpty()) used += base
        client = p.getString("client_id", null) ?: UUID.randomUUID().toString().also { p.edit().putString("client_id", it).apply() }
    }

    /** Srauto adresas per serverį arba null (serverio nėra; HLS serveris neperduoda). */
    fun streamUrl(st: Station, direct: String): String? =
        if (!enabled || direct.contains(".m3u8", true) || !(direct.startsWith("http://") || direct.startsWith("https://"))) null
        else "$base/v1/stream/${st.uuid}?u=${URLEncoder.encode(direct, "UTF-8")}"

    fun isRelay(u: String?): Boolean = u != null && used.any { u.startsWith("$it/v1/stream/") }

    /** Stoties adresas, kurį groja [u] (per serverį – iš `u=`), kitaip pats [u]. */
    fun original(u: String?): String? {
        if (!isRelay(u)) return u
        val q = u!!.substringAfter('?', "").split('&').firstOrNull { it.startsWith("u=") } ?: return u
        return URLDecoder.decode(q.substring(2), "UTF-8")
    }

    /** Tęsimas po trūkio: ta pati serverio „epocha“ ir pozicija (gautų baitų skaičius). */
    fun resumeUrl(u: String, epoch: String?, pos: Long): String =
        if (epoch == null) u else "$u&epoch=${URLEncoder.encode(epoch, "UTF-8")}&pos=$pos"

    /**
     * Prisistatyti serveriui (ne pagrindinėje gijoje – pirmą kartą gali reikėti sesijos). Kitam adresui, negu dabar
     * pasirinktas, sesija nesiunčiama.
     */
    fun authorize(c: HttpURLConnection) {
        val b = "${c.url.protocol}://${c.url.authority}"
        if (b != base) return
        session(b)?.let { c.setRequestProperty("Cookie", "rz=$it") }
        if (client.isNotEmpty()) c.setRequestProperty("X-Radioza-Client", client)
    }

    /** Serveris atsakė 401 „reikia sesijos“ – kitą kartą gaunama nauja. */
    fun rejected() {
        prefs?.edit()?.remove("session")?.apply()
        RadioLog.i("RELAY", "serveris nepriėmė sesijos")
    }

    /** Sesija serveriui [b]: „<adresas> <gauta ms> <slapukas>“ nustatymuose. */
    @Synchronized private fun session(b: String): String? {
        val now = System.currentTimeMillis()
        prefs?.getString("session", null)?.split(' ')?.let { (from, at, v) ->
            if (from == b && now - (at.toLongOrNull() ?: 0) < SESSION_MS) return v
        }
        return try {
            val c = URL("$b/v1/session").openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 6000
            c.readTimeout = 6000
            c.instanceFollowRedirects = false
            c.doOutput = true
            try {
                c.outputStream.use { }
                if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
                cookie(c.headerFields.filterKeys { it.equals("Set-Cookie", true) }.values.flatten())
                    ?.also { prefs?.edit()?.putString("session", "$b $now $it")?.apply() }
            } finally { c.disconnect() }
        } catch (t: Throwable) {
            RadioLog.i("RELAY", "sesijos gauti nepavyko: ${t.javaClass.simpleName} ${t.message ?: ""}")
            null
        }
    }

    /** Slapuko „rz“ reikšmė iš Set-Cookie antraščių. */
    internal fun cookie(headers: List<String>): String? = headers.firstOrNull { it.startsWith("rz=") }
        ?.substring(3)?.substringBefore(';')?.takeIf { Regex("[A-Za-z0-9_.-]{10,200}").matches(it) }

    /** Mūsų API užklausa (ne garso srautas): sesija + programos kalba (`X-Radioza-Lang: lt|en`) serverio tekstams. */
    fun api(c: HttpURLConnection) {
        authorize(c)
        c.setRequestProperty("X-Radioza-Lang", Lang.code)
    }

    fun eventsUrl(uuid: String) = "$base/v1/events?ids=$uuid"

    /** Stoties neseniai grotos dainos (serveris 0.9.13 `GET /v1/songs/<uuid>`). */
    fun songsUrl(uuid: String) = "$base/v1/songs/$uuid"

    /**
     * Paruošti stotis serveryje iš anksto (eilės kaimynės) – perjungus groja iš karto su buferiu. [targets] – stoties
     * uuid ir srautas (kokybės variantas), kurį grosime (serveris 0.9.10 `POST /v1/warm` JSON).
     */
    fun warm(targets: List<Pair<String, String>>) {
        if (!enabled || targets.isEmpty() || !Network.up) return
        val body = JSONObject().put("min", 10).put("stations", JSONArray().apply {
            targets.distinctBy { it.first }.take(20).forEach { (id, u) -> put(JSONObject().put("id", id).put("u", u)) }
        }).toString().toByteArray()
        thread(name = "warm", isDaemon = true) {
            try {
                val c = URL("$base/v1/warm").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.connectTimeout = 6000
                c.readTimeout = 6000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                api(c)
                c.outputStream.use { it.write(body) }
                val code = c.responseCode
                c.disconnect()
                if (code == 401) rejected()
                RadioLog.i("RELAY", "šildomos ${targets.size} stotys → $code")
            } catch (t: Throwable) {
                RadioLog.i("RELAY", "šildyti nepavyko: ${t.javaClass.simpleName}")
            }
        }
    }
}
