package org.retrolauncher

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build

/** Sends a notification's or player's own "open" action. Newer Android wants this said explicitly. */
fun sendOpen(intent: PendingIntent): Boolean = try {
    if (Build.VERSION.SDK_INT >= 34) {
        intent.send(ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle())
    } else intent.send()
    true
} catch (e: PendingIntent.CanceledException) {
    false
}

/**
 * What is playing, from whichever app is playing it, with play, pause, next and previous.
 * Android allows this only for apps with notification access. It listens only between
 * [start] and [stop], which is while the home screen is visible.
 */
class Music(private val ctx: Context, private val onChange: () -> Unit) {
    private val manager = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val me = ComponentName(ctx, NotifyService::class.java)
    private var controller: MediaController? = null
    private var listening = false
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    private val watcher = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onChange()
        override fun onMetadataChanged(metadata: MediaMetadata?) = onChange()
        override fun onSessionDestroyed() = pick(null)
    }

    fun start() {
        if (listening || manager == null || !NotifyService.allowed(ctx)) return
        try {
            manager.addOnActiveSessionsChangedListener(sessions, me)
            listening = true
            pick(manager.getActiveSessions(me))
        } catch (e: SecurityException) {
            // Access was switched off a moment ago.
        }
    }

    fun stop() {
        if (listening) manager?.removeOnActiveSessionsChangedListener(sessions)
        listening = false
        controller?.unregisterCallback(watcher)
        controller = null
    }

    /** Prefers the player that is actually playing; otherwise the most recent one. */
    private fun pick(list: List<MediaController>?) {
        val next = list?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list?.firstOrNull()
        if (next?.sessionToken != controller?.sessionToken) {
            controller?.unregisterCallback(watcher)
            controller = next
            next?.registerCallback(watcher)
        }
        onChange()
    }

    val title: String?
        get() = Logic.oneLine(controller?.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }, 80)
    val artist: String?
        get() = Logic.oneLine(controller?.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) }, 80)
    val playing: Boolean get() = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
    val pkg: String? get() = controller?.packageName

    /** Swiped away on home: hidden until music is started again, or another app starts playing. The music itself goes on. */
    fun hide() {
        val c = controller ?: return
        Hidden.set(c, playing)
        onChange()
    }

    val hidden: Boolean get() = Hidden.covers(controller, playing)

    /** Outlives the home screen, because music may be paused and started again while an app is open. In memory only. */
    private object Hidden {
        private var pkg: String? = null
        private var stopped = false
        private var watched: MediaController? = null
        private val watch = object : MediaController.Callback() {
            override fun onPlaybackStateChanged(state: PlaybackState?) {
                // Loading the next song is not a stop.
                if (state == null || state.state in STOPS) stop()
            }
            override fun onSessionDestroyed() = stop()
        }
        private val STOPS = setOf(PlaybackState.STATE_NONE, PlaybackState.STATE_STOPPED, PlaybackState.STATE_PAUSED, PlaybackState.STATE_ERROR)

        fun set(c: MediaController, playing: Boolean) {
            unwatch()
            pkg = c.packageName
            stopped = !playing
            if (playing) watched = c.also { it.registerCallback(watch) }
        }

        fun covers(c: MediaController?, playing: Boolean): Boolean {
            if (pkg == null || c == null) return false
            if (playing && (stopped || c.packageName != pkg)) {
                unwatch()
                pkg = null
            }
            return pkg == c.packageName
        }

        private fun stop() {
            stopped = true
            unwatch()
        }

        private fun unwatch() {
            watched?.unregisterCallback(watch)
            watched = null
        }
    }

    fun toggle() {
        val c = controller?.transportControls ?: return
        if (playing) c.pause() else c.play()
    }

    fun next() = controller?.transportControls?.skipToNext()

    fun previous() = controller?.transportControls?.skipToPrevious()

    /** Opens the player app. False if it gave no way to do that. */
    fun open(): Boolean = controller?.sessionActivity?.let { sendOpen(it) } ?: false
}
