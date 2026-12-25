package org.retrolauncher

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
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

/** Says what the permission is for before sending anyone to Android's warning. */
@SuppressLint("ViewConstructor")
class LockTapScreen(act: HomeActivity) : Screen(act) {
    private val state = ui.label(act, 20f, color = ui.pal.mid)
    private val button = ui.label(act, 28f, bold = true)
    private val find = ui.label(act, 20f, act.getString(R.string.lock_find), ui.pal.mid)

    init {
        val head = row(52f)
        head.addView(ui.label(act, 40f, act.getString(R.string.lock_tap), bold = true), lp(0, WRAP, 1f))
        head.addView(state)
        addView(head, LayoutParams(MATCH, WRAP))
        addView(para(ui.label(act, 22f, act.getString(R.string.lock_note))), lp(MATCH, WRAP, top = 10f))
        addView(rule(act, ui.pal.line), lp(MATCH, ui.px(1f), top = 18f))
        val r = row(56f)
        r.addView(button)
        ui.pressable(r)
        r.setOnClickListener {
            if (LockService.active) {
                LockService.turnOff()
                onShown()
            } else act.start(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        addView(r, LayoutParams(MATCH, WRAP))
        addView(rule(act, ui.pal.line), LayoutParams(MATCH, ui.px(1f)))
        addView(para(find), lp(MATCH, WRAP, top = 14f))
        onShown()
    }

    /** Also runs on the way back from Android's settings. */
    override fun onShown() {
        val on = LockService.active
        state.setText(if (on) R.string.on else R.string.off)
        button.setText(if (on) R.string.lock_turn_off else R.string.lock_turn_on)
        find.visibility = if (on) View.GONE else View.VISIBLE
    }
}

fun para(t: TextView) = t.apply {
    maxLines = 9
    setLineSpacing(0f, 1.15f)
}
