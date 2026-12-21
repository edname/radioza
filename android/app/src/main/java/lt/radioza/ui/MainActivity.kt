package lt.radioza.ui

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread
import kotlin.math.abs
import lt.radioza.Changes
import lt.radioza.Lang
import lt.radioza.R
import lt.radioza.RadioLog
import lt.radioza.Theme
import lt.radioza.Updates
import lt.radioza.auto.Auto
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Country
import lt.radioza.catalog.RadioBrowser
import lt.radioza.catalog.Station
import lt.radioza.library.Account
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.library.PubList
import lt.radioza.library.Public
import lt.radioza.player.Health
import lt.radioza.player.Live
import lt.radioza.player.Player

/**
 * „RadioZA“ telefonui – muzikos grotuvo stiliumi:
 *  - pradžia: grojaraščiai – Mėgstamos, Populiarios, Visos stotys, neseniai klausytos, kiekviena šalis;
 *  - grojaraštis: stotys kaip dainos (viršelis, pavadinimas, šalis · kodekas · žanrai, ★), didelis ▶ ir 🔀;
 *  - apačioje mini grotuvas, paspaudus – visas grotuvas: didelis viršelis (stoties logotipas), braukiant
 *    kairėn / dešinėn – kita / ankstesnė stotis; 🔀 įjungtas – atsitiktinė, išjungtas – iš eilės.
 * Būsena – [Player], [Library], [Catalog]. Tema – tamsi arba šviesi ([lt.radioza.Theme], spalvos – [Palette]).
 */
class MainActivity : Activity() {
    internal val h = Handler(Looper.getMainLooper())

    internal val p = Palette
    internal lateinit var ui: Ui
    internal fun dp(v: Int) = ui.dp(v)
    internal fun dpf(v: Float) = v * resources.displayMetrics.density

    internal val stack = ArrayList<Screen>()
    internal lateinit var host: FrameLayout
    internal var screenRefresh: () -> Unit = {}

    // ---- mini ir visas grotuvas
    internal lateinit var mini: LinearLayout
    internal lateinit var miniCover: ImageView
    internal lateinit var miniName: TextView
    internal lateinit var miniSub: TextView
    internal lateinit var miniPlay: ImageView
    internal lateinit var player: LinearLayout
    internal lateinit var plFrom: TextView
    internal lateinit var plCover: ImageView
    internal lateinit var plName: TextView
    internal lateinit var plInfo: TextView
    /** „Kas groja“ (daina) – iš serverio ([Live]). */
    internal lateinit var plSong: TextView
    internal lateinit var plStar: ImageView
    internal lateinit var plStatus: TextView
    internal lateinit var plMsg: TextView
    internal lateinit var plShuffle: ImageView
    internal lateinit var plPlay: ImageView
    internal var playerOpen = false
    internal var shownUuid: String? = null
    /** Iki kada vietoj dainos rodoma „✓ Nukopijuota“ (copySong). */
    internal var songCopiedUntil = 0L
    internal var pending = false
    internal var storeWasUpdating = false

    internal val onChange: () -> Unit = {
        if (!pending) {
            pending = true
            h.postDelayed({ pending = false; refresh() }, 200)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Tema – prieš super.onCreate ir prieš kuriant vaizdus (Palette reikšmės skaitomos kuriant).
        Palette.dark = Theme.dark(resources.configuration)
        setTheme(if (Palette.dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        volumeControlStream = AudioManager.STREAM_MUSIC
        ui = Ui(this)
        ui.window()
        val root = FrameLayout(this).apply { setBackgroundColor(p.background) }
        val main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        host = FrameLayout(this)
        // host – ekranai (keičiami show()); šalia – „Atšaukti“ juosta, kuri ekranų keitimo neišnyksta
        val hostWrap = FrameLayout(this)
        hostWrap.addView(host, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        hostWrap.addView(buildUndoBar(), FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM).apply { setMargins(dp(12), 0, dp(12), dp(8)) })
        main.addView(hostWrap, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        main.addView(buildMini(), LinearLayout.LayoutParams(MATCH_PARENT, dp(64)).apply { setMargins(dp(8), dp(4), dp(8), dp(8)) })
        root.addView(main, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val playerView = buildPlayer()
        root.addView(playerView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        // Atskirai – kad grotuvo fonas (spalvų perėjimas) eitų po būsenos juosta, o mygtukai liktų matomi.
        Ui.padForBars(main)
        Ui.padForBars(playerView)
        setContentView(root)
        // „Atgal“: nuo targetSdk 36 (Android 16) sistema onBackPressed nebekviečia – OnBackInvokedCallback (Android 13+).
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) { goBack() }
        }
        // Pirmą kartą – visas katalogas (telefone savaime tik per Wi-Fi).
        if (!Catalog.ready && Catalog.autoDownloadAllowed()) Catalog.refresh(force = true)
        else if (Catalog.ready) thread(name = "tags", isDaemon = true) { Catalog.tags() } // paieškai – iš anksto
        push(Screen.Home)
        voiceSearch(intent)
    }

    /**
     * Manifeste `configChanges` turi `uiMode`, todėl perjungus telefono naktinį režimą Activity savaime nekuriama iš naujo –
     * jei tema „kaip telefone“ ir ji pasikeitė, ekranas kuriamas iš naujo (kaip keičiant kalbą).
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Theme.dark(newConfig) != Palette.dark) {
            RadioLog.i("UI", "sistemos tema pasikeitė → ${if (Theme.dark(newConfig)) "tamsi" else "šviesi"}")
            recreate()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        voiceSearch(intent)
    }

    /** „Ok Google, play … on RadioZA“ telefone – ta pati paieška kaip Android Auto (Auto.playFromSearch). */
    internal fun voiceSearch(i: Intent?) {
        if (i?.action != android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH) return
        val q = i.getStringExtra(android.app.SearchManager.QUERY) ?: ""
        RadioLog.i("AUTO", "telefone balsu: „$q“")
        Auto.playFromSearch(q)
        i.action = null
    }

    override fun onResume() {
        super.onResume()
        Changes.add(onChange)
        Updates.check(this)
        Account.resumed()
        refresh()
    }

    override fun onPause() {
        Changes.remove(onChange)
        super.onPause()
    }

    @Deprecated("Deprecated in Java")
    @android.annotation.SuppressLint("GestureBackNavigation") // Android 13+ – OnBackInvokedCallback (onCreate)
    override fun onBackPressed() = goBack() // Android 10–12

    /** Grotuvas → uždaromas; vidinis ekranas → ankstesnis; pradžia → programa į foną (radijas groja toliau, servisas). */
    internal fun goBack() {
        when {
            playerOpen -> showPlayer(false)
            stack.size > 1 -> { stack.removeAt(stack.lastIndex); show(stack.last()) }
            else -> moveTaskToBack(true)
        }
    }

    // ================================================================== bendri elementai

    internal fun text(size: Float, color: Int = p.text, bold: Boolean = false) = ui.text(size, color, bold)

    internal fun iconBtn(res: Int, sizeDp: Int, color: Int = p.text, onClick: () -> Unit) = ImageView(this).apply {
        setImageDrawable(ui.icon(res, color))
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(8)
        setPadding(pad, pad, pad, pad)
        background = RippleDrawable(ColorStateList.valueOf(p.rippleStrong), null, null)
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp) + 2 * pad, dp(sizeDp) + 2 * pad)
    }

    /** Apvalus ▶ / ⏸ (grojaraščio antraštėje – akcento spalvos, grotuve – baltas). */
    internal fun playCircle(sizeDp: Int, bg: Int, fg: Int, onClick: () -> Unit) = ImageView(this).apply {
        setImageDrawable(ui.icon(R.drawable.ic_play_filled, fg))
        tag = fg
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(sizeDp) * 28 / 100
        setPadding(pad, pad, pad, pad)
        background = RippleDrawable(ColorStateList.valueOf(0x33000000), GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(bg) }, null)
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    internal fun setPlayIcon(iv: ImageView, playing: Boolean) =
        iv.setImageDrawable(ui.icon(if (playing) R.drawable.ic_pause_filled else R.drawable.ic_play_filled, iv.tag as? Int ?: p.text))

    internal fun View.round(rDp: Float) {
        val r = dpf(rDp)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, o: Outline) = o.setRoundRect(0, 0, v.width, v.height, r)
        }
        clipToOutline = true
    }

    internal fun cover(sizeDp: Int, rDp: Float = 4f) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        round(rDp)
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    internal fun plArt(pl: StationList): Drawable = Covers.Art(pl.title, big = pl.cover.ifEmpty { null }, seed = pl.seed)

    internal fun tileBg(color: Int, rDp: Float) =
        RippleDrawable(ColorStateList.valueOf(p.ripple), GradientDrawable().apply { cornerRadius = dpf(rDp); setColor(color) }, null)

    /**
     * Braukimas kairėn / dešinėn (viršelis, mini grotuvas): kairėn – kita stotis, dešinėn – ankstesnė.
     * Vaizdas seka pirštą, paleidus – išskrenda, nauja stotis įskrenda iš kitos pusės. Paprastas paspaudimas – [onTap].
     */
    internal fun swipeable(v: View, onTap: (() -> Unit)?) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var x0 = 0f; var y0 = 0f; var drag = false
        var vt: VelocityTracker? = null
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; drag = false
                    vt = VelocityTracker.obtain().also { it.addMovement(e) }
                    view.animate().cancel()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(e)
                    val dx = e.rawX - x0
                    if (!drag && abs(dx) > slop && abs(dx) > abs(e.rawY - y0)) {
                        drag = true; view.parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    if (drag) { view.translationX = dx; view.alpha = 1f - (abs(dx) / view.width).coerceAtMost(1f) * 0.6f }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val dx = e.rawX - x0
                    vt?.apply { addMovement(e); computeCurrentVelocity(1000) }
                    val vx = vt?.xVelocity ?: 0f
                    vt?.recycle(); vt = null
                    val fling = abs(vx) > 1200 && vx * dx > 0
                    if (drag && e.actionMasked == MotionEvent.ACTION_UP && (abs(dx) > view.width * 0.28f || fling)) {
                        val dir = if (dx < 0) +1 else -1
                        val out = if (dx < 0) -view.width.toFloat() else view.width.toFloat()
                        view.animate().translationX(out).alpha(0f).setDuration(140).withEndAction {
                            Player.next(dir)
                            refresh()
                            view.translationX = -out * 0.5f
                            view.animate().translationX(0f).alpha(1f).setDuration(200).start()
                        }.start()
                    } else {
                        view.animate().translationX(0f).alpha(1f).setDuration(160).start()
                        if (!drag && e.actionMasked == MotionEvent.ACTION_UP && abs(e.rawY - y0) < slop) onTap?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }

    // ================================================================== ekranai

    internal fun push(s: Screen) { stack += s; show(s) }

    internal fun show(s: Screen) {
        host.removeAllViews()
        val v = when (s) {
            is Screen.Home -> buildHome()
            is Screen.Search -> buildSearch()
            is Screen.List -> buildList(s.pl)
            is Screen.Lists -> buildLists()
            is Screen.Countries -> buildCountries()
        }
        host.addView(v, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        refresh()
    }

    internal val favPL get() = StationList("fav", Lang.t("Mėgstamos", "Favourites"), "★", "mėgstamos") { Library.favorites }
    internal val recentTitle = Lang.t("Neseniai klausytos", "Recently played")
    internal val topPL = StationList("top", Lang.t("Populiarios pasaulyje", "Popular worldwide"), "🔥", "populiarios") { Health.visible(if (Catalog.ready) Catalog.top() else RadioBrowser.top()) }
    @Volatile internal var allCache: List<Station>? = null
    internal val allPL = StationList("all", Lang.t("Visos stotys", "All stations"), "🌍", "visos") {
        Health.visible(if (Catalog.ready) (allCache ?: Catalog.all().also { allCache = it }) else RadioBrowser.top(500))
    }
    internal fun countryPL(c: String) = StationList("cc:$c", Countries.name(c), Countries.flag(c), c) {
        Health.visible(if (Catalog.ready) Catalog.country(c) else RadioBrowser.byCountry(c))
    }
    /** Žanro grojaraštis (⋮ → „Žanras“, paieška): visos stotys su tuo Radio Browser „tag“. */
    internal fun tagPL(tag: String) = StationList("tag:$tag", tag.replaceFirstChar { it.titlecase() }, "#", "tag:$tag") {
        Health.visible(if (Catalog.ready) Catalog.byTag(tag) else RadioBrowser.byTag(tag))
    }
    /** Vartotojo grojaraštis (⋮ → „Pridėti į grojaraštį“); viršelis – pavadinimo raidės. */
    internal fun userPL(id: String) = StationList("user:$id", Playlists.get(id)?.name ?: Lang.t("Grojaraštis", "Playlist"), "", id) {
        Playlists.get(id)?.stations ?: emptyList()
    }
    internal fun userId(pl: StationList) = pl.id.removePrefix("user:").takeIf { pl.id.startsWith("user:") }
    /** Kito žmogaus viešas grojaraštis (Klausytojų grojaraščiai, sekami): stotys iš serverio, be ryšio – iš kešo. */
    internal fun pubPL(id: String, name: String = Public.cached(id)?.name ?: Lang.t("Grojaraštis", "Playlist")) = StationList("pub:$id", name, "", id) {
        Public.fetch(id)?.let { if (it.gone) emptyList() else it.stations }
            ?: Public.cached(id)?.takeIf { !it.gone && it.stations.isNotEmpty() }?.stations
    }
    internal fun pubId(pl: StationList) = pl.id.removePrefix("pub:").takeIf { pl.id.startsWith("pub:") }
    /** Populiariausi vieši grojaraščiai pradžios ekranui (laikas, sąrašas) – ne dažniau kaip kas minutę. */
    internal var pubShelf: Pair<Long, List<PubList>>? = null
    internal var countries: List<Country> = emptyList()

    internal inner class Rows(var items: List<Station>, val plId: String? = null) : BaseAdapter() {
        inner class Holder(val cv: ImageView, val name: TextView, val sub: TextView, val pin: ImageView, val star: ImageView, val more: ImageView)

        override fun getCount() = items.size
        override fun getItem(i: Int) = items[i]
        override fun getItemId(i: Int) = i.toLong()

        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val row = convert ?: LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(6), 0, dp(6))
                val cv = cover(52)
                addView(cv)
                val texts = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(4), 0) }
                val name = text(16f)
                val sub = text(13f, p.textDim)
                texts.addView(name); texts.addView(sub)
                addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                // Savo grojaraštyje – „prisegta“ žymė (✓ oranžiniame apskritime): paspaudus stotis pašalinama, apačioje –
                // „Atšaukti“.
                val pin = ImageView(this@MainActivity).apply {
                    setImageDrawable(ui.icon(R.drawable.ic_check, p.onAccent))
                    val pad = dp(5); setPadding(pad, pad, pad, pad)
                    background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.accent) }
                    contentDescription = Lang.t("Pašalinti iš grojaraščio", "Remove from playlist")
                    isFocusable = false
                }
                addView(pin, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(10) })
                val star = iconBtn(R.drawable.ic_star, 22) {}
                star.isFocusable = false
                addView(star)
                val more = iconBtn(R.drawable.ic_ellipsis_vertical, 22, p.textDim) {}
                more.isFocusable = false
                addView(more)
                layoutParams = AbsListView.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                tag = Holder(cv, name, sub, pin, star, more)
            }
            val hd = row.tag as Holder
            val ws = items[i]
            Covers.into(hd.cv, ws)
            val cur = Player.station?.uuid == ws.uuid
            hd.name.text = ws.name
            hd.name.setTextColor(if (cur) p.accentText else p.text)
            hd.sub.text = ws.info()
            val fav = Library.isFavorite(ws.uuid)
            hd.star.setImageDrawable(ui.icon(if (fav) R.drawable.ic_star_filled else R.drawable.ic_star, if (fav) p.accentText else p.textDim))
            hd.star.setOnClickListener { Library.toggleFavorite(ws); notifyDataSetChanged() }
            hd.more.setOnClickListener { stationMenu(ws, plId) }
            hd.pin.visibility = if (plId != null) View.VISIBLE else View.GONE
            hd.pin.setOnClickListener { if (plId != null) unpin(plId, ws) }
            return row
        }
    }

    /** „1 stotis“, „3 stotys“, „12 stočių“ / „1 station“, „3 stations“ ([Lang.plural]). */
    internal fun stations(n: Int) = Lang.stations(n)
    internal fun followers(n: Int) = Lang.plural(n, "sekėjas", "sekėjai", "sekėjų", "follower", "followers")

    internal lateinit var undoBar: LinearLayout
    internal lateinit var undoText: TextView
    internal lateinit var undoBtn: TextView
    internal var undoAction: (() -> Unit)? = null
    internal val hideUndo = Runnable { undoBar.animate().alpha(0f).setDuration(150).withEndAction { undoBar.visibility = View.GONE }.start() }

    internal var countrySortAz = false

    internal fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    // ================================================================== grojimas

    internal fun play(ws: Station, from: List<Station>, name: String) {
        Player.playFrom(ws, from, name)
        refresh()
    }

    internal fun playRandomWorld() {
        thread(name = "world-random", isDaemon = true) {
            val l = Health.visible(if (Catalog.ready) Catalog.random(null) else RadioBrowser.top()) ?: emptyList()
            h.post { Player.playRandom(l, Lang.t("Atsitiktinės stotys", "Random stations")); refresh() }
        }
    }

    internal fun playPause() {
        when {
            Player.playing -> Player.stop("pauzė (mygtukas)")
            Player.station != null -> Player.play()
            else -> playRandomWorld()
        }
        refresh()
    }

    // ================================================================== būsena

    /** Android 13+: pranešimo leidimo paprašoma vieną kartą, kai radijas pirmą kartą groja (ne paleidus programą). */
    internal fun askNotifications() {
        if (android.os.Build.VERSION.SDK_INT < 33) return
        val pr = getSharedPreferences("radio", MODE_PRIVATE)
        if (pr.getBoolean("askedNotif", false) ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) return
        pr.edit().putBoolean("askedNotif", true).apply()
        requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
    }
}
