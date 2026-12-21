package lt.radioza.ui

import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.concurrent.thread
import lt.radioza.Lang
import lt.radioza.Network
import lt.radioza.library.Account
import lt.radioza.library.Playlists
import lt.radioza.library.PubList
import lt.radioza.library.Public
import lt.radioza.player.Relay

// Vieši klausytojų grojaraščiai: sąrašas, skelbimas, sekimas (docs/accounts.md).

/** Veiksmas, kuriam reikia paskyros: prisijungus – iškart, kitaip pasiūloma prisijungti. */
internal fun MainActivity.needAccount(why: String, ok: () -> Unit) {
    when {
        Account.signedIn -> ok()
        !Account.available -> toast(Lang.t("Paskyrai reikia serverio (Nustatymai → Serveris)", "Accounts need a server (Settings → Server)"))
        else -> confirm(Lang.t("Reikia paskyros", "Account needed"), why, Lang.t("Prisijungti", "Sign in")) { signInDialog() }
    }
}

/** Savo grojaraštis – viešas / privatus; pirmą kartą paklausiama rodomo vardo (el. paštas nerodomas). */
internal fun MainActivity.togglePublic(id: String) {
    val up = Playlists.get(id) ?: return
    if (up.public) {
        Playlists.setPublic(id, false); toast(Lang.t("Grojaraštis dabar privatus – matai tik tu", "Playlist is now private – only you can see it")); refresh(); return
    }
    needAccount(Lang.t("Viešus grojaraščius skelbia prisijungę klausytojai – kad būtų aišku, kieno jie.", "Sign in to publish playlists – so it's clear whose they are.")) {
        fun publish() {
            Playlists.setPublic(id, true)
            toast(if (up.stations.isEmpty()) Lang.t("Viešas – kiti jį matys, kai pridėsi stočių", "Public – others will see it once you add stations") else Lang.t("Grojaraštis viešas – jį ras ir kiti klausytojai", "Playlist is public – other listeners can find it"))
            refresh()
        }
        // Netinkamas vardas – klaida ir tas pats langas su įvestu tekstu (ne iš naujo).
        fun ask(initial: String) {
            askName(Lang.t("Kaip tave vadinti?", "What should we call you?"), initial, Lang.t("Paskelbti", "Publish"), Lang.t("Vardas bus rodomas prie tavo viešų grojaraščių. El. paštas niekam nerodomas.", "Your name is shown on your public playlists. Your email is never shown."),
                Lang.t("Pvz. Ed arba DnB mėgėjas", "E.g. Ed or DnB fan"), 30) { n -> Account.setName(n) { err -> if (err != null) { toast(err); ask(n) } else publish() } }
        }
        if (Account.name.isNotEmpty()) publish() else ask("")
    }
}

internal fun MainActivity.toggleFollow(pb: PubList) {
    val on = !Account.isFollowing(pb.id)
    fun go() {
        Account.follow(pb.id, on)
        Public.remember(pb.copy(followers = maxOf(0, pb.followers + if (on) 1 else -1)))
        toast(if (on) Lang.t("Pridėta į tavo grojaraščius", "Added to your playlists") else Lang.t("Nebesekama", "Unfollowed"))
        refresh()
    }
    if (on) needAccount(Lang.t("Sekami grojaraščiai saugomi paskyroje – matysi juos pradžioje, radioza.lt ir Android Auto.", "Followed playlists are saved to your account – you'll see them on Home, radioza.lt and Android Auto.")) { go() } else go()
}

/** Savo viešas grojaraštis atidarytas iš klausytojų sąrašo – į jo redagavimą. */
internal fun MainActivity.openOwn(publicId: String) {
    val local = publicId.substringAfter('-')
    if (Playlists.get(local) != null) push(Screen.List(userPL(local))) else toast(Lang.t("Grojaraštis kitame įrenginyje dar nesinchronizuotas", "This playlist hasn't synced from your other device yet"))
}

/** Nuoroda `https://radioza.lt/#/p/<id>` – web viešo grojaraščio puslapis. */
internal fun MainActivity.sharePlaylist(publicId: String, name: String) {
    val url = Relay.web + "/#/p/" + publicId
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "$name – RadioZA")
        putExtra(Intent.EXTRA_TEXT, Lang.t("Grojaraštis „$name“ RadioZA: $url", "Playlist “$name” on RadioZA: $url"))
    }
    runCatching { startActivity(Intent.createChooser(send, Lang.t("Dalintis grojaraščiu", "Share playlist"))) }.onFailure { toast(Lang.t("Nepavyko atidaryti dalinimosi", "Couldn't open sharing")) }
}

internal fun MainActivity.pubRow(pb: PubList) = linkRow(Covers.Art(pb.name, seed = pb.id), pb.name, "${pb.author} · ${stations(pb.count)} · ${followers(pb.followers)}") {
    push(Screen.List(pubPL(pb.id, pb.name)))
}

/** Klausytojų grojaraščiai: populiariausi (daugiausia sekėjų), paieška pavadinime, autoriuje ir stotyse. */
internal fun MainActivity.buildLists(): View {
    val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    col.addView(screenBar(Lang.t("Klausytojų grojaraščiai", "Listener playlists")))
    col.addView(text(14f, p.textDim).apply {
        text = Lang.t("Grojaraščiai, kuriuos RadioZA klausytojai padarė viešus. Savo grojaraštį gali paskelbti jo puslapyje – „Padaryti viešą“.", "Playlists RadioZA listeners have made public. Publish your own from its page – “Make public”.")
        isSingleLine = false; setPadding(dp(16), dp(4), dp(16), dp(10))
    })
    val box = searchField(Lang.t("Ieškoti: pavadinimas, autorius, stotis", "Search: name, author, station"))
    col.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, dp(46)).apply { setMargins(dp(16), 0, dp(16), dp(8)) })
    val listCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    val foot = text(14f, p.textDim).apply { isSingleLine = false; gravity = Gravity.CENTER; setPadding(dp(16), dp(20), dp(16), dp(24)) }
    val scroll = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        addView(LinearLayout(this@buildLists).apply { orientation = LinearLayout.VERTICAL; addView(listCol); addView(foot) })
    }
    col.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
    var gen = 0
    fun load() {
        val q = box.text.toString().trim()
        val my = ++gen
        foot.text = Lang.t("Įkeliama…", "Loading…")
        thread(name = "pub-list", isDaemon = true) {
            val r = Public.list(q, 50)
            h.post {
                if (my != gen) return@post
                listCol.removeAllViews()
                r?.forEach { listCol.addView(pubRow(it)) }
                foot.text = when {
                    r == null -> if (!Network.up) Lang.t("Nėra interneto.", "No internet.") else Lang.t("Nepavyko gauti sąrašo.", "Couldn't load the list.")
                    r.isEmpty() && q.isNotEmpty() -> Lang.t("Nieko nerasta.", "Nothing found.")
                    r.isEmpty() -> Lang.t("Dar niekas nepaskelbė grojaraščio. Būk pirmas – atidaryk savo grojaraštį ir spausk „Padaryti viešą“.", "Nobody has published a playlist yet. Be the first – open your playlist and tap “Make public”.")
                    else -> ""
                }
            }
        }
    }
    val typed = Runnable { load() }
    box.onTyped(h, typed, 450)
    box.setOnEditorActionListener { _, act, _ -> if (act == EditorInfo.IME_ACTION_SEARCH) { hideKeyboard(); h.removeCallbacks(typed); load(); true } else false }
    load()
    screenRefresh = {}
    return col
}
