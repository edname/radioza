package lt.radioza.catalog

import lt.radioza.Network
import lt.radioza.RadioLog
import org.json.JSONArray
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.net.URLEncoder

/**
 * Atviras Radio Browser katalogas (api.radio-browser.info). Radio Garden netinka:
 * oficialaus API nėra, programinė prieiga blokuojama, taisyklės draudžia naudoti turinį.
 * Tinklo funkcijos blokuoja – kviesti ne pagrindinėje gijoje; be interneto grąžina null.
 */
object RadioBrowser {
    const val USER_AGENT = "AZRadio/0.38"
    /** Atsarginiai serveriai, jei DNS „all.api.radio-browser.info“ nepasiekiamas. */
    private val FALLBACK_SERVERS = listOf("de1", "nl1", "at1", "de2", "fi1").map { "$it.api.radio-browser.info" }
    private const val COMMON = "hidebroken=true&order=clickcount&reverse=true"
    private const val DAY_MS = 24 * 3600_000L

    /** API atsakymų talpykla (šalių sąrašas, šalių stotys) – kai katalogas dar neatsisiųstas. */
    private var cache: File? = null

    fun init(cacheDir: File) { cache = cacheDir }

    // ------------------------------------------------------------------ užklausos

    fun countries(): List<Country>? =
        cached("countries.json", 7 * DAY_MS) { api("/json/countries") }
            ?.let { runCatching { Countries.sort(parseCountries(it)) }.getOrNull() }

    fun byCountry(code: String, offset: Int = 0, limit: Int = 200): List<Station>? {
        val path = "/json/stations/search?countrycode=${q(code)}&$COMMON&limit=$limit&offset=$offset"
        val raw = if (offset == 0) cached("country-${code.uppercase()}.json", DAY_MS) { api(path) } else api(path)
        return raw?.let { runCatching { parseStations(it) }.getOrNull() }
    }

    fun search(text: String, limit: Int = 150): List<Station>? =
        api("/json/stations/search?name=${q(text)}&$COMMON&limit=$limit")?.let { runCatching { parseStations(it) }.getOrNull() }

    /** Vieno žanro stotys (kai katalogas dar neatsisiųstas). */
    fun byTag(tag: String, limit: Int = 300): List<Station>? =
        api("/json/stations/bytagexact/${q(tag)}?$COMMON&limit=$limit")?.let { runCatching { parseStations(it) }.getOrNull() }

    /** Žanrų paieška per API (be katalogo): pavadinimas → stočių skaičius. */
    fun searchTags(text: String, limit: Int = 12): List<Pair<String, Int>>? =
        api("/json/tags/${q(text)}?order=stationcount&reverse=true&hidebroken=true&limit=40")?.let { raw ->
            runCatching {
                val a = JSONArray(raw)
                (0 until a.length()).map { a.getJSONObject(it) }
                    .map { it.optString("name").trim().lowercase() to it.optInt("stationcount") }
                    .filter { it.first.isNotEmpty() && it.second >= 3 }
                    .let { Catalog.matchTags(it, text, limit) }
            }.getOrNull()
        }

    fun top(limit: Int = 150): List<Station>? =
        api("/json/stations/search?$COMMON&limit=$limit")?.let { runCatching { parseStations(it) }.getOrNull() }

    /** Radio Browser prašo pažymėti kiekvieną paleidimą – tai jų populiarumo statistika. */
    fun click(uuid: String) {
        api("/json/url/${q(uuid)}")
    }

    /** Jei adresas – .pls / .m3u grojaraštis, grąžina jame esantį srautą. */
    fun resolve(url: String): String {
        if (!isPlaylistUrl(url)) return url
        return get(url)?.let(::firstPlaylistUrl) ?: url
    }

    // ------------------------------------------------------------------ atsakymų apdorojimas (grynos funkcijos, testuojamos JVM)

    /**
     * Radio Browser /json/stations → mūsų stotys. Praleidžiamos be adreso ir ne http(s); dublikatai (tas pats
     * adresas arba tas pats pavadinimas toje pačioje šalyje – pvz. du „Radiocentras“) – paliekama populiaresnė.
     */
    fun parseStations(json: String): List<Station> {
        val a = JSONArray(json)
        val out = (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }.trim()
            val name = o.optString("name").trim().replace(Regex("\\s+"), " ")
            if (name.isEmpty() || !(url.startsWith("http://") || url.startsWith("https://"))) return@mapNotNull null
            if (o.has("lastcheckok") && o.optInt("lastcheckok", 1) == 0) return@mapNotNull null
            Station(
                uuid = o.optString("stationuuid").ifBlank { return@mapNotNull null },
                name = name,
                url = url,
                country = o.optString("countrycode").uppercase(),
                codec = o.optString("codec").takeIf { !it.equals("UNKNOWN", true) } ?: "",
                bitrate = o.optInt("bitrate", 0),
                tags = o.optString("tags"),
                clicks = o.optInt("clickcount", 0),
                favicon = o.optString("favicon").trim().takeIf { it.startsWith("http") } ?: "",
            )
        }
        return dedupe(out)
    }

    /**
     * Populiarumo tvarka; dublikatai (tas pats adresas arba pavadinimas toje pačioje šalyje) – lieka populiaresnis.
     * Tos pačios stoties kiti srautai (tas pats pavadinimas ir šalis IR tas pats domenas ar logotipas) tampa jos
     * [Station.variants] – kokybės pasirinkimui. Kito domeno bendravardė (pvz. „Radiocentras“ su rockfm.lt
     * adresu) – ne variantas, ji tiesiog praleidžiama.
     */
    fun dedupe(list: List<Station>): List<Station> {
        val seenUrl = HashSet<String>()
        val groups = LinkedHashMap<String, MutableList<Station>>()
        for (s in list.sortedByDescending { it.clicks }) {
            if (!seenUrl.add(s.url.substringAfter("://").trimEnd('/').lowercase())) continue
            groups.getOrPut(s.country + ":" + norm(s.name)) { ArrayList(2) } += s
        }
        return groups.values.map { g ->
            val main = g[0]
            val same = g.filter { it === main || sameSource(main, it) }
            if (same.size < 2) main
            else main.copy(variants = same.map { Stream(it.url, it.codec, it.bitrate) }.take(8))
        }
    }

    private fun norm(s: String) = s.uppercase().filter { it.isLetterOrDigit() }

    /** Registruojamas domenas (apytiksliai – paskutinės dvi dalys): stream2.zipfm.lt → zipfm.lt. */
    fun domain(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore(':').lowercase().split('.').takeLast(2).joinToString(".")

    private fun sameSource(a: Station, b: Station) =
        domain(a.url) == domain(b.url) || (a.favicon.isNotEmpty() && a.favicon == b.favicon)

    fun parseCountries(json: String): List<Country> {
        val a = JSONArray(json)
        val merged = LinkedHashMap<String, Int>()
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val code = o.optString("iso_3166_1").uppercase()
            val n = o.optInt("stationcount", 0)
            if (code.length == 2 && n > 0) merged[code] = (merged[code] ?: 0) + n
        }
        return merged.map { Country(it.key, it.value) }
    }

    /** .pls / .m3u (ne HLS) grojaraščio pirmas srauto adresas. */
    fun firstPlaylistUrl(text: String): String? = text.lineSequence().map { it.trim() }.mapNotNull { l ->
        when {
            l.startsWith("File", true) && '=' in l -> l.substringAfter('=').trim()
            l.startsWith("http://") || l.startsWith("https://") -> l
            else -> null
        }
    }.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }

    fun isPlaylistUrl(u: String): Boolean {
        val p = u.substringBefore('?').lowercase()
        return p.endsWith(".pls") || p.endsWith(".m3u")
    }

    // ------------------------------------------------------------------ tinklas

    @Volatile private var servers: List<String>? = null

    /** Kaip prašo Radio Browser: serverių sąrašas iš DNS, atsitiktine tvarka; nepavykus – žinomi serveriai. */
    private fun servers(): List<String> {
        servers?.let { return it }
        val fromDns = try {
            InetAddress.getAllByName("all.api.radio-browser.info").map { it.canonicalHostName }
                .filter { it.endsWith(".api.radio-browser.info") }.distinct()
        } catch (_: Throwable) { emptyList() }
        return (fromDns.ifEmpty { FALLBACK_SERVERS }).shuffled().also { servers = it }
    }

    /** GET [path] per pirmą veikiantį serverį. */
    fun api(path: String): String? {
        if (!Network.up) return null
        for (host in servers()) {
            val body = get("https://$host$path")
            if (body != null) return body
            servers = servers().let { l -> l.filter { it != host } + host } // nepavykęs – į galą
        }
        return null
    }

    /** Kaip [api], bet atsakymas skaitomas srautu (didelis CSV katalogas); [read] grąžina null – bandyti kitą serverį. */
    fun <T> apiStream(path: String, read: (InputStream) -> T?): T? {
        if (!Network.up) return null
        for (host in servers()) {
            val r = try {
                val c = URL("https://$host$path").openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 60_000
                c.useCaches = false
                c.setRequestProperty("User-Agent", USER_AGENT)
                try {
                    if (c.responseCode == 200) c.inputStream.use(read) else null.also { RadioLog.i("WORLD", "HTTP ${c.responseCode}: $host$path") }
                } finally {
                    c.disconnect()
                }
            } catch (t: Throwable) {
                RadioLog.e("WORLD", "srautu $host$path", t); null
            }
            if (r != null) return r
            servers = servers().let { l -> l.filter { it != host } + host }
        }
        return null
    }

    private fun get(url: String): String? = try {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 15_000
        c.useCaches = false
        c.setRequestProperty("User-Agent", USER_AGENT)
        try {
            if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null.also {
                RadioLog.i("WORLD", "HTTP ${c.responseCode}: $url")
            }
        } finally {
            c.disconnect()
        }
    } catch (t: Throwable) {
        RadioLog.e("WORLD", "užklausa $url", t); null
    }

    private fun q(s: String) = URLEncoder.encode(s, "UTF-8")

    /**
     * Kešas faile: šviežias – grąžinamas be tinklo; pasenęs – bandoma atnaujinti, o nepavykus grąžinamas senas
     * (geriau senas sąrašas nei jokio, kai važiuojant ryšys prastas).
     */
    private fun cached(name: String, maxAgeMs: Long, fetch: () -> String?): String? {
        val dir = cache ?: return fetch()
        val f = File(dir, name)
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < maxAgeMs) return f.readText()
        val fresh = fetch()
        if (fresh != null) {
            try { dir.mkdirs(); f.writeText(fresh) } catch (t: Throwable) { RadioLog.e("WORLD", "kešas $name", t) }
            return fresh
        }
        return if (f.exists()) f.readText() else null
    }
}
