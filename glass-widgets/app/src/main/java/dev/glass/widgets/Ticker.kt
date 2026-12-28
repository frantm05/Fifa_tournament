package dev.glass.widgets

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Keeps the painted clock on time.
 *
 * A widget cannot use a custom font in a self-updating TextClock (the launcher refuses to
 * load fonts from another app), so the dot-matrix digits are part of the bitmap and must
 * be repainted every minute. An exact alarm at each minute boundary does that; it also
 * restarts the app if the system has killed it. The alarm is RTC, not RTC_WAKEUP: it never
 * wakes a sleeping phone, and one that came due while asleep fires as soon as it wakes.
 */
object Ticker {
    private var lastMinute = -1L

    /** Repaints the clock widgets if the minute changed since the last repaint. */
    fun tick(ctx: Context) {
        val minute = System.currentTimeMillis() / 60_000
        if (minute != lastMinute) {
            lastMinute = minute
            Widgets.updateAll(ctx, Kind.CLOCK)
        }
        schedule(ctx)
    }

    /** The clock was just repainted for another reason; no need to do it again this minute. */
    fun painted() {
        lastMinute = System.currentTimeMillis() / 60_000
    }

    fun schedule(ctx: Context) {
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val pending = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, TickReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        if (!Widgets.has(ctx, Kind.CLOCK) || Prefs(ctx).systemClock) {
            alarms.cancel(pending)
            return
        }
        val next = nextMinute(System.currentTimeMillis())
        if (alarms.canScheduleExactAlarms()) {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC, next, pending)
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC, next, pending)   // may lag; better than nothing
        }
    }

    /** The first whole minute after [now], in epoch milliseconds. */
    fun nextMinute(now: Long) = (now / 60_000 + 1) * 60_000
}

class TickReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) = Ticker.tick(ctx)
}

/** Clock changes, reboots and app updates: repaint everything and restart the schedules. */
class SystemEventReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        RefreshJob.schedule(ctx)
        Widgets.inBackground(goAsync()) { Widgets.updateAll(ctx) }
        Ticker.schedule(ctx)
    }
}
