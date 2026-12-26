package org.retrolauncher

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** Android opens this from its own health permission page: why Pixo Home reads steps, in plain words. */
class PrivacyActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = Ui(this, Prefs(this))
        val text = para(ui.label(this, 22f, getString(R.string.health_why))).apply { maxLines = 40 }
        val pad = ui.px(24f)
        setContentView(ScrollView(this).apply {
            background = LcdGround(ui)
            fitsSystemWindows = true
            addView(text.apply { setPadding(pad, pad, pad, pad) })
        })
    }
}
