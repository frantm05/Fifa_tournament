package dev.glass.widgets

import android.app.Activity
import android.appwidget.AppWidgetHostView
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import android.telephony.TelephonyManager
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Date
import java.util.Locale

/**
 * Renders the real widget RemoteViews off-device and writes PNGs to build/shots,
 * so the glass can be inspected without a phone. Also checks the rendering invariants.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w392dp-h852dp-420dpi")
class WidgetShotTest {
    private lateinit var ctx: Context
    private val shots = File(System.getProperty("glass.shots") ?: "build/shots").apply { mkdirs() }
    private val w = 1000
    private val h = 470

    private companion object {
        /** A fixed moment so renders are repeatable. */
        const val NOON = 1_797_508_500_000L
    }

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        Wallpaper.clear(ctx)
        ctx.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 41).putExtra(BatteryManager.EXTRA_SCALE, 100))
        Prefs(ctx).apply { clarity = 30; tone = 6; autoPlace = true; tempUnit = "C"; backdrop = ""; systemClock = false; accent = Prefs.DEFAULT_ACCENT; name = "MATTHEW"; city = "Praha"; lat = 50.08f; lon = 14.43f; temp = 0.4f; weatherCode = 3 }
    }

    /** The shopping list and the player are as tall as two of the others. */
    private fun heightOf(kind: Kind) = if (kind.tall) 2 * h + 60 else h

    private fun render(kind: Kind, cal: Cal?, now: Date = Date(NOON)): Bitmap {
        val h = heightOf(kind)
        val rv = WidgetRenderer.build(ctx, kind, 1, cal, Point(w, h), interactive = cal == null, now = now)
        // TextClock only shows the time once it is attached to a window.
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = rv.apply(ctx, AppWidgetHostView(ctx))
        host.addView(view)
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(out))
        return out
    }

    /** Draws all three widgets onto [wall] the way they would sit on a home screen. */
    private fun home(wall: Bitmap, prefix: String) {
        val screen = Wallpaper.screen(ctx)
        Wallpaper.store(ctx, wall)
        val home = BitmapFactory.decodeFile(File(ctx.filesDir, "wall.jpg").path).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(home)
        Kind.values().forEachIndexed { i, kind ->
            if (kind.tall) canvas.drawBitmap(BitmapFactory.decodeFile(File(ctx.filesDir, "wall.jpg").path), 0f, 0f, null)   // on a page of its own
            val h = heightOf(kind)
            val cal = Cal((screen.x - w) / 2, 330 + (if (kind.tall) 0 else i) * (h + 60), w, h, 0, 0)
            val shot = render(kind, cal)
            assertEquals(w, shot.width)
            canvas.drawBitmap(shot, cal.x.toFloat(), cal.y.toFloat(), null)
            val tile = Bitmap.createBitmap(home, cal.x, cal.y, w, h)
            File(shots, "${prefix}_${kind.name.lowercase()}.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (kind == Kind.DOCK) File(shots, "${prefix}_home.png").outputStream().use { home.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun rendersEveryWidgetOnAWallpaper() {
        Shopping.add(ctx, "Mléko 2 l, Chléb, Vejce 10 ks, Kuřecí prsa 500 g, Toaletní papír, Máslo, Banány 6 ks")
        Shopping.items(ctx).takeLast(2).forEach { Shopping.toggle(ctx, it.id) }
        Shopping.settle(ctx)
        val sound = ctx.getSystemService(android.media.AudioManager::class.java)
        sound.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 10, 0)
        val cover = File("src/debug/assets/demo_cover.png").takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) } ?: FakePlayer.sleeve()
        FakePlayer(ctx).song("Night Drive", "Nova Signal", cover = cover).plays()
        home(Wallpaper.sample(ctx), "preview")
    }

    @Test fun glassIsClearWithoutABackdropAndFrostedWithOne() {
        val plain = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        val insideTile = plain.getPixel(250, 60)
        assertTrue("clear glass lets the wallpaper through", Color.alpha(insideTile) in 1..120)

        val screen = Wallpaper.screen(ctx)
        Wallpaper.store(ctx, Bitmap.createBitmap(screen.x, screen.y, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawColor(Color.rgb(20, 60, 160))
        })
        val frosted = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        val p = frosted.getPixel(250, 60)
        assertTrue("frosted glass still lets a moving wallpaper show faintly (${Color.alpha(p)})", Color.alpha(p) in 180..250)
        assertTrue("and takes its colour from the wallpaper", Color.blue(p) > Color.red(p))

        Prefs(ctx).clarity = 0
        assertEquals("no see-through asked for: opaque", 255, Color.alpha(render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0)).getPixel(250, 60)))
        Prefs(ctx).clarity = 100
        assertTrue(Color.alpha(render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0)).getPixel(250, 60)) < 180)
        Prefs(ctx).clarity = 30
    }

    @Test fun gapsBetweenTilesStayClear() {
        val shot = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        // The centre column is the gap between the clock tile and the pills.
        assertTrue(Color.alpha(shot.getPixel(w / 2, h / 4)) < 90)
    }

    @Test fun unplacedWidgetIsOneAlignTargetAndPlacedWidgetHasATilePerPiece() {
        val unplaced = WidgetRenderer.build(ctx, Kind.DOCK, 1, null, Point(w, h)).apply(ctx, FrameLayout(ctx))
        assertTrue("the whole widget takes the first tap", unplaced.hasOnClickListeners())
        assertEquals(null, unplaced.findViewById<View>(R.id.e0))

        val cal = Cal(0, 0, w, h, 0, 0)
        val placed = WidgetRenderer.build(ctx, Kind.DOCK, 1, cal, Point(w, h)).apply(ctx, FrameLayout(ctx))
        assertTrue("the frame itself no longer reacts", !placed.hasOnClickListeners() && !placed.isClickable)
        val pieces = WidgetRenderer.pieces(ctx, Kind.DOCK, Prefs(ctx), w, h, Date(NOON))
        assertEquals(listOf("dock1", "dock2", "dock3", "dock4", "search", "mic", "lens"), pieces.map { it.key })
        placed.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        placed.layout(0, 0, w, h)
        pieces.forEachIndexed { i, piece ->
            val tile = placed.findViewById<View>(WidgetRenderer.FRAME_IDS[i])
            val picture = placed.findViewById<View>(WidgetRenderer.PICTURE_IDS[i])
            assertEquals(View.VISIBLE, tile.visibility)
            assertTrue("${piece.key} takes its own taps", tile.hasOnClickListeners())
            val veil = placed.findViewById<View>(WidgetRenderer.VEIL_IDS[i])
            // HyperOS replayed view animations on every widget update, so nothing may move or scale.
            assertEquals(null, tile.stateListAnimator)
            assertEquals(null, picture.stateListAnimator)
            assertTrue("${piece.key}'s veil follows the press of its own frame", veil.isDuplicateParentStateEnabled && veil.parent === tile)
            assertEquals("a white button darkens, everything else lights up",
                if (piece.light) WidgetRenderer.VEIL_ON_LIGHT else WidgetRenderer.VEIL_ON_DARK, veil.backgroundTintList?.defaultColor)
            tile.isPressed = true
            assertTrue(veil.isPressed)
            assertTrue("pressing one tile leaves the others alone",
                WidgetRenderer.VEIL_IDS.filterIndexed { j, _ -> j != i }.none { placed.findViewById<View>(it)?.isPressed == true })
            assertEquals("the picture stays where it is", 1f, picture.scaleX)
            tile.isPressed = false
            assertEquals(piece.key, piece.bounds, android.graphics.Rect(tile.left, tile.top, tile.right, tile.bottom))
            assertTrue(tile.contentDescription.isNotEmpty())
        }
    }

    @Test fun everyPieceLiesInsideItsWidget() {
        for (kind in Kind.values()) for ((pw, ph) in listOf(1000 to 470, 1074 to 546, 1074 to 1156, 700 to 600, 560 to 260)) {
            if (kind == Kind.SHOPPING && ph < 470) continue   // smaller than its provider allows
            for (piece in WidgetRenderer.pieces(ctx, kind, Prefs(ctx), pw, ph, Date(NOON))) {
                val b = piece.box
                assertTrue("$kind ${piece.key} in ${pw}x$ph: $b", b.x >= 0 && b.y >= 0 && b.right <= pw && b.bottom <= ph && b.w > 8 && b.h > 8)
            }
        }
    }

    @Test fun placedAndUnplacedWidgetsShowTheSameTiles() {
        // Without a backdrop the glass does not depend on the position, so the two ways of
        // building a widget (one picture, or a view per piece) must paint the same thing.
        for (kind in Kind.values()) {
            val h = heightOf(kind)
            val whole = render(kind, null)
            val tiles = render(kind, Cal(0, 0, w, h, 0, 0))
            var differing = 0
            for (y in 0 until h - 80 step 3) for (x in 0 until w step 3) {     // the bottom strip holds the hint
                val a = whole.getPixel(x, y); val b = tiles.getPixel(x, y)
                if (kotlin.math.abs(Color.alpha(a) - Color.alpha(b)) > 24 || kotlin.math.abs(Color.red(a) - Color.red(b)) > 40) differing++
            }
            assertTrue("$kind: $differing sampled pixels differ", differing < 60)
        }
    }

    @Test fun dateFollowsTheRegionOfThePhone() {
        val cal = Cal(0, 0, w, h, 0, 0)
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.UK)
            val dayFirst = render(Kind.CLOCK, cal)
            Locale.setDefault(Locale.US)
            val monthFirst = render(Kind.CLOCK, cal)
            assertTrue("17/12 and 12/17 are painted differently", !dayFirst.sameAs(monthFirst))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test fun anEnglishPhoneWithACzechSimWritesTheDateAndTemperatureTheCzechWay() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            shadowOf(ctx.getSystemService(TelephonyManager::class.java)).setSimCountryIso("cz")
            assertEquals("CZ", Region.country(ctx))
            val prefs = Prefs(ctx)
            assertTrue(!Region.fahrenheit(ctx, prefs))
            val date = java.text.SimpleDateFormat(Region.datePattern(ctx, prefs), Locale.US).format(Date(NOON))
            assertTrue("day first with dots, got $date", Regex("""\d{1,2}\. ?12\. ?\d{2}""").matches(date))
            prefs.dateMode = "mdy"; prefs.unitMode = "F"
            assertEquals("MM/dd/yy", Region.datePattern(ctx, prefs))
            assertTrue(Region.fahrenheit(ctx, prefs))
        } finally {
            Locale.setDefault(before)
            shadowOf(ctx.getSystemService(TelephonyManager::class.java)).setSimCountryIso("")
            Prefs(ctx).apply { dateMode = Region.AUTO; unitMode = Region.AUTO }
        }
    }

    @Test fun everyTileCanBePointedAtAnotherApp() {
        val prefs = Prefs(ctx)
        assertEquals("builtin:system_settings", Actions.forKey(prefs, "profile"))
        assertEquals("the search bar opens the default browser, not a fixed app", "builtin:browser", Actions.forKey(prefs, "search"))
        assertEquals("search_line", Actions.iconFor(prefs, "search"))
        for (key in Prefs.TILE_NAMES.keys) {
            prefs.setAction(key, "app:org.example.$key")
            assertEquals("app:org.example.$key", Actions.forKey(prefs, key))
            prefs.setAction(key, Prefs.DEFAULT_ACTIONS.getValue(key))
        }
        prefs.setAction("search", "builtin:search")
        assertEquals("google_fill", Actions.iconFor(prefs, "search"))
        prefs.setAction("search", "builtin:browser")
        assertTrue(Actions.BUILTINS.keys.containsAll(Prefs.DEFAULT_ACTIONS.values.filter { it.startsWith("builtin:") }))
    }

    @Test fun searchOpensTheBrowserThatIsSetAsDefault() {
        val brave = ComponentName("com.brave.browser", "com.brave.browser.Main")
        shadowOf(ctx.packageManager).apply {
            addActivityIfNotPresent(brave)
            addIntentFilterForActivity(brave, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
            addIntentFilterForActivity(brave, IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT); addCategory(Intent.CATEGORY_BROWSABLE); addDataScheme("https")
            })
        }
        assertEquals("com.brave.browser", Actions.defaultBrowser(ctx))
        Actions.run(ctx, "builtin:browser")
        assertEquals(brave, shadowOf(ctx as android.app.Application).nextStartedActivity.component)
    }

    @Test fun weatherTileAsksForLocationUntilAPlaceIsKnown() {
        val cal = Cal(0, 0, w, h, 0, 0)
        val known = render(Kind.CLOCK, cal)
        Prefs(ctx).apply { lat = Float.NaN; lon = Float.NaN; autoPlace = true }
        val asking = render(Kind.CLOCK, cal)
        Prefs(ctx).autoPlace = false
        val manual = render(Kind.CLOCK, cal)
        assertTrue(!known.sameAs(asking))
        assertTrue("\"allow location\" and \"set city\" are different prompts", !asking.sameAs(manual))
    }

    @Test fun positionIsRoundedToAboutAKilometreAndSmallMovesAreIgnored() {
        val prefs = Prefs(ctx).apply { lat = Float.NaN; lon = Float.NaN; weatherAt = 5 }
        assertTrue(Locator.store(prefs, 49.195061, 16.606836))
        assertEquals(49.2f, prefs.lat, 0.0001f)
        assertEquals(16.61f, prefs.lon, 0.0001f)
        assertEquals("a new place needs new weather", 0L, prefs.weatherAt)
        prefs.weatherAt = 5
        assertTrue("a walk around the block is the same place", !Locator.store(prefs, 49.2101, 16.6201))
        assertEquals(49.2f, prefs.lat, 0.0001f)
        assertEquals(5L, prefs.weatherAt)
        assertTrue("another town is not", Locator.store(prefs, 50.0755, 14.4378))
        assertEquals(50.08f, prefs.lat, 0.0001f)
    }

    @Test fun backdropFromALiveWallpaperGoesAwayWithIt() {
        // No live wallpaper is set in this test environment.
        Prefs(ctx).backdrop = ""
        assertTrue(!Wallpaper.syncWithLiveWallpaper(ctx))
        Wallpaper.store(ctx, Wallpaper.sample(ctx))
        Prefs(ctx).backdrop = "picked"
        assertTrue("a picture chosen by hand is kept", !Wallpaper.syncWithLiveWallpaper(ctx) && Wallpaper.exists(ctx))
        Prefs(ctx).backdrop = "live:cz.astro.wallpaper:1"
        assertTrue("one taken from a live wallpaper is dropped once that wallpaper is gone", Wallpaper.syncWithLiveWallpaper(ctx))
        assertTrue(!Wallpaper.exists(ctx))
        assertEquals("", Prefs(ctx).backdrop)
    }

    @Test fun narrowGlyphsSitInTheMiddleOfTheirCell() {
        // "1" is three dots wide in a five-dot cell. Its ink must be centred like the ink of "8",
        // not pushed against the left edge of the cell.
        val paint = android.graphics.Paint().apply { typeface = ctx.resources.getFont(R.font.glassdot); textSize = 1000f }
        fun centre(s: String) = android.graphics.Rect().also { paint.getTextBounds(s, 0, s.length, it) }.exactCenterX()
        val full = centre("8")
        assertEquals(250f, full, 3f)
        for (glyph in listOf("1", "I", "!", "T")) assertEquals("'$glyph'", full, centre(glyph), 3f)
        assertEquals("every glyph advances by six dots", 600f, paint.measureText("1"), 1f)
    }

    @Test fun clockIsPaintedForTheGivenMinute() {
        val cal = Cal(0, 0, w, h, 0, 0)
        val a = render(Kind.CLOCK, cal, Date(NOON))
        val same = render(Kind.CLOCK, cal, Date(NOON + 20_000))
        val later = render(Kind.CLOCK, cal, Date(NOON + 60_000))
        assertTrue("same minute paints the same picture", a.sameAs(same))
        assertTrue("next minute paints different digits", !a.sameAs(later))
        // Bright dots sit in the clock tile; the tile alone is dim glass.
        val tile = dev.glass.widgets.core.ClockLayout(w.toFloat(), h.toFloat(), ctx.resources.displayMetrics.density).clockTile
        var white = 0
        for (y in tile.y.toInt() until tile.bottom.toInt() step 2) for (x in tile.x.toInt() until tile.right.toInt() step 2) {
            if (a.getPixel(x, y) == Color.WHITE) white++
        }
        assertTrue("digits are drawn in the clock tile ($white)", white > 500)
    }

    @Test fun systemClockModeUsesLauncherDrawnTextClocks() {
        val cal = Cal(0, 0, w, h, 0, 0)
        val painted = WidgetRenderer.build(ctx, Kind.CLOCK, 1, cal, Point(w, h)).apply(ctx, FrameLayout(ctx))
        assertEquals(View.GONE, painted.findViewById<View>(R.id.clock_box).visibility)
        Prefs(ctx).systemClock = true
        val system = WidgetRenderer.build(ctx, Kind.CLOCK, 1, cal, Point(w, h)).apply(ctx, FrameLayout(ctx))
        assertEquals(View.VISIBLE, system.findViewById<View>(R.id.clock_box).visibility)
        assertEquals(View.VISIBLE, system.findViewById<View>(R.id.date).visibility)
        // and the bitmap no longer carries digits, so the two never overlap
        val withoutDigits = render(Kind.CLOCK, cal)
        Prefs(ctx).systemClock = false
        assertTrue(!withoutDigits.sameAs(render(Kind.CLOCK, cal)))
    }

    @Test fun batteryLiquidIsClippedToTheRing() {
        assertEquals(41, WidgetRenderer.batteryLevel(ctx))
        val shot = render(Kind.INFO, Cal(0, 0, w, h, 0, 0))
        val ring = dev.glass.widgets.core.InfoLayout(w.toFloat(), h.toFloat(), ctx.resources.displayMetrics.density).batteryRing
        fun isAccent(p: Int) = Color.red(p) > 150 && Color.green(p) < 90
        val r = ring.w / 2 * 0.8f
        assertTrue("liquid at the bottom of the ring", isAccent(shot.getPixel(ring.cx.toInt(), (ring.cy + r * 0.8f).toInt())))
        assertTrue("no liquid above the 41 % line", !isAccent(shot.getPixel(ring.cx.toInt(), (ring.cy - r * 0.5f).toInt())))
        // The corner of the liquid's bounding square lies outside the circle.
        assertTrue("clipped to the circle", !isAccent(shot.getPixel((ring.cx - r * 0.92f).toInt(), (ring.cy + r * 0.92f).toInt())))
    }

    @Test fun accentColourChangesTheAccentDisc() {
        val red = render(Kind.CLOCK, Cal(0, 0, w, h, 0, 0))
        Prefs(ctx).accent = Color.rgb(47, 143, 216)
        val blue = render(Kind.CLOCK, Cal(0, 0, w, h, 0, 0))
        val x = w / 2 + 60; val y = 60   // inside the date disc, clear of the icon
        assertNotEquals(red.getPixel(x, y), blue.getPixel(x, y))
        assertTrue(Color.blue(blue.getPixel(x, y)) > Color.red(blue.getPixel(x, y)))
    }
}
