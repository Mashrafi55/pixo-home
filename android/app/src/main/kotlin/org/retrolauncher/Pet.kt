package org.retrolauncher

import android.annotation.SuppressLint
import android.graphics.Rect
import android.os.Build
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
 * The cat on home. It lies in a layer above the blocks and takes no room from them. It stays wherever it is put, and
 * only moves aside when it would cover a text or a picture. Close to a thin line it sits down on it; dropped on the
 * steps it sits beside them ([seat]). A tap makes it happy, holding and dragging moves it, and holding alone opens its page.
 *
 * On a line, its place is saved as the line's name and how far along it sits, elsewhere as a [Logic.CatPlace]; so it
 * stays the same with other letters and sizes. Both begin with the block: [part] tells the block of each view in
 * [column], and lines are numbered in it ("weather#0"). [lone] is a small block with an empty half beside it.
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
    private val lone: () -> View?,
    private val part: (Int) -> String?,
) {
    private val dots = Math.round(54f * ui.s / 24)
    val view = IconView(act, ui, dots * 24 / ui.s).apply { visibility = View.GONE }

    /** The empty place beside the steps. It has the cat's size while the cat sits there, and none while it is elsewhere. */
    val seat = Space(act).apply { minimumWidth = dots * 24; minimumHeight = dots * 24 }

    /** What does not scroll, under the blocks: the name of what is below, the search and All apps. */
    var below: List<View> = emptyList()

    /** A row of apps that shows only once home is scrolled. Its place is taken all the same. */
    var late: View? = null

    private val key = "catAt-" + act.prefs.layout
    private val shelves = ArrayList<Logic.Shelf>()
    /** Everything that can be seen among the blocks, and under them; lines too. */
    private val taken = ArrayList<Logic.Box>()
    private val takenBelow = ArrayList<Logic.Box>()
    /** Where each block begins. A block that is not there now begins where the next one does. */
    private val begins = LinkedHashMap<String, Int>()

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
    fun show(count: Int?, ready: Boolean, walking: Boolean, goal: Int, music: Boolean) {
        if (!act.prefs.catHome) return
        if (SystemClock.uptimeMillis() < happyUntil) return
        // Until the first count is known the cat would show the wrong thing for a moment.
        val dances = music && act.prefs.moves(Moves.DANCE)
        if (!ready && !dances && does.isEmpty()) return
        val now = Cat.shows(act.prefs.catShows, count, goal, walking, System.currentTimeMillis(), dances)
        if (now != does) {
            does = now
            play(now)
            view.contentDescription = act.getString(R.string.move_cat) + ", " + act.getString(catName(now))
        }
        if (!known) {
            known = true
            put()
        }
    }

    /** The steps are being dragged on home; a cat beside them goes along. */
    fun carry(dx: Float, dy: Float, ms: Long = 0) {
        if (!besideSteps) return
        view.animate().cancel()
        if (ms > 0) view.animate().translationX(dx).translationY(dy).setDuration(ms) else {
            view.translationX = dx
            view.translationY = dy
        }
    }

    /** Two small blocks trade places; the cat's own place stays the same. */
    fun swapped(a: String, b: String) = act.prefs.put(key, Logic.swapPlace(act.prefs.text(key), a, b))

    private fun play(name: String) {
        val loop = name == Cat.WALK || name == Cat.LOVE || name == Cat.STORY || name == Cat.DANCE || name == Cat.TUNE
        if (act.prefs.moves(Moves.CAT)) view.play(name, Moves.CAT.first, Moves.CAT.every, loop, keep = name == Cat.STORY) else view.still(name)
    }

    private fun pat() {
        if (SystemClock.uptimeMillis() < happyUntil) return
        happyUntil = SystemClock.uptimeMillis() + HAPPY_MS
        play(Cat.LOVE)
        view.postDelayed({
            happyUntil = 0
            if (does.isNotEmpty()) play(does)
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
        if (v.visibility != View.VISIBLE && v !== late || v.width == 0 || v.height == 0 || v is Space) return
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) look(v.getChildAt(i), root, dy, taken, line)
            return
        }
        val r = boundsOf(v, root)
        r.offset(0, dy)
        if (v is ClockView) v.drawn().let { (from, to) -> r.set(r.left + from, r.top, r.left + to, r.bottom) }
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
        taken.clear()
        takenBelow.clear()
        begins.clear()
        val texts = ArrayList<Logic.Box>()
        val seen = HashMap<String, Int>()
        val coming = ArrayList<String>()
        // The column begins at the left edge of the scrolling part, not of home.
        val dx = column.left + scroll.left
        val dy = scroll.top + column.top
        for (i in 0 until column.childCount) {
            val name = part(i) ?: continue
            val v = column.getChildAt(i)
            if (name !in begins && name !in coming) coming += name
            if (v.visibility == View.GONE) continue
            for (n in coming) begins[n] = v.top + dy
            coming.clear()
            look(v, column, dy, texts) { r ->
                val n = seen[name] ?: 0
                seen[name] = n + 1
                shelves += Logic.Shelf("$name#$n", r.top, r.left + dx, r.right + dx, texts)
                taken += Logic.Box(r.left + dx, r.top, r.right + dx, r.bottom)
            }
        }
        if (dx != 0) for (i in texts.indices) texts[i] = texts[i].let { Logic.Box(it.left + dx, it.top, it.right + dx, it.bottom) }
        taken += texts
        val low = ArrayList<Logic.Box>()
        for (v in below) look(v, home, 0, low) { r ->
            if (v === find) shelves += Logic.Shelf(SEARCH, r.top, r.left, r.right, low)
            takenBelow += Logic.Box(r.left, r.top, r.right, r.bottom)
        }
        takenBelow += low
    }

    /** The part of home where the cat scrolls with the blocks: the first page, or all of it. */
    private fun page(all: Boolean) = Logic.Box(0, scroll.top, home.width, if (all) maxOf(scroll.bottom, scroll.top + column.bottom) else scroll.bottom)

    /** The part under the blocks. The cat's empty top may stand out of it, or a little more on the search line. */
    private fun under(size: Int): Logic.Box {
        val line = shelves.lastOrNull { it.name == SEARCH }?.y ?: find.bottom
        return Logic.Box(0, minOf(scroll.bottom - size / 8, line - size), home.width, home.height - home.paddingBottom)
    }

    private fun sit(spot: Pair<Int, Int>, with: Boolean) {
        x = spot.first
        y = spot.second
        scrolls = with
        put()
    }

    /** The first size that [find]s a place, from the usual one down to two smaller ones. */
    private inline fun <T : Any> fitting(find: (Int) -> T?): T? {
        for (d in dots downTo maxOf(2, dots - 2)) {
            size = d * 24
            find(size)?.let { return it }
        }
        size = dots * 24
        return null
    }

    /** Finds the cat's place again, after every layout and when a text has changed. */
    fun place() {
        if (!act.prefs.catHome || home.width == 0 || find.width == 0) return
        if (moving) return put()
        size = dots * 24
        if (besideSteps && seat.width > 0) {
            val r = boundsOf(seat, column)
            return sit(r.left + column.left + scroll.left to r.top + column.top + scroll.top, true)
        }
        survey()
        val saved = act.prefs.text(key)?.takeIf { it != STEPS }
        val at = Logic.catPlace(saved)
        val spot = when {
            at != null -> fitting { free(at, it) }
            saved == null -> inHalf()
            else -> null
        }
        if (spot != null) return sit(spot, at?.block != SEARCH)
        onLine(saved)
    }

    /** The place [at] was saved for, or the closest free one. */
    private fun free(at: Logic.CatPlace, size: Int): Pair<Int, Int>? {
        val wantX = (at.x * (home.width - size)).toInt()
        if (at.block == SEARCH) return Logic.freeSpot(under(size), takenBelow, wantX, find.top + Math.round(at.feet * ui.s) - size, size)
        val top = begins[at.block]
        val feet = if (top != null) top + at.feet * ui.s else scroll.top + at.all * ui.s
        val wantY = Math.round(feet) - size
        // A cat from the first page stays there, also when its block was pushed off it.
        return Logic.freeSpot(page(!at.first), taken, wantX, wantY, size) ?: Logic.freeSpot(page(true), taken, wantX, wantY, size)
    }

    /** The empty half beside a small block that is alone in its row, with its feet level with the block's last text. */
    private fun inHalf(): Pair<Int, Int>? {
        val row = lone() ?: return null
        val last = lastText(row) ?: return null
        val dy = scroll.top + column.top
        val feet = boundsOf(last, column).top + dy + last.baseline
        val r = boundsOf(row, column)
        val right = r.right + column.left + scroll.left
        val top = r.top + dy
        val bottom = r.bottom + dy
        if (bottom > scroll.bottom) return null
        return Logic.freeSpot(Logic.Box(right - row.width / 2, top - size / 8, right, bottom), taken, right - size, feet - size, size)
    }

    private fun lastText(v: View): TextView? = when {
        v.visibility != View.VISIBLE -> null
        v is TextView -> v.takeIf { it.text.isNotEmpty() }
        v is ViewGroup -> (v.childCount - 1 downTo 0).firstNotNullOfOrNull { lastText(v.getChildAt(it)) }
        else -> null
    }

    /** On the line it was put on, or else the closest one; without a saved place on the search line. */
    private fun onLine(saved: String?) {
        val p = saved?.split('|')
        val along = p?.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: 1f
        val own = shelves.firstOrNull { it.name == p?.get(0) }
        val near = own ?: shelves.lastOrNull() ?: return
        val spot = fitting { size ->
            val wantX = near.left + ((near.right - near.left - size) * along).toInt()
            // First its own line, then the closest one on the first page, then any.
            Logic.catSpot(listOfNotNull(own), wantX, near.y, size)
                ?: Logic.catSpot(shelves.filter { it.name == SEARCH || it.y <= scroll.bottom }, wantX, near.y, size)
                ?: Logic.catSpot(shelves, wantX, near.y, size)
        } ?: shelves.last().let { Logic.Spot(it.name, it.right - size, it.y - size) }
        sit(spot.x to spot.y, spot.name != SEARCH)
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
        // At the side of the screen a finger on the cat means the cat, not Android's back.
        if (Build.VERSION.SDK_INT >= 29) view.systemGestureExclusionRects = listOf(Rect(0, 0, size, size))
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
                y = (rawY - at[1] - grabY).toInt().coerceIn(scroll.top, maxOf(scroll.top, home.height - home.paddingBottom - size))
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
        survey()
        act.prefs.put(key, fitting { best(toX, toY, it, down) } ?: return)
    }

    /** What to save for a cat of [size] let go at [toX], [toY] on the screen, with the blocks scrolled [down]. */
    private fun best(toX: Int, toY: Int, size: Int, down: Int): String? {
        fun far(p: Pair<Int, Int>, y: Int) = hypot((p.first - toX).toDouble(), (p.second - y).toDouble())
        val seen = Logic.Box(0, scroll.top + down, home.width, scroll.bottom + down)
        val up = Logic.freeSpot(seen, taken, toX, toY + down, size)
        val low = Logic.freeSpot(under(size), takenBelow, toX, toY, size)
        val isLow = low != null && (up == null || far(low, toY) < far(up, toY + down))
        val (x, y) = (if (isLow) low else up) ?: return null
        val feet = y + size

        // Close to a line it sits down on it.
        val lines = shelves.filter { (it.name == SEARCH) == isLow && Math.abs(it.y - feet) <= ui.px(SNAP) && (isLow || it.y <= seen.bottom) }
        val on = Logic.catSpot(lines, x, feet, size)
        if (on != null && Math.abs(on.x - x) <= ui.px(SNAP)) {
            val s = lines.first { it.name == on.name }
            return on.name + "|" + (on.x - s.left) / (s.right - s.left - size).coerceAtLeast(1).toFloat()
        }

        val across = x / (home.width - size).coerceAtLeast(1).toFloat()
        if (isLow) return Logic.CatPlace(SEARCH, across, (feet - find.top) / ui.s, 0f, true).toString()
        val block = begins.entries.lastOrNull { it.value <= y + size / 2 } ?: begins.entries.firstOrNull() ?: return null
        return Logic.CatPlace(block.key, across, (feet - block.value) / ui.s, (feet - scroll.top) / ui.s, down == 0).toString()
    }

    companion object {
        const val STEPS = "steps"
        private const val SEARCH = "search"
        /** So close to a line, the cat sits down on it. */
        private const val SNAP = 16f
        private const val HAPPY_MS = 2200L
    }
}
