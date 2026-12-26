package org.retrolauncher

import android.annotation.SuppressLint
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Switch Focus on or off, and pick the apps it pauses. */
@SuppressLint("ViewConstructor")
class FocusScreen(act: HomeActivity) : Screen(act) {
    private var picked = act.prefs.focusApps
    /** Picked when the screen opened. These lead the list; later taps never make a row jump. */
    private val leading = picked.toSet()
    private var apps = sorted()
    private val list = ListView(act)

    private val adapter = object : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val r = convertView as? LinearLayout ?: row(48f).also {
                it.addView(ui.label(act, 28f), lp(0, WRAP, 1f))
                it.addView(plainSwitch())
            }
            val e = apps[position]
            (r.getChildAt(0) as TextView).text = e.label
            (r.getChildAt(1) as SwitchView).on = e.key in picked
            return r
        }
    }

    init {
        addView(header(act, ui, R.string.focus), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.focus_note), lp(MATCH, WRAP, top = 8f))
        addView(rule(act, ui.pal.ink), lp(MATCH, ui.px(2f), top = 12f))
        option(R.string.focus_on, act.prefs.focusOn, true) { act.setFocus(it) }
        option(R.string.focus_code, act.prefs.focusCode, false) { act.prefs.focusCode = it }
        addView(ui.label(act, 20f, act.getString(R.string.focus_apps), ui.pal.mid), lp(MATCH, WRAP, top = 14f))
        list.divider = null
        list.dividerHeight = 0
        list.isVerticalScrollBarEnabled = false
        list.selector = android.graphics.drawable.ColorDrawable(ui.pal.ghost)
        list.cacheColorHint = 0
        list.adapter = adapter
        list.setOnItemClickListener { _, _, position, _ ->
            val key = apps[position].key
            picked = if (key in picked) picked - key else picked + key
            act.prefs.focusApps = picked
            act.homeChanged()
            adapter.notifyDataSetChanged()
        }
        addView(list, lp(MATCH, 0, 1f, top = 4f))
    }

    /** Picked apps first, then the rest from A to Z. Calls and texts are left out: they always open. */
    private fun sorted(): List<AppEntry> =
        act.repo.apps.filter { it.component.packageName !in act.repo.essential }.sortedBy { if (it.key in leading) 0 else 1 }

    private fun option(name: Int, start: Boolean, big: Boolean, change: (Boolean) -> Unit) {
        val r = row(if (big) 58f else 50f)
        r.addView(ui.label(act, if (big) 32f else 28f, act.getString(name), bold = big), lp(0, WRAP, 1f))
        val sw = plainSwitch()
        sw.on = start
        r.addView(sw)
        ui.pressable(r)
        r.setOnClickListener {
            sw.on = !sw.on
            change(sw.on)
        }
        addView(r, LayoutParams(MATCH, WRAP))
        addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }

    override fun onApps() {
        picked = act.prefs.focusApps
        apps = sorted()
        adapter.notifyDataSetChanged()
    }
}

/** Setup > Distance walked: show it or not, and the height it is worked out from. */
@SuppressLint("ViewConstructor")
class DistanceScreen(act: HomeActivity) : Screen(act) {
    private val height = ui.label(act, 32f, bold = true)
    private val feet = Logic.usesFeet(countryOf(act))

    init {
        addView(header(act, ui, R.string.distance), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.distance_note).apply { maxLines = Int.MAX_VALUE }, lp(MATCH, WRAP, top = 8f))
        addView(rule(act, ui.pal.ink), lp(MATCH, ui.px(2f), top = 12f))
        val r = row(58f)
        r.addView(ui.label(act, 28f, act.getString(R.string.distance_show)), lp(0, WRAP, 1f))
        val sw = plainSwitch()
        sw.on = act.prefs.showKm
        r.addView(sw)
        ui.pressable(r)
        r.setOnClickListener {
            sw.on = !sw.on
            act.prefs.showKm = sw.on
            act.homeChanged()
        }
        addView(r, LayoutParams(MATCH, WRAP))
        addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        // On a line of its own, so that "5 ft 10 in" fits in every font.
        addView(ui.label(act, 20f, act.getString(R.string.your_height), ui.pal.mid), lp(MATCH, WRAP, top = 14f))
        val h = row(64f)
        h.addView(step("\u2212", R.string.shorter, -1), LayoutParams(ui.px(48f), ui.px(48f)))
        height.gravity = Gravity.CENTER
        h.addView(height, LayoutParams(0, WRAP, 1f))
        h.addView(step("+", R.string.taller, 1), LayoutParams(ui.px(48f), ui.px(48f)))
        addView(h, LayoutParams(MATCH, WRAP))
        addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        show()
    }

    private fun show() {
        val cm = act.prefs.heightCm
        height.text = if (feet) Logic.feet(cm).let { (f, i) -> act.getString(R.string.height_feet, f, i) } else act.getString(R.string.height_cm, cm)
    }

    /** One inch or centimetre a tap; it keeps going while it is held. */
    private fun step(sign: String, says: Int, by: Int): TextView = ui.label(act, 32f, sign, bold = true).apply {
        gravity = Gravity.CENTER
        contentDescription = act.getString(says)
        background = GradientDrawable().apply {
            setColor(0)
            setStroke(ui.px(2f), ui.pal.ink)
        }
        isFocusable = true
        fun go() {
            act.prefs.heightCm = Logic.taller(act.prefs.heightCm, by, feet)
            act.homeChanged()
            show()
        }
        setOnClickListener { go() }
        setOnLongClickListener {
            post(object : Runnable {
                override fun run() {
                    if (!isPressed || !isAttachedToWindow) return
                    go()
                    postDelayed(this, 80)
                }
            })
            true
        }
    }
}

/** Shown instead of an app that Focus pauses. The app opens once the code on the screen has been typed. */
@SuppressLint("ViewConstructor")
class PausedScreen(act: HomeActivity, private val e: AppEntry) : Screen(act) {
    private var code = Logic.newCode()
    private val icon = IconView(act, ui, 48f)
    private val shown: TextView = ui.label(act, 60f, bold = true)
    private val hint = ui.label(act, 20f, act.getString(R.string.paused_type), ui.pal.mid)

    /** Null when Focus is set to open without a code. */
    val edit: EditText? = if (act.prefs.focusCode) input(act.getString(R.string.paused_hint)) { typed(it) } else null

    init {
        val head = row(56f)
        act.repo.prepare(listOf(e)) // it may never have been drawn yet
        icon.show(act.repo, e)
        head.addView(icon)
        val names = LinearLayout(act).apply { orientation = VERTICAL }
        names.addView(ui.label(act, 32f, e.label, bold = true), LayoutParams(MATCH, WRAP))
        names.addView(ui.label(act, 20f, act.getString(R.string.paused_by_focus), ui.pal.mid), lp(MATCH, WRAP, top = 4f))
        head.addView(names, lp(0, WRAP, 1f, left = 16f))
        addView(head, lp(MATCH, WRAP, top = 8f))

        if (edit != null) {
            hint.maxLines = 2
            addView(hint, lp(MATCH, WRAP, top = 24f))
            shown.gravity = Gravity.CENTER
            shown.background = GradientDrawable().apply {
                setColor(0)
                setStroke(ui.px(2f), ui.pal.ink)
            }
            shown.setPadding(0, ui.px(12f), 0, ui.px(12f))
            addView(shown, lp(MATCH, WRAP, top = 10f))
            edit.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            edit.typeface = ui.regular // changing the input type resets it
            edit.setOnEditorActionListener { _, _, _ -> true } // checked by itself once complete
            addView(edit, lp(MATCH, ui.px(52f), top = 14f))
            addView(rule(act, ui.pal.ink), LayoutParams(MATCH, ui.px(2f)))
            showCode()
        } else {
            addView(button(R.string.paused_open, false) { act.openAnyway(e) }, lp(MATCH, ui.px(52f), top = 28f))
        }
        addView(button(R.string.not_now, true) { act.closeScreen() }, lp(MATCH, ui.px(52f), top = 14f))
    }

    override fun onIcons() = icon.show(act.repo, e)

    private fun showCode() {
        shown.text = code.chunked(Logic.CODE_LENGTH / 2).joinToString(" ")
    }

    private fun typed(text: String) {
        val clean = Logic.cleanCode(text)
        if (clean.length < code.length) return
        if (clean == code) {
            act.openAnyway(e)
            return
        }
        code = Logic.newCode()
        showCode()
        hint.text = act.getString(R.string.paused_wrong)
        edit?.setText("")
    }

    private fun button(text: Int, filled: Boolean, onTap: () -> Unit): TextView =
        ui.label(act, 26f, act.getString(text), if (filled) ui.pal.ground else ui.pal.ink, bold = true).apply {
            gravity = Gravity.CENTER
            if (filled) setBackgroundColor(ui.pal.ink) else background = GradientDrawable().apply {
                setColor(0)
                setStroke(ui.px(2f), ui.pal.ink)
            }
            isFocusable = true
            setOnClickListener { onTap() }
        }
}
