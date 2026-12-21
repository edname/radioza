package lt.radioza.library

import android.content.Context
import android.content.SharedPreferences
import lt.radioza.Changes
import lt.radioza.RadioLog
import lt.radioza.catalog.Station

/** Mėgstamos ir neseniai klausytos stotys (SharedPreferences „radio“; raktai nekeisti – juose vartotojo duomenys). */
object Library {
    private const val FAVORITES = "favorites"
    private const val RECENT = "worldRecent"
    private const val RECENT_MAX = 30

    private lateinit var prefs: SharedPreferences

    var favorites: List<Station> = emptyList(); private set
    /** Naujausia pirma. */
    var recent: List<Station> = emptyList(); private set

    fun init(c: Context) {
        prefs = c.getSharedPreferences("radio", Context.MODE_PRIVATE)
        favorites = load(FAVORITES)
        recent = load(RECENT)
    }

    fun isFavorite(uuid: String) = favorites.any { it.uuid == uuid }

    fun toggleFavorite(st: Station) {
        favorites = if (isFavorite(st.uuid)) favorites.filter { it.uuid != st.uuid } else favorites + st
        save(FAVORITES, favorites)
        RadioLog.i("LIBRARY", "mėgstamos: ${favorites.size} (${st.name})")
        Account.favoriteChanged(st, isFavorite(st.uuid))
        Changes.emit()
    }

    /** Grotuvas kviečia, kai stotis tikrai pradeda groti. */
    fun addRecent(st: Station) {
        if (recent.firstOrNull()?.uuid == st.uuid) return
        recent = (listOf(st) + recent.filter { it.uuid != st.uuid }).take(RECENT_MAX)
        save(RECENT, recent)
        Account.played(st)
    }

    /** Paskyros sinchronizacija (sujungta biblioteka) arba atsijungimas – be [Account] pranešimų. */
    fun replace(fav: List<Station>, rec: List<Station>) {
        favorites = fav
        recent = rec.take(RECENT_MAX)
        save(FAVORITES, favorites)
        save(RECENT, recent)
    }

    private fun load(key: String): List<Station> =
        prefs.getString(key, null)?.let { runCatching { Station.listFromJson(it) }.getOrNull() } ?: emptyList()

    private fun save(key: String, l: List<Station>) = prefs.edit().putString(key, Station.listToJson(l)).apply()
}
