package lt.radioza.player

/**
 * Tyla, kurios grojimo gija pati nepastebi (pastebėta Android Auto). [FastStream] tikrina kas sekundę iš [StreamPlayer]:
 *  - [Verdict.STARVED] – dekoderis grojant laukia duomenų ilgiau nei [starveMs] (anksčiau strigimas buvo pastebimas
 *    tik duomenims vėl atėjus, todėl be serverio duomenų „grojo“ tylą be galo);
 *  - [Verdict.FROZEN] – duomenų yra, bet garso išvesties pozicija nejuda ilgiau nei [frozenMs] (užstrigęs AudioTrack,
 *    pvz. pasikeitus išvesčiai Android Auto / Bluetooth).
 * Gryna logika – testuojama JVM.
 */
class SilenceWatch(private val starveMs: Long = 1_500, private val frozenMs: Long = 6_000) {
    enum class Verdict { STARVED, FROZEN }

    private var lastHead = Long.MIN_VALUE
    private var movedAt = 0L

    /**
     * [now] – dabar (ms); [waitingSince] – nuo kada dekoderis laukia duomenų (0 – nelaukia);
     * [head] – AudioTrack grojimo pozicija (kadrais) arba null, jei garsas dar neleidžiamas.
     */
    fun check(now: Long, waitingSince: Long, head: Long?): Verdict? {
        if (head == null) { reset(now); return null }
        if (waitingSince != 0L) {
            // Laukiant duomenų pozicija ir turi stovėti – užstrigimo laikas skaičiuojamas iš naujo.
            reset(now, head)
            return if (now - waitingSince > starveMs) Verdict.STARVED else null
        }
        if (head != lastHead) { reset(now, head); return null }
        return if (now - movedAt > frozenMs) Verdict.FROZEN else null
    }

    private fun reset(now: Long, head: Long = Long.MIN_VALUE) {
        lastHead = head
        movedAt = now
    }
}
