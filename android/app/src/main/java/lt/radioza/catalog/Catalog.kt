package lt.radioza.catalog

import lt.radioza.Lang
import android.os.SystemClock
import lt.radioza.Changes
import lt.radioza.Network
import lt.radioza.RadioLog
import java.io.File
import java.io.InputStream
import java.io.Reader
import java.text.Normalizer
import kotlin.concurrent.thread

/**
 * Visas Radio Browser katalogas įrenginyje.
 *
 * Kodėl taip: JSON neglaudinamas (10 000 stočių = 12 MB, visas katalogas ~77 MB), CSV – perpus mažesnis (~40 MB),
 * o mūsų TSV su 8 laukais – ~10 MB. Todėl atsisiunčiama CSV puslapiais po [PAGE] (kiekvienas puslapis atskirai
 * kartojamas kitame serveryje), išskirstoma pagal šalis ir išrikiuojama pagal populiarumą:
 *   <dir>/db/XX.tsv – šalies stotys, index.tsv – šalis + kiekis, top.tsv – populiariausios, meta – laikas ir kiekis.
 * Naujas katalogas rašomas į db-new ir tik pavykus pakeičia seną – nutrūkęs atnaujinimas nesugadina turimo.
 */
object Catalog {
    // ------------------------------------------------------------------ savaitinis atnaujinimas (kviečia ekranas ir Android Auto)

    @Volatile private var triedAt = 0L

    /** Ar ~40 MB katalogą galima siųsti savaime: tik ne per mobilų ryšį (vartotojas gali spausti „Atnaujinti“). */
    fun autoDownloadAllowed(): Boolean = !Network.metered

    /** Atnaujinti fone, jei pasenęs (kartą per valandą bandoma); [force] – vartotojo mygtukas ar pirmas atidarymas. */
    fun refresh(force: Boolean = false) {
        if (updating || !Network.up) return
        val now = System.currentTimeMillis()
        if (!force && (!stale(now) || now - triedAt < 3600_000L)) return
        if (!force && !autoDownloadAllowed()) return
        triedAt = now
        thread(name = "catalog-update", isDaemon = true) {
            Thread.currentThread().priority = Thread.MIN_PRIORITY
            var last = 0L
            update {
                val t = SystemClock.elapsedRealtime()
                if (t - last > 700) { last = t; Changes.emit() }
            }
            Changes.emit()
        }
    }

    const val PAGE = 10_000
    const val MAX_AGE_MS = 7 * 24 * 3600_000L
    private const val TOP = 500
    /** Katalogo formato versija: 2 – su logotipu (9-as TSV laukas). Senesnis laikomas pasenusiu ir atsisiunčiamas iš naujo. */
    const val FORMAT = 3 // 3 – su srautų variantais (10-as laukas)

    private var root: File? = null
    @Volatile var countries: List<Country> = emptyList(); private set
    @Volatile var total = 0; private set
    @Volatile var updatedAt = 0L; private set
    @Volatile var updating = false; private set
    @Volatile var progress = ""; private set

    val ready: Boolean get() = countries.isNotEmpty()
    fun stale(now: Long = System.currentTimeMillis()) = !ready || now - updatedAt > MAX_AGE_MS

    private val db get() = File(root ?: error("Catalog.init"), "db")

    fun init(dir: File) {
        root = dir
        load()
    }

    private fun load() {
        try {
            val d = db
            val meta = File(d, "meta").takeIf { it.exists() }?.readText()?.split('\t') ?: return
            countries = File(d, "index.tsv").readLines().mapNotNull { l ->
                val p = l.split('\t'); if (p.size < 2) null else Country(p[0], p[1].toIntOrNull() ?: 0)
            }.let { Countries.sort(it) }
            updatedAt = if ((meta.getOrNull(2)?.toIntOrNull() ?: 1) < FORMAT) 0 else meta[0].toLongOrNull() ?: 0
            total = meta.getOrNull(1)?.toIntOrNull() ?: 0
            tagIndex = null
        } catch (t: Throwable) {
            RadioLog.e("WORLD", "katalogo indeksas", t)
        }
    }

    // ------------------------------------------------------------------ skaitymas (kviesti fone)

    fun country(code: String): List<Station> = readFile(File(db, "${code.uppercase()}.tsv"))

    fun top(): List<Station> = readFile(File(db, "top.tsv"))

    /** Visos stotys, populiariausios pirma (telefono grojaraštis „Visos stotys“; ~60 000 – kviesti fone). */
    fun all(): List<Station> = allFiles().flatMap { readFile(it) }.sortedByDescending { it.clicks }

    private fun readFile(f: File): List<Station> = try {
        if (!f.exists()) emptyList() else f.useLines { l -> l.mapNotNull(::fromTsv).toList() }
    } catch (t: Throwable) {
        RadioLog.e("WORLD", "skaitymas ${f.name}", t); emptyList()
    }

    private fun allFiles(): List<File> = countries.map { File(db, "${it.code}.tsv") }

    /** Paieška pavadinime (be diakritikų, didžiųjų raidžių) ir žanruose; pavadinimo sutapimai pirmiau. */
    fun search(text: String, limit: Int = 300): List<Station> {
        val q = fold(text.trim())
        if (q.length < 2) return emptyList()
        val byName = ArrayList<Station>()
        val byTag = ArrayList<Station>()
        for (f in allFiles()) try {
            f.forEachLine { l ->
                val s = fromTsv(l) ?: return@forEachLine
                when {
                    q in fold(s.name) -> byName += s
                    q in fold(s.tags) -> byTag += s
                }
            }
        } catch (_: Throwable) {}
        return (byName.sortedByDescending { it.clicks } + byTag.sortedByDescending { it.clicks }).take(limit)
    }

    /** Vieno žanro stotys (visos to žanro rašybos – [Tags.key]), populiariausios pirma. */
    fun byTag(tag: String, limit: Int = Int.MAX_VALUE): List<Station> {
        val k = Tags.key(tag).ifEmpty { return emptyList() }
        val out = ArrayList<Station>()
        for (f in allFiles()) try {
            f.forEachLine { l ->
                val s = fromTsv(l) ?: return@forEachLine
                if (s.tags.isNotEmpty() && Tags.list(s.tags).any { Tags.key(it) == k }) out += s
            }
        } catch (_: Throwable) {}
        return out.sortedByDescending { it.clicks }.take(limit)
    }

    @Volatile private var tagIndex: List<Pair<String, Int>>? = null

    /**
     * Visi žanrai su stočių skaičiumi (≥ 3 stotys), dažniausi pirma; rašybos sujungtos, rodoma dažniausia.
     * Pirmas kvietimas skaito visą katalogą – fone.
     */
    fun tags(): List<Pair<String, Int>> {
        tagIndex?.let { return it }
        // Kešas diske (db/tags.tsv, pirma eilutė – katalogo laikas): skaičiuoti ~60 000 stočių kas paleidimą – kelios sekundės.
        val cache = try { File(db, "tags.tsv") } catch (_: Throwable) { null }
        try {
            if (cache != null && cache.exists()) {
                val ls = cache.readLines()
                if (ls.firstOrNull() == updatedAt.toString()) {
                    return ls.drop(1).mapNotNull { l -> l.split('\t').takeIf { it.size == 2 }?.let { it[0] to (it[1].toIntOrNull() ?: 0) } }
                        .also { tagIndex = it }
                }
            }
        } catch (t: Throwable) { RadioLog.e("WORLD", "tags.tsv", t) }
        return computeTags().also { r ->
            tagIndex = r
            try { cache?.writeText(updatedAt.toString() + "\n" + r.joinToString("\n") { "${it.first}\t${it.second}" }) } catch (_: Throwable) {}
        }
    }

    private fun computeTags(): List<Pair<String, Int>> {
        val n = HashMap<String, Int>()
        val spell = HashMap<String, HashMap<String, Int>>()
        for (f in allFiles()) try {
            f.forEachLine { l ->
                val s = fromTsv(l) ?: return@forEachLine
                Tags.list(s.tags).groupBy { Tags.key(it) }.forEach { (k, ts) ->
                    if (k.isEmpty()) return@forEach
                    n[k] = (n[k] ?: 0) + 1
                    val m = spell.getOrPut(k) { HashMap() }
                    ts.forEach { t -> m[t] = (m[t] ?: 0) + 1 }
                }
            }
        } catch (_: Throwable) {}
        return n.entries.filter { it.value >= 3 }.sortedByDescending { it.value }
            .map { e -> spell[e.key]!!.maxByOrNull { it.value }!!.key to e.value }
    }

    /** Žanrai, kurių pavadinime yra [text] (be diakritikų); prasidedantys juo – pirmiau. */
    fun searchTags(text: String, limit: Int = 12): List<Pair<String, Int>> = matchTags(tags(), text, limit)

    fun matchTags(all: List<Pair<String, Int>>, text: String, limit: Int = 12): List<Pair<String, Int>> {
        val q = fold(text.trim())
        if (q.length < 2) return emptyList()
        val hit = all.filter { q in fold(it.first) }
        return (hit.filter { fold(it.first).startsWith(q) } + hit.filterNot { fold(it.first).startsWith(q) }).take(limit)
    }

    /** Atsitiktinės stotys: iš šalies arba (code == null) iš viso pasaulio – visas katalogas, ne tik populiarios. */
    fun random(code: String?, n: Int = 300, rnd: kotlin.random.Random = kotlin.random.Random.Default): List<Station> {
        if (code != null) return country(code).shuffled(rnd).take(n)
        // Rezervuaro atranka per visus failus – nereikia laikyti 64 000 stočių atmintyje.
        val out = ArrayList<Station>(n)
        var seen = 0
        for (f in allFiles()) try {
            f.forEachLine { l ->
                val s = fromTsv(l) ?: return@forEachLine
                seen++
                if (out.size < n) out += s else rnd.nextInt(seen).let { j -> if (j < n) out[j] = s }
            }
        } catch (_: Throwable) {}
        return out.shuffled(rnd)
    }

    fun fold(s: String): String =
        if (s.all { it.code < 128 }) s.lowercase() // dažniausias atvejis – be Normalizer (paieška per 60 000 eilučių)
        else Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(marks, "")

    private val marks = Regex("\\p{Mn}+")

    // ------------------------------------------------------------------ atnaujinimas

    /** Visas katalogas iš naujo. Blokuoja (minutė ar kelios) – kviesti fone. [onProgress] – iš tos pačios gijos. */
    fun update(onProgress: (String) -> Unit = {}): Boolean {
        val r = root ?: return false
        synchronized(this) { if (updating) return false; updating = true }
        val t0 = System.currentTimeMillis()
        fun say(t: String) { progress = t; onProgress(t) }
        try {
            val seen = HashSet<String>()
            val all = ArrayList<Station>(70_000)
            var offset = 0
            while (offset < 300_000) {
                say(Lang.t("Siunčiamas pasaulio katalogas… ${all.size} stočių", "Downloading the world catalogue… ${all.size} stations"))
                val path = "/csv/stations/search?hidebroken=true&order=name&limit=$PAGE&offset=$offset"
                val rows = RadioBrowser.apiStream(path) { inp -> readCsvPage(inp) { s -> if (seen.add(s.uuid)) all += s } }
                if (rows == null) {
                    RadioLog.i("WORLD", "katalogas: nepavyko puslapis nuo $offset – paliekamas senas")
                    say(Lang.t("Nepavyko atsisiųsti katalogo – liko senas", "Couldn't download the catalogue – keeping the old one"))
                    return false
                }
                if (rows < PAGE) break
                offset += PAGE
            }
            if (all.size < 1000) { say(Lang.t("Katalogas per mažas (${all.size}) – liko senas", "Catalogue too small (${all.size}) – keeping the old one")); return false }
            say(Lang.t("Rūšiuojama ${all.size} stočių…", "Sorting ${all.size} stations…"))
            val tmp = File(r, "db-new").apply { deleteRecursively(); mkdirs() }
            val byCountry = all.groupBy { it.country.ifEmpty { Countries.NO_COUNTRY } }.mapValues { RadioBrowser.dedupe(it.value) }
            for ((cc, l) in byCountry) File(tmp, "$cc.tsv").bufferedWriter().use { w -> l.forEach { w.write(toTsv(it)); w.write("\n") } }
            File(tmp, "index.tsv").writeText(byCountry.entries.joinToString("") { "${it.key}\t${it.value.size}\n" })
            val kept = byCountry.values.sumOf { it.size }
            File(tmp, "top.tsv").writeText(byCountry.values.flatten().sortedByDescending { it.clicks }.take(TOP).joinToString("") { toTsv(it) + "\n" })
            val now = System.currentTimeMillis()
            File(tmp, "meta").writeText("$now\t$kept\t$FORMAT")
            val old = File(r, "db")
            old.deleteRecursively()
            if (!tmp.renameTo(old)) throw java.io.IOException("nepavyko pervadinti db-new")
            load()
            val multi = byCountry.values.sumOf { l -> l.count { it.variants.size > 1 } }
            RadioLog.i("WORLD", "katalogas atnaujintas: $kept stočių (${all.size} gauta, $multi su keliais srautais), ${byCountry.size} šalių, ${(now - t0) / 1000} s")
            say("")
            return true
        } catch (t: Throwable) {
            RadioLog.e("WORLD", "katalogo atnaujinimas", t)
            say(Lang.t("Katalogo klaida: ", "Catalogue error: ") + t.javaClass.simpleName)
            return false
        } finally {
            updating = false
        }
    }

    // ------------------------------------------------------------------ formatai (grynos funkcijos, testuojamos JVM)

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ').trim()

    fun toTsv(s: Station) = listOf(s.uuid, clean(s.name), s.url.trim(), s.country, clean(s.codec), s.bitrate.toString(),
        clean(s.tags), s.clicks.toString(), s.favicon.trim().takeIf { it.startsWith("http") && '\t' !in it } ?: "",
        s.variants.filter { v -> v.url.none { it == ' ' || it == '\t' || it == '\n' } }
            .joinToString(" ") { "${it.bitrate},${clean(it.codec).replace(',', ' ').replace(' ', '_')},${it.url}" }).joinToString("\t")

    fun fromTsv(l: String): Station? {
        val p = l.split('\t')
        if (p.size < 8 || p[0].isEmpty() || p[2].isEmpty()) return null
        val vars = p.getOrElse(9) { "" }.split(' ').mapNotNull { e ->
            val q = e.split(',', limit = 3)
            if (q.size < 3 || q[2].isEmpty()) null else Stream(q[2], q[1].replace('_', ' '), q[0].toIntOrNull() ?: 0)
        }
        return Station(p[0], p[1], p[2], p[3], p[4], p[5].toIntOrNull() ?: 0, p[6], p[7].toIntOrNull() ?: 0, p.getOrElse(8) { "" },
            if (vars.size > 1) vars else emptyList())
    }

    /**
     * Radio Browser CSV puslapis → stotys (praleidžiamos neveikiančios, be adreso, ne http(s)).
     * Grąžina eilučių skaičių puslapyje (ir praleistų) – kad būtų aišku, ar yra kitas puslapis.
     */
    fun readCsvPage(inp: InputStream, add: (Station) -> Unit): Int {
        val csv = Csv(inp.bufferedReader(Charsets.UTF_8))
        val head = csv.next() ?: return 0
        fun col(n: String) = head.indexOf(n)
        val cUuid = col("stationuuid"); val cName = col("name"); val cUrl = col("url"); val cRes = col("url_resolved")
        val cCc = col("countrycode"); val cCodec = col("codec"); val cBit = col("bitrate"); val cTags = col("tags")
        val cClicks = col("clickcount"); val cOk = col("lastcheckok"); val cFav = col("favicon")
        if (cUuid < 0 || cName < 0 || cRes < 0) throw java.io.IOException("netikėtas CSV: ${head.take(8)}")
        var rows = 0
        while (true) {
            val r = csv.next() ?: break
            rows++
            fun f(i: Int) = if (i >= 0 && i < r.size) r[i] else ""
            if (f(cOk) == "0") continue
            val url = f(cRes).trim().ifEmpty { f(cUrl).trim() }
            val name = f(cName).trim().replace(Regex("\\s+"), " ")
            if (name.isEmpty() || f(cUuid).isEmpty() || !(url.startsWith("http://") || url.startsWith("https://"))) continue
            add(Station(f(cUuid), name, url, f(cCc).uppercase().take(2),
                f(cCodec).takeIf { !it.equals("UNKNOWN", true) } ?: "", f(cBit).toIntOrNull() ?: 0, f(cTags), f(cClicks).toIntOrNull() ?: 0,
                f(cFav).trim().takeIf { it.startsWith("http") } ?: ""))
        }
        return rows
    }

    /** Paprastas RFC 4180 skaitytuvas: kabutės, "" viduje, kableliai ir eilučių lūžiai kabutėse. */
    class Csv(private val r: Reader) {
        private var eof = false

        fun next(): List<String>? {
            if (eof) return null
            val out = ArrayList<String>(40)
            val sb = StringBuilder()
            var quoted = false
            var any = false
            while (true) {
                val c = r.read()
                if (c < 0) {
                    eof = true
                    if (!any && sb.isEmpty() && out.isEmpty()) return null
                    out += sb.toString(); return out
                }
                any = true
                val ch = c.toChar()
                if (quoted) {
                    if (ch == '"') {
                        r.mark(1)
                        val n = r.read()
                        if (n == '"'.code) sb.append('"') else { quoted = false; if (n >= 0) r.reset() else eof = true }
                    } else sb.append(ch)
                    continue
                }
                when (ch) {
                    '"' -> quoted = true
                    ',' -> { out += sb.toString(); sb.setLength(0) }
                    '\r' -> {}
                    '\n' -> { out += sb.toString(); return out }
                    else -> sb.append(ch)
                }
            }
        }
    }
}
