package org.retrolauncher

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.ComponentName
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlin.concurrent.thread

/** An app's small notification icon, for the top strip. */
class BarIcon(val id: String, val icon: Icon)

/** One notification as the launcher shows it. [tenths] is download-style progress from 0 to 10, or -1 for none. */
class Alert(
    val key: String,
    val pkg: String,
    val title: String,
    val text: String,
    val tenths: Int,
    val clearable: Boolean,
    val time: Long,
    val intent: PendingIntent?,
    /** Already looked at: opened from the launcher, or shown in the full list. Kept off the home screen. */
    val seen: Boolean,
) {
    /** What is visible of it; used to tell whether anything on screen needs to change. */
    val sig: String get() = "$key|$title|$text|$tenths|$seen"
}

/**
 * Reads waiting notifications: for the numbers on home icons, the Notifications
 * block, and (through the same permission) the music block. Android only starts
 * this when the person switches on "notification access" for the launcher in
 * Settings; until then it does not exist.
 *
 * Everything is kept in memory only. Nothing is written to storage and nothing
 * is sent anywhere.
 */
class NotifyService : NotificationListenerService() {
    private val settle = Logic.Settle(700, 3000)
    private val later = Handler(Looper.getMainLooper())

    override fun onListenerConnected() {
        live = this
        recount()
    }

    override fun onListenerDisconnected() {
        live = null
        val had = bubbles
        bubbles = false
        publish(emptyMap(), emptyList(), emptyList(), had)
    }

    override fun onDestroy() {
        live = null
        later.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // A notification that changes (a new message in the same chat) counts as new again.
        // Progress bars update constantly, so those stay as they were.
        // The same text posted again is not news.
        if (sbn != null && !sbn.isOngoing && sigs.put(sbn.key, sig(sbn)) != sig(sbn)) {
            seen.remove(sbn.key)
            hidden.remove(sbn.key)
        }
        recount()
        PhoneWall.glance(applicationContext)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) = recount()

    /** Every waiting notification's key for one app, including ones the list leaves out but the icon number counts. */
    private fun allKeys(pkg: String?): List<String> = try {
        activeNotifications.filter { pkg == null || it.packageName == pkg }.map { it.key }
    } catch (e: RuntimeException) {
        emptyList()
    }

    private fun recount() {
        val list = try {
            activeNotifications
        } catch (e: RuntimeException) {
            null
        }
        val open = list.orEmpty().any { it.notification.flags and Notification.FLAG_BUBBLE != 0 }
        val bubblesChanged = open != bubbles
        bubbles = open
        val seen_ = ArrayList<Pair<String, Boolean>>()
        val shown = ArrayList<Alert>()
        val keys = list.orEmpty().map { it.key }.toSet()
        seen.retainAll(keys)
        hidden.retainAll(keys)
        sigs.keys.retainAll(keys)
        bubbleKeys = list.orEmpty().filter { it.notification.flags and Notification.FLAG_BUBBLE != 0 }.map { it.key }.toSet()
        val (ready, wait) = settle.check(keys, SystemClock.elapsedRealtime())
        later.removeCallbacksAndMessages(null)
        if (wait >= 0) later.postDelayed({ if (live === this) recount() }, wait + 10)
        val icons = ArrayList<BarIcon>()
        val rank = Ranking()
        val ranks = try { currentRanking } catch (e: RuntimeException) { null }
        val quietApps = Logic.quietApps(Prefs(this).pausedApps)
        for (n in list.orEmpty()) {
            val note = n.notification
            val x = note.extras
            // A paused app is kept off home. What is going on right now (a call, an alarm, music, a download, an open bubble) still shows.
            if (n.packageName in quietApps && !n.isOngoing && note.flags and Notification.FLAG_BUBBLE == 0 &&
                note.category != Notification.CATEGORY_CALL && note.category != Notification.CATEGORY_ALARM) continue
            val summary = note.flags and Notification.FLAG_GROUP_SUMMARY != 0
            if (n.key !in sigs) sigs[n.key] = sig(n)
            if (n.key !in ready) continue
            // A chat that is open as a bubble keeps its notification after it was read; Android marks it as not to be shown.
            val read = n.key in hidden || (Build.VERSION.SDK_INT >= 29 && note.bubbleMetadata?.isNotificationSuppressed == true)
            val media = note.category == Notification.CATEGORY_TRANSPORT || x.containsKey(Notification.EXTRA_MEDIA_SESSION)
            // The small icons for the top strip: like Android's own bar, without the least important ones.
            val quiet = ranks?.getRanking(n.key, rank) == true && rank.importance <= NotificationManager.IMPORTANCE_MIN
            // A group's own entry says nothing new when its messages are here too.
            val cover = summary && list.orEmpty().any { it.key != n.key && it.groupKey == n.groupKey }
            if (!cover && !read && !quiet && !media && (n.key !in seen || !n.isClearable)) note.smallIcon?.let { icon ->
                val id = n.packageName + "|" + if (Build.VERSION.SDK_INT >= 28 && icon.type == Icon.TYPE_RESOURCE) icon.resId else 0
                if (icons.none { it.id == id }) icons.add(BarIcon(id, icon))
            }
            // For the icon numbers, skip things that are not "waiting for you": players, downloads, group summary lines.
            seen_.add(n.packageName to (n.isOngoing || !n.isClearable || summary || read || n.key in seen))
            if (summary || read) continue
            // Music has its own block, so player notifications are left out of the list.
            if (media) continue
            val max = x.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
            val tenths = when {
                max > 0 -> (x.getInt(Notification.EXTRA_PROGRESS, 0) * 10L / max).toInt().coerceIn(0, 10)
                x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) -> 0
                else -> -1
            }
            // Of the permanent ones, only those with a progress bar (downloads, uploads) are worth showing.
            if (n.isOngoing && tenths < 0) continue
            // Some apps put everything in one of the two lines; show whatever there is (the row falls back to the app's name).
            val title = Logic.oneLine((x.getCharSequence(Notification.EXTRA_TITLE) ?: x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))?.toString(), 80) ?: ""
            val text = Logic.oneLine((x.getCharSequence(Notification.EXTRA_TEXT) ?: x.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString(), 160) ?: ""
            shown.add(Alert(n.key, n.packageName, title, text, tenths, n.isClearable, n.postTime, note.contentIntent, n.key in seen))
        }
        shown.sortByDescending { it.time }
        publish(Logic.countBadges(seen_, packageName), shown.take(MAX_ALERTS), icons, bubblesChanged)
    }

    private fun sig(n: StatusBarNotification): String {
        val x = n.notification.extras
        return "${x.getCharSequence(Notification.EXTRA_TITLE)}|${x.getCharSequence(Notification.EXTRA_TEXT)}|${x.getCharSequence(Notification.EXTRA_BIG_TEXT)}"
    }

    private fun publish(nextCounts: Map<String, Int>, nextAlerts: List<Alert>, nextIcons: List<BarIcon>, force: Boolean = false) {
        // Most updates change nothing visible (progress moves in tenths), so nothing is redrawn for them.
        if (!force && nextCounts == counts && nextAlerts.map { it.sig } == alerts.map { it.sig } && nextIcons.map { it.id } == icons.map { it.id }) return
        counts = nextCounts
        alerts = nextAlerts
        icons = nextIcons
        onChange?.invoke()
    }

    companion object {
        private const val MAX_ALERTS = 30

        // Set only while Android has the service connected, and cleared when it disconnects.
        @SuppressLint("StaticFieldLeak")
        private var live: NotifyService? = null

        /** Package name to number of waiting notifications. Empty when access is off. */
        @Volatile var counts: Map<String, Int> = emptyMap()
            private set

        /** Notifications to show, newest first. Empty when access is off. */
        @Volatile var alerts: List<Alert> = emptyList()
            private set

        /** One icon per app for the top strip, most important first. */
        @Volatile var icons: List<BarIcon> = emptyList()
            private set

        /** True while a chat bubble (Messenger and others) is open. */
        @Volatile var bubbles = false
            private set

        /** Set by the launcher while it is visible. Called on the main thread. */
        var onChange: (() -> Unit)? = null

        fun allowed(ctx: Context): Boolean {
            val on = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            val me = ComponentName(ctx, NotifyService::class.java)
            return on.split(':').any { ComponentName.unflattenFromString(it) == me }
        }

        /** Keys of notifications the person has already looked at. In memory only. */
        private val seen = HashSet<String>()
        /** Swiped away here, but still held by an open chat bubble. */
        private val hidden = HashSet<String>()
        /** What each one said last. In memory only. */
        private val sigs = HashMap<String, String>()
        private var bubbleKeys: Set<String> = emptySet()
        private val main = Handler(Looper.getMainLooper())

        /**
         * Counts notifications as looked at when their app was on screen after they arrived, however it was
         * opened. Needs the usage access that the screen time block uses; without it nothing happens here.
         */
        fun checkOpened(ctx: Context) {
            live?.recount()
            val waiting = alerts.filter { !it.seen && it.clearable }
            val since = waiting.minOfOrNull { it.time } ?: return
            val app = ctx.applicationContext
            thread {
                val last = HashMap<String, Long>()
                try {
                    val now = System.currentTimeMillis()
                    val events = (app.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager).queryEvents(maxOf(since, now - 24 * 3600_000L), now)
                    val e = UsageEvents.Event()
                    while (events != null && events.getNextEvent(e)) {
                        // 1: a screen of the app came to the front, 2: it left the front.
                        if (e.eventType == 1 || e.eventType == 2) last[e.packageName] = e.timeStamp
                    }
                } catch (e: RuntimeException) {
                }
                val done = waiting.filter { (last[it.pkg] ?: 0) > it.time }.map { it.key }
                if (done.isNotEmpty()) main.post {
                    seen.addAll(done)
                    live?.recount()
                }
            }
        }

        /** Marks an app's notifications (or all of them, with null) as looked at, so home stops showing them. */
        fun markSeen(pkg: String?) {
            for (a in alerts) if (pkg == null || a.pkg == pkg) seen.add(a.key)
            live?.allKeys(pkg)?.let { seen.addAll(it) }
            live?.recount()
        }

        /** An app was paused or unpaused: what may be shown has changed. */
        fun pausesChanged() {
            live?.recount()
        }

        fun dismiss(key: String) {
            // Removing a bubble's notification would close the chat bubble too, so that one is only hidden.
            if (key in bubbleKeys) {
                hidden.add(key)
                live?.recount()
                return
            }
            try {
                live?.cancelNotification(key)
            } catch (e: RuntimeException) {
            }
        }

        fun dismissAll() {
            for (a in alerts) if (a.clearable) dismiss(a.key)
        }
    }
}
