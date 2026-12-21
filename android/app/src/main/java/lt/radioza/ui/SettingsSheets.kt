package lt.radioza.ui

import android.app.Dialog
import android.content.Intent
import android.widget.LinearLayout
import kotlin.concurrent.thread
import lt.radioza.Changes
import lt.radioza.Lang
import lt.radioza.R
import lt.radioza.RadioLog
import lt.radioza.Theme
import lt.radioza.auto.Auto
import lt.radioza.library.Account
import lt.radioza.player.Relay

// Nustatymai: serveris, tema, kalba, parama.

/** Parama – Buy Me a Coffee puslapis. */
private const val SUPPORT_URL = "https://buymeacoffee.com/edname"

/** Buy Me a Coffee puslapis naršyklėje. */
internal fun MainActivity.openSupport() {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(SUPPORT_URL))) }
        .onFailure { toast(Lang.t("Atidaryk buymeacoffee.com/edname naršyklėje", "Open buymeacoffee.com/edname in your browser")) }
}

/** Be serverio paskyrų nėra: žmogaus mygtukas – nustatymai (kalba, tema, serveris, parama). */
internal fun MainActivity.settingsSheet() {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = Lang.t("Nustatymai", "Settings"); setPadding(dp(20), dp(8), dp(20), dp(12)) })
    sheetLine(col)
    settingsRows(d, col)
    sheetItem(d, col, ui.icon(R.drawable.ic_coffee, p.text), null, Lang.t("Paremti RadioZA (Buy Me a Coffee)", "Support RadioZA (Buy Me a Coffee)")) { openSupport() }
    showSheet(d, col)
}

/** „Kalba / Language: …“ ir „Tema: …“ – paskyros lape ir nustatymuose. */
internal fun MainActivity.settingsRows(d: Dialog, col: LinearLayout) {
    sheetItem(d, col, ui.icon(R.drawable.ic_globe, p.text), null, "Kalba / Language: ${langName()}") { langSheet() }
    sheetItem(d, col, null, "🌓", Lang.t("Tema: ", "Theme: ") + themeName()) { themeSheet() }
    sheetItem(d, col, null, "🖥", Lang.t("Serveris: ", "Server: ") + serverName()) { serverSheet() }
}

internal fun MainActivity.serverName() = if (Relay.enabled) Relay.host() else Lang.t("be serverio", "none")

/** [before] – prieš ekrano kūrimą iš naujo (uždaryti prisijungimo langą). */
internal fun MainActivity.serverSheet(before: () -> Unit = {}) {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = Lang.t("Serveris", "Server"); setPadding(dp(20), dp(8), dp(20), dp(4)) })
    col.addView(text(13f, p.textDim).apply {
        text = Lang.t("Per serverį stotys groja be trūkių, ten saugoma paskyra, rodomos dainos. Be jo stotys groja tiesiai.",
            "The server keeps playback smooth, stores your account and shows songs. Without it stations play directly.")
        setPadding(dp(20), 0, dp(20), dp(12))
    })
    sheetLine(col)
    fun row(label: String, on: Boolean, click: () -> Unit) =
        sheetItem(d, col, if (on) ui.icon(R.drawable.ic_check, p.accentText) else null, if (on) null else "", label, click)
    val own = Relay.enabled && Relay.base != Relay.DEFAULT
    row(Relay.host(Relay.DEFAULT) + Lang.t(" (numatytas)", " (default)"), Relay.base == Relay.DEFAULT) { pickServer(Relay.DEFAULT, before) }
    row(if (own) Relay.host() else Lang.t("Savas serveris…", "Your own server…"), own) { askServer(before) }
    row(Lang.t("Be serverio", "No server"), !Relay.enabled) { pickServer("", before) }
    showSheet(d, col)
}

internal fun MainActivity.askServer(before: () -> Unit, initial: String = Relay.base.takeIf { it != Relay.DEFAULT }.orEmpty()) {
    askName(Lang.t("Savas serveris", "Your own server"), initial, Lang.t("Prisijungti", "Connect"),
        Lang.t("RadioZA serverio adresas. Internete reikia https; vietiniame tinkle tinka ir be jo.",
            "Address of a RadioZA server. https is required, except on your local network."),
        hint = "radijas.example.com", max = 200, url = true) { v ->
        val b = Relay.normalize(v)
        if (b == null) { toast(Lang.t("Netinkamas adresas", "Invalid address")); askServer(before, v) } else pickServer(b, before)
    }
}

internal fun MainActivity.pickServer(b: String, before: () -> Unit) {
    if (b == Relay.base) return
    fun change() {
        Account.changeServer(b) {
            toast(if (b.isEmpty()) Lang.t("Stotys groja tiesiai, be serverio", "Stations now play directly") else Lang.t("Serveris: ", "Server: ") + Relay.host())
            if (!isDestroyed) { before(); recreate() }
        }
    }
    fun ask() {
        if (!Account.signedIn) change()
        else confirm(Lang.t("Keisti serverį?", "Change server?"),
            Lang.t("Atsijungsi nuo paskyros ${Relay.host()}. Mėgstamos ir grojaraščiai lieka telefone ir, prisijungus naujame serveryje, persikels į jį. Sekami grojaraščiai nepersikels, o tavo vieši taps privatūs.",
                "You'll be signed out of ${Relay.host()}. Favourites and playlists stay on this phone and move to the new server when you sign in there. Followed playlists won't move, and your public ones become private."),
            Lang.t("Keisti", "Change")) { change() }
    }
    if (b.isEmpty()) { ask(); return }
    toast(Lang.t("Tikrinama…", "Checking…"))
    thread(name = "server-check", isDaemon = true) {
        val err = Relay.check(b)
        h.post {
            if (isDestroyed) return@post
            if (err != null) { toast(err); if (b != Relay.DEFAULT) askServer(before, Relay.host(b).let { if (b.startsWith("http://")) b else it }) } else ask()
        }
    }
}

internal fun MainActivity.themeName(v: String = Theme.choice()) = when (v) {
    "light" -> Lang.t("Šviesi", "Light")
    "dark" -> Lang.t("Tamsi", "Dark")
    else -> Lang.t("Automatiškai", "Automatic")
}

/** [beforeRecreate] – prieš ekrano kūrimą iš naujo (uždaryti dialogą); [picked] – pasirinkta be kūrimo iš naujo. */
internal fun MainActivity.themeSheet(beforeRecreate: () -> Unit = {}, picked: () -> Unit = {}) {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = Lang.t("Tema", "Theme"); setPadding(dp(20), dp(8), dp(20), dp(12)) })
    sheetLine(col)
    listOf("" to Lang.t("Automatiškai (kaip telefone)", "Automatic (system)"), "light" to Lang.t("Šviesi", "Light"), "dark" to Lang.t("Tamsi", "Dark"))
        .forEach { (v, label) ->
            val on = Theme.choice() == v
            sheetItem(d, col, if (on) ui.icon(R.drawable.ic_check, p.accentText) else null, if (on) null else "", label) {
                if (!on) setThemeMode(v, beforeRecreate, picked)
            }
        }
    showSheet(d, col)
}

/** Nauja tema: jei tikrai pasikeitė (pvz. „Automatiškai“ → ta pati) – ekranas kuriamas iš naujo. */
internal fun MainActivity.setThemeMode(v: String, beforeRecreate: () -> Unit, picked: () -> Unit) {
    Theme.set(this, v)
    val dark = Theme.dark(resources.configuration)
    RadioLog.i("UI", "tema: ${v.ifEmpty { "pagal sistemą" }} → ${if (dark) "tamsi" else "šviesi"}")
    if (dark != Palette.dark) { beforeRecreate(); recreate() } else picked()
}

internal fun MainActivity.langName(v: String = Lang.choice()) = when (v) {
    "lt" -> "Lietuvių"
    "en" -> "English"
    else -> Lang.t("Automatiškai", "Automatic")
}

/** Kalba – visada dviem kalbomis („Kalba / Language“), kad rastų ir neskaitantis dabartine. */
@android.annotation.SuppressLint("SetTextI18n") // dvikalbis pavadinimas – sąmoningai be Lang.t
internal fun MainActivity.langSheet(beforeChange: () -> Unit = {}) {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = "Kalba / Language"; setPadding(dp(20), dp(8), dp(20), dp(12)) })
    sheetLine(col)
    listOf("" to Lang.t("Automatiškai (sistemos kalba)", "Automatic (system language)"), "lt" to "Lietuvių", "en" to "English")
        .forEach { (v, label) ->
            val on = Lang.choice() == v
            sheetItem(d, col, if (on) ui.icon(R.drawable.ic_check, p.accentText) else null, if (on) null else "", label) {
                if (!on) { beforeChange(); setLang(v) }
            }
        }
    showSheet(d, col)
}

/** Nauja kalba: ekranas kuriamas iš naujo; Android Auto medis ir grotuvo pranešimas – per [Changes]. */
internal fun MainActivity.setLang(v: String) {
    val was = Lang.code
    Lang.set(this, v)
    RadioLog.i("UI", "kalba: ${v.ifEmpty { "pagal sistemą" }} → ${Lang.code}")
    Changes.emit()
    if (Lang.code != was) recreate()
}

internal fun MainActivity.openUrl(path: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Relay.web + path))) }
        .onFailure { toast(Lang.t("Atidaryk ${Relay.host()}$path naršyklėje", "Open ${Relay.host()}$path in your browser")) }
}
