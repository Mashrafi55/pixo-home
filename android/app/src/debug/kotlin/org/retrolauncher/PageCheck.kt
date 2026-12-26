package org.retrolauncher

import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.AbsListView
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import java.io.File

/**
 * Test builds only ("--es what pages"). Opens every page in every font on this screen, scrolls through it, and writes to
 * files/pages.txt what is cut, shortened, on top of something else, too small to tap, or has no spoken name.
 */
class PageCheck(private val a: HomeActivity) {
    private val main = Handler(Looper.getMainLooper())
    private val wrong = LinkedHashMap<String, LinkedHashSet<String>>()
    private val was = a.prefs.font
    private val fonts = listOf("lcd", "pixel", "dot", "type")
    private var looked = 0

    private fun pages(): List<Pair<String, () -> Screen>> {
        val e = a.repo.apps.first()
        val all = arrayListOf<Pair<String, () -> Screen>>(
            "All apps" to { AllAppsScreen(a) }, "Search" to { SearchScreen(a) }, "Setup" to { SetupScreen(a) }, "Focus" to { FocusScreen(a) },
            "Paused" to { PausedScreen(a, e) }, "About" to { AboutScreen(a) }, "How to use" to { HelpScreen(a) }, "Clock" to { ClockScreen(a) }, "Place" to { PlaceScreen(a) },
            "Animations" to { MovesScreen(a) }, "Cat" to { CatScreen(a) }, "Wallpaper" to { WallScreen(a) }, "Wallpaper lock" to { WallScreen(a, true) },
            "Edit home" to { EditHomeScreen(a) }, "Arrange apps" to { EditAppsScreen(a) }, "Icon" to { IconStyleScreen(a, e) }, "Icons" to { IconsScreen(a) },
            "Tasks" to { TasksScreen(a) },
        )
        if (Edition.FULL) all += listOf("Lock" to { LockTapScreen(a) }, "Notification access" to { NotifyAccessScreen(a) }, "Notifications" to { NotificationsScreen(a) })
        return all
    }

    fun start() = font(0)

    private fun font(i: Int) {
        if (i == fonts.size) return done()
        a.prefs.font = fonts[i]
        HomeActivity::class.java.getDeclaredField("ui").apply { isAccessible = true }.set(a, Ui(a, a.prefs))
        page(i, 0, pages())
    }

    private fun page(f: Int, i: Int, list: List<Pair<String, () -> Screen>>) {
        if (i == list.size) return font(f + 1)
        val s = list[i].second()
        a.open(s)
        main.postDelayed({
            var steps = 0
            fun go() {
                look("${list[i].first} [${fonts[f]}]", s)
                val sc = scroller(s)
                if (sc is ScrollView && sc.canScrollVertically(1) && steps++ < 12) {
                    sc.scrollBy(0, sc.height * 3 / 4)
                    main.postDelayed({ go() }, 40)
                } else page(f, i + 1, list)
            }
            go()
        }, 330)
    }

    private fun scroller(v: View): View? = if (v is ScrollView || v is AbsListView) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { scroller(g.getChildAt(it)) } }

    private fun bad(what: String, where: String) {
        wrong.getOrPut(what) { LinkedHashSet() } += where
    }

    private class Seen(val name: String, val r: Rect)

    private fun look(where: String, s: Screen) {
        looked++
        val seen = ArrayList<Seen>()
        val all = Rect(0, 0, s.width, s.height - s.paddingBottom)
        walk(where, s, s, all, false, seen)
        for (i in seen.indices) for (j in i + 1 until seen.size) if (Rect.intersects(seen[i].r, seen[j].r)) bad("texts overlap", "$where ${seen[i].name} and ${seen[j].name}")
        scroller(s)?.let { if (it.height < 110 * a.ui.s) bad("little room to scroll", "$where ${(it.height / a.ui.s).toInt()}") }
    }

    private fun walk(where: String, v: View, root: ViewGroup, clip: Rect, scrolls: Boolean, out: MutableList<Seen>) {
        if (v.visibility != View.VISIBLE || v is Space) return
        val r = Rect(0, 0, v.width, v.height)
        if (v !== root) {
            root.offsetDescendantRectToMyCoords(v, r)
            r.offset(v.scrollX, v.scrollY) // a view's own scrolling does not move the view itself
        }
        val name = (v as? TextView)?.text?.toString()?.ifEmpty { null } ?: v.contentDescription?.toString() ?: v.javaClass.simpleName
        if (v !== root && !scrolls && v.height > 0 && (r.bottom > clip.bottom + 1 || r.right > clip.right + 1 || r.left < -1 || r.top < -1)) bad("cut by the edge", "$where $name $r")
        if (v.isClickable && v !== root && v.height > 0) {
            val dp = a.resources.displayMetrics.density
            if (v.width / dp < 24 || v.height / dp < 24) bad("small to tap", "$where $name ${(v.width / dp).toInt()}x${(v.height / dp).toInt()}dp")
            if (spoken(v).isBlank()) bad("no spoken name", "$where ${v.javaClass.simpleName} $r")
        }
        if (v is TextView) {
            val l = v.layout
            if (l != null && v.text.isNotEmpty()) {
                if ((0 until l.lineCount).any { l.getEllipsisCount(it) > 0 }) bad("shortened", "$where $name")
                val need = l.getLineBaseline(l.lineCount - 1)
                if (v !is EditText && need + v.totalPaddingTop > v.height + 1) bad("text cut at the bottom", "$where $name")
                val from = (0 until l.lineCount).minOf { l.getLineLeft(it) }.toInt()
                val to = (0 until l.lineCount).maxOf { l.getLineRight(it) }.toInt()
                val t = Rect(r.left + v.totalPaddingLeft + from, r.top + v.totalPaddingTop + l.getLineBaseline(0) - (v.textSize * .55f).toInt(), r.left + v.totalPaddingLeft + to, r.top + v.totalPaddingTop + need)
                if (v !is EditText && to - from > v.width + 1) bad("text wider than its place", "$where $name")
                if (Rect.intersects(t, clip) && t.intersect(clip)) out += Seen("\"${name.take(40)}\"", t)
            }
        }
        if (v is ViewGroup) {
            val inner = scrolls || v is ScrollView || v is AbsListView || v is HorizontalScrollView
            val c = if (v is ScrollView || v is AbsListView) Rect(r).also { if (!it.intersect(clip)) return } else clip
            for (i in 0 until v.childCount) walk(where, v.getChildAt(i), root, c, inner, out)
        }
    }

    private fun spoken(v: View): String = (v.contentDescription ?: (v as? EditText)?.hint ?: (v as? TextView)?.text)?.toString().orEmpty() +
        ((v as? ViewGroup)?.let { g -> (0 until g.childCount).joinToString("") { spoken(g.getChildAt(it)) } } ?: "")

    private fun done() {
        a.prefs.font = was
        val dm = a.resources.displayMetrics
        val text = StringBuilder("${dm.widthPixels}x${dm.heightPixels} at ${dm.densityDpi}, text ${a.resources.configuration.fontScale}: $looked views, ${wrong.values.sumOf { it.size }} notes\n")
        for ((what, list) in wrong) {
            text.append("$what: ${list.size}\n")
            for (l in list) text.append("   $l\n")
        }
        File(a.filesDir, "pages.txt").writeText(text.append("END\n").toString())
        a.closeScreen()
        a.recreate()
    }

    companion object {
        /** The launcher that is on the screen now. */
        fun home(): HomeActivity? {
            val c = Class.forName("android.app.ActivityThread")
            val t = c.getMethod("currentActivityThread").invoke(null)
            val m = c.getDeclaredField("mActivities").apply { isAccessible = true }.get(t) as Map<*, *>
            return m.values.firstNotNullOfOrNull { r -> r!!.javaClass.getDeclaredField("activity").apply { isAccessible = true }.get(r) as? HomeActivity }
        }
    }
}
