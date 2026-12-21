package lt.radioza.auto

import android.media.browse.MediaBrowser.MediaItem
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import lt.radioza.Changes
import lt.radioza.Lang
import lt.radioza.RadioLog
import lt.radioza.catalog.Catalog
import lt.radioza.player.Session

/** Android Auto ir sistemos „media“ naršyklė. */
class AutoService : MediaBrowserService() {
    /** Kas gali naršyti: Android Auto, sistema (užrakinimo ekranas, Wear), Google asistentas ir mes patys (bandymai). */
    private val allowed = setOf(
        "com.google.android.projection.gearhead", "com.android.systemui", "com.google.android.googlequicksearchbox",
        "com.google.android.carassistant", "com.google.android.wearable.app",
    )

    private val main = Handler(Looper.getMainLooper())

    /** Kalba, kuria paskutinį kartą duotas medis: pasikeitus (programos nustatymas ar sistemos kalba) – perkraunamas. */
    private var lang = Lang.code
    private val onChange: () -> Unit = {
        if (Lang.code != lang) {
            lang = Lang.code
            RadioLog.i("AUTO", "kalba $lang – medis perkraunamas")
            Auto.textFolders.forEach { notifyChildrenChanged(it) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        sessionToken = Session.token(this)
        Changes.add(onChange)
        RadioLog.i("AUTO", "naršyklės servisas paleistas")
    }

    /** Pakeista sistemos kalba (kai programoje – „Automatiškai“). */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        onChange()
    }

    override fun onDestroy() {
        Changes.remove(onChange)
        super.onDestroy()
    }

    override fun onGetRoot(clientPackageName: String, clientUid: Int, rootHints: Bundle?): BrowserRoot? {
        val ok = clientPackageName == packageName || clientPackageName in allowed || clientUid == android.os.Process.SYSTEM_UID
        RadioLog.i("AUTO", "naršyklė: $clientPackageName (uid $clientUid) → ${if (ok) "leista" else "atmesta"}")
        if (!ok) return null
        Catalog.refresh() // savaitinis katalogo atnaujinimas, kaip atidarius ekraną
        return BrowserRoot(Auto.ROOT, Bundle().apply {
            putBoolean(Auto.STYLE_SUPPORTED, true)
            putInt(Auto.STYLE_BROWSABLE, Auto.LIST)
            putInt(Auto.STYLE_PLAYABLE, Auto.LIST)
        })
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        result.detach()
        Auto.io.execute {
            val l = try { Auto.children(parentId) } catch (t: Throwable) { RadioLog.e("AUTO", "medis $parentId", t); emptyList() }
            main.post { result.sendResult(l.toMutableList()) }
        }
    }
}
