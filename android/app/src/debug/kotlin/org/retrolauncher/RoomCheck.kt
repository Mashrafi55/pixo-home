package org.retrolauncher

import android.util.Log
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup

/**
 * The bar with the buttons goes away and comes back while apps are switched. Home must then look exactly as if it had
 * been laid out for the first time: this measures it at many heights in both ways and logs every difference.
 */
class RoomCheck(private val a: HomeActivity) {
    private val home = field(HomeActivity::class.java, "home").get(a) as HomeScreen

    private fun field(c: Class<*>, name: String) = c.getDeclaredField(name).apply { isAccessible = true }

    private fun all(v: View) {
        v.forceLayout()
        if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i))
    }

    private fun measure(h: Int): String {
        home.forceLayout()
        home.measure(MeasureSpec.makeMeasureSpec(home.width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        home.layout(home.left, home.top, home.right, home.top + h) // without this, Android would measure everything anew next time
        val column = field(HomeScreen::class.java, "column").get(home) as ViewGroup
        val more = (field(HomeScreen::class.java, "moreBox").get(home) as View).measuredHeight
        return "more $more, blocks " + (0 until column.childCount).map { column.getChildAt(it).measuredHeight }
    }

    fun run() {
        var bad = 0
        var n = 0
        val bar = a.ui.px(48f)
        val full = home.height
        for (h in full downTo full * 6 / 10 step 5) {
            all(home)
            val fresh = measure(h)
            measure(h + bar)
            val back = measure(h)
            n++
            if (fresh != back && bad++ < 4) Log.i("RoomCheck", "at $h: $fresh | after the bar: $back")
        }
        Log.i("RoomCheck", "END $n heights, $bad different")
        all(home)
        home.requestLayout()
    }
}
