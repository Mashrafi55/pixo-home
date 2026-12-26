package org.retrolauncher

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.provider.MediaStore
import android.provider.Telephony
import android.telecom.TelecomManager
import java.text.Collator

class AppEntry(
    val label: String,
    val component: ComponentName,
    val user: UserHandle,
    /** Name of a hand-drawn icon, or null for a letter tile. */
    val icon: String?,
    val key: String,
    /** Changes when the app is updated: Android gives every install a new folder. */
    val stamp: String,
    /** Set for an icon that another app added, such as a website from a browser. [component] then only names that app. */
    val shortcut: ShortcutInfo? = null,
) {
    /** The app's package, or null for a shortcut: the browser's notifications and name are not the website's. */
    val app: String? get() = if (shortcut == null) component.packageName else null
    val section: Char = Logic.section(label)
}

/**
 * The list of apps on the phone. It is read once on a background thread and
 * again only when Android reports that an app was added, removed or changed.
 * Nothing here polls or runs on a timer.
 */
class AppRepo private constructor(private val ctx: Context) {
    private val launcherApps = ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    private val main = Handler(Looper.getMainLooper())
    private var loading = false
    private var watched = false // only the "apps" thread uses it, and there is never more than one
    private var again = false

    var apps: List<AppEntry> = emptyList()
        private set
    /** The phone's calling and texting apps, which Focus never pauses. */
    var essential: Set<String> = emptySet()
        private set
    var loaded = false
        private set
    val listeners = ArrayList<() -> Unit>()

    /** Before the first list is read, so no change in between is missed. */
    private fun watch() {
        launcherApps.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(packageName: String, user: UserHandle) {
                forget(packageName, user)
                load()
            }
            override fun onPackageAdded(packageName: String, user: UserHandle) = load()
            override fun onPackageChanged(packageName: String, user: UserHandle) = load()
            override fun onPackagesAvailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = load()
            override fun onPackagesUnavailable(packageNames: Array<String>, user: UserHandle, replacing: Boolean) = load()
            override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) {
                // Chat apps change their own shortcuts all day; only icons that were added here matter.
                if (shortcuts.any { it.isPinned } || apps.any { it.shortcut != null && it.component.packageName == packageName && it.user == user }) load()
            }
        }, main)
    }

    /** Android shows shortcuts only to the phone's chosen home app: read the list again when that has changed. */
    fun checkShortcuts() {
        if (loaded && mayRead() != couldRead) load()
    }

    @Volatile
    private var couldRead = false

    private fun mayRead(): Boolean = try {
        launcherApps.hasShortcutHostPermission()
    } catch (e: RuntimeException) {
        false
    }

    fun load() {
        if (loading) {
            again = true
            return
        }
        loading = true
        Thread({
            if (!watched) {
                watched = true
                watch()
            }
            store.contains("") // reads the saved drawings here, so the first screen does not wait for the file
            val list = try {
                query()
            } catch (e: RuntimeException) {
                emptyList()
            }
            main.post {
                apps = list
                tidyIcons()
                loaded = true
                loading = false
                for (l in listeners.toList()) l()
                if (again) {
                    again = false
                    load()
                }
            }
        }, "apps").start()
    }

    fun byKey(key: String): AppEntry? = apps.firstOrNull { it.key == key }

    // ---- pixel icons made from an app's own icon, for apps without a hand-drawn one, and for all in other styles

    private val prefs = Prefs(ctx)
    private var styles = Logic.parseStyles(prefs.text("iconStyles"))
    /** Finished drawings, kept between restarts so each icon is converted only once per app version. */
    private val store = ctx.getSharedPreferences("icons", Context.MODE_PRIVATE)
    private val made = HashMap<String, Logic.SavedIcon>()
    private val queue = LinkedHashSet<String>()
    private var drawing = false
    /** Told when converted icons are ready. */
    val iconListeners = ArrayList<() -> Unit>()

    /** The style for every app that has no choice of its own. */
    var allStyle: String = prefs.text("iconStyleAll")?.takeIf { it in Logic.ICON_STYLES } ?: Logic.ICON_STYLES[0]
        set(v) {
            field = v
            styles = styles.filterValues { it != v }
            prefs.put("iconStyleAll", v)
            prefs.put("iconStyles", Logic.formatStyles(styles))
        }

    /** How many apps have a style picked just for them. */
    val ownStyles: Int get() = styles.keys.count { byKey(it) != null }

    fun clearOwnStyles() {
        styles = emptyMap()
        prefs.put("iconStyles", null)
    }

    fun style(e: AppEntry): String = styles[e.key] ?: allStyle

    /** The name of the hand-drawn icon, which "auto" prefers where there is one. */
    fun drawn(e: AppEntry): String? = if (style(e) == "auto") e.icon else null

    private fun saved(e: AppEntry): Logic.SavedIcon? =
        made[e.key] ?: Logic.unpackIcon(store.getString(e.key, null), Logic.PIXEL_GRID)?.also { made[e.key] = it }

    /** The converted icon, or null for the letter tile. After an app update the old drawing stays until the new one is ready. */
    fun pixels(e: AppEntry): Array<String>? = if (style(e) == "letter") null else saved(e)?.rows

    /** Converts these apps' icons on a background thread, unless that is already done, then tells the icon listeners. */
    fun prepare(entries: List<AppEntry>) {
        for (e in entries) {
            val style = style(e)
            if (drawn(e) != null || style == "letter") continue
            val old = saved(e)
            if (old == null || old.stamp != e.stamp || old.style != style) queue.add(e.key)
        }
        drawNext()
    }

    /** Works through the queue a few icons at a time, so the first ones appear early. */
    private fun drawNext() {
        if (drawing || queue.isEmpty()) return
        val keys = queue.take(BATCH)
        queue.removeAll(keys.toSet())
        val todo = keys.mapNotNull { byKey(it) }.map { it to style(it) }
        if (todo.isEmpty()) return drawNext()
        drawing = true
        Thread({
            val done = todo.map { (e, style) -> e.key to Logic.SavedIcon(e.stamp, style, convert(e, listOf(style))[0]) }
            main.post {
                val edit = store.edit()
                for ((key, icon) in done) {
                    val e = byKey(key) ?: continue // removed meanwhile
                    if (style(e) != icon.style) continue // another style was picked meanwhile
                    made[key] = icon
                    edit.putString(key, Logic.packIcon(icon))
                }
                edit.apply()
                drawing = false
                for (l in iconListeners.toList()) l()
                drawNext()
            }
        }, "icons").start()
    }

    /** Draws one app's icon in every style, for the style screen. */
    fun previews(e: AppEntry, ready: (Map<String, Array<String>?>) -> Unit) {
        Thread({
            val all = Logic.ICON_STYLES.zip(convert(e, Logic.ICON_STYLES)).toMap()
            main.post { ready(all) }
        }, "previews").start()
    }

    /** Remembers the style picked for an app, with the drawing already made for its preview. */
    fun setStyle(e: AppEntry, style: String, rows: Array<String>?) {
        styles = if (style == allStyle) styles - e.key else styles + (e.key to style)
        prefs.put("iconStyles", Logic.formatStyles(styles))
        val icon = Logic.SavedIcon(e.stamp, style, rows)
        made[e.key] = icon
        store.edit().putString(e.key, Logic.packIcon(icon)).apply()
    }

    /** Drops drawings of apps that are gone. */
    private fun tidyIcons() {
        if (apps.isEmpty()) return // the list could not be read; keep everything
        val have = apps.mapTo(HashSet()) { it.key }
        made.keys.retainAll(have)
        val gone = store.all.keys.filter { it !in have }
        if (gone.isEmpty()) return
        val edit = store.edit()
        for (key in gone) edit.remove(key)
        edit.apply()
    }

    /** Uninstalled for good (not updated): forget the style picked for it, and take it out of Focus. */
    private fun forget(packageName: String, user: UserHandle) {
        val keys = apps.filter { it.component.packageName == packageName && it.user == user }.map { it.key }.toSet()
        val focus = prefs.focusApps
        if (focus.any { it in keys }) prefs.focusApps = focus.filter { it !in keys }
        val held = prefs.pausedApps
        if (held.any { it in keys }) prefs.pausedApps = held.filter { it !in keys }
        if (styles.keys.none { it in keys }) return
        styles = styles - keys
        prefs.put("iconStyles", Logic.formatStyles(styles))
    }

    /** The drawing for each of the [wanted] styles; null where the icon cannot be drawn that way. */
    private fun convert(e: AppEntry, wanted: List<String>): List<Array<String>?> = try {
        val d = if (e.shortcut != null) launcherApps.getShortcutIconDrawable(e.shortcut, 0)
        else launcherApps.getActivityList(e.component.packageName, e.user).firstOrNull { it.componentName == e.component }?.getIcon(0)
        val shape = if (d != null && wanted.any { it == "auto" || it == "shape" }) silhouette(d) else null
        val tones = d?.let { Tones.of(it) }
        val alone = if (shape == null && tones != null) logo(tones) else shape
        wanted.map { style ->
            when (style) {
                "auto" -> alone ?: tones?.picture(true)
                "shape" -> alone ?: tones?.picture(false)
                "picture" -> tones?.picture(true)
                else -> null
            }
        }
    } catch (ex: RuntimeException) {
        wanted.map { null }
    }

    /** The app's own single-colour icon layer, where it has one, as a silhouette. */
    private fun silhouette(d: Drawable): Array<String>? {
        if (d !is AdaptiveIconDrawable || Build.VERSION.SDK_INT < 33) return null
        val mono = d.monochrome ?: return null
        val n = Logic.PIXEL_GRID
        // Icon layers are drawn larger than the icon, with only the middle two thirds meant to be seen.
        val shot = Shot.of(SHOT) { c ->
            val ext = SHOT * 3 / 2
            val off = (SHOT - ext) / 2
            mono.setBounds(off, off, off + ext, off + ext)
            mono.draw(c)
        }
        if (!shot.fit()) return null
        val cover = FloatArray(n * n)
        shot.cells(n) { cell, p -> if (p ushr 24 > 127) cover[cell] += 1f / (SUB * SUB) }
        return Logic.pixelShape(cover, n)
    }

    /** The whole icon averaged down to the grid: how solid, how bright and what colour each cell is. */
    private class Tones(val shot: Shot, val n: Int, val alpha: FloatArray, val lum: FloatArray, val rgb: Array<FloatArray>) {
        fun picture(grey: Boolean) = Logic.pixelPicture(lum, alpha, n, grey)

        companion object {
            fun of(d: Drawable): Tones? {
                val n = Logic.PIXEL_GRID
                val shot = Shot.of(SHOT) { c ->
                    d.setBounds(0, 0, SHOT, SHOT)
                    d.draw(c)
                }
                if (!shot.fit()) return null
                val alpha = FloatArray(n * n)
                val lum = FloatArray(n * n)
                val rgb = Array(3) { FloatArray(n * n) }
                shot.cells(n) { cell, p ->
                    val a = (p ushr 24) / 255f
                    alpha[cell] += a
                    rgb[0][cell] += a * (p shr 16 and 255) / 255f
                    rgb[1][cell] += a * (p shr 8 and 255) / 255f
                    rgb[2][cell] += a * (p and 255) / 255f
                }
                for (i in 0 until n * n) {
                    val a = alpha[i]
                    for (ch in rgb) ch[i] = if (a > 0f) ch[i] / a else 1f
                    lum[i] = .299f * rgb[0][i] + .587f * rgb[1][i] + .114f * rgb[2][i]
                    alpha[i] = a / (SUB * SUB)
                }
                return Tones(shot, n, alpha, lum, rgb)
            }
        }
    }

    /** For an icon that is one plain logo on one plain background: the logo alone, as a silhouette. Null for anything busier. */
    private fun logo(t: Tones): Array<String>? {
        val shot = t.shot
        val n = t.n
        val alpha = t.alpha
        val rgb = t.rgb
        fun shrink(m: BooleanArray) = BooleanArray(n * n) {
            val x = it % n
            val y = it / n
            m[it] && x > 0 && x < n - 1 && y > 0 && y < n - 1 && m[it - 1] && m[it + 1] && m[it - n] && m[it + n]
        }
        val solid = BooleanArray(n * n) { alpha[it] >= .5f }
        val inner = shrink(shrink(solid))
        // The background colour is the commonest colour around the icon's rim.
        fun key(i: Int) = (rgb[0][i] * 7.99f).toInt() * 64 + (rgb[1][i] * 7.99f).toInt() * 8 + (rgb[2][i] * 7.99f).toInt()
        val rim = (0 until n * n).filter { solid[it] && !inner[it] }
        if (rim.size < 8) return null
        val common = rim.groupingBy { key(it) }.eachCount().maxByOrNull { it.value } ?: return null
        if (common.value < rim.size * .6f) return null
        val same = rim.filter { key(it) == common.key }
        val bg = FloatArray(3) { ch -> same.map { rgb[ch][it] }.average().toFloat() }
        fun far(p: Int, from: FloatArray, limit: Float): Boolean {
            val r = (p shr 16 and 255) / 255f - from[0]
            val g = (p shr 8 and 255) / 255f - from[1]
            val b = (p and 255) / 255f - from[2]
            return r * r + g * g + b * b > limit * limit
        }
        // The logo is everything clearly different from that background.
        var total = 0
        var different = 0
        var murky = 0
        val fg = FloatArray(3)
        shot.cells(n) { _, p ->
            if (p ushr 24 > 127) {
                total++
                if (far(p, bg, .22f)) {
                    different++
                    fg[0] += (p shr 16 and 255) / 255f
                    fg[1] += (p shr 8 and 255) / 255f
                    fg[2] += (p and 255) / 255f
                } else if (far(p, bg, .1f)) {
                    murky++
                }
            }
        }
        // A shaded or patterned background means a picture, not a logo.
        if (murky > (total - different) * .15f) return null
        if (total == 0 || different < total * .04f || different > total * .6f) return null
        for (ch in 0..2) fg[ch] /= different
        // Only two colours in all? Otherwise it is a picture, not a logo.
        var simple = 0
        fun isLogo(p: Int) = p ushr 24 > 127 && far(p, bg, .22f)
        shot.cells(n) { _, p -> if (p ushr 24 > 127 && (!isLogo(p) || !far(p, fg, .3f))) simple++ }
        if (simple < total * .85f) return null
        // Read the icon again around the logo alone, so it fills the square whatever margin it had.
        val close = shot.copy()
        if (!close.fit(::isLogo)) return null
        val cover = FloatArray(n * n)
        close.cells(n) { cell, p -> if (isLogo(p)) cover[cell] += 1f / (SUB * SUB) }
        return Logic.pixelShape(cover, n)
    }

    /** An icon drawn into memory, with the square around its drawn part, read as a grid of cells. */
    private class Shot(private val px: IntArray, private val size: Int) {
        private var left = 0
        private var top = 0
        private var side = size

        /** Finds the part that is [drawn], so a small logo is not left tiny in the middle. False if there is none. */
        fun fit(drawn: (pixel: Int) -> Boolean = { it ushr 24 > 127 }): Boolean {
            var x0 = size
            var y0 = size
            var x1 = -1
            var y1 = -1
            for (y in 0 until size) for (x in 0 until size) if (drawn(px[y * size + x])) {
                if (x < x0) x0 = x
                if (x > x1) x1 = x
                if (y < y0) y0 = y
                if (y > y1) y1 = y
            }
            if (x1 < 0) return false
            side = maxOf(x1 - x0, y1 - y0) + 1
            left = (x0 + x1 + 1 - side) / 2
            top = (y0 + y1 + 1 - side) / 2
            return true
        }

        /** The same picture, to be fitted another way. */
        fun copy() = Shot(px, size)

        /** Calls [each] with a cell number and a pixel, several times for every cell of an [n] by [n] grid. */
        fun cells(n: Int, each: (cell: Int, pixel: Int) -> Unit) {
            for (cy in 0 until n) for (cx in 0 until n) for (sy in 0 until SUB) for (sx in 0 until SUB) {
                val x = left + ((cx + (sx + .5f) / SUB) * side / n).toInt()
                val y = top + ((cy + (sy + .5f) / SUB) * side / n).toInt()
                each(cy * n + cx, if (x in 0 until size && y in 0 until size) px[y * size + x] else 0)
            }
        }

        companion object {
            fun of(size: Int, draw: (Canvas) -> Unit): Shot {
                val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                draw(Canvas(bmp))
                val px = IntArray(size * size)
                bmp.getPixels(px, 0, size, 0, 0, size, size)
                bmp.recycle()
                return Shot(px, size)
            }
        }
    }

    fun launch(e: AppEntry) =
        if (e.shortcut != null) launcherApps.startShortcut(e.shortcut, null, null) else launcherApps.startMainActivity(e.component, e.user, null, null)

    // ---- shortcuts: icons that other apps added, such as a website from a browser

    /** The shortcuts added to this launcher. Throws when Android will not say, so that is never taken for "none". */
    private fun pinned(packageName: String?, user: UserHandle): List<ShortcutInfo> {
        val q = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED).setPackage(packageName)
        return launcherApps.getShortcuts(q, user) ?: throw IllegalStateException("shortcuts not readable")
    }

    fun entry(s: ShortcutInfo): AppEntry {
        val label = Logic.oneLine((s.shortLabel ?: s.longLabel)?.toString(), 60) ?: s.`package`
        val user = s.userHandle
        val key = Logic.shortcutKey(s.`package`, s.id) + if (user == Process.myUserHandle()) "" else "#" + user.hashCode()
        val stamp = Integer.toHexString((s.lastChangedTimestamp.toString() + "/" + CONVERTER).hashCode())
        return AppEntry(label, ComponentName(s.`package`, "shortcut"), user, null, key, stamp, s)
    }

    /** Takes a shortcut off this launcher. False if Android refused. */
    fun removeShortcut(e: AppEntry): Boolean {
        val s = e.shortcut ?: return false
        try {
            // Android wants the list of those that stay.
            launcherApps.pinShortcuts(s.`package`, pinned(s.`package`, e.user).map { it.id }.filter { it != s.id }, e.user)
        } catch (ex: RuntimeException) {
            return false
        }
        prefs.favourites?.let { if (e.key in it) prefs.favourites = it - e.key }
        if (e.key in prefs.focusApps) prefs.focusApps = prefs.focusApps - e.key
        if (e.key in styles) {
            styles = styles - e.key
            prefs.put("iconStyles", Logic.formatStyles(styles))
        }
        load()
        return true
    }

    fun info(e: AppEntry) = launcherApps.startAppDetailsActivity(e.component, e.user, null, null)

    /**
     * The apps' names. Asking an app for its name means opening its file, which for all of them together is most of the
     * work of a start on a slow phone. So the first list uses the saved names; after any change to an app all are read anew.
     */
    private val names = ctx.getSharedPreferences("names", Context.MODE_PRIVATE)
    private var useSaved = true

    private fun query(): List<AppEntry> {
        val old = names.all
        val keep = HashMap<String, String>()
        val language = ctx.resources.configuration.locales.toLanguageTags()
        val roles = roles()
        val must = roles.filterValues { it == "phone" || it == "messages" }.keys.toSet()
        main.post { essential = must }
        val me = Process.myUserHandle()
        couldRead = mayRead()
        val out = ArrayList<AppEntry>()
        for (user in launcherApps.profiles) {
            for (info in launcherApps.getActivityList(null, user)) {
                val cn = info.componentName
                if (cn.packageName == ctx.packageName) continue
                val key = if (user == me) cn.flattenToShortString() else cn.flattenToShortString() + "#" + user.hashCode()
                // The phone's build is included because built-in apps are updated along with it.
                val stamp = Integer.toHexString((info.applicationInfo.sourceDir + Build.FINGERPRINT + CONVERTER).hashCode())
                val mark = Integer.toHexString((stamp + language).hashCode())
                val label = (if (useSaved) Logic.unpackName(old[key] as? String, mark) else null)
                    ?: info.label?.toString()?.trim().orEmpty().ifEmpty { cn.packageName }
                keep[key] = Logic.packName(mark, label)
                out.add(AppEntry(label, cn, user, Logic.iconKind(label, cn.packageName, roles), key, stamp))
            }
            if (couldRead) try {
                for (s in pinned(null, user)) out.add(entry(s))
            } catch (e: RuntimeException) {
                // This profile is locked or switched off just now.
            }
        }
        useSaved = false
        if (keep != old) names.edit().clear().apply { for ((key, name) in keep) putString(key, name) }.apply()
        val collator = Collator.getInstance()
        out.sortWith { a, b ->
            // '#' sorts before letters, so apps with number names come first.
            if (a.section != b.section) a.section.compareTo(b.section) else collator.compare(a.label, b.label)
        }
        return out
    }

    /** Finds the phone's default apps, so they get the matching hand-drawn icon. */
    private fun roles(): Map<String, String> {
        val pm = ctx.packageManager
        val m = HashMap<String, String>()
        fun put(pkg: String?, kind: String) {
            if (pkg != null && pkg != "android" && !m.containsKey(pkg)) m[pkg] = kind
        }
        fun resolve(i: Intent): String? = try {
            pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        } catch (e: RuntimeException) {
            null
        }
        fun selector(category: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, category)
        try {
            put((ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage, "phone")
            put(Telephony.Sms.getDefaultSmsPackage(ctx), "messages")
        } catch (e: RuntimeException) {
            // Phones without telephony: fall back to names.
        }
        put(resolve(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)), "camera")
        put(resolve(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)), "browser")
        put(resolve(selector(Intent.CATEGORY_APP_MUSIC)), "music")
        put(resolve(selector(Intent.CATEGORY_APP_GALLERY)), "gallery")
        put(resolve(selector(Intent.CATEGORY_APP_MAPS)), "maps")
        return m
    }

    companion object {
        private const val SHOT = 192
        /** Raise this when the conversion itself changes, so saved icons are redone. */
        private const val CONVERTER = 2
        private const val BATCH = 6
        /** Samples per cell side when reading a drawn icon. */
        private const val SUB = 6

        // Holds the application itself, never a screen, so nothing is kept alive that should not be.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: AppRepo? = null

        fun get(ctx: Context): AppRepo =
            instance ?: synchronized(this) {
                instance ?: AppRepo(ctx.applicationContext).also { instance = it }
            }

        /** The first eight home apps on a fresh install: one per hand-drawn icon, where the phone has one. */
        fun defaultFavourites(apps: List<AppEntry>): List<String> =
            listOf("phone", "messages", "camera", "browser", "music", "notes", "gallery", "maps")
                .mapNotNull { kind -> apps.firstOrNull { it.icon == kind }?.key }
    }
}

/** Shows an app's icon: the hand-drawn one for its kind, else one converted from its own icon, else its first letter. */
fun IconView.show(repo: AppRepo, e: AppEntry) {
    val drawn = repo.drawn(e)
    val made = if (drawn == null) repo.pixels(e) else null
    if (made != null) setRows(made, e.label) else set(drawn, e.label)
}
