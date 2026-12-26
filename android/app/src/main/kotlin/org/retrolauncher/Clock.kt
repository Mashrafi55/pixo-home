package org.retrolauncher

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.Build
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT as MATCH
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT as WRAP
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The clock on home, in one of the [DESIGNS]. [size] is the height of the digits; everything is drawn
 * by code and only once a minute.
 */
@SuppressLint("ViewConstructor")
class ClockView(ctx: Context, private val ui: Ui, size: Float = 84f, private val design: String = DESIGNS[0], private val moves: Boolean = true) : View(ctx) {
    private val k = size / 84f * ui.s
    private val ghost = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ui.digits
        textSize = 84f * k
        color = ui.pal.ghost
    }
    private val lit = Paint(ghost).apply { color = ui.pal.ink }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ui.pal.ink }
    private val mid = Paint().apply { color = ui.pal.mid }
    private val ground = Paint().apply { color = ui.pal.ground }
    private val suffixPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ui.lcdBold
        textSize = if (size < 50f) 28f * k else 28f * ui.s
        color = ui.pal.ink
    }
    private val bounds = Rect()
    /** One pixel of the drawn designs, in whole screen pixels so that all are the same size. */
    private var u = 1

    /** Makes the widest time, such as 12:58 PM, fit in [room]; every other time then has the same size. */
    private fun fit(room: Int) {
        val space = room - 10f * min(k, ui.s) - suffixPaint.measureText("PM")
        ghost.textSize = 84f * k
        val wide = ghost.measureText(GHOST)
        if (wide > space) ghost.textSize *= space / wide
        lit.textSize = ghost.textSize
        ghost.getTextBounds(GHOST, 0, GHOST.length, bounds)
        val (cell, cols) = when (design) {
            "blocks" -> 9.4f to 30
            "dots" -> 10.6f to 27
            "flip" -> 8f to 31
            else -> 2.6f to DIAL
        }
        u = min((cell * k).roundToInt(), (space / cols).toInt()).coerceAtLeast(1)
    }

    private var digits = ""
    private var suffix = ""
    private var hour = 0
    private var minute = 0

    fun set(hour24: Int, minute: Int, use24: Boolean, spoken: String) {
        // An hour of one digit has no faint empty digit in front: it would push the time off centre.
        val d = Logic.clockDigits(hour24, minute, use24).removePrefix("!")
        val sfx = if (use24) "" else if (hour24 < 12) "AM" else "PM"
        contentDescription = spoken
        if (d == digits && sfx == suffix) return
        // Android switches animators off in battery saver and when the person turned animations off.
        if (design == "flip" && moves && digits.isNotEmpty() && isShown && ValueAnimator.areAnimatorsEnabled()) turn(digits)
        digits = d
        suffix = sfx
        hour = hour24
        this.minute = minute
        invalidate()
    }

    /** Shows the time now, for a sample. The flip clock turns over once from the minute before, to show how it moves. */
    fun now(use24: Boolean) {
        fun show(ago: Int) = Calendar.getInstance().let {
            it.add(Calendar.MINUTE, -ago)
            set(it.get(Calendar.HOUR_OF_DAY), it.get(Calendar.MINUTE), use24, "")
        }
        if (design == "flip" && moves && ValueAnimator.areAnimatorsEnabled()) {
            show(1)
            postDelayed({ show(0) }, 350)
        } else show(0)
    }

    // The flip clock's turning cards: the time shown before, and how far the cards have turned, 0 to 1.
    private var before = ""
    private var turned = 1f
    private var turning: ValueAnimator? = null

    private fun turn(from: String) {
        turning?.cancel()
        before = from
        turned = 0f
        turning = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 520
            addUpdateListener {
                turned = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        turning?.cancel()
        turned = 1f
        super.onDetachedFromWindow()
    }

    // ---- the round clock's second hand: one small redraw a second, only while it can be seen

    private var visible = false
    private val tick = Runnable { second() }
    private val onMotion: () -> Unit = { second() }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        if (design != "hands") return
        if (isVisible) Beat.others.add(onMotion) else Beat.others.remove(onMotion)
        second()
    }

    /** Draws the hand where it is now, and comes back when the next second starts. */
    private fun second() {
        removeCallbacks(tick)
        invalidate()
        if (visible && moves && Beat.allowed) postDelayed(tick, 1000 - System.currentTimeMillis() % 1000)
    }

    /** The ring and the numbers, which never change: one dot per pixel of the clock, so only a few kilobytes. */
    private val dial: Bitmap by lazy {
        val b = Bitmap.createBitmap(DIAL, DIAL, Bitmap.Config.ARGB_8888)
        val c = DIAL / 2
        val colour = ui.pal.ink
        for (y in 0 until DIAL) for (x in 0 until DIAL) {
            val r = hypot((x - c).toFloat(), (y - c).toFloat())
            if (r >= c - 1.4f && r < c + .5f) b.setPixel(x, y, colour)
        }
        for (n in 1..12) {
            // Wide numbers at the side sit a little further in, clear of the ring.
            val (x, y) = at(Math.toRadians(n * 30.0), c - if (n == 10 || n == 11) 7.8 else 6.5)
            val text = n.toString()
            // Each number is centred on its place on the ring.
            val from = (x - (text.length * 4 - 1) / 2.0 + .5).toInt()
            val top = (y - 2).roundToInt()
            for ((i, d) in text.withIndex()) SMALL[d - '0'].forEachIndexed { r, row ->
                row.forEachIndexed { q, p -> if (p == '#') b.setPixel(from + i * 4 + q, top + r, colour) }
            }
        }
        b
    }
    private val dialPaint = Paint().apply { isFilterBitmap = false }
    private val dialPlace = Rect()

    /** The point [r] pixels from the middle of the round clock, [angle] from the top. */
    private fun at(angle: Double, r: Double) = Pair(DIAL / 2 + r * sin(angle), DIAL / 2 - r * cos(angle))

    init {
        // A clock that changes once a second never needs a fast screen.
        if (Build.VERSION.SDK_INT >= 35 && design == "hands") requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_LOW
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = getDefaultSize(0, widthMeasureSpec)
        if (w > 0) fit(w)
        val h = when (design) {
            "blocks" -> 9 * u
            "dots" -> 7 * u
            "flip" -> 12 * u
            "hands" -> DIAL * u
            else -> bounds.height()
        }
        setMeasuredDimension(w, h)
    }

    override fun onDraw(canvas: Canvas) {
        if (digits.isEmpty()) return
        when (design) {
            "blocks" -> blocks(canvas)
            "dots" -> dots(canvas)
            "flip" -> flip(canvas)
            "hands" -> hands(canvas)
            else -> lcd(canvas)
        }
    }

    /** How wide the time is, without AM or PM. */
    private fun wide(): Float = when (design) {
        "blocks" -> ((digits.sumOf { (if (it == ':') 3 else 7).toInt() } - 1) * u).toFloat()
        "dots" -> ((1 + digits.sumOf { (if (it == ':') 2 else DOTS[0][0].length + 1).toInt() }) * u).toFloat()
        "flip" -> ((digits.split(':').sumOf { it.length * 7 + 1 } + 1) * u).toFloat()
        "hands" -> (DIAL * u).toFloat()
        else -> ghost.measureText(GHOST.takeLast(digits.length))
    }

    /** The left and right edge of what is drawn; the rest of the view is empty. */
    fun drawn(): Pair<Int, Int> {
        val w = wide()
        val gap = 10f * min(k, ui.s)
        val extra = if (suffix.isEmpty()) 0f else gap + suffixPaint.measureText("PM")
        val x = min((width - w) / 2f, width - w - extra).coerceAtLeast(0f)
        return x.toInt() to (x + w + extra).toInt() + 1
    }

    /** The time [w] wide is centred and AM/PM hangs beside it; it moves left only if that would not fit. Returns its left edge. */
    private fun place(canvas: Canvas, w: Float): Float {
        val gap = 10f * min(k, ui.s)
        val extra = if (suffix.isEmpty()) 0f else gap + suffixPaint.measureText("PM")
        val x = min((width - w) / 2f, width - w - extra).coerceAtLeast(0f)
        if (suffix.isNotEmpty()) canvas.drawText(suffix, x + w + gap, height - 2f * min(k, ui.s), suffixPaint)
        return x
    }

    /** Seven segments. The unlit "88:88" sits faintly behind the lit digits, as on a real LCD. */
    private fun lcd(canvas: Canvas) {
        val y = -bounds.top.toFloat()
        val behind = GHOST.takeLast(digits.length)
        val x = place(canvas, ghost.measureText(behind))
        canvas.drawText(behind, x, y, ghost)
        canvas.drawText(digits, x, y, lit)
    }

    /** While a card turns, its pixels overlap by this much; otherwise thin lines show between them. */
    private var bleed = 0f

    private fun Canvas.cell(left: Int, top: Int, x: Int, y: Int, p: Paint, w: Int = 1, h: Int = 1) =
        drawRect((left + x * u).toFloat(), (top + y * u).toFloat(), (left + (x + w) * u).toFloat(), (top + (y + h) * u).toFloat() + bleed, p)

    private fun Canvas.art(left: Int, top: Int, x: Int, y: Int, rows: List<String>, p: Paint) {
        for (r in rows.indices) for (c in rows[r].indices) if (rows[r][c] == '#') cell(left, top, x + c, y + r, p)
    }

    /** Thick pixel digits, like the app icons. */
    private fun blocks(canvas: Canvas) {
        val cols = digits.sumOf { (if (it == ':') 3 else 7).toInt() } - 1
        val left = place(canvas, (cols * u).toFloat()).toInt()
        var x = 0
        for (c in digits) {
            if (c == ':') {
                canvas.cell(left, 0, x, 2, ink, 2, 2)
                canvas.cell(left, 0, x, 6, ink, 2, 2)
                x += 3
            } else {
                canvas.art(left, 0, x, 0, BLOCKS[c - '0'], ink)
                x += 7
            }
        }
    }

    /** Lamps in rows, like an old bus or train sign; the dark lamps stay faintly visible. */
    private fun dots(canvas: Canvas) {
        val art = List(7) { r -> "." + digits.map { if (it == ':') (if (r == 2 || r == 4) "#." else "..") else DOTS[it - '0'][r] + "." }.joinToString("") }
        val left = place(canvas, (art[0].length * u).toFloat())
        val off = Paint(ink).apply { color = ui.pal.ghost }
        for (r in art.indices) for (c in art[r].indices) {
            val on = art[r][c] == '#'
            canvas.drawCircle(left + (c + .5f) * u, (r + .5f) * u, u * if (on) .43f else .3f, if (on) ink else off)
        }
    }

    /** Two cards with a fold across the middle. When a number changes, its upper half falls over the fold. */
    private fun flip(canvas: Canvas) {
        val cards = digits.split(':')
        val old = before.split(':')
        fun wide(s: String) = s.length * 7 + 1
        var left = place(canvas, ((cards.sumOf { wide(it) } + 1) * u).toFloat()).toInt()
        for ((i, card) in cards.withIndex()) {
            val w = wide(card) * u
            val was = old.getOrNull(i)
            if (turned >= 1f || was == null || was == card || was.length != card.length) card(canvas, left, w, card) else {
                half(canvas, left, w, card, true, 1f)
                half(canvas, left, w, was, false, 1f)
                if (turned < .5f) half(canvas, left, w, was, true, cos(turned * Math.PI).toFloat())
                else half(canvas, left, w, card, false, -cos(turned * Math.PI).toFloat())
            }
            val fold = (u / 3).coerceAtLeast(1)
            canvas.drawRect(left.toFloat(), ((height - fold) / 2).toFloat(), (left + w).toFloat(), ((height + fold) / 2).toFloat(), ink)
            left += w + u
        }
    }

    private fun card(canvas: Canvas, left: Int, w: Int, text: String) {
        canvas.drawRoundRect(left.toFloat(), 0f, (left + w).toFloat(), height.toFloat(), u.toFloat(), u.toFloat(), ink)
        for ((n, c) in text.withIndex()) canvas.art(left, u * 3 / 2, 1 + n * 7, 0, BLOCKS[c - '0'], ground)
    }

    /** The upper or lower half of a card, tilted so that only [tall] of its height is seen. */
    private fun half(canvas: Canvas, left: Int, w: Int, text: String, upper: Boolean, tall: Float) {
        val middle = height / 2
        canvas.save()
        canvas.scale(1f, tall, 0f, middle.toFloat())
        if (upper) canvas.clipRect(left, 0, left + w, middle) else canvas.clipRect(left, middle, left + w, height)
        bleed = if (tall < 1f) 2f else 0f
        card(canvas, left, w, text)
        bleed = 0f
        canvas.restore()
    }

    /** A round clock. The short thick hand is the hour, the long one the minute, and the thin lighter one ticks the seconds. */
    private fun hands(canvas: Canvas) {
        val left = place(canvas, (DIAL * u).toFloat()).toInt()
        val c = DIAL / 2
        dialPlace.set(left, 0, left + DIAL * u, DIAL * u)
        canvas.drawBitmap(dial, null, dialPlace, dialPaint)
        fun hand(angle: Double, from: Double, to: Double, thick: Int, p: Paint) {
            var r = from
            while (r <= to) {
                val (x, y) = at(Math.toRadians(angle), r)
                canvas.cell(left, 0, x.roundToInt() - thick / 2, y.roundToInt() - thick / 2, p, thick, thick)
                r += .5
            }
        }
        if (moves && Beat.allowed) hand(System.currentTimeMillis() / 1000 % 60 * 6.0, -5.0, 20.0, 1, mid)
        val (h, m) = Logic.clockHands(hour, minute)
        hand(h, 0.0, 11.0, 3, ink)
        hand(m, 0.0, 18.0, 1, ink)
        canvas.cell(left, 0, c - 2, c - 1, ink, 5, 3)
        canvas.cell(left, 0, c - 1, c - 2, ink, 3, 5)
    }

    companion object {
        val DESIGNS = listOf("lcd", "blocks", "dots", "flip", "hands")

        fun nameOf(design: String): Int = when (design) {
            "blocks" -> R.string.clock_blocks
            "dots" -> R.string.clock_dots
            "flip" -> R.string.clock_flip
            "hands" -> R.string.clock_hands
            else -> R.string.lcd
        }

        private const val GHOST = "88:88"
        /** The round clock is this many pixels across; odd, so it has a middle. */
        private const val DIAL = 61

        private fun art(vararg rows: String) = rows.map { it.split(' ') }

        private val BLOCKS = art(
            ".####. ###### ##..## ##..## ##..## ##..## ##..## ###### .####.",
            "..##.. .###.. ####.. ..##.. ..##.. ..##.. ..##.. ###### ######",
            "#####. ###### ....## ....## .##### #####. ##.... ###### ######",
            "#####. ###### ....## ..#### ..#### ....## ....## ###### #####.",
            "##..## ##..## ##..## ###### ###### ....## ....## ....## ....##",
            "###### ###### ##.... #####. ###### ....## ....## ###### #####.",
            ".##### ###### ##.... #####. ###### ##..## ##..## ###### .####.",
            "###### ###### ....## ....## ...##. ..##.. ..##.. ..##.. ..##..",
            ".####. ###### ##..## .####. .####. ##..## ##..## ###### .####.",
            ".####. ###### ##..## ##..## ###### .##### ....## ###### #####.",
        )
        private val DOTS = art(
            ".###. #...# #...# #...# #...# #...# .###.",
            "..#.. .##.. ..#.. ..#.. ..#.. ..#.. .###.",
            ".###. #...# ....# ..##. .#... #.... #####",
            ".###. #...# ....# ..##. ....# #...# .###.",
            "...#. ..##. .#.#. #..#. ##### ...#. ...#.",
            "##### #.... ####. ....# ....# #...# .###.",
            ".###. #.... #.... ####. #...# #...# .###.",
            "##### ....# ...#. ..#.. ..#.. ..#.. ..#..",
            ".###. #...# #...# .###. #...# #...# .###.",
            ".###. #...# #...# .#### ....# ....# .###.",
        )
        private val SMALL = art(
            "### #.# #.# #.# ###", ".#. ##. .#. .#. ###", "### ..# ### #.. ###", "### ..# ### ..# ###", "#.# #.# ### ..# ..#",
            "### #.. ### ..# ###", "### #.. ### #.# ###", "### ..# ..# ..# ..#", "### #.# ### #.# ###", "### #.# ### ..# ###",
        )
    }
}

/** Pick how the clock on home is drawn. Every sample shows the time now. */
@SuppressLint("ViewConstructor")
class ClockScreen(act: HomeActivity) : Screen(act) {
    private val grid = LinearLayout(act).apply { orientation = VERTICAL }

    init {
        addView(header(act, ui, R.string.clock_design), LayoutParams(MATCH, WRAP))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(grid, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 14f))
        rebuild()
    }

    private fun rebuild(): Unit = styleGrid(act, ui, grid, act.prefs.clockDesign, { design ->
        ClockView(act, ui, if (design == "hands") 48f else 34f, design, act.prefs.moves(Moves.CLOCK)).apply { now(act.prefs.clock24) }
    }, ClockView.DESIGNS.map { it to ClockView.nameOf(it) }) { design ->
        act.prefs.clockDesign = design
        act.homeChanged()
        rebuild()
    }
}
