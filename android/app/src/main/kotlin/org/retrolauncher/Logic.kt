package org.retrolauncher

import kotlin.math.hypot
import kotlin.math.sqrt
/** Plain logic with no Android classes, so it can be unit tested on a computer. */
object Logic {
    /** Steps from [n] to the next turn, which comes at [first] and then again after [every] steps. Never 0. */
    fun untilTurn(n: Int, first: Int, every: Int): Int = (first - n % every + every - 1) % every + 1

    /**
     * Android and some apps post a notification and take it away again within a moment. Showing those would
     * push home down and up again, so a new one counts only after [wait] ms. One that was shown, went away
     * and is back within [keep] ms, as when an app replaces it, counts at once.
     */
    class Settle(private val wait: Long, private val keep: Long) {
        private val since = HashMap<String, Long>()
        private val left = HashMap<String, Long>()
        private var started = false

        /** The [keys] to show at [now], and in how many ms to look again, or -1. */
        fun check(keys: Set<String>, now: Long): Pair<Set<String>, Long> {
            for ((k, t) in since) if (k !in keys && now - t >= wait) left[k] = now
            since.keys.retainAll(keys)
            left.values.removeAll { now - it > keep }
            // Those that were there before the launcher looked for the first time are not new.
            for (k in keys) if (k !in since) since[k] = if (!started || left.remove(k) != null) now - wait else now
            started = true
            val young = since.filter { now - it.value < wait }
            return keys - young.keys to (young.values.minOrNull()?.let { it + wait - now } ?: -1L)
        }
    }

    /**
     * What is below the fold of home. The blocks run from [tops] to [ends] and [room] of them is visible.
     * Gives the first block that does not fit, or -1, and how far to push it down so that it is not cut:
     * only when no more than [small] of it would show, because pushing a big piece away leaves a hole.
     */
    fun fold(room: Int, tops: List<Int>, ends: List<Int>, small: Int): Pair<Int, Int> {
        val next = tops.indices.firstOrNull { ends[it] > tops[it] && ends[it] > room } ?: return -1 to 0
        val piece = room - tops[next]
        return next to if (tops[next] > 0 && piece in 1..small) piece else 0
    }


    /**
     * Filters [items] by [query]. Names that start with the query come first,
     * then names where a later word starts with it, then names that contain it.
     * The incoming order is kept inside each group.
     */
    fun <T> search(items: List<T>, query: String, label: (T) -> String): List<T> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return items
        val starts = ArrayList<T>()
        val words = ArrayList<T>()
        val contains = ArrayList<T>()
        for (item in items) {
            val l = label(item).lowercase()
            if (l.startsWith(q)) starts.add(item)
            else if (wordStarts(l, q)) words.add(item)
            else if (l.contains(q)) contains.add(item)
        }
        starts.addAll(words)
        starts.addAll(contains)
        return starts
    }

    private fun wordStarts(label: String, q: String): Boolean {
        var i = label.indexOf(q)
        while (i >= 0) {
            if (i > 0 && !label[i - 1].isLetterOrDigit()) return true
            i = label.indexOf(q, i + 1)
        }
        return false
    }

    /** The group an app is listed under: its first letter, or '#' for anything else. */
    fun section(label: String): Char {
        val c = label.trim().firstOrNull() ?: return '#'
        return if (c.isLetter()) c.uppercaseChar() else '#'
    }

    private val HINTS = listOf(
        "phone" to listOf("phone", "dialer"),
        "messages" to listOf("messag", "sms"),
        "camera" to listOf("camera"),
        "browser" to listOf("browser", "chrome", "firefox", "brave"),
        "music" to listOf("music", "spotify"),
        "notes" to listOf("notes", "keep"),
        "gallery" to listOf("gallery", "photos"),
        "maps" to listOf("maps"),
    )

    /**
     * Which hand-drawn icon fits an app, or null for a plain letter tile.
     * [roles] maps a package name to an icon for the phone's default apps.
     */
    fun iconKind(label: String, pkg: String, roles: Map<String, String>): String? {
        roles[pkg]?.let { return it }
        val l = label.lowercase()
        for ((kind, hints) in HINTS) if (hints.any { l.contains(it) }) return kind
        return null
    }

    /** Groups the weather service's numeric codes (WMO codes) into the few kinds the launcher draws. */
    fun sky(code: Int): String = when (code) {
        0 -> "clear"
        1, 2 -> "partly"
        3 -> "cloudy"
        45, 48 -> "fog"
        56, 57, 66, 67 -> "sleet"
        in 51..55 -> "drizzle"
        65, 82 -> "heavy"
        in 61..63 -> "rain"
        in 71..77, 85, 86 -> "snow"
        80, 81 -> "showers"
        96, 99 -> "hail"
        in 95..99 -> "storm"
        else -> "cloudy"
    }

    /** The pixel icon for a kind of sky. Drawn in [Sky], except the sun and the snowflake. */
    fun skyIcon(sky: String, day: Boolean, temp: Int = 99): String = when (sky) {
        "fog", "drizzle", "rain", "heavy", "sleet", "snow", "storm", "hail" -> sky
        "showers" -> if (day) "showers" else "showersnight"
        else -> dryIcon(sky, day, temp)
    }

    /** Dry weather: a snowflake when it is freezing cold, otherwise sun, moon or clouds. */
    private fun dryIcon(sky: String, day: Boolean, temp: Int): String = when {
        temp <= COLD -> "cold"
        sky == "clear" -> if (day) "sun" else "moon"
        sky == "partly" -> if (day) "partly" else "partlynight"
        else -> "cloud"
    }

    /** Weather apps that phone makers put on their phones. */
    private val WEATHER_APPS = listOf(
        "com.google.android.apps.weather", "com.miui.weather2", "com.sec.android.daemonapp",
        "com.coloros.weather2", "net.oneplus.weather", "com.vivo.weather", "com.huawei.android.totemweather",
    )

    /** The weather apps among [installed], the phone's own first, then any other with "weather" in its package name. */
    fun weatherApps(installed: List<String>): List<String> =
        WEATHER_APPS.filter { it in installed } + installed.filter { "weather" in it && it !in WEATHER_APPS }.distinct()

    const val COLD = 5
    const val MAX_TASKS = 50
    const val TASK_LENGTH = 120

    class Task(val text: String, val done: Boolean)

    /** One tidy line from whatever was typed or shared: first line only, spaces collapsed, cut to a sane length. */
    fun cleanTask(raw: String?): String? = oneLine(raw, TASK_LENGTH)

    /** The first line of some text with real content, spaces collapsed, cut to [max] characters. Null if empty. */
    fun oneLine(raw: String?, max: Int): String? {
        val line = raw?.take(2000)?.lineSequence()?.map { it.trim().replace(Regex("\\s+"), " ") }?.firstOrNull { it.isNotEmpty() } ?: return null
        return line.take(max)
    }

    /** Whether a sound is music, from what its app says about it. Calls, alarms, games and films say something else. */
    fun isMusic(usage: Int, content: Int): Boolean = (usage == 1 || usage == 0) && (content == 2 || content == 0) // MEDIA or not said; MUSIC or not said

    /**
     * What a player said about its song, added to what was known ([was]). Players leave things out: a message about a pause
     * may have no name in it, and the length is in seconds from some and in milliseconds from others.
     */
    fun song(was: Song?, track: String?, artist: String?, pkg: String?, playing: Boolean?, length: Long?, position: Long?, now: Long): Song? {
        val title = oneLine(track, 80)
        val same = was?.takeIf { it.pkg == pkg && (title == null || title == it.title) }
        val name = title ?: same?.title ?: return was
        val long = length?.takeIf { it > 0 }?.let { if (it < 10_000) it * 1000 else it } ?: same?.length ?: (10 * 60_000L)
        val left = (long - (position ?: 0).coerceAtLeast(0)).coerceIn(0, 6 * 3_600_000L)
        return Song(name, oneLine(artist, 80) ?: same?.artist, pkg, playing ?: was?.takeIf { it.pkg == pkg }?.playing ?: true, long, now + left + 20_000, now)
    }

    const val EQ_BARS = 9
    const val EQ_SEGMENTS = 8

    /**
     * Height of one equaliser bar at one moment: a zigzag that travels sideways, with a small flicker on top.
     * It is a drawn pattern, not the real sound, so the launcher never needs to listen to audio.
     */
    fun eqHeight(bar: Int, phase: Int): Int {
        val zigzag = kotlin.math.abs((bar * 2 + phase) % 12 - 6)
        val flicker = (bar * 7 + phase * 5) % 3
        return (1 + zigzag + flicker).coerceIn(1, EQ_SEGMENTS)
    }

    /** Saved as one task per line: "1" or "0" for done, then the text. */
    fun parseTasks(saved: String?): List<Task> =
        saved.orEmpty().split('\n').filter { it.length > 1 && (it[0] == '0' || it[0] == '1') }.take(MAX_TASKS).map { Task(it.substring(1), it[0] == '1') }

    fun formatTasks(list: List<Task>): String = list.joinToString("\n") { (if (it.done) "1" else "0") + it.text }

    /** Adds a task at the end. Returns the same list if there is nothing to add or the list is full. */
    fun addTask(list: List<Task>, raw: String?): List<Task> {
        val text = cleanTask(raw) ?: return list
        if (list.size >= MAX_TASKS) return list
        return list + Task(text, false)
    }

    /** Notifications per app. Each entry is a package name and whether that notification should be left out. */
    fun countBadges(seen: List<Pair<String, Boolean>>, own: String): Map<String, Int> {
        val out = HashMap<String, Int>()
        for ((pkg, quiet) in seen) if (!quiet && pkg != own) out[pkg] = (out[pkg] ?: 0) + 1
        return out
    }

    /** The number on an icon: nothing for zero, "9+" past nine so it always fits. */
    fun badgeText(count: Int): String = if (count <= 0) "" else if (count > 9) "9+" else count.toString()

    /**
     * What to call a place: the neighbourhood [near] when the position is [exact], otherwise the first of [wider], from
     * town to region. A neighbourhood that is only the number of a ward says nothing. The first name that is short
     * enough to fit beside the temperature wins.
     */
    fun areaName(near: String?, wider: List<String?>, exact: Boolean): String? {
        val area = near?.takeIf { !Regex("\\bward\\b", RegexOption.IGNORE_CASE).containsMatchIn(it) }
        val names = (if (exact) listOf(area) + wider else wider + area).mapNotNull { oneLine(it, 40) }
        return names.firstOrNull { it.length <= 18 } ?: names.firstOrNull()
    }

    /** A position rounded to about one kilometre: plenty for weather, and it never pins down a street. */
    fun roundCoord(v: Double): Double = Math.round(v * 100.0) / 100.0

    const val PIXEL_GRID = 24

    /** A one-colour shape as a silhouette. [cover] is how much of each cell the shape fills, 0 to 1. Null if it is nearly empty or nearly full. */
    fun pixelShape(cover: FloatArray, n: Int): Array<String>? {
        val on = BooleanArray(n * n) { cover[it] >= .45f }
        val fill = on.count { it }.toFloat() / (n * n)
        if (fill < .16f || fill > .9f) return null // too thin to read at icon size, or a plain block
        return Array(n) { y -> String(CharArray(n) { x -> if (on[y * n + x]) '#' else '.' }) }
    }

    /**
     * A full-colour icon as a three-tone pixel picture with a dark outline. Each cell has how solid
     * it is ([alpha]) and how bright ([lum]), 0 to 1. '#' is the outline, 'd' dark, '+' half-tone,
     * 'b' bright, '.' empty. Dark and bright are kept apart from the outline so that a light-on-dark
     * screen can draw the bright parts instead of the dark ones; otherwise it would show a negative.
     * The two brightness cut-offs are chosen per icon, where its own tones separate best,
     * so dark and light pictures both come out balanced. Null when the picture is one flat colour, also after the cut-offs.
     * With [grey] off there is one cut-off and no half-tone.
     */
    fun pixelPicture(lum: FloatArray, alpha: FloatArray, n: Int, grey: Boolean = true): Array<String>? {
        val solid = BooleanArray(n * n) { alpha[it] >= .5f }
        val values = (0 until n * n).filter { solid[it] }.map { lum[it] }
        if (values.size < 4) return null
        if (values.max() - values.min() < .12f) return null
        val (dark, bright) = if (grey) cutoffs(values) else cutoff(values).let { Pair(it, it) }
        fun at(x: Int, y: Int) = x in 0 until n && y in 0 until n && solid[y * n + x]
        val rows = Array(n) { y ->
            String(CharArray(n) { x ->
                val i = y * n + x
                when {
                    !solid[i] -> '.'
                    !(at(x - 1, y) && at(x + 1, y) && at(x, y - 1) && at(x, y + 1)) -> '#' // the outline
                    lum[i] < dark -> 'd'
                    lum[i] < bright -> '+'
                    else -> 'b'
                }
            })
        }
        // Nothing inside the outline: an empty box says less than the app's first letter.
        return rows.takeIf { r -> r.joinToString("").filter { it in "d+b" }.toSet().size > 1 }
    }

    /** Splits brightness values into two groups that are as different from each other as possible (Otsu's method). */
    private fun cutoff(values: List<Float>): Float {
        val bins = 32
        val p = FloatArray(bins)
        for (v in values) p[(v * bins).toInt().coerceIn(0, bins - 1)] += 1f / values.size
        var mean = 0f
        for (b in 0 until bins) mean += p[b] * (b + .5f) / bins
        var w = 0f
        var m = 0f
        var best = -1f
        var cut = -1
        for (b in 0 until bins - 1) {
            w += p[b]
            m += p[b] * (b + .5f) / bins
            if (w < .08f || w > .92f) continue // both tones must actually be used
            val gap = m / w - (mean - m) / (1 - w)
            val score = w * (1 - w) * gap * gap
            if (score > best) {
                best = score
                cut = b + 1
            }
        }
        return if (cut < 0) values.sorted()[values.size / 2] else cut.toFloat() / bins
    }

    /** How an app's own icon is redrawn. The first is the default. */
    val ICON_STYLES = listOf("auto", "shape", "picture", "letter")

    /** The name a shortcut is saved under. Its id can hold any character, so it is written in a safe form. */
    fun shortcutKey(pkg: String, id: String): String = pkg + "/@" + java.net.URLEncoder.encode(id, "UTF-8")

    /** Styles picked by hand, one per line: the style, a space, the app's key. */
    fun parseStyles(saved: String?): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (line in saved.orEmpty().split('\n')) {
            val style = line.substringBefore(' ')
            val key = line.substringAfter(' ', "")
            if (style in ICON_STYLES && key.isNotEmpty()) out[key] = style
        }
        return out
    }

    /**
     * Adds up the time in which an app was in front, for each day between two of the [starts]. Only [apps] count. Two apps side by side
     * count once. The numbers of the events are Android's: 1 in front, 16 screen off, 26 phone off. [gone] is the one that
     * ends an app's time: 23, off the screen, which gives the same as Digital Wellbeing, or 2, no longer in front, on
     * Android 9 and older, which do not tell more. Two pages of one kind, such as those of Android's settings, look the same
     * here: the old one leaves the screen just after the new one opened. A page is always paused (2) before it leaves, so
     * a leave without a pause is the older one's, if it comes soon after; if not, the app has crashed or Android left the pause out.
     */
    class ScreenCount(private val starts: LongArray, private val apps: Set<String>, private val gone: Int) {
        val ms = LongArray(starts.size - 1)
        private val front = HashSet<String>()
        private val active = HashSet<String>()
        /** How many older pages of the same kind may still leave. */
        private val older = HashMap<String, Int>()
        private val opened = HashMap<String, Long>()
        private var since = 0L

        fun add(time: Long, event: Int, app: String?, page: String?) {
            if (event != 1 && event != 2 && event != gone && event != 16 && event != 26) return
            val key = "$app/$page"
            if (event == 2) active.remove(key)
            if (event == 2 && gone != 2) return
            val left = if (time - (opened[key] ?: 0L) < LEAVES) older[key] ?: 0 else 0
            if (event == gone && key in active && left > 0) {
                older[key] = left - 1
                return
            }
            end(time)
            when (event) {
                1 -> if (app in apps) {
                    if (!front.add(key)) older[key] = left + 1
                    opened[key] = time
                    active.add(key)
                }
                gone -> {
                    front.remove(key)
                    active.remove(key)
                    older.remove(key)
                }
                else -> {
                    front.clear()
                    active.clear()
                    older.clear()
                }
            }
        }

        /** Counts up to this moment. */
        fun end(time: Long) {
            if (front.isNotEmpty()) for (i in ms.indices) ms[i] += (minOf(time, starts[i + 1]) - maxOf(since, starts[i])).coerceAtLeast(0)
            since = time
        }
    }

    /** An older page has left by then: Android waits ten seconds at most. */
    private const val LEAVES = 11_000L

    /** Minutes for each day, by the time the day began. */
    fun parseDays(saved: String?): Map<Long, Int> = saved.orEmpty().split(',').mapNotNull {
        val day = it.substringBefore(':').toLongOrNull() ?: return@mapNotNull null
        day to (it.substringAfter(':', "").toIntOrNull() ?: return@mapNotNull null)
    }.toMap()

    fun formatDays(days: Map<Long, Int>): String = days.entries.joinToString(",") { "${it.key}:${it.value}" }

    fun formatStyles(styles: Map<String, String>): String = styles.entries.joinToString("\n") { it.value + " " + it.key }

    /**
     * A converted icon as it is saved. [stamp] changes when the app is updated, so an old drawing can be told apart.
     * [rows] is null when the app's icon could not be turned into a drawing.
     */
    class SavedIcon(val stamp: String, val style: String, val rows: Array<String>?)

    /** The phone's own signal pictures as they are saved; "-" for none. */
    fun packArt(art: List<Array<String>>?): String = art?.joinToString("|") { it.joinToString("/") } ?: "-"

    fun unpackArt(saved: String): List<Array<String>>? = if (saved == "-") null else saved.split('|').map { it.split('/').toTypedArray() }

    /** An app's name as it is saved: [mark] changes when the app is updated or the phone's language is switched. */
    fun packName(mark: String, name: String): String = "$mark $name"

    /** The saved name, or null when there is none or it may be out of date. */
    fun unpackName(saved: String?, mark: String): String? = saved?.takeIf { it.startsWith("$mark ") }?.substring(mark.length + 1)?.ifEmpty { null }

    fun packIcon(icon: SavedIcon): String = icon.stamp + " " + icon.style + " " + (icon.rows?.joinToString("/") ?: "-")

    /** Reads a saved icon; null for anything damaged, which is then simply converted again. */
    fun unpackIcon(saved: String?, n: Int): SavedIcon? {
        val parts = saved?.split(' ') ?: return null
        if (parts.size != 3 || parts[0].isEmpty() || parts[1] !in ICON_STYLES) return null
        if (parts[2] == "-") return SavedIcon(parts[0], parts[1], null)
        val rows = parts[2].split('/')
        if (rows.size != n || rows.any { r -> r.length != n || r.any { it !in "#d+b." } }) return null
        return SavedIcon(parts[0], parts[1], rows.toTypedArray())
    }

    /** Splits brightness values into three groups that are as different from each other as possible (Otsu's method, for three). */
    private fun cutoffs(values: List<Float>): Pair<Float, Float> {
        val bins = 32
        val p = FloatArray(bins)
        for (v in values) p[(v * bins).toInt().coerceIn(0, bins - 1)] += 1f / values.size
        val w = FloatArray(bins + 1) // running share
        val m = FloatArray(bins + 1) // running share times brightness
        for (b in 0 until bins) {
            w[b + 1] = w[b] + p[b]
            m[b + 1] = m[b] + p[b] * (b + .5f) / bins
        }
        val mean = m[bins]
        var best = -1f
        var cut = Pair(-1, -1)
        for (a in 1 until bins - 1) for (b in a + 1 until bins) {
            val w0 = w[a]
            val w1 = w[b] - w[a]
            val w2 = w[bins] - w[b]
            if (w0 < .08f || w1 < .08f || w2 < .08f) continue // every tone must actually be used
            val d0 = m[a] / w0 - mean
            val d1 = (m[b] - m[a]) / w1 - mean
            val d2 = (m[bins] - m[b]) / w2 - mean
            val score = w0 * d0 * d0 + w1 * d1 * d1 + w2 * d2 * d2
            if (score > best) {
                best = score
                cut = Pair(a, b)
            }
        }
        if (cut.first < 0) {
            val mid = values.sorted()[values.size / 2]
            return Pair(mid, mid)
        }
        return Pair(cut.first.toFloat() / bins, cut.second.toFloat() / bins)
    }

    /** Letters and numbers for the Focus code, without the ones that look alike on a pixel screen (O 0, I 1, S 5, Z 2, B 8). */
    private const val CODE_CHARS = "ACDEFGHJKLMNPQRTUVWXY34679"
    const val CODE_LENGTH = 8

    fun newCode(random: kotlin.random.Random = kotlin.random.Random): String =
        String(CharArray(CODE_LENGTH) { CODE_CHARS[random.nextInt(CODE_CHARS.length)] })

    /** What was typed, without spaces and in capitals, so neither matters. */
    fun cleanCode(typed: String): String = typed.filter { !it.isWhitespace() }.uppercase(java.util.Locale.ROOT)

    const val BREAK_MS = 5 * 60_000L

    /** Whether Focus stops an app from opening now. [freeUntil] is when its five free minutes end, if it has any. */
    fun paused(on: Boolean, picked: List<String>, key: String, freeUntil: Long?, now: Long): Boolean =
        on && key in picked && (freeUntil == null || now >= freeUntil)

    /** What stands between a tap and the app: "app" when the app itself is paused, then "focus", or null when it just opens. */
    fun heldBy(pausedApps: List<String>, key: String, focus: Boolean): String? =
        if (key in pausedApps) "app" else if (focus) "focus" else null

    /** The apps whose notifications are kept off home. Keys are "package/screen"; an icon added from a website is not the browser, and a work copy ("#") is not the personal app. */
    fun quietApps(pausedApps: List<String>): Set<String> =
        pausedApps.filter { "/@" !in it && '#' !in it }.map { it.substringBefore('/') }.toSet()

    /** About how far [steps] is, in tenths of a kilometre or mile. A walking step of a grown-up is about 70 cm. */
    fun distance(steps: Int, miles: Boolean): Int = (steps * .7 / (if (miles) 160.9344 else 100.0)).toInt()

    /** Miles are used on the road in these countries. */
    fun usesMiles(country: String): Boolean = country.uppercase(java.util.Locale.ROOT) in setOf("US", "GB", "LR")

    enum class WallStep { APPLY, GIVE_BACK, SWITCH_OFF, FORGET, NOTHING }

    /**
     * What to do with the phone's own wallpaper. [applied]: this launcher has put a picture there and not taken it
     * back; [ours]: that picture is still the one there; [same]: it still looks like home.
     */
    fun wallStep(isDefault: Boolean, on: Boolean, applied: Boolean, ours: Boolean, same: Boolean): WallStep = when {
        !applied -> if (isDefault && on) WallStep.APPLY else WallStep.NOTHING
        // Someone has picked another wallpaper since. It is never replaced.
        !ours -> if (isDefault && on) WallStep.SWITCH_OFF else WallStep.FORGET
        !isDefault || !on -> WallStep.GIVE_BACK
        !same -> WallStep.APPLY
        else -> WallStep.NOTHING
    }

    enum class LockStep { STAY, WATCH, TAKE_OFF }

    /**
     * What to do with a lock screen picture. Only [ours] is ever touched, and it goes when this launcher was the default
     * while it was there ([watched]) and is not any more. Without ever being the default, the picture simply stays.
     */
    fun lockStep(isDefault: Boolean, ours: Boolean, watched: Boolean): LockStep = when {
        !ours -> LockStep.STAY
        isDefault -> LockStep.WATCH
        else -> if (watched) LockStep.TAKE_OFF else LockStep.STAY
    }

    /** The middle part of a [w] x [h] picture with the shape of the screen: left, top, width, height. */
    fun middle(w: Int, h: Int, screenW: Int, screenH: Int): IntArray {
        val cw = minOf(w.toLong(), h.toLong() * screenW / screenH).toInt().coerceAtLeast(1)
        val ch = minOf(h.toLong(), w.toLong() * screenH / screenW).toInt().coerceAtLeast(1)
        return intArrayOf((w - cw) / 2, (h - ch) / 2, cw, ch)
    }

    /** Small, medium or large, as a multiplier. */
    fun scale(size: String?): Float = when (size) {
        "s" -> .85f
        "l" -> 1.2f
        else -> 1f
    }


    /** "2h 14m", or "14m" under an hour. */
    fun duration(minutes: Int): String =
        if (minutes < 60) "${minutes}m" else "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"

    /** Wi-Fi arcs (0 to 3) from signal strength in dBm. */
    /** Reads Google's reply: a list holding the typed text and then the suggestions. */
    fun suggestions(reply: String): List<String> {
        val list = org.json.JSONArray(reply).optJSONArray(1) ?: return emptyList()
        return (0 until list.length()).map { list.optString(it).trim() }.filter { it.isNotEmpty() }.distinct()
    }

    /**
     * Which icons of the top strip go to the right of the camera hole. [widths] are the icons left to right,
     * each with its gap; [glued] marks one that must stay beside the icon before it. Returns the index of
     * the first icon on the right side, or null if the ones left over do not fit in [leftRoom] either.
     */
    fun splitStrip(widths: List<Int>, glued: List<Boolean>, leftRoom: Int, rightRoom: Int): Int? {
        var first = widths.size
        var used = 0
        while (first > 0 && used + widths[first - 1] <= rightRoom) used += widths[--first]
        while (first < widths.size && first > 0 && glued[first]) first++
        return first.takeIf { widths.take(it).sum() <= leftRoom }
    }

    /**
     * One signal level of the phone's own icon as pixels: '#' lit, 'o' part of the shape but not lit.
     * [full] is how much of each cell the full-strength icon covers and [now] the same for this level, 0 to 1.
     */
    fun signalArt(full: FloatArray, now: FloatArray, w: Int): Array<String> = Array(full.size / w) { y ->
        String(CharArray(w) { x ->
            val i = y * w + x
            if (full[i] < .45f) '.' else if (now[i] >= full[i] * .7f) '#' else 'o'
        })
    }

    /** True if every level lights more than the one before, so it can be read as a signal icon. */
    fun signalReads(levels: List<Array<String>>): Boolean {
        val lit = levels.map { art -> art.sumOf { r -> r.count { it == '#' } } }
        return lit.zipWithNext().all { (a, b) -> b > a }
    }

    /**
     * The short network name beside the bars, as Android writes it. The numbers are Android's
     * own network types; [override] is what the phone asks to show instead (4G+, 5G).
     */
    fun networkLabel(type: Int, override: Int): String = when (override) {
        1, 2 -> "LTE+"
        3 -> "5G"
        4, 5 -> "5G+"
        else -> when (type) {
            20 -> "5G"
            13, 19 -> "LTE"
            15 -> "H+"
            8, 9, 10 -> "H"
            3, 5, 6, 12, 14, 17 -> "3G"
            4, 7 -> "1X"
            2 -> "E"
            1, 16 -> "G"
            else -> ""
        }
    }

    /** The same for icons with five steps, at plain Android's own limits. */
    fun wifiLevel5(rssi: Int): Int = listOf(-88, -77, -66, -55).count { rssi >= it }

    /** Whether the signal icon gets the phone's sign: mobile data is off, or it is in use and leads nowhere. */
    fun mobileTrouble(dataOff: Boolean, inUse: Boolean, works: Boolean): Boolean = dataOff || (inUse && !works)

    /** "auto" keeps the phone's own bar wherever its look is not [known]. */
    fun phonesBar(choice: String?, known: Boolean): Boolean = when (choice) {
        "pixo" -> false
        "phone" -> true
        else -> !known
    }

    /** Which part of an icon [w] wide makes room for the sign in its lower right corner: the last [bite] columns. */
    fun cutForMark(mark: Mark, x: Int, y: Int, w: Int, bite: Int = 4): Boolean = when (mark) {
        Mark.NONE -> false
        Mark.BANG -> x >= w - bite && y >= 3
        Mark.CROSS -> x >= w - bite && y >= 5
    }

    fun wifiLevel(rssi: Int): Int = when {
        rssi >= -60 -> 3
        rssi >= -72 -> 2
        rssi >= -82 -> 1
        else -> 0
    }

    /**
     * Steps for today from the phone's step sensor, which only counts since the last restart.
     * [day] is today's date as a number, [last] the sensor's running total at the time [at], and [boot]
     * the phone's own count of restarts (-1 if not known).
     */
    class StepState(val day: Int, val base: Long, val carry: Long, val last: Long, val boot: Int = -1, val at: Long = 0) {
        fun today(): Int = (carry + last - base).coerceAtLeast(0).toInt()

        fun save() = "$day|$base|$carry|$last|$boot|$at"

        companion object {
            /** Versions up to 0.2.4 saved only the first four numbers. */
            fun read(saved: String?): StepState? {
                val p = saved?.split('|')?.map { it.toLongOrNull() ?: return null } ?: return null
                if (p.size != 4 && p.size != 6) return null
                return StepState(p[0].toInt(), p[1], p[2], p[3], p.getOrNull(4)?.toInt() ?: -1, p.getOrNull(5) ?: 0)
            }
        }
    }

    /** The steps [saved] earlier on this [day], or null when there are none from today. */
    fun stepsBefore(saved: String?, day: Int): Int? = StepState.read(saved)?.takeIf { it.day == day }?.today()

    /** Someone who looks at home this late has, most likely, few steps left that day. */
    private const val LATE_MS = 3 * 60 * 60 * 1000L

    /**
     * The next state for a new sensor value [counter], read at [now]. [midnight] is when today began and [bootAt] when
     * the phone was started. Steps between the last look and this one belong to today if that look was today or
     * late yesterday; after an earlier look nobody can say, so they are left out.
     */
    fun steps(old: StepState?, day: Int, counter: Long, boot: Int, now: Long, midnight: Long, bootAt: Long): StepState {
        // On a phone that does not start again from zero the number is far too high for the time since the start.
        val fromZero = counter <= (now - bootAt).coerceAtLeast(0) / 1000 * 4
        val today = bootAt >= midnight && fromZero
        if (old == null) return StepState(day, if (today) 0 else counter, 0, counter, boot, now)
        val known = boot >= 0 && old.boot >= 0
        val restarted = if (known) boot != old.boot && fromZero else counter < old.last
        // Without a restart the total cannot shrink: this is an old value the sensor had kept.
        if (!restarted && counter < old.last && (known && boot == old.boot)) return if (old.day == day) old else StepState(day, old.last, 0, old.last, boot, now)
        if (old.day == day) {
            return if (restarted) StepState(day, 0, old.today().toLong(), counter, boot, now) else StepState(day, old.base, old.carry, counter, boot, now)
        }
        val late = old.at < midnight && old.at >= midnight - LATE_MS
        val base = when {
            restarted -> if (today) 0 else counter
            late && counter >= old.last -> old.last
            else -> counter
        }
        return StepState(day, base, 0, counter, boot, now)
    }

    /**
     * The number of steps to show, from two sources. Android's Health Connect knows the whole day but is a minute or more
     * behind; the sensor is quick but only sees what happens while it is listened to. So new steps are added at once, and
     * Health Connect corrects the number upwards at any time, and downwards when nobody has walked for two minutes.
     */
    class DayCount {
        private var day = -1
        private var sensor: Int? = null
        private var shaken = 0
        private var walkedAt = 0L
        var shown: Int? = null
            private set

        private fun turn(d: Int) {
            if (d == day) return
            day = d
            sensor = null
            shaken = 0
            shown = null
            walkedAt = 0
        }

        /**
         * The sensor has counted [count] steps today, of which [shaken] were only the phone being shaken.
         * [alone]: there is no Health Connect to ask. [first]: see [health].
         */
        fun sensor(d: Int, count: Int, now: Long, alone: Boolean, first: Boolean, shaken: Int = 0) {
            turn(d)
            val more = count - (sensor ?: count)
            val real = more - (if (sensor == null) 0 else shaken - this.shaken)
            sensor = count
            this.shaken = shaken
            if (alone) {
                shown = (count - shaken).coerceAtLeast(0)
                return
            }
            if (more > 0) {
                shown = shown?.plus(real.coerceAtLeast(0))
                walkedAt = now // also after shaking: Health Connect does not know those steps yet
            }
            if (first) shown = shown?.coerceAtLeast(count - shaken)
        }

        /** Health Connect has [total] steps for today. On the [first] day it may have begun in the middle, so the higher number counts. */
        fun health(d: Int, total: Int, now: Long, first: Boolean) {
            turn(d)
            // Health Connect listens to the same sensor, so the shaken steps are in its total too.
            val real = (total - shaken).coerceAtLeast(0)
            val n = if (first) maxOf(real, (sensor ?: 0) - shaken) else real
            val s = shown
            if (s == null || n > s || now - walkedAt > SETTLED_MS) shown = n
        }

        private companion object {
            const val SETTLED_MS = 2 * 60 * 1000L
        }
    }

    /**
     * Tells shaking the phone from walking with it, by how strong the movement is. Fed with the motion sensor's total
     * acceleration; times are milliseconds of one clock.
     */
    class Shake {
        private class Second(val at: Long) {
            var sum = 0.0
            var n = 0
            val strength get() = sqrt(sum / n)
        }

        private val seconds = ArrayDeque<Second>()

        fun add(at: Long, acceleration: Double) {
            val s = seconds.lastOrNull()?.takeIf { it.at == at / 1000 } ?: Second(at / 1000).also { seconds.addLast(it) }
            val d = acceleration - GRAVITY
            s.sum += d * d
            s.n++
            while (seconds.size > KEEP) seconds.removeFirst()
        }

        /** Whether the movement between [from] and [to] was mostly shaking. Seconds in which the phone lay still do not count. */
        fun shaken(from: Long, to: Long): Boolean {
            val moved = seconds.filter { it.at in from / 1000..to / 1000 && it.strength > STILL }
            return moved.isNotEmpty() && moved.count { it.strength > STRONG } * 2 > moved.size
        }

        private companion object {
            const val GRAVITY = 9.81
            const val STILL = .7
            /** Walking is about 1 to 4, a run up to about 8. */
            const val STRONG = 9.0
            const val KEEP = 20
        }
    }

    /**
     * Is the person walking right now? Yes after [START] steps close together, so that picking up the phone does not count;
     * no when [quiet] milliseconds have passed without a step. Times are milliseconds of one clock.
     */
    class Walk(private val quiet: Long = 3000, private val window: Long = 4000) {
        private val times = ArrayDeque<Long>()
        private var walking = false

        /** [count] steps were made at [at], and it is now [now]. Ones that arrive late say nothing about this moment. */
        fun step(at: Long, now: Long, count: Int = 1) {
            if (now - at > quiet) return
            repeat(count.coerceAtMost(START)) { times.addLast(at) }
            while (times.size > START) times.removeFirst()
            if (times.size == START && at - times.first() <= window) walking = true
        }

        fun walking(now: Long): Boolean {
            val last = times.lastOrNull()
            if (last == null || now - last > quiet) {
                walking = false
                times.clear()
            }
            return walking
        }

        private companion object {
            const val START = 4
        }
    }

    /** The same for one event in two calendars, or written a little differently: its name on its day. */
    fun eventKey(title: String, day: Long): String = title.lowercase().filterNot { it.isWhitespace() } + "|" + day

    /**
     * Home says every event only once. [event] and [holiday] are what those two blocks show, or null if they are off or
     * empty. The list under the calendar ([list] = it is switched on) takes the next [room] things after them. The second
     * value is whether the holiday and alarm line may still name the holiday [next].
     */
    fun <T> showOnce(coming: List<T>, key: (T) -> String, event: String?, holiday: String?, next: String?, list: Boolean, room: Int = 2): Pair<List<T>, Boolean> {
        val said = setOfNotNull(event, holiday)
        val rest = if (list) coming.filter { key(it) !in said }.distinctBy(key).take(room) else emptyList()
        return rest to (next != null && next !in said && rest.none { key(it) == next })
    }

    /** Something on home that the cat must not cover. */
    class Box(val left: Int, val top: Int, val right: Int, val bottom: Int)

    /** A line the cat can sit on, at height [y], with everything around it in [taken]. */
    class Shelf(val name: String, val y: Int, val left: Int, val right: Int, val taken: List<Box>)

    /** The cat's left and top edge when it sits on the line called [name]. */
    data class Spot(val name: String, val x: Int, val y: Int)

    /**
     * The free place closest to [wantX] (left edge) and [wantY] (the line under its feet) for a cat of [size], or null
     * when it would cover something everywhere. The top eighth of its picture is empty and may touch what is above.
     */
    fun catSpot(shelves: List<Shelf>, wantX: Int, wantY: Int, size: Int): Spot? {
        var best: Spot? = null
        var least = Double.MAX_VALUE
        for (s in shelves) {
            val last = s.right - size
            if (last < s.left) continue
            val near = s.taken.filter { it.bottom > s.y - size + size / 8 && it.top < s.y }
            // The closest free place is where it was wanted, at an end of the line, or right beside something.
            val tries = listOf(wantX.coerceIn(s.left, last), s.left, last) + near.flatMap { listOf(it.left - size, it.right) }
            for (x in tries) {
                if (x < s.left || x > last || near.any { it.left < x + size && it.right > x }) continue
                val far = hypot((x - wantX).toDouble(), (s.y - wantY).toDouble())
                if (far < least) {
                    least = far
                    best = Spot(s.name, x, s.y - size)
                }
            }
        }
        return best
    }

    /**
     * The free place closest to [wantX], [wantY] (left and top edge) for a cat of [size] inside [area], or null when there
     * is none: the wanted place itself, or right beside, above or under what is in the way.
     */
    fun freeSpot(area: Box, taken: List<Box>, wantX: Int, wantY: Int, size: Int): Pair<Int, Int>? {
        val lastX = area.right - size
        val lastY = area.bottom - size
        if (lastX < area.left || lastY < area.top) return null
        val head = size / 8 // empty in every picture of the cat
        fun free(x: Int, y: Int) = taken.none { it.left < x + size && it.right > x && it.top < y + size && it.bottom > y + head }
        val x0 = wantX.coerceIn(area.left, lastX)
        val y0 = wantY.coerceIn(area.top, lastY)
        if (free(x0, y0)) return x0 to y0
        val xs = (listOf(x0, area.left, lastX) + taken.flatMap { listOf(it.left - size, it.right) }).filter { it in area.left..lastX }.distinct()
        val ys = (listOf(y0, area.top, lastY) + taken.flatMap { listOf(it.top - size, it.bottom - head) }).filter { it in area.top..lastY }.distinct()
        var best: Pair<Int, Int>? = null
        var least = Long.MAX_VALUE
        for (x in xs) for (y in ys) {
            val dx = (x - x0).toLong()
            val dy = (y - y0).toLong()
            val far = dx * dx + dy * dy
            if (far < least && free(x, y)) {
                least = far
                best = x to y
            }
        }
        return best
    }

    /**
     * Where a cat was put that sits on no line: [x] is how far across home (0 to 1), [feet] how far under the top of [block],
     * and [all] how far under the top of all blocks, for when that block is gone. [first]: it was put on the first page.
     */
    data class CatPlace(val block: String, val x: Float, val feet: Float, val all: Float, val first: Boolean) {
        override fun toString() = "$block|$x|$feet|$all|${if (first) 1 else 0}"
    }

    /** Null for the other kinds of place: beside the steps, or on a line ("event#0|0.95"). */
    fun catPlace(saved: String?): CatPlace? {
        val p = saved?.split('|') ?: return null
        if (p.size != 5) return null
        val n = p.subList(1, 4).map { it.toFloatOrNull()?.takeIf { f -> f.isFinite() } ?: return null }
        return CatPlace(p[0], n[0].coerceIn(0f, 1f), n[1], n[2], p[4] == "1")
    }

    /** Home blocks, in their default order. The small ones sit two to a row. */
    val BLOCKS = listOf("clock", "weather", "info", "music", "month", "upcoming", "event", "holiday", "screen", "steps", "focus", "tasks", "alerts", "apps")
    val SMALL = setOf("event", "holiday", "screen", "steps", "focus")

    /** Blocks that need notification access, which the light edition does not have. */
    private val NEED_ACCESS = setOf("alerts")

    fun forEdition(list: List<Pair<String, Boolean>>, full: Boolean) = if (full) list else list.filter { it.first !in NEED_ACCESS }

    /** The three home layouts are only starting points: which blocks are on, and in what order. */
    fun presetBlocks(layout: String): List<Pair<String, Boolean>> {
        val on = when (layout) {
            "list" -> listOf("clock", "weather", "info", "music", "alerts", "apps")
            "calendar" -> listOf("clock", "weather", "music", "alerts", "month", "upcoming", "apps")
            else -> listOf("clock", "weather", "music", "alerts", "event", "holiday", "screen", "steps", "apps")
        }
        return on.map { it to true } + BLOCKS.filter { it !in on }.map { it to false }
    }

    /** Reads the saved block list, ignoring anything unknown and adding blocks that are new since it was saved. */
    fun parseBlocks(saved: String?, layout: String): List<Pair<String, Boolean>> {
        if (saved.isNullOrEmpty()) return presetBlocks(layout)
        val out = ArrayList<Pair<String, Boolean>>()
        for (part in saved.split(',')) {
            val key = part.substringBefore(':')
            if (key in BLOCKS && out.none { it.first == key }) out.add(key to part.endsWith(":1"))
        }
        for (key in BLOCKS) if (out.none { it.first == key }) out.add(key to false)
        return out
    }

    fun formatBlocks(list: List<Pair<String, Boolean>>): String = list.joinToString(",") { it.first + ":" + if (it.second) "1" else "0" }

    /**
     * Switches a block on or off. One that is switched on below the apps, where the unused blocks wait, moves up:
     * next to the other small ones, or right above the apps. The month and its list are tall, so they stay below.
     */
    fun toggleBlock(list: List<Pair<String, Boolean>>, key: String): List<Pair<String, Boolean>> {
        val at = list.indexOfFirst { it.first == key }
        if (at < 0) return list
        val out = list.toMutableList()
        out[at] = key to !list[at].second
        val apps = out.indexOfFirst { it.first == "apps" }
        if (!out[at].second || at < apps || !out[apps].second || key == "month" || key == "upcoming") return out
        val small = if (key in SMALL) out.subList(0, apps).indexOfLast { it.second && it.first in SMALL } else -1
        return move(out, at, if (small >= 0) small + 1 else apps)
    }

    /** Puts [block] right before [before], or right after [after] when there is nothing to put it before. */
    fun moveBlock(list: List<Pair<String, Boolean>>, block: String, before: String?, after: String?): List<Pair<String, Boolean>> {
        val it = list.firstOrNull { it.first == block } ?: return list
        val rest = list - it
        val at = if (before != null) rest.indexOfFirst { it.first == before } else rest.indexOfFirst { it.first == after }.let { if (it < 0) -1 else it + 1 }
        return if (at < 0) list else rest.subList(0, at) + it + rest.subList(at, rest.size)
    }

    /** Two blocks trade places. */
    fun swapBlocks(list: List<Pair<String, Boolean>>, a: String, b: String): List<Pair<String, Boolean>> {
        val one = list.firstOrNull { it.first == a } ?: return list
        val two = list.firstOrNull { it.first == b } ?: return list
        return list.map { if (it.first == a) two else if (it.first == b) one else it }
    }

    /** The cat's saved place names the first block of its row. When blocks [a] and [b] trade places, the cat stays where it is. */
    fun swapPlace(saved: String?, a: String, b: String): String? {
        val name = saved?.takeWhile { it != '|' && it != '#' } ?: return saved
        return if ('|' !in saved) saved else (if (name == a) b else if (name == b) a else name) + saved.drop(name.length)
    }

    fun <T> move(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        val out = list.toMutableList()
        out.add(to, out.removeAt(from))
        return out
    }

    /** [shown] are the apps seen on home, a part of [all]. Moves one of them and leaves the others that are not shown in place. */
    fun reorder(all: List<String>, shown: List<String>, from: Int, to: Int): List<String> {
        val next = move(shown, from, to).iterator()
        val seen = shown.toSet()
        return all.map { if (it in seen && next.hasNext()) next.next() else it }
    }

    /** Where the hour and minute hands point, in degrees from the top. */
    fun clockHands(hour24: Int, minute: Int): Pair<Double, Double> = Pair((hour24 % 12) * 30 + minute * .5, minute * 6.0)

    /** Clock digits for the seven-segment font, where '!' is an unlit digit. */
    fun clockDigits(hour24: Int, minute: Int, use24: Boolean): String {
        val mm = minute.toString().padStart(2, '0')
        if (use24) return hour24.toString().padStart(2, '0') + ":" + mm
        val h = if (hour24 % 12 == 0) 12 else hour24 % 12
        return (if (h < 10) "!$h" else "$h") + ":" + mm
    }
}
