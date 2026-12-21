package lt.radioza.player

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import lt.radioza.RadioLog
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Trumpa stoties nuoroda `https://radioza.lt/<šalis>/<pavadinimas>` (pvz. `/lt/relax-fm-lietuva`) – ją priskiria
 * serveris (`GET /v1/link/<uuid>`, docs/api.md) ir ji nebesikeičia, todėl laikoma ir telefone. Nepavykus –
 * `/s/<uuid>` (serveris nukreipia į trumpą). Kitas serveris priskiria savas nuorodas – [clear].
 */
object Links {
    private lateinit var prefs: SharedPreferences
    private val h = Handler(Looper.getMainLooper())

    fun init(c: Context) { prefs = c.getSharedPreferences("links", Context.MODE_PRIVATE) }

    fun clear() = prefs.edit().clear().apply()

    /** Pilnas stoties adresas; [done] – pagrindinėje gijoje. */
    fun url(uuid: String, done: (String) -> Unit) {
        val base = Relay.web
        prefs.getString(uuid, null)?.let { done(base + it); return }
        if (!Relay.enabled) { done("$base/s/$uuid"); return }
        thread(name = "link", isDaemon = true) {
            val path = try {
                val c = URL("$base/v1/link/$uuid").openConnection() as HttpURLConnection
                c.connectTimeout = 5000
                c.readTimeout = 6000
                Relay.api(c)
                if (c.responseCode != 200) throw Exception("HTTP ${c.responseCode}")
                JSONObject(c.inputStream.bufferedReader().readText()).getString("path")
                    .takeIf { Regex("^/[a-z0-9/-]+$").matches(it) }
                    ?.also { prefs.edit().putString(uuid, it).apply() }
            } catch (t: Throwable) {
                RadioLog.i("LINK", "nuorodos gauti nepavyko: ${t.javaClass.simpleName}")
                null
            }
            h.post { done(base + (path ?: "/s/$uuid")) }
        }
    }
}
