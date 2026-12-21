package lt.radioza.ui

import android.app.Dialog
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import lt.radioza.Lang
import lt.radioza.R
import lt.radioza.library.Account
import lt.radioza.player.Relay

// Paskyra: prisijungimas, registracija, meniu, ištrynimas (docs/accounts.md).

internal fun MainActivity.accountClick() = when {
    Account.signedIn -> accountSheet()
    Account.available -> signInDialog()
    else -> settingsSheet()
}

internal fun MainActivity.accountSheet() {
    val (d, col) = sheet()
    col.addView(text(17f, bold = true).apply { text = Account.email ?: ""; setPadding(dp(20), dp(4), dp(20), 0) })
    val status = when {
        Account.syncing -> Lang.t("Sinchronizuojama…", "Syncing…")
        Account.lastError != null -> Account.lastError!!
        Account.lastSync > 0 -> Lang.t("Sinchronizuota ", "Synced ") + android.text.format.DateFormat.format("HH:mm", Account.lastSync)
        else -> Lang.t("Mėgstamos ir grojaraščiai bendri su ${Relay.host()}", "Favourites and playlists are shared with ${Relay.host()}")
    }
    col.addView(text(13f, p.textDim).apply { text = status; setPadding(dp(20), dp(2), dp(20), dp(10)) })
    sheetLine(col)
    sheetItem(d, col, null, "🔄", Lang.t("Sinchronizuoti dabar", "Sync now")) { Account.syncSoon(0); toast(Lang.t("Sinchronizuojama…", "Syncing…")) }
    settingsRows(d, col)
    sheetItem(d, col, ui.icon(R.drawable.ic_coffee, p.text), null, Lang.t("Paremti RadioZA (Buy Me a Coffee)", "Support RadioZA (Buy Me a Coffee)")) { openSupport() }
    sheetItem(d, col, null, "🚪", Lang.t("Atsijungti", "Sign out")) {
        confirm(Lang.t("Atsijungti?", "Sign out?"), Lang.t("Mėgstamos, grojaraščiai ir neseniai klausytos bus pašalinti iš šio telefono. Paskyroje jie lieka – prisijungus vėl grįš.", "Favourites, playlists and recently played will be removed from this phone. They stay in your account and come back when you sign in."), Lang.t("Atsijungti", "Sign out")) {
            Account.signOut { refresh() }
        }
    }
    sheetItem(d, col, null, "🔒", Lang.t("Privatumo politika", "Privacy policy")) { openUrl("/privatumas/") }
    sheetItem(d, col, null, "🗑", Lang.t("Ištrinti paskyrą", "Delete account")) { deleteAccountDialog() }
    showSheet(d, col)
}

/** Paskyros ištrynimas (Google Play reikalavimas; kaip radioza.lt #/istrinti-paskyra): slaptažodis ir patvirtinimas. */
internal fun MainActivity.deleteAccountDialog() {
    val (d, col) = dialogSheet(Lang.t("Ištrinti paskyrą?", "Delete account?"),
        Lang.t("Visam laikui bus pašalinti: ${Account.email ?: "paskyra"}, slaptažodis, rodomas vardas, mėgstamos, grojaraščiai (ir vieši), " +
            "sekimai, neseniai klausytos ir prisijungimai kituose įrenginiuose. Atkurti nebus galima.",
            "This will permanently delete: ${Account.email ?: "your account"}, your password, display name, favourites, playlists (public ones too), " +
                "follows, recently played and sign-ins on other devices. This can't be undone."))
    val pass = styledField().apply {
        hint = Lang.t("Slaptažodis patvirtinimui", "Password to confirm")
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        typeface = android.graphics.Typeface.DEFAULT
        setAutofillHints(View.AUTOFILL_HINT_PASSWORD)
    }
    col.addView(pass, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(18) })
    val err = TextView(this).apply { textSize = 14f; setTextColor(p.danger); visibility = View.GONE }
    col.addView(err, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(8) })
    var busy = false
    dialogButtons(d, col, Lang.t("Ištrinti visam laikui", "Delete permanently")) {
        if (busy) return@dialogButtons
        if (pass.text.isEmpty()) { err.text = Lang.t("Įvesk slaptažodį", "Enter your password"); err.visibility = View.VISIBLE; return@dialogButtons }
        busy = true
        Account.delete(pass.text.toString()) { e ->
            busy = false
            if (e == null) {
                d.dismiss()
                refresh()
                toast(Lang.t("Paskyra ištrinta", "Account deleted"))
            } else {
                err.text = e; err.visibility = View.VISIBLE
            }
        }
    }
    showDialogSheet(d, col, keyboard = true)
}

/**
 * Prisijungimas / registracija – visas ekranas kaip radioza.lt `#/login` (Auth.svelte): ženklas, antraštė,
 * laukai su užrašais, 👁 slaptažodžiui, oranžinis mygtukas; apačioje nuoroda perjungia režimą.
 */
internal fun MainActivity.signInDialog(registerFirst: Boolean = false) {
    var register = registerFirst
    val d = Dialog(this, if (p.dark) android.R.style.Theme_DeviceDefault_NoActionBar else android.R.style.Theme_DeviceDefault_Light_NoActionBar)
    val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(p.background) }
    val close = ImageView(this).apply {
        setImageDrawable(ui.icon(R.drawable.ic_x, p.text))
        scaleType = ImageView.ScaleType.CENTER
        background = tileBg(p.background, 24f)
        contentDescription = Lang.t("Uždaryti", "Close")
    }
    root.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)).apply { leftMargin = dp(6); topMargin = dp(4) })

    val col = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(4), dp(24), dp(32))
    }
    val scroll = ScrollView(this).apply { addView(col); isVerticalScrollBarEnabled = false; isFillViewport = true }
    root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

    // Ženklas – programos ikona (mėlynas fonas kaip paleidimo ikonos ir svetainės .mark).
    col.addView(ImageView(this).apply {
        setImageResource(R.drawable.ic_launcher_foreground)
        scaleType = ImageView.ScaleType.FIT_CENTER
        background = GradientDrawable().apply { cornerRadius = dpf(14f); setColor(getColor(R.color.ic_launcher_background)) }
        clipToOutline = true
    }, LinearLayout.LayoutParams(dp(56), dp(56)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(8) })
    val title = TextView(this).apply {
        textSize = 26f; setTextColor(p.text); typeface = android.graphics.Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER; letterSpacing = -0.02f
    }
    col.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    col.addView(TextView(this).apply {
        text = Lang.t("Mėgstamos, grojaraščiai ir klausytos stotys – tos pačios telefone ir ${Relay.host()}.", "Favourites, playlists and listening history – the same on your phone and ${Relay.host()}.")
        textSize = 15f; setTextColor(p.textDim); gravity = Gravity.CENTER
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6); bottomMargin = dp(24) })

    fun label(t: String) = TextView(this).apply { text = t; textSize = 14f; setTextColor(p.text); typeface = android.graphics.Typeface.DEFAULT_BOLD }
    col.addView(label(Lang.t("El. paštas", "Email")))
    val mail = styledField().apply {
        inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        imeOptions = EditorInfo.IME_ACTION_NEXT
        setAutofillHints(View.AUTOFILL_HINT_EMAIL_ADDRESS)
    }
    col.addView(mail, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

    col.addView(label(Lang.t("Slaptažodis", "Password")), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
    val pass = styledField().apply { imeOptions = EditorInfo.IME_ACTION_DONE; setPadding(dp(14), dp(12), dp(48), dp(12)); setAutofillHints(View.AUTOFILL_HINT_PASSWORD) }
    val eye = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER
        background = tileBg(0, 20f)
    }
    var visible = false
    fun passType() {
        pass.inputType = android.text.InputType.TYPE_CLASS_TEXT or
            (if (visible) android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD else android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD)
        pass.typeface = android.graphics.Typeface.DEFAULT // slaptažodžio laukas kitaip – monospace
        pass.setSelection(pass.text.length)
        eye.setImageDrawable(ui.icon(if (visible) R.drawable.ic_eye_off else R.drawable.ic_eye, p.textDim))
        eye.contentDescription = if (visible) Lang.t("Slėpti slaptažodį", "Hide password") else Lang.t("Rodyti slaptažodį", "Show password")
    }
    passType()
    eye.setOnClickListener { visible = !visible; passType() }
    val pwBox = FrameLayout(this).apply {
        addView(pass, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        addView(eye, FrameLayout.LayoutParams(dp(40), dp(40), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dp(4) })
    }
    col.addView(pwBox, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    val hint8 = TextView(this).apply { text = Lang.t("Bent 8 simboliai.", "At least 8 characters."); textSize = 13f; setTextColor(p.textDim) }
    col.addView(hint8, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })

    // Slaptažodžio atkūrimas – svetainėje (laiškas su nuoroda), po jo čia prisijungiama nauju slaptažodžiu.
    val forgot = TextView(this).apply {
        text = android.text.SpannableString(Lang.t("Pamiršai slaptažodį?", "Forgot your password?")).apply { setSpan(android.text.style.UnderlineSpan(), 0, length, 0) }
        textSize = 14f; setTextColor(p.text); setPadding(0, dp(10), dp(12), dp(4)); isClickable = true
        setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(Relay.web + "/#/forgot"))) }
                .onFailure { toast(Lang.t("Atidaryk ${Relay.host()}/#/forgot naršyklėje", "Open ${Relay.host()}/#/forgot in your browser")) }
        }
    }
    col.addView(forgot, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
    val err = TextView(this).apply { setTextColor(p.danger); textSize = 14f; visibility = View.GONE }
    col.addView(err, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
    col.addView(TextView(this).apply {
        text = Lang.t("Šio telefono mėgstamos ir grojaraščiai bus pridėti prie paskyros – niekas nedingsta.", "Favourites and playlists on this phone will be added to your account – nothing gets lost.")
        textSize = 13f; setTextColor(p.textDim)
    }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })

    val ok = pillButton("")
    col.addView(ok, LinearLayout.LayoutParams(MATCH_PARENT, dp(50)).apply { topMargin = dp(20) })
    val switch = TextView(this).apply {
        textSize = 14f; setTextColor(p.textDim); gravity = Gravity.CENTER; isClickable = true
        setPadding(0, dp(12), 0, dp(12))
    }
    col.addView(switch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(14) })
    // Kalba ir tema – ir neprisijungus (paskyros lape – prisijungus).
    @android.annotation.SuppressLint("SetTextI18n") // dvikalbis – sąmoningai be Lang.t
    val lang = TextView(this).apply {
        text = "🌐  Kalba / Language: ${langName()}"
        textSize = 14f; setTextColor(p.textDim); gravity = Gravity.CENTER; isClickable = true
        setPadding(0, dp(12), 0, dp(12))
        background = tileBg(p.background, 8f)
    }
    col.addView(lang, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(4) })
    fun themeLabel() = "🌓  " + Lang.t("Tema: ", "Theme: ") + themeName()
    val themeRow = TextView(this).apply {
        text = themeLabel()
        textSize = 14f; setTextColor(p.textDim); gravity = Gravity.CENTER; isClickable = true
        setPadding(0, dp(12), 0, dp(12))
        background = tileBg(p.background, 8f)
    }
    col.addView(themeRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    val serverRow = TextView(this).apply {
        text = "🖥  " + Lang.t("Serveris: ", "Server: ") + serverName()
        textSize = 14f; setTextColor(p.textDim); gravity = Gravity.CENTER; isClickable = true
        setPadding(0, dp(12), 0, dp(12))
        background = tileBg(p.background, 8f)
    }
    col.addView(serverRow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

    fun hideKb() = getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(pass.windowToken, 0)
    fun mode() {
        title.text = if (register) Lang.t("Susikurk RadioZA paskyrą", "Create a RadioZA account") else Lang.t("Prisijunk prie RadioZA", "Sign in to RadioZA")
        ok.text = if (register) Lang.t("Sukurti paskyrą", "Create account") else Lang.t("Prisijungti", "Sign in")
        hint8.visibility = if (register) View.VISIBLE else View.GONE
        forgot.visibility = if (register) View.GONE else View.VISIBLE
        val (q, a) = if (register) Lang.t("Jau turi paskyrą? ", "Already have an account? ") to Lang.t("Prisijunk", "Sign in") else Lang.t("Neturi paskyros? ", "Don't have an account? ") to Lang.t("Užsiregistruok", "Sign up")
        switch.text = android.text.SpannableString(q + a).apply {
            setSpan(android.text.style.ForegroundColorSpan(p.text), q.length, length, 0)
            setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), q.length, length, 0)
            setSpan(android.text.style.UnderlineSpan(), q.length, length, 0)
        }
        err.visibility = View.GONE
    }
    mode()
    switch.setOnClickListener { register = !register; mode() }
    fun busy(on: Boolean) {
        ok.isEnabled = !on; switch.isEnabled = !on; ok.alpha = if (on) 0.6f else 1f
        if (on) ok.text = Lang.t("Palauk…", "Please wait…") else mode()
    }
    fun go() {
        if (!ok.isEnabled) return
        val e = mail.text.toString().trim()
        val pw = pass.text.toString()
        val local = when {
            !e.contains('@') -> Lang.t("Įvesk el. pašto adresą", "Enter your email address")
            register && pw.length < 8 -> Lang.t("Slaptažodis turi būti bent 8 simbolių", "Password must be at least 8 characters")
            pw.isEmpty() -> Lang.t("Įvesk slaptažodį", "Enter your password")
            else -> null
        }
        if (local != null) { err.text = local; err.visibility = View.VISIBLE; return }
        err.visibility = View.GONE
        val reg = register
        busy(true)
        Account.signIn(reg, e, pw) { e2 ->
            if (!d.isShowing) return@signIn
            if (e2 == null) {
                d.dismiss()
                toast(if (reg) Lang.t("Paskyra sukurta – biblioteka sinchronizuojama", "Account created – syncing your library") else Lang.t("Prisijungta – biblioteka sinchronizuojama", "Signed in – syncing your library"))
                refresh()
            } else {
                busy(false)
                err.text = e2; err.visibility = View.VISIBLE
            }
        }
    }
    ok.setOnClickListener { go() }
    close.setOnClickListener { d.dismiss() }
    lang.setOnClickListener { langSheet { d.dismiss() } }
    serverRow.setOnClickListener { serverSheet { d.dismiss() } }
    themeRow.setOnClickListener { themeSheet({ d.dismiss() }) { themeRow.text = themeLabel() } }
    d.setOnDismissListener { hideKb(); h.post { getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(window.decorView.windowToken, 0) } }
    pass.setOnEditorActionListener { _, act, ev ->
        if (act == EditorInfo.IME_ACTION_DONE || ev?.keyCode == android.view.KeyEvent.KEYCODE_ENTER) {
            if (ev == null || ev.action == android.view.KeyEvent.ACTION_DOWN) go(); true
        } else false
    }

    Ui.padForBars(root)
    d.setContentView(root)
    d.window?.apply {
        setLayout(MATCH_PARENT, MATCH_PARENT)
        setBackgroundDrawable(android.graphics.drawable.ColorDrawable(p.background))
        Ui.edgeToEdge(this)
        setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        attributes = attributes.apply { windowAnimations = android.R.style.Animation_InputMethod }
    }
    d.show()
    mail.requestFocus()
}
