package org.retrolauncher

import android.annotation.SuppressLint
import android.content.Context
import android.view.ViewGroup

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** The version, and in plain words what the launcher does with the internet and with each permission. Same facts as PRIVACY.md. */
@SuppressLint("ViewConstructor")
class AboutScreen(act: HomeActivity) : Screen(act) {
    init {
        addView(header(act, ui, R.string.about), LayoutParams(MATCH, WRAP))
        addView(ui.label(act, 22f, act.getString(R.string.about_version, version(act)), ui.pal.mid).apply { maxLines = 2 }, lp(MATCH, WRAP, top = 8f))
        parts(PARTS)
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

/** What can be tapped, held and dragged, in a few short lines each. Everything that no other page explains is here. */
@SuppressLint("ViewConstructor")
class HelpScreen(act: HomeActivity) : Screen(act) {
    init {
        addView(header(act, ui, R.string.help), LayoutParams(MATCH, WRAP))
        parts(
            listOfNotNull(
                R.string.help_find to R.string.help_find_text,
                R.string.help_apps to R.string.help_apps_text,
                R.string.help_home to R.string.help_home_text,
                R.string.move_cat to R.string.help_cat_text,
                R.string.help_music to if (Edition.FULL) R.string.help_music_full else R.string.help_music_text,
                if (Edition.FULL) R.string.notifications to R.string.help_notes_text else null,
                if (Edition.FULL && LockService.possible) R.string.lock_tap to R.string.help_lock_text else null,
                R.string.distance to R.string.help_distance_text,
                R.string.top_bar to R.string.help_bar_text,
                R.string.help_web to R.string.help_web_text,
            ),
        )
    }
}
