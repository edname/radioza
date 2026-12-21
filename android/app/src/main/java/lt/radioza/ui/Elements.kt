package lt.radioza.ui

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import lt.radioza.Lang
import lt.radioza.R

// Bendri ekranų elementai: laukeliai, mygtukai, dialogai ir apatiniai lapai.

/** Mažas apvalus mygtukas su ikona (web .pill): įjungtas – akcento spalvos. */
/** Ekrano viršus: „atgal“ ir pavadinimas. */
internal fun MainActivity.screenBar(title: String) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(8), dp(12), 0)
    addView(iconBtn(R.drawable.ic_chevron_left, 26) { hideKeyboard(); goBack() })
    addView(text(22f, bold = true).apply { text = title }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
}

/** Eilutė į kitą sąrašą: viršelis, pavadinimas, aprašas ir ›. */
internal fun MainActivity.linkRow(art: Drawable, title: String, sub: String, onClick: () -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(6), dp(16), dp(6))
        background = tileBg(p.background, 0f)
        isClickable = true
        setOnClickListener { hideKeyboard(); onClick() }
    }
    row.addView(cover(52, 6f).apply { setImageDrawable(art) })
    val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
    t.addView(text(16f).apply { text = title })
    t.addView(text(13f, p.textDim).apply { text = sub })
    row.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    row.addView(ImageView(this).apply { setImageDrawable(ui.icon(R.drawable.ic_chevron_right, p.textDim)) }, LinearLayout.LayoutParams(dp(20), dp(20)))
    return row
}

/** Paieškos laukelis (stotys, šalys, grojaraščiai). */
internal fun MainActivity.searchField(label: String) = EditText(this).apply {
    hint = label
    textSize = 16f
    setTextColor(p.fieldText); setHintTextColor(p.fieldHint)
    isSingleLine = true
    imeOptions = EditorInfo.IME_ACTION_SEARCH
    background = GradientDrawable().apply { cornerRadius = dpf(8f); setColor(p.field) }
    setPadding(dp(12), 0, dp(12), 0)
}

/** [action] – kai [ms] niekas neberašoma. */
internal fun EditText.onTyped(h: Handler, action: Runnable, ms: Long) = addTextChangedListener(object : android.text.TextWatcher {
    override fun beforeTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun onTextChanged(t: CharSequence?, a: Int, b: Int, c: Int) {}
    override fun afterTextChanged(e: android.text.Editable?) { h.removeCallbacks(action); h.postDelayed(action, ms) }
})

internal fun MainActivity.smallPill() = TextView(this).apply {
    textSize = 14f; typeface = android.graphics.Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER_VERTICAL; isClickable = true
    setPadding(dp(12), 0, dp(14), 0)
    compoundDrawablePadding = dp(6)
}

internal fun MainActivity.setPill(tv: TextView, label: String, icon: Int, on: Boolean) {
    val c = if (on) p.accentText else p.text
    tv.text = label
    tv.setTextColor(c)
    tv.setCompoundDrawables(ui.icon(icon, c).apply { setBounds(0, 0, dp(16), dp(16)) }, null, null, null)
    tv.background = RippleDrawable(ColorStateList.valueOf(p.ripple),
        GradientDrawable().apply { cornerRadius = dpf(999f); setStroke(dp(1), if (on) p.accentText else p.outline) }, null)
}

/** Pavadinimo įvedimas – apatinis lapas mūsų stiliumi (kaip [confirm]). */
internal fun MainActivity.askName(title: String, initial: String, okText: String, msg: String? = null, hint: String = Lang.t("Pvz. Drum and bass", "E.g. Drum and bass"),
                    max: Int = 60, url: Boolean = false, ok: (String) -> Unit) {
    val (d, col) = dialogSheet(title, msg)
    val box = styledField().apply {
        setText(initial); setSelection(initial.length)
        this.hint = hint
        filters = arrayOf(android.text.InputFilter.LengthFilter(max))
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            if (url) android.text.InputType.TYPE_TEXT_VARIATION_URI else android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        imeOptions = EditorInfo.IME_ACTION_DONE
    }
    col.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    val imm = getSystemService(InputMethodManager::class.java)
    fun done() { imm?.hideSoftInputFromWindow(box.windowToken, 0); d.dismiss(); ok(box.text.toString()) }
    dialogButtons(d, col, okText) { done() }
    box.setOnEditorActionListener { _, act, ev ->
        val enter = ev?.keyCode == android.view.KeyEvent.KEYCODE_ENTER
        if (act == EditorInfo.IME_ACTION_DONE || enter) {
            if (ev == null || ev.action == android.view.KeyEvent.ACTION_DOWN) done()
            true
        } else false
    }
    // Uždarius lapą klaviatūra kartais lieka prie programos lango – paslėpti ir ten.
    d.setOnDismissListener {
        imm?.hideSoftInputFromWindow(box.windowToken, 0)
        h.post { imm?.hideSoftInputFromWindow(window.decorView.windowToken, 0) }
    }
    showDialogSheet(d, col, keyboard = true)
    box.requestFocus()
}

/** Patvirtinimas – apatinis lapas mūsų stiliumi vietoj sistemos AlertDialog (kaip web components/Dialog.svelte telefone). */
internal fun MainActivity.confirm(title: String, msg: String?, okText: String, ok: () -> Unit) {
    val (d, col) = dialogSheet(title, msg)
    dialogButtons(d, col, okText) { d.dismiss(); ok() }
    showDialogSheet(d, col, keyboard = false)
}

internal fun MainActivity.dialogSheet(title: String, msg: String?): Pair<Dialog, LinearLayout> {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(20), dp(8), dp(20), dp(16))
        background = GradientDrawable().apply {
            setColor(p.sheet)
            cornerRadii = floatArrayOf(dpf(16f), dpf(16f), dpf(16f), dpf(16f), 0f, 0f, 0f, 0f)
        }
    }
    col.addView(View(this).apply { background = GradientDrawable().apply { cornerRadius = dpf(2f); setColor(p.sheetHandle) } },
        LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(16) })
    col.addView(TextView(this).apply {
        text = title; textSize = 20f; setTextColor(p.text); typeface = android.graphics.Typeface.DEFAULT_BOLD
    })
    if (msg != null) col.addView(TextView(this).apply {
        text = msg; textSize = 15f; setTextColor(p.textDim); setLineSpacing(0f, 1.15f)
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
    return d to col
}

internal fun MainActivity.dialogButtons(d: Dialog, col: LinearLayout, okText: String, ok: () -> Unit) {
    col.addView(pillButton(okText).apply { setOnClickListener { ok() } },
        LinearLayout.LayoutParams(MATCH_PARENT, dp(50)).apply { topMargin = dp(24) })
    col.addView(TextView(this).apply {
        text = Lang.t("Atšaukti", "Cancel"); textSize = 16f; setTextColor(p.text); typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; isClickable = true
        background = tileBg(p.sheet, 999f)
        setOnClickListener { d.cancel() }
    }, LinearLayout.LayoutParams(MATCH_PARENT, dp(50)).apply { topMargin = dp(6) })
}

internal fun MainActivity.showDialogSheet(d: Dialog, col: LinearLayout, keyboard: Boolean) {
    d.setContentView(col)
    d.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        setGravity(Gravity.BOTTOM)
        setLayout(MATCH_PARENT, WRAP_CONTENT)
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(0.6f)
        attributes = attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
        if (keyboard) setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    }
    d.show()
}

/** Oranžinis apvalus pagrindinis mygtukas (kaip web .btn). */
internal fun MainActivity.pillButton(label: String) = TextView(this).apply {
    text = label; textSize = 16f; setTextColor(p.onAccent); typeface = android.graphics.Typeface.DEFAULT_BOLD
    gravity = Gravity.CENTER; isClickable = true
    background = RippleDrawable(ColorStateList.valueOf(0x33000000), GradientDrawable().apply { cornerRadius = dpf(999f); setColor(p.accent) }, null)
}

/** Įvedimo laukas kaip web: ekrano fono, pilkas rėmelis, fokusuotas – teksto spalvos, oranžinis žymeklis. */
internal fun MainActivity.styledField() = EditText(this).apply {
    isSingleLine = true; textSize = 16f
    setTextColor(p.text); setHintTextColor(p.hint)
    setPadding(dp(14), dp(12), dp(14), dp(12))
    background = android.graphics.drawable.StateListDrawable().apply {
        addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
            cornerRadius = dpf(6f); setColor(p.background); setStroke(dp(2), p.text)
        })
        addState(intArrayOf(), GradientDrawable().apply {
            cornerRadius = dpf(6f); setColor(p.background); setStroke(dp(1), p.outline)
        })
    }
    textCursorDrawable = GradientDrawable().apply { setColor(p.accent); setSize(dp(2), 0) }
    highlightColor = 0x55FF7A45
}

internal fun MainActivity.sheet(): Pair<Dialog, LinearLayout> {
    val d = Dialog(this)
    d.requestWindowFeature(Window.FEATURE_NO_TITLE)
    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(8), 0, dp(16))
        background = GradientDrawable().apply {
            setColor(p.sheet)
            cornerRadii = floatArrayOf(dpf(14f), dpf(14f), dpf(14f), dpf(14f), 0f, 0f, 0f, 0f)
        }
    }
    col.addView(View(this).apply { background = GradientDrawable().apply { cornerRadius = dpf(2f); setColor(p.sheetHandle) } },
        LinearLayout.LayoutParams(dp(36), dp(4)).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = dp(8) })
    return d to col
}

internal fun MainActivity.sheetLine(col: LinearLayout) =
    col.addView(View(this).apply { setBackgroundColor(p.line) }, LinearLayout.LayoutParams(MATCH_PARENT, 1).apply { bottomMargin = dp(4) })

internal fun MainActivity.sheetItem(d: Dialog, col: LinearLayout, icon: Drawable?, emoji: String?, label: String, onClick: () -> Unit) {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(20), dp(13), dp(20), dp(13))
        background = tileBg(p.sheet, 0f)
        isClickable = true
        setOnClickListener { d.dismiss(); onClick() }
    }
    val iv: View = if (icon != null) ImageView(this).apply { setImageDrawable(icon) }
        else text(18f).apply { text = emoji; gravity = Gravity.CENTER }
    row.addView(iv, LinearLayout.LayoutParams(dp(26), dp(26)))
    row.addView(text(16f).apply { text = label; setPadding(dp(16), 0, 0, 0) }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
    col.addView(row)
}

internal fun MainActivity.showSheet(d: Dialog, col: LinearLayout) {
    val scroll = ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false }
    d.setContentView(scroll)
    d.window?.apply {
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(0))
        setGravity(Gravity.BOTTOM)
        setLayout(MATCH_PARENT, WRAP_CONTENT)
        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(0.55f)
        attributes = attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
    }
    d.show()
}

internal fun MainActivity.hideKeyboard() {
    currentFocus?.let { getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(it.windowToken, 0) }
}
