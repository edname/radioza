package lt.radioza

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper

/**
 * Ar telefonas turi internetą (sistemos patikrintą) ir ar jis mobilus. Pranešimai – iš sistemos
 * (`registerDefaultNetworkCallback`), ne periodinė patikra. Pagrindinėje gijoje kviečiamas [onChange].
 */
object Network {
    /** JVM testuose (be init) laikoma, kad internetas yra. */
    @Volatile var up = true; private set
    @Volatile var metered = false; private set

    /** (dabar yra, prieš tai buvo) – grotuvas jungiasi iš naujo, kai ryšys grįžta. */
    var onChange: ((up: Boolean, wasUp: Boolean) -> Unit)? = null

    private val h by lazy { Handler(Looper.getMainLooper()) }

    fun init(c: Context) {
        val cm = c.getSystemService(ConnectivityManager::class.java) ?: return
        apply(cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }, initial = true)
        cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(n: android.net.Network, caps: NetworkCapabilities) { h.post { apply(caps) } }
            override fun onLost(n: android.net.Network) { h.post { apply(null) } }
        })
    }

    private fun apply(caps: NetworkCapabilities?, initial: Boolean = false) {
        val u = caps != null && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val m = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true
        if (!initial && u == up && m == metered) return
        val was = up
        up = u
        metered = m
        RadioLog.i("NET", if (u) "internetas yra (${if (m) "mobilus" else "Wi-Fi / neribotas"})" else "interneto nėra")
        if (!initial) { onChange?.invoke(u, was); Changes.emit() }
    }
}
