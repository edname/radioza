package lt.radioza.auto

import android.app.Activity
import android.content.ComponentName
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.os.Bundle
import android.util.Log

/**
 * Android Auto imitacija bandymams (tik debug): jungiasi prie [AutoService] kaip Android Auto ir išveda medį į logcat
 * (žyma AUTOPROBE). Pvz.:
 *   adb shell am start -n lt.androidaz.worldradio/lt.radioza.auto.AutoProbeActivity --es node root
 *   … --es play "fav|<uuid>" | --es voice "lietuva" | --es action fav
 */
class AutoProbeActivity : Activity() {
    private lateinit var browser: MediaBrowser
    private val T = "AUTOPROBE"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        browser = MediaBrowser(this, ComponentName(this, AutoService::class.java), object : MediaBrowser.ConnectionCallback() {
            override fun onConnected() {
                Log.i(T, "prisijungta, šaknis ${browser.root}, extras ${browser.extras?.keySet()?.joinToString { "$it=${browser.extras?.get(it)}" }}")
                run(MediaController(this@AutoProbeActivity, browser.sessionToken))
            }
            override fun onConnectionFailed() { Log.i(T, "nepavyko prisijungti"); finish() }
        }, null)
        browser.connect()
    }

    private fun item(i: MediaBrowser.MediaItem) = "${if (i.isPlayable) "▶" else "📁"} ${i.mediaId} | ${i.description.title} | " +
        "${i.description.subtitle} | ${i.description.iconUri} | ${i.description.extras?.keySet()?.joinToString { "$it=${i.description.extras?.get(it)}" }}"

    private fun run(mc: MediaController) {
        val x = intent
        when {
            x.hasExtra("play") -> { mc.transportControls.playFromMediaId(x.getStringExtra("play"), null); done(mc) }
            x.hasExtra("voice") -> { mc.transportControls.playFromSearch(x.getStringExtra("voice"), null); done(mc) }
            x.hasExtra("action") -> { mc.transportControls.sendCustomAction(x.getStringExtra("action")!!, null); done(mc) }
            else -> {
                val node = x.getStringExtra("node") ?: browser.root
                browser.subscribe(node, object : MediaBrowser.SubscriptionCallback() {
                    override fun onChildrenLoaded(p: String, items: MutableList<MediaBrowser.MediaItem>) {
                        Log.i(T, "$p: ${items.size}"); items.take(40).forEach { Log.i(T, "  " + item(it)) }
                        browser.unsubscribe(p); finish()
                    }
                    override fun onError(p: String) { Log.i(T, "klaida $p"); finish() }
                })
            }
        }
    }

    /** Po veiksmo – grotuvo būsena po 4 s. */
    private fun done(mc: MediaController) {
        window.decorView.postDelayed({
            val m = mc.metadata
            Log.i(T, "būsena ${mc.playbackState?.state} veiksmai ${mc.playbackState?.customActions?.joinToString { "${it.action}:${it.name}" }} " +
                "eilė ${mc.queue?.size} „${mc.queueTitle}“ aktyvi ${mc.playbackState?.activeQueueItemId}")
            Log.i(T, "metaduomenys: ${m?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE)} | " +
                "${m?.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST)} | ${m?.getString(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART_URI)}")
            finish()
        }, 4000)
    }

    override fun onDestroy() { browser.disconnect(); super.onDestroy() }
}
