package lt.radioza

import android.content.Context
import android.content.res.Configuration

/**
 * Šviesi / tamsi tema.
 * Pasirinkimas: "" – kaip telefone (sistemos naktinis
 * režimas), "light", "dark". Spalvos – [lt.radioza.ui.Palette]; Android Auto ir pranešimai – automobilio / sistemos.
 */
object Theme {
    private const val PREFS = "theme"
    @Volatile private var choice: String = ""

    /** Kviesti Application / Activity onCreate (pakartotinai – nekenkia). */
    fun init(ctx: Context) {
        choice = norm(ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("theme", "") ?: "")
    }

    /** "" – pagal sistemą, "light", "dark". */
    fun choice(): String = choice

    fun set(ctx: Context, v: String) {
        choice = norm(v)
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("theme", choice).apply()
    }

    fun systemDark(c: Configuration): Boolean =
        (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Ar dabar tamsi tema (pasirinkimas, kitaip – sistemos naktinis režimas). */
    fun dark(c: Configuration): Boolean = dark(choice, systemDark(c))

    fun dark(choice: String, systemDark: Boolean): Boolean = when (choice) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }

    private fun norm(v: String) = if (v == "light" || v == "dark") v else ""

    /** Bandymams (JVM, be Context ir SharedPreferences). */
    internal fun use(v: String) { choice = norm(v) }
}
