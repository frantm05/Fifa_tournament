package dev.glass.widgets

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TickerTest {
    private lateinit var ctx: Context
    private lateinit var alarms: AlarmManager

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        alarms = ctx.getSystemService(AlarmManager::class.java)
        Prefs(ctx).systemClock = false
    }

    private fun addClockWidget() =
        shadowOf(AppWidgetManager.getInstance(ctx)).createWidget(ClockWidget::class.java, R.layout.widget)

    @Test fun nextMinuteIsTheFollowingWholeMinute() {
        assertEquals(120_000L, Ticker.nextMinute(60_000L))
        assertEquals(120_000L, Ticker.nextMinute(119_999L))
        assertEquals(60_000L, Ticker.nextMinute(1L))
    }

    @Test fun noAlarmWithoutAClockWidget() {
        Ticker.schedule(ctx)
        assertNull(shadowOf(alarms).peekNextScheduledAlarm())
    }

    @Test fun clockWidgetGetsAnExactAlarmAtTheNextMinute() {
        addClockWidget()
        Ticker.schedule(ctx)
        val alarm = shadowOf(alarms).peekNextScheduledAlarm()
        assertNotNull(alarm)
        assertEquals(AlarmManager.RTC, alarm!!.type)                 // never wakes a sleeping phone
        assertEquals(0L, alarm.triggerAtMs % 60_000)
        assertEquals(Ticker.nextMinute(System.currentTimeMillis()), alarm.triggerAtMs)
    }

    @Test fun systemClockModeNeedsNoAlarm() {
        addClockWidget()
        Ticker.schedule(ctx)
        Prefs(ctx).systemClock = true
        Ticker.schedule(ctx)
        assertNull(shadowOf(alarms).peekNextScheduledAlarm())
    }

    @Test fun tickSchedulesTheFollowingOne() {
        addClockWidget()
        Ticker.tick(ctx)
        assertNotNull(shadowOf(alarms).peekNextScheduledAlarm())
    }
}
