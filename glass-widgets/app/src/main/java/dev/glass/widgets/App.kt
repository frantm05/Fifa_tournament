package dev.glass.widgets

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import kotlin.concurrent.thread

class App : Application() {
    private var lastBattery = -1

    override fun onCreate() {
        super.onCreate()
        RefreshJob.schedule(this)
        // While the process is alive the battery tile follows the level live;
        // otherwise the 15-minute job catches up.
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                if (level != lastBattery) {
                    val first = lastBattery == -1
                    lastBattery = level
                    if (!first) Widgets.updateAll(ctx, Kind.INFO)
                }
            }
        }, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        // While the process is alive these keep the clock exact; the alarm in Ticker is
        // what brings the process back if the system kills it.
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) = Ticker.tick(ctx)
        }, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        Ticker.schedule(this)

        // The glass is made from the wallpaper: follow it when it changes.
        @Suppress("DEPRECATION")
        registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) = syncBackdrop()
        }, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED))
        syncBackdrop()
        MusicWatch.start(this)
    }

    private fun syncBackdrop() {
        thread {
            if (runCatching { Wallpaper.syncWithLiveWallpaper(this) }.getOrDefault(false)) Widgets.updateAll(this)
        }
    }
}
