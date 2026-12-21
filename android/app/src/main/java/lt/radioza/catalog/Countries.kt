package lt.radioza.catalog

import lt.radioza.Lang
import java.util.Locale

/** Šalių pavadinimai (lietuviškai arba angliškai – [Lang]), vėliavos, paieška ir tvarka. */
object Countries {
    /** Stotys be šalies kode laikomos šiuo kodu. */
    const val NO_COUNTRY = "ZZ"
    const val HOME = "LT"

    fun name(code: String): String = if (code == NO_COUNTRY || code.isEmpty()) Lang.t("Šalis nenurodyta", "No country") else
        name(code, Lang.locale())

    private fun name(code: String, l: Locale): String =
        Locale("", code).getDisplayCountry(l).takeIf { it.isNotBlank() && !it.equals(code, true) } ?: code

    /** ISO šalies kodas → vėliavos emoji (regioniniai simboliai). */
    fun flag(code: String): String =
        if (code.length != 2 || code == NO_COUNTRY || !code.all { it in 'A'..'Z' || it in 'a'..'z' }) "🌐"
        else code.uppercase().map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("")

    private val aliases = mapOf("UK" to "GB", "USA" to "US", "AMERIKA" to "US", "ANGLIJA" to "GB", "ENGLAND" to "GB",
        "HOLANDIJA" to "NL", "HOLLAND" to "NL", "BALTARUSIJA" to "BY", "ČEKIJA" to "CZ")

    /**
     * Šalių paieška: lietuviškas ar angliškas pavadinimas (be diakritikų), ISO kodas („lt“, „us“) ar keli
     * įprasti sinonimai („uk“, „usa“). Prasidedančios užklausa – pirmiau, tada daugiau stočių turinčios.
     */
    fun match(all: List<Country>, text: String, limit: Int = 8): List<Country> {
        val q = Catalog.fold(text.trim())
        if (q.length < 2) return emptyList()
        val alias = aliases.entries.firstOrNull { Catalog.fold(it.key) == q }?.value
        // Visada abiem kalbomis („Vokietija“ ir „Germany“), nepriklausomai nuo programos kalbos.
        fun names(c: Country) = listOf(name(c.code, Lang.LT), name(c.code, Locale.ENGLISH)).map { Catalog.fold(it) }
        fun rank(c: Country): Int? = when {
            c.code.equals(q, true) || c.code == alias -> 0
            names(c).any { it.startsWith(q) } -> 1
            names(c).any { n -> n.split(' ', '-').any { it.startsWith(q) } } -> 2
            q.length >= 3 && names(c).any { q in it } -> 3
            else -> null
        }
        return all.filter { it.code != NO_COUNTRY }.mapNotNull { c -> rank(c)?.let { c to it } }
            .sortedWith(compareBy({ it.second }, { -it.first.count })).map { it.first }.take(limit)
    }

    /** Lietuva viršuje, toliau – pagal stočių skaičių. */
    fun sort(l: List<Country>, home: String = HOME): List<Country> =
        l.sortedWith(compareByDescending<Country> { it.code == home }.thenByDescending { it.count })
}
