package org.retrolauncher

import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import android.view.animation.AccelerateInterpolator
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import kotlin.math.hypot

/**
 * The cat on home. It lies in a layer above the blocks and takes no room from them. It sits beside the steps ([seat]),
 * or on one of the thin lines, where it never covers a text or a picture. A tap makes it happy, holding and dragging
 * moves it, and holding alone opens its page.
 *
 * Its place is saved as the line's name and how far along it sits, so it stays the same with other letters and sizes.
 * Lines are named after their block ("weather#0"); [part] tells the block of each view in [column].
 */
@SuppressLint("ViewConstructor", "ClickableViewAccessibility")
class Pet(
    private val act: HomeActivity,
    private val ui: Ui,
    private val home: ViewGroup,
    private val scroll: ScrollView,
    private val column: ViewGroup,
    private val find: View,
    private val stepsBox: View?,
    private val part: (Int) -> String?,
) {
    private val dots = Math.round(54f * ui.s / 24)
    val view = IconView(act, ui, dots * 24 / ui.s).apply { visibility = View.GONE }

    /** The empty place beside the steps. It has the cat's size while the cat sits there, and none while it is elsewhere. */
    val seat = Space(act).apply { minimumWidth = dots * 24; minimumHeight = dots * 24 }

    private val key = "catAt-" + act.prefs.layout
    private val shelves = ArrayList<Logic.Shelf>()

    /** Where the cat is while nothing is scrolled, and whether that place scrolls with the blocks. */
    private var x = 0
    private var y = 0
    private var size = dots * 24
    private var scrolls = false

    private var known = false
    private var does = ""
    private var happyUntil = 0L
    private var held = false
    private var moving = false
    private var downX = 0f
    private var downY = 0f
    private var rawX = 0f
    private var rawY = 0f
    private var grabX = 0f
    private var grabY = 0f

    private val besideSteps: Boolean get() = stepsBox != null && (act.prefs.text(key) ?: STEPS) == STEPS

    init {
        seat.visibility = if (act.prefs.catHome && besideSteps) View.INVISIBLE else View.GONE
        view.isLongClickable = true
        view.isFocusable = true
        view.setOnClickListener { pat() }
        view.setOnLongClickListener {
            hold()
            true
        }
        view.setOnTouchListener { _, ev -> touch(ev) }
        // With a screen reader there is no finger to drag with: holding opens the page at once.
        view.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.addAction(AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK, act.getString(R.string.cat_open)))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                if (action != AccessibilityNodeInfo.ACTION_LONG_CLICK) return super.performAccessibilityAction(host, action, args)
                act.open(CatScreen(act))
                return true
            }
        }
    }

    // ---- what it does

    /** Shows what the cat does now. [ready] is false while the steps are still being asked for. */
    fun show(count: Int?, ready: Boolean, walking: Boolean, goal: Int) {
        if (!act.prefs.catHome) return
        if (SystemClock.uptimeMillis() < happyUntil) return
        // Until the first count is known the cat would show the wrong thing for a moment.
        if (!ready && does.isEmpty()) return
        val now = Cat.shows(act.prefs.catShows, count, goal, walking, System.currentTimeMillis())
        if (now != does) {
            does = now
            play(now, now == Cat.WALK)
            view.contentDescription = act.getString(R.string.move_cat) + ", " + act.getString(catName(now))
        }
        if (!known) {
            known = true
            put()
        }
    }

    private fun play(name: String, loop: Boolean) {
        if (act.prefs.moves(Moves.CAT)) view.play(name, Moves.CAT.first, Moves.CAT.every, loop) else view.still(name)
    }

    private fun pat() {
        if (SystemClock.uptimeMillis() < happyUntil) return
        happyUntil = SystemClock.uptimeMillis() + HAPPY_MS
        play(Cat.LOVE, true)
        view.postDelayed({
            happyUntil = 0
            if (does.isNotEmpty()) play(does, does == Cat.WALK)
        }, HAPPY_MS)
    }

    // ---- where it sits

    private val rect = Rect()

    private fun boundsOf(v: View, root: ViewGroup): Rect {
        rect.set(0, 0, v.width, v.height)
        root.offsetDescendantRectToMyCoords(v, rect)
        return rect
    }

    /** Collects the thin lines in [v], and what else can be seen there. All in the coordinates of [root], moved down by [dy]. */
    private fun look(v: View, root: ViewGroup, dy: Int, taken: MutableList<Logic.Box>, line: (Rect) -> Unit) {
        if (v.visibility != View.VISIBLE || v.width == 0 || v.height == 0 || v is Space) return
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) look(v.getChildAt(i), root, dy, taken, line)
            return
        }
        val r = boundsOf(v, root)
        r.offset(0, dy)
        if (v.javaClass == View::class.java && v.height <= ui.px(2f)) {
            if (v.width > size * 2) line(r)
            return
        }
        if (v is TextView) {
            val l = v.layout
            if (v.text.isEmpty()) return
            if (l != null && l.lineCount > 0) {
                // Only the letters, not the empty rest of the line.
                val left = r.left + v.totalPaddingLeft
                val from = (0 until l.lineCount).minOf { l.getLineLeft(it) }.toInt()
                val to = (0 until l.lineCount).maxOf { l.getLineRight(it) }.toInt()
                r.set(left + from, r.top, minOf(left + to, r.right), r.bottom)
            }
        }
        val gap = ui.px(4f)
        taken += Logic.Box(r.left - gap, r.top, r.right + gap, r.bottom)
    }

    private fun survey() {
        shelves.clear()
        val taken = ArrayList<Logic.Box>()
        val seen = HashMap<String, Int>()
        val dy = scroll.top + column.top
        for (i in 0 until column.childCount) {
            val name = part(i) ?: continue
            look(column.getChildAt(i), column, dy, taken) { r ->
                val n = seen[name] ?: 0
                seen[name] = n + 1
                shelves += Logic.Shelf("$name#$n", r.top, r.left + column.left + scroll.left, r.right + column.left + scroll.left, taken)
            }
        }
        // The column begins at the left edge of the scrolling part, not of home.
        val dx = column.left + scroll.left
        if (dx != 0) for (i in taken.indices) taken[i] = taken[i].let { Logic.Box(it.left + dx, it.top, it.right + dx, it.bottom) }
        val low = ArrayList<Logic.Box>()
        look(find, home, 0, low) { r -> shelves += Logic.Shelf(SEARCH, r.top, r.left, r.right, low) }
    }

    /** Finds the cat's place again, after every layout and when a text has changed. */
    fun place() {
        if (!act.prefs.catHome || home.width == 0 || find.width == 0) return
        if (moving) return put()
        val full = dots * 24
        if (besideSteps && seat.width > 0) {
            val r = boundsOf(seat, column)
            size = full
            x = r.left + column.left + scroll.left
            y = r.top + column.top + scroll.top
            scrolls = true
            return put()
        }
        size = full
        survey()
        val saved = act.prefs.text(key)?.split('|')
        val along = saved?.getOrNull(1)?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 1f
        val own = shelves.firstOrNull { it.name == saved?.get(0) }
        val near = own ?: shelves.lastOrNull() ?: return
        var spot: Logic.Spot? = null
        for (d in dots downTo maxOf(2, dots - 2)) {
            size = d * 24
            val wantX = near.left + ((near.right - near.left - size) * along).toInt()
            // First its own line, then the closest one on the first page, then any.
            spot = Logic.catSpot(listOfNotNull(own), wantX, near.y, size)
                ?: Logic.catSpot(shelves.filter { it.name == SEARCH || it.y <= scroll.bottom }, wantX, near.y, size)
                ?: Logic.catSpot(shelves, wantX, near.y, size)
            if (spot != null) break
        }
        if (spot == null) {
            val s = shelves.last()
            spot = Logic.Spot(s.name, s.right - size, s.y - size)
        }
        x = spot.x
        y = spot.y
        scrolls = spot.name != SEARCH
        put()
    }

    /** Lays the cat where it belongs now. Behind the edges of the scrolling part it cannot be seen. */
    fun put() {
        if (!act.prefs.catHome || !known) {
            view.visibility = if (act.prefs.catHome) View.INVISIBLE else View.GONE
            return
        }
        view.resize(size / ui.s)
        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        view.measure(spec, spec)
        val top = if (moving) y else y - if (scrolls) scroll.scrollY else 0
        view.layout(x, top, x + view.measuredWidth, top + view.measuredHeight)
        val from = if (moving || !scrolls || scroll.scrollY == 0) 0 else (scroll.top - top).coerceAtLeast(0)
        val to = if (moving || !scrolls) size else (scroll.bottom - top).coerceAtMost(size)
        view.clipBounds = if (from > 0 || to < size) Rect(0, from, size, maxOf(from, to)) else null
        view.visibility = if (to <= from) View.INVISIBLE else View.VISIBLE
    }

    // ---- moving it

    private val edge = EdgeScroll(scroll, ui.px(56f), { way ->
        // Only when the finger stays there: on the way to or from the search line it just passes by.
        val stays = SystemClock.uptimeMillis() - edgeSince > 400
        stays && if (way < 0) scroll.scrollY > 0 else rawY < screenY() + scroll.bottom
    }) { }
    private var edgeSince = 0L

    private val at = IntArray(2)
    private fun screenY(): Int = home.getLocationOnScreen(at).let { at[1] }

    private fun hold() {
        held = true
        // From here on the finger belongs to the cat: no scrolling, no swipe to All apps, no Android panel.
        view.parent.requestDisallowInterceptTouchEvent(true)
        act.keepTouch()
        view.animate().cancel()
        view.translationY = 0f
        view.animate().scaleX(1.15f).scaleY(1.15f).setDuration(100)
    }

    private fun touch(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                held = false
                edgeSince = SystemClock.uptimeMillis()
                downX = ev.rawX
                downY = ev.rawY
                grabX = ev.x
                grabY = ev.y
            }
            MotionEvent.ACTION_MOVE -> {
                if (!held) return false
                rawX = ev.rawX
                rawY = ev.rawY
                if (!moving && hypot(rawX - downX, rawY - downY) < ui.px(8f)) return true
                moving = true
                home.getLocationOnScreen(at)
                x = (rawX - at[0] - grabX).toInt().coerceIn(0, home.width - size)
                y = (rawY - at[1] - grabY).toInt().coerceIn(scroll.top, find.bottom - size)
                put()
                val zone = ui.px(56f)
                val inside = rawY - at[1]
                if (inside > scroll.top + zone && inside < scroll.bottom - zone || inside > scroll.bottom) edgeSince = SystemClock.uptimeMillis()
                edge.finger(rawY)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!held) return false
                held = false
                edge.stop()
                view.isPressed = false
                view.animate().scaleX(1f).scaleY(1f).setDuration(100)
                val up = ev.actionMasked == MotionEvent.ACTION_UP
                if (moving) drop(up) else if (up) act.open(CatScreen(act))
                return true
            }
        }
        return false
    }

    private fun drop(keep: Boolean) {
        val fromX = view.left
        val fromY = view.top
        moving = false
        if (keep) choose(fromX, fromY)
        val was = seat.visibility
        seat.visibility = if (besideSteps) View.INVISIBLE else View.GONE
        // The place beside the steps opens or closes with the next layout; the cat goes there right after it.
        if (seat.visibility != was) home.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                home.viewTreeObserver.removeOnPreDrawListener(this)
                place()
                fall(fromX, fromY)
                return true
            }
        }) else {
            place()
            fall(fromX, fromY)
        }
    }

    /** From where it was let go down (or up) to its line. */
    private fun fall(fromX: Int, fromY: Int) {
        view.translationX = (fromX - view.left).toFloat()
        view.translationY = (fromY - view.top).toFloat()
        view.animate().translationX(0f).translationY(0f).setDuration(if (motionAllowed(act)) 160 else 0).setInterpolator(AccelerateInterpolator()).withEndAction {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    /** Saves the best place for a cat let go at [toX], [toY]. */
    private fun choose(toX: Int, toY: Int) {
        val down = scroll.scrollY
        if (stepsBox != null) {
            val r = boundsOf(stepsBox, column)
            r.offset(column.left + scroll.left, column.top + scroll.top - down)
            if (r.contains(toX + size / 2, toY + size / 2)) return act.prefs.put(key, STEPS)
        }
        size = dots * 24
        survey()
        // Only lines that can be seen now, as they lie on the screen now.
        val seen = shelves.filter { it.name == SEARCH || (it.y - down <= scroll.bottom && it.y - down - size >= scroll.top) }
            .map { s -> if (s.name == SEARCH) s else Logic.Shelf(s.name, s.y - down, s.left, s.right, s.taken.map { Logic.Box(it.left, it.top - down, it.right, it.bottom - down) }) }
        for (d in dots downTo maxOf(2, dots - 2)) {
            val spot = Logic.catSpot(seen, toX, toY + size, d * 24) ?: continue
            val s = seen.first { it.name == spot.name }
            return act.prefs.put(key, spot.name + "|" + (spot.x - s.left) / (s.right - s.left - d * 24).coerceAtLeast(1).toFloat())
        }
    }

    companion object {
        const val STEPS = "steps"
        private const val SEARCH = "search"
        private const val HAPPY_MS = 2200L
    }
}
