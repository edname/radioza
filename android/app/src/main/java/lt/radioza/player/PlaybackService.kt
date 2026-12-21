package lt.radioza.player

import lt.radioza.Lang
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import lt.radioza.Changes
import lt.radioza.R
import lt.radioza.RadioLog

/**
 * Foreground servisas, kol groja: procesas lieka gyvas, grotuvo pranešimas (užrakinimo ekranas, ⏮ ⏹ ⏭),
 * CPU ir Wi-Fi neužmiega užrakintu ekranu (srautas nenutrūksta).
 */
class PlaybackService : Service() {
    companion object {
        private const val CHANNEL = "radio"
        private const val ID = 1
        private const val ACT_PREV = "prev"
        private const val ACT_NEXT = "next"
        private const val ACT_STOP = "stop"
        @Volatile private var running = false

        fun start(c: Context) {
            if (running) return
            try {
                c.startForegroundService(Intent(c, PlaybackService::class.java))
            } catch (t: Throwable) {
                RadioLog.e("SVC", "paleisti nepavyko", t)
            }
        }

        fun stop(c: Context) {
            if (running) c.stopService(Intent(c, PlaybackService::class.java))
        }
    }

    private var lastText = ""
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val onChange: () -> Unit = ::update

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) {
            running = true
            lastText = text()
            startForeground(ID, build())
            lock()
            Changes.add(onChange)
        }
        when (intent?.action) {
            ACT_PREV -> Player.next(-1)
            ACT_NEXT -> Player.next(+1)
            ACT_STOP -> Player.stop("stop (pranešimas)")
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        Changes.remove(onChange)
        unlock()
        running = false
        super.onDestroy()
    }

    private fun text() = "${Lang.code}|${Player.station?.name}|${Player.station?.info()}|${Live.title}"

    // Grotuvo (MediaSession) pranešimui Android 13+ POST_NOTIFICATIONS nebūtinas; ekranas jo vis tiek paprašo.
    @SuppressLint("MissingPermission")
    private fun update() {
        if (!running) return
        val t = text()
        if (t == lastText) return
        lastText = t
        getSystemService(NotificationManager::class.java).notify(ID, build())
    }

    private fun build(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, Lang.t("Radijas", "Radio"), NotificationManager.IMPORTANCE_LOW))
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: Intent()
        fun act(icon: Int, title: String, a: String, req: Int) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), title,
            PendingIntent.getService(this, req, Intent(this, PlaybackService::class.java).setAction(a), PendingIntent.FLAG_IMMUTABLE)).build()
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_globe)
            .setContentIntent(PendingIntent.getActivity(this, 0, launch, PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .setContentTitle(Player.station?.name ?: "RadioZA")
            .setContentText(Live.title.ifEmpty { Player.station?.info() ?: "" })
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(act(R.drawable.ic_skip_back, Lang.t("Ankstesnė", "Previous"), ACT_PREV, 1))
            .addAction(act(R.drawable.ic_square_filled, Lang.t("Stabdyti", "Stop"), ACT_STOP, 2))
            .addAction(act(R.drawable.ic_skip_forward, Lang.t("Kita", "Next"), ACT_NEXT, 3))
            .setStyle(Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
                .also { st -> Session.tokenOrNull()?.let { st.setMediaSession(it) } })
            .build()
    }

    @Suppress("DEPRECATION")
    private fun lock() {
        try {
            wake = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AZRadio:play").apply { setReferenceCounted(false); acquire(12 * 3600_000L) }
            wifi = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AZRadio:play").apply { setReferenceCounted(false); acquire() }
        } catch (t: Throwable) {
            RadioLog.e("SVC", "užraktai", t)
        }
    }

    private fun unlock() {
        try { wake?.release(); wifi?.release() } catch (_: Throwable) {}
        wake = null; wifi = null
    }
}
