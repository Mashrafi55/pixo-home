package org.retrolauncher

import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.graphics.Paint
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** A column that takes over the touch when it starts where [grab] says, so rows can be rebuilt mid-drag. */
@SuppressLint("ViewConstructor")
private class DragArea(act: HomeActivity, private val grab: (x: Float, y: Float) -> Boolean, private val onDrag: (action: Int, x: Float, y: Float) -> Unit) : LinearLayout(act) {
    init {
        orientation = VERTICAL
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = ev.actionMasked == MotionEvent.ACTION_DOWN && grab(ev.x, ev.y)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && !grab(event.x, event.y)) return false
        parent?.requestDisallowInterceptTouchEvent(true)
        onDrag(event.actionMasked, event.x, event.y)
        return true
    }
}

internal fun header(act: HomeActivity, ui: Ui, title: Int): LinearLayout {
    val head = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
    head.addView(ui.label(act, 44f, act.getString(title), bold = true), LinearLayout.LayoutParams(0, WRAP, 1f))
    val done: TextView = ui.label(act, 24f, act.getString(R.string.done), ui.pal.ground, bold = true)
    done.gravity = Gravity.CENTER
    done.setBackgroundColor(ui.pal.ink)
    done.setPadding(ui.px(16f), 0, ui.px(16f), 0)
    done.isClickable = true
    done.isFocusable = true
    done.setOnClickListener { act.closeScreen() }
    head.addView(done, LinearLayout.LayoutParams(WRAP, ui.px(44f)))
    return head
}

internal fun note(act: HomeActivity, ui: Ui, text: Int): TextView = ui.label(act, 20f, act.getString(text), ui.pal.mid).apply {
    maxLines = 3
    setLineSpacing(0f, 1.2f)
}

/** Reorder the home blocks by their handle, and switch each one on or off. */
@SuppressLint("ViewConstructor")
class EditHomeScreen(act: HomeActivity) : Screen(act) {
    private var blocks = Logic.parseBlocks(act.prefs.text("blocks"), act.prefs.layout)
    private val rowHeight = ui.px(46f)
    private var dragging = -1
    private val list = DragArea(act, { x, _ -> x < ui.px(48f) }) { action, _, y ->
        val at = (y / rowHeight).toInt().coerceIn(0, blocks.size - 1)
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                dragging = at
                rebuild()
            }
            MotionEvent.ACTION_MOVE -> if (dragging >= 0 && at != dragging) {
                blocks = Logic.move(blocks, dragging, at)
                dragging = at
                save()
                rebuild()
            }
            else -> {
                dragging = -1
                rebuild()
            }
        }
    }

    init {
        addView(header(act, ui, R.string.edit_home), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.edit_home_note), lp(MATCH, WRAP, top = 8f))
        // Scrolls on short screens; dragging starts at the grips on the left.
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        val inside = LinearLayout(act).apply { orientation = VERTICAL }
        inside.addView(list, LayoutParams(MATCH, WRAP))
        inside.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        scroll.addView(inside, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 12f))
        val apps = row(48f)
        apps.addView(ui.label(act, 28f, act.getString(R.string.arrange_apps), bold = true), lp(0, WRAP, 1f))
        ui.pressable(apps)
        apps.setOnClickListener { act.open(EditAppsScreen(act)) { EditHomeScreen(act) } }
        addView(apps, LayoutParams(MATCH, WRAP))
        rebuild()
    }

    private fun name(block: String): String = act.getString(
        when (block) {
            "clock" -> R.string.block_clock
            "weather" -> R.string.block_weather
            "info" -> R.string.block_info
            "tasks" -> R.string.tasks
            "music" -> R.string.block_music
            "alerts" -> R.string.notifications
            "month" -> R.string.block_month
            "upcoming" -> R.string.block_upcoming
            "event" -> R.string.block_event
            "holiday" -> R.string.block_holiday
            "screen" -> R.string.block_screen
            "steps" -> R.string.block_steps
            "focus" -> R.string.focus
            else -> R.string.block_apps
        },
    )

    private fun save() {
        act.prefs.put("blocks", Logic.formatBlocks(blocks))
        act.homeChanged()
    }

    private fun rebuild() {
        list.removeAllViews()
        blocks.forEachIndexed { i, (key, on) ->
            val r = row(0f)
            val grip = IconView(act, ui, 24f).apply { set("grip", "") }
            r.addView(grip)
            r.addView(ui.label(act, 26f, name(key)), lp(0, WRAP, 1f, left = 12f))
            val sw = SwitchView(act, ui)
            sw.on = on
            sw.contentDescription = name(key)
            sw.setOnClickListener {
                blocks = blocks.map { if (it.first == key) key to !it.second else it }
                save()
                rebuild()
            }
            r.addView(sw)
            if (i == dragging) r.setBackgroundColor(ui.pal.ghost)
            val box = LinearLayout(act).apply { orientation = VERTICAL }
            box.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            box.addView(r, LayoutParams(MATCH, rowHeight - ui.px(1f)))
            list.addView(box, LayoutParams(MATCH, rowHeight))
        }
    }
}

/** Arrange the app icons on the home screen: drag to move, tap an empty place to add, select and remove. */
@SuppressLint("ViewConstructor")
class EditAppsScreen(act: HomeActivity) : Screen(act) {
    private val slots = HomeScreen.MAX_FAVOURITES
    private val cellHeight = ui.px(92f)
    private var keys: List<String> = act.prefs.favourites.orEmpty().filter { act.repo.byKey(it) != null }.take(slots)
    private var selected = -1
    private var downAt = -1
    private var moved = false
    private val status = ui.label(act, 20f)
    private val used = ui.label(act, 20f, color = ui.pal.mid)
    private val remove: TextView = ui.label(act, 24f, act.getString(R.string.remove_selected))

    private val grid = DragArea(act, { _, _ -> true }) { action, x, y ->
        val at = cellAt(x, y)
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                downAt = at
                moved = false
                if (at < keys.size) {
                    selected = at
                    rebuild()
                }
            }
            MotionEvent.ACTION_MOVE -> if (downAt in keys.indices && at in keys.indices && at != selected) {
                keys = Logic.move(keys, selected, at)
                selected = at
                moved = true
                save()
                rebuild()
            }
            MotionEvent.ACTION_UP -> if (!moved && downAt == at && at >= keys.size) pickNew()
        }
    }

    init {
        addView(header(act, ui, R.string.arrange_apps), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.arrange_note), lp(MATCH, WRAP, top = 8f))
        addView(grid, lp(MATCH, WRAP, top = 20f))
        addView(Space(act), LayoutParams(MATCH, 0, 1f))
        val info = row(0f)
        info.addView(status, lp(0, WRAP, 1f))
        info.addView(used)
        addView(info, LayoutParams(MATCH, WRAP))
        remove.gravity = Gravity.CENTER
        remove.setOnClickListener {
            if (selected in keys.indices) {
                keys = keys.filterIndexed { i, _ -> i != selected }
                selected = -1
                save()
                rebuild()
            }
        }
        addView(remove, lp(MATCH, ui.px(52f), top = 12f))
        rebuild()
    }

    private fun cellAt(x: Float, y: Float): Int {
        val col = (x / (grid.width / 4f)).toInt().coerceIn(0, 3)
        val line = (y / cellHeight).toInt().coerceIn(0, slots / 4 - 1)
        return line * 4 + col
    }

    private fun dashed(color: Int) = GradientDrawable().apply {
        setColor(0)
        setStroke(ui.px(1f), color, ui.px(4f).toFloat(), ui.px(3f).toFloat())
    }

    private fun save() {
        act.prefs.favourites = keys
        act.homeChanged()
    }

    private fun pickNew() {
        act.open(AllAppsScreen(act) { e ->
            val list = act.prefs.favourites.orEmpty()
            if (e.key !in list && list.size < slots) {
                act.prefs.favourites = list + e.key
                act.homeChanged()
            }
            act.closeScreen()
        }) { EditAppsScreen(act) }
    }

    private fun rebuild() {
        grid.removeAllViews()
        val pad = ui.px(3f)
        for (start in 0 until slots step 4) {
            val line = LinearLayout(act)
            for (i in start until start + 4) {
                val e = keys.getOrNull(i)?.let { act.repo.byKey(it) }
                val on = i == selected
                val cell = LinearLayout(act).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                }
                val frame = LinearLayout(act).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                }
                if (e == null) {
                    frame.background = dashed(ui.pal.mid)
                    frame.addView(IconView(act, ui, 36f).apply {
                        set("plus", "")
                        tint(ui.pal.mid, ui.pal.ground)
                    })
                    frame.contentDescription = act.getString(R.string.add_app)
                } else {
                    if (on) frame.setBackgroundColor(ui.pal.ink) else frame.background = dashed(ui.pal.mid)
                    frame.addView(IconView(act, ui, 48f).apply {
                        show(act.repo, e)
                        if (on) tint(ui.pal.ground, ui.pal.ink)
                    })
                    val name: TextView = ui.label(act, 20f, e.label, if (on) ui.pal.ground else ui.pal.ink)
                    name.gravity = Gravity.CENTER
                    frame.addView(name, lp(MATCH, WRAP, top = 6f))
                }
                cell.setPadding(pad, pad, pad, pad)
                cell.addView(frame, LayoutParams(MATCH, MATCH))
                line.addView(cell, LayoutParams(0, cellHeight, 1f))
            }
            grid.addView(line, LayoutParams(MATCH, cellHeight))
        }
        val sel = keys.getOrNull(selected)?.let { act.repo.byKey(it) }
        status.text = if (sel == null) act.getString(R.string.none_selected) else act.getString(R.string.selected, sel.label)
        used.text = act.getString(R.string.places_used, keys.size, slots)
        remove.background = dashed(if (sel == null) ui.pal.line else ui.pal.ink)
        remove.setTextColor(if (sel == null) ui.pal.mid else ui.pal.ink)
        remove.isEnabled = sel != null
    }

    override fun onApps() {
        keys = keys.filter { act.repo.byKey(it) != null }
        selected = -1
        rebuild()
    }

    override fun onIcons() = rebuild()
}

/** What an icon style is called. */
fun styleName(style: String): Int = when (style) {
    "shape" -> R.string.icon_shape
    "picture" -> R.string.icon_picture
    "letter" -> R.string.icon_letter
    else -> R.string.icon_auto
}

/** Styles as framed samples, two to a row: a key and a name for each of the [options]. [sample] draws one; tapping it calls [pick]. */
fun styleGrid(act: HomeActivity, ui: Ui, into: LinearLayout, current: String, sample: (String) -> View, options: List<Pair<String, Int>> = Logic.ICON_STYLES.map { it to styleName(it) }, pick: (String) -> Unit) {
    into.removeAllViews()
    val pad = ui.px(4f)
    for (pair in options.chunked(2)) {
        val line = LinearLayout(act)
        for ((style, name) in pair) {
            val on = style == current
            val frame = LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
            }
            // The picked one has a solid frame and an inverted name; its drawing is left as it will look.
            frame.background = GradientDrawable().apply {
                setColor(0)
                if (on) setStroke(ui.px(2f), ui.pal.ink) else setStroke(ui.px(1f), ui.pal.mid, ui.px(4f).toFloat(), ui.px(3f).toFloat())
            }
            frame.addView(sample(style), LinearLayout.LayoutParams(WRAP, WRAP))
            val text: TextView = ui.label(act, 24f, act.getString(name), if (on) ui.pal.ground else ui.pal.ink)
            text.gravity = Gravity.CENTER
            text.setPadding(ui.px(10f), ui.px(2f), ui.px(10f), ui.px(2f))
            if (on) text.setBackgroundColor(ui.pal.ink)
            frame.addView(text, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = ui.px(8f) })
            frame.contentDescription = act.getString(name)
            frame.isSelected = on
            frame.isFocusable = true
            frame.setOnClickListener { pick(style) }
            val cell = LinearLayout(act)
            cell.setPadding(pad, pad, pad, pad)
            cell.addView(frame, LinearLayout.LayoutParams(MATCH, MATCH))
            line.addView(cell, LinearLayout.LayoutParams(0, ui.px(150f), 1f))
        }
        if (pair.size == 1) line.addView(Space(act), LinearLayout.LayoutParams(0, 1, 1f))
        into.addView(line, LinearLayout.LayoutParams(MATCH, WRAP))
    }
}

/** One app's icon in one style. "Auto" uses the hand-drawn icon where there is one. */
private fun styled(act: HomeActivity, ui: Ui, e: AppEntry, style: String, rows: Array<String>?, size: Float) = IconView(act, ui, size).apply {
    if (style == "auto" && e.icon != null) set(e.icon, e.label) else setRows(rows, e.label)
}

/** Four ways to draw one app's icon, all made from the app's own icon. Tap one to use it. */
@SuppressLint("ViewConstructor")
class IconStyleScreen(act: HomeActivity, private val e: AppEntry) : Screen(act) {
    private val grid = LinearLayout(act).apply { orientation = VERTICAL }
    private var drawings: Map<String, Array<String>?> = emptyMap()

    init {
        addView(header(act, ui, R.string.icon), LayoutParams(MATCH, WRAP))
        addView(ui.label(act, 28f, e.label), lp(MATCH, WRAP, top = 8f))
        addView(note(act, ui, R.string.icon_note), lp(MATCH, WRAP, top = 6f))
        addView(grid, lp(MATCH, WRAP, top = 20f))
        act.repo.previews(e) {
            drawings = it
            rebuild()
        }
    }

    private fun rebuild(): Unit = styleGrid(act, ui, grid, act.repo.style(e), { styled(act, ui, e, it, drawings[it], 72f) }) { style ->
        act.repo.setStyle(e, style, drawings[style])
        act.homeChanged()
        rebuild()
    }
}

/** The icon style for all apps at once, shown on three of the user's own apps, and whether All apps has icons. */
@SuppressLint("ViewConstructor")
class IconsScreen(act: HomeActivity) : Screen(act) {
    private val grid = LinearLayout(act).apply { orientation = VERTICAL }
    private val own = LinearLayout(act).apply { orientation = VERTICAL }
    private val samples: List<AppEntry> = (act.prefs.favourites.orEmpty().mapNotNull { act.repo.byKey(it) } + act.repo.apps)
        .distinctBy { it.key }.let { all -> all.filter { it.icon != null }.take(1) + all.filter { it.icon == null }.take(2) }
    private val drawings = HashMap<String, Map<String, Array<String>?>>()

    init {
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        val col = LinearLayout(act).apply { orientation = VERTICAL }
        addView(header(act, ui, R.string.icon_style), LayoutParams(MATCH, WRAP))
        scroll.addView(col, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 8f))
        col.addView(note(act, ui, R.string.icon_style_note), LayoutParams(MATCH, WRAP))
        col.addView(grid, lp(MATCH, WRAP, top = 14f))
        col.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 14f))
        val r = row(52f)
        r.addView(ui.label(act, 28f, act.getString(R.string.list_icons)), lp(0, WRAP, 1f))
        val sw = SwitchView(act, ui)
        sw.on = act.prefs.listIcons
        sw.contentDescription = act.getString(R.string.list_icons)
        val flip = OnClickListener {
            act.prefs.listIcons = !act.prefs.listIcons
            sw.on = act.prefs.listIcons
        }
        sw.setOnClickListener(flip)
        r.setOnClickListener(flip)
        r.addView(sw)
        col.addView(r, LayoutParams(MATCH, WRAP))
        col.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        col.addView(own, LayoutParams(MATCH, WRAP))
        rebuild()
        for (e in samples) act.repo.previews(e) {
            drawings[e.key] = it
            if (drawings.size == samples.size) rebuild()
        }
    }

    private fun rebuild() {
        styleGrid(act, ui, grid, act.repo.allStyle, { style ->
            LinearLayout(act).apply {
                for ((i, e) in samples.withIndex()) addView(styled(act, ui, e, style, drawings[e.key]?.get(style), 34f), lp(WRAP, WRAP, left = if (i == 0) 0f else 8f))
            }
        }) { style ->
            act.repo.allStyle = style
            act.homeChanged()
            rebuild()
        }
        own.removeAllViews()
        val n = act.repo.ownStyles
        if (n == 0) return
        val r = row(52f)
        r.addView(ui.label(act, 20f, resources.getQuantityString(R.plurals.own_styles, n, n), ui.pal.mid), lp(0, WRAP, 1f))
        r.addView(ui.label(act, 24f, act.getString(R.string.reset)))
        ui.pressable(r)
        r.setOnClickListener {
            act.repo.clearOwnStyles()
            act.homeChanged()
            rebuild()
        }
        own.addView(r, LayoutParams(MATCH, WRAP))
        own.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }
}

/** The task list: type to add, drag to reorder, tick when done, then clear the ticked ones. */
@SuppressLint("ViewConstructor")
class TasksScreen(act: HomeActivity) : Screen(act) {
    private var tasks = Logic.parseTasks(act.prefs.text("tasks"))
    private val rowHeight = ui.px(46f)
    private var dragging = -1
    private var typed = ""
    private val edit: EditText = input(act.getString(R.string.add_task)) { typed = it }
    private val clear: TextView = ui.label(act, 24f, act.getString(R.string.clear_done))
    private val list = DragArea(act, { x, _ -> x < ui.px(48f) }) { action, _, y ->
        if (tasks.isEmpty()) return@DragArea
        val at = (y / rowHeight).toInt().coerceIn(0, tasks.size - 1)
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                dragging = at
                rebuild()
            }
            MotionEvent.ACTION_MOVE -> if (dragging >= 0 && at != dragging) {
                tasks = Logic.move(tasks, dragging, at)
                dragging = at
                save()
                rebuild()
            }
            else -> {
                dragging = -1
                rebuild()
            }
        }
    }

    init {
        addView(header(act, ui, R.string.tasks), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.tasks_note), lp(MATCH, WRAP, top = 8f))
        val add = row(50f)
        add.addView(IconView(act, ui, 24f).apply { set("plus", "") })
        add.addView(edit, lp(0, WRAP, 1f, left = 10f))
        addView(add, lp(MATCH, WRAP, top = 6f))
        addView(rule(act, ui.pal.ink), LayoutParams(MATCH, ui.px(2f)))
        edit.imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        edit.setOnEditorActionListener { _, _, _ ->
            val next = Logic.addTask(tasks, typed)
            if (next.size > tasks.size) {
                tasks = next
                edit.setText("")
                save()
                rebuild()
            }
            true
        }
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(list, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 10f))
        clear.gravity = Gravity.CENTER
        clear.setOnClickListener {
            tasks = tasks.filter { !it.done }
            save()
            rebuild()
        }
        addView(clear, lp(MATCH, ui.px(52f), top = 12f))
        rebuild()
    }

    private fun save() {
        act.prefs.put("tasks", Logic.formatTasks(tasks))
        act.homeChanged()
    }

    private fun rebuild() {
        list.removeAllViews()
        tasks.forEachIndexed { i, t ->
            val r = row(0f)
            r.addView(IconView(act, ui, 24f).apply { set("grip", "") })
            val name: TextView = ui.label(act, 26f, t.text, if (t.done) ui.pal.mid else ui.pal.ink)
            if (t.done) name.paintFlags = name.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            r.addView(name, lp(0, WRAP, 1f, left = 12f))
            val box = CheckView(act, ui)
            box.on = t.done
            box.contentDescription = t.text
            val hit = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
            hit.addView(box)
            hit.setOnClickListener {
                tasks = tasks.mapIndexed { n, old -> if (n == i) Logic.Task(old.text, !old.done) else old }
                save()
                rebuild()
            }
            r.addView(hit, LayoutParams(ui.px(52f), MATCH))
            if (i == dragging) r.setBackgroundColor(ui.pal.ghost)
            val line = LinearLayout(act).apply { orientation = VERTICAL }
            line.addView(r, LayoutParams(MATCH, rowHeight - ui.px(1f)))
            line.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            list.addView(line, LayoutParams(MATCH, rowHeight))
        }
        val any = tasks.any { it.done }
        clear.background = GradientDrawable().apply {
            setColor(0)
            setStroke(ui.px(1f), if (any) ui.pal.ink else ui.pal.line, ui.px(4f).toFloat(), ui.px(3f).toFloat())
        }
        clear.setTextColor(if (any) ui.pal.ink else ui.pal.mid)
        clear.isEnabled = any
    }
}

/** One notification: its title, the app it is from, and a progress bar if it is a download. */
fun alertRow(act: HomeActivity, ui: Ui, a: Alert, app: String, full: Boolean): LinearLayout {
    val box = LinearLayout(act).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, ui.px(7f), 0, ui.px(7f))
    }
    val top = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
    val title = a.title.ifEmpty { a.text.ifEmpty { app } }
    top.addView(ui.label(act, 26f, title), LinearLayout.LayoutParams(0, WRAP, 1f))
    val right = if (a.tenths >= 0) "${a.tenths * 10}%" else app
    top.addView(ui.label(act, 20f, right, ui.pal.mid), LinearLayout.LayoutParams(WRAP, WRAP).apply { marginStart = ui.px(10f) })
    box.addView(top, LinearLayout.LayoutParams(MATCH, WRAP))
    if (a.tenths >= 0) {
        val bar = ProgressView(act, ui)
        bar.tenths = a.tenths
        box.addView(bar, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ui.px(7f) })
    }
    if (full && a.text.isNotEmpty() && a.text != title) {
        val text = ui.label(act, 20f, a.text, ui.pal.mid)
        text.maxLines = 2
        text.setLineSpacing(0f, 1.15f)
        box.addView(text, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ui.px(4f) })
    }
    ui.pressable(box)
    box.setOnClickListener {
        val opened = a.intent?.let { sendOpen(it) } ?: false
        NotifyService.markSeen(a.pkg)
        if (!opened) act.packageManager.getLaunchIntentForPackage(a.pkg)?.let { act.start(it) }
    }
    return box
}

/** Every waiting notification, in the launcher's own style. Tap to open, swipe or the cross to dismiss. */
@SuppressLint("ViewConstructor")
class NotificationsScreen(act: HomeActivity) : Screen(act) {
    private val list = LinearLayout(act).apply { orientation = VERTICAL }
    private val clear: TextView = ui.label(act, 24f, act.getString(R.string.clear_all))

    init {
        addView(header(act, ui, R.string.notifications), LayoutParams(MATCH, WRAP))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(list, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 10f))
        clear.gravity = Gravity.CENTER
        clear.setOnClickListener { NotifyService.dismissAll() }
        // Opening this list counts as having looked at everything in it.
        post { NotifyService.markSeen(null) }
        addView(clear, lp(MATCH, ui.px(52f), top = 12f))
        rebuild()
    }

    override fun onNotifications() = rebuild()

    private fun rebuild() {
        val all = NotifyService.alerts
        list.removeAllViews()
        list.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        if (all.isEmpty()) list.addView(note(act, ui, R.string.no_notifications), lp(MATCH, WRAP, top = 12f))
        for (a in all) {
            val app = act.repo.apps.firstOrNull { it.app == a.pkg }?.label ?: ""
            val r = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL }
            r.addView(alertRow(act, ui, a, app, true), LayoutParams(0, WRAP, 1f))
            if (a.clearable) {
                val x = LinearLayout(act).apply { gravity = Gravity.CENTER_VERTICAL or Gravity.END }
                x.addView(IconView(act, ui, 24f).apply { set("close", "") })
                ui.pressable(x)
                x.contentDescription = act.getString(R.string.dismiss, a.title)
                x.setOnClickListener { NotifyService.dismiss(a.key) }
                r.addView(x, LayoutParams(ui.px(44f), ui.px(48f)))
            }
            list.addView(if (a.clearable) SwipeRow(act, r) { NotifyService.dismiss(a.key) } else r, LayoutParams(MATCH, WRAP))
            list.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        }
        val any = all.any { it.clearable }
        clear.background = GradientDrawable().apply {
            setColor(0)
            setStroke(ui.px(1f), if (any) ui.pal.ink else ui.pal.line, ui.px(4f).toFloat(), ui.px(3f).toFloat())
        }
        clear.setTextColor(if (any) ui.pal.ink else ui.pal.mid)
        clear.isEnabled = any
    }
}
