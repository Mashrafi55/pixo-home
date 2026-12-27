package org.retrolauncher

import android.app.Activity
import android.app.Application
import android.graphics.Rect
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import java.io.File

/**
 * Test builds only ("--es what sizes"). Shows home with every mix of icon size, status bar size, layout and number of
 * notifications on this screen, measures it, and writes what is wrong to files/sizes.txt. "--ez fonts true" goes through
 * the other fonts instead. It has its own way of finding what the cat covers, so it does not repeat a mistake of Pet.
 */
class SizeCheck(private val app: Application, private val fonts: Boolean) : Application.ActivityLifecycleCallbacks {
    private class Mix(val icon: String, val bar: String, val layout: String, val font: String)

    private val main = Handler(Looper.getMainLooper())
    private val prefs = Prefs(app)
    private val before = app.getSharedPreferences("prefs", 0).all.toMap()
    private val mixes = ArrayList<Mix>()
    private val wrong = LinkedHashMap<String, ArrayList<String>>()
    private var at = -1
    private var looked = 0

    fun start() {
        val layouts = listOf("dashboard", "list", "calendar", "own")
        if (fonts) for (f in listOf("lcd", "dot", "type")) for (l in layouts) for (i in listOf("m", "l")) mixes += Mix(i, "m", l, f)
        else for (i in listOf("s", "m", "l")) for (b in listOf("s", "m", "l", "phone")) for (l in layouts) mixes += Mix(i, b, l, "pixel")
        app.registerActivityLifecycleCallbacks(this)
        next()
    }

    private fun next() {
        at++
        if (at >= mixes.size) return done()
        val m = mixes[at]
        prefs.font = m.font
        prefs.put("iconSize", m.icon)
        prefs.put("topSize", if (m.bar == "phone") "m" else m.bar)
        prefs.topBar = if (m.bar == "phone") "phone" else "pixo"
        prefs.layout = if (m.layout == "own") "dashboard" else m.layout
        prefs.put("blocks", if (m.layout == "own") OWN else null)
        prefs.put("catAt-" + prefs.layout, null as String?)
        val a = act
        if (a == null) app.startActivity(android.content.Intent(app, HomeActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) else a.recreate()
    }

    private var act: HomeActivity? = null

    override fun onActivityResumed(a: Activity) {
        if (a !is HomeActivity || at >= mixes.size) return
        act = a
        main.postDelayed({ if (act === a) states(a, 0) }, 220)
    }

    /** None, one and three notifications, on the same home. */
    private fun states(a: HomeActivity, n: Int) {
        if (n > 2) return next()
        val count = listOf(0, 1, 3)[n]
        field(NotifyService::class.java, "alerts").set(null, List(count) { Alert("k$it", "com.android.settings", "Friend ${it + 1}", "Hello there", -1, true, 0L, null, false) })
        val home = home(a)
        // Three rows of apps, or home may be too short to show how rows behave that do not fit.
        if (prefs.favourites.orEmpty().size < 12 && a.repo.apps.size >= 12) prefs.favourites = a.repo.apps.take(12).map { it.key }
        home.onNotifications()
        main.postDelayed({
            look(a, home, count)
            states(a, n + 1)
        }, 60)
    }

    private fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }
    private fun home(a: HomeActivity) = field(HomeActivity::class.java, "home").get(a) as HomeScreen
    private fun <T> HomeScreen.get(name: String): T {
        @Suppress("UNCHECKED_CAST")
        return field(HomeScreen::class.java, name).get(this) as T
    }

    private fun bad(what: String, where: String) {
        wrong.getOrPut(what) { ArrayList() } += where
    }

    private class Seen(val name: String, val r: Rect, val text: Boolean, val scrolls: Boolean)

    private fun boxes(v: View, root: ViewGroup, skip: View, out: MutableList<Seen>, scrolls: Boolean = false) {
        if (v === skip || v.visibility != View.VISIBLE || v is Space || v.width == 0 || v.height == 0) return
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) boxes(v.getChildAt(i), root, skip, out, scrolls || v is ScrollView)
            return
        }
        if (v.javaClass == View::class.java) return
        val r = Rect(0, 0, v.width, v.height)
        root.offsetDescendantRectToMyCoords(v, r)
        if (v is TextView) {
            val l = v.layout ?: return
            if (v.text.isEmpty()) return
            val from = (0 until l.lineCount).minOf { l.getLineLeft(it) }.toInt()
            val to = (0 until l.lineCount).maxOf { l.getLineRight(it) }.toInt()
            // From the top of the capitals to the line the letters stand on.
            val top = r.top + v.totalPaddingTop + l.getLineBaseline(0) - (v.textSize * .55f).toInt()
            r.set(r.left + from, top, r.left + to, r.top + v.totalPaddingTop + l.getLineBaseline(l.lineCount - 1))
            if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) short += v.text.toString()
        }
        if (v is ClockView) v.drawn().let { (a, b) -> r.set(r.left + a, r.top, r.left + b, r.bottom) }
        out += Seen(if (v is TextView) "\"${v.text}\"" else v.javaClass.simpleName + (v.contentDescription?.let { " $it" } ?: ""), r, v is TextView, scrolls)
    }

    private var onPage = 0
    private val low = HashSet<String>()
    private val short = java.util.TreeSet<String>()

    /** Where the lowest icon or name in [row] ends; the room under it may go below the fold. */
    private fun drawnTo(apps: LinearLayout, row: View): Int {
        if (row is TextView || row is IconView) return Rect(0, 0, row.width, row.height).also { apps.offsetDescendantRectToMyCoords(row, it) }.bottom
        return (row as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).maxOfOrNull { drawnTo(apps, g.getChildAt(it)) } } ?: 0
    }

    private fun look(a: HomeActivity, home: HomeScreen, count: Int) {
        looked++
        val m = mixes[at]
        val where = "${m.layout} icons=${m.icon} bar=${m.bar} font=${m.font} notes=$count"
        val scroll = home.get<ScrollView>("scroll")
        val column = home.get<LinearLayout>("column")
        val apps = home.get<LinearLayout>("favourites")
        val pet = home.get<Pet>("pet")
        val ui = a.ui
        val page = scroll.height

        // The rows of apps: how many are on the first page, and whether one is cut.
        val rows = (0 until apps.childCount).map { apps.top + apps.getChildAt(it).top to apps.top + apps.getChildAt(it).bottom }
        val whole = (0 until apps.childCount).count { apps.top + drawnTo(apps, apps.getChildAt(it)) <= page + 2 }
        for ((i, r) in rows.withIndex()) if (apps.getChildAt(i).visibility == View.VISIBLE && r.first < page - 2 && apps.top + drawnTo(apps, apps.getChildAt(i)) > page + 2) bad("an app row is cut", "$where (${r.first}-${r.second} of $page)")
        for (i in 1 until rows.size) if (rows[i].first != rows[i - 1].second) bad("app rows not evenly spaced", "$where (row ${i + 1}: ${rows[i].first - rows[i - 1].second} px)")
        if (count == 0) onPage = whole
        if (onPage > 0 && whole == 0 && rows.isNotEmpty()) {
            // Its place without the room that was added to push it down.
            val push = home.get<List<Triple<View, Int, Int>>>("moved").sumOf { (v, h, top) -> (if (v is Space) v.height - maxOf(h, ui.px(10f)) else (v.layoutParams as LinearLayout.LayoutParams).topMargin - top).coerceAtLeast(0) }
            bad("no apps left on the first page", "$where (${((rows[0].second - page - push) / ui.s).toInt()} missing)")
        }
        if (rows.isNotEmpty() && whole > 0) {
            val above = (0 until column.indexOfChild(apps)).map { column.getChildAt(it) }.filter { it.visibility == View.VISIBLE && it !is Space }.maxOfOrNull { it.bottom } ?: 0
            val gap = rows[0].first - above
            val after = (column.indexOfChild(apps) + 1 until column.childCount).map { column.getChildAt(it) }.firstOrNull { it.visibility == View.VISIBLE && it !is Space }?.top ?: page
            val under = minOf(after, page) - rows[whole - 1].second
            if (gap > ui.px(40f) && gap > under + ui.px(24f)) bad("big gap above the apps", "$where (above ${(gap / ui.s).toInt()}, under ${(under / ui.s).toInt()})")
        }

        val all = ArrayList<Seen>()
        boxes(home, home, pet.view, all)
        // What lies further down is behind the search line, where nobody sees it.
        all.removeAll { it.scrolls && it.r.bottom > scroll.bottom }
        for (s in all) if (s.r.left < 0 || s.r.right > home.width) bad("runs off the side", "$where ${s.name}")
        val strip = field(HomeActivity::class.java, "strip").get(a) as View
        if (strip.visibility == View.VISIBLE) all.minOfOrNull { it.r.top }?.let { if (it < strip.bottom) bad("under the status bar", "$where ($it < ${strip.bottom})") }
        for (i in all.indices) for (j in i + 1 until all.size) if (all[i].text && all[j].text && Rect.intersects(all[i].r, all[j].r)) bad("texts overlap", "$where ${all[i].name} and ${all[j].name}")

        low.clear()
        if (all.none { it.name == "\"${a.getString(R.string.steps)}\"" }) low += "steps"

        // The cat at its first place, and put on spots all over home.
        val key = "catAt-" + a.prefs.layout
        cat(home, pet, all, "$where cat=first")
        for (x in listOf(0f, .35f, .7f, 1f)) for (y in listOf(0f, .3f, .6f, .9f)) {
            a.prefs.put(key, Logic.CatPlace("none", x, 0f, y * page / ui.s, true).toString())
            pet.place()
            cat(home, pet, all, "$where cat=$x,$y")
        }
        a.prefs.put(key, null as String?)
        pet.place()
    }

    private fun cat(home: ViewGroup, pet: Pet, all: List<Seen>, where: String) {
        val v = pet.view
        // Beside the steps it goes down with them when they do not fit any more.
        if (v.visibility != View.VISIBLE && where.endsWith("first") && "steps" in low) return
        if (v.visibility != View.VISIBLE) return bad("the cat is not there", where)
        if (v.left < 0 || v.right > home.width || v.top < 0 || v.bottom > home.height) bad("the cat is off the screen", where)
        if (v.clipBounds != null) bad("the cat is cut", where)
        val r = Rect(v.left, v.top + v.height / 8, v.right, v.bottom)
        for (s in all) if (Rect.intersects(r, s.r)) bad("the cat covers something", "$where ${s.name}")
    }

    private fun done() {
        app.unregisterActivityLifecycleCallbacks(this)
        val dm = app.resources.displayMetrics
        val text = StringBuilder("${dm.widthPixels}x${dm.heightPixels} at ${dm.densityDpi}: $looked homes, ${wrong.values.sumOf { it.size }} faults\n")
        for ((what, list) in wrong) {
            text.append("$what: ${list.size}\n")
            for (l in list.take(8)) text.append("   $l\n")
        }
        text.append("shortened: ${short.joinToString(" / ")}\nEND\n")
        File(app.filesDir, "sizes.txt").writeText(text.toString())
        val e = app.getSharedPreferences("prefs", 0).edit().clear()
        for ((k, v) in before) when (v) {
            is String -> e.putString(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Long -> e.putLong(k, v)
            is Int -> e.putInt(k, v)
            is Float -> e.putFloat(k, v)
        }
        e.commit()
        act?.recreate()
    }

    override fun onActivityCreated(a: Activity, b: Bundle?) = Unit
    override fun onActivityStarted(a: Activity) = Unit
    override fun onActivityPaused(a: Activity) = Unit
    override fun onActivityStopped(a: Activity) = Unit
    override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
    override fun onActivityDestroyed(a: Activity) = Unit

    private companion object {
        const val OWN = "clock:1,weather:1,alerts:1,music:1,screen:1,event:1,holiday:1,apps:1,info:1,tasks:1,month:1,upcoming:1"
    }
}
