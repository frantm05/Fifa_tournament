package dev.glass.widgets

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import kotlin.concurrent.thread

/**
 * Periodic refresh of battery, carrier and weather, and a watchdog for the clock's
 * minute alarm (see Ticker). If the system delays this job the values lag; nothing
 * disappears, because every icon and the font are inside the APK.
 */
class RefreshJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        thread {
            runCatching { Wallpaper.syncWithLiveWallpaper(this) }
            try {
                WeatherRepo.refresh(this, force = params.jobId == NOW_ID)
            } catch (e: Exception) {
                // offline: keep showing the last known weather
            }
            Widgets.updateAll(this)
            MusicListener.reconnect(this)
            Ticker.schedule(this)   // watchdog: restart the minute chain if it was ever lost
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val PERIODIC_ID = 1
        private const val NOW_ID = 2

        fun schedule(ctx: Context) {
            val js = ctx.getSystemService(JobScheduler::class.java)
            if (js.getPendingJob(PERIODIC_ID) != null) return
            js.schedule(
                JobInfo.Builder(PERIODIC_ID, ComponentName(ctx, RefreshJob::class.java))
                    .setPeriodic(15 * 60 * 1000L)
                    .setPersisted(true)
                    .build()
            )
        }

        /** Fetch the weather right away (when the weather tile is tapped or the city changes). */
        fun now(ctx: Context) {
            ctx.getSystemService(JobScheduler::class.java).schedule(
                JobInfo.Builder(NOW_ID, ComponentName(ctx, RefreshJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setOverrideDeadline(0)
                    .build()
            )
        }
    }
}
