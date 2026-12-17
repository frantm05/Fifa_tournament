package dev.glass.widgets

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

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
    }
}
