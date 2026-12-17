package dev.glass.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.net.Uri
import android.os.BatteryManager
import android.content.IntentFilter
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import dev.glass.widgets.core.Box
import dev.glass.widgets.core.ClockLayout
import dev.glass.widgets.core.DockLayout
import dev.glass.widgets.core.InfoLayout
import dev.glass.widgets.core.Shape
import dev.glass.widgets.core.Target
import dev.glass.widgets.core.WeatherCodes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class Kind { CLOCK, INFO, DOCK }

/** Builds the RemoteViews for a widget: a painted bitmap plus tap targets with ripples. */
object WidgetRenderer {
    private val TARGET_IDS = intArrayOf(R.id.t0, R.id.t1, R.id.t2, R.id.t3, R.id.t4, R.id.t5, R.id.t6, R.id.t7)
    private const val PX = TypedValue.COMPLEX_UNIT_PX

    /** Launcher-reported size of widget [id] in portrait, in dp. */
    fun optionSize(mgr: AppWidgetManager, id: Int): Point {
        val o = mgr.getAppWidgetOptions(id)
        return Point(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
    }

    /**
     * @param cal exact on-screen placement if known. Until a widget is tapped once it is
     *   null: the size is then the launcher's estimate, the glass is not frosted, and the
     *   whole widget is a single "tap to align" target.
     * @param interactive false for the in-app previews, which must not react to taps.
     */
    fun build(
        ctx: Context, kind: Kind, id: Int, cal: Cal?, estimate: Point,
        interactive: Boolean = true, now: Date = Date(),
    ): RemoteViews {
        val w = (cal?.w ?: estimate.x).coerceAtLeast(64)
        val h = (cal?.h ?: estimate.y).coerceAtLeast(64)
        val prefs = Prefs(ctx)
        val painter = Painter(ctx, prefs, w, h, cal?.let { Point(it.x, it.y) })
        val dp = painter.dp
        val rv = RemoteViews(ctx.packageName, R.layout.widget)

        val targets: List<Target> = when (kind) {
            Kind.CLOCK -> ClockLayout(w.toFloat(), h.toFloat(), dp).also {
                paintClock(ctx, prefs, painter, it, now)
                if (prefs.systemClock) placeSystemClocks(rv, it)
            }.targets
            Kind.INFO -> InfoLayout(w.toFloat(), h.toFloat(), dp).also { paintInfo(ctx, prefs, painter, it) }.targets
            Kind.DOCK -> DockLayout(w.toFloat(), h.toFloat(), dp).also { paintDock(prefs, painter, it) }.targets
        }
        if (cal == null && interactive) {
            painter.hint("TAP TO ALIGN GLASS", w / 2f, h - 15f * dp, 9f * dp)
        }
        rv.setImageViewBitmap(R.id.bg, painter.bitmap)

        if (interactive) {
            rv.setOnClickPendingIntent(R.id.root, tap(ctx, id, "root"))
            TARGET_IDS.forEachIndexed { i, viewId ->
                val t = targets.getOrNull(i)
                if (cal == null || t == null) {
                    rv.setViewVisibility(viewId, View.GONE)
                } else {
                    place(rv, viewId, t.box)
                    rv.setInt(viewId, "setBackgroundResource", when (t.shape) {
                        Shape.ROUND -> R.drawable.ripple_round
                        Shape.PILL -> R.drawable.ripple_pill
                        Shape.CIRCLE -> R.drawable.ripple_circle
                    })
                    rv.setOnClickPendingIntent(viewId, tap(ctx, id, t.key))
                    rv.setViewVisibility(viewId, View.VISIBLE)
                }
            }
        }
        return rv
    }

    /** The tile a tap key belongs to, for checking that the widget has not been moved. */
    fun targetBox(ctx: Context, kind: Kind, cal: Cal, key: String): Box? {
        val dp = ctx.resources.displayMetrics.density
        val w = cal.w.toFloat(); val h = cal.h.toFloat()
        val targets = when (kind) {
            Kind.CLOCK -> ClockLayout(w, h, dp).targets
            Kind.INFO -> InfoLayout(w, h, dp).targets
            Kind.DOCK -> DockLayout(w, h, dp).targets
        }
        return targets.firstOrNull { it.key == key }?.box
    }

    private fun place(rv: RemoteViews, viewId: Int, box: Box) {
        rv.setViewLayoutMargin(viewId, RemoteViews.MARGIN_LEFT, box.x.roundToInt().toFloat(), PX)
        rv.setViewLayoutMargin(viewId, RemoteViews.MARGIN_TOP, box.y.roundToInt().toFloat(), PX)
        rv.setViewLayoutWidth(viewId, box.w.roundToInt().toFloat(), PX)
        rv.setViewLayoutHeight(viewId, box.h.roundToInt().toFloat(), PX)
    }

    private fun tap(ctx: Context, id: Int, key: String): PendingIntent {
        val intent = Intent(ctx, TapActivity::class.java)
            .setData(Uri.parse("glass://tap/$id/$key"))   // makes each PendingIntent distinct
            .putExtra(TapActivity.EXTRA_ID, id)
            .putExtra(TapActivity.EXTRA_KEY, key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        // Mutable so the launcher can fill in the tapped view's screen bounds.
        return PendingIntent.getActivity(ctx, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
    }

    /** Shows the launcher-drawn TextClocks instead of painted digits. */
    private fun placeSystemClocks(rv: RemoteViews, l: ClockLayout) {
        place(rv, R.id.clock_box, l.clockTile)
        // System digits are narrower and taller than the dot font; this size fills the tile alike.
        rv.setTextViewTextSize(R.id.clock_h, PX, l.clockEm * 0.82f)
        rv.setTextViewTextSize(R.id.clock_m, PX, l.clockEm * 0.82f)
        rv.setViewVisibility(R.id.clock_box, View.VISIBLE)
        place(rv, R.id.date, l.dateText)
        rv.setTextViewTextSize(R.id.date, PX, l.labelEm * 0.9f)
        rv.setViewVisibility(R.id.date, View.VISIBLE)
    }

    private fun paintClock(ctx: Context, prefs: Prefs, p: Painter, l: ClockLayout, now: Date) {
        p.glass(l.clockTile, Shape.ROUND, l.radius)
        p.glass(l.datePill, Shape.PILL)
        if (!prefs.systemClock) {
            val hours = if (DateFormat.is24HourFormat(ctx)) "HH" else "hh"
            fun fmt(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
            p.clock(l.clockTile, l.clockEm, l.clockRowGap, fmt(hours), fmt("mm"))
            p.label(l.dateText, l.labelEm, fmt("EEE") to 1f, fmt("dd/MM/yy") to 1f)
        }
        p.disc(l.dateCircle, Slot.ACCENT)
        p.icon("calendar_2_fill", l.dateCircle.cx, l.dateCircle.cy, l.pillH * 0.27f)

        p.glass(l.weatherPill, Shape.PILL)
        p.disc(l.weatherCircle, Slot.WHITE)
        val ink = p.inkOn(Slot.WHITE)
        val iconSize = l.pillH * 0.42f
        when {
            !prefs.hasPlace -> {
                p.icon("map_pin_fill", l.weatherCircle.cx, l.weatherCircle.cy, iconSize, ink)
                p.label(l.weatherText, l.labelEm, "SET" to 1f, "CITY" to 1f)
            }
            prefs.weatherCode < 0 || prefs.temp.isNaN() -> {
                p.icon("cloudy_2_fill", l.weatherCircle.cx, l.weatherCircle.cy, iconSize, ink)
                p.label(l.weatherText, l.labelEm, "WEATHER" to 1f, "--°C" to 1f)
            }
            else -> {
                val look = WeatherCodes.look(prefs.weatherCode, prefs.isDay)
                p.icon(look.icon, l.weatherCircle.cx, l.weatherCircle.cy, iconSize, ink)
                p.label(l.weatherText, l.labelEm, look.label to 1f, "${prefs.temp.roundToInt()}°C" to 1f)
            }
        }
    }

    private fun paintInfo(ctx: Context, prefs: Prefs, p: Painter, l: InfoLayout) {
        p.glass(l.netPill, Shape.PILL)
        p.disc(l.netCircle, "dim")
        p.icon("sim_card_2_fill", l.netCircle.cx, l.netCircle.cy, l.pillH * 0.28f)
        p.label(l.netText, l.labelEm, "NETW." to 1f, carrier(ctx) to 1f)

        p.glass(l.batteryPill, Shape.PILL)
        val level = batteryLevel(ctx)
        p.battery(l.batteryRing, level)
        p.label(l.batteryText, l.labelEm, "BATTERY" to 1f, "$level%" to 1f)

        p.glass(l.profileTile, Shape.ROUND, l.radius)
        p.avatar(l.avatar)
        p.label(l.greetingText, l.labelEm, prefs.greeting to 1f, prefs.name to 1.17f)
        for ((key, box) in listOf("social1" to l.social1, "social2" to l.social2)) {
            val slot = prefs.slot(key)
            p.disc(box, slot.style)
            p.icon(slot.icon, box.cx, box.cy, box.w * 0.34f, p.inkOn(slot.style))
        }
    }

    private fun paintDock(prefs: Prefs, p: Painter, l: DockLayout) {
        l.buttons.forEachIndexed { i, box ->
            val slot = prefs.slot("dock${i + 1}")
            p.disc(box, slot.style)
            p.icon(slot.icon, box.cx, box.cy, box.w * 0.29f, p.inkOn(slot.style))
        }
        p.glass(l.searchPill, Shape.PILL)
        p.icon("google_fill", l.googleIcon.cx, l.googleIcon.cy, l.iconSize)
        p.icon("mic_fill", l.micIcon.cx, l.micIcon.cy, l.iconSize)
        p.icon("camera_lens_fill", l.lensIcon.cx, l.lensIcon.cy, l.iconSize)
    }

    fun carrier(ctx: Context): String {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val name = tm?.networkOperatorName?.takeIf { it.isNotBlank() } ?: tm?.simOperatorName
        return name?.takeIf { it.isNotBlank() } ?: "NO SIM"
    }

    fun batteryLevel(ctx: Context): Int {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return 0
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        return level * 100 / scale
    }
}
