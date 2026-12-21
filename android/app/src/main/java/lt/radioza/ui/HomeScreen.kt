package lt.radioza.ui

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Calendar
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.R
import lt.radioza.Updates
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.RadioBrowser
import lt.radioza.library.Account
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.library.Public

// Pradžia: pasisveikinimas, naujinimas, greitieji grojaraščiai, neseniai klausytos, šalys.

internal fun MainActivity.greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..10 -> Lang.t("Labas rytas", "Good morning")
    in 11..17 -> Lang.t("Laba diena", "Good afternoon")
    else -> Lang.t("Labas vakaras", "Good evening")
}

internal fun MainActivity.buildHome(): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(16)) }
    val scroll = ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false }

    // Antraštė: pasisveikinimas + paskyros mygtukas (docs/accounts.md).
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    head.addView(text(26f, bold = true).apply { text = greeting() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    val avatar = FrameLayout(this).apply { isClickable = true; setOnClickListener { accountClick() } }
    val avatarLetter = text(17f, p.onAccent, true).apply { gravity = Gravity.CENTER }
    val avatarIcon = ImageView(this).apply { setImageDrawable(ui.icon(R.drawable.ic_user, p.text)); setPadding(dp(7), dp(7), dp(7), dp(7)) }
    avatar.addView(avatarIcon, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    avatar.addView(avatarLetter, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
    fun fillAvatar() {
        val mail = Account.email
        // Be paskyrų (be serverio) mygtukas lieka – atidaro nustatymus (kalba, tema).
        avatar.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(if (mail != null) p.accent else p.tile) }
        avatarLetter.text = mail?.firstOrNull()?.uppercase() ?: ""
        avatarLetter.visibility = if (mail != null) View.VISIBLE else View.GONE
        avatarIcon.visibility = if (mail != null) View.GONE else View.VISIBLE
        avatar.contentDescription = if (mail != null) Lang.t("Paskyra $mail", "Account $mail") else Lang.t("Prisijungti", "Sign in")
    }
    fillAvatar()
    head.addView(avatar, LinearLayout.LayoutParams(dp(36), dp(36)))
    col.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    // Nauja versija svetainėje (Updates) – paspaudus naršyklėje atidaromas atsisiuntimo puslapis.
    val update = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = GradientDrawable().apply { cornerRadius = dpf(8f); setColor(p.accent) }
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isClickable = true
        visibility = View.GONE
        setOnClickListener { Updates.open(this@buildHome) }
    }
    val updTitle = text(16f, p.onAccent, true)
    val updNotes = text(13f, 0xFF1A1A1A.toInt()).apply { isSingleLine = false; maxLines = 3 }
    update.addView(updTitle); update.addView(updNotes)
    col.addView(update, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

    // „Paieška“ – kaip laukelis, paspaudus atidaromas paieškos ekranas.
    val search = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply { cornerRadius = dpf(8f); setColor(p.field) }
        setPadding(dp(12), 0, dp(12), 0)
        isClickable = true
        setOnClickListener { push(Screen.Search) }
        addView(ImageView(this@buildHome).apply { setImageDrawable(ui.icon(R.drawable.ic_search, p.fieldText)) },
            LinearLayout.LayoutParams(dp(22), dp(22)))
        addView(text(16f, p.fieldPlaceholder).apply { text = Lang.t("Stotis, šalis ar žanras", "Search stations, countries or genres"); setPadding(dp(10), 0, 0, 0) })
    }
    col.addView(search, LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).apply { topMargin = dp(14) })

    // Katalogo būsena (atsisiuntimas, mygtukas per mobilų ryšį).
    val banner = text(14f, p.textDim).apply { isSingleLine = false; setPadding(dp(4), dp(10), dp(4), 0) }
    col.addView(banner, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    val dl = text(15f, p.background, true).apply {
        text = Lang.t("Atsisiųsti visą katalogą (~40 MB)", "Download the full catalogue (~40 MB)")
        gravity = Gravity.CENTER
        setPadding(dp(18), 0, dp(18), 0)
        background = GradientDrawable().apply { cornerRadius = dpf(22f); setColor(p.text) }
        setOnClickListener { Catalog.refresh(force = true); refresh() }
    }
    col.addView(dl, LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)).apply { topMargin = dp(8); gravity = Gravity.CENTER_HORIZONTAL })

    // Greitieji grojaraščiai 2 × 2.
    val quick = listOf(favPL, topPL, allPL, null)
    for (r in 0 until 2) {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (c in 0 until 2) {
            val pl = quick[r * 2 + c]
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                background = tileBg(p.tile, 6f)
                round(6f)
                isClickable = true
            }
            val cv = cover(56, 0f).apply { setImageDrawable(if (pl != null) plArt(pl) else Covers.Art(Lang.t("Atsitiktinė", "Random"), big = "🎲", seed = "kauliukas")) }
            tile.addView(cv)
            tile.addView(text(14f, bold = true).apply { text = pl?.title ?: Lang.t("Atsitiktinė stotis", "Random station"); isSingleLine = false; maxLines = 2; setPadding(dp(10), 0, dp(6), 0) },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            tile.setOnClickListener { if (pl != null) push(Screen.List(pl)) else playRandomWorld() }
            row.addView(tile, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(if (c == 0) 0 else dp(4), dp(4), if (c == 0) dp(4) else 0, dp(4)) })
        }
        col.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (r == 0) topMargin = dp(14) })
    }

    // Savi grojaraščiai – pirma „+ Naujas“.
    col.addView(sectionTitle(Lang.t("Tavo grojaraščiai", "Your playlists")))
    val mineRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    col.addView(HorizontalScrollView(this).apply { addView(mineRow); isHorizontalScrollBarEnabled = false }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    fun mineCard(art: Drawable, title: String, sub: String, row: LinearLayout = mineRow, onClick: () -> Unit) {
        addCard(row, title, sub, onClick) { it.setImageDrawable(art) }
    }
    fun mineKey() = Playlists.all.joinToString { "${it.id}/${it.name}/${it.stations.size}/${it.public}" } + "|" +
        Public.followed().joinToString { "${it.id}/${it.name}/${it.gone}" }
    fun fillMine() {
        mineRow.removeAllViews()
        mineCard(Covers.Art(Lang.t("Naujas", "New"), big = "+", seed = "naujas grojaraštis"), Lang.t("Naujas grojaraštis", "New playlist"), Lang.t("Sukurti", "Create")) {
            askName(Lang.t("Naujas grojaraštis", "New playlist"), "", Lang.t("Sukurti", "Create")) { name -> val up = Playlists.create(name); push(Screen.List(userPL(up.id))) }
        }
        Playlists.all.forEach { up ->
            val pl = userPL(up.id)
            mineCard(plArt(pl), up.name, (if (up.public) Lang.t("Viešas · ", "Public · ") else "") + stations(up.stations.size)) { push(Screen.List(pl)) }
        }
        // Sekami kitų klausytojų grojaraščiai – po savų (kaip web bibliotekoje).
        Public.followed().forEach { pb ->
            mineCard(Covers.Art(pb.name, seed = pb.id), pb.name, if (pb.gone) Lang.t("Nebėra", "Unavailable") else pb.author.ifEmpty { Lang.t("Sekama", "Following") }) {
                push(Screen.List(pubPL(pb.id, pb.name)))
            }
        }
    }
    fillMine()
    var mineShown = mineKey()

    // Neseniai klausytos – horizontali juosta.
    val recentHead = sectionTitle(recentTitle)
    col.addView(recentHead)
    val recentRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val recentScroll = HorizontalScrollView(this).apply { addView(recentRow); isHorizontalScrollBarEnabled = false }
    col.addView(recentScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    fun fillRecent() {
        recentRow.removeAllViews()
        val l = Library.recent
        recentHead.visibility = if (l.isEmpty()) View.GONE else View.VISIBLE
        recentScroll.visibility = recentHead.visibility
        l.take(15).forEach { ws ->
            addCard(recentRow, ws.name, Countries.name(ws.country), { play(ws, Library.recent, recentTitle) }) { Covers.into(it, ws) }
        }
    }
    fillRecent()

    // Klausytojų grojaraščiai (vieši, docs/accounts.md) – populiariausi; pirma kortelė – visi ir paieška.
    val pubHead = sectionTitle(Lang.t("Klausytojų grojaraščiai", "Listener playlists"))
    col.addView(pubHead)
    val pubRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    val pubScroll = HorizontalScrollView(this).apply { addView(pubRow); isHorizontalScrollBarEnabled = false }
    col.addView(pubScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    fun fillPub() {
        val l = pubShelf?.second.orEmpty()
        pubHead.visibility = if (l.isEmpty()) View.GONE else View.VISIBLE
        pubScroll.visibility = pubHead.visibility
        pubRow.removeAllViews()
        if (l.isEmpty()) return
        mineCard(Covers.Art(Lang.t("Visi", "All"), big = "🔎", seed = "klausytojų grojaraščiai"), Lang.t("Visi grojaraščiai", "All playlists"), Lang.t("Ieškoti", "Search"), pubRow) { push(Screen.Lists) }
        l.forEach { pb -> mineCard(Covers.Art(pb.name, seed = pb.id), pb.name, pb.author, pubRow) { push(Screen.List(pubPL(pb.id, pb.name))) } }
    }
    fillPub()
    if (Account.available && Network.up && System.currentTimeMillis() - (pubShelf?.first ?: 0) > 60_000) {
        thread(name = "pub-shelf", isDaemon = true) {
            val r = Public.list(limit = 15)
            h.post { if (r != null) { pubShelf = System.currentTimeMillis() to r; fillPub() } }
        }
    }

    // Parama: programa nemokama, be reklamų – kava per Buy Me a Coffee.
    val support = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        background = RippleDrawable(ColorStateList.valueOf(p.ripple), GradientDrawable().apply { cornerRadius = dpf(8f); setColor(p.card) }, null)
        setPadding(dp(14), dp(12), dp(10), dp(12))
        isClickable = true
        contentDescription = Lang.t("Paremti RadioZA – Buy Me a Coffee", "Support RadioZA – Buy Me a Coffee")
        setOnClickListener { openSupport() }
    }
    support.addView(ImageView(this).apply {
        setImageDrawable(ui.icon(R.drawable.ic_coffee, p.onAccent))
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(p.accent) }
        setPadding(dp(9), dp(9), dp(9), dp(9))
    }, LinearLayout.LayoutParams(dp(42), dp(42)))
    val supportTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
    supportTexts.addView(text(15f, bold = true).apply { text = Lang.t("Patinka RadioZA? Nupirk kavą", "Enjoying RadioZA? Buy me a coffee") })
    supportTexts.addView(text(13f, p.textDim).apply { text = Lang.t("Programa nemokama ir be reklamų – kava padeda išlaikyti serverį.", "The app is free and ad-free – a coffee helps keep the server running."); isSingleLine = false; maxLines = 2 })
    support.addView(supportTexts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    support.addView(ImageView(this).apply { setImageDrawable(ui.icon(R.drawable.ic_chevron_right, p.textDim)) }, LinearLayout.LayoutParams(dp(22), dp(22)))
    col.addView(support, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24) })

    // Šalys – viena horizontali juosta: sava, neseniai klausytų, didžiausios; gale „Visos šalys →“
    // (visų 235 šalių kortelėse ieškoti tekdavo per dešimtis ekranų).
    col.addView(sectionTitle(Lang.t("Šalys", "Countries")))
    val ccRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
    col.addView(HorizontalScrollView(this).apply { addView(ccRow); isHorizontalScrollBarEnabled = false }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    var shownCountries = 0
    fun fillCountries() {
        ccRow.removeAllViews()
        shownCountries = countries.size
        mineCard(Covers.Art(Lang.t("Visos šalys", "All countries"), big = "🌍", seed = "visos šalys"), Lang.t("Visos šalys", "All countries"),
            if (countries.isEmpty()) Lang.t("Ieškoti", "Search") else "${countries.size} · " + Lang.t("ieškoti", "search"), ccRow) { push(Screen.Countries) }
        myCountries(12).forEach { c ->
            val pl = countryPL(c.code)
            mineCard(plArt(pl), pl.title, stations(c.count), ccRow) { push(Screen.List(pl)) }
        }
    }
    var loadingCountries = false
    fun loadCountries() {
        if (Catalog.ready) { countries = Catalog.countries; fillCountries(); return }
        if (countries.isNotEmpty()) { fillCountries(); return }
        if (loadingCountries || !Network.up) return
        loadingCountries = true
        thread(name = "countries", isDaemon = true) {
            val r = try { RadioBrowser.countries() } catch (t: Throwable) { null }
            h.post { loadingCountries = false; if (r != null) { countries = Countries.sort(r); fillCountries() } }
        }
    }
    loadCountries()

    var recentKey = Library.recent.firstOrNull()?.uuid
    var readyKey = Catalog.ready
    screenRefresh = {
        fillAvatar()
        val rel = Updates.available
        update.visibility = if (rel == null) View.GONE else View.VISIBLE
        if (rel != null) {
            updTitle.text = Lang.t("Nauja versija ${rel.versionName} – atnaujinti", "New version ${rel.versionName} – update")
            updNotes.text = rel.notes.ifEmpty { Lang.t("Paspausk – atsidarys puslapis su mygtuku „Atsisiųsti“ (mėgstamos išliks).", "Tap to open the download page (your favourites will stay).") }
        }
        val upd = Catalog.updating
        banner.text = when {
            upd -> Catalog.progress
            Catalog.ready -> Lang.t("${Catalog.total} stočių · ${Catalog.countries.size} šalys · Radio Browser", "${Catalog.total} stations · ${Catalog.countries.size} countries · Radio Browser")
            !Network.up -> Lang.t("Nėra interneto – pasaulio radijui jo reikia.", "No internet – world radio needs it.")
            else -> Lang.t("Visas katalogas dar neatsisiųstas: sąrašai imami iš interneto (paieška ir „Visos stotys“ – ribotos).", "Full catalogue not downloaded yet: lists come from the internet (search and “All stations” are limited).")
        }
        dl.visibility = if (!upd && !Catalog.ready && Network.up) View.VISIBLE else View.GONE
        if (mineKey() != mineShown) { mineShown = mineKey(); fillMine() }
        if (Library.recent.firstOrNull()?.uuid != recentKey) { recentKey = Library.recent.firstOrNull()?.uuid; fillRecent() }
        if (Catalog.ready != readyKey || shownCountries == 0) { readyKey = Catalog.ready; loadCountries() }
    }
    return scroll
}

/** Kortelė horizontalioje juostoje: viršelis ([art]), pavadinimas, aprašas. */
internal fun MainActivity.addCard(row: LinearLayout, title: String, sub: String, onClick: () -> Unit, art: (ImageView) -> Unit) {
    val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; isClickable = true; setOnClickListener { onClick() } }
    card.addView(cover(120, 6f).also(art))
    card.addView(text(13f, bold = true).apply { text = title; setPadding(0, dp(6), 0, 0) }, LinearLayout.LayoutParams(dp(120), WRAP_CONTENT))
    card.addView(text(12f, p.textDim).apply { text = sub }, LinearLayout.LayoutParams(dp(120), WRAP_CONTENT))
    row.addView(card, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(12) })
}

internal fun MainActivity.sectionTitle(t: String) = text(20f, bold = true).apply {
    text = t
    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(24); bottomMargin = dp(12) }
}
