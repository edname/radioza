package lt.radioza

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Naujos versijos tikrinimas svetainėje `radioza.lt/android/latest.json`.
 *
 * - Fone – [UpdateJob] kas ~3 val. (JobScheduler, kai yra internetas; išlieka po telefono paleidimo iš naujo).
 *   Radus naujesnę – vienas pranešimas tai versijai.
 * - Atidarius programą – patikrinama (ne dažniau kaip kas 5 min.); radus – kortelė pradžios ekrane ir pranešimas.
 * - Paspaudus kortelę ar pranešimą – naršyklėje atsisiuntimo puslapis [PAGE] (versija, kas naujo, dydis, mygtukas).
 *   Pati programa nieko nesisiunčia ir nediegia.
 */
object Updates {
    const val LATEST = BuildConfig.RELAY_BASE + "/android/latest.json"
    const val PAGE = BuildConfig.RELAY_BASE + "/android/"
    // Buvo rečiau (kas 1 val.), ir atidarius programą pranešimas apie naują versiją neatėjo.
    private const val RESUME_EVERY_MS = 5 * 60_000L
    private const val JOB_EVERY_MS = 3 * 3600_000L
    private const val JOB_ID = 2001
    private const val CHANNEL = "updates"
    private const val NOTIFY_ID = 2002

    data class Release(val versionCode: Int, val versionName: String, val url: String, val notes: String)

    /** Iš Google Play įdiegta versija atnaujinama tik per Play (jų politika) – tikrinimo ir pranešimų nėra. */
    val enabled = BuildConfig.STORE != "play"

    /** Naujesnė už įdiegtą versija arba null. */
    @Volatile var available: Release? = null; private set
    @Volatile private var checkedAt = 0L

    private fun prefs(c: Context) = c.getSharedPreferences("radio", Context.MODE_PRIVATE)

    /** Programos pradžioje: foninis tikrinimas suplanuojamas (jei dar ne) ir patikrinama dabar, jei seniai. */
    fun init(c: Context) {
        val js = c.getSystemService(JobScheduler::class.java)
        if (!enabled) { js.cancel(JOB_ID); return }
        // Senesnės versijos suplanavo kas 6 val. – perplanuoti, jei intervalas kitas.
        if (js.getPendingJob(JOB_ID)?.intervalMillis != JOB_EVERY_MS) {
            val r = js.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(c, UpdateJob::class.java))
                    .setPeriodic(JOB_EVERY_MS, 3600_000L)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPersisted(true)
                    .build()
            )
            RadioLog.i("UPDATE", "foninis tikrinimas kas 3 val. ${if (r == JobScheduler.RESULT_SUCCESS) "suplanuotas" else "nepavyko"}")
        }
        check(c)
    }

    /** Atidarius programą (ne dažniau kaip kas 5 min.); [force] – visada. Rezultatas – [available], [Changes] ir pranešimas. */
    fun check(c: Context, force: Boolean = false) {
        if (!enabled) return
        val app = c.applicationContext
        if (available == null) available = prefs(app).getString("update", null)?.let { parse(it) }?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        val now = System.currentTimeMillis()
        if (!force && now - maxOf(checkedAt, prefs(app).getLong("updateCheckedAt", 0)) < RESUME_EVERY_MS) return
        if (!Network.up) return
        checkedAt = now
        thread(name = "updates", isDaemon = true) { fetchNow(app)?.let { notify(app, it) } }
    }

    /** Sinchroniškai: parsisiunčia latest.json, išsaugo, praneša ekranui. Grąžina naujesnę versiją arba null. */
    fun fetchNow(c: Context): Release? {
        val r = fetch() ?: return available
        prefs(c).edit().putString("update", r.second).putLong("updateCheckedAt", System.currentTimeMillis()).apply()
        val newer = r.first.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
        RadioLog.i("UPDATE", "svetainėje ${r.first.versionName} (${r.first.versionCode}), įdiegta ${BuildConfig.VERSION_NAME}" +
            if (newer != null) " – yra naujesnė" else "")
        if (newer != available) { available = newer; Changes.emit() }
        return newer
    }

    /** Atsisiuntimo puslapis naršyklėje (ten mygtukas, versija, kas naujo). */
    fun open(c: Context) {
        RadioLog.i("UPDATE", "atidaromas atsisiuntimo puslapis (${available?.versionName ?: "?"})")
        runCatching {
            c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { RadioLog.e("UPDATE", "naršyklės nėra", it) }
    }

    /** Pranešimas apie naują versiją – vieną kartą kiekvienai versijai (jei leidžiami pranešimai). */
    fun notify(c: Context, r: Release) {
        val p = prefs(c)
        if (p.getInt("updateNotified", 0) >= r.versionCode) return
        if (Build.VERSION.SDK_INT >= 33 &&
            c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, Lang.t("Atnaujinimai", "Updates"), NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, NOTIFY_ID, Intent(Intent.ACTION_VIEW, Uri.parse(PAGE)), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(NOTIFY_ID, Notification.Builder(c, CHANNEL)
            .setSmallIcon(R.drawable.ic_globe)
            .setContentTitle(Lang.t("RadioZA ${r.versionName} – nauja versija", "RadioZA ${r.versionName} – new version"))
            .setContentText(r.notes.ifEmpty { noNotes() })
            .setStyle(Notification.BigTextStyle().bigText(r.notes.ifEmpty { noNotes() }))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
        p.edit().putInt("updateNotified", r.versionCode).apply()
        RadioLog.i("UPDATE", "pranešimas apie ${r.versionName}")
    }

    private fun noNotes() = Lang.t("Paspausk – atsisiųsk ir įdiek ant viršaus (mėgstamos išliks).",
        "Tap to download and install over the current version (your favourites will stay).")

    private fun fetch(): Pair<Release, String>? = try {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.useCaches = false
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().readText().let { t -> parse(t)?.let { it to t } }
        } finally { c.disconnect() }
    } catch (t: Throwable) {
        RadioLog.i("UPDATE", "tikrinti nepavyko: ${t.javaClass.simpleName}"); null
    }

    /** `{"versionCode":17,"versionName":"0.17","url":"https://…apk","notes":"…"}`; tik https adresai. */
    fun parse(json: String): Release? = runCatching {
        val o = JSONObject(json)
        val url = o.getString("url")
        if (!url.startsWith("https://")) return null
        Release(o.getInt("versionCode"), o.getString("versionName"), url, o.optString("notes"))
    }.getOrNull()
}

/** Foninis naujos versijos tikrinimas (JobScheduler, kas ~3 val.). */
class UpdateJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "update-job", isDaemon = true) {
            Updates.fetchNow(applicationContext)?.let { Updates.notify(applicationContext, it) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true
}
