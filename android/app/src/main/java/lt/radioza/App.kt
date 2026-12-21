package lt.radioza

import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import lt.radioza.auto.Auto
import lt.radioza.catalog.Catalog
import lt.radioza.catalog.RadioBrowser
import lt.radioza.library.Account
import lt.radioza.library.Library
import lt.radioza.library.Playlists
import lt.radioza.player.Player
import lt.radioza.player.Relay
import lt.radioza.ui.Covers
import java.io.File

/** Programos pradžia: žurnalas, tinklas, katalogas, biblioteka, grotuvas, viršeliai, Android Auto – tokia tvarka. */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        RadioLog.init(this)
        Lang.init(this) // prieš viską, kas kuria tekstus (pranešimai, Android Auto medis, ekranai)
        Theme.init(this) // ekrano tema (šviesi / tamsi / kaip telefone) – MainActivity.onCreate
        RadioLog.i("APP", "RadioZA ${version(this)} startavo")
        Network.init(this)
        RadioBrowser.init(File(cacheDir, "world"))
        Relay.init(this)
        lt.radioza.player.Health.init(this)
        lt.radioza.player.Links.init(this)
        Updates.init(this)
        Catalog.init(File(filesDir, "world"))
        Library.init(this)
        Playlists.init(this)
        lt.radioza.library.Public.init(this)
        Account.init(this)
        Player.init(this)
        Covers.init(this)
        Auto.init(this)
    }

    companion object {
        fun version(c: Context): String = try {
            c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "?"
        } catch (_: Exception) {
            "?"
        }
    }
}

/**
 * „Kažkas pasikeitė“ – grotuvo būsena, katalogo atnaujinimas, mėgstamos. Ekranai klauso ir persipiešia.
 * [emit] galima kviesti iš bet kurios gijos – klausytojai kviečiami pagrindinėje.
 */
object Changes {
    private val h = Handler(Looper.getMainLooper())
    private val listeners = mutableListOf<() -> Unit>()

    fun add(l: () -> Unit) { listeners += l }
    fun remove(l: () -> Unit) { listeners -= l }

    fun emit() {
        if (Looper.myLooper() == Looper.getMainLooper()) listeners.toList().forEach { it() } else h.post { emit() }
    }
}
