package org.retrolauncher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/**
 * Presses "lock" when home is double tapped, and lets the launcher's strip lie over Android's bar while a chat
 * bubble is open. Exists only while switched on in Android's Accessibility settings. */
class LockService : AccessibilityService() {
    override fun onServiceConnected() {
        on = this
        onSwitch?.invoke()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        on = null
        onSwitch?.invoke()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        on = null
        onSwitch?.invoke()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    companion object {
        @SuppressLint("StaticFieldLeak") // cleared when Android stops the service
        private var on: LockService? = null
        /** Locking this way, with fingerprint still working after, came with Android 9. */
        val possible = Build.VERSION.SDK_INT >= 28
        val active: Boolean get() = on != null

        fun lock() {
            if (Build.VERSION.SDK_INT >= 28) on?.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }

        /** Called when Android starts the service, or stops it, which also takes its windows away. */
        var onSwitch: (() -> Unit)? = null

        /** Lays [v] over Android's own status bar. False if that is not possible now. */
        fun cover(v: View, height: Int): Boolean {
            val s = on ?: return false
            val p = WindowManager.LayoutParams(
                MATCH, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.OPAQUE,
            )
            p.gravity = Gravity.TOP
            p.windowAnimations = 0
            if (Build.VERSION.SDK_INT >= 28) p.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            if (Build.VERSION.SDK_INT >= 30) p.fitInsetsTypes = 0
            return try {
                (s.getSystemService(WINDOW_SERVICE) as WindowManager).addView(v, p)
                holder = s
                true
            } catch (e: RuntimeException) {
                false
            }
        }

        /** Android's bar turned out to have another height than when [v] was laid over it. */
        fun resize(v: View, height: Int) {
            val p = v.layoutParams as? WindowManager.LayoutParams ?: return
            if (p.height == height) return
            p.height = height
            try {
                (holder?.getSystemService(WINDOW_SERVICE) as? WindowManager)?.updateViewLayout(v, p)
            } catch (e: RuntimeException) {
            }
        }

        @SuppressLint("StaticFieldLeak") // cleared by uncover
        private var holder: LockService? = null

        fun uncover(v: View) {
            try {
                (holder?.getSystemService(WINDOW_SERVICE) as? WindowManager)?.removeViewImmediate(v)
            } catch (e: RuntimeException) {
            }
            holder = null
        }

        fun turnOff() {
            on?.disableSelf()
            on = null
        }
    }
}

/** Says what a permission is for before sending anyone to Android's own page, where it can be switched on or off. */
@SuppressLint("ViewConstructor")
abstract class AccessScreen(act: HomeActivity, title: Int, note: Int, private val help: Int) : Screen(act) {
    private val state = ui.label(act, 20f, color = ui.pal.mid)
    private val button = ui.label(act, 28f, bold = true)
    private val find = ui.label(act, 20f, color = ui.pal.mid)
    /** What to do when Android refuses, which it does on Android 13 and newer for apps from outside the Play Store. */
    private val blocked = LinearLayout(act).apply { orientation = VERTICAL }

    init {
        val col = LinearLayout(act).apply { orientation = VERTICAL }
        val head = row(52f)
        head.addView(ui.label(act, 40f, act.getString(title), bold = true).also { fitTogether(it) }, lp(0, WRAP, 1f))
        head.addView(state)
        col.addView(head, LayoutParams(MATCH, WRAP))
        col.addView(para(ui.label(act, 22f, act.getString(note))), lp(MATCH, WRAP, top = 10f))
        col.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 18f))
        val r = row(56f)
        r.addView(button)
        ui.pressable(r)
        r.setOnClickListener { tapped() }
        col.addView(r, LayoutParams(MATCH, WRAP))
        col.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        col.addView(para(find), lp(MATCH, WRAP, top = 14f))
        if (Build.VERSION.SDK_INT >= 33) {
            val info = row(56f)
            info.addView(ui.label(act, 28f, act.getString(R.string.open_app_info), bold = true))
            ui.pressable(info)
            info.setOnClickListener { act.start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", act.packageName, null))) }
            blocked.addView(para(ui.label(act, 20f, act.getString(R.string.access_blocked), ui.pal.mid)), lp(MATCH, WRAP, top = 14f))
            blocked.addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 14f))
            blocked.addView(info, LayoutParams(MATCH, WRAP))
            blocked.addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        }
        col.addView(blocked, LayoutParams(MATCH, WRAP))
        addView(scrolling(col), LayoutParams(MATCH, 0, 1f)) // with a large text size it is longer than the screen
    }

    protected abstract fun isOn(): Boolean
    protected abstract fun turnOffText(): Int
    protected abstract fun tapped()

    /** Also runs on the way back from Android's settings. */
    override fun onShown() {
        val on = isOn()
        state.setText(if (on) R.string.on else R.string.off)
        button.setText(if (on) turnOffText() else R.string.lock_turn_on)
        find.setText(help)
        find.visibility = if (on) View.GONE else View.VISIBLE
        blocked.visibility = if (on) View.GONE else View.VISIBLE
    }
}

@SuppressLint("ViewConstructor")
class LockTapScreen(act: HomeActivity) : AccessScreen(act, R.string.lock_tap, R.string.lock_note, R.string.lock_find) {
    init { onShown() }

    override fun isOn() = LockService.active
    override fun turnOffText() = R.string.lock_turn_off
    override fun tapped() {
        if (LockService.active) {
            LockService.turnOff()
            onShown()
        } else act.start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
}

@SuppressLint("ViewConstructor")
class NotifyAccessScreen(act: HomeActivity) : AccessScreen(act, R.string.notification_counts, R.string.notify_note, R.string.notify_find) {
    init { onShown() }

    override fun isOn() = NotifyService.allowed(act)
    override fun turnOffText() = R.string.notify_turn_off // only Android's own page can take it away
    override fun tapped() {
        val own = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(act, NotifyService::class.java).flattenToString())
        val all = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
        // Straight to Pixo's own switch where Android has such a page (11 and newer), otherwise the list of apps.
        act.startFirst(if (Build.VERSION.SDK_INT >= 30) listOf(own, all) else listOf(all))
    }
}

fun para(t: TextView) = t.apply {
    maxLines = 30
    setLineSpacing(0f, 1.15f)
}
