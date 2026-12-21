package lt.radioza.catalog

/** Žanrai (Radio Browser „tags“): sąrašas, raktas tos pačios rašybos sujungimui. */
object Tags {
    /** Stoties žanrai („rock,Pop , 80s“ → [rock, pop, 80s]); tušti ir labai ilgi atmetami. */
    fun list(tags: String): List<String> =
        tags.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() && it.length <= 40 }.distinct()

    private val nonWord = Regex("[^\\p{L}\\p{N}]+")
    private val glue = setOf("and", "n", "ir", "und", "et", "y")

    /**
     * Žanro raktas – tos pačios rašybos sujungiamos: „drum & bass“, „drum 'n' bass“, „Drum&Bass“, „drum and bass“ → „drumbass“,
     * „hip-hop“ / „hip hop“ / „hiphop“ → „hiphop“ (emuliatoriuje 2026-12-03 viena stotis turėjo 6 DnB rašybas).
     */
    fun key(t: String): String = Catalog.fold(t).replace("&", " and ")
        .split(nonWord).filter { it.isNotEmpty() && it !in glue }.joinToString("")

    /** Stoties žanrai be pasikartojančių rašybų (paliekama pirmoji). */
    fun distinct(tags: String): List<String> = list(tags).distinctBy { key(it).ifEmpty { it } }
}
