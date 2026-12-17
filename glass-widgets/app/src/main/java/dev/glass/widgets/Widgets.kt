package dev.glass.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Point
import android.os.Bundle
import kotlin.math.roundToInt

abstract class GlassProvider(private val kind: Kind) : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        RefreshJob.schedule(ctx)
        Ticker.schedule(ctx)
        ids.forEach { Widgets.update(ctx, mgr, it, kind) }
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) {
        // A resize invalidates the remembered placement; the next tap measures it again.
        val prefs = Prefs(ctx)
        val now = WidgetRenderer.optionSize(mgr, id)
        prefs.cal(id)?.let { if (it.optW != now.x || it.optH != now.y) prefs.clearCal(id) }
        Widgets.update(ctx, mgr, id, kind)
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        val prefs = Prefs(ctx)
        ids.forEach(prefs::clearCal)
    }
}

class ClockWidget : GlassProvider(Kind.CLOCK)
class InfoWidget : GlassProvider(Kind.INFO)
class DockWidget : GlassProvider(Kind.DOCK)

object Widgets {
    val PROVIDERS = mapOf(
        Kind.CLOCK to ClockWidget::class.java,
        Kind.INFO to InfoWidget::class.java,
        Kind.DOCK to DockWidget::class.java,
    )

    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, kind: Kind) {
        val opt = WidgetRenderer.optionSize(mgr, id)
        val dp = ctx.resources.displayMetrics.density
        val estimate = Point(
            ((if (opt.x > 0) opt.x else 320) * dp).roundToInt(),
            ((if (opt.y > 0) opt.y else 150) * dp).roundToInt(),
        )
        mgr.updateAppWidget(id, WidgetRenderer.build(ctx, kind, id, Prefs(ctx).cal(id), estimate))
    }

    fun updateAll(ctx: Context, only: Kind? = null) {
        val mgr = AppWidgetManager.getInstance(ctx)
        for ((kind, cls) in PROVIDERS) {
            if (only != null && only != kind) continue
            mgr.getAppWidgetIds(ComponentName(ctx, cls)).forEach { update(ctx, mgr, it, kind) }
            if (kind == Kind.CLOCK) Ticker.painted()
        }
    }

    fun has(ctx: Context, kind: Kind) =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, PROVIDERS.getValue(kind))).isNotEmpty()

    fun kindOf(ctx: Context, id: Int): Kind? {
        val cls = AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.provider?.className ?: return null
        return PROVIDERS.entries.firstOrNull { it.value.name == cls }?.key
    }
}
