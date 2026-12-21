package lt.radioza.ui

import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.R
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Country
import lt.radioza.catalog.RadioBrowser
import lt.radioza.library.Library

// Visos šalys: paieška ir rikiavimas.

/** Viešo grojaraščio eilutė (klausytojų sąrašas, paieška). */
/** Šalys, kurios rūpi: sava (LT), neseniai klausytų stočių, toliau – daugiausia stočių turinčios. */
internal fun MainActivity.myCountries(limit: Int): List<Country> {
    val by = countries.associateBy { it.code }
    val first = (listOf(Countries.HOME) + Library.recent.map { it.country }).distinct().mapNotNull { by[it] }
        .filter { it.code != Countries.NO_COUNTRY }
    return (first + countries.sortedByDescending { it.count }.filter { it !in first && it.code != Countries.NO_COUNTRY }).take(limit)
}

internal fun MainActivity.loadCountriesThen(done: () -> Unit) {
    if (Catalog.ready) { countries = Catalog.countries; done(); return }
    if (countries.isNotEmpty() || !Network.up) { done(); return }
    thread(name = "countries", isDaemon = true) {
        val r = try { RadioBrowser.countries() } catch (t: Throwable) { null }
        h.post { if (r != null) countries = Countries.sort(r); done() }
    }
}

/** Visos šalys: paieška (abiem kalbomis), „Daugiausia stočių“ / „A–Ž“ su raidžių antraštėmis; viršuje – tavo šalys. */
internal fun MainActivity.buildCountries(): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(screenBar(Lang.t("Visos šalys", "All countries")))
    val box = searchField(Lang.t("Ieškoti šalies", "Search countries"))
    col.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).apply { setMargins(dp(16), dp(8), dp(16), dp(8)) })
    val sorts = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(16), 0, dp(16), dp(6)) }
    val byCount = smallPill(); val byAz = smallPill()
    sorts.addView(byCount, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)))
    sorts.addView(byAz, LinearLayout.LayoutParams(WRAP_CONTENT, dp(34)).apply { leftMargin = dp(8) })
    col.addView(sorts)
    val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val foot = text(14f, p.textDim).apply { isSingleLine = false; gravity = Gravity.CENTER; setPadding(dp(16), dp(16), dp(16), dp(24)) }
    val scroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = true
        addView(LinearLayout(this@buildCountries).apply { orientation = LinearLayout.VERTICAL; addView(listCol); addView(foot) })
    }
    col.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    fun head(t: String) = listCol.addView(text(13f, p.textDim, bold = true).apply { text = t; setPadding(dp(16), dp(14), dp(16), dp(4)) })
    fun row(c: Country) = listCol.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(7), dp(16), dp(7))
        background = tileBg(p.background, 0f)
        isClickable = true
        setOnClickListener { hideKeyboard(); push(Screen.List(countryPL(c.code))) }
        addView(TextView(this@buildCountries).apply { text = Countries.flag(c.code); textSize = 24f; gravity = Gravity.CENTER }, LinearLayout.LayoutParams(dp(40), WRAP_CONTENT))
        addView(text(16f).apply { text = Countries.name(c.code); setPadding(dp(12), 0, dp(8), 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(text(13f, p.textDim).apply { text = java.text.NumberFormat.getIntegerInstance(Lang.locale()).format(c.count) })
    })

    val collator = java.text.Collator.getInstance(Lang.locale()).apply { strength = java.text.Collator.PRIMARY }
    fun fill() {
        setPill(byCount, Lang.t("Daugiausia stočių", "Most stations"), R.drawable.ic_arrow_down_wide_narrow, !countrySortAz)
        setPill(byAz, if (Lang.lt) "A–Ž" else "A–Z", R.drawable.ic_arrow_down_a_z, countrySortAz)
        listCol.removeAllViews()
        val all = countries.filter { it.code != Countries.NO_COUNTRY }
        if (all.isEmpty()) { foot.text = if (Network.up) Lang.t("Įkeliama…", "Loading…") else Lang.t("Nėra interneto.", "No internet."); return }
        val q = Catalog.fold(box.text.toString().trim())
        if (q.isNotEmpty()) {
            val found = if (q.length >= 2) Countries.match(all, q, 300)
                else all.filter { Catalog.fold(Countries.name(it.code)).startsWith(q) }.sortedByDescending { it.count }
            found.forEach { row(it) }
            foot.text = if (found.isEmpty()) Lang.t("Nieko nerasta.", "Nothing found.") else ""
            return
        }
        val mine = myCountries(4).take(1 + Library.recent.map { it.country }.distinct().size).take(6)
        if (mine.isNotEmpty()) { head(Lang.t("TAVO", "YOURS")); mine.forEach { row(it) } }
        if (countrySortAz) {
            var letter = ""
            all.sortedWith { a, b -> collator.compare(Countries.name(a.code), Countries.name(b.code)) }.forEach { c ->
                val l = Countries.name(c.code).take(1).uppercase(Lang.locale())
                if (l != letter) { letter = l; head(l) }
                row(c)
            }
        } else {
            head(Lang.t("VISOS · ${all.size}", "ALL · ${all.size}"))
            all.sortedByDescending { it.count }.forEach { row(it) }
        }
        foot.text = ""
    }
    // slenkant – klaviatūra žemyn, kad matytųsi daugiau šalių
    scroll.setOnScrollChangeListener { _, _, y, _, oldY -> if (y != oldY && box.hasFocus()) { box.clearFocus(); hideKeyboard() } }
    byCount.setOnClickListener { countrySortAz = false; fill(); scroll.scrollTo(0, 0) }
    byAz.setOnClickListener { countrySortAz = true; fill(); scroll.scrollTo(0, 0) }
    val typed = Runnable { fill(); scroll.scrollTo(0, 0) }
    box.onTyped(h, typed, 150)
    box.setOnEditorActionListener { _, act, _ -> if (act == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); true } else false }
    fill()
    loadCountriesThen { fill() }
    var readyKey = Catalog.ready
    screenRefresh = { if (Catalog.ready != readyKey) { readyKey = Catalog.ready; loadCountriesThen { fill() } } }
    return col
}
