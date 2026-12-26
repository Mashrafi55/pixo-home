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
            "wall" -> wall(intent.getIntExtra("which", 1))
            "icons" -> Thread { icons() }.start()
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
                show()
            }

            override fun onPause() {
                playing = false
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

    /** Asks the launcher to add a shortcut whose id has awkward characters in it. */
    private fun pin() {
        val s = android.content.pm.ShortcutInfo.Builder(this, "a b\nc=1#/2")
            .setShortLabel("Demo page")
            .setIcon(android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_compass))
            .setIntent(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://example.com")))
            .build()
        getSystemService(android.content.pm.ShortcutManager::class.java).requestPinShortcut(s, null)
    }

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
    }
}
