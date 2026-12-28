package dev.glass.widgets

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Context
import android.graphics.Rect
import android.os.Bundle
import android.widget.Toast
import kotlin.math.abs

/**
 * Every widget tap lands here first, invisibly.
 *
 * Android tells the receiver of a widget click where the tapped view is on screen
 * (Intent.getSourceBounds). That is the only way a widget can learn its own position,
 * which the frosted glass needs to line up with the wallpaper. So each tap is used to
 * measure or re-check the placement, and is then passed on to the app it should open.
 */
class TapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            handle()
        } finally {
            finish()   // Theme.NoDisplay requires finishing before the activity is shown
        }
    }

    private fun handle() {
        val id = intent.getIntExtra(EXTRA_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val key = intent.getStringExtra(EXTRA_KEY) ?: return
        val kind = Widgets.kindOf(this, id) ?: return
        val src = intent.sourceBounds
        val prefs = Prefs(this)
        val mgr = AppWidgetManager.getInstance(this)
        val cal = prefs.cal(id)
        // For this moment the app is in front, which is when Android hands over the position
        // even without the "all the time" permission.
        if (runCatching { Locator.update(this, wait = false) }.getOrDefault(false)) RefreshJob.now(this)

        if (key == "root") {
            // The whole widget was tapped: its bounds are the exact placement.
            if (src == null || src.width() < 8 || src.height() < 8) return
            val opt = WidgetRenderer.optionSize(mgr, id)
            val fresh = Cal(src.left, src.top, src.width(), src.height(), opt.x, opt.y)
            if (fresh != cal) {
                prefs.setCal(id, fresh)
                Widgets.update(this, mgr, id, kind)
            }
            if (cal == null) Toast.makeText(applicationContext, "Zarovnáno ✓ Teď reaguje každá dlaždice zvlášť.", Toast.LENGTH_SHORT).show()
            return
        }

        if (src != null) follow(this, id, kind, key, src)
        if (kind == Kind.MUSIC) music(key) else Actions.run(this, Actions.forKey(prefs, key))
    }

    /** Taps on the music widget that open something, or may have to. */
    private fun music(key: String) {
        MusicWatch.start(this)
        val linked = Music.allowed(this)
        when (key) {
            MusicView.APP -> Music.openApp(this)
            MusicView.OUTPUT -> Actions.run(this, "builtin:music_output")
            MusicView.LOUDER, MusicView.QUIETER -> Actions.run(this, "builtin:music")
            in MusicView.TRANSPORT -> if (linked) { MusicWatch.tapped(); Music.wake(this) } else Actions.run(this, "builtin:music_setup")
            else -> Actions.run(this, "builtin:music")
        }
    }

    companion object {
        const val EXTRA_ID = "id"
        const val EXTRA_KEY = "key"

        /** The tile [key] was tapped at [src]. If that is not where we expect it, the widget was moved: follow it. */
        fun follow(ctx: Context, id: Int, kind: Kind, key: String, src: Rect) {
            val prefs = Prefs(ctx)
            val cal = prefs.cal(id) ?: return
            val piece = WidgetRenderer.pieceBounds(ctx, kind, cal, key) ?: return
            val x = src.left - piece.left
            val y = src.top - piece.top
            if (abs(x - cal.x) > 2 || abs(y - cal.y) > 2) {
                prefs.setCal(id, cal.copy(x = x, y = y))
                Widgets.update(ctx, AppWidgetManager.getInstance(ctx), id, kind)
            }
        }
    }
}
