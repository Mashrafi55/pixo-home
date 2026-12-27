package org.retrolauncher

import android.Manifest
import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Space
import android.widget.TextView
import android.widget.Toast

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** A full screen of the launcher. */
abstract class Screen(protected val act: HomeActivity) : LinearLayout(act) {
    /** A switch that leaves the tap to its row. */
    protected fun plainSwitch() = SwitchView(act, ui).apply {
        isClickable = false
        isFocusable = false
    }

    protected val ui: Ui = act.ui

    init {
        orientation = VERTICAL
        background = LcdGround(ui)
        isClickable = true // touches must not fall through to the screen below
    }

    /** Called when the list of apps changes. */
    open fun onApps() {}

    /** Called when icons converted in the background are ready. */
    open fun onIcons() {}

    /** Called when notifications change (only with notification access on). */
    open fun onNotifications() {}

    /** Called when the launcher comes back into view, for example from Android's settings. */
    open fun onShown() {}

    /** Called after the person answers a permission question. */
    open fun onPermission() {}

    protected fun lp(w: Int, h: Int, weight: Float = 0f, top: Float = 0f, left: Float = 0f) =
        LayoutParams(w, h, weight).apply {
            topMargin = ui.px(top)
            marginStart = ui.px(left)
        }

    protected fun row(minHeight: Float): LinearLayout = LinearLayout(act).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = ui.px(minHeight)
    }

    /** The underlined search line: magnifier, then [content]. */
    protected fun field(content: View): LinearLayout {
        val box = LinearLayout(act).apply { orientation = VERTICAL }
        val r = row(50f)
        r.addView(IconView(act, ui, 22f).apply { set("search", "") })
        r.addView(content, lp(0, WRAP, 1f, left = 12f))
        box.addView(r, LayoutParams(MATCH, WRAP))
        box.addView(rule(act, ui.pal.ink), LayoutParams(MATCH, ui.px(2f)))
        return box
    }

    /** Titles with a text under each, in one list that scrolls. */
    protected fun parts(list: List<Pair<Int, Int>>) {
        val col = LinearLayout(act).apply { orientation = VERTICAL }
        for ((title, text) in list) {
            col.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 14f))
            col.addView(ui.label(act, 26f, act.getString(title), bold = true), lp(MATCH, WRAP, top = 12f))
            col.addView(para(ui.label(act, 21f, act.getString(text))), lp(MATCH, WRAP, top = 6f))
        }
        addView(scrolling(col), LayoutParams(MATCH, 0, 1f))
    }

    protected fun scrolling(content: View) = ScrollView(act).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = OVER_SCROLL_NEVER
        addView(content, LayoutParams(MATCH, WRAP))
    }

    /** The phone's own search app if it has one, else Google in the browser. */
    protected fun web(q: String) {
        act.startFirst(listOf(
            Intent(Intent.ACTION_WEB_SEARCH).putExtra(SearchManager.QUERY, q),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))),
        ))
    }

    /** The arrow on the keyboard. A real Enter key tells of itself twice, when pressed and when let go; only the first counts. */
    protected fun EditText.onGo(go: () -> Unit) = setOnEditorActionListener { _, _, key ->
        if (key?.action != KeyEvent.ACTION_UP) go()
        true
    }

    protected fun input(hint: String, onChange: (String) -> Unit): EditText = EditText(act).apply {
        background = null
        setPadding(0, 0, 0, 0)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, 28f * ui.s * ui.font.k)
        typeface = ui.regular
        setTextColor(ui.pal.ink)
        setHintTextColor(ui.pal.mid)
        this.hint = hint
        includeFontPadding = false
        maxLines = 1
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        minHeight = ui.px(46f) // the whole line can be tapped, not only the letters; after the input type, which resets it
        gravity = Gravity.CENTER_VERTICAL
        // Not "do not learn from this": keyboards then switch off their microphone too.
        imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = onChange(s?.toString().orEmpty())
        })
    }
}

/** Every app, A to Z, with the search line and a letter strip. With [pick] it is only for choosing an app. */
@SuppressLint("ViewConstructor")
class AllAppsScreen(act: HomeActivity, private val pick: ((AppEntry) -> Unit)? = null) : Screen(act) {
    private var shown: List<AppEntry> = emptyList()
    private var query = ""
    private val icons = act.prefs.listIcons
    private val list = ListView(act)
    private val strip = LetterStrip(act, ui)
    /** Under the apps while something is typed: the same words on the web. */
    private val webRule = rule(act, ui.pal.line).apply { visibility = GONE }
    private val webWords = ui.label(act, 30f)
    private val webLine = row(56f).apply {
        addView(webWords, lp(0, WRAP, 1f))
        addView(ui.label(act, 22f, act.getString(R.string.web), ui.pal.mid), lp(WRAP, WRAP, left = 10f))
        visibility = GONE
        ui.pressable(this)
        setOnClickListener { web(query) }
    }
    private val edit = input(act.getString(if (pick == null) R.string.find_app else R.string.filter)) {
        query = it.trim()
        refresh()
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int) = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val r = convertView as? LinearLayout ?: row(46f).also { fresh ->
                val letter = ui.label(act, 22f, "", ui.pal.ground)
                letter.typeface = ui.lcdBold
                letter.gravity = Gravity.CENTER
                letter.setBackgroundColor(ui.pal.ink)
                letter.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                fresh.addView(letter, LayoutParams(ui.px(26f), ui.px(26f)))
                fresh.addView(ui.label(act, 30f), lp(0, WRAP, 1f, left = 16f))
                if (icons) fresh.addView(IconView(act, ui, 30f), 1, lp(WRAP, WRAP, left = 14f))
            }
            val e = shown[position]
            val badge = r.getChildAt(0) as TextView
            val first = position == 0 || shown[position - 1].section != e.section
            badge.visibility = if (first) VISIBLE else INVISIBLE
            badge.text = e.section.toString()
            if (icons) {
                act.repo.prepare(listOf(e)) // only rows that are scrolled to are ever converted
                (r.getChildAt(1) as IconView).show(act.repo, e)
            }
            (r.getChildAt(r.childCount - 1) as TextView).text = e.label
            val fade = if (pick == null) act.fade(e) else 1f
            for (i in 1 until r.childCount) r.getChildAt(i).alpha = fade
            return r
        }
    }

    init {
        val head = row(48f)
        head.addView(ui.label(act, 44f, act.getString(if (pick == null) R.string.all_apps else R.string.add_app), bold = true), lp(0, WRAP, 1f))
        if (pick == null) {
            val setup = ui.label(act, 24f, act.getString(R.string.setup), ui.pal.mid)
            setup.gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setup.minWidth = ui.px(72f)
            ui.pressable(setup)
            setup.setOnClickListener { act.open(SetupScreen(act)) }
            head.addView(setup, LayoutParams(WRAP, ui.px(48f)))
        }
        addView(head, LayoutParams(MATCH, WRAP))
        addView(field(edit), lp(MATCH, WRAP, top = 8f))

        list.divider = null
        list.dividerHeight = 0
        list.isVerticalScrollBarEnabled = false
        list.selector = android.graphics.drawable.ColorDrawable(ui.pal.ghost)
        list.cacheColorHint = 0
        // In a box of its own, because a list keeps the room of a hidden last line.
        if (pick == null) list.addFooterView(LinearLayout(act).apply {
            orientation = VERTICAL
            addView(webRule, lp(MATCH, ui.px(1f), top = 6f))
            addView(webLine, LayoutParams(MATCH, WRAP))
        }, null, false)
        list.adapter = adapter
        if (pick == null) edit.onGo { if (query.isNotEmpty()) shown.firstOrNull()?.let { act.launch(it) } ?: web(query) }
        list.setOnItemClickListener { _, _, position, _ -> if (pick == null) act.launch(shown[position]) else pick.invoke(shown[position]) }
        list.setOnItemLongClickListener { _, _, position, _ ->
            if (pick == null) act.menu(shown[position])
            true
        }
        strip.onLetter = { c ->
            val i = shown.indexOfFirst { it.section >= c }
            list.setSelection(if (i < 0) shown.size - 1 else i)
        }
        val body = LinearLayout(act)
        body.addView(list, LayoutParams(0, MATCH, 1f))
        body.addView(strip, LayoutParams(WRAP, MATCH))
        addView(body, lp(MATCH, 0, 1f, top = 10f))
        refresh()
    }

    override fun onApps() = refresh()

    override fun onIcons() = adapter.notifyDataSetChanged()

    /** Where the list is and what is typed, so another screen can come back to the same place. */
    fun place(): () -> AllAppsScreen {
        val at = list.firstVisiblePosition
        val top = list.getChildAt(0)?.top ?: 0
        val typed = query
        return {
            AllAppsScreen(act).also {
                if (typed.isNotEmpty()) it.edit.setText(typed)
                it.list.setSelectionFromTop(at, top)
            }
        }
    }

    private fun refresh() {
        shown = Logic.search(act.repo.apps, query) { it.label }
        strip.have = shown.mapTo(HashSet()) { it.section }
        strip.filtering = query.isNotEmpty()
        webLine.visibility = if (query.isEmpty()) GONE else VISIBLE
        webRule.visibility = if (query.isEmpty() || shown.isEmpty()) GONE else VISIBLE
        webWords.text = query
        webLine.contentDescription = act.getString(R.string.web_search, query)
        adapter.notifyDataSetChanged()
    }
}

/**
 * One bar for apps and the web. Enter opens the highlighted line: the best matching app,
 * or a web search when no app matches. Nothing opens by itself while typing.
 */
@SuppressLint("ViewConstructor")
class SearchScreen(act: HomeActivity) : Screen(act) {
    private val results = LinearLayout(act).apply { orientation = VERTICAL }
    private var found: List<AppEntry> = emptyList()
    private var query = ""
    val edit: EditText = input(act.getString(R.string.find_app)) {
        query = it.trim()
        if (query.isEmpty()) ideas = emptyList()
        if (act.prefs.suggest) suggest.type(query)
        refresh()
    }
    private var ideas: List<String> = emptyList()
    private val suggest = Suggest { _, list ->
        ideas = list
        refresh()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        suggest.stop()
    }

    init {
        addView(field(edit), LayoutParams(MATCH, WRAP))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(results, LayoutParams(MATCH, WRAP))
        addView(scroll, lp(MATCH, 0, 1f, top = 18f))
        edit.onGo { if (query.isNotEmpty()) found.firstOrNull()?.let { act.launch(it) } ?: web(query) }
        refresh()
    }

    override fun onApps() = refresh()

    private fun refresh() {
        results.removeAllViews()
        if (query.isEmpty()) {
            found = emptyList()
            results.addView(note(act.getString(R.string.search_hint)))
            val r = row(48f)
            r.addView(ui.label(act, 26f, act.getString(R.string.suggest)), lp(0, WRAP, 1f))
            r.addView(ui.label(act, 20f, act.getString(if (act.prefs.suggest) R.string.on else R.string.off), ui.pal.mid))
            ui.pressable(r)
            r.setOnClickListener {
                act.prefs.suggest = !act.prefs.suggest
                refresh()
            }
            results.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 18f))
            results.addView(r, LayoutParams(MATCH, WRAP))
            results.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            results.addView(note(act.getString(if (act.prefs.suggest) R.string.suggest_on else R.string.suggest_off)), lp(MATCH, WRAP, top = 10f))
            return
        }
        val all = Logic.search(act.repo.apps, query) { it.label }
        found = all.take(4) // leaves room for the web line above the keyboard
        if (all.isNotEmpty()) results.addView(
            ui.label(act, 20f, resources.getQuantityString(R.plurals.apps_count, all.size, all.size), ui.pal.mid),
            lp(MATCH, WRAP),
        )
        found.forEachIndexed { i, e ->
            val r = row(56f)
            r.setPadding(ui.px(12f), 0, ui.px(12f), 0)
            val name = ui.label(act, 36f, e.label)
            r.addView(name, lp(0, WRAP, 1f))
            if (i == 0) {
                r.setBackgroundColor(ui.pal.ink)
                name.setTextColor(ui.pal.ground)
                r.addView(ui.label(act, 22f, act.getString(R.string.open), ui.pal.ground))
                r.isClickable = true
                r.isFocusable = true
            } else ui.pressable(r)
            r.setOnClickListener { act.launch(e) }
            r.setOnLongClickListener {
                act.menu(e)
                true
            }
            results.addView(r, lp(MATCH, WRAP, top = if (i == 0) 10f else 4f))
        }
        results.addView(ui.label(act, 20f, act.getString(R.string.web), ui.pal.mid), lp(MATCH, WRAP, top = if (all.isEmpty()) 0f else 16f))
        val first = all.isEmpty()
        val r = row(56f)
        r.setPadding(ui.px(12f), 0, ui.px(12f), 0)
        val colour = if (first) ui.pal.ground else ui.pal.ink
        r.addView(ui.label(act, 30f, query, colour), lp(0, WRAP, 1f))
        r.addView(ui.label(act, 22f, act.getString(R.string.search), if (first) ui.pal.ground else ui.pal.mid), lp(WRAP, WRAP, left = 10f))
        if (first) {
            r.setBackgroundColor(ui.pal.ink)
            r.isClickable = true
            r.isFocusable = true
        } else ui.pressable(r)
        r.contentDescription = act.getString(R.string.web_search, query)
        r.setOnClickListener { web(query) }
        results.addView(r, lp(MATCH, WRAP, top = if (first) 10f else 4f))
        if (!first) results.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        // Fewer suggestions when apps match, so they stay above the keyboard.
        for (idea in ideas.filter { !it.equals(query, ignoreCase = true) }.take((6 - found.size).coerceAtLeast(3))) {
            val line = row(42f)
            line.setPadding(ui.px(12f), 0, ui.px(12f), 0)
            line.addView(ui.label(act, 25f, idea), lp(0, WRAP, 1f))
            ui.pressable(line)
            line.setOnClickListener { web(idea) }
            results.addView(line, LayoutParams(MATCH, WRAP))
            results.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        }
    }

    private fun note(text: String): TextView = ui.label(act, 20f, text, ui.pal.mid).apply {
        maxLines = 8
        setLineSpacing(0f, 1.2f)
    }
}

/** Colour, font and clock choices. More settings arrive with the later home blocks. */
@SuppressLint("ViewConstructor")
class SetupScreen(act: HomeActivity) : Screen(act) {
    private val col = LinearLayout(act).apply { orientation = VERTICAL }
    private var allDay: TextView? = null

    init {
        // Scrolls only when the choices do not fit, for example with a large text size.
        val scroll = ScrollView(act).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(col, LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))

        col.addView(ui.label(act, 44f, act.getString(R.string.setup), bold = true), LayoutParams(MATCH, WRAP))
        fun s(id: Int) = act.getString(id)
        choice(col, R.string.colour, COLOURS.map { it.first to s(it.second) }, act.prefs.colour) {
            act.prefs.colour = it
            act.restyle()
        }
        choice(col, R.string.font, listOf("lcd" to s(R.string.lcd), "pixel" to s(R.string.pixel), "dot" to s(R.string.dot), "type" to s(R.string.type)), act.prefs.font) {
            act.prefs.font = it
            act.restyle()
        }
        choice(col, R.string.home_layout, listOf("list" to s(R.string.list), "dashboard" to s(R.string.dashboard), "calendar" to s(R.string.calendar)), act.prefs.layout) {
            // Every layout keeps its own blocks, so trying another one loses nothing.
            if (it != act.prefs.layout) {
                act.prefs.put("blocks-" + act.prefs.layout, act.prefs.text("blocks"))
                act.prefs.layout = it
                act.prefs.put("blocks", act.prefs.text("blocks-$it"))
                act.restyle()
            }
        }
        choice(col, R.string.top_bar, listOf("auto" to s(R.string.top_auto), "pixo" to s(R.string.top_pixo), "phone" to s(R.string.top_phone)), act.prefs.topBar) {
            act.prefs.topBar = it
            act.restyle()
        }
        // Two short choices share a row: the size of the top strip, and the size of app icons on home.
        val sizes = listOf("s" to s(R.string.size_s), "m" to s(R.string.size_m), "l" to s(R.string.size_l))
        val pair = LinearLayout(act)
        val left = LinearLayout(act).apply { orientation = VERTICAL }
        val right = LinearLayout(act).apply { orientation = VERTICAL }
        choice(left, R.string.top_size, sizes, act.prefs.text("topSize") ?: "m") {
            act.prefs.put("topSize", it)
            act.restyle()
        }
        choice(right, R.string.icon_size, sizes, act.prefs.text("iconSize") ?: "m") {
            act.prefs.put("iconSize", it)
            act.restyle()
        }
        pair.addView(left, LayoutParams(0, WRAP, 1f))
        pair.addView(right, lp(0, WRAP, 1f, left = 14f))
        col.addView(pair, LayoutParams(MATCH, WRAP))
        choice(col, R.string.clock, listOf("12" to s(R.string.h12), "24" to s(R.string.h24)), if (act.prefs.clock24) "24" else "12") {
            act.prefs.clock24 = it == "24"
            act.restyle()
        }
        col.addView(Space(act), LayoutParams(MATCH, ui.px(14f), 1f))
        col.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        setting(s(R.string.help), s(R.string.help_what)) { act.open(HelpScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.focus), s(if (act.prefs.focusOn) R.string.on else R.string.off)) { act.open(FocusScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.clock_design), s(ClockView.nameOf(act.prefs.clockDesign))) { act.open(ClockScreen(act)) { SetupScreen(act) } }
        val off = act.prefs.movesOff.size
        setting(s(R.string.animations), if (off == 0) s(R.string.on) else if (off == Moves.entries.size) s(R.string.off) else s(R.string.moves_some).format(Moves.entries.size - off, Moves.entries.size)) { act.open(MovesScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.icon_style), s(styleName(act.repo.allStyle))) { act.open(IconsScreen(act)) { SetupScreen(act) } }
        lateinit var suggest: TextView
        suggest = setting(s(R.string.suggest), s(if (act.prefs.suggest) R.string.on else R.string.off)) {
            act.prefs.suggest = !act.prefs.suggest
            suggest.text = s(if (act.prefs.suggest) R.string.on else R.string.off)
        }
        if (Health.possible && Steps.available(act)) {
            allDay = setting(s(R.string.steps_all_day), s(if (Health.allowed(act)) R.string.on else R.string.off)) {
                when {
                    !Blocks.stepsAllowed(act) -> act.ask(Manifest.permission.ACTIVITY_RECOGNITION)
                    !Health.allowed(act) && act.prefs.number("healthAsked") < 2 -> act.askHealth()
                    // To switch it off, or on again after saying no twice: only Health Connect itself can do that.
                    else -> act.start(Intent("android.health.connect.action.HEALTH_HOME_SETTINGS"))
                }
            }
        }
        if (Steps.available(act)) {
            lateinit var distance: TextView
            distance = setting(s(R.string.distance), s(if (act.prefs.showKm) R.string.on else R.string.off)) {
                act.prefs.showKm = !act.prefs.showKm
                distance.text = s(if (act.prefs.showKm) R.string.on else R.string.off)
                act.homeChanged()
            }
        }
        lateinit var gear: TextView
        gear = setting(s(R.string.gear), s(if (act.prefs.showGear) R.string.on else R.string.off)) {
            act.prefs.showGear = !act.prefs.showGear
            gear.text = s(if (act.prefs.showGear) R.string.on else R.string.off)
            if (!act.prefs.showGear) Toast.makeText(act, R.string.gear_off, Toast.LENGTH_LONG).show()
            act.homeChanged()
        }
        setting(s(R.string.edit_home), s(R.string.edit_home_what)) { act.open(EditHomeScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.arrange_apps), s(R.string.arrange_apps_what)) { act.open(EditAppsScreen(act)) { SetupScreen(act) } }
        val open = Logic.parseTasks(act.prefs.text("tasks")).count { !it.done }
        setting(s(R.string.tasks), if (open == 0) "" else s(R.string.tasks_left).format(open)) { act.open(TasksScreen(act)) { SetupScreen(act) } }
        if (Edition.FULL) setting(s(R.string.notification_counts), s(if (NotifyService.allowed(act)) R.string.on else R.string.off)) { act.open(NotifyAccessScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.weather_place), act.prefs.text("placeName") ?: s(R.string.not_set)) { act.open(PlaceScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.wallpaper), "") { act.open(WallScreen(act)) { SetupScreen(act) } }
        if (Edition.FULL && LockService.possible) setting(s(R.string.lock_tap), s(if (LockService.active) R.string.on else R.string.off)) { act.open(LockTapScreen(act)) { SetupScreen(act) } }
        setting(s(R.string.default_launcher), s(if (act.isDefaultLauncher()) R.string.yes else R.string.no)) { act.chooseLauncher() }
        setting(s(R.string.about), AboutScreen.version(act)) { act.open(AboutScreen(act)) { SetupScreen(act) } }
    }

    override fun onPermission() = onShown()

    override fun onShown() {
        allDay?.text = act.getString(if (Health.allowed(act)) R.string.on else R.string.off)
    }

    private fun setting(name: String, value: String, onTap: () -> Unit): TextView {
        val r = row(44f)
        r.addView(ui.label(act, 28f, name), lp(0, WRAP, 1f))
        val shown = ui.label(act, 20f, value, ui.pal.mid)
        r.addView(shown)
        ui.pressable(r)
        r.setOnClickListener { onTap() }
        col.addView(r, LayoutParams(MATCH, WRAP))
        col.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        return shown
    }

    private fun choice(into: LinearLayout, title: Int, options: List<Pair<String, String>>, current: String, pick: (String) -> Unit) {
        into.addView(ui.label(act, 20f, act.getString(title), ui.pal.mid), lp(MATCH, WRAP, top = 11f))
        into.addView(segmented(act, ui, options, current, pick), lp(MATCH, WRAP, top = 6f))
    }
}

/** Pick the city for the weather. The lookup runs only when enter is pressed, not on every key. */
@SuppressLint("ViewConstructor")
class PlaceScreen(act: HomeActivity) : Screen(act) {
    private val results = LinearLayout(act).apply { orientation = VERTICAL }
    private var typed = ""
    /** What to do once Android has asked: "" for nothing, else which location was tapped. */
    private var waiting = ""
    val edit: EditText = input(act.getString(R.string.city_name)) { typed = it.trim() }

    init {
        addView(ui.label(act, 44f, act.getString(R.string.weather_place), bold = true), LayoutParams(MATCH, WRAP))
        val auto = act.prefs.text("placeAuto") == "1" && Where.allowed(act)
        val mine = row(52f)
        mine.addView(ui.label(act, 28f, act.getString(R.string.use_my_location), bold = true), lp(0, WRAP, 1f))
        mine.addView(ui.label(act, 20f, act.getString(if (auto) R.string.on else R.string.off), ui.pal.mid))
        ui.pressable(mine)
        mine.setOnClickListener {
            use(if (Where.exact(act, act.prefs)) "exact" else "rough")
        }
        addView(mine, lp(MATCH, WRAP, top = 8f))
        val kinds = listOf("rough" to act.getString(R.string.location_rough), "exact" to act.getString(R.string.location_exact))
        addView(segmented(act, ui, kinds, if (!auto) "" else if (Where.exact(act, act.prefs)) "exact" else "rough") { use(it) }, lp(MATCH, WRAP, top = 2f))
        addView(Space(act), LayoutParams(MATCH, ui.px(12f)))
        addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        addView(field(edit), lp(MATCH, WRAP, top = 6f))
        addView(scrolling(results), lp(MATCH, 0, 1f, top = 16f)) // the keyboard leaves little room on a small phone
        edit.imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        edit.setOnEditorActionListener { _, _, _ ->
            if (typed.length >= 2) search()
            true
        }
        note(act.getString(R.string.place_hint))
    }

    private fun note(text: String) {
        results.removeAllViews()
        results.addView(ui.label(act, 20f, text, ui.pal.mid).apply {
            maxLines = 8
            setLineSpacing(0f, 1.2f)
        })
    }

    override fun onPermission() {
        val kind = waiting
        waiting = ""
        when {
            kind.isEmpty() -> {}
            !Where.allowed(act) -> note(act.getString(R.string.location_denied))
            // Someone who has the approximate one on and says no to more keeps what they have.
            kind == "exact" && !Where.exactAllowed(act) && act.prefs.text("placeAuto") == "1" -> note(act.getString(R.string.exact_denied))
            else -> locate(kind == "exact" && Where.exactAllowed(act))
        }
    }

    /** One of the two kinds was tapped. Android asks first when it has not allowed that kind yet. */
    private fun use(kind: String) {
        if (if (kind == "exact") Where.exactAllowed(act) else Where.allowed(act)) return locate(kind == "exact")
        waiting = kind
        // The exact one can only be asked for together with the approximate one.
        if (kind == "exact") act.ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        else act.ask(Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    /** Switches on "use my location" and looks the place up now. */
    private fun locate(exact: Boolean) {
        act.prefs.put("placeExact", if (exact) "1" else null)
        note(act.getString(R.string.finding_you))
        act.prefs.put("placeAuto", "1")
        Weather.follow(act, act.prefs, true, fail = {
            act.prefs.put("placeAuto", null)
            note(act.getString(R.string.location_failed))
        }) {
            act.closeScreen()
            act.refreshHome()
        }
    }

    private fun search() {
        note(act.getString(R.string.searching))
        Weather.search(typed) { places ->
            if (places.isNullOrEmpty()) {
                note(act.getString(R.string.no_place))
                return@search
            }
            results.removeAllViews()
            results.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            for (place in places) {
                val r = row(52f)
                r.addView(ui.label(act, 28f, place.name), lp(WRAP, WRAP))
                r.addView(ui.label(act, 20f, place.detail, ui.pal.mid).apply { gravity = Gravity.END }, lp(0, WRAP, 1f, left = 12f))
                ui.pressable(r)
                r.setOnClickListener {
                    act.prefs.put("placeAuto", null) // a city chosen by hand stays put
                    Weather.setPlace(act.prefs, place)
                    act.closeScreen()
                    act.refreshHome()
                }
                results.addView(r, LayoutParams(MATCH, WRAP))
                results.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
            }
        }
    }
}

/** The small menu shown when an app is held. With [paused], a paused app was tapped: it only offers to unpause it. */
@SuppressLint("ViewConstructor")
class AppMenu(private val act: HomeActivity, e: AppEntry, fromHome: Boolean, paused: Boolean = false) : FrameLayout(act) {
    private val inner = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    /** Stays above the keyboard, and comes down with it. */
    fun fit() {
        val side = act.ui.side + act.ui.px(28f)
        inner.setPadding(side, act.ui.px(16f), side, act.ui.px(12f) + act.insetBottom)
    }

    init {
        val ui = act.ui
        setBackgroundColor((ui.pal.ink and 0x00FFFFFF) or 0x66000000)
        contentDescription = act.getString(R.string.close)
        setOnClickListener { act.closeMenu() }
        val panel = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            background = LcdGround(ui)
            isClickable = true
        }
        panel.addView(rule(act, ui.pal.ink), LinearLayout.LayoutParams(MATCH, ui.px(2f)))
        fit()
        val title = ui.label(act, 32f, e.label, bold = true)
        inner.addView(title, LinearLayout.LayoutParams(MATCH, WRAP))
        val onHome = act.prefs.favourites.orEmpty().contains(e.key)
        if (fromHome || paused) inner.addView(ui.label(act, 20f, act.getString(if (paused) R.string.app_paused else R.string.drag_hint), ui.pal.mid), LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = ui.px(4f) })
        var items = 0
        fun item(text: Int, sure: Int? = null, action: () -> Unit) {
            inner.addView(rule(act, ui.pal.line), LinearLayout.LayoutParams(MATCH, ui.px(1f)).apply { topMargin = if (items++ == 0) ui.px(12f) else 0 })
            val t = ui.label(act, 28f, act.getString(text))
            t.gravity = Gravity.CENTER_VERTICAL
            ui.pressable(t)
            var asked = sure == null
            t.setOnClickListener {
                if (!asked && sure != null) {
                    asked = true
                    t.setText(sure)
                    return@setOnClickListener
                }
                act.closeMenu()
                action()
            }
            inner.addView(t, LinearLayout.LayoutParams(MATCH, ui.px(52f)))
        }
        if (!paused) item(if (onHome) R.string.remove_home else R.string.add_home) { act.toggleFavourite(e) }
        if (act.canPause(e) || e.key in act.prefs.pausedApps) {
            val held = e.key in act.prefs.pausedApps
            item(if (held) R.string.unpause_app else R.string.pause_app) { act.setPaused(e, !held) }
        }
        // Only where the icon can be seen.
        if (!paused && (onHome || act.prefs.listIcons)) item(R.string.icon) { act.iconStyle(e) }
        if (paused) {
            // Unpausing is all there is to do here; holding the app gives the whole menu.
        } else if (e.shortcut != null) {
            // It belongs to another app, whose info and "Uninstall" would be the wrong ones here.
            item(R.string.shortcut_remove, R.string.wall_remove_sure) { act.removeShortcut(e) }
        } else {
            item(R.string.app_info) { act.info(e) }
            if (act.canUninstall(e)) item(R.string.uninstall) { act.uninstall(e) }
        }
        panel.addView(inner, LinearLayout.LayoutParams(MATCH, WRAP))
        addView(panel, LayoutParams(MATCH, WRAP, Gravity.BOTTOM))
    }
}
