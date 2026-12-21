package lt.radioza.player

import lt.radioza.Lang
import android.content.Context
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import lt.radioza.Changes
import lt.radioza.RadioLog
import lt.radioza.auto.Auto
import lt.radioza.library.Library

/**
 * MediaSession: Android Auto, pranešimo ir užrakinimo ekrano grotuvas, ausinių / vairo / laikrodžio mygtukai.
 * Kuriama pirmą kartą paleidus arba kai prisijungia Android Auto ([token]); atnaujinama kiekvienu [Changes.emit].
 */
object Session {
    private var session: MediaSession? = null
    private var key = ""
    private var queueRef: List<lt.radioza.catalog.Station>? = null

    /** Android Auto naršyklei sesija reikalinga iškart, dar negrojant. */
    fun token(c: Context): MediaSession.Token = ensure(c).sessionToken

    /** Pranešimui (MediaStyle) – tik jei sesija jau yra. */
    fun tokenOrNull(): MediaSession.Token? = session?.sessionToken

    fun ensure(c: Context): MediaSession {
        session?.let { return it }
        val s = MediaSession(c.applicationContext, "AZRadio")
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = Auto.playDefault()
            override fun onPlayFromMediaId(mediaId: String?, e: Bundle?) {
                RadioLog.i("AUTO", "groti $mediaId"); mediaId?.let(Auto::playFromMediaId)
            }
            override fun onPlayFromSearch(query: String?, e: Bundle?) {
                RadioLog.i("AUTO", "balsu / paieška: „$query“"); Auto.playFromSearch(query ?: "")
            }
            override fun onSkipToQueueItem(id: Long) {
                Player.queue.getOrNull(id.toInt())?.let { RadioLog.i("AUTO", "iš eilės: ${it.name}"); Player.select(it) }
            }
            override fun onCustomAction(action: String, e: Bundle?) = Auto.customAction(action)
            override fun onPause() = Player.stop("pauzė (media mygtukas)")
            override fun onStop() = Player.stop("stop (media mygtukas)")
            override fun onSkipToNext() { RadioLog.i("KEY", "Next"); Player.next(+1) }
            override fun onSkipToPrevious() { RadioLog.i("KEY", "Prev"); Player.next(-1) }
        }, Handler(Looper.getMainLooper()))
        s.isActive = true
        session = s
        Changes.add(::update)
        update()
        return s
    }

    private fun update() {
        val ses = session ?: return
        val st = Player.station
        // Kol jungiamasi – „buferizuojama“ (Android Auto rodo sukimąsi), groja – kai girdisi srautas.
        val state = when {
            !Player.playing -> PlaybackState.STATE_STOPPED
            Player.connecting -> PlaybackState.STATE_BUFFERING
            else -> PlaybackState.STATE_PLAYING
        }
        val q = Player.queue
        val k = "${Lang.code}|$state|${st?.uuid}|${st?.url}|${st?.let { Library.isFavorite(it.uuid) }}|${Player.shuffle}|${Player.queueName}|${Live.title}|${System.identityHashCode(q)}"
        if (k == key) return
        key = k
        if (queueRef !== q) {
            queueRef = q
            ses.setQueue(q.mapIndexed { i, s ->
                val d = MediaDescription.Builder().setMediaId("q|${s.uuid}").setTitle(s.name)
                Auto.describe(d, s)
                MediaSession.QueueItem(d.build(), i.toLong())
            })
            ses.setQueueTitle(Player.queueName.ifEmpty { null })
        }
        val b = PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP or
                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                PlaybackState.ACTION_PLAY_FROM_MEDIA_ID or PlaybackState.ACTION_PLAY_FROM_SEARCH or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)
            .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
        Auto.customActions(st).forEach { b.addCustomAction(it) }
        q.indexOfFirst { it.uuid == st?.uuid }.takeIf { it >= 0 }?.let { b.setActiveQueueItemId(it.toLong()) }
        ses.setPlaybackState(b.build())
        val m = MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, st?.name ?: "RadioZA")
        if (st != null) Auto.decorate(m, st)
        ses.setMetadata(m.build())
    }
}
