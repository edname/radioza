package lt.radioza.auto

import lt.radioza.Lang
import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser.MediaItem
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import lt.radioza.R
import lt.radioza.RadioLog
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.Country
import lt.radioza.catalog.RadioBrowser
import lt.radioza.catalog.Station
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.library.Public
import lt.radioza.player.Health
import lt.radioza.player.Live
import lt.radioza.player.Player
import java.util.concurrent.Executors

/**
 * Android Auto.
 *
 * Standartinė „media“ programa: [AutoService] (MediaBrowserService) duoda stočių medį, grojama per tą pačią
 * [Session] MediaSession (vairo mygtukai, pranešimas, užrakinimo ekranas). Medis:
 *  - Mėgstamos · Neseniai · Grojaraščiai (savi ir sekami vieši) · Naršyti (Populiariausios, Lietuva, Šalys, Žanrai);
 *  - paieška balsu („Play … on RadioZA“). Paieškos laukelio ekrane nėra: jį Android Auto kviečia tik per
 *    androidx.media (MediaBrowserServiceCompat) protokolą, o programa išorinių bibliotekų nenaudoja.
 * Media ID: „kontekstas|uuid“ – kontekstas (fav, recent, pl:<id>, pub:<viešas id>, cc:<šalis>, tag:<žanras>, top, q:<užklausa>)
 * tampa grojimo eile (⏮ ⏭), kaip ir telefono ekrane.
 */
object Auto {
    const val ROOT = "root"
    private const val FAV = "fav"
    private const val RECENT = "recent"
    private const val MINE = "mine"
    private const val BROWSE = "browse"
    private const val TOP = "top"
    private const val COUNTRIES = "countries"
    private const val TAGS = "tags"
    private const val HOME = "LT"
    private const val MAX_ITEMS = 200

    // Android Auto turinio stiliaus raktai (androidx.media MediaConstants reikšmės – be bibliotekos).
    const val STYLE_SUPPORTED = "android.media.browse.CONTENT_STYLE_SUPPORTED"
    const val STYLE_BROWSABLE = "android.media.browse.CONTENT_STYLE_BROWSABLE_HINT"
    const val STYLE_PLAYABLE = "android.media.browse.CONTENT_STYLE_PLAYABLE_HINT"
    const val LIST = 1
    const val GRID = 2

    private val main = Handler(Looper.getMainLooper())
    val io = Executors.newFixedThreadPool(2) { r -> Thread(r, "auto").apply { isDaemon = true } }
    @SuppressLint("StaticFieldLeak") // programos kontekstas, ne veikla
    private lateinit var app: Context
    private val auth get() = "${app.packageName}.art"

    fun init(c: Context) { app = c.applicationContext }

    // ================================================================== medis

    fun children(parent: String): List<MediaItem> = when (parent) {
        ROOT -> listOf(
            folder(FAV, title(FAV), icon = res(R.drawable.ic_star), playable = GRID),
            folder(RECENT, Lang.t("Neseniai", "Recent"), icon = res(R.drawable.ic_history), playable = GRID),
            folder(MINE, Lang.t("Grojaraščiai", "Playlists"), icon = res(R.drawable.ic_list_music), browsable = GRID),
            folder(BROWSE, Lang.t("Naršyti", "Browse"), icon = res(R.drawable.ic_globe)),
        )
        MINE -> Playlists.all.map { p ->
            folder("pl:${p.id}", p.name, sub = stationsWord(p.stations.size), icon = art(p.name, "", null, p.id), playable = GRID)
        } + Public.followed().filter { !it.gone && it.stations.isNotEmpty() }.map { p ->
            // Sekami – iš kešo (Public): stotys parsiunčiamos po sinchronizacijos, mašinoje veikia ir be tinklo.
            folder("pub:${p.id}", p.name, sub = p.author.ifEmpty { stationsWord(p.stations.size) }, icon = art(p.name, "", null, p.id), playable = GRID)
        }
        BROWSE -> listOf(
            folder(TOP, title(TOP), sub = Lang.t("Pasaulyje", "Worldwide"), icon = art(title(TOP), "", "🔥", TOP), playable = LIST),
            folder("cc:$HOME", Countries.name(HOME), sub = countSub(HOME), icon = art(Countries.name(HOME), "", Countries.flag(HOME), HOME), playable = LIST),
            folder(COUNTRIES, Lang.t("Šalys", "Countries"), icon = art(Lang.t("Šalys", "Countries"), "", "🌍", COUNTRIES), browsable = LIST),
            folder(TAGS, Lang.t("Žanrai", "Genres"), icon = art(Lang.t("Žanrai", "Genres"), "", "#", TAGS), browsable = LIST),
        )
        COUNTRIES -> countries().map { c ->
            folder("cc:${c.code}", Countries.name(c.code), sub = stationsWord(c.count),
                icon = art(Countries.name(c.code), "", Countries.flag(c.code), c.code), playable = LIST)
        }
        TAGS -> (if (Catalog.ready) Catalog.tags() else emptyList()).take(80).map { (t, n) ->
            folder("tag:$t", t, sub = stationsWord(n), icon = art(t, "", "#", "tag:$t"), playable = LIST)
        }
        else -> stations(parent).take(MAX_ITEMS).map { station(parent, it) }
    }

    /** Konteksto stotys (fone): jos rodomos ir tampa eile. */
    private fun stations(ctx: String): List<Station> {
        return when {
            ctx == FAV -> Library.favorites
            ctx == RECENT -> Library.recent
            ctx == TOP -> Health.visible(if (Catalog.ready) Catalog.top() else RadioBrowser.top()) ?: emptyList()
            ctx == "q" -> Player.queue
            ctx.startsWith("pl:") -> Playlists.get(ctx.removePrefix("pl:"))?.stations ?: emptyList()
            ctx.startsWith("pub:") -> Public.cached(ctx.removePrefix("pub:"))?.stations ?: emptyList()
            ctx.startsWith("cc:") -> ctx.removePrefix("cc:").let { cc ->
                Health.visible(if (Catalog.ready) Catalog.country(cc) else RadioBrowser.byCountry(cc)) ?: emptyList()
            }
            ctx.startsWith("tag:") -> ctx.removePrefix("tag:").let { t ->
                Health.visible(if (Catalog.ready) Catalog.byTag(t) else RadioBrowser.byTag(t)) ?: emptyList()
            }
            ctx.startsWith("q:") -> searchStations(ctx.removePrefix("q:"))
            else -> emptyList()
        }
    }

    private fun title(ctx: String): String = when {
        ctx == FAV -> Lang.t("Mėgstamos", "Favourites")
        ctx == RECENT -> Lang.t("Neseniai klausytos", "Recently played")
        ctx == TOP -> Lang.t("Populiariausios", "Most popular")
        ctx == "q" -> Player.queueName
        ctx.startsWith("pl:") -> Playlists.get(ctx.removePrefix("pl:"))?.name ?: Lang.t("Grojaraštis", "Playlist")
        ctx.startsWith("pub:") -> Public.cached(ctx.removePrefix("pub:"))?.name ?: Lang.t("Grojaraštis", "Playlist")
        ctx.startsWith("cc:") -> Countries.name(ctx.removePrefix("cc:"))
        ctx.startsWith("tag:") -> "#" + ctx.removePrefix("tag:")
        ctx.startsWith("q:") -> Lang.t("Paieška: ", "Search: ") + ctx.removePrefix("q:")
        else -> ""
    }

    private fun countries(): List<Country> =
        if (Catalog.ready) Catalog.countries else RadioBrowser.countries() ?: emptyList()

    private fun countSub(cc: String) = countries().firstOrNull { it.code == cc }?.let { stationsWord(it.count) }

    private fun searchStations(q: String): List<Station> {
        val f = Catalog.fold(q.trim())
        if (f.isEmpty()) return emptyList()
        val fav = (Library.favorites + Playlists.all.flatMap { it.stations }).filter { f in Catalog.fold(it.name) }
        val found = Health.visible(if (Catalog.ready) Catalog.search(q, 100) else RadioBrowser.search(q, 100)) ?: emptyList()
        return (fav + found).distinctBy { it.uuid }
    }

    // ================================================================== grojimas

    fun playFromMediaId(id: String) {
        val cut = id.lastIndexOf('|')
        if (cut < 0) { playContext(id); return }
        val ctx = id.substring(0, cut)
        val uuid = id.substring(cut + 1)
        io.execute {
            val l = try { stations(ctx) } catch (t: Throwable) { RadioLog.e("AUTO", "sąrašas $ctx", t); emptyList() }
            val ws = l.firstOrNull { it.uuid == uuid } ?: return@execute RadioLog.i("AUTO", "nerasta $id")
            val name = title(ctx)
            main.post { Player.playFrom(ws, l, name) }
        }
    }

    /** Grojaraščio / šalies / žanro paleidimas (be konkrečios stoties): pirma (ar atsitiktinė, kai 🔀) stotis. */
    private fun playContext(ctx: String) = io.execute {
        val l = try { stations(ctx) } catch (t: Throwable) { emptyList() }
        if (l.isEmpty()) return@execute RadioLog.i("AUTO", "tuščias $ctx")
        val name = title(ctx)
        main.post { if (Player.shuffle) Player.playRandom(l, name) else Player.playFrom(l[0], l, name) }
    }

    /**
     * Balsu („Play jazz on RadioZA“) ar Android Auto paieška: mėgstama → savas grojaraštis →
     * tiksliai toks stoties pavadinimas → šalis → žanras → bet kuri rasta stotis.
     */
    fun playFromSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) { main.post { playDefault() }; return }
        io.execute {
            val f = Catalog.fold(q)
            fun go(ctx: String, l: List<Station>, ws: Station = l[0]) {
                RadioLog.i("AUTO", "„$q“ → ${title(ctx)}: ${ws.name}")
                main.post { Player.playFrom(ws, l, title(ctx)) }
            }
            Library.favorites.firstOrNull { f in Catalog.fold(it.name) }?.let { return@execute go(FAV, Library.favorites, it) }
            Playlists.all.firstOrNull { Catalog.fold(it.name) == f || (f.length >= 3 && f in Catalog.fold(it.name)) }
                ?.takeIf { it.stations.isNotEmpty() }?.let { return@execute go("pl:${it.id}", it.stations) }
            val found = try { searchStations(q) } catch (t: Throwable) { emptyList() }
            found.firstOrNull { Catalog.fold(it.name) == f }?.let { return@execute go("q:$q", found, it) }
            val cs = if (Catalog.ready) Countries.match(Catalog.countries, q, 1) else emptyList()
            cs.firstOrNull()?.let { c -> stations("cc:${c.code}").takeIf { it.isNotEmpty() }?.let { return@execute go("cc:${c.code}", it) } }
            val tags = if (Catalog.ready) Catalog.searchTags(q, 1) else emptyList()
            tags.firstOrNull()?.let { (t, _) -> stations("tag:$t").takeIf { it.isNotEmpty() }?.let { return@execute go("tag:$t", it) } }
            if (found.isNotEmpty()) return@execute go("q:$q", found)
            RadioLog.i("AUTO", "„$q“ – nieko nerasta")
        }
    }

    fun playDefault() {
        when {
            Player.station != null -> Player.play()
            Library.recent.isNotEmpty() -> Player.playFrom(Library.recent[0], Library.recent, title(RECENT))
            Library.favorites.isNotEmpty() -> Player.playFrom(Library.favorites[0], Library.favorites, title(FAV))
            else -> playContext(TOP)
        }
    }

    // ================================================================== grotuvo ekranas (kviečia Session)

    private const val ACT_FAV = "fav"
    private const val ACT_SHUFFLE = "shuffle"

    fun customActions(ws: Station?): List<PlaybackState.CustomAction> {
        if (ws == null) return emptyList()
        val fav = Library.isFavorite(ws.uuid)
        return listOf(
            PlaybackState.CustomAction.Builder(ACT_FAV, if (fav) Lang.t("Pašalinti iš mėgstamų", "Remove from favourites") else Lang.t("Į mėgstamas", "Add to favourites"),
                if (fav) R.drawable.ic_star_filled else R.drawable.ic_star).build(),
            PlaybackState.CustomAction.Builder(ACT_SHUFFLE, if (Player.shuffle) Lang.t("Iš eilės", "Play in order") else Lang.t("Atsitiktine tvarka", "Shuffle"),
                if (Player.shuffle) R.drawable.ic_shuffle else R.drawable.ic_list_music).build(),
        )
    }

    fun customAction(action: String) {
        when (action) {
            ACT_FAV -> Player.station?.let { Library.toggleFavorite(it) }
            ACT_SHUFFLE -> Player.setShuffle(!Player.shuffle)
        }
    }

    fun decorate(b: MediaMetadata.Builder, ws: Station) {
        val sub = if (Player.connecting) Lang.t("Jungiamasi…", "Connecting…") else Live.title.ifEmpty { sub(ws) }
        val icon = stationArt(ws).toString()
        b.putString(MediaMetadata.METADATA_KEY_TITLE, ws.name)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, sub)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, ws.name)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, sub)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, Player.queueName)
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "q|${ws.uuid}")
            .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, icon)
            .putString(MediaMetadata.METADATA_KEY_ART_URI, icon)
            .putString(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI, icon)
    }

    fun describe(b: MediaDescription.Builder, ws: Station) {
        b.setSubtitle(sub(ws)).setIconUri(stationArt(ws))
    }

    // ================================================================== elementai

    private fun sub(ws: Station) = listOf(
        if (ws.country.isNotEmpty()) "${Countries.flag(ws.country)} ${Countries.name(ws.country)}" else "",
        listOf(ws.codec, if (ws.bitrate > 0) "${ws.bitrate} kbps" else "").filter { it.isNotEmpty() }.joinToString(" "),
    ).filter { it.isNotEmpty() }.joinToString(" · ")

    private fun station(ctx: String, ws: Station) = MediaItem(
        MediaDescription.Builder().setMediaId("$ctx|${ws.uuid}").setTitle(ws.name).setSubtitle(sub(ws))
            .setIconUri(stationArt(ws)).build(), MediaItem.FLAG_PLAYABLE)

    private fun folder(id: String, title: String, sub: String? = null, icon: Uri? = null, browsable: Int = 0, playable: Int = 0): MediaItem {
        val ex = Bundle().apply {
            if (browsable > 0) putInt(STYLE_BROWSABLE, browsable)
            if (playable > 0) putInt(STYLE_PLAYABLE, playable)
        }
        val d = MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(sub).setIconUri(icon).setExtras(ex).build()
        return MediaItem(d, MediaItem.FLAG_BROWSABLE)
    }

    private fun res(id: Int): Uri = Uri.parse("android.resource://${app.packageName}/${app.resources.getResourceTypeName(id)}/${app.resources.getResourceEntryName(id)}")

    private fun stationArt(ws: Station): Uri = Uri.Builder().scheme("content").authority(auth).appendPath("s").appendPath(ws.uuid)
        .appendQueryParameter("n", ws.name).appendQueryParameter("c", ws.country).appendQueryParameter("f", ws.favicon).build()

    private fun art(title: String, country: String, big: String?, seed: String): Uri = Uri.Builder().scheme("content").authority(auth)
        .appendPath("a").appendQueryParameter("t", title).appendQueryParameter("c", country)
        .apply { if (big != null) appendQueryParameter("b", big) }.appendQueryParameter("s", seed).build()

    fun stationsWord(n: Int): String = Lang.stations(n)

    /** Aplankai, kurių pavadinimai priklauso nuo kalbos – pasikeitus kalbai Android Auto juos perkrauna ([AutoService]). */
    val textFolders = listOf(ROOT, FAV, RECENT, MINE, BROWSE, TOP, COUNTRIES, TAGS, "cc:$HOME")
}
