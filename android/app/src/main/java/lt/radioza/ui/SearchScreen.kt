package lt.radioza.ui

import android.content.res.ColorStateList
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.R
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Country
import lt.radioza.catalog.RadioBrowser
import lt.radioza.library.Account
import lt.radioza.library.PubList
import lt.radioza.library.Public
import lt.radioza.player.Health

// Paieška: stotys, šalys, žanrai ir vieši grojaraščiai.

internal fun MainActivity.buildSearch(): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(12), dp(8)) }
    bar.addView(iconBtn(R.drawable.ic_chevron_left, 26) { hideKeyboard(); goBack() })
    val box = searchField(Lang.t("Stotis, šalis ar žanras", "Search stations, countries or genres"))
    bar.addView(box, LinearLayout.LayoutParams(0, dp(46), 1f))
    col.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    val list = ListView(this).apply { divider = null; cacheColorHint = 0; selector = RippleDrawable(ColorStateList.valueOf(p.ripple), null, android.graphics.drawable.ColorDrawable(-1)) }
    // Virš stočių – rastos šalys ir žanrai.
    val extra = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    list.addHeaderView(extra, null, false)
    val foot = text(14f, p.textDim).apply { isSingleLine = false; gravity = Gravity.CENTER; setPadding(dp(16), dp(20), dp(16), dp(24)) }
    list.addFooterView(foot, null, false)
    var title = Lang.t("Paieška", "Search")
    val rows = Rows(emptyList())
    list.adapter = rows
    list.setOnItemClickListener { _, _, pos, _ ->
        val i = pos - list.headerViewsCount
        if (i in rows.items.indices) { hideKeyboard(); play(rows.items[i], rows.items, title) }
    }
    col.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    foot.text = if (Catalog.ready) Lang.t("Ieškoma visame kataloge (${Catalog.total} stočių), net be interneto.", "Searching the full catalogue (${Catalog.total} stations), even offline.") else Lang.t("Ieškoma per internetą.", "Searching online.")
    if (Catalog.ready) thread(name = "tags", isDaemon = true) { Catalog.tags() } // žanrų sąrašas – iš anksto

    fun fillExtra(cs: List<Country>, tags: List<Pair<String, Int>>, pls: List<PubList>, stations: Int) {
        extra.removeAllViews()
        if (cs.isNotEmpty()) {
            extra.addView(searchTitle(Lang.t("Šalys", "Countries")))
            cs.forEach { c ->
                val pl = countryPL(c.code)
                val sub = if (c.count > 0) Lang.t("Šalis · ${stations(c.count)}", "Country · ${stations(c.count)}") else Lang.t("Šalis", "Country")
                extra.addView(linkRow(plArt(pl), pl.title, sub) { push(Screen.List(pl)) })
            }
        }
        if (tags.isNotEmpty()) {
            extra.addView(searchTitle(Lang.t("Žanrai", "Genres")))
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), 0) }
            tags.forEach { (tg, n) ->
                chips.addView(text(14f).apply {
                    text = "#$tg  ${countShort(n)}"
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                    background = tileBg(p.tile, 18f)
                    isClickable = true
                    setOnClickListener { hideKeyboard(); push(Screen.List(tagPL(tg))) }
                }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { rightMargin = dp(8) })
            }
            extra.addView(HorizontalScrollView(this).apply { addView(chips); isHorizontalScrollBarEnabled = false })
        }
        if (pls.isNotEmpty()) {
            extra.addView(searchTitle(Lang.t("Klausytojų grojaraščiai", "Listener playlists")))
            pls.forEach { pb -> extra.addView(pubRow(pb)) }
        }
        if ((cs.isNotEmpty() || tags.isNotEmpty() || pls.isNotEmpty()) && stations > 0) extra.addView(searchTitle(Lang.t("Stotys", "Stations")))
    }

    var gen = 0
    fun go(hide: Boolean = true) {
        val q = box.text.toString().trim()
        if (q.length < 2) return
        if (hide) hideKeyboard()
        val my = ++gen
        title = Lang.t("Paieška: $q", "Search: $q")
        foot.text = Lang.t("Ieškoma „$q“…", "Searching “$q”…")
        val known = if (Catalog.ready) Catalog.countries else countries
        thread(name = "search", isDaemon = true) {
            // Vieši grojaraščiai – iš serverio, lygiagrečiai su katalogo paieška.
            var pls: List<PubList> = emptyList()
            val plsT = if (Account.available && Network.up) thread(name = "search-pub", isDaemon = true) { pls = Public.list(q, 4) ?: emptyList() } else null
            val cs = try {
                Countries.match(known.ifEmpty { RadioBrowser.countries() ?: emptyList() }, q, 4)
            } catch (t: Throwable) { emptyList() }
            val tags = try { (if (Catalog.ready) Catalog.searchTags(q, 10) else RadioBrowser.searchTags(q, 10)) ?: emptyList() } catch (t: Throwable) { emptyList() }
            val r = try { Health.visible(if (Catalog.ready) Catalog.search(q) else RadioBrowser.search(q)) } catch (t: Throwable) { null }
            plsT?.join(4000)
            val found = pls
            h.post {
                if (my != gen) return@post
                rows.items = r ?: emptyList()
                fillExtra(cs, tags, found, rows.items.size)
                // Adapteris iš naujo – sąrašas nuo viršaus (šalys, žanrai). Vien setSelection emuliatoriuje
                // palikdavo antraštę už ekrano, kai ji išaugdavo po klaviatūros uždarymo.
                list.adapter = rows
                foot.text = when {
                    r == null && cs.isEmpty() && tags.isEmpty() && found.isEmpty() -> Lang.t("Nepavyko ieškoti.", "Search failed.")
                    rows.items.isEmpty() && cs.isEmpty() && tags.isEmpty() && found.isEmpty() -> Lang.t("Nieko nerasta.", "Nothing found.")
                    else -> ""
                }
            }
        }
    }
    box.setOnEditorActionListener { _, act, ev ->
        if (act == EditorInfo.IME_ACTION_SEARCH || (ev?.keyCode == android.view.KeyEvent.KEYCODE_ENTER && ev.action == android.view.KeyEvent.ACTION_DOWN)) { go(); true } else false
    }
    // Ieško rašant (kai katalogas įrenginyje – be tinklo, greitai); per API – tik paspaudus paiešką.
    val typed = Runnable { if (Catalog.ready) go(hide = false) }
    box.onTyped(h, typed, 450)
    box.requestFocus()
    h.postDelayed({ getSystemService(InputMethodManager::class.java)?.showSoftInput(box, 0) }, 200)
    screenRefresh = { rows.notifyDataSetChanged() }
    return col
}

internal fun MainActivity.searchTitle(t: String) = text(18f, bold = true).apply {
    text = t
    setPadding(dp(16), dp(16), dp(16), dp(8))
}

/** „1,2 tūkst.“ / „1.2k“. */
internal fun MainActivity.countShort(n: Int): String {
    if (n < 1000) return "$n"
    val v = "%.1f".format(java.util.Locale.US, n / 1000f)
    return if (Lang.lt) v.replace('.', ',') + " tūkst." else v.removeSuffix(".0") + "k"
}
