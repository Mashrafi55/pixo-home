package org.retrolauncher

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** The version, and in plain words what the launcher does with the internet and with each permission. Same facts as PRIVACY.md. */
@SuppressLint("ViewConstructor")
class AboutScreen(act: HomeActivity) : Screen(act) {
    init {
        addView(header(act, ui, R.string.about), LayoutParams(MATCH, WRAP))
        addView(ui.label(act, 22f, act.getString(R.string.about_version, version(act)), ui.pal.mid), lp(MATCH, WRAP, top = 8f))
        val col = LinearLayout(act).apply { orientation = VERTICAL }
        for ((title, text) in PARTS) {
            col.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 14f))
            col.addView(ui.label(act, 26f, act.getString(title), bold = true), lp(MATCH, WRAP, top = 12f))
            col.addView(para(ui.label(act, 21f, act.getString(text))).apply { maxLines = 30 }, lp(MATCH, WRAP, top = 6f))
        }
        val scroll = ScrollView(act).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
        }
        scroll.addView(col, LayoutParams(MATCH, WRAP))
        addView(scroll, LayoutParams(MATCH, 0, 1f))
    }

    companion object {
        private val PARTS = listOf(
            R.string.about_data to R.string.about_data_text,
            R.string.about_net to R.string.about_net_text,
            R.string.about_ask to if (Edition.FULL) R.string.about_ask_text else R.string.about_ask_light,
            R.string.about_licence to R.string.about_licence_text,
        )

        fun version(ctx: Context): String = ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName.orEmpty()
    }
}
