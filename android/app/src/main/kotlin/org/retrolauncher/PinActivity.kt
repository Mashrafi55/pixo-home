package org.retrolauncher

import android.app.Activity
import android.content.pm.LauncherApps
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * "Add to Home screen" in a browser or another app. Android opens this small panel over that app;
 * nothing is added without a tap on Add.
 */
class PinActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val request = try {
            getSystemService(LauncherApps::class.java).getPinItemRequest(intent)
                ?.takeIf { it.isValid && it.requestType == LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT }
        } catch (e: RuntimeException) {
            null
        }
        val info = request?.shortcutInfo ?: return finish()
        val ui = Ui(this, Prefs(this))
        val repo = AppRepo.get(this)
        val e = repo.entry(info)

        val root = FrameLayout(this)
        // Taps do nothing while another app draws over this panel, so nobody can be tricked into tapping Add.
        root.filterTouchesWhenObscured = true
        root.setBackgroundColor((ui.pal.ink and 0x00FFFFFF) or 0x66000000)
        root.setOnClickListener { finish() }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = LcdGround(ui)
            isClickable = true
        }
        fun margins(h: Int, top: Float) = LinearLayout.LayoutParams(MATCH_PARENT, h).apply { topMargin = ui.px(top) }

        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val icon = IconView(this, ui, 56f).apply { set(null, e.label) }
        head.addView(icon)
        val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        words.addView(ui.label(this, 28f, getString(R.string.shortcut_add, e.label), bold = true).apply { maxLines = 3 })
        words.addView(ui.label(this, 20f, getString(R.string.shortcut_from, from(info.`package`)), ui.pal.mid).apply { maxLines = 4 }, margins(WRAP_CONTENT, 6f))
        head.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = ui.px(16f) })
        panel.addView(head)

        fun button(text: Int, filled: Boolean, tap: () -> Unit): TextView =
            ui.label(this, 26f, getString(text), if (filled) ui.pal.ground else ui.pal.ink, bold = true).apply {
                gravity = Gravity.CENTER
                if (filled) setBackgroundColor(ui.pal.ink) else background = GradientDrawable().apply {
                    setColor(0)
                    setStroke(ui.px(2f), ui.pal.ink)
                }
                isFocusable = true
                setOnClickListener { tap() }
            }
        panel.addView(button(R.string.shortcut_yes, true) {
            val added = try {
                request.isValid && request.accept()
            } catch (ex: RuntimeException) {
                false
            }
            if (added) repo.load()
            Toast.makeText(this, if (added) getString(R.string.shortcut_added, e.label) else getString(R.string.shortcut_failed), Toast.LENGTH_SHORT).show()
            finish()
        }, margins(ui.px(52f), 20f))
        panel.addView(button(R.string.not_now, false) { finish() }, margins(ui.px(52f), 12f))

        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM))
        val side = ui.side + ui.px(28f)
        panel.setPadding(side, ui.px(22f), side, ui.px(22f))
        root.setOnApplyWindowInsetsListener { _, wi ->
            @Suppress("DEPRECATION")
            panel.setPadding(side, ui.px(22f), side, ui.px(22f) + wi.systemWindowInsetBottom)
            wi
        }
        setContentView(root)
        repo.previews(e) { drawings -> drawings[repo.allStyle]?.let { icon.setRows(it, e.label) } }
    }

    /** The name of the app that asked. */
    private fun from(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: android.content.pm.PackageManager.NameNotFoundException) {
        pkg
    }
}
