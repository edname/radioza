package lt.radioza.ui

import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import lt.radioza.Lang
import lt.radioza.R
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Station
import lt.radioza.catalog.Tags
import lt.radioza.library.Account
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.player.Links

// ⋮ meniu: stoties ir grojaraščio veiksmai, „Atšaukti“ juosta.

/**
 * ⋮ prie stoties ir grotuve: mėgstama, stoties šalis → tos šalies grojaraštis,
 * stoties žanrai → kitos to žanro stotys. Apatinis lapas kaip muzikos programose.
 */
/**
 * Stoties nuoroda `https://radioza.lt/<šalis>/<pavadinimas>` ([Links]). Atidarius – web stoties puslapis su ▶.
 */
internal fun MainActivity.shareStation(ws: Station) = Links.url(ws.uuid) { url ->
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "${ws.name} – RadioZA")
        putExtra(Intent.EXTRA_TEXT, Lang.t("Klausyk „${ws.name}“ per RadioZA: $url", "Listen to “${ws.name}” on RadioZA: $url"))
    }
    runCatching { startActivity(Intent.createChooser(send, Lang.t("Dalintis stotimi", "Share station"))) }.onFailure { toast(Lang.t("Nepavyko atidaryti dalinimosi", "Couldn't open sharing")) }
}

/** Pašalinti iš savo grojaraščio vienu paspaudimu; apačioje – „Atšaukti“ (grąžina į tą pačią vietą). */
internal fun MainActivity.unpin(plId: String, ws: Station) {
    val up = Playlists.get(plId) ?: return
    val at = up.stations.indexOfFirst { it.uuid == ws.uuid }
    Playlists.remove(plId, ws.uuid)
    refresh()
    showUndo(Lang.t("Pašalinta iš „${up.name}“", "Removed from “${up.name}”"), Lang.t("ATŠAUKTI", "UNDO")) { Playlists.insert(plId, ws, maxOf(0, at)); refresh() }
}

internal fun MainActivity.buildUndoBar(): View {
    undoText = TextView(this).apply { textSize = 14f; setTextColor(p.inverseText); typeface = android.graphics.Typeface.DEFAULT_BOLD }
    undoBtn = TextView(this).apply {
        textSize = 14f; setTextColor(p.inverseAccent); typeface = android.graphics.Typeface.DEFAULT_BOLD
        setPadding(dp(16), dp(10), dp(4), dp(10))
        setOnClickListener { undoAction?.invoke(); undoAction = null; h.removeCallbacks(hideUndo); hideUndo.run() }
    }
    undoBar = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(6), dp(12), dp(6))
        background = GradientDrawable().apply { cornerRadius = dpf(8f); setColor(p.inverse) }
        elevation = dpf(8f)
        visibility = View.GONE
        addView(undoText, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        addView(undoBtn)
    }
    return undoBar
}

/** Pranešimas apačioje virš mini grotuvo; su [action] – mygtukas (pvz. „ATŠAUKTI“). Toast mygtukų neturi. */
internal fun MainActivity.showUndo(text: String, label: String?, ms: Long = 5000, action: (() -> Unit)? = null) {
    undoText.text = text
    undoBtn.text = label ?: ""
    undoBtn.visibility = if (label != null) View.VISIBLE else View.GONE
    undoAction = action
    h.removeCallbacks(hideUndo)
    undoBar.animate().cancel()
    undoBar.alpha = 1f
    undoBar.visibility = View.VISIBLE
    h.postDelayed(hideUndo, ms)
}

internal fun MainActivity.stationMenu(ws: Station, plId: String? = null) {
    val (d, col) = sheet()
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(8), dp(16), dp(12)) }
    head.addView(cover(52).also { Covers.into(it, ws) })
    val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
    ht.addView(text(16f, bold = true).apply { text = ws.name })
    ht.addView(text(13f, p.textDim).apply { text = ws.info() })
    head.addView(ht, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    col.addView(head)
    sheetLine(col)

    fun open(pl: StationList) { if (playerOpen) showPlayer(false); hideKeyboard(); push(Screen.List(pl)) }

    val fav = Library.isFavorite(ws.uuid)
    sheetItem(d, col, ui.icon(if (fav) R.drawable.ic_star_filled else R.drawable.ic_star, if (fav) p.accentText else p.text), null,
        if (fav) Lang.t("Pašalinti iš mėgstamų", "Remove from favourites") else Lang.t("Pridėti į mėgstamas", "Add to favourites")) { Library.toggleFavorite(ws); refresh() }
    sheetItem(d, col, ui.icon(R.drawable.ic_list_plus, p.text), null, Lang.t("Pridėti į grojaraštį", "Add to playlist")) { addToPlaylist(ws) }
    sheetItem(d, col, ui.icon(R.drawable.ic_share_2, p.text), null, Lang.t("Dalintis", "Share")) { shareStation(ws) }
    sheetItem(d, col, ui.icon(R.drawable.ic_history, p.text), null, Lang.t("Neseniai grojo", "Song history")) { songsDialog(ws) }
    plId?.let { Playlists.get(it) }?.let { up ->
        sheetItem(d, col, ui.icon(R.drawable.ic_x, p.text), null, Lang.t("Pašalinti iš „${up.name}“", "Remove from “${up.name}”")) {
            Playlists.remove(up.id, ws.uuid); refresh()
        }
    }
    if (ws.country.length == 2 && ws.country != Countries.NO_COUNTRY)
        sheetItem(d, col, null, Countries.flag(ws.country), Lang.t("Šalis: ${Countries.name(ws.country)}", "Country: ${Countries.name(ws.country)}")) { open(countryPL(ws.country)) }
    Tags.distinct(ws.tags).take(6).forEach { tg ->
        sheetItem(d, col, ui.icon(R.drawable.ic_tag, p.text), null, Lang.t("Žanras: $tg", "Genre: $tg")) { open(tagPL(tg)) }
    }
    showSheet(d, col)
}

/** ⋮ → „Pridėti į grojaraštį“: naujas arba esamas; esamas su ✓ – paspaudus išimama. */
internal fun MainActivity.addToPlaylist(ws: Station) {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = Lang.t("Pridėti į grojaraštį", "Add to playlist"); setPadding(dp(20), dp(8), dp(20), dp(12)) })
    sheetLine(col)
    sheetItem(d, col, ui.icon(R.drawable.ic_plus, p.accentText), null, Lang.t("Naujas grojaraštis", "New playlist")) {
        askName(Lang.t("Naujas grojaraštis", "New playlist"), "", Lang.t("Sukurti", "Create")) { name ->
            val up = Playlists.create(name)
            Playlists.add(up.id, ws)
            toast(Lang.t("Pridėta į „${up.name}“", "Added to “${up.name}”"))
            refresh()
        }
    }
    Playlists.all.forEach { up ->
        val has = up.has(ws.uuid)
        sheetItem(d, col, ui.icon(if (has) R.drawable.ic_check else R.drawable.ic_list_music, if (has) p.accentText else p.text), null,
            "${up.name}  ·  ${up.stations.size}") {
            if (has) { Playlists.remove(up.id, ws.uuid); toast(Lang.t("Išimta iš „${up.name}“", "Removed from “${up.name}”")) }
            else { Playlists.add(up.id, ws); toast(Lang.t("Pridėta į „${up.name}“", "Added to “${up.name}”")) }
            refresh()
        }
    }
    showSheet(d, col)
}

/** ⋮ grojaraščio antraštėje: pervadinti, ištrinti. */
internal fun MainActivity.playlistMenu(id: String) {
    val up = Playlists.get(id) ?: return
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = up.name; setPadding(dp(20), dp(8), dp(20), dp(12)) })
    sheetLine(col)
    sheetItem(d, col, ui.icon(R.drawable.ic_pencil, p.text), null, Lang.t("Pervadinti", "Rename")) {
        askName(Lang.t("Pervadinti grojaraštį", "Rename playlist"), up.name, Lang.t("Išsaugoti", "Save")) { name ->
            Playlists.rename(id, name)
            if (stack.isNotEmpty()) { stack[stack.lastIndex] = Screen.List(userPL(id)); show(stack.last()) }
        }
    }
    if (Account.available) sheetItem(d, col, ui.icon(if (up.public) R.drawable.ic_eye_off else R.drawable.ic_globe, p.text), null,
        if (up.public) Lang.t("Padaryti privatų", "Make private") else Lang.t("Padaryti viešą", "Make public")) { togglePublic(id) }
    if (up.public) Account.publicId(id)?.let { pid ->
        sheetItem(d, col, ui.icon(R.drawable.ic_share_2, p.text), null, Lang.t("Dalintis", "Share")) { sharePlaylist(pid, up.name) }
    }
    sheetItem(d, col, ui.icon(R.drawable.ic_trash_2, p.text), null, Lang.t("Ištrinti grojaraštį", "Delete playlist")) {
        confirm(Lang.t("Ištrinti „${up.name}“?", "Delete “${up.name}”?"), Lang.t("Stotys liks kataloge ir mėgstamose – dings tik šis grojaraštis.", "Stations stay in the catalogue and your favourites – only this playlist goes."), Lang.t("Ištrinti", "Delete")) {
            Playlists.delete(id)
            toast(Lang.t("Grojaraštis ištrintas", "Playlist deleted"))
            if (stack.size > 1) { stack.removeAt(stack.lastIndex); show(stack.last()) }
        }
    }
    showSheet(d, col)
}
