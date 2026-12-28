package dev.glass.widgets

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.graphics.Point
import android.os.Bundle
import android.widget.RemoteViews
import java.util.concurrent.Executors
import kotlin.math.roundToInt

abstract class GlassProvider(private val kind: Kind) : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        RefreshJob.schedule(ctx)
        Ticker.schedule(ctx)
        Widgets.inBackground(goAsync()) { ids.forEach { Widgets.update(ctx, mgr, it, kind) } }
    }

    override fun onAppWidgetOptionsChanged(ctx: Context, mgr: AppWidgetManager, id: Int, options: Bundle) {
        // A resize invalidates the remembered placement; the next tap measures it again.
        val prefs = Prefs(ctx)
        val now = WidgetRenderer.optionSize(mgr, id)
        prefs.cal(id)?.let { if (it.optW != now.x || it.optH != now.y) prefs.clearCal(id) }
        Widgets.inBackground(goAsync()) { Widgets.update(ctx, mgr, id, kind) }
    }

    override fun onDeleted(ctx: Context, ids: IntArray) {
        val prefs = Prefs(ctx)
        ids.forEach(prefs::clearCal)
    }
}

class ClockWidget : GlassProvider(Kind.CLOCK)
class InfoWidget : GlassProvider(Kind.INFO)
class DockWidget : GlassProvider(Kind.DOCK)
class ShoppingWidget : GlassProvider(Kind.SHOPPING)
class MusicWidget : GlassProvider(Kind.MUSIC)

object Widgets {
    val PROVIDERS = mapOf(
        Kind.CLOCK to ClockWidget::class.java,
        Kind.INFO to InfoWidget::class.java,
        Kind.DOCK to DockWidget::class.java,
        Kind.SHOPPING to ShoppingWidget::class.java,
        Kind.MUSIC to MusicWidget::class.java,
    )

    private val painter = Executors.newSingleThreadExecutor()

    /**
     * Runs [work] in order with the other paintings, off the main thread, which must stay free
     * for touches. [pending] keeps the system from stopping the app before it is done.
     */
    fun inBackground(pending: BroadcastReceiver.PendingResult?, work: () -> Unit) = painter.execute {
        try { work() } finally { pending?.finish() }
    }

    /**
     * One at a time for each kind, so that of two updates in a row the later one always has the
     * last word, and yet nothing waits for the painting of some other widget.
     */
    fun update(ctx: Context, mgr: AppWidgetManager, id: Int, kind: Kind) = synchronized(kind) {
        val opt = WidgetRenderer.optionSize(mgr, id)
        val dp = ctx.resources.displayMetrics.density
        val estimate = Point(
            ((if (opt.x > 0) opt.x else 320) * dp).roundToInt(),
            ((if (opt.y > 0) opt.y else if (kind.tall) 400 else 150) * dp).roundToInt(),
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

    /**
     * Lights another number of dots in the music widgets. Only numbers are sent: the launcher
     * keeps every picture sent this way until the whole widget is sent again.
     */
    fun lightMusic(ctx: Context, dots: Int, beads: Int) = synchronized(Kind.MUSIC) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val rv = RemoteViews(ctx.packageName, R.layout.widget_music).also { MusicView.setLights(it, dots, beads) }
        for (id in mgr.getAppWidgetIds(ComponentName(ctx, MusicWidget::class.java))) {
            // One that has not been placed yet is a single picture without these views.
            if (Prefs(ctx).cal(id) != null) mgr.partiallyUpdateAppWidget(id, rv)
        }
    }

    fun has(ctx: Context, kind: Kind) =
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(ComponentName(ctx, PROVIDERS.getValue(kind))).isNotEmpty()

    fun kindOf(ctx: Context, id: Int): Kind? {
        val cls = AppWidgetManager.getInstance(ctx).getAppWidgetInfo(id)?.provider?.className ?: return null
        return PROVIDERS.entries.firstOrNull { it.value.name == cls }?.key
    }
}
