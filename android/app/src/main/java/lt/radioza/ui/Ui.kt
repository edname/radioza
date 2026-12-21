package lt.radioza.ui

import android.app.Activity
import android.graphics.Typeface
import android.text.TextUtils
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.TextView

/** Smulkūs UI kūrimo įrankiai (be bibliotekų – ekranas kuriamas kodu). */
class Ui(private val a: Activity) {
    fun dp(v: Int) = (v * a.resources.displayMetrics.density).toInt()

    fun text(size: Float, color: Int = Palette.text, bold: Boolean = false) = TextView(a).apply {
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.END
    }

    /** Vienspalvė Lucide ikona. */
    fun icon(res: Int, color: Int) = a.getDrawable(res)!!.mutate().apply { setTint(color) }

    /**
     * Langas per visą ekraną (edge-to-edge): targetSdk 36 Android 15+ tai privaloma (Google Play),
     * todėl taip daroma visose versijose – vienodas vaizdas, patikrinama ir senesniame emuliatoriuje. Turinys nuo juostų
     * ir klaviatūros atitraukiamas [padForBars].
     */
    fun window() {
        a.window.decorView.setBackgroundColor(Palette.background)
        edgeToEdge(a.window)
    }

    companion object {
        /** [lightBars] – šviesi tema: tamsios būsenos ir naršymo juostų ikonos (kitaip baltos – nesimatytų baltame fone). */
        @Suppress("DEPRECATION")
        fun edgeToEdge(w: Window, lightBars: Boolean = !Palette.dark) {
            if (Build.VERSION.SDK_INT >= 30) {
                w.setDecorFitsSystemWindows(false)
                val m = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                w.insetsController?.setSystemBarsAppearance(if (lightBars) m else 0, m)
            } else {
                w.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                    (if (lightBars) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
            }
            if (Build.VERSION.SDK_INT < 35) { w.statusBarColor = 0; w.navigationBarColor = 0 } // permatomos; nuo 35 – savaime
        }

        /** Vaizdui pridedamas atitraukimas nuo sistemos juostų, iškirpimo ir klaviatūros (prie jo paties padding). */
        fun padForBars(v: View) {
            val l = v.paddingLeft; val t = v.paddingTop; val r = v.paddingRight; val b = v.paddingBottom
            v.setOnApplyWindowInsetsListener { view, ins ->
                if (Build.VERSION.SDK_INT >= 30) {
                    val i = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                    view.setPadding(l + i.left, t + i.top, r + i.right, b + i.bottom)
                } else {
                    @Suppress("DEPRECATION")
                    view.setPadding(l + ins.systemWindowInsetLeft, t + ins.systemWindowInsetTop,
                        r + ins.systemWindowInsetRight, b + ins.systemWindowInsetBottom)
                }
                ins
            }
            v.requestApplyInsets()
        }
    }
}
