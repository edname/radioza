package lt.radioza.ui

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.R
import lt.radioza.RadioLog
import lt.radioza.catalog.Catalog
import lt.radioza.library.Account
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.library.Public
import lt.radioza.player.Player

// Grojaraščio ekranas: stotys kaip dainos.

internal fun MainActivity.buildList(pl: StationList): View {
    val list = ListView(this).apply {
        divider = null
        selector = RippleDrawable(ColorStateList.valueOf(p.ripple), null, android.graphics.drawable.ColorDrawable(-1))
        isVerticalScrollBarEnabled = false
        cacheColorHint = 0
    }
    // Antraštė: viršelis, pavadinimas, kiekis, 🔀 ir didelis ▶.
    val head = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(8))
        background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.mood(Covers.mood(null, pl.seed)), p.background))
    }
    head.addView(iconBtn(R.drawable.ic_chevron_left, 26) { goBack() })
    val big = ImageView(this).apply { setImageDrawable(plArt(pl)); round(8f); elevation = dpf(12f) }
    head.addView(big, LinearLayout.LayoutParams(dp(200), dp(200)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(4); bottomMargin = dp(16) })
    val titleView = text(26f, bold = true).apply { text = pl.title; isSingleLine = false; maxLines = 2 }
    head.addView(titleView)
    val count = text(14f, p.textDim).apply { isSingleLine = false; setPadding(0, dp(4), 0, 0) }
    head.addView(count)
    val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val sh = iconBtn(R.drawable.ic_shuffle, 26) { Player.setShuffle(!Player.shuffle); refresh() }
    actions.addView(sh)
    val uid = userId(pl)
    val pid = pubId(pl)
    if (uid != null) actions.addView(iconBtn(R.drawable.ic_ellipsis_vertical, 26, p.textDim) { playlistMenu(uid) })
    // Šalis, žanras, mėgstamos, vieši… → savas grojaraštis su visomis stotimis, paskui išsivalyti (✓ prie stoties).
    // „Visos stotys“ – per daug (dešimtys tūkstančių), todėl ne.
    var rowsRef: MainActivity.Rows? = null
    if (uid == null && pl.id != "all") {
        val copy = smallPill().apply { contentDescription = Lang.t("Kopijuoti į grojaraštį", "Copy to a new playlist") }
        setPill(copy, Lang.t("Į grojaraštį", "Save as playlist"), R.drawable.ic_list_plus, false)
        copy.setOnClickListener {
            val l = rowsRef?.items.orEmpty()
            if (l.isEmpty()) { toast(Lang.t("Sąrašas dar įkeliamas", "The list is still loading")); return@setOnClickListener }
            val up = Playlists.createFrom(pl.title, l)
            showUndo(Lang.t("Sukurtas grojaraštis „${up.name}“ (${stations(up.stations.size)}). Ko nereikia – spausk ✓ prie stoties.", "Created playlist “${up.name}” (${stations(up.stations.size)}). Tap ✓ next to a station to remove it."), null, 6000)
            push(Screen.List(userPL(up.id)))
        }
        actions.addView(copy, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).apply { leftMargin = dp(4) })
    }
    // Savo: „Padaryti viešą“ / „Viešas“; kito: „Sekti“ / „Sekama“ (savo – „Tavo grojaraštis“) – kaip web List.svelte.
    val pill = smallPill().apply { visibility = View.GONE }
    actions.addView(pill, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).apply { leftMargin = dp(4) })
    val share = iconBtn(R.drawable.ic_share_2, 22) {
        if (uid != null) Account.publicId(uid)?.let { sharePlaylist(it, Playlists.get(uid)?.name ?: pl.title) }
        else if (pid != null) sharePlaylist(pid, Public.cached(pid)?.name ?: pl.title)
    }.apply { visibility = View.GONE; contentDescription = Lang.t("Dalintis grojaraščiu", "Share playlist") }
    actions.addView(share)
    pill.setOnClickListener {
        if (uid != null) togglePublic(uid)
        else if (pid != null) Public.cached(pid)?.let { pb -> if (pb.mine) openOwn(pid) else toggleFollow(pb) }
    }
    actions.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    val rows = Rows(emptyList(), uid)
    rowsRef = rows
    val play = playCircle(56, p.accent, p.onAccent) {
        val l = rows.items
        when {
            l.isEmpty() -> {}
            Player.queueName == pl.title && Player.station != null ->
                if (Player.playing) Player.stop("pauzė (mygtukas)") else Player.play()
            Player.shuffle -> Player.playRandom(l, pl.title)
            else -> play(l[0], l, pl.title)
        }
        refresh()
    }
    actions.addView(play)
    head.addView(actions, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    list.addHeaderView(head, null, false)
    val foot = text(14f, p.textDim).apply { isSingleLine = false; gravity = Gravity.CENTER; setPadding(dp(16), dp(20), dp(16), dp(24)) }
    list.addFooterView(foot, null, false)
    list.adapter = rows
    list.setOnItemClickListener { _, _, pos, _ ->
        val i = pos - list.headerViewsCount
        if (i in rows.items.indices) play(rows.items[i], rows.items, pl.title)
    }

    /** Savo / viešo grojaraščio antraštė: būsena, autorius, sekėjai, mygtukai. */
    fun fillHead() {
        if (uid != null) {
            val up = Playlists.get(uid)
            val pub = up?.public == true
            pill.visibility = if (Account.available && up != null) View.VISIBLE else View.GONE
            setPill(pill, if (pub) Lang.t("Viešas", "Public") else Lang.t("Padaryti viešą", "Make public"), if (pub) R.drawable.ic_globe else R.drawable.ic_eye, pub)
            share.visibility = if (pub && Account.publicId(uid) != null) View.VISIBLE else View.GONE
            count.text = (if (pub) Lang.t("Viešas grojaraštis · ", "Public playlist · ") else Lang.t("Privatus grojaraštis · ", "Private playlist · ")) + stations(up?.stations?.size ?: 0)
        } else if (pid != null) {
            val pb = Public.cached(pid)
            val live = pb != null && !pb.gone
            pill.visibility = if (live) View.VISIBLE else View.GONE
            share.visibility = pill.visibility
            if (pb?.mine == true) setPill(pill, Lang.t("Tavo grojaraštis", "Your playlist"), R.drawable.ic_pencil, false)
            else Account.isFollowing(pid).let { f -> setPill(pill, if (f) Lang.t("Sekama", "Following") else Lang.t("Sekti", "Follow"), if (f) R.drawable.ic_check else R.drawable.ic_plus, f) }
            if (pb != null && !pb.gone) titleView.text = pb.name
            count.text = when {
                pb == null -> Lang.t("Viešas grojaraštis", "Public playlist")
                pb.gone -> Lang.t("Grojaraštis nerastas", "Playlist not found")
                else -> "${pb.author} · ${stations(pb.count)} · ${followers(pb.followers)}"
            }
        }
    }

    var gen = 0
    var loadedReady = Catalog.ready
    fun load() {
        val my = ++gen
        foot.text = Lang.t("Įkeliama…", "Loading…")
        loadedReady = Catalog.ready
        thread(name = "pl-load", isDaemon = true) {
            val r = try { pl.fetch() } catch (t: Throwable) { RadioLog.e("WORLD", pl.title, t); null }
            h.post {
                if (my != gen) return@post
                if (r == null) {
                    foot.text = if (!Network.up) Lang.t("Nėra interneto.", "No internet.") else Lang.t("Nepavyko gauti sąrašo.", "Couldn't load the list.")
                    return@post
                }
                rows.items = r
                rows.notifyDataSetChanged()
                // Greito slinkimo juostos nėra: ji užima dešinį kraštą ir „suvalgo“ ▶ ir ☆ (emuliatoriuje 2026-12-03).
                val fromApi = !Catalog.ready && pl.id != "fav" && !pl.id.startsWith("queue") && uid == null && pid == null
                if (uid != null || pid != null) fillHead()
                else count.text = stations(r.size) + if (fromApi) Lang.t(" · iš interneto (visas katalogas dar neatsisiųstas)", " · from the internet (full catalogue not downloaded yet)") else ""
                val gone = pid != null && Public.cached(pid)?.gone == true
                foot.setOnClickListener { if (pid != null) { Account.follow(pid, false); toast(Lang.t("Pašalinta", "Removed")); goBack() } }
                foot.isClickable = gone && Account.isFollowing(pid!!) // setOnClickListener įjungia – nustatoma po jo
                foot.text = when {
                    gone -> Lang.t("Šis grojaraštis ištrintas arba autorius jį padarė privačiu.", "This playlist was deleted or made private by its author.") +
                        if (foot.isClickable) Lang.t("\n\nPaspausk čia – pašalinti iš tavo grojaraščių.", "\n\nTap here to remove it from your playlists.") else ""
                    r.isEmpty() && pl.id == "fav" -> Lang.t("Dar nėra mėgstamų. Spausk ☆ prie stoties.", "No favourites yet. Tap ☆ next to a station.")
                    r.isEmpty() && uid != null -> Lang.t("Dar tuščia. Prie stoties spausk ⋮ → „Pridėti į grojaraštį“.", "Nothing here yet. Tap ⋮ next to a station → “Add to playlist”.")
                    r.isEmpty() -> Lang.t("Tuščia.", "Empty.")
                    else -> ""
                }
            }
        }
    }
    load()
    var favKey = Library.favorites.size
    var userKey = uid?.let { Playlists.get(it)?.stations?.size }
    fillHead()
    screenRefresh = {
        fillHead()
        if (uid != null && Playlists.get(uid)?.stations?.size != userKey) { userKey = Playlists.get(uid)?.stations?.size; load() }
        sh.setImageDrawable(ui.icon(R.drawable.ic_shuffle, if (Player.shuffle) p.accentText else p.textDim))
        setPlayIcon(play, Player.playing && Player.queueName == pl.title && Player.station != null)
        if (pl.id == "fav" && Library.favorites.size != favKey) { favKey = Library.favorites.size; load() }
        if (!loadedReady && Catalog.ready) load() // katalogas ką tik atsisiuntė – sąrašas iš jo
        rows.notifyDataSetChanged()
    }
    return list
}
