package org.retrolauncher

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle

/**
 * Test builds only. Pretends to be a music player ("--es what music") or a
 * download at some percent ("--es what download --ei percent 40"), so the
 * home blocks can be checked without a real player or a real download.
 */
class DemoActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.getStringExtra("what")) {
            "music" -> music()
            "sound" -> sound(intent.getIntExtra("usage", 1), intent.getIntExtra("content", 2))
            "busy" -> busy(400)
            "silence" -> noise?.pause()
            "pause" -> session?.controller?.transportControls?.pause()
            "play" -> session?.controller?.transportControls?.play()
            "next" -> session?.controller?.transportControls?.skipToNext()
            "stop" -> {
                session?.release()
                session = null
            }
            "pin" -> pin()
            "download" -> download(intent.getIntExtra("percent", 40))
            "allow" -> requestPermissions(arrayOf("android.permission.health.WRITE_STEPS"), 1)
            "steps" -> steps(intent.getIntExtra("count", 100).toLong())
            "sizes" -> SizeCheck(application, intent.getBooleanExtra("fonts", false)).start()
            "pages" -> PageCheck.home()?.let { h -> android.os.Handler(mainLooper).postDelayed({ PageCheck(h).start() }, 900) }
            "room" -> PageCheck.home()?.let { RoomCheck(it).run() }
            "walk" -> walk(intent.getBooleanExtra("on", true))
            "names" -> names(intent.getStringExtra("at").orEmpty())
            "wall" -> wall(intent.getIntExtra("which", 1))
            "icons" -> Thread { icons() }.start()
            "day" -> day()
            "scenes" -> scenes()
        }
        finish()
    }

    private fun music() {
        val s = session ?: MediaSession(applicationContext, "demo").also { session = it }
        fun show() {
            val (title, artist) = SONGS[track % SONGS.size]
            s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build())
            s.setPlaybackState(
                PlaybackState.Builder()
                    .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                    .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, 0L, 1f)
                    .build(),
            )
        }
        s.setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                playing = true
                noise?.play()
                show()
            }

            override fun onPause() {
                playing = false
                noise?.pause()
                show()
            }

            override fun onSkipToNext() {
                track++
                show()
            }

            override fun onSkipToPrevious() {
                track = (track + SONGS.size - 1) % SONGS.size
                show()
            }
        })
        playing = true
        show()
        s.isActive = true
    }

    /** Says where the song is, many times a second, as some players do. */
    private fun busy(left: Int) {
        val s = session ?: return
        s.setPlaybackState(PlaybackState.Builder().setActions(PlaybackState.ACTION_PAUSE).setState(PlaybackState.STATE_PLAYING, 200_000L - left * 50, 1f).build())
        if (left > 0) android.os.Handler(mainLooper).postDelayed({ busy(left - 1) }, 50)
    }

    /** A quiet real tone, with a player that answers the headphone buttons: what a player looks like without notification access. */
    private fun sound(usage: Int, content: Int) {
        val rate = 8000
        noise?.release()
        val t = android.media.AudioTrack.Builder()
            .setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(usage).setContentType(content).build())
            .setAudioFormat(android.media.AudioFormat.Builder().setSampleRate(rate).setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT).setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(android.media.AudioTrack.MODE_STATIC).setBufferSizeInBytes(rate * 2).build()
        t.write(ShortArray(rate) { (300 * Math.sin(it * 2 * Math.PI * 220 / rate)).toInt().toShort() }, 0, rate)
        t.setLoopPoints(0, rate, -1)
        t.play()
        noise = t
        if (session == null) music()
    }

    /** Saves every app's icon (whole, front layer, single-colour layer) as pictures, to tune the pixel conversion. */
    private fun icons() {
        val dir = java.io.File(filesDir, "icons")
        dir.deleteRecursively()
        dir.mkdirs()
        val la = getSystemService(android.content.pm.LauncherApps::class.java)
        val size = 192
        fun save(name: String, draw: (android.graphics.Canvas) -> Unit) {
            val b = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            draw(android.graphics.Canvas(b))
            java.io.File(dir, name).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            b.recycle()
        }
        for (info in la.getActivityList(null, android.os.Process.myUserHandle())) {
            val base = info.label.toString().replace(Regex("[^A-Za-z0-9]+"), "_").take(30) + "~" + info.componentName.packageName
            val d = info.getIcon(0) ?: continue
            save("$base~full.png") {
                d.setBounds(0, 0, size, size)
                d.draw(it)
            }
            if (d is android.graphics.drawable.AdaptiveIconDrawable) {
                val ext = size * 3 / 2
                val off = (size - ext) / 2
                d.foreground?.let { fg ->
                    save("$base~fg.png") {
                        fg.setBounds(off, off, off + ext, off + ext)
                        fg.draw(it)
                    }
                }
                d.background?.let { bg ->
                    save("$base~bg.png") {
                        bg.setBounds(off, off, off + ext, off + ext)
                        bg.draw(it)
                    }
                }
                if (android.os.Build.VERSION.SDK_INT >= 33) d.monochrome?.let { m ->
                    save("$base~mono.png") {
                        m.setBounds(off, off, off + ext, off + ext)
                        m.draw(it)
                    }
                }
            }
        }
    }

    /** Fills Screen time and Steps on home with made-up numbers for the pictures: an emulator has no step sensor and no history. */
    private fun day() {
        val main = android.os.Handler(mainLooper)
        main.postDelayed({
            fun find(v: android.view.View): HomeScreen? =
                v as? HomeScreen ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it)) } }
            val home = android.view.inspector.WindowInspector.getGlobalWindowViews().firstNotNullOfOrNull { find(it) } ?: return@postDelayed
            fun part(name: String) = HomeScreen::class.java.getDeclaredField(name).apply { isAccessible = true }.get(home)!!
            Blocks.load(this, true, true) { d ->
                d.usageAllowed = true
                d.screenDays = intArrayOf(182, 145, 210, 168, 121, 156, 134)
                HomeScreen::class.java.getDeclaredMethod("showData", HomeData::class.java).apply { isAccessible = true }.invoke(home, d)
                val tile = part("steps")
                tile.javaClass.getDeclaredField("extra").apply { isAccessible = true }.set(tile, "4.5 km")
                tile.javaClass.declaredMethods.first { it.name == "show" }.apply { isAccessible = true }.invoke(tile, "6,482", "", null)
                (part("progress") as ProgressView).tenths = 6
            }
        }, 1500)
    }

    /** As if the person began or stopped walking ("--es what walk --ez on false"): an emulator has no step sensor. Logs what the cat does. */
    private fun walk(on: Boolean) {
        android.os.Handler(mainLooper).postDelayed({
            val home = PageCheck.home()?.let { a -> HomeActivity::class.java.getDeclaredField("home").apply { isAccessible = true }.get(a) } ?: return@postDelayed
            fun part(name: String) = HomeScreen::class.java.getDeclaredField(name).apply { isAccessible = true }.get(home)!!
            Steps::class.java.getDeclaredField("walking").apply { isAccessible = true }.set(part("walker"), on)
            HomeScreen::class.java.getDeclaredMethod("showSteps").apply { isAccessible = true }.invoke(home)
            android.util.Log.i("Demo", "walking $on: ${(part("pet") as Pet).view.contentDescription}, story at ${Cat.storyAt}")
        }, 1500)
    }

    /** Saves every wallpaper in every colour, as strong as on the lock screen, as small pictures for the README. */
    private fun scenes() {
        val prefs = Prefs(this)
        val was = prefs.colour
        val dir = java.io.File(filesDir, "scenes")
        dir.mkdirs()
        for (colour in PALETTES.keys) {
            prefs.colour = colour
            val ui = Ui(this, prefs)
            for ((name, _) in Scene.ALL) {
                val b = Scene.bitmap(ui, name, 240, 1f)
                java.io.File(dir, "$name-$colour.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        prefs.colour = was
        java.io.File(dir, "done").writeText("")
    }

    /** Asks the launcher to add a shortcut whose id has awkward characters in it. */
    private fun pin() {
        val s = android.content.pm.ShortcutInfo.Builder(this, "a b\nc=1#/2")
            .setShortLabel("Demo page")
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_compass))
            .setIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")))
            .build()
        getSystemService(android.content.pm.ShortcutManager::class.java).requestPinShortcut(s, null)
    }

    /** Writes what the phone's place lookup knows about a position ("--es at 23.79,90.41") to the log. */
    private fun names(at: String) = Thread {
        val (lat, lon) = at.split(",").map { it.toDouble() }
        @Suppress("DEPRECATION")
        for (a in android.location.Geocoder(applicationContext).getFromLocation(lat, lon, 8).orEmpty())
            android.util.Log.i("Names", "$at sub=${a.subLocality} loc=${a.locality} subadmin=${a.subAdminArea} admin=${a.adminArea} feature=${a.featureName} street=${a.thoroughfare}")
    }.start()

    /** Sets a red wallpaper like another app would: home (1), lock screen (2) or both as one (3). */
    private fun wall(which: Int) {
        val b = android.graphics.Bitmap.createBitmap(1080, 2400, android.graphics.Bitmap.Config.ARGB_8888)
        b.eraseColor(android.graphics.Color.RED)
        android.app.WallpaperManager.getInstance(this).setBitmap(b, null, true, which)
    }

    /** Writes steps for the last minutes into Health Connect ("--es what steps --ei count 2000"). */
    @android.annotation.TargetApi(34)
    private fun steps(count: Long) {
        val now = java.time.Instant.now()
        val record = android.health.connect.datatypes.StepsRecord.Builder(android.health.connect.datatypes.Metadata.Builder().build(), now.minusSeconds(5), now, count).build()
        getSystemService(android.health.connect.HealthConnectManager::class.java).insertRecords(listOf(record), mainExecutor, object : android.os.OutcomeReceiver<android.health.connect.InsertRecordsResponse, android.health.connect.HealthConnectException> {
            override fun onResult(result: android.health.connect.InsertRecordsResponse) = Unit.also { android.util.Log.i("Demo", "steps written: $count") }
            override fun onError(error: android.health.connect.HealthConnectException) = Unit.also { android.util.Log.e("Demo", "steps not written", error) }
        })
    }

    private fun download(percent: Int) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("demo", "Demo", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "demo")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("holiday-photos.zip")
            .setContentText("Downloading")
            .setOngoing(true)
            .setProgress(100, percent, false)
            .build()
        if (percent >= 100) nm.cancel(1) else nm.notify(1, n)
    }

    private companion object {
        val SONGS = listOf("Night Drive" to "The Pixels", "Paper Boats" to "Low Tide", "Green Screen" to "Handheld")
        var session: MediaSession? = null
        var playing = false
        var track = 0
        var noise: android.media.AudioTrack? = null
    }
}
