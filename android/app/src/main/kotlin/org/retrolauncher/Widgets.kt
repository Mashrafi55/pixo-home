package org.retrolauncher

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.TextPaint
import android.util.TypedValue
import android.os.Looper
import android.os.SystemClock
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.ViewConfiguration
import android.widget.FrameLayout
import java.util.IdentityHashMap
import kotlin.math.abs
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** Hand-drawn icons as rows of pixels: '#' is ink. */
object Icons {
    private val src = mapOf(
        "phone" to "............|.###........|.###........|.###........|.##.........|.##.........|..##........|..###.......|...###..###.|....#######.|.....######.|.......###..",
        "messages" to "............|.##########.|.#........#.|.#.######.#.|.#........#.|.#.####...#.|.#........#.|.##########.|...##.......|..##........|..#.........|............",
        "camera" to "............|....####....|.##########.|.#........#.|.#...##...#.|.#..#..#..#.|.#..#..#..#.|.#...##...#.|.#........#.|.##########.|............|............",
        "browser" to "....####....|..##.##.##..|.#..#..#..#.|.#.#....#.#.|############|#..#....#..#|#..#....#..#|############|.#.#....#.#.|.#..#..#..#.|..##.##.##..|....####....",
        "music" to "............|....#######.|....#######.|....#.....#.|....#.....#.|....#.....#.|....#.....#.|..###...###.|.####..####.|.####..####.|..##....##..|............",
        "notes" to ".########...|.#......##..|.#......#.#.|.#......###.|.#........#.|.#.######.#.|.#........#.|.#.######.#.|.#........#.|.#.####...#.|.#........#.|.##########.",
        "gallery" to "............|.##########.|.#........#.|.#.....##.#.|.#.....##.#.|.#........#.|.#..#.....#.|.#.###..#.#.|.######.###.|.##########.|.##########.|............",
        "maps" to "....####....|...######...|..###..###..|..##....##..|..##....##..|..###..###..|...######...|...######...|....####....|....####....|.....##.....|.....##.....",
        // The sun breathes: its long and short rays trade places. Drawn on a finer grid, played forwards and back.
        "sun1" to "...........##...........|...........##...........|...........##...........|...........##...........|...........##...........|......#..........#......|.....###...##...###.....|......#..######..#......|........########........|.......##########.......|.......##########.......|#####.############.#####|#####.############.#####|.......##########.......|.......##########.......|........########........|......#..######..#......|.....###...##...###.....|......#..........#......|...........##...........|...........##...........|...........##...........|...........##...........|...........##...........",
        "sun2" to "........................|...........##...........|...........##...........|...........##...........|...........##...........|.....##..........##.....|.....###...##...###.....|......#..######..#......|........########........|.......##########.......|.......##########.......|.####.############.####.|.####.############.####.|.......##########.......|.......##########.......|........########........|......#..######..#......|.....###...##...###.....|.....##..........##.....|...........##...........|...........##...........|...........##...........|...........##...........|........................",
        "sun3" to "........................|........................|...........##...........|...........##...........|.....#.....##.....#.....|....###..........###....|.....###...##...###.....|......#..######..#......|........########........|.......##########.......|.......##########.......|..###.############.###..|..###.############.###..|.......##########.......|.......##########.......|........########........|......#..######..#......|.....###...##...###.....|....###..........###....|.....#.....##.....#.....|...........##...........|...........##...........|........................|........................",
        "sun4" to "........................|........................|........................|....#......##......#....|...###.....##.....###...|....###..........###....|.....###...##...###.....|......#..######..#......|........########........|.......##########.......|.......##########.......|...##.############.##...|...##.############.##...|.......##########.......|.......##########.......|........########........|......#..######..#......|.....###...##...###.....|....###..........###....|...###.....##.....###...|....#......##......#....|........................|........................|........................",
        "cold1" to ".....##.....|...#.##.#...|....####....|.#...##...#.|..#..##..#..|############|############|..#..##..#..|.#...##...#.|....####....|...#.##.#...|.....##.....",
        "cold2" to "............|...#.##.#...|....####....|.....##.....|..#..##..#..|.##########.|.##########.|..#..##..#..|.....##.....|....####....|...#.##.#...|............",
        "check" to "............|..........##|.........##.|........##..|.......##...|##....##....|.##..##.....|..####......|...##.......|............|............|............",
        "play" to "............|...##.......|...####.....|...######...|...########.|...#########|...#########|...########.|...######...|...####.....|...##.......|............",
        "pause" to "............|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|..###..###..|............",
        "next" to "............|............|.##.....##..|.####...##..|.######.##..|.#########..|.#########..|.######.##..|.####...##..|.##.....##..|............|............",
        "prev" to "............|............|..##.....##.|..##...####.|..##.######.|..#########.|..#########.|..##.######.|..##...####.|..##.....##.|............|............",
        "close" to "............|............|..##....##..|...##..##...|....####....|.....##.....|....####....|...##..##...|..##....##..|............|............|............",
        "grip" to "............|............|.##########.|.##########.|............|.##########.|.##########.|............|.##########.|.##########.|............|............",
        "gear" to ".....###.....|.##..###..##.|.###########.|..#########..|..###...###..|####.....####|####.....####|####.....####|..###...###..|..#########..|.###########.|.##..###..##.|.....###.....",
        "plus" to "............|............|.....##.....|.....##.....|.....##.....|..########..|..########..|.....##.....|.....##.....|.....##.....|............|............",
        "search" to "...####....|..#....#...|.#......#..|.#......#..|.#......#..|.#......#..|..#....#...|...####.#..|.........#.|..........#|.........##",
        "cup1" to "...+..+.....|....#..#....|....#..#....|...#..#.....|............|.########...|.##########.|.########..#|.########..#|.##########.|.########...|..######....",
        "cup2" to "....+..+....|....#..#....|...#..#.....|...#..#.....|............|.########...|.##########.|.########..#|.########..#|.##########.|.########...|..######....",
        "cup3" to "....+..+....|...#..#.....|...#..#.....|....#..#....|............|.########...|.##########.|.########..#|.########..#|.##########.|.########...|..######....",
        "cup4" to "...+..+.....|...#..#.....|....#..#....|....#..#....|............|.########...|.##########.|.########..#|.########..#|.##########.|.########...|..######....",
        // The cassette beside the music buttons: only its two wheels turn.
        "tape1" to ".######################.|########################|##....................##|##..++++++++++++......##|##....................##|##..################..##|##..##...######...##..##|##..#.....####.....#..##|##..#.###.####.###.#..##|##..#.....####.....#..##|##..##...######...##..##|##..################..##|##....................##|########################|#######.###..###.#######|########################|.######################.",
        "tape2" to ".######################.|########################|##....................##|##..++++++++++++......##|##....................##|##..################..##|##..##...######...##..##|##..#.#...####.#...#..##|##..#..#..####..#..#..##|##..#...#.####...#.#..##|##..##...######...##..##|##..################..##|##....................##|########################|#######.###..###.#######|########################|.######################.",
        "tape3" to ".######################.|########################|##....................##|##..++++++++++++......##|##....................##|##..################..##|##..##...######...##..##|##..#..#..####..#..#..##|##..#..#..####..#..#..##|##..#..#..####..#..#..##|##..##...######...##..##|##..################..##|##....................##|########################|#######.###..###.#######|########################|.######################.",
        "tape4" to ".######################.|########################|##....................##|##..++++++++++++......##|##....................##|##..################..##|##..##...######...##..##|##..#...#.####...#.#..##|##..#..#..####..#..#..##|##..#.#...####.#...#..##|##..##...######...##..##|##..################..##|##....................##|########################|#######.###..###.#######|########################|.######################.",
        "bars1" to "............|............|....##......|....##......|....##..##..|.##.##..##..|.##.##..##..|.##.##..##..|.##.##..##..|.##.##..##..|............|............",
        "bars2" to "............|............|.##.........|.##.........|.##.....##..|.##.....##..|.##.##..##..|.##.##..##..|.##.##..##..|.##.##..##..|............|............",
        "bars3" to "............|............|........##..|........##..|....##..##..|....##..##..|....##..##..|.##.##..##..|.##.##..##..|.##.##..##..|............|............",
        "watch1" to "....####....|..##....##..|.#...##...#.|.#...##...#.|#....##....#|#....##....#|#....##....#|#..........#|.#........#.|.#........#.|..##....##..|....####....",
        "watch2" to "....####....|..##....##..|.#........#.|.#........#.|#..........#|#....#####.#|#....#####.#|#..........#|.#........#.|.#........#.|..##....##..|....####....",
        "watch3" to "....####....|..##....##..|.#........#.|.#........#.|#..........#|#....##....#|#....##....#|#....##....#|.#...##...#.|.#...##...#.|..##....##..|....####....",
        "watch4" to "....####....|..##....##..|.#........#.|.#........#.|#..........#|#.#####....#|#.#####....#|#..........#|.#........#.|.#........#.|..##....##..|....####....",
        "slide1" to ".##########.|.#........#.|.#........#.|.#........#.|.#........#.|.#........#.|.#........#.|.#........#.|.#.######.#.|.#.######.#.|.#.######.#.|.##########.",
        "slide2" to ".##########.|.#........#.|.#........#.|.#........#.|.#........#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.##########.",
        "slide3" to ".##########.|.#........#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.#.######.#.|.##########.",
        "up" to "....#....|...###...|..#####..|.#######.|#########",
        "down" to "#########|.#######.|..#####..|...###...|....#....",
    )
    private val cache = HashMap<String, Array<String>>()

    val names: Set<String> get() = src.keys

    /** All frames of an animation: name1, name2 and so on. Longer ones run forwards and then back. */
    fun reel(name: String): List<Array<String>> {
        Sky.reel(name)?.let { return it }
        Cat.reel(name)?.let { return it }
        val all = generateSequence(1) { it + 1 }.map { rows(name + it) }.takeWhile { it != null }.filterNotNull().toList()
        // Steam only rises, so it starts over instead of running back. Every picture stays for two steps.
        if (name == "cup" || name == "watch") return all.flatMap { listOf(it, it) }
        return if (all.size <= 2 || name == "tape") all else all + all.subList(1, all.size - 1).reversed()
    }

    fun rows(name: String?): Array<String>? {
        if (name == null) return null
        cache[name]?.let { return it }
        val rows = src[name]?.split('|')?.toTypedArray() ?: return null
        cache[name] = rows
        return rows
    }
}

/** One pixel icon, or a letter tile when the app has no hand-drawn icon. Every pixel lands on whole screen pixels. */
@SuppressLint("ViewConstructor")
class IconView(ctx: Context, private val ui: Ui, private var size: Float) : View(ctx) {
    private companion object {
        /** Drawings up to this wide get whole screen pixels for each of theirs; the gear is 13 wide, so that it has a middle. */
        const val FULL = 13
    }

    private var rows: Array<String>? = null
    private var letter = ""
    private var cell = 1
    private var span = 12
    private var cols = 12
    private var lines = 12
    private val paint = Paint().apply { color = ui.pal.ink }
    /** Half-tone, for the grey parts of icons converted from an app's own picture. */
    private val half = Paint().apply { color = ui.pal.ink and 0x00FFFFFF or 0x73000000 }
    private val letterPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ui.lcdBold
        textAlign = Paint.Align.CENTER
        color = ui.pal.ground
    }
    private var solid = solidTone(ui.pal.ink, ui.pal.ground)
    private val bounds = Rect()
    /** The drawings shown so far as tiny images, one dot per pixel: less work to show than a hundred squares each time. */
    private val pictures = IdentityHashMap<Array<String>, Bitmap>()
    private val place = Rect()
    private val plain = Paint().apply { isFilterBitmap = false }
    private var reel: List<Array<String>> = emptyList()
    private var frame = 0
    private var falls = false
    /** Goes on without taking turns, like a walk. */
    private var loops = false
    /** The story on home: it goes on where it stopped, see [Cat.storyAt]. */
    private var keeps = false
    private var playing = false
    private var first = 0
    private var every = 22
    private var visible = false

    init {
        set(null, "")
        // On phones that change their refresh rate, a picture this slow never needs a fast screen.
        if (Build.VERSION.SDK_INT >= 35) requestedFrameRate = REQUESTED_FRAME_RATE_CATEGORY_LOW
    }

    /**
     * One step of the shared [Beat]. A picture waits for its turn, makes its movement once, and ends on its first
     * frame. Rain cannot hang in the air, so it has no turns: it falls all the time, now faster and now slower.
     * Pictures with only two frames change every third step. Returns false while waiting.
     */
    fun step(n: Int): Boolean {
        if (reel.size < 2) return false
        if (loops) {
            // no turns
        } else if (falls) {
            if (n % 48 >= 24 && n % 2 != 0) return true
        } else {
            if (!playing && n % every != first) return false
            playing = true
            if (reel.size == 2 && n % 3 != 0) return true
        }
        val was = reel[frame]
        frame = (frame + 1) % reel.size
        if (keeps) Cat.storyAt = frame
        if (!reel[frame].contentEquals(was)) invalidate() // some pictures stay for more than one step
        if (frame == 0) playing = false
        return playing || falls || loops
    }

    /** How many steps after [n] its next turn is. */
    fun untilTurn(n: Int): Int = Logic.untilTurn(n, first, every)

    /** Back to the first picture, which is the one that reads best when nothing moves. */
    fun rest() {
        if (frame == 0) return
        frame = 0
        invalidate()
    }

    /**
     * A tiny animation, like an old LCD game. It only redraws this one small
     * view, a few times a second at most, and stops whenever the view is not on screen or [picturesMove] says no.
     */
    fun play(name: String, first: Int = 0, every: Int = 22, loop: Boolean = false, keep: Boolean = false) {
        this.first = first
        this.every = every
        val all = Icons.reel(name)
        draw(all.first(), "")
        reel = all
        loops = loop
        keeps = keep
        falls = Sky.falls(name)
        restart()
    }

    /** The first picture of an animation, not moving. */
    fun still(name: String) = setRows(Icons.reel(name).first(), "")

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        restart()
    }

    private fun restart() {
        // While nothing may move, the first picture is shown: any other could be half of a jump.
        frame = if (keeps && Beat.allowed) Cat.storyAt % reel.size else 0
        invalidate()
        playing = true // it moves as soon as it is seen, and takes turns after that
        if (visible && reel.size > 1) Beat.add(this) else Beat.remove(this)
    }

    fun set(kind: String?, label: String) = setRows(Icons.rows(kind), label)

    /** Shows a ready-made pixel drawing, or the letter tile for [label] when [drawing] is null. */
    fun setRows(drawing: Array<String>?, label: String) {
        reel = emptyList()
        Beat.remove(this)
        draw(drawing, label)
    }

    private fun draw(drawing: Array<String>?, label: String) {
        pictures.clear()
        frame = 0
        rows = drawing
        letter = label.trim().take(1).uppercase()
        val was = edge(cols) to edge(lines)
        cols = rows?.get(0)?.length ?: 12
        lines = rows?.size ?: 12
        cell = (size * ui.s / if (cols <= FULL) cols else 12).roundToInt().coerceAtLeast(1)
        span = cell * 12
        letterPaint.textSize = cell * cols * .66f
        // Another picture of the same size needs no new layout.
        if (was != edge(cols) to edge(lines) || measuredWidth == 0) requestLayout()
        invalidate()
    }

    /** Another size, in design pixels. The one who calls this also measures the view again. */
    fun resize(to: Float) {
        if (to == size) return
        size = to
        cell = (size * ui.s / if (cols <= FULL) cols else 12).roundToInt().coerceAtLeast(1)
        span = cell * 12
        invalidate()
    }

    /** [ink] draws the pixels; [ground] is used for the letter inside a tile. */
    fun tint(ink: Int, ground: Int) {
        paint.color = ink
        half.color = ink and 0x00FFFFFF or 0x73000000
        letterPaint.color = ground
        solid = solidTone(ink, ground)
        pictures.clear()
        invalidate()
    }

    private fun picture(r: Array<String>): Bitmap {
        val b = Bitmap.createBitmap(cols, lines, Bitmap.Config.ARGB_8888)
        for (y in r.indices) for (x in r[y].indices) when (r[y][x]) {
            '#', solid -> b.setPixel(x, y, paint.color)
            '+' -> b.setPixel(x, y, half.color)
        }
        return b
    }

    /** The tone of a picture that is drawn in ink: its dark parts, or its bright parts when the ink is the lighter colour. */
    private fun solidTone(ink: Int, ground: Int): Char = if (Color.luminance(ink) > Color.luminance(ground)) 'b' else 'd'

    /** Where grid line [i] falls. Finer grids than the hand-drawn 12 are fitted into the same square. */
    private fun edge(i: Int): Int = if (cols <= FULL) i * cell else Math.round(i * span / cols.toFloat())

    /** Always as big as its picture, except where it is told to take no room at all, see [Pet]. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val none = MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY)
        setMeasuredDimension(if (widthMeasureSpec == none) 0 else edge(cols), if (heightMeasureSpec == none) 0 else edge(lines))
    }

    override fun onDraw(canvas: Canvas) {
        val r = reel.getOrNull(frame) ?: rows
        if (r == null) {
            val w = cell * cols
            canvas.drawRect(cell.toFloat(), cell.toFloat(), (w - cell).toFloat(), (w - cell).toFloat(), paint)
            letterPaint.getTextBounds(letter, 0, letter.length, bounds)
            canvas.drawText(letter, w / 2f, w / 2f - bounds.exactCenterY(), letterPaint)
            return
        }
        place.set(0, 0, edge(cols), edge(lines))
        canvas.drawBitmap(pictures.getOrPut(r) { picture(r) }, null, place, plain)
    }
}

/**
 * One timer for all small animations, so several pictures change in the same screen update instead of
 * each asking for its own. It runs for as long as one of them is on screen, and stops only when
 * [picturesMove] says no.
 */
object Beat {
    private const val STEP_MS = 220L
    private val handler = Handler(Looper.getMainLooper())
    private val views = LinkedHashSet<IconView>()
    /** Views on screen with a timer of their own; told when movement is switched on or off. */
    val others = LinkedHashSet<() -> Unit>()
    private var n = 0
    private var running = false
    var allowed = true
        private set
    private val tick = object : Runnable {
        override fun run() {
            n++
            var busy = false
            for (v in views) if (v.step(n)) busy = true
            // Nothing moves: no timer either, until the next turn.
            val wait = if (busy) 1 else views.minOfOrNull { it.untilTurn(n) } ?: 1
            n += wait - 1
            due = SystemClock.uptimeMillis() + wait * STEP_MS
            handler.postDelayed(this, wait * STEP_MS)
        }
    }

    fun add(v: IconView) {
        if (!views.add(v)) return wake() // a new picture in the same place: the others keep their turns
        n = 0 // something new came on screen: move now, not after the rest
        if (running) {
            handler.removeCallbacks(tick)
            handler.postDelayed(tick, STEP_MS)
            due = SystemClock.uptimeMillis() + STEP_MS
        }
        update()
    }

    private var due = 0L

    /** Ends a pause between two turns early, without losing count. */
    private fun wake() {
        if (!running) return
        val left = ((due - SystemClock.uptimeMillis()) / STEP_MS).toInt()
        if (left < 1) return
        n -= left
        due -= left * STEP_MS
        handler.removeCallbacks(tick)
        handler.postAtTime(tick, due)
    }

    fun remove(v: IconView) {
        if (views.remove(v)) update()
    }

    /** Home came into view, or battery saver was switched on or off. */
    fun check(ctx: Context) {
        val now = picturesMove(ctx)
        if (now == allowed) return
        allowed = now
        if (!now) for (v in views) v.rest()
        update()
        for (o in others.toList()) o()
    }

    private fun update() {
        val run = allowed && views.isNotEmpty()
        if (run == running) return
        running = run
        n = 0
        if (run) handler.postDelayed(tick, STEP_MS) else handler.removeCallbacks(tick)
    }
}

/** The small pictures: still in battery saver, unless the person wants them there too. Android's own "remove animations" always counts. */
fun picturesMove(ctx: Context): Boolean = motionAllowed(ctx, Prefs(ctx).saverMoves)

/** Whether things may slide and fall. In battery saver Android's animators do nothing. */
fun motionAllowed(ctx: Context, inSaver: Boolean = false): Boolean {
    val power = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
    if (!inSaver && power?.isPowerSaveMode == true) return false
    return Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
}

/** Draws one block of a pixel drawing, snapped to whole screen pixels so edges stay sharp. */
private fun Canvas.block(u: Float, x: Float, y: Float, w: Float, h: Float, p: Paint) =
    drawRect(Math.round(x * u).toFloat(), Math.round(y * u).toFloat(), Math.round((x + w) * u).toFloat(), Math.round((y + h) * u).toFloat(), p)

/** The phone's sign for "no internet", in the lower right corner of an icon [w] wide. */
private fun Canvas.mark(u: Float, w: Int, mark: Mark, p: Paint) {
    when (mark) {
        Mark.NONE -> {}
        Mark.BANG -> {
            block(u, w - 1.6f, 3.7f, 1.2f, 3f, p)
            block(u, w - 1.6f, 7.6f, 1.2f, 1.4f, p)
        }
        Mark.CROSS -> for ((x, y) in listOf(3 to 6, 1 to 6, 2 to 7, 3 to 8, 1 to 8)) block(u, w - x.toFloat(), y.toFloat(), 1f, 1f, p)
    }
}

/** Mobile signal as four rising bars, or the phone's own shape; unlit parts stay faintly visible. */
@SuppressLint("ViewConstructor")
class SignalView(ctx: Context, ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val off = Paint().apply { color = ui.pal.ghost }
    private val u = 1.5f * ui.s * ui.topScale
    private val style = SignalStyle.of(ctx)
    private val art = style.art
    private val w = art?.get(0)?.get(0)?.length ?: 11
    private var level = 0
    /** The other SIM, drawn as dots under the bars; -1 when this icon is for one SIM only. */
    private var second = -1
    private var mark = Mark.NONE

    fun show(level: Int, second: Int = -1, trouble: Boolean = false) {
        val mark = if (trouble) style.mark else Mark.NONE
        if (this.level == level && this.second == second && this.mark == mark) return
        this.level = level
        this.second = second
        this.mark = mark
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(Math.round(w * u), Math.round(9 * u))

    /** One bar or dot, pixel by pixel, so the sign can take a bite out of it. */
    private fun Canvas.bar(i: Int, top: Int, rows: Int, lit: Boolean) {
        for (y in top until top + rows) for (x in i * 3..i * 3 + 1) {
            if (!Logic.cutForMark(mark, x, y, w)) block(u, x.toFloat(), y.toFloat(), 1f, 1f, if (lit) ink else off)
        }
    }

    override fun onDraw(canvas: Canvas) {
        if (second >= 0) {
            for (i in 0 until 4) {
                canvas.bar(i, 3 - i, 3 + i, i < level)
                canvas.bar(i, 7, 2, i < second)
            }
        } else if (art != null) {
            val a = art[level.coerceIn(0, 4)]
            for (y in a.indices) for (x in a[y].indices) {
                if (a[y][x] != '.' && !Logic.cutForMark(mark, x, y, w, 3)) canvas.block(u, x.toFloat(), y.toFloat(), 1f, 1f, if (a[y][x] == '#') ink else off)
            }
        } else for (i in 0 until 4) canvas.bar(i, 6 - i * 2, 3 + i * 2, i < level)
        canvas.mark(u, w, mark, ink)
    }
}

/** Wi-Fi as a dot and three arcs, or the phone's own shape. */
@SuppressLint("ViewConstructor")
class WifiView(ctx: Context, ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val off = Paint().apply { color = ui.pal.ghost }
    private val u = 1.5f * ui.s * ui.topScale
    private val style = SignalStyle.of(ctx)
    private val art = style.wifi
    private var level = 0
    private var mark = Mark.NONE
    /** The arcs leave no room for the sign, so the icon gets a little wider with it, as on the phone. */
    private val w: Int get() = art?.get(0)?.get(0)?.length ?: if (mark == Mark.NONE) 11 else 13

    fun show(level: Int, trouble: Boolean) {
        val mark = if (trouble) style.mark else Mark.NONE
        if (this.level == level && this.mark == mark) return
        this.level = level
        this.mark = mark
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(Math.round(w * u), Math.round(9 * u))

    override fun onDraw(canvas: Canvas) {
        val rows = art?.get(level.coerceIn(0, 4)) ?: ART
        for (y in rows.indices) for (x in rows[y].indices) {
            val c = rows[y][x]
            if (c == '.' || Logic.cutForMark(mark, x, y, w)) continue
            val lit = if (art != null) c == '#' else c - '0' <= level // 0 is the dot, 3 the outer arc
            canvas.block(u, x.toFloat(), y.toFloat(), 1f, 1f, if (lit) ink else off)
        }
        canvas.mark(u, w, mark, ink)
    }

    private companion object {
        val ART = arrayOf(
            ".333333333.",
            "3.........3",
            "..2222222..",
            ".2.......2.",
            "...11111...",
            "..1.....1..",
            "...........",
            "....000....",
            "....000....",
        )
    }
}

/**
 * The music equaliser: nine bars of LCD segments moving in a travelling zigzag.
 * It redraws only itself, about six times a second, and only while music is
 * playing and the view is on screen. It stops with the others, see [Beat].
 */
@SuppressLint("ViewConstructor")
class EqView(ctx: Context, ui: Ui, private val moves: Boolean) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val off = Paint().apply { color = ui.pal.ghost }
    private val u = ui.s
    private var phase = 0
    private var visible = false
    var playing = false
        set(v) {
            if (field == v) return
            field = v
            restart()
            invalidate()
        }
    private val step = object : Runnable {
        override fun run() {
            phase++
            invalidate()
            postDelayed(this, STEP_MS)
        }
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        visible = isVisible
        if (isVisible) Beat.others.add(onMotion) else Beat.others.remove(onMotion)
        restart()
    }

    private val onMotion: () -> Unit = { restart() }

    private fun restart() {
        removeCallbacks(step)
        if (visible && playing && moves && Beat.allowed) postDelayed(step, STEP_MS)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(Math.round((Logic.EQ_BARS * 5 - 1) * u), Math.round((Logic.EQ_SEGMENTS * 4 - 1) * u))

    override fun onDraw(canvas: Canvas) {
        for (bar in 0 until Logic.EQ_BARS) {
            val h = if (playing) Logic.eqHeight(bar, phase) else 1
            for (seg in 0 until Logic.EQ_SEGMENTS) {
                canvas.block(u, bar * 5f, (Logic.EQ_SEGMENTS - 1 - seg) * 4f, 4f, 3f, if (seg < h) ink else off)
            }
        }
    }

    private companion object {
        const val STEP_MS = 160L
    }
}

/** A tick box for tasks. */
@SuppressLint("ViewConstructor")
class CheckView(ctx: Context, ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val u = ui.s
    var on = false
        set(v) {
            if (field == v) return
            field = v
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(Math.round(20 * u), Math.round(20 * u))

    override fun onDraw(canvas: Canvas) {
        canvas.block(u, 0f, 0f, 20f, 2f, ink)
        canvas.block(u, 0f, 18f, 20f, 2f, ink)
        canvas.block(u, 0f, 0f, 2f, 20f, ink)
        canvas.block(u, 18f, 0f, 2f, 20f, ink)
        if (on) canvas.block(u, 5f, 5f, 10f, 10f, ink)
    }
}

/** The month as a grid: today is filled in, holidays have a box around them. */
@SuppressLint("ViewConstructor")
class MonthView(ctx: Context, private val ui: Ui) : View(ctx) {
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ui.regular
        textAlign = Paint.Align.CENTER
    }
    private val fill = Paint().apply { color = ui.pal.ink }
    private val box = Paint().apply {
        color = ui.pal.ink
        style = Paint.Style.STROKE
        strokeWidth = ui.px(2f).toFloat()
    }
    private val head = ui.px(24f)
    private val rowHeight = ui.px(34f)
    private var offset = 0
    private var days = 30
    private var today = 1
    private var names = Array(7) { "" }
    var holidays: Set<Int> = emptySet()
        set(v) {
            field = v
            invalidate()
        }

    init {
        refresh()
    }

    /** Works out this month's shape. Called when the day changes. */
    fun refresh() {
        val c = java.util.Calendar.getInstance()
        today = c.get(java.util.Calendar.DAY_OF_MONTH)
        days = c.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        val first = c.firstDayOfWeek
        c.set(java.util.Calendar.DAY_OF_MONTH, 1)
        offset = (c.get(java.util.Calendar.DAY_OF_WEEK) - first + 7) % 7
        val short = java.text.DateFormatSymbols.getInstance().shortWeekdays
        names = Array(7) { short[(first - 1 + it) % 7 + 1].take(2) }
        requestLayout()
        invalidate()
    }

    private val rows: Int get() = (offset + days + 6) / 7

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(getDefaultSize(0, widthMeasureSpec), head + rows * rowHeight)

    override fun onDraw(canvas: Canvas) {
        val cw = width / 7f
        text.textSize = ui.textPx(18f)
        text.color = ui.pal.mid
        for (i in 0 until 7) canvas.drawText(names[i], cw * i + cw / 2, head * .72f, text)
        text.textSize = ui.textPx(24f)
        val base = rowHeight / 2f + text.textSize * .34f
        for (d in 1..days) {
            val i = offset + d - 1
            val x = cw * (i % 7)
            val y = head + rowHeight * (i / 7).toFloat()
            text.color = ui.pal.ink
            if (d == today) {
                canvas.drawRect(x, y, x + cw, y + rowHeight, fill)
                text.color = ui.pal.ground
            } else if (d in holidays) {
                val h = box.strokeWidth / 2
                canvas.drawRect(x + h, y + h, x + cw - h, y + rowHeight - h, box)
            }
            canvas.drawText(d.toString(), x + cw / 2, y + base, text)
        }
    }
}

/** An on/off switch drawn as a box with a square knob. */
@SuppressLint("ViewConstructor")
class SwitchView(ctx: Context, private val ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val ground = Paint().apply { color = ui.pal.ground }
    private val u = ui.px(1f)
    var on = false
        set(v) {
            field = v
            isSelected = v
            invalidate()
        }

    init {
        isClickable = true
        isFocusable = true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(50 * u, 44 * u) // taller than the picture, so it is easy to tap

    override fun onDraw(canvas: Canvas) {
        fun rect(x: Int, y: Int, w: Int, h: Int, p: Paint) =
            canvas.drawRect((x * u).toFloat(), ((y + 9) * u).toFloat(), ((x + w) * u).toFloat(), ((y + 9 + h) * u).toFloat(), p)
        rect(0, 0, 50, 26, ink)
        if (on) rect(28, 4, 18, 18, ground) else {
            rect(2, 2, 46, 22, ground)
            rect(4, 4, 18, 18, ink)
        }
    }
}

/**
 * The launcher's own status strip, in the place where Android's status bar
 * normally sits: date or time on the left; signal, Wi-Fi and battery on the right.
 */
/** Text in the top strip, as large as the text in Android's own bar. */
private const val TOP_TEXT = 16f

@SuppressLint("ViewConstructor")
class StatusStrip(ctx: Context, private val ui: Ui) : LinearLayout(ctx) {
    private val left: TextView = ui.label(ctx, TOP_TEXT * ui.topScale)
    /** Everything Android's own bar may show, in its order. The first ones are the last to be dropped for room. */
    val alarm = GlyphView(ctx, ui).apply { show(GlyphView.ALARM, ctx.getString(R.string.alarm_desc)) }
    val quiet = GlyphView(ctx, ui)
    val bluetooth = GlyphView(ctx, ui).apply { show(GlyphView.BLUETOOTH, ctx.getString(R.string.bluetooth_desc)) }
    val headset = GlyphView(ctx, ui).apply { show(GlyphView.HEADSET, ctx.getString(R.string.headset_desc)) }
    val hotspot = GlyphView(ctx, ui).apply { show(GlyphView.HOTSPOT, ctx.getString(R.string.hotspot_desc)) }
    val dataSaver = GlyphView(ctx, ui).apply { show(GlyphView.DATA_SAVER, ctx.getString(R.string.data_saver_desc)) }
    val vpn = GlyphView(ctx, ui).apply { show(GlyphView.VPN, ctx.getString(R.string.vpn_desc)) }
    val bolt = GlyphView(ctx, ui).apply { show(GlyphView.BOLT, ctx.getString(R.string.charging_desc)) }
    val saver = GlyphView(ctx, ui).apply { show(GlyphView.SAVER, ctx.getString(R.string.saver_desc)) }
    val cable = GlyphView(ctx, ui).apply { show(GlyphView.CABLE, ctx.getString(R.string.cable_desc)) }
    val plane = GlyphView(ctx, ui).apply { show(GlyphView.PLANE, ctx.getString(R.string.plane_desc)) }
    private val labels = List(2) { ui.label(ctx, TOP_TEXT * .85f * ui.topScale) }
    private val bars = List(2) { SignalView(ctx, ui) }
    val wifi = WifiView(ctx, ui)
    val battery = BatteryView(ctx, ui)
    val percent: TextView = ui.label(ctx, TOP_TEXT * ui.topScale)
    private var text = ""
    private var extra = ""
    /** The normal space before each icon. */
    private val gaps = HashMap<View, Int>()

    init {
        gravity = Gravity.CENTER_VERTICAL
        fun add(v: View, gap: Float) {
            gaps[v] = ui.px(gap)
            addView(v, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
        addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        for (v in listOf(alarm, bluetooth, headset, quiet, hotspot, dataSaver, vpn, saver)) add(v, 7f)
        add(plane, 7f)
        add(cable, 7f)
        // Phones with the triangle icon put Wi-Fi first, those with bars put it last.
        val wifiFirst = SignalStyle.of(ctx).art != null
        if (wifiFirst) add(wifi, 7f)
        for (i in 0 until 2) {
            add(labels[i], 7f)
            add(bars[i], if (i == 0) 5f else 6f)
        }
        if (!wifiFirst) add(wifi, 7f)
        add(battery, 8f)
        add(bolt, 3f)
        add(percent, 6f)
        for (i in 1 until childCount) getChildAt(i).visibility = GONE
        battery.visibility = VISIBLE
        percent.visibility = VISIBLE
    }

    // ---- waiting notifications, after the text on the left

    private var noteIds: List<String> = emptyList()
    private var notes: List<Drawable> = emptyList()
    private var noteRoom = 0
    private val noteSize = ui.px(14f * ui.topScale)
    private val noteGap = ui.px(5f)
    private val noteDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ui.pal.ink }

    fun showNotes(icons: List<BarIcon>) {
        val ids = icons.map { it.id }
        if (ids == noteIds) return
        noteIds = ids
        notes = icons.mapNotNull {
            try {
                it.icon.loadDrawable(context)?.mutate()?.apply { setTint(ui.pal.ink) }
            } catch (e: RuntimeException) {
                null // the app was just removed
            }
        }
        invalidate()
    }

    /** As many icons as fit, then a dot for the rest, as Android's bar does. */
    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        var x = paddingLeft + ceil(left.paint.measureText(left.text.toString())).toInt() + noteGap * 2
        val end = x + noteRoom - noteGap * 2
        val y = paddingTop + (height - paddingTop - paddingBottom - noteSize) / 2
        notes.forEachIndexed { i, d ->
            val more = if (i < notes.size - 1) noteGap * 2 else 0
            if (x + noteSize + more > end) {
                if (x + noteGap <= end) canvas.drawCircle(x + noteGap / 2f, y + noteSize / 2f, noteGap * .4f, noteDot)
                return
            }
            d.setBounds(x, y, x + noteSize, y + noteSize)
            d.draw(canvas)
            x += noteSize + noteGap
        }
    }

    /** The date or time, and a word after it that is dropped when the icons need the room. */
    fun setText(text: String, extra: String) {
        this.text = text
        this.extra = extra
        fit()
    }

    /**
     * The signal of each SIM, drawn the way this phone draws it: one set of bars per SIM, or both in one icon.
     * [dataSub] is the SIM that carries data; its network name shows only while mobile data is [inUse].
     * [trouble] says in words why mobile data gives no internet, or is null.
     */
    fun showSims(sims: List<Sim>, dataSub: Int, inUse: Boolean, trouble: String?) {
        val data = sims.firstOrNull { it.subId == dataSub } ?: sims.firstOrNull()
        val other = sims.firstOrNull { it !== data }
        val stack = SignalStyle.of(context).stacked && data != null && other != null
        for (i in 0 until 2) {
            val sim = if (stack) data.takeIf { i == 0 } else sims.getOrNull(i)
            bars[i].visibility = if (sim == null) GONE else VISIBLE
            val name = if (sim == null) "" else listOf(
                if (sim.roaming) "R" else "",
                if (inUse && sim === data) sim.label else "",
            ).filter { it.isNotEmpty() }.joinToString(" ")
            labels[i].visibility = if (name.isEmpty()) GONE else VISIBLE
            labels[i].text = name
            if (sim != null) {
                bars[i].show(sim.level, if (stack) other!!.level else -1, trouble != null && sim === data)
                bars[i].contentDescription = resources.getString(R.string.signal_desc, sim.level) +
                    (if (stack) ", " + resources.getString(R.string.signal_desc, other!!.level) else "") +
                    (if (trouble != null && sim === data) ", $trouble" else "")
            }
        }
        fit()
    }

    /** What is switched on, before anything is dropped for room. */
    fun set(v: View, on: Boolean) {
        v.tag = on
        fit()
    }

    /** The camera hole, left and right edge, when it sits in this line; nothing may be drawn there. */
    var hole: IntRange? = null
        set(v) {
            if (field == v) return
            field = v
            post { fit() }
        }

    /**
     * Makes everything fit on one line and around the camera hole. First the gaps shrink, then the extra
     * word goes, then icons move to the left of the camera, then the battery number and the least urgent icons go.
     */
    fun fit() {
        for (v in listOf(alarm, bluetooth, headset, quiet, hotspot, dataSaver, vpn, saver, plane, cable, bolt)) v.visibility = if (v.tag == true) VISIBLE else GONE
        percent.visibility = VISIBLE
        val full = if (extra.isEmpty()) text else "$text   $extra"
        if (width == 0) {
            left.text = full
            return
        }
        for (line in listOf(full, text)) for (tight in listOf(1f, .8f, .6f)) if (arrange(line, tight, false)) return
        for (line in listOf(full, text)) if (arrange(line, .6f, true)) return
        for (v in listOf(percent, dataSaver, headset, vpn, hotspot, saver, bluetooth, alarm)) {
            if (v.visibility == GONE) continue
            v.visibility = GONE
            if (arrange(text, .6f, true)) return
        }
    }

    /** Places [line] and the icons if they fit, with gaps scaled by [tight]; icons go left of the camera only if [split]. */
    private fun arrange(line: String, tight: Float, split: Boolean): Boolean {
        val icons = (1 until childCount).map { getChildAt(it) }.filter { it.visibility != GONE }
        fun gap(v: View) = (gaps.getValue(v) * tight).roundToInt()
        val widths = icons.map {
            it.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            it.measuredWidth + gap(it)
        }
        val textWidth = ceil(left.paint.measureText(line)).toInt()
        val end = width - paddingRight
        val hole = hole
        var first = 0
        var jump = 0 // extra space that carries the right-hand icons past the camera
        if (hole == null) {
            if (textWidth + widths.sum() > end - paddingLeft) return false
        } else {
            val rightRoom = end - hole.last
            val leftRoom = hole.first - ui.px(4f) - paddingLeft - textWidth
            if (leftRoom < 0) return false
            val glued = icons.map { v -> v === bolt || v === percent || bars.indices.any { bars[it] === v && labels[it].visibility != GONE } }
            first = Logic.splitStrip(widths, glued, leftRoom, rightRoom) ?: return false
            if (first > 0 && !split) return false
            if (first in 1 until icons.size) jump = end - widths.drop(first).sum() - (hole.first - ui.px(4f))
        }
        for ((i, v) in icons.withIndex()) {
            val m = gap(v) + if (i == first) jump else 0
            val p = v.layoutParams as LayoutParams
            if (p.marginStart != m) {
                p.marginStart = m
                v.layoutParams = p
            }
        }
        if (left.text.toString() != line) left.text = line
        noteRoom = (if (hole == null) end - widths.sum() else hole.first - ui.px(4f) - widths.take(first).sum()) - paddingLeft - textWidth
        invalidate()
        return true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        post { fit() }
    }
}

/** A small fixed pixel picture for the top strip: airplane mode, do not disturb and the like. */
@SuppressLint("ViewConstructor")
class GlyphView(ctx: Context, ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val u = 1.5f * ui.s * ui.topScale
    private var art: Array<String> = PLANE

    fun show(art: Array<String>, spoken: String) {
        this.art = art
        contentDescription = spoken
        requestLayout()
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(Math.round(art[0].length * u), Math.round(art.size * u))

    override fun onDraw(canvas: Canvas) {
        for (y in art.indices) for (x in art[y].indices) if (art[y][x] == '#') canvas.block(u, x.toFloat(), y.toFloat(), 1f, 1f, ink)
    }

    companion object {
        val ALARM = arrayOf(
            "##.....##",
            "#..###..#",
            "..#####..",
            ".###.###.",
            ".###.###.",
            ".###..##.",
            ".#######.",
            "..#####..",
            ".#.###.#.",
        )
        val BOLT = arrayOf(
            "...##",
            "..##.",
            ".##..",
            "#####",
            "..##.",
            ".##..",
            "##...",
        )
        val BLUETOOTH = arrayOf(
            "..##..",
            "..#.#.",
            "#.#..#",
            ".###.#",
            "..##..",
            ".###.#",
            "#.#..#",
            "..#.#.",
            "..##..",
        )
        val HEADSET = arrayOf(
            "..#####..",
            ".#.....#.",
            "#.......#",
            "#.......#",
            "##.....##",
            "##.....##",
            "##.....##",
            "##.....##",
        )
        val HOTSPOT = arrayOf(
            "..#####..",
            ".#.....#.",
            "#..###..#",
            "#.#...#.#",
            "#.#.#.#.#",
            "#.#.#.#.#",
            "#...#...#",
            ".#..#..#.",
        )
        val DATA_SAVER = arrayOf(
            "..#####..",
            ".#.....#.",
            "#...#...#",
            "#...#...#",
            "#.#####.#",
            "#...#...#",
            "#...#...#",
            ".#.....#.",
            "..#####..",
        )
        val VPN = arrayOf(
            ".###.......",
            "#...#......",
            "#...#######",
            "#...#..#.#.",
            ".###...#.#.",
        )
        val CABLE = arrayOf(
            "..#.......#..",
            ".#.........#.",
            "#..#..#..#..#",
            ".#.........#.",
            "..#.......#..",
        )
        val PLANE = arrayOf(
            ".....#.....",
            "....###....",
            "....###....",
            "..#######..",
            "###########",
            "##..###..##",
            "....###....",
            "...#####...",
            "...##.##...",
        )
        val DND = arrayOf(
            "..#####..",
            ".#######.",
            "#########",
            "#########",
            "##.....##",
            "#########",
            "#########",
            ".#######.",
            "..#####..",
        )
        val VIBRATE = arrayOf(
            "...#####...",
            "...#...#...",
            "#..#...#..#",
            "#.##...##.#",
            "#..#...#..#",
            "#.##...##.#",
            "#..#...#..#",
            "...#.#.#...",
            "...#####...",
        )
        val SILENT = arrayOf(
            "#....#.....",
            ".#.#####...",
            "..#.####...",
            "..##.###...",
            "..###.##...",
            "..####.#...",
            ".######.#..",
            "........#..",
            "....##...#.",
        )
        val SAVER = arrayOf(
            "..###..",
            "#######",
            "#.....#",
            "#..#..#",
            "#.###.#",
            "#..#..#",
            "#.....#",
            "#.....#",
            "#######",
        )
    }
}

/** Seven small bars, one per day; the last (today) is darker. */
@SuppressLint("ViewConstructor")
class BarsView(ctx: Context, private val ui: Ui) : View(ctx) {
    private val past = Paint().apply { color = ui.pal.mid }
    private val today = Paint().apply { color = ui.pal.ink }
    private val u = ui.px(1f)
    var values = IntArray(7)
        set(v) {
            field = v
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(67 * u, 18 * u)

    override fun onDraw(canvas: Canvas) {
        val max = (values.maxOrNull() ?: 0).coerceAtLeast(1)
        for (i in 0 until 7) {
            val h = (values[i] * 18f / max).roundToInt().coerceAtLeast(2)
            canvas.drawRect((i * 10 * u).toFloat(), ((18 - h) * u).toFloat(), ((i * 10 + 7) * u).toFloat(), (18 * u).toFloat(), if (i == 6) today else past)
        }
    }
}

/** Ten segments filling up towards a goal. */
@SuppressLint("ViewConstructor")
class ProgressView(ctx: Context, private val ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val off = Paint().apply { color = ui.pal.ghost }
    var tenths = 0
        set(v) {
            field = v
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(getDefaultSize(0, widthMeasureSpec), ui.px(8f))

    override fun onDraw(canvas: Canvas) {
        val gap = ui.px(2f)
        val w = (width - gap * 9) / 10f
        for (i in 0 until 10) {
            val x = i * (w + gap)
            canvas.drawRect(x, 0f, x + w, height.toFloat(), if (i < tenths) ink else off)
        }
    }
}

/** Battery drawn as four segments, as in the design. */
@SuppressLint("ViewConstructor")
class BatteryView(ctx: Context, ui: Ui) : View(ctx) {
    private val ink = Paint().apply { color = ui.pal.ink }
    private val off = Paint().apply { color = ui.pal.ghost }
    private val u = ui.s * ui.topScale
    var level = 0
        set(v) {
            if (field == v) return
            field = v
            invalidate()
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) = setMeasuredDimension(Math.round(28 * u), Math.round(13 * u))

    override fun onDraw(canvas: Canvas) {
        canvas.block(u, 0f, 0f, 25f, 2f, ink)
        canvas.block(u, 0f, 11f, 25f, 2f, ink)
        canvas.block(u, 0f, 0f, 2f, 13f, ink)
        canvas.block(u, 23f, 0f, 2f, 13f, ink)
        canvas.block(u, 26f, 4f, 2f, 5f, ink)
        val on = ceil(level / 25f).toInt()
        for (i in 0 until 4) canvas.block(u, 3f + i * 5, 3f, 4f, 7f, if (i < on) ink else off)
    }
}

/** A to Z down the right edge. Slide a thumb over it to jump through the app list with one hand. */
@SuppressLint("ViewConstructor")
class LetterStrip(ctx: Context, private val ui: Ui) : View(ctx) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ui.lcdBold
        textSize = 17f * ui.s
        textAlign = Paint.Align.RIGHT
    }
    var have: Set<Char> = emptySet()
        set(v) {
            field = v
            invalidate()
        }
    var onLetter: ((Char) -> Unit)? = null
    /** Typing already narrows the list, so the letters are not needed then. */
    var filtering = false
        set(v) {
            field = v
            invalidate()
        }
    private var tallest = 0
    /** False while the keyboard takes part of the height: the letters would be squeezed together, so none are drawn. */
    private val roomy: Boolean get() = !filtering && height >= tallest * .85f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        tallest = maxOf(tallest, h)
    }
    private var last = ' '

    private val rowHeight: Float get() = min(height / 26f, 23f * ui.s)
    private val top: Float get() = (height - rowHeight * 26f) / 2f

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) =
        setMeasuredDimension(ui.px(36f), getDefaultSize(0, heightMeasureSpec))

    override fun onDraw(canvas: Canvas) {
        if (!roomy) return
        val rh = rowHeight
        for (i in 0 until 26) {
            val c = 'A' + i
            paint.color = if (c in have) ui.pal.ink else ui.pal.mid
            paint.isFakeBoldText = c in have
            canvas.drawText(c.toString(), width.toFloat(), top + rh * i + rh * .5f + paint.textSize * .35f, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!roomy) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val c = 'A' + ((event.y - top) / rowHeight).toInt().coerceIn(0, 25)
                if (c != last) {
                    last = c
                    onLetter?.invoke(c)
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> last = ' '
        }
        return true
    }
}

fun rule(ctx: Context, color: Int): View = View(ctx).apply { setBackgroundColor(color) }

/** A row of joined buttons where one is chosen, like the mode switch on an old device. */
/** Makes the letters of [texts] smaller, all of them by the same amount, when one does not fit: the phone's text size can be large. */
fun fitTogether(vararg texts: TextView) {
    val full = texts[0].textSize
    fun fit() {
        val paint = TextPaint(texts[0].paint)
        // Letters snap to whole pixels and do not shrink evenly, so every size is measured.
        var k = 1f
        while (k > .55f) {
            paint.textSize = full * k
            if (texts.all { it.width == 0 || paint.measureText(it.text.toString()) + 1 <= it.width - it.paddingLeft - it.paddingRight }) break
            k -= .03f
        }
        for (t in texts) if (t.textSize != full * k) t.setTextSize(TypedValue.COMPLEX_UNIT_PX, full * k)
    }
    texts.last().addOnLayoutChangeListener { v, l, _, r, _, wasL, _, wasR, _ -> if (r - l != wasR - wasL) v.post { fit() } }
}

fun segmented(ctx: Context, ui: Ui, options: List<Pair<String, String>>, current: String, pick: (String) -> Unit): LinearLayout {
    val b = ui.px(2f)
    val box = LinearLayout(ctx)
    box.background = GradientDrawable().apply {
        setColor(0)
        setStroke(b, ui.pal.ink)
    }
    box.setPadding(b, b, b, b)
    val texts = ArrayList<TextView>()
    options.forEachIndexed { i, (key, text) ->
        if (i > 0) box.addView(rule(ctx, ui.pal.ink), LinearLayout.LayoutParams(b, LinearLayout.LayoutParams.MATCH_PARENT))
        val on = key == current
        val t: TextView = ui.label(ctx, 24f, text, if (on) ui.pal.ground else ui.pal.ink)
        t.gravity = Gravity.CENTER
        if (on) t.setBackgroundColor(ui.pal.ink) else ui.pressable(t)
        t.isSelected = on
        t.isFocusable = true
        t.setOnClickListener { if (!on) pick(key) }
        box.addView(t, LinearLayout.LayoutParams(0, ui.px(44f), 1f))
        texts += t
    }
    fitTogether(*texts.toTypedArray())
    return box
}

/** A row that can be swiped away to either side. [onGone] runs once it has left. */
@SuppressLint("ViewConstructor")
class SwipeRow(ctx: Context, content: View, private val onGone: () -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var moving = false
    private var speed: VelocityTracker? = null
    var canSwipe = true
    private var gone = false

    /** Puts a row that was swiped away back in its place. */
    fun back() {
        if (!gone) return
        gone = false
        translationX = 0f
        alpha = 1f
    }

    init {
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.rawX
                downY = ev.rawY
                moving = false
                speed?.recycle()
                speed = VelocityTracker.obtain()
            }
            MotionEvent.ACTION_MOVE -> if (start(ev)) return true
        }
        return false
    }

    private fun start(ev: MotionEvent): Boolean {
        val dx = abs(ev.rawX - downX)
        if (!moving && canSwipe && dx > slop && dx > abs(ev.rawY - downY) * 1.5f) {
            moving = true
            parent?.requestDisallowInterceptTouchEvent(true)
        }
        return moving
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val raw = MotionEvent.obtain(event).apply { setLocation(event.rawX, event.rawY) }
        speed?.addMovement(raw)
        raw.recycle()
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> if (start(event)) {
                translationX = event.rawX - downX
                alpha = 1f - (abs(translationX) / width).coerceIn(0f, .8f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                speed?.computeCurrentVelocity(1000)
                val v = speed?.xVelocity ?: 0f
                speed?.recycle()
                speed = null
                val far = abs(translationX) > width * .35f || (abs(v) > width && v * translationX > 0)
                if (moving && far && event.actionMasked == MotionEvent.ACTION_UP) {
                    animate().translationX(if (translationX > 0) width.toFloat() else -width.toFloat()).alpha(0f).setDuration(140).withEndAction {
                        gone = true
                        onGone()
                    }
                } else animate().translationX(0f).alpha(1f).setDuration(140)
                moving = false
            }
        }
        return true
    }
}
