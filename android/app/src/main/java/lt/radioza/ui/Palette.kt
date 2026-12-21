package lt.radioza.ui

/**
 * Ekrano spalvos – tamsi arba šviesi tema ([lt.radioza.Theme]); [dark] nustatoma MainActivity.onCreate (po recreate()
 * – iš naujo). Tamsios reikšmės – tos pačios kaip iki šviesios temos (iki 0.33 programa buvo tik tamsi).
 * Akcentas – šiltas oranžinis; oranžinis TEKSTAS šviesiame fone – tamsesnis ([accentText]), kad būtų įskaitomas.
 * Viršeliai (Covers), vėliavos ir spalvos iš viršelio ([mood]) – piešinys, ne tema.
 */
object Palette {
    @Volatile var dark: Boolean = true

    private fun c(d: Long, l: Long) = (if (dark) d else l).toInt()

    /** Ekrano fonas, įvedimo laukų fonas. */
    val background get() = c(0xFF121212, 0xFFFFFFFF)
    val text get() = c(0xFFFFFFFF, 0xFF121212)
    val textDim get() = c(0xFFA7A7A7, 0xFF5F5F5F)
    /** Grotuve: stoties informacija (kodekas, šalis). */
    val textSoft get() = c(0xFFCFCFCF, 0xFF3D3D3D)
    /** Grotuve: paskutinė žinoma daina (blankiau). */
    val textMuted get() = c(0xFFB0B0B0, 0xFF6B6B6B)
    /** Užuominos įvedimo laukuose, neaktyvūs rėmeliai. */
    val hint get() = c(0xFF727272, 0xFF8A8A8A)
    val outline get() = c(0xFF727272, 0xFFC4C4C4)

    /** Užpildai (mygtukai, ✓ apskritimas, avataras) – abiejose temose tas pats; ant jo – juoda ([onAccent]). */
    val accent = 0xFFFF7A45.toInt()
    val onAccent = 0xFF000000.toInt()
    /** Oranžinis tekstas ir ikonos (dabar grojanti stotis, ★, 🔀, daina). */
    val accentText get() = c(0xFFFF7A45, 0xFFD9541E)

    /** Apatiniai lapai, dialogai. */
    val sheet get() = c(0xFF282828, 0xFFFFFFFF)
    val sheetHandle get() = c(0xFF5A5A5A, 0xFFCCCCCC)
    val line get() = c(0xFF3A3A3A, 0xFFE3E3E3)
    /** Plytelės (greitieji grojaraščiai, žanrai, avataras be paskyros). */
    val tile get() = c(0xFF2A2A2A, 0xFFEFEFEF)
    /** Kortelė (parama). */
    val card get() = c(0xFF1F1F1F, 0xFFF4F4F4)

    /** Paieškos laukas: tamsioje – šviesus, šviesioje – pilkas; tekstas tamsus abiejose. */
    val field get() = c(0xFFF2F2F2, 0xFFEDEDED)
    val fieldText = 0xFF121212.toInt()
    val fieldHint = 0xFF777777.toInt()
    val fieldPlaceholder = 0xFF555555.toInt()

    val danger get() = c(0xFFFF8A8A, 0xFFC62828)

    /** „Atšaukti“ juosta – priešinga tema (tamsioje balta, šviesioje tamsi). */
    val inverse get() = c(0xFFFFFFFF, 0xFF2E2E2E)
    val inverseText get() = c(0xFF000000, 0xFFFFFFFF)
    val inverseAccent get() = c(0xFFB5461A, 0xFFFF9A70)

    /** Paspaudimo „bangelė“ (ripple): plytelės / ikonų mygtukai. */
    val ripple get() = c(0x22FFFFFF, 0x1F000000)
    val rippleStrong get() = c(0x33FFFFFF, 0x29000000)

    /** Didelis ▶ grotuve: tamsioje – baltas apskritimas su juoda ikona, šviesioje – atvirkščiai. */
    val onText get() = c(0xFF000000, 0xFFFFFFFF)

    /** Mini grotuvas – viršelio spalvos ([mood]) juosta abiejose temose, todėl tekstas visada šviesus. */
    val onMood = 0xFFFFFFFF.toInt()
    val onMoodDim = 0xFFD0D0D0.toInt()

    /**
     * Antraštės / grotuvo gradiento pradžia iš viršelio spalvos: tamsioje – pati spalva (tamsi, baltas tekstas),
     * šviesioje – pastelinė (spalva su balta), kad tamsus tekstas virš jos būtų įskaitomas.
     */
    fun mood(m: Int): Int {
        if (dark) return m
        val k = 0.42f
        fun ch(s: Int) = (((m shr s) and 0xFF) * k + 255 * (1 - k) + 0.5f).toInt()
        return (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}
