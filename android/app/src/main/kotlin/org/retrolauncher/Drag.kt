package org.retrolauncher

import android.annotation.SuppressLint
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.LinearLayout
import android.widget.ScrollView
import kotlin.math.abs

/**
 * Scrolls [scroll] by itself while something is dragged near its top or bottom edge. [may] says whether
 * there is a reason to go up (-1) or down (1); [moved] is called after every step.
 */
class EdgeScroll(private val scroll: ScrollView, private val zone: Int, private val may: (Int) -> Boolean = { true }, private val moved: () -> Unit) {
    private var pull = 0f
    private var last = 0L
    private val at = IntArray(2)
    private val step = Runnable { step() }

    /** The finger is at [rawY] on the screen. The closer to the edge, the faster it scrolls. */
    fun finger(rawY: Float) {
        scroll.getLocationOnScreen(at)
        val y = rawY - at[1]
        val was = pull
        pull = when {
            y < zone -> -((zone - y) / zone).coerceAtMost(1f)
            y > scroll.height - zone -> ((y - scroll.height + zone) / zone).coerceAtMost(1f)
            else -> 0f
        }
        if (was == 0f && pull != 0f) {
            last = System.nanoTime()
            scroll.postOnAnimation(step)
        }
    }

    fun stop() {
        pull = 0f
        scroll.removeCallbacks(step)
    }

    private fun step() {
        if (pull == 0f) return
        val now = System.nanoTime()
        // By time and not by frame, so it is equally fast on a 60 and a 120 Hz screen.
        val by = pull * zone * 9f * ((now - last) / 1e9f).coerceAtMost(.05f)
        if (abs(by) >= 1f) {
            last = now
            if (may(if (pull < 0) -1 else 1)) {
                scroll.scrollBy(0, by.toInt())
                moved()
            }
        }
        scroll.postOnAnimation(step)
    }
}

/**
 * Rows of one height that can be put in another order: drag the grip on the left, or hold a row anywhere
 * and drag. The row is lifted and follows the finger while the others make room; [onMoved] comes at the end.
 */
@SuppressLint("ViewConstructor")
class DragRows(act: HomeActivity, private val ui: Ui, private val rowHeight: Int, private val onMoved: (from: Int, to: Int) -> Unit) : LinearLayout(act) {
    private var from = -1
    private var to = -1
    private var row: View? = null
    private var downX = 0f
    private var downY = 0f
    private var rawY = 0f
    private var startScroll = 0
    private var edge: EdgeScroll? = null
    private val slop = ViewConfiguration.get(act).scaledTouchSlop
    private val hold = Runnable { lift() }
    /** Turns the ink colour into the ground colour and the other way round, for everything drawn in the row. */
    private val swapped = Paint().apply {
        fun sum(shift: Int) = ((ui.pal.ink shr shift and 255) + (ui.pal.ground shr shift and 255)).toFloat()
        colorFilter = ColorMatrixColorFilter(floatArrayOf(-1f, 0f, 0f, 0f, sum(16), 0f, -1f, 0f, 0f, sum(8), 0f, 0f, -1f, 0f, sum(0), 0f, 0f, 0f, 1f, 0f))
    }

    init {
        orientation = VERTICAL
        clipChildren = false
    }

    private val scroll: ScrollView? get() = generateSequence(parent) { it.parent }.filterIsInstance<ScrollView>().firstOrNull()

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.rawY
                rawY = ev.rawY
                if (ev.x < ui.px(48f)) {
                    lift((ev.y / rowHeight).toInt())
                    return true
                }
                from = -1
                to = (ev.y / rowHeight).toInt() // remembered for when the hold ends
                postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (row == null && (abs(ev.rawY - downY) > slop || abs(ev.x - downX) > slop)) removeCallbacks(hold)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(hold)
        }
        return row != null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                if (row == null) {
                    if (abs(event.rawY - downY) > slop) removeCallbacks(hold)
                } else {
                    rawY = event.rawY
                    follow()
                    edge?.finger(rawY)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(hold)
                drop(event.actionMasked == MotionEvent.ACTION_UP)
            }
        }
        return true
    }

    private fun lift() = lift(to)

    private fun lift(i: Int) {
        val v = getChildAt(i) ?: return
        row = v
        from = i
        to = i
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // Lifted: ink and ground change places, so the row that moves cannot be missed.
        v.setBackgroundColor(ui.pal.ground)
        v.setLayerType(LAYER_TYPE_HARDWARE, swapped)
        v.z = 1f
        v.animate().scaleY(1.12f).setDuration(100)
        scroll?.let { s ->
            startScroll = s.scrollY
            edge = EdgeScroll(s, ui.px(56f)) { follow() }
        }
    }

    private fun follow() {
        val v = row ?: return
        val dy = rawY - downY + ((scroll?.scrollY ?: 0) - startScroll)
        v.translationY = dy.coerceIn(-from * rowHeight.toFloat(), (childCount - 1 - from) * rowHeight.toFloat())
        val near = Math.round(from + v.translationY / rowHeight).coerceIn(0, childCount - 1)
        if (near == to) return
        to = near
        for (i in 0 until childCount) if (i != from) {
            val shift = if (i in (from + 1)..to) -rowHeight else if (i in to until from) rowHeight else 0
            getChildAt(i).animate().translationY(shift.toFloat()).setDuration(120)
        }
    }

    private fun drop(done: Boolean) {
        edge?.stop()
        edge = null
        if (row == null) return
        row = null
        onMoved(from, if (done) to else from)
    }
}
