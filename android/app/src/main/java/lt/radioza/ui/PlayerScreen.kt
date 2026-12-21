package lt.radioza.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.R
import lt.radioza.RadioLog
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Station
import lt.radioza.library.Library
import lt.radioza.player.Live
import lt.radioza.player.Player

// Mini ir visas grotuvas, dainų istorija, dainos kopijavimas.

internal fun MainActivity.buildMini(): View {
    mini = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(4), 0)
        round(8f)
    }
    miniCover = cover(44)
    mini.addView(miniCover)
    val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), 0, dp(4), 0) }
    // Mini grotuvas – viršelio spalvos juosta abiejose temose, tekstas ir ▶ visada šviesūs.
    miniName = text(14f, p.onMood, bold = true)
    miniSub = text(12f, p.onMoodDim)
    texts.addView(miniName); texts.addView(miniSub)
    mini.addView(texts, LinearLayout.LayoutParams(0, MATCH_PARENT, 1f))
    miniPlay = iconBtn(R.drawable.ic_play_filled, 26, p.onMood) { playPause() }.apply { tag = p.onMood }
    mini.addView(miniPlay)
    swipeable(texts) { showPlayer(true) }
    miniCover.setOnClickListener { showPlayer(true) }
    return mini
}

internal fun MainActivity.buildPlayer(): View {
    player = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(20))
        visibility = View.GONE
        isClickable = true // kad paspaudimai nekristų į sąrašą po juo
    }
    val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    top.addView(iconBtn(R.drawable.ic_chevron_down, 28) { showPlayer(false) })
    val from = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
    from.addView(text(11f, p.textDim, true).apply { text = Lang.t("GROJA IŠ", "PLAYING FROM"); gravity = Gravity.CENTER; letterSpacing = 0.12f },
        LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    plFrom = text(14f, bold = true).apply { gravity = Gravity.CENTER }
    from.addView(plFrom, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    top.addView(from, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    top.addView(iconBtn(R.drawable.ic_list_music, 24) { openQueue() })
    player.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    player.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
    plCover = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; round(8f); elevation = dpf(16f) }
    val dm = resources.displayMetrics
    val side = minOf(dm.widthPixels - dp(48), (dm.heightPixels * 0.42f).toInt())
    player.addView(plCover, LinearLayout.LayoutParams(side, side).apply { gravity = Gravity.CENTER_HORIZONTAL })
    swipeable(plCover, null)

    // Kokybė automatinė (Player + Quality, nuo 0.19) – rankinio srauto pasirinkimo („pills“) nebėra.
    player.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))

    val titleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    plName = text(24f, bold = true).apply { ellipsize = TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true }
    plInfo = text(15f, p.textSoft)
    plSong = text(16f, p.accentText, true).apply {
        ellipsize = TextUtils.TruncateAt.MARQUEE; marqueeRepeatLimit = -1; isSelected = true; isSingleLine = true
        visibility = View.GONE
        setOnClickListener { copySong() }
    }
    tcol.addView(plName); tcol.addView(plSong); tcol.addView(plInfo)
    titleRow.addView(tcol, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    plStar = iconBtn(R.drawable.ic_star, 28) { Player.station?.let { Library.toggleFavorite(it) }; refresh() }
    titleRow.addView(plStar)
    titleRow.addView(iconBtn(R.drawable.ic_ellipsis_vertical, 26) { Player.station?.let { stationMenu(it) } })
    player.addView(titleRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    // Būsena (be laiko juostos ir „gyvai“ – radijas visada groja tiesiogiai).
    val live = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(14), 0, 0) }
    plStatus = text(13f, p.textDim)
    live.addView(plStatus, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    player.addView(live, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    plMsg = text(13f, p.accentText).apply { isSingleLine = false; maxLines = 2; setPadding(0, dp(6), 0, 0) }
    player.addView(plMsg, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(12), 0, dp(4)) }
    plShuffle = iconBtn(R.drawable.ic_shuffle, 26) { Player.setShuffle(!Player.shuffle); refresh() }
    controls.addView(plShuffle)
    controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    controls.addView(iconBtn(R.drawable.ic_skip_back, 34) { Player.next(-1); refresh() })
    controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    plPlay = playCircle(72, p.text, p.onText) { playPause() }
    controls.addView(plPlay)
    controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    controls.addView(iconBtn(R.drawable.ic_skip_forward, 34) { Player.next(+1); refresh() })
    controls.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
    controls.addView(iconBtn(R.drawable.ic_dices, 26) { playRandomWorld() })
    player.addView(controls, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    // Garso ± telefone nėra – garsumą reguliuoja telefono mygtukai.
    return player
}

/**
 * Paspaudus dainos pavadinimą grotuve – nukopijuojamas (įklijuoti į YouTube, Spotify…),
 * trumpam rodoma „✓ Nukopijuota“ su animacija.
 */
internal fun MainActivity.copySong() {
    val song = Live.title.ifEmpty { Live.lastSong()?.title ?: "" }.ifEmpty { return }
    if (!copyText(song)) return
    plSong.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    songCopiedUntil = SystemClock.uptimeMillis() + 1600
    plSong.text = Lang.t("✓ Nukopijuota", "✓ Copied")
    plSong.setTextColor(p.accentText)
    plSong.pivotX = 0f
    plSong.pivotY = plSong.height / 2f
    plSong.animate().cancel()
    plSong.scaleX = 0.7f; plSong.scaleY = 0.7f; plSong.alpha = 0f
    plSong.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(320).setInterpolator(OvershootInterpolator(2.5f)).start()
    plSong.postDelayed({ if (SystemClock.uptimeMillis() >= songCopiedUntil) refresh() }, 1650)
}

/** Į iškarpinę; false – nepavyko (pranešta). */
internal fun MainActivity.copyText(text: String): Boolean {
    val cm = getSystemService(ClipboardManager::class.java) ?: return false
    return try {
        cm.setPrimaryClip(ClipData.newPlainText(Lang.t("Daina", "Song"), text)); true
    } catch (t: Throwable) {
        RadioLog.e("UI", "kopijavimas", t); toast(Lang.t("Nepavyko nukopijuoti", "Couldn't copy")); false
    }
}

/** „ką tik“, „prieš 3 min.“, „prieš 2 val.“, senesnės – data. */
internal fun MainActivity.ago(t: Long): String {
    val m = (System.currentTimeMillis() - t) / 60_000
    return when {
        m < 1 -> Lang.t("ką tik", "just now")
        m < 60 -> Lang.t("prieš $m min.", "$m min ago")
        m < 24 * 60 -> Lang.t("prieš ${m / 60} val.", "${m / 60} h ago")
        else -> java.text.SimpleDateFormat(Lang.t("MM-dd", "MMM d"), Lang.locale()).format(java.util.Date(t))
    }
}

/**
 * ⋮ → „Neseniai grojo“: stoties dainų istorija iš serverio (Live.songs). Paspaudus dainą – nukopijuojama
 * (įklijuoti į YouTube, Spotify…).
 */
internal fun MainActivity.songsDialog(ws: Station) {
    val (d, col) = sheet()
    col.addView(text(18f, bold = true).apply { text = Lang.t("Neseniai grojo", "Song history"); setPadding(dp(20), dp(8), dp(20), 0) })
    col.addView(text(13f, p.textDim).apply { text = ws.name; isSingleLine = true; ellipsize = TextUtils.TruncateAt.END; setPadding(dp(20), dp(2), dp(20), dp(12)) })
    sheetLine(col)
    val status = text(14f, p.textDim).apply { text = Lang.t("Kraunama…", "Loading…"); setPadding(dp(20), dp(16), dp(20), dp(16)) }
    col.addView(status)
    val clock = java.text.SimpleDateFormat("HH:mm", Lang.locale())
    thread(name = "songs", isDaemon = true) {
        val l = Live.songs(ws.uuid)
        runOnUiThread {
            if (!d.isShowing) return@runOnUiThread
            when {
                l == null -> status.text = Lang.t("Nepavyko gauti – nėra ryšio su serveriu.", "Couldn't load – no connection to the server.")
                l.isEmpty() -> status.text = Lang.t("Šios stoties dainų dar nežinome – istorija kaupiama, kai stotį kas nors klauso per RadioZA.", "We don't know this station's songs yet – the history builds up when someone listens to it on RadioZA.")
                else -> {
                    col.removeView(status)
                    val now = if (Player.station?.uuid == ws.uuid) Live.title else ""
                    l.forEachIndexed { i, sg ->
                        val cur = i == 0 && sg.title == now
                        val row = LinearLayout(this).apply {
                            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                            setPadding(dp(20), dp(11), dp(20), dp(11))
                            background = tileBg(p.sheet, 0f); isClickable = true
                        }
                        row.addView(text(13f, if (cur) p.accentText else p.textDim).apply { text = if (cur) Lang.t("dabar", "now") else clock.format(java.util.Date(sg.t)) },
                            LinearLayout.LayoutParams(dp(52), WRAP_CONTENT))
                        val tv = text(15f, if (cur) p.accentText else p.text, cur).apply { text = sg.title; isSingleLine = false; maxLines = 2 }
                        row.addView(tv, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
                        if (!cur) row.addView(text(12f, p.textDim).apply { text = ago(sg.t); setPadding(dp(8), 0, 0, 0) })
                        row.setOnClickListener {
                            if (copyText(sg.title)) {
                                row.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                                tv.text = Lang.t("✓ Nukopijuota", "✓ Copied")
                                tv.postDelayed({ tv.text = sg.title }, 1400)
                            }
                        }
                        col.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
                    }
                }
            }
        }
    }
    showSheet(d, col)
}

/** ☰ grotuve – dabartinė eilė kaip grojaraštis. */
internal fun MainActivity.openQueue() {
    val name = Player.queueName.ifEmpty { Lang.t("Eilė", "Queue") }
    val q = Player.queue
    showPlayer(false)
    push(Screen.List(StationList("queue:$name", name, "≡", name) { q }))
}

internal fun MainActivity.showPlayer(open: Boolean) {
    if (open == playerOpen) return
    if (open && Player.station == null) return
    playerOpen = open
    val hgt = (player.parent as View).height.toFloat()
    if (open) {
        refresh()
        player.visibility = View.VISIBLE
        player.translationY = hgt
        player.animate().translationY(0f).setDuration(260).start()
    } else {
        player.animate().translationY(hgt).setDuration(220).withEndAction { player.visibility = View.GONE }.start()
    }
}

internal fun MainActivity.refresh() {
    val e = Player
    val ws = e.station
    if (e.playing) askNotifications()
    val status = when {
        !Network.up -> Lang.t("Nėra interneto", "No internet")
        !e.playing -> Lang.t("Sustabdyta", "Stopped")
        e.audible -> Lang.t("Groja", "Playing")
        else -> Lang.t("Jungiamasi…", "Connecting…")
    }

    mini.visibility = if (ws == null) View.GONE else View.VISIBLE
    if (ws != null) {
        miniName.text = ws.name
        val song = Live.title // sustabdžius lieka paskutinė daina
        // stotis dabartinės dar nepasakė – paskutinė žinoma iš istorijos („prieš 3 min.: …“), blankiau
        val last = Live.lastSong()
        val songLine = when {
            song.isNotEmpty() -> "♪ $song"
            last != null -> "♪ ${ago(last.t)}: ${last.title}"
            else -> ""
        }
        miniSub.text = songLine.ifEmpty { "$status · ${Countries.flag(ws.country)} ${Countries.name(ws.country)}" }
        setPlayIcon(miniPlay, e.playing)

        if (shownUuid != ws.uuid) {
            shownUuid = ws.uuid
            Covers.into(plCover, ws, dpf(8f))
            Covers.into(miniCover, ws)
            applyMood(ws, Covers.cached(ws.uuid))
            Covers.load(ws) { b -> if (shownUuid == ws.uuid && b != null) applyMood(ws, b) }
        }
        plFrom.text = e.queueName.ifEmpty { "RadioZA" }
        plName.text = ws.name
        if (SystemClock.uptimeMillis() >= songCopiedUntil && plSong.text.toString() != songLine) {
            plSong.text = songLine
            plSong.setTextColor(if (song.isEmpty()) p.textMuted else p.accentText)
        }
        plSong.visibility = if (songLine.isEmpty()) View.GONE else View.VISIBLE
        // Kodekas ir bitrate – tikrai grojančio srauto (Player stotį perjungia į grojantį srautą).
        plInfo.text = ws.info()
        val fav = Library.isFavorite(ws.uuid)
        plStar.setImageDrawable(ui.icon(if (fav) R.drawable.ic_star_filled else R.drawable.ic_star, if (fav) p.accentText else p.text))
        val pos = e.queue.indexOfFirst { it.uuid == ws.uuid }
        plStatus.text = listOfNotNull(status, Lang.t("prastesnė kokybė", "lower quality").takeIf { e.lowered && e.audible },
            Lang.t("${pos + 1} iš ${e.queue.size}", "${pos + 1} of ${e.queue.size}").takeIf { pos >= 0 }).joinToString(" · ")
        plMsg.text = e.message
        plMsg.visibility = if (e.message.isEmpty()) View.GONE else View.VISIBLE
        plShuffle.setImageDrawable(ui.icon(R.drawable.ic_shuffle, if (e.shuffle) p.accentText else p.text))
        setPlayIcon(plPlay, e.playing)
    } else if (playerOpen) showPlayer(false)

    val upd = Catalog.updating
    if (storeWasUpdating && !upd) allCache = null
    storeWasUpdating = upd
    screenRefresh()
}

/** Grotuvo ir mini grotuvo fonas – iš viršelio spalvos (kaip muzikos programose). */
internal fun MainActivity.applyMood(ws: Station, b: Bitmap?) {
    val m = Covers.mood(b, ws.name)
    player.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(p.mood(m), p.background, p.background))
    mini.background = GradientDrawable().apply { cornerRadius = dpf(8f); setColor(m) }
}
