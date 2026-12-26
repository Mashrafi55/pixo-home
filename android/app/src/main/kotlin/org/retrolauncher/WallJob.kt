package org.retrolauncher

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/**
 * Android does not tell a launcher that another one was chosen. So while our picture is the phone's wallpaper,
 * and only then, this looks every quarter of an hour and puts the phone's own wallpaper back.
 */
class WallJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            PhoneWall.check(applicationContext)
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val ID = 1

        fun set(ctx: Context, on: Boolean) {
            val jobs = ctx.getSystemService(JobScheduler::class.java) ?: return
            val there = jobs.getPendingJob(ID) != null
            if (on && !there) jobs.schedule(JobInfo.Builder(ID, ComponentName(ctx, WallJob::class.java)).setPeriodic(15 * 60_000L).build())
            else if (!on && there) jobs.cancel(ID)
        }
    }
}
