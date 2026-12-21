package lt.radioza.player

/**
 * Ką daryti, kai srautas nutrūko.
 *  - Jau grojusi stotis – tai ryšio trikdis, ne mirusi stotis: jungiamasi iš naujo prie tos pačios (2, 3, 5, 8, 10, 15 s);
 *    kita stotis – tik jei internetas yra, bet visi bandymai (~45 s) nepavyko.
 *  - Dar negrojusi (galbūt mirusi) – vienas pakartojimas po 3 s, tada kita.
 *  - Be interneto niekada neperšokama – laukiama ryšio.
 * Gryna logika – testuojama JVM.
 */
object Retry {
    val delaysMs = listOf(2_000L, 3_000L, 5_000L, 8_000L, 10_000L, 15_000L)
    private const val FIRST_TRY_DELAY_MS = 3_000L

    sealed class Action {
        /** Ta pati stotis po [delayMs]. */
        data class Again(val delayMs: Long) : Action()
        /** Kita eilės stotis. */
        object Skip : Action()
        /** Praleisti negalima (eilėje viena stotis ar per daug praleista) – ilgesnė pauzė ir vėl ta pati. */
        object GiveUp : Action()
    }

    /** [playedOk] – po pasirinkimo stotis jau grojo; [retries] – kiek kartų jau jungtasi iš naujo; [canSkip] – yra kita stotis. */
    fun decide(playedOk: Boolean, retries: Int, netUp: Boolean, canSkip: Boolean): Action {
        val delay = delaysMs[retries.coerceIn(0, delaysMs.lastIndex)]
        return when {
            playedOk && (!netUp || retries < delaysMs.size) -> Action.Again(delay)
            !playedOk && retries < 1 -> Action.Again(FIRST_TRY_DELAY_MS)
            !playedOk && !netUp -> Action.Again(delay)
            canSkip -> Action.Skip
            else -> Action.GiveUp
        }
    }
}
