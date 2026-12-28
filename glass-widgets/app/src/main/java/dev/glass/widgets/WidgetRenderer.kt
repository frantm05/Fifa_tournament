package dev.glass.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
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
import dev.glass.widgets.core.RecordLayout
import dev.glass.widgets.core.Shape
import dev.glass.widgets.core.ShoppingLayout
import dev.glass.widgets.core.WeatherCodes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

enum class Kind {
    CLOCK, INFO, DOCK, SHOPPING, MUSIC;

    /** Four rows of the home screen instead of two. */
    val tall get() = this == SHOPPING || this == MUSIC
}

/**
 * One tappable part of a widget. Each piece becomes its own view, so a press lights up
 * just that piece. [shadow] is what it casts on the wallpaper; it goes on the
 * layer under all pieces and stays put while the piece is pressed.
 */
class Piece(
    val key: String, val box: Box, val shape: Shape,
    val shadow: (Painter.() -> Unit)? = null,
    /** true if the piece is mostly white, so its pressed veil has to darken instead of lighten. */
    val light: Boolean = false,
    /** What the picture depends on besides its place and the look of the glass; null to paint it anew every time. */
    val same: Any? = null,
    /** What a screen reader says, if it is not simply what the piece opens. */
    val says: String? = null,
    val draw: Painter.() -> Unit,
) {
    /** The whole pixels the piece touches: the bounds of its view inside the widget. */
    val bounds: Rect get() = Rect(floor(box.x).toInt(), floor(box.y).toInt(), ceil(box.right).toInt(), ceil(box.bottom).toInt())
}

/** Builds the RemoteViews for a widget: painted pieces that react to touch one by one. */
object WidgetRenderer {
    /** The frame of each piece (it takes the tap) and the picture inside it (it shows the press). */
    val FRAME_IDS = intArrayOf(R.id.e0, R.id.e1, R.id.e2, R.id.e3, R.id.e4, R.id.e5, R.id.e6, R.id.e7, R.id.e8, R.id.e9, R.id.e10)
    val PICTURE_IDS = intArrayOf(R.id.i0, R.id.i1, R.id.i2, R.id.i3, R.id.i4, R.id.i5, R.id.i6, R.id.i7, R.id.i8, R.id.i9, R.id.i10)
    val VEIL_IDS = intArrayOf(R.id.h0, R.id.h1, R.id.h2, R.id.h3, R.id.h4, R.id.h5, R.id.h6, R.id.h7, R.id.h8, R.id.h9, R.id.h10)
    const val VEIL_ON_DARK = 0x3DFFFFFF
    const val VEIL_ON_LIGHT = 0x33000000
    private const val PX = TypedValue.COMPLEX_UNIT_PX

    /** Launcher-reported size of widget [id] in portrait, in dp. */
    fun optionSize(mgr: AppWidgetManager, id: Int): Point {
        val o = mgr.getAppWidgetOptions(id)
        return Point(o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH), o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT))
    }

    /**
     * @param cal exact on-screen placement if known. Until a widget is tapped once it is
     *   null: the size is then only the launcher's estimate, so the widget is one stretched
     *   picture and one "tap to align" target. Once placed, every piece is a view of its own.
     * @param interactive false for the in-app previews, which must not react to taps.
     */
    fun build(
        ctx: Context, kind: Kind, id: Int, cal: Cal?, estimate: Point,
        interactive: Boolean = true, now: Date = Date(),
    ): RemoteViews {
        val w = (cal?.w ?: estimate.x).coerceAtLeast(64)
        val h = (cal?.h ?: estimate.y).coerceAtLeast(64)
        val prefs = Prefs(ctx)
        val painter = Painter(ctx, prefs, cal?.let { Point(it.x, it.y) })
        val shopping = if (kind == Kind.SHOPPING) ShoppingView(ctx, ShoppingLayout(w.toFloat(), h.toFloat(), painter.dp)) else null
        val music = if (kind == Kind.MUSIC) MusicView(ctx, RecordLayout(w.toFloat(), h.toFloat(), painter.dp)) else null
        val pieces = shopping?.pieces() ?: music?.pieces() ?: pieces(ctx, kind, prefs, w, h, now)
        if (interactive) music?.remember()

        if (cal == null) {
            val rv = RemoteViews(ctx.packageName, R.layout.widget)
            rv.setImageViewBitmap(R.id.bg, painter.layer(0, 0, w, h) {
                pieces.forEach { it.shadow?.invoke(painter) }
                shopping?.drawBase(painter)
                music?.drawBase(painter)
                pieces.forEach { it.draw(painter) }
                shopping?.drawRows(painter)
                music?.drawLights(painter)
                if (interactive) painter.hint("TAP TO ALIGN GLASS", w / 2f, h - 15f * painter.dp, 9f * painter.dp)
            })
            if (kind == Kind.CLOCK && prefs.systemClock) placeSystemClocks(rv, ClockLayout(w.toFloat(), h.toFloat(), painter.dp))
            if (interactive) rv.setOnClickPendingIntent(R.id.root, tap(ctx, id, "root"))
            return rv
        }

        val rv = RemoteViews(ctx.packageName, when (kind) {
            Kind.CLOCK -> R.layout.widget_clock
            Kind.INFO -> R.layout.widget_info
            Kind.DOCK -> R.layout.widget_dock
            Kind.SHOPPING -> R.layout.widget_shopping
            Kind.MUSIC -> R.layout.widget_music
        })
        var used = 0L
        fun show(viewId: Int, picture: Bitmap) { used += picture.byteCount; rv.setImageViewBitmap(viewId, picture) }
        // Pictures that did not change since the last time are not painted again.
        val look = listOf(cal, prefs.clarity, prefs.blur, prefs.tone, prefs.accent, Wallpaper.stamp(ctx), painter.dp)
        fun paint(name: String, same: Any?, picture: () -> Bitmap) =
            if (same == null || !interactive) picture() else MusicView.kept(name, look + same, picture)
        show(R.id.bg, shopping?.base(painter, prefs, cal, pieces, keep = interactive)
            ?: paint("bg", if (music != null) "bg" else null) {
                painter.layer(0, 0, w, h) { pieces.forEach { it.shadow?.invoke(painter) }; music?.drawBase(painter) }
            })
        pieces.forEachIndexed { i, piece ->
            val viewId = FRAME_IDS[i]
            val b = piece.bounds
            show(PICTURE_IDS[i], paint(piece.key, piece.same) { painter.layer(b.left, b.top, b.width(), b.height()) { piece.draw(painter) } })
            place(rv, viewId, b.left, b.top, b.width(), b.height())
            rv.setColorStateList(VEIL_IDS[i], "setBackgroundTintList",
                ColorStateList.valueOf(if (piece.light) VEIL_ON_LIGHT else VEIL_ON_DARK))
            rv.setContentDescription(viewId, piece.says ?: Actions.describe(ctx, prefs, piece.key))
            if (interactive) rv.setOnClickPendingIntent(viewId,
                if (piece.key.startsWith(ShoppingView.AGAIN)) ShoppingView.addAgain(ctx, piece.key)
                else music?.tap(id, piece.key) ?: tap(ctx, id, piece.key))
            rv.setViewVisibility(viewId, View.VISIBLE)
        }
        if (shopping != null) {
            // The launcher keeps the views between updates, so pills of a list that was empty must be put away.
            for (i in pieces.size until FRAME_IDS.size) rv.setViewVisibility(FRAME_IDS[i], View.GONE)
            place(rv, R.id.shop_box, ShoppingLayout(w.toFloat(), h.toFloat(), painter.dp).listTile)
            shopping.fillList(rv, painter, used, interactive)
        }
        if (music != null) {
            place(rv, R.id.music_volume, RecordLayout(w.toFloat(), h.toFloat(), painter.dp).volume)
            music.setLights(rv)
        }
        if (kind == Kind.CLOCK && prefs.systemClock) placeSystemClocks(rv, ClockLayout(w.toFloat(), h.toFloat(), painter.dp))
        return rv
    }

    /** Where the view of piece [key] sits inside the widget, for checking that the widget has not been moved. */
    fun pieceBounds(ctx: Context, kind: Kind, cal: Cal, key: String): Rect? =
        pieces(ctx, kind, Prefs(ctx), cal.w, cal.h, Date()).firstOrNull { it.key == key }?.bounds

    private fun place(rv: RemoteViews, viewId: Int, x: Int, y: Int, w: Int, h: Int) {
        rv.setViewLayoutMargin(viewId, RemoteViews.MARGIN_LEFT, x.toFloat(), PX)
        rv.setViewLayoutMargin(viewId, RemoteViews.MARGIN_TOP, y.toFloat(), PX)
        rv.setViewLayoutWidth(viewId, w.toFloat(), PX)
        rv.setViewLayoutHeight(viewId, h.toFloat(), PX)
    }

    private fun place(rv: RemoteViews, viewId: Int, box: Box) =
        place(rv, viewId, box.x.roundToInt(), box.y.roundToInt(), box.w.roundToInt(), box.h.roundToInt())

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

    /** The pieces of a [w]x[h] widget, bottom to top, in the order of the views in its layout. */
    fun pieces(ctx: Context, kind: Kind, prefs: Prefs, w: Int, h: Int, now: Date): List<Piece> {
        val dp = ctx.resources.displayMetrics.density
        return when (kind) {
            Kind.CLOCK -> clockPieces(ctx, prefs, ClockLayout(w.toFloat(), h.toFloat(), dp), now)
            Kind.INFO -> infoPieces(ctx, prefs, InfoLayout(w.toFloat(), h.toFloat(), dp))
            Kind.DOCK -> dockPieces(prefs, DockLayout(w.toFloat(), h.toFloat(), dp))
            Kind.SHOPPING -> ShoppingView(ctx, ShoppingLayout(w.toFloat(), h.toFloat(), dp)).pieces()
            Kind.MUSIC -> MusicView(ctx, RecordLayout(w.toFloat(), h.toFloat(), dp)).pieces()
        }
    }

    private fun clockPieces(ctx: Context, prefs: Prefs, l: ClockLayout, now: Date): List<Piece> {
        fun fmt(pattern: String) = SimpleDateFormat(pattern, Locale.getDefault()).format(now)
        return listOf(
            Piece("clock", l.clockTile, Shape.ROUND, { castShadow(l.clockTile, Shape.ROUND, l.radius) }) {
                glass(l.clockTile, Shape.ROUND, l.radius)
                if (!prefs.systemClock) {
                    clock(l.clockTile, l.clockEm, l.clockRowGap, fmt(if (DateFormat.is24HourFormat(ctx)) "HH" else "hh"), fmt("mm"))
                }
            },
            Piece("date", l.datePill, Shape.PILL, { castShadow(l.datePill, Shape.PILL) }) {
                glass(l.datePill, Shape.PILL)
                if (!prefs.systemClock) {
                    // Day, month and year the way the country writes them (or as chosen in the settings).
                    label(l.dateText, l.labelEm, fmt("EEE") to 1f, fmt(Region.datePattern(ctx, prefs)) to 1f)
                }
                disc(l.dateCircle, Slot.ACCENT)
                icon("calendar_2_fill", l.dateCircle.cx, l.dateCircle.cy, l.pillH * 0.34f)
            },
            Piece("weather", l.weatherPill, Shape.PILL, { castShadow(l.weatherPill, Shape.PILL) }) {
                glass(l.weatherPill, Shape.PILL)
                disc(l.weatherCircle, Slot.WHITE)
                val ink = inkOn(Slot.WHITE)
                val size = l.pillH * 0.40f
                val cx = l.weatherCircle.cx; val cy = l.weatherCircle.cy
                when {
                    !prefs.hasPlace -> {
                        icon("map_pin_fill", cx, cy, size, ink)
                        when {
                            !prefs.autoPlace -> label(l.weatherText, l.labelEm, "SET" to 1f, "CITY" to 1f)
                            Locator.allowed(ctx) -> label(l.weatherText, l.labelEm, "FINDING" to 1f, "PLACE" to 1f)
                            else -> label(l.weatherText, l.labelEm, "ALLOW" to 1f, "LOCATION" to 1f)
                        }
                    }
                    prefs.weatherCode < 0 || prefs.temp.isNaN() -> {
                        icon("cloudy_2_fill", cx, cy, size, ink)
                        label(l.weatherText, l.labelEm, "WEATHER" to 1f, "--°" to 1f)
                    }
                    else -> {
                        val look = WeatherCodes.look(prefs.weatherCode, prefs.isDay)
                        icon(look.icon, cx, cy, size, ink)
                        label(l.weatherText, l.labelEm, look.label to 1f, temperature(prefs.temp, prefs.tempUnit, Region.fahrenheit(ctx, prefs)) to 1f)
                    }
                }
            },
        )
    }

    private fun infoPieces(ctx: Context, prefs: Prefs, l: InfoLayout): List<Piece> {
        val socials = listOf("social1" to l.social1, "social2" to l.social2)
        return listOf(
            Piece("network", l.netPill, Shape.PILL, { castShadow(l.netPill, Shape.PILL) }) {
                glass(l.netPill, Shape.PILL)
                disc(l.netCircle, "dim")
                icon("sim_card_2_fill", l.netCircle.cx, l.netCircle.cy, l.pillH * 0.34f)
                label(l.netText, l.labelEm, "NETW." to 1f, carrier(ctx) to 1f)
            },
            Piece("battery", l.batteryPill, Shape.PILL, { castShadow(l.batteryPill, Shape.PILL) }) {
                glass(l.batteryPill, Shape.PILL)
                val level = batteryLevel(ctx)
                battery(l.batteryRing, level)
                label(l.batteryText, l.labelEm, "BATTERY" to 1f, "$level%" to 1f)
            },
            Piece("profile", l.profileTile, Shape.ROUND, { castShadow(l.profileTile, Shape.ROUND, l.radius) }) {
                glass(l.profileTile, Shape.ROUND, l.radius)
                avatar(l.avatar)
                label(l.greetingText, l.labelEm, prefs.greeting to 1f, prefs.name to 1.17f)
                // The round buttons are views of their own; what they cast on this tile belongs to the tile.
                for ((key, box) in socials) if (prefs.slot(key).style != Slot.GLASS) discShadow(box)
            },
        ) + socials.map { (key, box) ->
            Piece(key, box, Shape.CIRCLE, light = prefs.slot(key).style == Slot.WHITE) {
                val slot = prefs.slot(key)
                disc(box, slot.style, onTile = false)
                icon(slot.icon, box.cx, box.cy, box.w * 0.42f, inkOn(slot.style))
            }
        }
    }

    private fun dockPieces(prefs: Prefs, l: DockLayout): List<Piece> =
        l.buttons.mapIndexed { i, box ->
            Piece("dock${i + 1}", box, Shape.CIRCLE, { castShadow(box, Shape.CIRCLE) }, light = prefs.slot("dock${i + 1}").style == Slot.WHITE) {
                val slot = prefs.slot("dock${i + 1}")
                disc(box, slot.style, onTile = false)
                icon(slot.icon, box.cx, box.cy, box.w * 0.36f, inkOn(slot.style))
            }
        } + listOf(
            Piece("search", l.searchPill, Shape.PILL, { castShadow(l.searchPill, Shape.PILL) }) {
                glass(l.searchPill, Shape.PILL)
                icon(Actions.iconFor(prefs, "search"), l.googleIcon.cx, l.googleIcon.cy, l.iconSize * 1.12f)
            },
            Piece("mic", l.micButton, Shape.CIRCLE) { icon(Actions.iconFor(prefs, "mic"), l.micIcon.cx, l.micIcon.cy, l.iconSize * 1.12f) },
            Piece("lens", l.lensButton, Shape.CIRCLE) { icon(Actions.iconFor(prefs, "lens"), l.lensIcon.cx, l.lensIcon.cy, l.iconSize * 1.12f) },
        )

    /**
     * The stored temperature in the wanted unit. The stored one may still be in the other unit
     * until the next download, e.g. right after the unit was changed.
     */
    fun temperature(stored: Float, storedUnit: String, fahrenheit: Boolean): String {
        val value = when {
            fahrenheit && storedUnit != "F" -> stored * 9f / 5f + 32f
            !fahrenheit && storedUnit == "F" -> (stored - 32f) * 5f / 9f
            else -> stored
        }
        return "${value.roundToInt()}°${if (fahrenheit) "F" else "C"}"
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
