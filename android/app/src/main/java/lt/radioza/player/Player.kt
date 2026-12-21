package lt.radioza.player

import lt.radioza.Lang
import android.content.BroadcastReceiver
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import lt.radioza.Changes
import lt.radioza.Network
import lt.radioza.RadioLog
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.Countries
import lt.radioza.catalog.RadioBrowser
import lt.radioza.catalog.Station
import lt.radioza.catalog.Stream
import lt.radioza.library.Library
import kotlin.concurrent.thread

/**
 * Grotuvas: dabartinė stotis, eilė (⏮ ⏭), srauto jungimas ir pakartotinis jungimasis ([Retry]), garso fokusas.
 * Visa būsena keičiama tik pagrindinėje gijoje; pasikeitus – [Changes.emit] (ekranai, [Session], [PlaybackService]).
 */
object Player {
    private const val S = "PLAYER"
    /** Eilės dydis: šalyje stočių gali būti tūkstančiai (JAV ~11 000). */
    private const val QUEUE_MAX = 300
    /** Iš eilės praleistų neveikiančių stočių riba – kad blogu ryšiu nesuktų ratu per visą sąrašą. */
    private const val MAX_SKIPS = 8
    private const val GIVE_UP_PAUSE_MS = 30_000L

    // SharedPreferences „radio“ raktai – tie patys kaip 0.8–0.14 (vartotojo eilė ir pasirinkimai išlieka).
    private const val P_QUEUE = "worldQueue"
    private const val P_QUEUE_NAME = "worldQueueName"
    private const val P_STATION = "worldStation"
    private const val P_SHUFFLE = "worldShuffle"
    /** Iki 0.18 – rankiniu būdu pasirinktas srautas; nuo 0.19 kokybė automatinė ([Quality]), raktai išvalomi. */
    private const val OLD_P_STREAM = "wstream:"

    private val h = Handler(Looper.getMainLooper())
    @SuppressLint("StaticFieldLeak") // programos kontekstas, ne veikla
    private lateinit var app: Context
    private lateinit var am: AudioManager
    private lateinit var stream: StreamPlayer
    private val prefs get() = app.getSharedPreferences("radio", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ būsena

    var station: Station? = null; private set
    /** Vartotojas nori, kad grotų (▶ paspaustas). */
    var playing = false; private set
    /** Garsas tikrai eina. */
    var audible = false; private set
    val connecting: Boolean get() = playing && !audible
    /** Sąrašas, iš kurio pasirinkta stotis: juo eina ⏮ ⏭. */
    var queue: List<Station> = emptyList(); private set
    /** Grojaraščio, iš kurio eina eilė, pavadinimas („Groja iš …“). */
    var queueName = ""; private set
    /** 🔀: ⏭ – atsitiktinė dar negirdėta stotis, ⏮ – ankstesnė girdėta. */
    var shuffle = false; private set
    /** Būsenos tekstas ekranui (tuščias – viskas gerai). */
    var message = ""; private set

    /** Kuriuo stoties adresu dabar groja ar jungiasi srautas (ir per serverį) – kokybės „pills“. */
    val streamUrl: String? get() = if (stream.state == StreamPlayer.St.IDLE) null else Relay.original(stream.url)

    /** Dabartinė stotis groja prastesne nei geriausia kokybe (strigo – [Quality]). */
    val lowered: Boolean get() = station?.let { st -> Quality.order(st.streams()).firstOrNull()?.url != st.url } ?: false


    // ------------------------------------------------------------------ vidinė būsena

    private val history = ArrayList<String>()
    /** 🔀: iš anksto parinktos kitos stotys (uuid) – kad jas būtų galima paruošti serveryje ([warmQueue]). */
    private val upcoming = ArrayList<String>()
    private var selectGen = 0
    private var clickedUuid: String? = null
    private var skips = 0
    /** Kelintas adresas jungiamas ([urls]); po sėkmės – juo ir liekama. */
    private var streamIndex = 0
    private var failedInRow = 0
    /** Šis pasirinkimas jau grojo – nutrūkus jungiamasi iš naujo prie tos pačios (Retry). */
    private var playedOk = false
    private var playedIndex = 0
    private var retries = 0
    /** Iki kada laukiama prieš kitą bandymą. */
    private var reconnectAt = 0L
    private var focusRequest: AudioFocusRequest? = null
    /** Strigimų laikai (dabartinei stočiai) – [Quality.shouldLower]. */
    private val stalls = ArrayList<Long>()
    /** Stotis → iki kada groti sumažinta kokybe (srauto adresas). */
    private val loweredUntil = HashMap<String, Pair<String, Long>>()

    fun init(c: Context) {
        app = c.applicationContext
        am = app.getSystemService(AudioManager::class.java)
        stream = StreamPlayer(onPlaying = ::onStreamPlaying, onFail = ::onStreamFail, onStall = { stalled("buferis ištuštėjo") })
        shuffle = prefs.getBoolean(P_SHUFFLE, false)
        queue = prefs.getString(P_QUEUE, null)?.let { runCatching { Station.listFromJson(it) }.getOrNull() } ?: emptyList()
        queueName = prefs.getString(P_QUEUE_NAME, "") ?: ""
        station = prefs.getString(P_STATION, null)?.let { runCatching { Station.listFromJson("[$it]").firstOrNull() }.getOrNull() }
        prefs.all.keys.filter { it.startsWith(OLD_P_STREAM) }.takeIf { it.isNotEmpty() }?.let { old ->
            prefs.edit().apply { old.forEach { remove(it) } }.apply()
        }
        Network.onChange = ::onNet
        // Ištraukus ausines ar atsijungus BT – pauzė (kaip kiti grotuvai).
        val noisy = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (playing) stop("ausinės / BT atsijungė") }
        }
        val f = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (android.os.Build.VERSION.SDK_INT >= 33) app.registerReceiver(noisy, f, Context.RECEIVER_NOT_EXPORTED)
        else app.registerReceiver(noisy, f)
        RadioLog.i(S, "pradžia: stotis ${station?.name}, eilė ${queue.size} („$queueName“), 🔀 $shuffle")
    }

    // ------------------------------------------------------------------ veiksmai

    /** ▶ dabartinė stotis. */
    fun play() {
        if (station == null) return
        playing = true
        PlaybackService.start(app)
        Session.ensure(app)
        requestFocus()
        resetTries()
        connect("paleista")
        Live.follow(station?.uuid)
    }

    /** Pasirinktas kitas serveris – grojanti stotis prisijungia iš naujo (per jį arba tiesiai). */
    fun serverChanged() {
        if (!playing) return
        Live.follow(null)
        stream.stop() // connect() veikiančio srauto neliečia
        play()
    }

    fun stop(reason: String = "sustabdyta") {
        cancelReconnect()
        playing = false
        audible = false
        message = ""
        stream.stop()
        Live.follow(null)
        abandonFocus()
        RadioLog.i(S, reason)
        PlaybackService.stop(app)
        changed()
    }

    /** Groti stotį iš dabartinės eilės (Android Auto eilė). */
    fun select(st: Station) = select(st, user = true)

    /**
     * Groti [st]; [from] – sąrašas, kuriame ji rodoma (juo eis ⏮ ⏭), [name] – jo pavadinimas.
     * Eilė – iki 300 stočių: iš eilės – aplink pasirinktą, 🔀 – pasirinkta + atsitiktinės iš viso sąrašo.
     */
    fun playFrom(st: Station, from: List<Station>, name: String = queueName) {
        val all = from.ifEmpty { listOf(st) }
        val q = if (shuffle && all.size > QUEUE_MAX) {
            listOf(st) + all.filter { it.uuid != st.uuid }.shuffled().take(QUEUE_MAX - 1)
        } else {
            val i = all.indexOfFirst { it.uuid == st.uuid }.coerceAtLeast(0)
            val start = (i - 100).coerceIn(0, (all.size - QUEUE_MAX).coerceAtLeast(0))
            all.subList(start, minOf(all.size, start + QUEUE_MAX)).let { l -> if (l.any { it.uuid == st.uuid }) l else listOf(st) + l.take(QUEUE_MAX - 1) }
        }
        queue = q
        queueName = name
        upcoming.clear()
        prefs.edit().putString(P_QUEUE, Station.listToJson(q)).putString(P_QUEUE_NAME, name).apply()
        RadioLog.i(S, "„$name“: ${st.name} (${st.country}, ${st.quality()}) ${st.url}")
        select(st, user = true)
    }

    /** 🎲: atsitiktinė stotis iš [from]; tas sąrašas tampa eile. */
    fun playRandom(from: List<Station>, name: String = queueName) {
        if (from.isEmpty()) return
        val q = from.shuffled().take(QUEUE_MAX)
        playFrom(q[0], q, name)
    }

    fun next(dir: Int) = next(dir, auto = false)

    fun setShuffle(on: Boolean) {
        shuffle = on
        upcoming.clear()
        prefs.edit().putBoolean(P_SHUFFLE, on).apply()
        RadioLog.i(S, if (on) "atsitiktinė tvarka" else "iš eilės")
        changed()
    }

    // ------------------------------------------------------------------ pasirinkimas ir eilė

    /** [user] – vartotojo pasirinkimas (ne automatinis neveikiančios stoties praleidimas). */
    private fun select(st0: Station, user: Boolean) {
        val st = st0.withStream(startStream(st0))
        val my = ++selectGen
        if (RadioBrowser.isPlaylistUrl(st.url)) {
            // .pls / .m3u – tikras srauto adresas viduje (tinklo užklausa – ne pagrindinėje gijoje).
            thread(name = "resolve", isDaemon = true) {
                val u = RadioBrowser.resolve(st.url)
                h.post { if (my == selectGen) apply(st.copy(url = u), user) }
            }
            return
        }
        apply(st, user)
    }

    private fun apply(st: Station, user: Boolean) {
        if (user) skips = 0
        if (history.lastOrNull() != st.uuid) {
            history += st.uuid
            if (history.size > QUEUE_MAX) history.removeAt(0)
        }
        station = st
        stalls.clear()
        prefs.edit().putString(P_STATION, st.toJson().toString()).apply()
        clickedUuid = null
        if (st.variants.isEmpty()) findVariants(st)
        RadioLog.i(S, "pasirinkta: ${st.name} (srautų ${st.urls().size})")
        stream.stop()
        audible = false
        if (!playing) play() else { resetTries(); connect("nauja stotis") }
        Live.follow(st.uuid)
        warmQueue(st)
    }

    /** [auto] – neveikiančios stoties praleidimas (ne vartotojo paspaudimas). */
    private fun next(dir: Int, auto: Boolean) {
        val cur = station ?: return
        val q = queue
        if (q.size < 2) return
        val pick = if (shuffle) {
            if (dir < 0 && history.size > 1) {
                history.removeAt(history.lastIndex)
                val k = history.last()
                q.firstOrNull { it.uuid == k } ?: q.random()
            } else {
                // iš anksto parinkta (ir paruošta serveryje) – jei vis dar eilėje
                val pre = upcoming.removeFirstOrNull()?.let { k -> q.firstOrNull { it.uuid == k } }
                pre ?: randomPick(q, emptySet()) ?: q.random()
            }
        } else {
            val i = q.indexOfFirst { it.uuid == cur.uuid }
            q[((if (i < 0) 0 else i + dir) + q.size) % q.size]
        }
        select(pick, user = !auto)
    }

    // ------------------------------------------------------------------ srautas

    /**
     * Jungimosi adresai: srautai nuo dabartinio ([Station.url]) prastyn ([Quality.order]), kiekvienas – per serverį
     * ([Relay]), tada tiesiai. Serveriui neveikiant (ar HLS) – tiesiai, kaip iki 0.16.
     */
    private fun urls(st: Station): List<String> {
        val q = Quality.order(st.streams())
        val from = q.indexOfFirst { it.url == st.url }.coerceAtLeast(0)
        // Dabartinis ir prastesni, tada (jei jie neveikia) – geresni: sumažinus kokybę prastesnis srautas gali būti negyvas.
        return (q.drop(from) + q.take(from).reversed()).flatMap { listOfNotNull(Relay.streamUrl(st, it.url), it.url) }.distinct()
    }

    /** Geriausias srautas, nebent stotis neseniai strigo ir buvo sumažinta ([Quality.LOWERED_MS]). */
    private fun startStream(st: Station): Stream {
        val q = Quality.order(st.streams())
        val low = loweredUntil[st.uuid]?.takeIf { SystemClock.elapsedRealtime() < it.second }?.first
        return q.firstOrNull { it.url == low } ?: q.first()
    }

    /**
     * Stotis su vienu srautu (mėgstamos, eilė iš senesnio katalogo) – kiti jos srautai ieškomi kataloge, kad būtų
     * kur pereiti neveikiant ar strigus. Startas nelaukia.
     */
    private fun findVariants(st: Station) {
        if (!Catalog.ready) return
        thread(name = "variants", isDaemon = true) {
            val f = runCatching { Catalog.country(st.country.ifEmpty { Countries.NO_COUNTRY }).firstOrNull { it.uuid == st.uuid } }.getOrNull()
            if (f == null || f.variants.size < 2) return@thread
            h.post {
                val cur = station
                if (cur?.uuid == st.uuid && cur.variants.isEmpty()) {
                    station = cur.copy(variants = f.variants)
                    RadioLog.i(S, "„${st.name}“: rasti ${f.variants.size} srautai kataloge")
                }
            }
        }
    }

    /**
     * Garsas strigo (buferis ištuštėjo ar ilgai buferizavo, internetas yra). Jei per 2 min – antrą kartą ir yra
     * prastesnis srautas – pereinama prie jo. true – kokybė sumažinta ir jau jungiamasi.
     */
    private fun stalled(why: String): Boolean {
        val st = station ?: return false
        if (!playing || !Network.up) return false
        val now = SystemClock.elapsedRealtime()
        stalls += now
        stalls.removeAll { now - it > Quality.WINDOW_MS }
        val q = Quality.order(st.streams())
        val i = q.indexOfFirst { it.url == st.url }
        if (!Quality.shouldLower(stalls, now) || i < 0 || i >= q.lastIndex) {
            RadioLog.i(S, "strigo ($why), per 2 min ${stalls.size}×")
            return false
        }
        val lower = q[i + 1]
        RadioLog.i(S, "„${st.name}“ strigo ${stalls.size}× per 2 min – prastesnė kokybė: ${q[i].label()} → ${lower.label()}")
        loweredUntil[st.uuid] = lower.url to now + Quality.LOWERED_MS
        stalls.clear()
        station = st.withStream(lower)
        prefs.edit().putString(P_STATION, station!!.toJson().toString()).apply()
        stream.stop()
        audible = false
        resetTries()
        connect("prastesnė kokybė")
        return true
    }

    private fun connect(why: String) {
        val st = station ?: return
        if (!playing || stream.state != StreamPlayer.St.IDLE) return
        if (SystemClock.elapsedRealtime() < reconnectAt) return // laukiama Retry pauzės
        val urls = urls(st)
        RadioLog.i(S, "$why: ${st.name}")
        stream.start(urls[(streamIndex++) % urls.size])
        changed()
    }

    private fun resetTries() {
        cancelReconnect()
        streamIndex = 0
        failedInRow = 0
        playedOk = false
        playedIndex = 0
        retries = 0
    }

    private val reconnect = Runnable {
        reconnectAt = 0
        connect("jungiamasi iš naujo (#$retries)")
    }

    private fun reconnectIn(ms: Long) {
        h.removeCallbacks(reconnect)
        reconnectAt = SystemClock.elapsedRealtime() + ms
        h.postDelayed(reconnect, ms)
    }

    private fun cancelReconnect() {
        h.removeCallbacks(reconnect)
        reconnectAt = 0
    }

    private fun onStreamPlaying() {
        val st0 = station
        if (!playing || st0 == null) { stream.stop(); return }
        streamIndex = (streamIndex - 1).coerceAtLeast(0) // geras adresas – juo ir liekame
        // Groja kitas srautas nei pradėtas (geresnis neveikė) – stotis rodo tikrai grojantį (kokybė, informacija);
        // urls() nuo šiol prasideda nuo jo.
        val u = Relay.original(stream.url)
        val v = st0.streams().firstOrNull { it.url == u && it.url != st0.url }
        val st = if (v == null) st0 else st0.withStream(v).also {
            station = it
            streamIndex = urls(it).indexOf(stream.url).coerceAtLeast(0)
            RadioLog.i(S, "groja kitas srautas: ${v.label()}")
            // Sumažintas srautas neveikė – neatsiminti jo (kitą kartą vėl nuo geriausio).
            if (loweredUntil[it.uuid]?.first != v.url) loweredUntil.remove(it.uuid)
        }
        if (clickedUuid != st.uuid) {
            clickedUuid = st.uuid
            thread(name = "click", isDaemon = true) { RadioBrowser.click(st.uuid) } // Radio Browser populiarumo statistika
        }
        Library.addRecent(st)
        Health.report(st.uuid, true)
        if (retries > 0) RadioLog.i(S, "vėl groja po $retries pakartotinio jungimosi")
        skips = 0
        failedInRow = 0
        playedOk = true
        playedIndex = streamIndex
        retries = 0
        audible = true
        message = ""
        changed()
    }

    private fun onStreamFail(why: String) {
        val st0 = station ?: return
        if (!playing) return
        audible = false
        // Jau grojo ir nutrūko esant internetui – tai strigimas; antras per 2 min → prastesnis srautas.
        if (playedOk && Network.up && stalled(why)) return
        val st = station ?: st0
        // Dar negrojusi stotis su keliais adresais – iškart kitas (2026-12-03: Power Hit revma 88 kbps nespėdavo,
        // o leviracloud 192 kbps veikia). Grojusi – tuo pačiu adresu: nutrūko ryšys, ne stotis.
        failedInRow++
        val urls = urls(st)
        val n = urls.size
        if (!playedOk && failedInRow < n) {
            RadioLog.i(S, "bandomas kitas srautas (${failedInRow + 1}/$n)")
            connect("kitas srautas")
            return
        }
        failedInRow = 0
        if (!playedOk && Network.up) Health.report(st.uuid, false) // visi srautai nepavyko
        if (playedOk) streamIndex = playedIndex
        val canSkip = Network.up && queue.size > 1 && skips < MAX_SKIPS
        when (val a = Retry.decide(playedOk, retries, Network.up, canSkip)) {
            is Retry.Action.Again -> {
                retries++
                // Per serverį nutrūko visai (telefono atsarga baigėsi): bandymai pakaitomis – serveris, tiesiai, serveris…
                if (Relay.isRelay(urls.getOrNull(playedIndex)) && retries % 2 == 0) streamIndex = playedIndex + 1
                RadioLog.i(S, "„${st.name}“ nutrūko ($why) – ta pati stotis po ${a.delayMs / 1000} s (#$retries)")
                message = if (Network.up) Lang.t("Ryšys sutriko – jungiamasi iš naujo…", "Connection lost – reconnecting…")
                    else Lang.t("Nėra interneto – laukiama ryšio…", "No internet – waiting for a connection…")
                reconnectIn(a.delayMs)
            }
            Retry.Action.Skip -> {
                skips++
                RadioLog.i(S, "„${st.name}“ neveikia ($why) – kita stotis (#$skips)")
                h.post { next(+1, auto = true) }
            }
            Retry.Action.GiveUp -> {
                RadioLog.i(S, "„${st.name}“ neatsako ($why) – vėl po ${GIVE_UP_PAUSE_MS / 1000} s")
                message = Lang.t("Stotis neatsako – netrukus bandysime vėl", "Station isn't responding – we'll try again shortly")
                reconnectIn(GIVE_UP_PAUSE_MS)
            }
        }
        changed()
    }

    /**
     * Eilės šildymas:
     * perjungus stotį serveris pradeda laikyti 3 kitas ir 1 ankstesnę (⏭ ⏭ ⏭ ⏮) – būtent tą srautą,
     * kurį [startStream] pasirinktų, kitaip serveris šildytų ne tą kokybę. Su 🔀 kita stotis nežinoma – nešildoma.
     * Telefonas papildomų duomenų nenaudoja: ruošia serveris.
     */
    private var warmedFor = ""
    private var warmedAt = 0L
    private fun warmQueue(st: Station) {
        val q = queue
        val i = q.indexOfFirst { it.uuid == st.uuid }
        if (i < 0 || q.size < 2 || !Relay.enabled) return
        val now = SystemClock.elapsedRealtime()
        if (warmedFor == st.uuid && now - warmedAt < 60_000) return
        warmedFor = st.uuid
        warmedAt = now
        val picks = if (shuffle) {
            // 🔀: kitos 3 parenkamos jau dabar (next() jas ir gros), atgal – ankstesnė iš istorijos
            upcoming.removeAll { k -> k == st.uuid || q.none { it.uuid == k } }
            while (upcoming.size < 3) {
                val p = randomPick(q, upcoming.toSet() + st.uuid) ?: break
                if (p.uuid == st.uuid || p.uuid in upcoming) break
                upcoming += p.uuid
            }
            val back = history.getOrNull(history.size - 2)
            (upcoming + listOfNotNull(back)).mapNotNull { k -> q.firstOrNull { it.uuid == k } }
        } else {
            listOf(1, 2, 3, -1).map { q[(i + it + q.size) % q.size] }
        }.filter { it.uuid != st.uuid }.distinctBy { it.uuid }
        Relay.warm(picks.mapNotNull { s -> relayVariant(s)?.let { s.uuid to it } })
    }

    /** 🔀 atsitiktinė stotis: ne iš neseniai grotų (iki 100) ir ne iš [skip]. */
    private fun randomPick(q: List<Station>, skip: Set<String>): Station? {
        val recent = history.takeLast(minOf(q.size - 1, 100)).toSet() + skip
        return q.filter { it.uuid !in recent }.ifEmpty { q.filter { it.uuid !in skip }.ifEmpty { q } }.randomOrNull()
    }

    /** Srautas, kurį per serverį bandytume pirmą: [startStream] arba, jei jis HLS, kitas tinkamas. */
    private fun relayVariant(st: Station): String? {
        val q = Quality.order(st.streams())
        val from = q.indexOf(startStream(st)).coerceAtLeast(0)
        return (q.drop(from) + q.take(from).reversed()).firstOrNull { Relay.streamUrl(st, it.url) != null }?.url
    }

    /**
     * Ryšys grįžo – nelaukti likusios pauzės, jungtis iškart (jei garsas jau dingęs). Jei dar groja iš atsargos
     * per serverį – naujas ryšys nuo to paties baito (senas, pvz. Wi-Fi, gali „kabėti“ iki laiko ribos).
     */
    private fun onNet(up: Boolean, wasUp: Boolean) {
        if (playing && up && audible) { stream.kick(); return }
        if (!playing || !up || wasUp || audible) return
        RadioLog.i(S, "tinklas grįžo – jungiamasi iškart")
        cancelReconnect()
        stream.stop()
        connect("tinklas grįžo")
    }

    // ------------------------------------------------------------------ garso fokusas

    private val focusListener = AudioManager.OnAudioFocusChangeListener { c ->
        when (c) {
            AudioManager.AUDIOFOCUS_GAIN -> stream.setDuck(1f)
            // Pokalbio ar balso pranešimo metu – tyla, srautas lieka prijungtas; navigacijos pranešimas – tyliau.
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> stream.setDuck(0f)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> stream.setDuck(0.3f)
            AudioManager.AUDIOFOCUS_LOSS -> h.post { stop("kita programa paėmė garsą") }
        }
        RadioLog.i("FOCUS", "pokytis $c")
    }

    private fun requestFocus() {
        val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setOnAudioFocusChangeListener(focusListener, h)
            .setWillPauseWhenDucked(false)
            .build().also { focusRequest = it }
        RadioLog.i("FOCUS", "užklausa → ${am.requestAudioFocus(req)}")
    }

    private fun abandonFocus() {
        focusRequest?.let { am.abandonAudioFocusRequest(it) }
    }

    private fun changed() = Changes.emit()
}
