package org.retrolauncher

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT as MATCH
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT as WRAP
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * Every animation in the launcher. A new one only needs a line here: it then has its own switch in Setup,
 * and starts switched on. Ask [Prefs.moves] before moving anything. [key] is saved, so it never changes.
 * Small pictures on home take turns: one moves at step [first], and again after [every] steps of [Beat]. Pictures that
 * move at the same time share their redraws, so a new one costs least during another one's turn.
 */
enum class Moves(val key: String, val title: Int, val about: Int, val sample: String, val first: Int = 0, val every: Int = 22) {
    WEATHER("weather", R.string.move_weather, R.string.move_weather_what, "showers", 0, 11),
    CUP("cup", R.string.move_cup, R.string.move_cup_what, "cup", 34, 44),
    CAT("cat", R.string.move_cat, R.string.move_cat_what, "catawake", 10, 44),
    MUSIC("music", R.string.move_music, R.string.move_music_what, "bars"),
    CLOCK("clock", R.string.move_clock, R.string.move_clock_what, "watch"),
    SCREENS("screens", R.string.move_screens, R.string.move_screens_what, "slide");

    companion object {
        /** The switched-off ones, from what was [saved]. Before there was a list, one switch [old] was for the pictures on home. */
        fun off(saved: String?, old: Boolean): Set<Moves> = when {
            saved != null -> saved.split(',').mapNotNull { k -> entries.firstOrNull { it.key == k } }.toSet()
            old -> emptySet()
            else -> setOf(WEATHER, CUP, CAT)
        }
    }
}

/** Setup > Animations: a switch for all of them, and one for each, with a sample that moves while it is on. */
@SuppressLint("ViewConstructor")
class MovesScreen(act: HomeActivity) : Screen(act) {
    private val rows = LinearLayout(act).apply { orientation = VERTICAL }
    private val shown = ArrayList<() -> Unit>()

    init {
        addView(header(act, ui, R.string.animations), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.animations_note), lp(MATCH, WRAP, top = 8f))
        addView(rule(act, ui.pal.ink), lp(MATCH, ui.px(2f), top = 12f))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(rows, LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        line(null, act.getString(R.string.move_all), null, { act.prefs.movesOff.size < Moves.entries.size }) { on ->
            act.prefs.movesOff = if (on) emptySet() else Moves.entries.toSet()
        }
        for (m in Moves.entries) line(m.sample, act.getString(m.title), act.getString(m.about), { act.prefs.moves(m) }) { on ->
            act.prefs.movesOff = if (on) act.prefs.movesOff - m else act.prefs.movesOff + m
        }
    }

    private fun line(sample: String?, title: String, about: String?, isOn: () -> Boolean, set: (Boolean) -> Unit) {
        val r = row(if (sample == null) 52f else 62f)
        val picture = sample?.let { IconView(act, ui, Math.round(36f * ui.s / 24) * 24 / ui.s) }
        if (picture != null) r.addView(picture)
        val words = LinearLayout(act).apply { orientation = VERTICAL }
        words.addView(ui.label(act, 28f, title, bold = sample == null), LayoutParams(MATCH, WRAP))
        if (about != null) words.addView(ui.label(act, 19f, about, ui.pal.mid), LayoutParams(MATCH, WRAP))
        r.gravity = Gravity.CENTER_VERTICAL
        r.addView(words, lp(0, WRAP, 1f, left = if (picture == null) 0f else 14f))
        val switch = plainSwitch()
        r.addView(switch)
        val show = {
            val on = isOn()
            switch.on = on
            r.contentDescription = title + ", " + act.getString(if (on) R.string.on else R.string.off)
            if (sample != null) if (on) picture?.play(sample) else picture?.still(sample)
        }
        show()
        shown.add(show)
        ui.pressable(r)
        r.setOnClickListener {
            set(!isOn())
            act.homeChanged()
            for (s in shown) s()
        }
        rows.addView(r, LayoutParams(MATCH, WRAP))
        rows.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }
}
