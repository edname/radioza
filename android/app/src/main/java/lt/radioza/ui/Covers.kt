package lt.radioza.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.widget.ImageView
import lt.radioza.catalog.Countries
import lt.radioza.catalog.RadioBrowser
import lt.radioza.catalog.Station
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Telefono grotuvo viršeliai.
 * Stoties logotipas – Radio Browser „favicon“ (dažnai mažas, kartais neveikiantis ar SVG), todėl:
 *  - atsisiųstas sumažinamas iki [SIZE] px ir laikomas atmintyje bei cache/covers/<uuid>.png;
 *  - nepavykęs pažymimas <uuid>.none ir nebebandomas 7 dienas;
 *  - kol nėra (ar niekada nebus) – [Art]: spalvotas gradientas su stoties pavadinimo raidėmis.
 */
object Covers {
    private const val SIZE = 384
    private const val MAX_BYTES = 2_000_000
    private val h = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(4) { r -> Thread(r, "cover").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val mem = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 16).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = HashSet<String>()
    private val waiters = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private var dir: File? = null

    fun init(c: Context) { if (dir == null) dir = File(c.cacheDir, "covers").apply { mkdirs() } }

    fun cached(uuid: String): Bitmap? = mem.get(uuid)

    /** Viršelis į [iv]: iškart sugeneruotas, logotipas – kai atsisiųs (jei vaizdas dar rodo tą pačią stotį). */
    fun into(iv: ImageView, ws: Station, round: Float = 0f) {
        iv.tag = ws.uuid
        val b = mem.get(ws.uuid)
        if (b != null) { iv.setImageBitmap(b); return }
        iv.setImageDrawable(Art(ws.name, ws.country, round))
        load(ws) { bm -> if (bm != null && iv.tag == ws.uuid) iv.setImageBitmap(bm) }
    }

    /** [done] kviečiamas pagrindinėje gijoje; null – logotipo nėra. */
    fun load(ws: Station, done: (Bitmap?) -> Unit) {
        mem.get(ws.uuid)?.let { done(it); return }
        val d = dir
        if (ws.favicon.isEmpty() || d == null) { done(null); return }
        synchronized(loading) {
            waiters.getOrPut(ws.uuid) { mutableListOf() } += done
            if (!loading.add(ws.uuid)) return
        }
        pool.execute {
            val bm = try { fetch(d, ws) } catch (t: Throwable) { null }
            if (bm != null) mem.put(ws.uuid, bm)
            val cbs = synchronized(loading) { loading.remove(ws.uuid); waiters.remove(ws.uuid) ?: mutableListOf() }
            h.post { cbs.forEach { it(bm) } }
        }
    }

    private fun fetch(d: File, ws: Station): Bitmap? {
        val f = File(d, "${ws.uuid}.v2.png")
        if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { return it }
        val none = File(d, "${ws.uuid}.v2.none")
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < 7 * 24 * 3600_000L) return null
        val bytes = download(ws.favicon)
        val bm = bytes?.let { decode(it) }
        if (bm == null) { none.writeText(""); return null }
        // Per laikiną failą: Android Auto (ArtProvider) gali skaityti tą patį failą tuo pačiu metu.
        val tmp = File(d, "${ws.uuid}.v2.png.${Thread.currentThread().id}.tmp")
        tmp.outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (!tmp.renameTo(f)) tmp.delete()
        return bm
    }

    /** Android Auto (ArtProvider, fone): stoties logotipo PNG failas – atsisiunčia, jei dar nėra; null – logotipo nėra. */
    fun logoFile(ws: Station): File? {
        val d = dir ?: return null
        if (ws.favicon.isEmpty()) return null
        val f = File(d, "${ws.uuid}.v2.png")
        if (f.exists()) return f
        val bm = try { fetch(d, ws) } catch (t: Throwable) { null } ?: return null
        mem.put(ws.uuid, bm)
        return f.takeIf { it.exists() }
    }

    /** Android Auto: sugeneruotas viršelis ([Art]) kaip PNG failas (talpinamas pagal turinį). */
    fun artFile(title: String, country: String, big: String?, seed: String): File? {
        val d = dir ?: return null
        val name = "art-%08x.png".format("$title|$country|$big|$seed".hashCode())
        val f = File(d, name)
        if (f.exists()) return f
        val bm = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        Art(title, country, 0f, big, seed).apply { setBounds(0, 0, 256, 256) }.draw(Canvas(bm))
        val tmp = File(d, "$name.${Thread.currentThread().id}.tmp")
        tmp.outputStream().use { bm.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bm.recycle()
        if (!tmp.renameTo(f)) tmp.delete()
        return f.takeIf { it.exists() }
    }

    /** Su nukreipimais (ir http ↔ https, kurių HttpURLConnection pats neseka). */
    private fun download(u0: String): ByteArray? {
        var u = u0
        repeat(4) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.instanceFollowRedirects = false
            c.setRequestProperty("User-Agent", RadioBrowser.USER_AGENT)
            try {
                when (c.responseCode) {
                    in 300..399 -> { u = URL(URL(u), c.getHeaderField("Location") ?: return null).toString(); return@repeat }
                    200 -> {
                        if (c.contentLength > MAX_BYTES) return null
                        c.inputStream.use { inp ->
                            val out = java.io.ByteArrayOutputStream()
                            val buf = ByteArray(16 * 1024)
                            while (true) {
                                val n = inp.read(buf); if (n < 0) break
                                out.write(buf, 0, n)
                                if (out.size() > MAX_BYTES) return null
                            }
                            return out.toByteArray()
                        }
                    }
                    else -> return null
                }
            } finally {
                c.disconnect()
            }
        }
        return null
    }

    /**
     * PNG / JPEG / ICO / WebP / GIF (SVG – ne). Mažesni nei 56 px (dažniausiai 16–32 px svetainės ikonėlė)
     * ištempti būtų neryškūs (emuliatoriuje 2026-12-03) – tada geriau sugeneruotas viršelis.
     */
    private fun decode(b: ByteArray): Bitmap? {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(b, 0, b.size, o)
        if (maxOf(o.outWidth, o.outHeight) < 56 || minOf(o.outWidth, o.outHeight) < 16) return null
        var s = 1
        while (o.outWidth / (s * 2) >= SIZE && o.outHeight / (s * 2) >= SIZE) s *= 2
        val raw = BitmapFactory.decodeByteArray(b, 0, b.size, BitmapFactory.Options().apply { inSampleSize = s }) ?: return null
        // Kvadratas su logotipu centre (dauguma logotipų – ne kvadratiniai); fonas – kraštų spalva.
        // Logotipas didinamas ne daugiau kaip 2 kartus – mažas lieka mažas, bet ryškus.
        val side = SIZE
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val cv = Canvas(out)
        cv.drawColor(edgeColor(raw))
        val k = minOf(minOf(side.toFloat() / raw.width, side.toFloat() / raw.height) * 0.86f, 2f)
        val w = raw.width * k; val hh = raw.height * k
        cv.drawBitmap(raw, null, RectF((side - w) / 2, (side - hh) / 2, (side + w) / 2, (side + hh) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
        return out
    }

    /** Kampų spalva (permatoma → tamsi), kad mažas logotipas „įsilietų“ į viršelį. */
    private fun edgeColor(b: Bitmap): Int {
        val pts = listOf(0 to 0, b.width - 1 to 0, 0 to b.height - 1, b.width - 1 to b.height - 1)
        val cs = pts.map { (x, y) -> b.getPixel(x, y) }
        if (cs.any { Color.alpha(it) < 200 }) return 0xFF202020.toInt()
        return Color.rgb(cs.sumOf { Color.red(it) } / 4, cs.sumOf { Color.green(it) } / 4, cs.sumOf { Color.blue(it) } / 4)
    }

    /** Vidutinė spalva, patamsinta – grotuvo fono gradientui. */
    fun mood(b: Bitmap?, fallbackSeed: String): Int {
        val c = if (b != null) Bitmap.createScaledBitmap(b, 1, 1, true).getPixel(0, 0) else Art.colors(fallbackSeed).first
        val hsv = FloatArray(3); Color.colorToHSV(c, hsv)
        hsv[1] = (hsv[1] * 1.1f).coerceAtMost(0.75f)
        hsv[2] = hsv[2].coerceIn(0.28f, 0.45f)
        return Color.HSVToColor(hsv)
    }

    /**
     * Sugeneruotas viršelis: dviejų spalvų gradientas (atspalvis pagal pavadinimą – ta pati stotis visada ta pati spalva),
     * didelės raidės ir šalies vėliava kampe. [big] – vietoj raidžių didelis simbolis (grojaraščiams: vėliava, ★…).
     */
    class Art(private val title: String, private val country: String = "", private val round: Float = 0f,
              private val big: String? = null, seed: String = title) : Drawable() {
        private val c = colors(seed)
        private val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }

        companion object {
            fun colors(seed: String): Pair<Int, Int> {
                val hue = ((seed.lowercase().hashCode() and 0x7fffffff) % 360).toFloat()
                return Color.HSVToColor(floatArrayOf(hue, 0.62f, 0.62f)) to Color.HSVToColor(floatArrayOf((hue + 40) % 360, 0.75f, 0.28f))
            }

            /** Bendri žodžiai („Radijo stotis M-1“ → „M1“, ne „RS“). */
            private val generic = setOf("radio", "radijo", "radijas", "radiostation", "station", "stotis", "fm", "am", "the",
                "online", "web", "webradio", "internet", "and", "ir", "n", "la", "el", "le", "di", "de", "der", "die", "das", "rádio", "радио")

            fun initials(t: String): String {
                val all = t.replace(Regex("[^\\p{L}\\p{N} ]"), "").split(' ').filter { it.isNotBlank() }
                val w = all.filter { it.lowercase() !in generic }.ifEmpty { all }
                return when {
                    w.isEmpty() -> "♪"
                    w[0].length <= 3 || w[0].any { it.isDigit() } -> w[0].take(3)
                    w.size == 1 -> w[0].take(2)
                    else -> "${w[0].first()}${w[1].first()}"
                }.uppercase()
            }
        }

        override fun draw(cv: Canvas) {
            val r = bounds
            bg.shader = LinearGradient(r.left.toFloat(), r.top.toFloat(), r.right.toFloat(), r.bottom.toFloat(), c.first, c.second, Shader.TileMode.CLAMP)
            cv.drawRoundRect(RectF(r), round, round, bg)
            val s = minOf(r.width(), r.height()).toFloat()
            val txt = big ?: initials(title)
            tp.textSize = s * (if (big != null) 0.42f else if (txt.length > 1) 0.36f else 0.46f)
            tp.alpha = 255
            val y = r.exactCenterY() - (tp.descent() + tp.ascent()) / 2
            cv.drawText(txt, r.exactCenterX(), y, tp)
            if (big == null && country.length == 2 && s > 80) {
                tp.textSize = s * 0.13f
                cv.drawText(Countries.flag(country), r.right - s * 0.13f, r.bottom - s * 0.07f, tp)
            }
        }

        override fun setAlpha(alpha: Int) { bg.alpha = alpha; tp.alpha = alpha }
        override fun setColorFilter(cf: ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = PixelFormat.TRANSLUCENT
        override fun onBoundsChange(b: Rect) { invalidateSelf() }
    }
}
