package org.retrolauncher

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT as MATCH
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT as WRAP
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Space

/**
 * Every animation in the launcher. A new one only needs a line here: it then has its own switch in Setup,
 * and starts switched on. Ask [Prefs.moves] before moving anything. [key] is saved, so it never changes.
 * A small picture on home moves at step [first], and again after [every] steps of [Beat]. What costs battery is each time
 * the screen is drawn, however much of it changes: so the pictures move together, and then home is still for a moment.
 * The sun goes with the cat, then with the cup. A new picture should join one of these turns.
 */
enum class Moves(val key: String, val title: Int, val about: Int, val sample: String, val first: Int = 0, val every: Int = 22) {
    WEATHER("weather", R.string.move_weather, R.string.move_weather_what, "showers", 0, 22),
    CUP("cup", R.string.move_cup, R.string.move_cup_what, "cup", 22, 44),
    CAT("cat", R.string.move_cat, R.string.move_cat_what, "catfly", 0, 44),
    MUSIC("music", R.string.move_music, R.string.move_music_what, "tape"),
    DANCE("dance", R.string.move_dance, R.string.move_dance_what, Cat.DANCE),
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
        line(null, act.getString(R.string.saver_moves), act.getString(R.string.saver_moves_what), { act.prefs.saverMoves }) { on ->
            act.prefs.saverMoves = on
            Beat.check(act)
        }
        for (m in Moves.entries) if (m == Moves.CAT) catLine() else line(if (m == Moves.MUSIC) ({ act.prefs.musicLook }) else ({ m.sample }), act.getString(m.title), act.getString(m.about), { act.prefs.moves(m) }) { on ->
            act.prefs.movesOff = if (on) act.prefs.movesOff - m else act.prefs.movesOff + m
        }.also { if (m == Moves.MUSIC) musicLooks(it) }
    }

    /** Under the music line: which of the two pictures. */
    private fun musicLooks(at: Int) {
        val box = LinearLayout(act).apply { setPadding(0, 0, 0, ui.px(12f)) }
        fun build() {
            box.removeAllViews()
            box.addView(segmented(act, ui, listOf("tape" to act.getString(R.string.music_tape), "bars" to act.getString(R.string.music_bars)), act.prefs.musicLook) {
                act.prefs.musicLook = it
                act.homeChanged()
                build()
                for (s in shown) s()
            }, LayoutParams(MATCH, WRAP))
        }
        build()
        rows.addView(box, at, lp(MATCH, WRAP, top = 2f))
    }

    /** The cat has more to choose, so its line opens a page. */
    private fun catLine() {
        val r = row(62f)
        val picture = IconView(act, ui, Math.round(36f * ui.s / 24) * 24 / ui.s)
        r.addView(picture)
        val words = LinearLayout(act).apply { orientation = VERTICAL }
        words.addView(ui.label(act, 28f, act.getString(R.string.move_cat)), LayoutParams(MATCH, WRAP))
        words.addView(ui.label(act, 19f, act.getString(R.string.move_cat_what), ui.pal.mid).apply { maxLines = 2 }, LayoutParams(MATCH, WRAP))
        r.addView(words, lp(0, WRAP, 1f, left = 14f))
        val state = ui.label(act, 20f, "", ui.pal.mid)
        r.addView(state)
        val sample = act.prefs.catShows.takeIf { it != Cat.ALL } ?: Moves.CAT.sample
        val show = {
            val on = act.prefs.catHome && act.prefs.moves(Moves.CAT)
            state.text = act.getString(if (on) R.string.on else R.string.off) + " >"
            if (on) picture.play(sample) else picture.still(sample)
        }
        show()
        shown.add(show)
        ui.pressable(r)
        r.setOnClickListener { act.open(CatScreen(act)) { MovesScreen(act) } }
        rows.addView(r, LayoutParams(MATCH, WRAP))
        rows.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }

    /** Returns where the thin line under it is. */
    private fun line(sample: (() -> String)?, title: String, about: String?, isOn: () -> Boolean, set: (Boolean) -> Unit): Int {
        val r = row(if (sample == null && about == null) 52f else 62f)
        val picture = sample?.let { IconView(act, ui, Math.round(36f * ui.s / 24) * 24 / ui.s) }
        if (picture != null) r.addView(picture)
        val words = LinearLayout(act).apply { orientation = VERTICAL }
        words.addView(ui.label(act, 28f, title, bold = sample == null), LayoutParams(MATCH, WRAP))
        if (about != null) words.addView(ui.label(act, 19f, about, ui.pal.mid).apply { maxLines = 2 }, LayoutParams(MATCH, WRAP))
        r.gravity = Gravity.CENTER_VERTICAL
        r.addView(words, lp(0, WRAP, 1f, left = if (picture == null) 0f else 14f))
        val switch = plainSwitch()
        r.addView(switch)
        val show = {
            val on = isOn()
            switch.on = on
            r.contentDescription = title + ", " + act.getString(if (on) R.string.on else R.string.off)
            if (sample != null) if (on) picture?.play(sample()) else picture?.still(sample())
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
        return rows.childCount - 1
    }
}

fun catName(does: String): Int = when (does) {
    "catsleep" -> R.string.cat_sleep
    "catyawn" -> R.string.cat_yawn
    "catfly" -> R.string.cat_fly
    "catplay" -> R.string.cat_play
    "cathappy" -> R.string.cat_happy
    Cat.WALK -> R.string.cat_walk
    Cat.STORY -> R.string.cat_story
    Cat.DANCE -> R.string.cat_dance
    Cat.TUNE -> R.string.cat_tune
    else -> R.string.cat_all
}

/** Setup > Animations > Cat: whether it moves, and whether it does everything or always the same thing. */
@SuppressLint("ViewConstructor")
class CatScreen(act: HomeActivity) : Screen(act) {
    private val rows = LinearLayout(act).apply { orientation = VERTICAL }

    init {
        addView(header(act, ui, R.string.move_cat), LayoutParams(MATCH, WRAP))
        addView(note(act, ui, R.string.cat_note), lp(MATCH, WRAP, top = 8f))
        addView(rule(act, ui.pal.ink), lp(MATCH, ui.px(2f), top = 12f))
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(rows, LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))
        build()
    }

    private fun build() {
        rows.removeAllViews()
        val there = act.prefs.catHome
        line(null, act.getString(R.string.cat_home), act.getString(R.string.cat_home_what), plainSwitch().apply { on = there }, act.getString(if (there) R.string.on else R.string.off)) {
            act.prefs.catHome = !there
        }
        if (!there) return // nothing more to choose for a cat that is not there
        val on = act.prefs.moves(Moves.CAT)
        val switch = plainSwitch().apply { this.on = on }
        line(null, act.getString(R.string.cat_moves), act.getString(R.string.cat_moves_what), switch, act.getString(if (on) R.string.on else R.string.off)) {
            act.prefs.movesOff = if (on) act.prefs.movesOff + Moves.CAT else act.prefs.movesOff - Moves.CAT
        }
        for (choice in listOf(Cat.ALL, Cat.STORY) + Cat.CHOICES) {
            val picked = act.prefs.catShows == choice
            val mark = IconView(act, ui, 20f).apply { if (picked) set("check", "") else visibility = INVISIBLE }
            line(if (choice == Cat.ALL) "catfly" else choice, act.getString(catName(choice)), when (choice) { Cat.ALL -> act.getString(R.string.cat_all_what); Cat.STORY -> act.getString(R.string.cat_story_what); else -> null }, mark, if (picked) act.getString(R.string.on) else "") {
                act.prefs.catShows = choice
            }
        }
        val place = "catAt-" + act.prefs.layout
        if ((act.prefs.text(place) ?: Pet.STEPS) != Pet.STEPS) line(null, act.getString(R.string.cat_back), act.getString(R.string.cat_back_what), Space(act), "") { act.prefs.put(place, null) }
    }

    private fun line(sample: String?, title: String, about: String?, end: View, says: String, onTap: () -> Unit) {
        val r = row(62f)
        if (sample != null) r.addView(IconView(act, ui, Math.round(44f * ui.s / 24) * 24 / ui.s).apply {
            if (act.prefs.moves(Moves.CAT)) play(sample) else still(sample)
        })
        val words = LinearLayout(act).apply { orientation = VERTICAL }
        words.addView(ui.label(act, 28f, title, bold = sample == null), LayoutParams(MATCH, WRAP))
        if (about != null) words.addView(ui.label(act, 19f, about, ui.pal.mid).apply { maxLines = 2 }, LayoutParams(MATCH, WRAP))
        r.addView(words, lp(0, WRAP, 1f, left = if (sample == null) 0f else 14f))
        r.addView(end)
        r.contentDescription = if (says.isEmpty()) title else "$title, $says"
        ui.pressable(r)
        r.setOnClickListener {
            onTap()
            act.homeChanged()
            build()
        }
        rows.addView(r, LayoutParams(MATCH, WRAP))
        rows.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
    }
}
