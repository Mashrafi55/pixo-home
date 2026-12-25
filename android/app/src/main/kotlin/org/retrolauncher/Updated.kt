package org.retrolauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager

/**
 * Runs once after the launcher itself was updated. An update closes the launcher, and if the phone is
 * locked at that moment, Android shows an older launcher that still lies underneath. So home is opened
 * again, but only if home was the last thing on the screen, never over another app.
 */
class Updated : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED || !wasOnTop(ctx)) return
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        if (ctx.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName != ctx.packageName) return
        try {
            ctx.startActivity(home.setPackage(ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            // Not allowed on this phone: the Home button still brings the launcher back.
        }
    }

    companion object {
        private fun store(ctx: Context) = ctx.getSharedPreferences("state", Context.MODE_PRIVATE)

        private fun wasOnTop(ctx: Context) = store(ctx).getBoolean("onTop", false)

        fun onTop(ctx: Context, yes: Boolean) = store(ctx).edit().putBoolean("onTop", yes).apply()
    }
}
