package org.retrolauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.SystemClock
import android.provider.CalendarContract
import android.provider.Settings
import android.text.SpannableString
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val STEP_GOAL = 8000
/** The distance beside the steps, compared to the number itself. */
private const val SMALL = .68f

/**
 * The home screen: an ordered list of blocks, then the search line.
 * Which blocks are on, and their order, comes from Setup and Edit home.
 * The three layouts (list, dashboard, calendar) are starting sets of blocks.
 */
@SuppressLint("ViewConstructor")
class HomeScreen(act: HomeActivity) : Screen(act) {
    private val layout = act.prefs.layout
    private val blocks = Logic.forEdition(Logic.parseBlocks(act.prefs.text("blocks"), layout), Edition.FULL).filter { it.second }.map { it.first }.toMutableList()
    private fun has(block: String) = block in blocks

    private val column = LinearLayout(act).apply { orientation = VERTICAL }
    private val date = ui.label(act, 22f).apply { gravity = Gravity.CENTER_HORIZONTAL }
    private val clock = ClockView(act, ui, if (layout == "calendar") 60f else 84f, act.prefs.clockDesign, act.prefs.moves(Moves.CLOCK))
    private val favourites = LinearLayout(act).apply { orientation = VERTICAL }
    private val spokenFormat get() = SimpleDateFormat(if (act.prefs.clock24) "H:mm" else "h:mm a", Locale.getDefault())

    // Weather
    private val compactWeather = layout != "dashboard"
    private val skyIcon = IconView(act, ui, if (compactWeather) 24f else 48f)
    private val skyText = ui.label(act, if (compactWeather) 22f else 30f, bold = !compactWeather)
    private val skySub = ui.label(act, 20f, color = ui.pal.mid)
    private val skySize = skyText.textSize
    private val tomorrowLabel = ui.label(act, 20f, act.getString(R.string.tomorrow), ui.pal.mid)
    private var weatherBox: View? = null
    private val nextBox = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
    private val nextIcon = IconView(act, ui, 24f)
    private val nextText = ui.label(act, if (compactWeather) 20f else 22f, color = if (compactWeather) ui.pal.mid else ui.pal.ink)
    private val nextSize = nextText.textSize

    // Small blocks
    private val event = Tile(R.string.next_event)
    private val holiday = Tile(R.string.holiday)
    /** Beside "All clear", when no event is coming. */
    private val cup = IconView(act, ui, 26f).apply {
        move(Moves.CUP, this, "cup")
        visibility = GONE
    }
    private val screen = Tile(R.string.screen_time)
    private val steps = Tile(R.string.steps)
    private val walker = Steps(act, act.prefs) { showSteps() }
    private var seen = false
    private val focus = Tile(R.string.focus)
    private val bars = BarsView(act, ui)
    private val progress = ProgressView(act, ui)

    // Calendar
    private val month = MonthView(act, ui)
    private val monthTitle = ui.label(act, 28f, bold = true)
    private val monthNote = ui.label(act, 20f, color = ui.pal.mid)
    private val upcoming = LinearLayout(act).apply { orientation = VERTICAL }
    private var laterRow: List<View> = emptyList()

    // The one-line note (holiday and alarm) and the task list
    private val infoLeft = ui.label(act, 20f, color = ui.pal.mid)
    private val infoRight = ui.label(act, 20f, color = ui.pal.mid)
    private var infoRow: View? = null
    /** The dark line under the note, when the note stands alone and nothing else needs the line. */
    private var infoRule: View? = null
    private val tasks = LinearLayout(act).apply { orientation = VERTICAL }

    // Music and notifications (both need notification access)
    private val music = Music(act) { showMusic() }
    private var musicRow: SwipeRow? = null
    private val musicBox = LinearLayout(act).apply { orientation = VERTICAL }
    private val eq = if (act.prefs.musicLook == "bars") EqView(act, ui, act.prefs.moves(Moves.MUSIC)) else null
    /** The cassette; its wheels turn while music plays. */
    private val tape = if (eq == null) IconView(act, ui, Math.round(44f * ui.s / 24) * 24 / ui.s).apply { still("tape") } else null
    private var turns = false
    /** What the music block shows now. */
    private var heard: List<Any?>? = null
    private val songTitle = ui.label(act, 26f, bold = true)
    private val songArtist = ui.label(act, 20f, color = ui.pal.mid)
    private val playIcon = IconView(act, ui, 24f)
    private val controls = LinearLayout(act)
    private val alerts = LinearLayout(act).apply { orientation = VERTICAL }
    private val alertRows = ArrayList<View>()
    /** The heading of the notifications, while every one of them is shown under it. */
    private var alertHead: View? = null

    private var loadedAt = 0L
    private var shownDay = -1
    private var downX = -1f
    private var downY = 0f
    private var swiped = false

    // Blocks scroll only if more are switched on than fit on the screen.
    private val scroll = ScrollView(act).apply {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
    }
    /** Every block (or row of small ones) with the place of its first view in the column. */
    private val parts = ArrayList<Pair<String, Int>>()
    private val find = field(ui.label(act, 28f, act.getString(R.string.find_app), ui.pal.mid))
    /** The small blocks in their order. */
    private val seats = ArrayList<Pair<String, Tile>>()
    /** The first small block that is alone in its row: the other half is empty. */
    private var lone: View? = null
    private val pet = Pet(act, ui, this, scroll, column, find, if (has("steps")) steps.box else null, { lone }) { i -> parts.lastOrNull { it.second <= i }?.first }
    private val gear = FrameLayout(act)
    private var allRow: View? = null
    private val moreRow = row(MORE).apply { gravity = Gravity.CENTER }
    private val moreText = ui.label(act, 20f, "", ui.pal.mid)
    private val edge = rule(act, ui.pal.mid)
    private val moreBox = FrameLayout(act)
    /** The name of the first block that does not fit, or null when everything does. */
    private var next: String? = null
    private var nextTop = 0
    private var cut = false
    /** A row of apps that does not fit on the first page. It keeps its place, but is only seen once home is scrolled. */
    private var late: View? = null
    /** Views that were given extra room, with the height and top margin they had. */
    private val moved = ArrayList<Triple<View, Int, Int>>()

    /** False when the blocks are scrolled down, so a swipe down has to scroll them back first. */
    val atTop: Boolean get() = scroll.scrollY == 0

    /** Home was pressed on home: back to the clock. */
    fun toTop() = scroll.smoothScrollTo(0, 0)

    init {
        act.prefs.text("homeWall")?.let { background = SceneGround(ui, it, SceneGround.HOME) }
        scroll.addView(column, LayoutParams(MATCH, WRAP))
        // An app being moved may pass over the blocks around it.
        favourites.clipChildren = false
        column.clipChildren = false
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        build()
        buildMore()

        ui.pressable(find)
        find.setOnClickListener { act.open(SearchScreen(act)) }
        addView(find, LayoutParams(MATCH, WRAP))

        val all = row(44f).apply { gravity = Gravity.CENTER }
        all.addView(IconView(act, ui, 18f).apply {
            set("up", "")
            tint(ui.pal.mid, ui.pal.ground)
        })
        all.addView(ui.label(act, 22f, act.getString(R.string.all_apps), ui.pal.mid), lp(WRAP, WRAP, left = 10f))
        ui.pressable(all)
        all.setOnClickListener { act.open(AllAppsScreen(act)) }
        addView(all, LayoutParams(MATCH, WRAP))
        pet.below = listOf(moreRow, find, all, gear)
        allRow = all
        addView(pet.view, LayoutParams(0, 0)) // takes no room; it is laid out by itself, above everything

        // Setup is one tap away, small and out of the way in the corner.
        gear.visibility = if (act.prefs.showGear) VISIBLE else GONE
        gear.addView(IconView(act, ui, 15f).apply {
            set("gear", "")
            tint(ui.pal.mid, ui.pal.ground)
        }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        gear.contentDescription = act.getString(R.string.setup)
        ui.pressable(gear)
        gear.setOnClickListener { act.open(SetupScreen(act)) }
        addView(gear, LayoutParams(0, 0)) // laid out by itself, like the cat
        clipToPadding = false // the corner and the cat's places at the sides lie in the margin
        // Two quick taps on an empty part lock the phone, if that is switched on.
        var tapped = 0L
        val tap = OnClickListener {
            val now = SystemClock.uptimeMillis()
            if (now - tapped < DOUBLE_TAP) {
                tapped = 0
                LockService.lock()
            } else tapped = now
        }
        for (v in listOf(this, column, clock)) {
            v.isSoundEffectsEnabled = false
            v.setOnClickListener(tap)
        }
        // The time itself opens the clock styles; beside it is as empty as anywhere else.
        clock.setOnClickListener {
            val (from, to) = clock.drawn()
            val x = downX - paddingLeft
            val near = ui.px(12f)
            if (downX < 0 || x > from - near && x < to + near) act.open(ClockScreen(act)) else tap.onClick(clock)
            downX = -1f // a screen reader taps without a finger
        }
        tick()
    }

    // ---- building

    private fun build() {
        var i = 0
        var ruled = false
        while (i < blocks.size) {
            val b = blocks[i]
            parts += b to column.childCount
            when {
                b in HEAD -> {
                    // Clock, weather and the note line form the top of the screen, closed by one dark line.
                    when (b) {
                        "clock" -> {
                            // The phone's own bar has no date, so it goes above the clock.
                            if (act.phonesBar) column.addView(date, lp(MATCH, WRAP, top = 8f))
                            column.addView(clock, lp(MATCH, WRAP, top = if (act.phonesBar) 6f else 16f))
                        }
                        "weather" -> column.addView(weatherRow(), lp(MATCH, WRAP, top = 16f))
                        else -> {
                            val r = row(30f)
                            r.addView(infoLeft, lp(0, WRAP, 1f))
                            r.addView(infoRight, lp(WRAP, WRAP, left = 8f))
                            column.addView(r, lp(MATCH, WRAP, top = if (compactWeather) 0f else 6f))
                            infoRow = r
                        }
                    }
                    if (blocks.getOrNull(i + 1) !in HEAD) {
                        val line = rule(act, ui.pal.ink)
                        column.addView(line, lp(MATCH, ui.px(2f), top = if (b == "clock") 20f else 8f))
                        if (b == "info" && (i == 0 || blocks[i - 1] == "apps")) infoRule = line
                        ruled = true
                    }
                }
                b == "music" -> {
                    // Takes no room at all while nothing is playing.
                    buildMusic()
                    column.addView(musicBox, LayoutParams(MATCH, WRAP))
                }
                b == "alerts" -> {
                    column.addView(alerts, lp(MATCH, WRAP, top = if (ruled) 0f else 8f))
                    ruled = true
                }
                b == "tasks" -> {
                    column.addView(tasks, lp(MATCH, WRAP, top = if (ruled) 0f else 8f))
                    ruled = true
                }
                b in Logic.SMALL -> {
                    // Small blocks sit two to a row; a lone one takes the whole row.
                    var first = true
                    while (i < blocks.size && blocks[i] in Logic.SMALL) {
                        if (!first) parts += blocks[i] to column.childCount
                        val a = tile(blocks[i])
                        seats += blocks[i] to a
                        val c = blocks.getOrNull(i + 1)?.takeIf { it in Logic.SMALL }?.let { tile(it) }
                        if (c != null) seats += blocks[i + 1] to c
                        if (c == null && lone == null) lone = a.box
                        if (!first || !ruled) column.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
                        column.addView(pair(a, c), lp(MATCH, WRAP, top = if (first) 2f else 0f))
                        first = false
                        i += if (c == null) 1 else 2
                    }
                    ruled = false
                    continue
                }
                b == "month" -> {
                    val head = row(0f)
                    head.addView(monthTitle, lp(0, WRAP, 1f))
                    ui.pressable(head)
                    head.setOnClickListener { openCalendar(System.currentTimeMillis()) }
                    head.addView(monthNote)
                    column.addView(head, lp(MATCH, WRAP, top = 12f))
                    column.addView(month, lp(MATCH, WRAP, top = 6f))
                    ruled = false
                }
                b == "upcoming" -> {
                    column.addView(upcoming, lp(MATCH, WRAP, top = 8f))
                    ruled = true // it ends with its own line, so the next block does not draw another
                }
                b == "apps" -> {
                    // The apps float in whatever room is left, as in the design.
                    column.addView(Space(act), LayoutParams(MATCH, ui.px(10f), 1f))
                    column.addView(favourites, LayoutParams(MATCH, WRAP))
                    column.addView(Space(act), LayoutParams(MATCH, ui.px(10f), 1f))
                    ruled = false
                }
            }
            i++
        }
        if (seats.size > 1) for ((_, t) in seats) holdable(t)
        if (has("event")) event.valueRow.addView(cup, lp(WRAP, WRAP, left = 8f))
        if (has("screen")) screen.valueRow.addView(bars, lp(WRAP, WRAP, left = 8f))
        if (has("steps")) {
            steps.beside(pet.seat)
            steps.box.removeView(steps.sub)
            steps.box.addView(progress, lp(MATCH, WRAP, top = 9f))
        }
        showWeather()
        showFocus()
        showData(latest ?: HomeData()) // what was known a moment ago, so that nothing flashes
        showSteps()
        showTasks()
        showMusic()
        showAlerts()
    }

    // ---- more below

    /** One line above the search: the name of what is below, or while scrolled the edge the blocks slide behind. */
    private fun buildMore() {
        moreRow.addView(moreText)
        moreRow.addView(IconView(act, ui, 14f).apply {
            set("down", "")
            tint(ui.pal.mid, ui.pal.ground)
        }, lp(WRAP, WRAP, left = 8f))
        ui.pressable(moreRow)
        moreRow.setOnClickListener { scroll.smoothScrollTo(0, nextTop) }
        moreBox.addView(moreRow, FrameLayout.LayoutParams(MATCH, MATCH))
        moreBox.addView(edge, FrameLayout.LayoutParams(MATCH, ui.px(1f)))
        addView(moreBox, LayoutParams(MATCH, 0))
        scroll.setOnScrollChangeListener { _, _, _, _, _ ->
            showMore()
            showLate()
            pet.put()
        }
    }

    private fun showMore() {
        val name = next ?: return
        val text = if (name == "month") monthTitle.text.toString() else act.getString(blockName(name))
        if (moreText.text.toString() != text) moreText.text = text
        moreRow.visibility = if (atTop) VISIBLE else INVISIBLE
        edge.visibility = if (atTop && !cut) INVISIBLE else VISIBLE
    }

    /** Comes in softly as soon as home is scrolled. An app being dragged may go there, so then it shows too. */
    private fun showLate() {
        val v = late ?: return
        val on = !atTop || drag?.moving == true
        if (on == (v.visibility == VISIBLE)) return
        v.animate().cancel()
        v.visibility = if (on) VISIBLE else INVISIBLE // and so it takes no taps either
        v.alpha = if (on) 0f else 1f
        if (on) v.animate().alpha(1f).setDuration(SLIDE)
    }

    /** What scan found: the blocks (each row of apps by itself), and where they begin and end. */
    private val from = ArrayList<Pair<String, Int>>()
    private val tops = ArrayList<Int>()
    private val ends = ArrayList<Int>()

    private fun scan() {
        from.clear()
        tops.clear()
        ends.clear()
        var y = column.paddingTop
        var part = 0
        for (i in 0 until column.childCount) {
            while (part < parts.size && parts[part].second <= i) {
                from += parts[part++]
                tops += y
                ends += y
            }
            val v = column.getChildAt(i)
            if (v.visibility == GONE) continue
            val p = v.layoutParams as LayoutParams
            if (v === favourites) {
                // Each row of apps counts by itself, so the rows that fit stay on the first page.
                var rowTop = y + p.topMargin
                for (j in 0 until v.childCount) {
                    val rp = v.getChildAt(j).layoutParams as LayoutParams
                    if (j > 0) {
                        from += "apps" to i
                        tops += rowTop
                        ends += rowTop
                    }
                    rowTop += rp.topMargin + v.getChildAt(j).measuredHeight + rp.bottomMargin
                    ends[ends.size - 1] = rowTop
                }
                y += p.topMargin + v.measuredHeight + p.bottomMargin
                continue
            }
            y += p.topMargin + v.measuredHeight + p.bottomMargin
            // Empty room at the end of a block is nothing to scroll to.
            if (v !is Space && v.measuredHeight > 0 && ends.isNotEmpty()) ends[ends.size - 1] = y
        }
    }

    /** Leaves [v], a line of the notifications or of the coming events, out of this layout. */
    private fun leaveOut(v: View) {
        val p = v.layoutParams as LayoutParams
        moved += Triple(v, p.height, p.topMargin)
        p.height = 0
        p.topMargin = 0
        v.forceLayout()
        (v.parent as View).forceLayout()
    }

    /**
     * When only a little room is missing for a row of apps, the heading of the notifications gives its place:
     * they are all there to see, so it says nothing new. True if it did.
     */
    private fun noHeading(room: Int): Boolean {
        val head = alertHead ?: return false
        if (blocks.indexOf("alerts") > blocks.indexOf("apps")) return false
        if (from.indices.none { from[it].first == "apps" && ends[it] - room in 1..head.measuredHeight }) return false
        leaveOut(head)
        return true
    }

    /**
     * The first row of apps stays on the first page: when notifications above it take its place, the oldest of them
     * are left out here, as many as needed. If that is not enough, the second coming event goes too, and one line of the
     * notifications stays: the only one without its heading, or the heading with their number. True if any was left
     * out; if it would not help, all of them stay.
     */
    private fun fewerAlerts(room: Int): Boolean {
        val i = from.indexOfFirst { it.first == "apps" }
        if (i < 0 || alertRows.isEmpty() || blocks.indexOf("alerts") > blocks.indexOf("apps")) return false
        var over = ends[i] - room
        if (over <= 0) return false
        val later = if (blocks.indexOf("upcoming") < blocks.indexOf("apps")) laterRow else emptyList()
        fun tall(v: View) = v.measuredHeight + (v.layoutParams as LayoutParams).topMargin
        val single = listOfNotNull(alertHead) + later
        val can = if (alertRows.size == 1 && single.sumOf { tall(it) } >= over) single else alertRows.drop(1).reversed() + later + alertRows[0]
        if (can.sumOf { tall(it) } < over) return false
        for (v in can) {
            over -= tall(v)
            leaveOut(v)
            if (over <= 0) break
        }
        return true
    }

    /**
     * A row of apps that only just does not fit in [room], because of the line that says what is below, is not hidden for it:
     * the empty room above the apps gives a little, and then that line gets lower. Gives how much lower; what scan found is
     * changed to match.
     */
    private fun squeeze(room: Int): Int {
        val at = Logic.fold(room, tops, ends, 0).first
        if (at < 0 || from[at].first != "apps") return 0
        val under = if (layout == "list") 0 else ui.px(UNDER) // empty room below the names
        val over = ends[at] - under - room
        val space = column.getChildAt(column.indexOfChild(favourites) - 1).takeIf { it is Space } ?: return 0
        val give = ui.px(8f)
        if (over > give + ui.px(MORE - ARROW)) return 0
        val taken = over.coerceIn(0, give)
        if (taken > 0) {
            val p = space.layoutParams as LayoutParams
            moved += Triple(space, p.height, p.topMargin)
            p.height -= taken
            space.forceLayout()
        }
        for (i in at until tops.size) {
            if (i > at || at == from.indexOfFirst { it.first == "apps" }) tops[i] -= taken
            ends[i] -= taken
        }
        ends[at] -= under
        return (over - taken).coerceAtLeast(0)
    }

    /** Measures home once as it is, and again if the blocks do not fit, so that none is cut in half above the search. */
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        for ((v, h, top) in moved.asReversed()) (v.layoutParams as LayoutParams).let {
            it.height = h
            it.topMargin = top
        }
        for ((v, _, _) in moved) (v.parent as? View)?.let {
            if (it !== alerts && it !== favourites && it !== upcoming) return@let
            v.forceLayout()
            it.forceLayout()
        }
        moved.clear()
        late?.let {
            it.animate().cancel()
            it.visibility = VISIBLE
            it.alpha = 1f
        }
        late = null
        pet.late = null
        moreBox.layoutParams.height = 0
        // Always: Android remembers the scroll view's size for a room it had before, and would then leave the blocks
        // inside as they were for another room (the bar with the buttons comes and goes while apps are switched).
        again()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)

        next = null
        cut = false
        scan()
        val more = ui.px(MORE)
        if (Logic.fold(scroll.measuredHeight, tops, ends, 0).first >= 0 && (noHeading(scroll.measuredHeight - more) || fewerAlerts(scroll.measuredHeight - more))) {
            again()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            scan()
        }
        val room = scroll.measuredHeight
        if (Logic.fold(room, tops, ends, 0).first < 0) return
        val line = more - squeeze(room - more)
        val (at, push) = Logic.fold(room - line, tops, ends, (room * .2f).toInt())
        if (at < 0) { // squeezed a little, all of it fits
            again()
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        next = from[at].first
        val row = if (from[at].first == "apps") at - from.indexOfFirst { it.first == "apps" } else 0
        nextTop = if (row > 0) tops[at] else tops[at] + push
        cut = push == 0 && tops[at] < room - line
        moreBox.layoutParams.height = line
        moreText.visibility = if (line < ui.px(SLIM)) GONE else VISIBLE // the arrow alone says it too
        showMore() // with this layout and not one picture later
        if (push > 0 && row > 0) {
            // Pushed down, it would leave a hole between the rows as soon as home is scrolled.
            late = favourites.getChildAt(row)
            pet.late = late
            showLate()
        } else if (push > 0) {
            // The free room goes around the apps when they come first, otherwise above the block.
            val spaces = (0 until from[at].second).map { column.getChildAt(it) }.filter { it is Space }
            val takers = spaces.ifEmpty { listOf(column.getChildAt(from[at].second)) }
            takers.forEachIndexed { i, v ->
                val p = v.layoutParams as LayoutParams
                moved += Triple(v, p.height, p.topMargin)
                val share = push / takers.size + if (i < push % takers.size) 1 else 0
                if (v is Space && spaces.isNotEmpty()) p.height += share else p.topMargin += share
                v.forceLayout()
            }
        }
        again()
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun again() {
        moreBox.forceLayout()
        column.forceLayout()
        scroll.forceLayout()
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        allRow?.let {
            // In the corner of the screen, level with "All apps". The place to tap is bigger than the picture.
            val size = ui.px(44f)
            val right = width - (paddingRight - ui.side - ui.px(28f)).coerceAtLeast(0) - ui.px(2f)
            val top = (it.top + it.bottom - size) / 2
            val spec = MeasureSpec.makeMeasureSpec(size, MeasureSpec.EXACTLY)
            gear.measure(spec, spec)
            gear.layout(right - size, top, right, top + size)
        }
        pet.place()
        post { showMore() } // changing a text during the layout itself would be lost
    }

    /** The open tasks, at most three. Tap one to tick it off; tap the heading to add or arrange. */
    private fun showTasks() {
        if (!has("tasks")) return
        val all = Logic.parseTasks(act.prefs.text("tasks"))
        val open = all.filter { !it.done }
        tasks.removeAllViews()
        if (tasks.layoutParams.let { it is LayoutParams && it.topMargin > 0 }) tasks.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        val head = row(34f)
        head.addView(ui.label(act, 20f, act.getString(R.string.tasks), ui.pal.mid), lp(0, WRAP, 1f))
        head.addView(ui.label(act, 20f, if (open.isEmpty()) act.getString(R.string.add_task) else act.getString(R.string.tasks_left, open.size), ui.pal.mid))
        ui.pressable(head)
        head.setOnClickListener { act.open(TasksScreen(act)) }
        tasks.addView(head, LayoutParams(MATCH, WRAP))
        for (t in open.take(3)) {
            val r = row(40f)
            r.addView(CheckView(act, ui))
            r.addView(ui.label(act, 26f, t.text), lp(0, WRAP, 1f, left = 12f))
            ui.pressable(r)
            r.contentDescription = act.getString(R.string.tick_task, t.text)
            r.setOnClickListener {
                // Tick the first open task with this text; it stays in the Tasks screen until cleared.
                var hit = false
                val next = Logic.parseTasks(act.prefs.text("tasks")).map {
                    if (!hit && !it.done && it.text == t.text) {
                        hit = true
                        Logic.Task(it.text, true)
                    } else it
                }
                act.prefs.put("tasks", Logic.formatTasks(next))
                showTasks()
            }
            tasks.addView(r, LayoutParams(MATCH, WRAP))
        }
        tasks.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 4f))
    }

    private fun buildMusic() {
        val r = row(64f)
        r.addView(eq ?: tape)
        val names = LinearLayout(act).apply { orientation = VERTICAL }
        names.addView(songTitle, LayoutParams(MATCH, WRAP))
        names.addView(songArtist, lp(MATCH, WRAP, top = 4f))
        ui.pressable(names)
        names.setOnClickListener {
            val player = music.pkg?.let { act.packageManager.getLaunchIntentForPackage(it) }
            when {
                music.access && music.open() -> {}
                player != null -> act.start(player)
                Edition.FULL && !music.access -> act.open(NotifyAccessScreen(act)) // for the names of the songs
                !music.access -> act.start(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
            }
        }
        r.addView(names, lp(0, WRAP, 1f, left = 12f))
        fun button(icon: IconView, name: String, desc: Int, onTap: () -> Unit) {
            icon.set(name, "")
            val box = LinearLayout(act).apply { gravity = Gravity.CENTER }
            box.addView(icon)
            ui.pressable(box)
            box.contentDescription = act.getString(desc)
            box.setOnClickListener { onTap() }
            controls.addView(box, LayoutParams(ui.px(40f), ui.px(48f)))
        }
        button(IconView(act, ui, 24f), "prev", R.string.previous_track) { music.previous() }
        button(playIcon, "play", R.string.play_pause) { music.toggle() }
        button(IconView(act, ui, 24f), "next", R.string.next_track) { music.next() }
        r.addView(controls)
        val swipe = SwipeRow(act, r) { music.hide() }
        musicRow = swipe
        musicBox.addView(swipe, LayoutParams(MATCH, WRAP))
        musicBox.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }

    private fun appName(pkg: String?): String = act.repo.apps.firstOrNull { it.app == pkg }?.label ?: ""

    private fun showMusic() {
        val playing = music.playing
        val there = music.there
        val title = music.title
        val player = appName(music.pkg)
        // Some players say many times a second where the song is. Nothing of that is shown, so home is not laid out again for it.
        val now = listOf(there, playing, title, music.artist, player, music.access)
        if (now == heard) return
        heard = now
        showCat() // it may dance
        if (!has("music")) return
        musicBox.visibility = if (there) VISIBLE else GONE
        if (there) musicRow?.back()
        songTitle.text = title ?: act.getString(if (playing) R.string.music_playing else R.string.music_paused)
        songArtist.text = when {
            title != null && (music.artist != null || player.isNotEmpty()) -> music.artist ?: player
            Edition.FULL && !music.access -> act.getString(R.string.music_names)
            else -> act.getString(R.string.music_open)
        }
        playIcon.set(if (playing) "pause" else "play", "")
        eq?.playing = playing
        if (tape != null && turns != playing) {
            turns = playing
            if (turns && act.prefs.moves(Moves.MUSIC)) tape.play("tape", loop = true) else tape.still("tape")
        }
    }

    /** The newest notifications, at most three; the heading opens the full list. */
    private fun showAlerts() {
        if (!has("alerts")) return
        val allowed = NotifyService.allowed(act)
        val list = NotifyService.alerts.filter { !it.seen } // ones already looked at stay out of the way
        alerts.removeAllViews()
        alertRows.clear()
        alertHead = null
        // Like the music block, it takes no room when there is nothing new.
        alerts.visibility = if (allowed && list.isEmpty()) GONE else VISIBLE
        if (allowed && list.isEmpty()) return
        if (alerts.layoutParams.let { it is LayoutParams && it.topMargin > 0 }) alerts.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        val head = row(34f)
        head.addView(ui.label(act, 20f, act.getString(R.string.notifications), ui.pal.mid), lp(0, WRAP, 1f))
        val note = when {
            !allowed -> act.getString(R.string.tap_to_turn_on)
            list.isEmpty() -> act.getString(R.string.none)
            else -> list.size.toString()
        }
        head.addView(ui.label(act, 20f, note, ui.pal.mid))
        ui.pressable(head)
        head.setOnClickListener {
            if (allowed) act.open(NotificationsScreen(act)) else act.open(NotifyAccessScreen(act))
        }
        alerts.addView(head, LayoutParams(MATCH, WRAP))
        for (a in list.take(3)) {
            val r = alertRow(act, ui, a, appName(a.pkg), false)
            val whole = if (a.clearable) SwipeRow(act, r) { NotifyService.dismiss(a.key) } else r
            alertRows += whole
            alerts.addView(whole, LayoutParams(MATCH, WRAP))
        }
        alerts.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 4f))
        if (allowed && list.size == alertRows.size) alertHead = head
    }

    /** The home screen came into view or left it: music is only watched while it can be seen. */
    fun shown(on: Boolean) {
        if (on && (has("music") || act.prefs.catHome && act.prefs.moves(Moves.DANCE))) music.start() else music.stop()
        seen = on
        if (on) showSteps() else watchSteps() // when home comes back, [listen] follows after the first picture
        showMusic()
        showAlerts()
    }

    fun listen() = watchSteps()

    /** Steps are only listened to while home can be seen, and walking only if the cat can show it. */
    private fun watchSteps() {
        if (seen && (has("steps") || act.prefs.catHome)) walker.start(act.prefs.catHome && act.prefs.catShows.let { it == Cat.ALL || it == Cat.STORY }) else walker.stop()
        showSteps()
    }

    override fun onNotifications() {
        onApps()
        showAlerts()
    }

    /** The holiday (only if [name] it: no other block does) and the next alarm. With nothing to say the line goes away. */
    private fun showInfo(d: HomeData, name: Boolean) {
        if (!has("info")) return
        val h = d.holidayTitle
        val left = when {
            !d.loaded -> ""
            h == null -> SimpleDateFormat("EEEE", Locale.getDefault()).format(Date())
            name -> act.getString(R.string.holiday_when, h, whenText(d.holidayTime, true).lowercase(Locale.getDefault()))
            else -> ""
        }
        // The next alarm comes from Android itself and needs no permission.
        val alarm = (act.getSystemService(Context.ALARM_SERVICE) as? AlarmManager)?.nextAlarmClock?.triggerTime
        val right = if (alarm == null) "" else {
            val soon = alarm - System.currentTimeMillis() < 24 * 60 * 60 * 1000L
            val f = (if (soon) "" else "EEE ") + if (act.prefs.clock24) "H:mm" else "h:mm a"
            act.getString(R.string.alarm_at, SimpleDateFormat(f, Locale.getDefault()).format(Date(alarm)))
        }
        infoLeft.text = left.ifEmpty { right }
        infoRight.text = if (left.isEmpty()) "" else right
        val empty = d.loaded && left.isEmpty() && right.isEmpty()
        for (v in listOf(infoRow, infoRule)) v?.visibility = if (empty) GONE else VISIBLE
    }

    private fun tile(block: String): Tile = when (block) {
        "event" -> event
        "holiday" -> holiday
        "screen" -> screen
        "focus" -> focus
        else -> steps
    }

    /** One small block: a title, a main value, and a line (or a small chart) under it. */
    private inner class Tile(title: Int) {
        val box = LinearLayout(act).apply {
            orientation = VERTICAL
            minimumHeight = ui.px(98f)
        }
        val valueRow = row(0f)
        val value = ui.label(act, 28f, bold = true)
        val sub = ui.label(act, 20f)

        init {
            box.addView(ui.label(act, 20f, act.getString(title), ui.pal.mid), LayoutParams(MATCH, WRAP))
            valueRow.addView(value, lp(0, WRAP, 1f))
            box.addView(valueRow, lp(MATCH, WRAP, top = 5f))
            box.addView(sub, lp(MATCH, WRAP, top = 5f))
            // A date may need a second line in the wider fonts.
            sub.isSingleLine = false
            sub.maxLines = 2
            ui.pressable(box)
            // Alone in a row there is more room than beside another block.
            value.addOnLayoutChangeListener { _, l, _, r, _, wasL, _, wasR, _ -> if (r - l != wasR - wasL) value.post { if (value.width > 0) fit() } }
        }

        /** Puts [picture] at the right of the title and the value together, so the block does not get taller. */
        fun beside(picture: View) {
            val title = box.getChildAt(0)
            box.removeView(title)
            box.removeView(valueRow)
            val words = LinearLayout(act).apply { orientation = VERTICAL }
            words.addView(title, LayoutParams(MATCH, WRAP))
            words.addView(valueRow, lp(MATCH, WRAP, top = 5f))
            val line = LinearLayout(act).apply { gravity = Gravity.BOTTOM }
            line.addView(words, lp(0, WRAP, 1f).apply { gravity = Gravity.TOP }) // level with the title next door
            line.addView(picture, lp(WRAP, WRAP, left = 6f))
            box.addView(line, 0, lp(MATCH, WRAP))
        }

        /** The value alone, and small softer letters after it ([extra]) that only show when there is room. */
        private var main = ""
        var extra = ""

        fun show(v: String, s: String, onTap: (() -> Unit)?) {
            main = v
            if (extra.isEmpty()) value.text = v
            sub.text = s
            fit()
            removeCallbacks(catMoves)
            post(catMoves)
            box.setOnClickListener(if (onTap == null) null else View.OnClickListener { onTap() })
            box.isClickable = onTap != null
        }

        /** A long name, such as a holiday's, gets smaller letters before it is cut off. */
        private fun fit() {
            if (value.width == 0) {
                value.post { if (value.width > 0) fit() }
                return
            }
            val paint = TextPaint(value.paint)
            var size = 28f
            while (size > 20f) {
                paint.textSize = value.textSize * size / shownSize
                if (paint.measureText(main) <= value.width) break
                size -= 1f
            }
            if (extra.isNotEmpty()) {
                paint.textSize = value.textSize * size / shownSize
                val number = paint.measureText(main)
                paint.textSize *= SMALL
                paint.typeface = ui.regular
                val fits = number + paint.measureText(" $extra") + 1 <= value.width
                val text = SpannableString(if (fits) "$main $extra" else main)
                if (fits) {
                    text.setSpan(RelativeSizeSpan(SMALL), main.length, text.length, 0)
                    text.setSpan(ForegroundColorSpan(ui.pal.mid), main.length, text.length, 0)
                    text.setSpan(StyleSpan(Typeface.NORMAL), main.length, text.length, 0)
                }
                if (value.text.toString() != text.toString()) value.text = text
            }
            if (size == shownSize) return
            value.setTextSize(TypedValue.COMPLEX_UNIT_PX, value.textSize * size / shownSize)
            shownSize = size
        }

        private var shownSize = 28f

        fun off(onTap: () -> Unit) = show(act.getString(R.string.off), act.getString(R.string.tap_to_turn_on), onTap)
    }

    private fun pair(a: Tile, b: Tile?): LinearLayout {
        val r = LinearLayout(act)
        r.gravity = Gravity.TOP // titles side by side stay on one line
        a.box.setPadding(0, ui.px(10f), ui.px(14f), ui.px(10f))
        r.addView(a.box, LayoutParams(0, WRAP, 1f))
        if (b != null) {
            b.box.setPadding(ui.px(14f), ui.px(10f), 0, ui.px(10f))
            // A fixed height: a plain view told to "match" would stretch the whole row down the screen.
            r.addView(rule(act, ui.pal.line), LayoutParams(ui.px(1f), ui.px(98f)))
            r.addView(b.box, LayoutParams(0, WRAP, 1f))
        }
        return r
    }


    /**
     * Makes today's and tomorrow's weather fit beside each other. What gives way, in this order: the size of the
     * letters, a little; the end of [notes], each shorter than the one before; and only then the word for
     * tomorrow's weather, which leaves [short].
     */
    private fun fitWeather(short: String, notes: List<String>) {
        val box = weatherBox ?: return
        if (box.width == 0) {
            box.post { if (box.width > 0) fitWeather(short, notes) }
            return
        }
        // Letters snap to whole pixels and do not shrink evenly, so every size is measured.
        fun wide(t: TextView) = Math.ceil(t.paint.measureText(t.text.toString()).toDouble()).toInt() + 1
        fun size(t: TextView, px: Float) = t.setTextSize(TypedValue.COMPLEX_UNIT_PX, px)
        fun shrink(t: TextView, from: Float, least: Float, fits: () -> Boolean): Boolean {
            var part = 1f
            while (true) {
                size(t, from * part)
                if (fits()) return true
                part -= .04f
                if (part < least) return false
            }
        }
        size(skyText, skySize)
        val inside = box.width - box.paddingLeft - box.paddingRight - skyIcon.measuredWidth
        if (compactWeather) {
            val room = inside - ui.px(18f)
            val fits = { wide(skyText) + wide(nextText) <= room }
            if (shrink(nextText, nextSize, .84f, fits) || shrink(skyText, skySize, .84f, fits)) return
            nextText.text = short
            size(nextText, nextSize)
            shrink(skyText, skySize, .6f, fits)
            return
        }
        val room = inside - ui.px(12f)
        shrink(skyText, skySize, .6f) { wide(skyText) + ui.px(10f) + wide(tomorrowLabel) <= room }
        val fits = { wide(skySub) + ui.px(10f) + maxOf(nextIcon.measuredWidth, ui.px(24f)) + ui.px(8f) + wide(nextText) <= room }
        for (note in notes) {
            skySub.text = note
            if (shrink(nextText, nextSize, if (note == notes.last()) .75f else .82f, fits)) return
        }
        nextText.text = short
        size(nextText, nextSize)
    }

    private fun weatherRow(): View {
        val wx = row(if (compactWeather) 40f else 56f)
        weatherBox = wx
        wx.addView(skyIcon)
        if (compactWeather) {
            wx.addView(skyText, lp(0, WRAP, 1f, left = 8f))
            wx.addView(nextText, lp(WRAP, WRAP, left = 8f))
        } else {
            // Two lines: the sky now and "Tomorrow", then how it feels and what tomorrow brings.
            val both = LinearLayout(act).apply { orientation = VERTICAL }
            val top = row(0f)
            top.addView(skyText, lp(0, WRAP, 1f))
            top.addView(tomorrowLabel, lp(WRAP, WRAP, left = 10f))
            both.addView(top, LayoutParams(MATCH, WRAP))
            nextBox.addView(nextIcon)
            nextBox.addView(nextText, lp(WRAP, WRAP, left = 8f))
            val under = row(0f)
            under.addView(skySub, lp(0, WRAP, 1f))
            under.addView(nextBox, lp(WRAP, WRAP, left = 10f))
            both.addView(under, lp(MATCH, WRAP, top = 2f)) // no taller than before: apps under it need the room
            wx.addView(both, lp(0, WRAP, 1f, left = 12f))
        }
        ui.pressable(wx)
        wx.setOnClickListener { openWeather() }
        return wx
    }

    /** The phone's own weather app. Without one, or before a place is chosen, the page for the place. */
    private fun openWeather() {
        if (Weather.hasPlace(act.prefs)) {
            val own = Intent(Intent.ACTION_MAIN).addCategory("android.intent.category.APP_WEATHER")
            if (act.startFirst(Logic.weatherApps(act.repo.apps.mapNotNull { it.app }).map { app(it) } + own)) return
        }
        act.open(PlaceScreen(act))
    }

    // ---- showing

    private fun skyName(code: Int, day: Boolean): String = act.getString(
        when (Logic.sky(code)) {
            "clear" -> if (day) R.string.sky_sunny else R.string.sky_clear
            "partly" -> R.string.sky_partly
            "fog" -> R.string.sky_fog
            "drizzle" -> R.string.sky_drizzle
            "rain" -> R.string.sky_rain
            "heavy" -> R.string.sky_heavy
            "sleet" -> R.string.sky_sleet
            "hail" -> R.string.sky_hail
            "showers" -> R.string.sky_showers
            "snow" -> R.string.sky_snow
            "storm" -> R.string.sky_storm
            else -> R.string.sky_cloudy
        },
    )

    private fun showWeather() {
        if (!has("weather")) return
        val w = Weather.cached(act.prefs)
        val place = act.prefs.text("placeName")
        if (!Weather.hasPlace(act.prefs) || place == null || w == null) {
            val waiting = place != null
            move(Moves.WEATHER, skyIcon, if (waiting) "cloud" else "sun")
            skyText.text = if (waiting) place else act.getString(R.string.set_place)
            skySub.text = act.getString(if (waiting) R.string.waiting_weather else R.string.tap_to_choose)
            skySub.contentDescription = null
            nextBox.visibility = GONE
            tomorrowLabel.visibility = GONE
            if (compactWeather) nextText.text = ""
            return
        }
        val icon = Logic.skyIcon(Logic.sky(w.code), w.day, w.temp)
        move(Moves.WEATHER, skyIcon, icon)
        skyIcon.contentDescription = skyName(w.code, w.day)
        skyText.text = act.getString(R.string.temp_sky, w.temp, skyName(w.code, w.day))
        if (compactWeather) {
            nextText.text = act.getString(R.string.tomorrow_sky, w.tomorrowTemp, skyName(w.tomorrowCode, true))
            fitWeather(act.getString(R.string.tomorrow_temp, w.tomorrowTemp), emptyList())
            return
        }
        val nextIconName = Logic.skyIcon(Logic.sky(w.tomorrowCode), true, w.tomorrowTemp)
        move(Moves.WEATHER, nextIcon, nextIconName)
        nextText.text = act.getString(R.string.temp_sky, w.tomorrowTemp, skyName(w.tomorrowCode, true))
        nextIcon.contentDescription = skyName(w.tomorrowCode, true)
        nextBox.visibility = VISIBLE
        tomorrowLabel.visibility = VISIBLE
        val notes = if (w.high == null || w.low == null) {
            listOf(act.getString(R.string.feels, place, w.feels), act.getString(R.string.feels_only, w.feels))
        } else {
            listOf(
                act.getString(R.string.place_range_feels, place, w.high, w.low, w.feels),
                act.getString(R.string.range_feels, w.high, w.low, w.feels),
                act.getString(R.string.range, w.high, w.low),
            )
        }
        skySub.text = notes[0]
        skySub.contentDescription = if (w.high == null || w.low == null) null else act.getString(R.string.range_spoken, place, w.high, w.low, w.feels)
        fitWeather(act.getString(R.string.temp_only, w.tomorrowTemp), notes)
    }

    /** "Today", "Tomorrow" or "Sat 26", with the time for events that have one. */
    /** "Today", "Tomorrow" or the date; with [full] the date is there for today and tomorrow too. */
    private fun whenText(time: Long, allDay: Boolean, full: Boolean = false): String {
        val days = Math.round((Blocks.startOfDay(time) - Blocks.startOfDay()) / 86_400_000.0).toInt()
        // Hard spaces keep the date in one piece when a wide font needs a second line.
        val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(time)).replace(' ', '\u00A0')
        val near = when (days) {
            0 -> act.getString(R.string.today)
            1 -> act.getString(R.string.tomorrow)
            else -> null
        }
        val day = if (near == null) date else if (full) "$near, $date" else near
        if (allDay) return day
        return day + ", " + SimpleDateFormat(if (act.prefs.clock24) "H:mm" else "h:mm a", Locale.getDefault()).format(Date(time)).replace(' ', '\u00A0')
    }

    private fun openCalendar(time: Long) {
        val uri = CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
        ContentUris.appendId(uri, time)
        act.start(Intent(Intent.ACTION_VIEW, uri.build()))
    }

    /** The phone's own page for a new event; Pixo never writes in the calendar itself. */
    private fun addEvent() = act.start(Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI))

    /** Opens an app at its own start screen. Android does not find that from the package name alone, so it comes from the app list. */
    private fun app(pkg: String): Intent {
        val start = act.repo.apps.firstOrNull { it.app == pkg && it.user == android.os.Process.myUserHandle() }?.component
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg).setComponent(start)
    }

    /** The phone's own screen-time page (Digital Wellbeing, or the maker's version of it). */
    private fun openScreenTime() {
        act.startFirst(
            listOf(
                Intent().setComponent(ComponentName("com.google.android.apps.wellbeing", "com.google.android.apps.wellbeing.settings.TopLevelSettingsActivity")),
                app("com.google.android.apps.wellbeing"),
                app("com.samsung.android.forest"),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS),
            ),
        )
    }

    /** Steps are counted by the phone's own sensor, so there is no single app behind them: open a health app if there is one. */
    private fun openSteps() {
        if (Health.possible && !Health.allowed(act) && act.prefs.number("healthAsked") == 0L) return act.askHealth()
        act.startFirst(
            listOf(
                app("com.google.android.apps.fitness"),
                app("com.sec.android.app.shealth"),
                app("com.fitbit.FitbitMobile"),
                app("com.google.android.apps.healthdata"),
                Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"),
            ),
        )
    }

    /** The day a shown holiday starts, or 0. */
    private var holidayDay = 0L

    /** When the holiday block already says "Today" with the date, the date above the clock would only repeat it. */
    private fun showDate() {
        if (!act.phonesBar) return
        val repeats = has("holiday") && holidayDay == Blocks.startOfDay()
        date.visibility = if (repeats) GONE else VISIBLE
        (clock.layoutParams as? LayoutParams)?.let {
            it.topMargin = ui.px(if (repeats) 16f else 6f)
            clock.layoutParams = it
        }
    }

    private fun showData(d: HomeData) {
        if (d.loaded) latest = d
        holidayDay = if (d.calendarAllowed && d.holidayTitle != null) Blocks.startOfDay(d.holidayTime) else 0L
        showDate()
        val askCalendar = { act.ask(Manifest.permission.READ_CALENDAR) }
        if (!d.calendarAllowed) {
            cup.visibility = GONE
            event.off(askCalendar)
            holiday.off(askCalendar)
        } else {
            val title = d.eventTitle
            cup.visibility = if (title == null) VISIBLE else GONE
            if (title == null) event.show(act.getString(R.string.all_clear), act.getString(R.string.add_event)) { addEvent() }
            else event.show(title, whenText(d.eventTime, d.eventAllDay)) { openCalendar(d.eventTime) }
            val h = d.holidayTitle
            if (h == null) holiday.show(act.getString(R.string.none_found), act.getString(R.string.add_holiday_calendar), null)
            else holiday.show(h, whenText(d.holidayTime, true, full = true)) { openCalendar(d.holidayTime) }
        }
        if (!d.usageAllowed) {
            bars.visibility = GONE
            screen.off { act.start(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
        } else {
            bars.visibility = VISIBLE
            bars.values = d.screenDays
            val past = d.screenDays.take(6).filter { it > 0 }
            val avg = if (past.isEmpty()) 0 else past.sum() / past.size
            val today = d.screenDays[6]
            val note = when {
                avg == 0 -> act.getString(R.string.average, Logic.duration(avg))
                today * 10 < avg * 9 -> act.getString(R.string.less_than_usual)
                today * 10 > avg * 11 -> act.getString(R.string.more_than_usual)
                else -> act.getString(R.string.about_usual)
            }
            screen.show(Logic.duration(today), note) { openScreenTime() }
        }

        fun key(title: String?, time: Long) = title?.let { Logic.eventKey(it, Blocks.startOfDay(time)) }
        val holidayKey = key(d.holidayTitle, d.holidayTime)
        val (list, name) = Logic.showOnce(
            d.upcoming,
            { Logic.eventKey(it.title, Blocks.startOfDay(it.time)) },
            if (has("event")) key(d.eventTitle, d.eventTime) else null,
            if (has("holiday")) holidayKey else null,
            holidayKey,
            has("upcoming"),
        )
        showInfo(d, name)
        if (has("month")) {
            month.holidays = d.holidayDays
            monthNote.text = if (d.holidayDays.isEmpty()) "" else resources.getQuantityString(R.plurals.holidays_count, d.holidayDays.size, d.holidayDays.size)
        }
        if (has("upcoming")) {
            upcoming.removeAllViews()
            laterRow = emptyList()
            upcoming.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            fun line(left: String, right: String, onTap: (() -> Unit)?) {
                val r = row(46f)
                r.addView(ui.label(act, 28f, left), lp(0, WRAP, 1f))
                r.addView(ui.label(act, 20f, right, ui.pal.mid), lp(WRAP, WRAP, left = 10f))
                if (onTap != null) {
                    ui.pressable(r)
                    r.setOnClickListener { onTap() }
                }
                upcoming.addView(r, LayoutParams(MATCH, WRAP))
                upcoming.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            }
            when {
                !d.calendarAllowed -> line(act.getString(R.string.calendar_off), "", askCalendar)
                d.upcoming.isEmpty() -> line(act.getString(R.string.nothing_soon), act.getString(R.string.next_30_days), null)
                list.isEmpty() -> line(act.getString(R.string.nothing_else), act.getString(R.string.next_30_days), null)
                else -> for (u in list) line(u.title, whenText(u.time, u.allDay)) { openCalendar(u.time) }
            }
            // The second one with its line.
            if (upcoming.childCount == 5) laterRow = listOf(upcoming.getChildAt(3), upcoming.getChildAt(4))
        }
    }

    private fun showFocus() {
        val n = act.prefs.focusApps.size
        val on = act.prefs.focusOn
        focus.show(
            act.getString(if (on) R.string.on else R.string.off),
            if (n == 0) act.getString(R.string.focus_choose) else resources.getQuantityString(if (on) R.plurals.focus_paused else R.plurals.focus_picked, n, n),
        ) { if (n == 0) act.open(FocusScreen(act)) else act.setFocus(!on) }
    }

    /** Focus was switched on or off, or its apps changed. */
    fun onFocus() {
        showFocus()
        onApps()
    }

    private fun showSteps() {
        showCat()
        if (!has("steps")) return
        steps.extra = ""
        val open = { openSteps() }
        when {
            !Steps.available(act) -> {
                steps.show(act.getString(R.string.no_sensor), "", null)
                progress.tenths = 0
            }
            !Blocks.stepsAllowed(act) -> {
                steps.show(act.getString(R.string.off), "") { act.ask(Manifest.permission.ACTIVITY_RECOGNITION) }
                progress.tenths = 0
            }
            else -> {
                val n = walker.count ?: 0
                steps.extra = distance(n)
                steps.show(NumberFormat.getIntegerInstance().format(n), "", open)
                progress.tenths = (n * 10 / STEP_GOAL).coerceIn(0, 10)
            }
        }
    }

    /** "3.4 km", "11 km", or nothing before the first steps or when it is switched off. */
    private fun distance(n: Int): String {
        if (!act.prefs.showKm) return ""
        val miles = Logic.usesMiles(countryOf(act))
        val tenths = Logic.distance(n, miles)
        if (tenths == 0) return ""
        val number = NumberFormat.getInstance().apply {
            maximumFractionDigits = if (tenths < 100) 1 else 0
            minimumFractionDigits = maximumFractionDigits
            roundingMode = java.math.RoundingMode.DOWN
        }.format(tenths / 10.0)
        return act.getString(if (miles) R.string.miles else R.string.km, number)
    }

    private fun showCat() {
        val counts = Steps.available(act) && Blocks.stepsAllowed(act)
        pet.show(walker.count, !counts || walker.ready, walker.walking, STEP_GOAL, music.playing)
    }

    /** A longer text can grow under the cat without a new layout. */
    private val catMoves = Runnable { pet.place() }

    /**
     * Brings the blocks up to date. Called when the home screen comes into view,
     * so nothing is read while the phone is in a pocket. Only blocks that are
     * switched on are read. [force] skips the one-minute pause between reads.
     */
    fun refresh(force: Boolean) {
        if (has("weather")) {
            showWeather()
            Weather.follow(act, act.prefs, false) {
                showWeather()
                Weather.refresh(act.prefs) { showWeather() }
            }
            Weather.refresh(act.prefs) { showWeather() }
        }
        showTasks() // a task may have been shared in from another app
        val now = System.currentTimeMillis()
        if (!force && now - loadedAt < 60_000) return
        loadedAt = now
        val calendar = has("event") || has("holiday") || has("month") || has("upcoming") || has("info")
        if (calendar || has("screen")) Blocks.load(act, calendar, has("screen")) { showData(it) }
        if (force && seen) watchSteps() // a permission may have been given
    }

    /** Called once a minute while the home screen is visible. */
    fun tick() {
        val now = Calendar.getInstance()
        clock.set(now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), act.prefs.clock24, spokenFormat.format(Date(now.timeInMillis)))
        walker.refresh()
        showCat()
        pet.place()
        val day = now.get(Calendar.DAY_OF_YEAR)
        if (day != shownDay) {
            shownDay = day
            date.text = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(Date(now.timeInMillis))
            showDate()
            if (has("month")) {
                month.refresh()
                monthTitle.text = SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(Date(now.timeInMillis))
            }
        }
    }

    /** What the icons on home show now: they are only built again when some of this changes. */
    private var shownApps: List<Any?>? = null

    override fun onApps() {
        if (!has("apps") || drag?.moving == true) return // the drag ends with a fresh list
        val keys = act.prefs.favourites ?: return favourites.removeAllViews()
        val entries = keys.mapNotNull { act.repo.byKey(it) }
        act.repo.prepare(entries)
        val now = listOf<Any?>(act.repo.loaded) + entries.flatMap { listOf(it.key, it.label, it.icon, act.repo.style(it), act.repo.pixels(it), it.app?.let { p -> NotifyService.counts[p] }, act.fade(it)) }
        if (now == shownApps) return
        shownApps = now
        favourites.removeAllViews()
        cells.clear()
        val list = layout == "list"
        val apps = keys.mapNotNull { act.repo.byKey(it) }.take(MAX_FAVOURITES)
        if (apps.isEmpty()) {
            if (act.repo.loaded) favourites.addView(ui.label(act, 22f, act.getString(R.string.home_empty), ui.pal.mid).apply { maxLines = 3 })
            return
        }
        if (!list) grid(apps) else for (e in apps) {
            val r = row(56f)
            r.addView(IconView(act, ui, 36f * ui.iconScale).apply { show(act.repo, e) })
            r.addView(ui.label(act, 36f, e.label), lp(0, WRAP, 1f, left = 16f))
            badge(e, 22f)?.let { r.addView(it, LayoutParams(ui.px(36f), ui.px(36f))) }
            bind(r, e)
            favourites.addView(r, LayoutParams(MATCH, WRAP))
        }
    }

    // ---- moving an app: hold it, then drag

    // ---- moving the big blocks

    /** A block, or all small blocks (or apps) that belong together, from [first] to [last]; places inside the column. */
    private class Part(val first: String, val last: String, val top: Int, val bottom: Int, val views: List<View>)

    /** What can be seen on home from top to bottom; a block without anything to show now is left out. */
    private fun units(): List<Part> {
        val out = ArrayList<Part>()
        var k = 0
        while (k < parts.size) {
            val (first, start) = parts[k++]
            if (first in Logic.SMALL) while (k < parts.size && parts[k].first in Logic.SMALL) k++
            val end = if (k < parts.size) parts[k].second else column.childCount
            val seen = (start until end).map { column.getChildAt(it) }.filter { it.visibility == VISIBLE && it !is Space && it.height > 0 }
            val views = seen.filter { it.javaClass != View::class.java } // without the lines
            if (views.isEmpty()) continue
            var last = blocks.indexOf(first)
            if (first in Logic.SMALL) while (blocks.getOrNull(last + 1) in Logic.SMALL) last++
            out += Part(first, blocks[last], views.minOf { it.top }, seen.maxOf { it.bottom }, views)
        }
        return out
    }

    private var carry: Carry? = null
    private var holdX = 0f
    private var holdY = 0f
    private val hold = Runnable {
        if (carry != null || lifted != null || drag != null) return@Runnable
        scroll.getLocationOnScreen(spot)
        val y = (holdY - spot[1]).toInt() + scroll.scrollY
        val all = units()
        val i = all.indexOfFirst { y >= it.top && y < it.bottom }
        val p = all.getOrNull(i) ?: return@Runnable
        if (p.first == "apps" || p.first in Logic.SMALL) return@Runnable // these have their own way
        carry = Carry(all, i, holdY)
    }
    private val spot = IntArray(2)
    private val slop = ViewConfiguration.get(act).scaledTouchSlop

    /** Waits for a finger that rests on a big block, and then gives everything it does to that block. */
    private fun held(ev: MotionEvent): Boolean {
        carry?.let {
            it.event(ev)
            return true
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                holdX = ev.rawX
                holdY = ev.rawY
                removeCallbacks(hold)
                val cat = pet.view
                val onCat = cat.visibility == VISIBLE && ev.x >= cat.left && ev.x < cat.right && ev.y >= cat.top && ev.y < cat.bottom
                if (ev.y >= scroll.top && ev.y < scroll.bottom && !onCat) postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(ev.rawX - holdX) > slop || abs(ev.rawY - holdY) > slop) removeCallbacks(hold)
            else -> removeCallbacks(hold)
        }
        return false
    }

    override fun requestDisallowInterceptTouchEvent(disallowIntercept: Boolean) {
        if (disallowIntercept) removeCallbacks(hold) // something else follows the finger now
        super.requestDisallowInterceptTouchEvent(disallowIntercept)
    }

    /** A big block that was held. A picture of it follows the finger, and a thick line shows where it would go. */
    private inner class Carry(private val all: List<Part>, private val from: Int, private val startY: Float) {
        private val part = all[from]
        private val room = ui.px(12f)
        private val pad = ui.px(4f)
        private val tall = part.views.maxOf { it.bottom } - part.top
        private val picture: BitmapDrawable
        private val line = ColorDrawable(ui.pal.ink)
        /** Where it would go: 0 is above everything, 1 under the first block, and so on. */
        private var to = from
        private var moving = false
        private var rawY = startY
        private val startTop = scroll.top + part.top - scroll.scrollY - pad
        private val edge = EdgeScroll(scroll, ui.px(56f), { way ->
            if (way < 0) scroll.scrollY > 0 else scroll.scrollY + scroll.height < column.height
        }) { follow() }

        init {
            act.keepTouch()
            for (v in part.views) v.isPressed = false
            val b = Bitmap.createBitmap(column.width + 2 * room, tall + 2 * pad, Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            c.drawColor(ui.pal.ground)
            for (v in part.views) {
                c.save()
                c.translate((room + v.left).toFloat(), (pad + v.top - part.top).toFloat())
                v.draw(c)
                c.restore()
            }
            val frame = Paint().apply {
                style = Paint.Style.STROKE
                strokeWidth = ui.px(2f).toFloat()
                color = ui.pal.ink
            }
            val half = frame.strokeWidth / 2
            c.drawRect(half, half, b.width - half, b.height - half, frame)
            picture = BitmapDrawable(resources, b)
            for (v in part.views) v.alpha = .25f
            overlay.add(picture)
            overlay.add(line) // above the picture, which lies under the finger just like it
            performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            follow()
        }

        fun event(ev: MotionEvent) {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    rawY = ev.rawY
                    if (abs(rawY - startY) > slop || abs(ev.rawX - holdX) > slop) moving = true
                    if (!moving) return
                    follow()
                    edge.finger(rawY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> end(ev.actionMasked == MotionEvent.ACTION_UP)
            }
        }

        /** The middle of the free place before block [i], in the column. */
        private fun gap(i: Int): Int = when (i) {
            0 -> all[0].top - ui.px(4f)
            all.size -> all.last().bottom + ui.px(4f)
            else -> (all[i - 1].bottom + all[i].top) / 2
        }

        private fun follow() {
            getLocationOnScreen(spot)
            // It rises above the finger in the first few steps, so that the line can be seen under it.
            val rise = (startTop + picture.bitmap.height - (startY - spot[1]) + ui.px(10f)) * (abs(rawY - startY) / ui.px(40f)).coerceAtMost(1f)
            val top = (startTop + rawY - startY - rise).toInt()
            picture.setBounds(paddingLeft - room, top, paddingLeft + column.width + room, top + picture.bitmap.height)
            scroll.getLocationOnScreen(spot)
            val y = (rawY - spot[1]).toInt() + scroll.scrollY
            to = if (!moving || y >= part.top && y < part.bottom) from else (0..all.size).minByOrNull { abs(gap(it) - y) } ?: from
            if (stays) line.setBounds(0, 0, 0, 0) else {
                val at = (gap(to) - scroll.scrollY).coerceIn(0, scroll.height) + scroll.top
                line.setBounds(paddingLeft - room, at - ui.px(2f), paddingLeft + column.width + room, at + ui.px(2f))
            }
            invalidate()
        }

        private val stays: Boolean get() = to == from || to == from + 1

        private fun end(done: Boolean) {
            edge.stop()
            overlay.remove(line)
            overlay.remove(picture)
            for (v in part.views) v.alpha = 1f
            carry = null
            if (!done) return
            if (!moving) {
                // Held and let go: as it always was.
                if (part.first == "clock") act.open(SetupScreen(act)) else if (part.first == "weather") act.open(PlaceScreen(act))
                return
            }
            if (stays) return
            val list = Logic.parseBlocks(act.prefs.text("blocks"), layout)
            act.prefs.put("blocks", Logic.formatBlocks(Logic.moveBlock(list, part.first, all.getOrNull(to)?.first, all.last().last)))
            val y = scroll.scrollY
            post { act.rebuildHome(y) } // not while this touch is still being handled
        }
    }

    /** Goes back to where home was scrolled to before it was built again. */
    fun scrollTo(y: Int) {
        if (y > 0) scroll.post { scroll.scrollTo(0, y) }
    }

    // ---- moving the small blocks

    private var lifted: Lift? = null
    private var touching = false

    /** Hold a small block and drag it onto another one: they trade places. */
    @SuppressLint("ClickableViewAccessibility")
    private fun holdable(t: Tile) {
        t.box.setOnLongClickListener {
            // A screen reader holds without a finger; there the order is changed in Edit home.
            if (!touching || lifted != null) return@setOnLongClickListener false
            lifted = Lift(seats.indexOfFirst { it.second === t }, touchX, touchY)
            t.box.parent.requestDisallowInterceptTouchEvent(true)
            act.keepTouch()
            true
        }
        t.box.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    touching = true
                    touchX = ev.rawX
                    touchY = ev.rawY
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> touching = false
            }
            lifted?.event(ev) ?: false
        }
    }

    private inner class Lift(private val from: Int, private val startX: Float, private val startY: Float) {
        private val box = seats[from].second.box
        private val look = box.background
        private val pads = intArrayOf(box.paddingLeft, box.paddingTop, box.paddingRight, box.paddingBottom)
        /** The empty half of a block that is alone in its row; it is not dragged along. */
        private val spare = if (box === lone) box.width / 2 else 0
        private val places = seats.map { (_, t) -> Rect(0, 0, t.box.width, t.box.height).also { column.offsetDescendantRectToMyCoords(t.box, it) } }
        private var to = from
        private var over = false
        private var rawX = startX
        private var rawY = startY
        private val startScroll = scroll.scrollY
        private val at = IntArray(2)
        private val edge = EdgeScroll(scroll, ui.px(56f), { way ->
            // Only as far as there are small blocks.
            if (way < 0) places.first().top < scroll.scrollY else places.last().bottom > scroll.scrollY + scroll.height
        }) { follow() }

        init {
            box.isPressed = false
            // The frame keeps the same distance from the letters on both sides, so it stands out of the block on one.
            val room = ui.px(14f)
            box.background = InsetDrawable(GradientDrawable().apply {
                setColor(ui.pal.ground)
                setStroke(ui.px(2f), ui.pal.ink)
            }, pads[0] - room, 0, pads[2] - room + spare, 0)
            box.setPadding(pads[0], pads[1], pads[2], pads[3]) // a background brings its own
            free(true)
            rise(box, 1f)
            box.pivotX = (box.width - spare) / 2f
            box.animate().scaleX(1.05f).scaleY(1.05f).setDuration(100)
        }

        /** Lets the frame stand out at the sides, but not at the top or bottom, where scrolled blocks must stay hidden. */
        private fun free(on: Boolean) {
            clipChildren = !on
            scroll.clipChildren = !on
            (box.parent as ViewGroup).clipChildren = !on
            val side = ui.px(24f)
            scroll.clipBounds = if (on) Rect(-side, 0, scroll.width + side, scroll.height) else null
        }

        /** Above the other small blocks, also those in the next row. */
        private fun rise(v: View, z: Float) {
            v.z = z
            (v.parent as View).z = z
        }

        fun event(ev: MotionEvent): Boolean {
            if (over) return true
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    rawX = ev.rawX
                    rawY = ev.rawY
                    follow()
                    edge.finger(rawY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    edge.stop()
                    over = true
                    if (ev.actionMasked == MotionEvent.ACTION_CANCEL) aim(from)
                    val (dx, dy) = way(from, to)
                    slide(from, dx, dy)
                    box.animate().scaleX(1f).scaleY(1f)
                    box.postDelayed({ land() }, SLIDE)
                }
            }
            return true
        }

        /** How far block [i] goes to sit where block [j] sits now, letters under letters. */
        private fun way(i: Int, j: Int): Pair<Float, Float> = Pair(
            (places[j].left + seats[j].second.box.paddingLeft - places[i].left - seats[i].second.box.paddingLeft).toFloat(),
            (places[j].top - places[i].top).toFloat(),
        )

        private fun slide(i: Int, dx: Float, dy: Float) {
            seats[i].second.box.animate().translationX(dx).translationY(dy).setDuration(SLIDE)
            if (seats[i].first == "steps") pet.carry(dx, dy, SLIDE)
        }

        private fun follow() {
            val p = places[from]
            // Inside the blocks' own width, whose sides would cut it off.
            val dx = (rawX - startX).coerceIn(-p.left.toFloat(), (column.width - p.right + spare).coerceAtLeast(0).toFloat())
            val dy = rawY - startY + scroll.scrollY - startScroll
            box.translationX = dx
            box.translationY = dy
            if (seats[from].first == "steps") pet.carry(dx, dy)
            // It goes where the finger is. Far from all of them, it goes back.
            column.getLocationOnScreen(at)
            val x = (rawX - at[0]).toInt()
            val y = (rawY - at[1]).toInt()
            aim(places.indices.firstOrNull { places[it].contains(x.coerceIn(0, column.width - 1), y) } ?: from)
        }

        private fun aim(i: Int) {
            if (i == to) return
            if (to != from) slide(to, 0f, 0f)
            to = i
            if (to != from) way(to, from).let { (dx, dy) -> slide(to, dx, dy) }
        }

        private fun land() {
            lifted = null
            for (i in setOf(from, to)) seats[i].second.box.let {
                it.animate().cancel()
                it.translationX = 0f
                it.translationY = 0f
                it.scaleX = 1f
                it.scaleY = 1f
            }
            rise(box, 0f)
            free(false)
            box.background = look
            box.setPadding(pads[0], pads[1], pads[2], pads[3])
            pet.carry(0f, 0f)
            if (to != from) trade(from, to)
        }
    }

    /** Small blocks [i] and [j] trade places, now and for good. */
    private fun trade(i: Int, j: Int) {
        val (a, one) = seats[i]
        val (b, two) = seats[j]
        act.prefs.put("blocks", Logic.formatBlocks(Logic.swapBlocks(Logic.parseBlocks(act.prefs.text("blocks"), layout), a, b)))
        pet.swapped(a, b)
        blocks.replaceAll { if (it == a) b else if (it == b) a else it }
        parts.replaceAll { (n, at) -> (if (n == a) b else if (n == b) a else n) to at }
        lone = if (lone === one.box) two.box else if (lone === two.box) one.box else lone
        // Each takes the other's seat, with the room at its sides that belongs to that seat.
        fun out(v: View): Pair<View, IntArray> {
            val row = v.parent as LinearLayout
            val empty = Space(act)
            val at = row.indexOfChild(v)
            val p = v.layoutParams
            row.removeViewAt(at)
            row.addView(empty, at, p)
            return empty to intArrayOf(v.paddingLeft, v.paddingRight)
        }
        fun sit(v: View, seat: Pair<View, IntArray>) {
            val (empty, side) = seat
            val row = empty.parent as LinearLayout
            val at = row.indexOfChild(empty)
            val p = empty.layoutParams
            row.removeViewAt(at)
            v.setPadding(side[0], v.paddingTop, side[1], v.paddingBottom)
            row.addView(v, at, p)
        }
        val first = out(one.box)
        val second = out(two.box)
        sit(one.box, second)
        sit(two.box, first)
        seats[i] = b to two
        seats[j] = a to one
    }

    /** The apps on home in their order, each with its view. */
    private val cells = ArrayList<Pair<String, View>>()
    private var drag: Drag? = null
    private var touchX = 0f
    private var touchY = 0f

    /** One held app. It turns into a move as soon as the finger moves; until then its menu is open. */
    private inner class Drag(private val v: View, private val startX: Float, private val startY: Float) {
        private val from = cells.indexOfFirst { it.second === v }
        private var to = from
        var moving = false
            private set
        /** Where every app sits, measured before anything moves. */
        private val places = cells.map { (_, c) -> Rect(0, 0, c.width, c.height).also { favourites.offsetDescendantRectToMyCoords(c, it) } }

        private var rawX = startX
        private var rawY = startY
        private val startScroll = scroll.scrollY
        private val edge = EdgeScroll(scroll, ui.px(56f), { way ->
            // Only as far as there are apps, not on into the blocks above or below them.
            val r = Rect(0, 0, favourites.width, favourites.height).also { scroll.offsetDescendantRectToMyCoords(favourites, it) }
            if (way < 0) r.top < scroll.scrollY else r.bottom > scroll.scrollY + scroll.height
        }) { follow() }

        fun event(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    rawX = ev.rawX
                    rawY = ev.rawY
                    if (!moving) {
                        if (from < 0 || cells.size < 2 || hypot(rawX - startX, rawY - startY) < ui.px(8f)) return false
                        moving = true
                        showLate()
                        act.closeMenu()
                        v.isPressed = false
                        if (v.width > favourites.width / 2) v.pivotX = 0f // a row of the list grows away from the edge
                        v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(100)
                        // Drawn above the other apps, also above those in the next row.
                        v.z = 1f
                        (v.parent as View).let { if (it !== favourites) it.z = 1f }
                    }
                    follow()
                    edge.finger(rawY)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    drag = null
                    edge.stop()
                    if (!moving) return false
                    if (ev.actionMasked == MotionEvent.ACTION_UP && to != from) {
                        act.prefs.favourites = Logic.reorder(act.prefs.favourites.orEmpty(), cells.map { it.first }, from, to)
                    }
                    shownApps = null
                    onApps()
                }
            }
            return moving
        }

        private fun follow() {
            // Kept inside the block, whose sides would cut it off.
            val dx = (rawX - startX).coerceIn(-places[from].left.toFloat(), (favourites.width - places[from].right).coerceAtLeast(0).toFloat())
            val dy = rawY - startY + scroll.scrollY - startScroll
            v.translationX = dx
            v.translationY = dy
            val x = places[from].exactCenterX() + dx
            val y = places[from].exactCenterY() + dy
            val near = places.indices.minByOrNull { hypot(places[it].exactCenterX() - x, places[it].exactCenterY() - y) } ?: from
            if (near != to) {
                to = near
                makeRoom()
            }
        }

        private fun makeRoom() {
            val order = Logic.move(cells.indices.toList(), from, to)
            for ((place, i) in order.withIndex()) if (i != from) {
                val dx = places[place].left - places[i].left
                val dy = places[place].top - places[i].top
                cells[i].second.animate().translationX(dx.toFloat()).translationY(dy.toFloat()).setDuration(120)
            }
        }
    }

    private fun grid(apps: List<AppEntry>) {
        for (start in apps.indices step 4) {
            val r = LinearLayout(act).apply { clipChildren = false }
            for (i in start until start + 4) {
                val e = apps.getOrNull(i)
                if (e == null) {
                    r.addView(Space(act), LayoutParams(0, 0, 1f))
                    continue
                }
                val cell = LinearLayout(act).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, ui.px(2f), 0, ui.px(UNDER))
                }
                // The count sits on the icon's top corner; the frame is a little wider so it can hang over the edge.
                val frame = FrameLayout(act)
                val over = ui.px(12f)
                frame.setPadding(over, ui.px(5f), over, 0)
                frame.addView(IconView(act, ui, 48f * ui.iconScale).apply { show(act.repo, e) })
                badge(e, 16f)?.let { frame.addView(it, FrameLayout.LayoutParams(ui.px(24f), ui.px(24f), Gravity.TOP or Gravity.END)) }
                cell.addView(frame, LayoutParams(WRAP, WRAP))
                val name: TextView = ui.label(act, 20f, e.label)
                name.gravity = Gravity.CENTER
                cell.addView(name, lp(MATCH, WRAP, top = 7f))
                bind(cell, e)
                r.addView(cell, LayoutParams(0, WRAP, 1f))
            }
            favourites.addView(r, LayoutParams(MATCH, WRAP))
        }
    }

    /** The inverted number square for an app with waiting notifications, or null when there are none. */
    private fun badge(e: AppEntry, size: Float): TextView? {
        val n = e.app?.let { NotifyService.counts[it] } ?: return null
        val t: TextView = ui.label(act, size, Logic.badgeText(n), ui.pal.ground, bold = true)
        t.gravity = Gravity.CENTER
        // A thin edge in the screen colour keeps the number apart from the icon drawing under it.
        t.background = GradientDrawable().apply {
            setColor(ui.pal.ink)
            setStroke(ui.px(2f), ui.pal.ground)
        }
        t.contentDescription = resources.getQuantityString(R.plurals.notifications_count, n, n)
        return t
    }

    @SuppressLint("ClickableViewAccessibility") // it only adds dragging; taps still go through the click listener
    private fun bind(v: View, e: AppEntry) {
        ui.pressable(v)
        v.alpha = act.fade(e)
        v.setOnClickListener { act.launch(e) }
        v.setOnLongClickListener {
            act.menu(e)
            // From here on the finger belongs to this app: no scrolling, no swipe to All apps, no Android panel.
            drag = Drag(v, touchX, touchY)
            v.parent.requestDisallowInterceptTouchEvent(true)
            act.keepTouch()
            true
        }
        v.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                drag = null
                touchX = ev.rawX
                touchY = ev.rawY
            }
            drag?.event(ev) ?: false
        }
        cells.add(e.key to v)
    }

    /** A weather icon, moving or still as chosen on the weather page. */
    private fun move(what: Moves, icon: IconView, name: String) = if (act.prefs.moves(what)) icon.play(name, what.first, what.every) else icon.still(name)

    // Swipe up anywhere on the home screen to open all apps.
    private fun swipe(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = ev.x
                downY = ev.y
                swiped = false
            }
            MotionEvent.ACTION_MOVE -> if (!swiped && downY - ev.y > ui.px(64f) && abs(ev.x - downX) < downY - ev.y) {
                swiped = true
                cancelLongPress()
                removeCallbacks(hold)
                act.open(AllAppsScreen(act))
                return true
            }
        }
        return false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = held(ev) || swipe(ev) || super.onInterceptTouchEvent(ev)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (held(event) || swipe(event)) return true
        return super.onTouchEvent(event)
    }

    companion object {
        const val MAX_FAVOURITES = 24
        private var latest: HomeData? = null
        private const val MORE = 32f

        /** The lowest that line can be with its words, and with only its arrow. */
        private const val SLIM = 22f
        private const val ARROW = 14f

        /** The empty room under the name of an app. */
        private const val UNDER = 7f
        private const val DOUBLE_TAP = 400L
        /** How long a small block takes to its new place. */
        private const val SLIDE = 140L
        private val HEAD = setOf("clock", "weather", "info")
    }
}
