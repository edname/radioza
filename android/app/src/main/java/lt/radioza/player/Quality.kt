package lt.radioza.player

import lt.radioza.catalog.Stream

/**
 * Automatinė srauto kokybė.
 * Rankinio pasirinkimo nebėra.
 * Gryna logika – testuojama JVM.
 */
object Quality {
    /** Per tiek laiko [STALLS] strigimai → prastesnis srautas. */
    const val WINDOW_MS = 120_000L
    const val STALLS = 2
    /** Kiek laiko stotis groja sumažinta kokybe (paskui vėl bandoma geriausia). */
    const val LOWERED_MS = 30 * 60_000L

    /**
     * Kokybės balas – nurodytas kbps (nežinomas – kaip 96); HLS – paskutinis (serveris jo neperduoda, startas lėtas).
     * AAC pirmenybės nėra: Radio Browser bitrate kartais klaidingas (2026-12-04 M-1 Plius `aacp64` pažymėtas 192),
     * todėl lygiaverčiai lieka populiarumo tvarka.
     */
    fun score(s: Stream): Double {
        if (s.url.contains(".m3u8", true) || s.codec.equals("HLS", true)) return -1.0
        return (if (s.bitrate > 0) s.bitrate.coerceAtMost(640) else 96).toDouble()
    }

    /** Geriausias pirmas; vienodo balo – pradinė (populiarumo) tvarka. */
    fun order(streams: List<Stream>): List<Stream> =
        streams.distinctBy { it.url }.withIndex().sortedWith(compareByDescending<IndexedValue<Stream>> { score(it.value) }.thenBy { it.index })
            .map { it.value }

    /** Ar laikas mažinti kokybę: per [WINDOW_MS] bent [STALLS] strigimai. */
    fun shouldLower(stalls: List<Long>, now: Long): Boolean = stalls.count { now - it <= WINDOW_MS } >= STALLS
}
