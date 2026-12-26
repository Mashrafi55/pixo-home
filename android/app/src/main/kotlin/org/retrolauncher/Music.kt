package org.retrolauncher

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent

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
 * Android tells this only to apps with notification access; without it, [Sound] says what can be known.
 * It listens only between [start] and [stop], which is while the home screen is visible.
 */
class Music(private val ctx: Context, private val onChange: () -> Unit) {
    private val manager = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val me = ComponentName(ctx, NotifyService::class.java)
    private var controller: MediaController? = null
    private var listening = false
    private val sound = Sound(ctx) { onChange() }
    /** With notification access: the song names of every player. */
    var access = false
        private set
    private val sessions = MediaSessionManager.OnActiveSessionsChangedListener { pick(it) }
    private val watcher = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = onChange()
        override fun onMetadataChanged(metadata: MediaMetadata?) = onChange()
        override fun onSessionDestroyed() = pick(null)
    }

    fun start() {
        access = manager != null && NotifyService.allowed(ctx)
        if (!access) return sound.start()
        if (listening || manager == null) return
        try {
            manager.addOnActiveSessionsChangedListener(sessions, me)
            listening = true
            pick(manager.getActiveSessions(me))
        } catch (e: SecurityException) {
            // Access was switched off a moment ago.
        }
    }

    fun stop() {
        sound.stop()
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
        get() = if (!access) sound.song?.title else Logic.oneLine(controller?.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_TITLE) ?: it.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) }, 80)
    val artist: String?
        get() = if (!access) sound.song?.artist else Logic.oneLine(controller?.metadata?.let { it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) }, 80)
    val playing: Boolean get() = if (access) controller?.playbackState?.state == PlaybackState.STATE_PLAYING else sound.playing
    val pkg: String? get() = if (access) controller?.packageName else sound.song?.pkg
    /** Whether home has something to show. */
    val there: Boolean get() = if (access) title != null && !hidden else sound.there

    /** Swiped away on home: hidden until music is started again, or another app starts playing. The music itself goes on. */
    fun hide() {
        if (!access) return sound.hide()
        val c = controller ?: return
        Hidden.set(c, playing)
        onChange()
    }

    private val hidden: Boolean get() = Hidden.covers(controller, playing)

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
        if (!access) return sound.toggle()
        val c = controller?.transportControls ?: return
        if (playing) c.pause() else c.play()
    }

    fun next() {
        if (access) controller?.transportControls?.skipToNext() else sound.press(KeyEvent.KEYCODE_MEDIA_NEXT)
    }

    fun previous() {
        if (access) controller?.transportControls?.skipToPrevious() else sound.press(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    /** Opens the player app. False if it gave no way to do that. */
    fun open(): Boolean = controller?.sessionActivity?.let { sendOpen(it) } ?: false
}

/**
 * Music without any permission. Android tells every app that music is playing, but not which song or which player.
 * The buttons send the same signals as the ones on headphones. A few players, Spotify among them, tell other apps the
 * name of the song themselves; [Songs] listens to that.
 */
private class Sound(ctx: Context, private val onChange: () -> Unit) {
    private val app = ctx.applicationContext
    private val audio = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var listening = false
    private val watcher = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = heard(music(configs))
    }
    /** Between two songs it is silent for a moment; that is not a pause. */
    private var waits = false
    private val quiet = Runnable {
        waits = false
        stopped()
        onChange()
    }
    /** After a button: what did the player really do? */
    private val check = Runnable { heard(music(audio?.activePlaybackConfigurations)) }

    val playing: Boolean get() = Now.playing
    val song: Song? get() = Songs.last?.takeIf { it.fits(Now.playing, SystemClock.elapsedRealtime()) }
    val there: Boolean get() = !Now.hidden && (Now.playing || Now.stoppedAt.let { it > 0 && SystemClock.elapsedRealtime() - it < KEEP_MS })

    private fun music(configs: List<AudioPlaybackConfiguration>?) = configs.orEmpty().any { Logic.isMusic(it.audioAttributes.usage, it.audioAttributes.contentType) }

    fun start() {
        if (listening || audio == null) return
        listening = true
        Songs.listen(app, onChange)
        audio.registerAudioPlaybackCallback(watcher, main)
        // The one who starts this looks at it right after.
        val on = music(audio.activePlaybackConfigurations)
        if (on && !Now.playing) {
            Now.playing = true
            Now.hidden = false
        } else if (!on && Now.playing) stopped()
    }

    fun stop() {
        if (!listening) return
        listening = false
        Songs.told = null // nothing here may hold on to an old home
        audio?.unregisterAudioPlaybackCallback(watcher)
        calm()
        main.removeCallbacks(check)
    }

    private fun calm() {
        main.removeCallbacks(quiet)
        waits = false
    }

    private fun heard(on: Boolean) {
        if (!on) {
            if (Now.playing && !waits) waits = main.postDelayed(quiet, GAP_MS)
            return
        }
        calm()
        if (Now.playing) return
        Now.playing = true
        Now.hidden = false
        onChange()
    }

    private fun stopped() {
        Now.playing = false
        Now.stoppedAt = SystemClock.elapsedRealtime()
        // The song that was heard last came from another player than the one that told its name.
        if (Songs.last?.let { !it.playing && Now.stoppedAt - it.at > SAME_MS } == true) Songs.last = null
    }

    /** Swiped away: hidden until music stops and starts again. The music itself goes on. */
    fun hide() {
        Now.hidden = true
        onChange()
    }

    fun toggle() {
        val was = Now.playing
        press(if (was) KeyEvent.KEYCODE_MEDIA_PAUSE else KeyEvent.KEYCODE_MEDIA_PLAY)
        // The button answers at once; [check] puts it right if the player did not.
        calm()
        if (was) stopped() else Now.playing = true
        onChange()
        main.removeCallbacks(check)
        main.postDelayed(check, if (was) 1500 else 4000)
    }

    fun press(key: Int) {
        val now = SystemClock.uptimeMillis()
        for (action in intArrayOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) audio?.dispatchMediaKeyEvent(KeyEvent(now, now, action, key, 0))
    }

    /** Outlives the home screen, like [Songs]. In memory only. */
    private object Now {
        var playing = false
        var stoppedAt = 0L
        var hidden = false
    }

    private companion object {
        const val GAP_MS = 1200L
        const val SAME_MS = 5000L
        const val KEEP_MS = 10 * 60_000L
    }
}

/** What a player told about its song. [ends] is when it must be over, so that an old name never stays; [at] when this came. */
class Song(val title: String, val artist: String?, val pkg: String?, val playing: Boolean, val length: Long, val ends: Long, val at: Long) {
    /** Whether this can be what is heard now. A paused song is not the one that plays. */
    fun fits(playingNow: Boolean, now: Long): Boolean = if (playing) now <= ends else !playingNow
}

/**
 * The song messages some players send to every app on the phone. Heard for as long as the launcher runs, because the song
 * may change while another app is open; that is one short message for a song.
 */
private object Songs : BroadcastReceiver() {
    var last: Song? = null
    private var on = false
    var told: (() -> Unit)? = null

    fun listen(app: Context, onSong: () -> Unit) {
        told = onSong
        if (on) return
        on = true
        val filter = IntentFilter()
        for (from in listOf("com.spotify.music.", "com.android.music.")) for (what in listOf("metadatachanged", "playbackstatechanged", "metachanged", "playstatechanged")) filter.addAction(from + what)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(this, filter, Context.RECEIVER_EXPORTED) else app.registerReceiver(this, filter)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        // Any app can send this, so it is only ever shown as text.
        val x = try {
            intent.extras?.apply { size() }
        } catch (e: RuntimeException) {
            null
        } ?: return
        @Suppress("DEPRECATION")
        fun number(key: String) = (x.get(key) as? Number)?.toLong()
        @Suppress("DEPRECATION")
        last = Logic.song(
            last, x.get("track") as? String, x.get("artist") as? String, if (intent.action.orEmpty().startsWith("com.spotify.")) "com.spotify.music" else null,
            x.get("playing") as? Boolean, number("length") ?: number("duration"), number("playbackPosition") ?: number("position"), SystemClock.elapsedRealtime(),
        )
        told?.invoke()
    }
}
