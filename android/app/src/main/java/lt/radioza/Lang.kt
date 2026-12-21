package lt.radioza

import android.content.Context
import java.util.Locale

/**
 * Kalba: lietuvių / anglų.
 * Tekstai rašomi poromis vietoje: `t("Groti", "Play")` – kaip web `t()` (web/src/lib/i18n.svelte.ts).
 * Pasirinkimas: programos nustatymas ("lt" / "en"), kitaip – sistemos kalba (Android 13+ ir per-app kalba, žr.
 * res/xml/locales_config.xml): lietuvių → lt, visos kitos → en.
 */
object Lang {
    private const val PREFS = "lang"
    @Volatile private var choice: String = ""

    /** Kviesti Activity / Service onCreate (pakartotinai – nekenkia). */
    fun init(ctx: Context) {
        choice = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lang", "") ?: ""
    }

    /** "" – pagal sistemą, "lt", "en". */
    fun choice(): String = choice

    fun set(ctx: Context, v: String) {
        choice = if (v == "lt" || v == "en") v else ""
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("lang", choice).apply()
    }

    val lt: Boolean get() = when (choice) {
        "lt" -> true
        "en" -> false
        else -> Locale.getDefault().language == "lt"
    }

    val code: String get() = if (lt) "lt" else "en"

    /** Datoms, šalių pavadinimams: lietuvių arba anglų. */
    fun locale(): Locale = if (lt) LT else Locale.ENGLISH
    val LT: Locale = Locale.forLanguageTag("lt")

    /** Bandymams (JVM, be Context ir SharedPreferences). */
    internal fun use(v: String) { choice = if (v == "lt" || v == "en") v else "" }

    fun t(lt: String, en: String): String = if (this.lt) lt else en

    /** Lietuviškai – 1 [one], 2–9 [few], 0 ir 10–20 [many]; angliškai – vienaskaita / daugiskaita. */
    fun plural(n: Int, one: String, few: String, many: String, en1: String, enN: String): String = "$n " +
        if (!lt) (if (n == 1) en1 else enN) else when {
            n % 10 == 1 && n % 100 != 11 -> one
            n % 10 in 2..9 && n % 100 !in 12..19 -> few
            else -> many
        }

    fun stations(n: Int) = plural(n, "stotis", "stotys", "stočių", "station", "stations")
}
