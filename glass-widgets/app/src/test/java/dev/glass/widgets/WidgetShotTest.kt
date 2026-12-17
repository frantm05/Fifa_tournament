package dev.glass.widgets

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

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

    @Before fun setUp() {
        ctx = RuntimeEnvironment.getApplication()
        Wallpaper.clear(ctx)
        Prefs(ctx).apply { name = "MATTHEW"; city = "Praha"; lat = 50.08f; lon = 14.43f; temp = 0.4f; weatherCode = 3 }
    }

    private fun render(kind: Kind, cal: Cal?): Bitmap {
        val rv = WidgetRenderer.build(ctx, kind, 1, cal, Point(w, h), interactive = cal == null)
        // TextClock only shows the time once it is attached to a window.
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = rv.apply(ctx, host)
        host.addView(view)
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(out))
        return out
    }

    private fun demoWallpaper(): Bitmap? {
        val file = File("src/debug/assets/demo_wall.jpg")
        return if (file.exists()) BitmapFactory.decodeFile(file.path) else null
    }

    /** Draws all three widgets onto [wall] the way they would sit on a home screen. */
    private fun home(wall: Bitmap, prefix: String) {
        val screen = Wallpaper.screen(ctx)
        Wallpaper.store(ctx, wall)
        val home = BitmapFactory.decodeFile(File(ctx.filesDir, "wall.jpg").path).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(home)
        Kind.values().forEachIndexed { i, kind ->
            val cal = Cal((screen.x - w) / 2, 330 + i * (h + 60), w, h, 0, 0)
            val shot = render(kind, cal)
            assertEquals(w, shot.width)
            canvas.drawBitmap(shot, cal.x.toFloat(), cal.y.toFloat(), null)
            val tile = Bitmap.createBitmap(home, cal.x, cal.y, w, h)
            File(shots, "${prefix}_${kind.name.lowercase()}.png").outputStream().use { tile.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        File(shots, "${prefix}_home.png").outputStream().use { home.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun rendersEveryWidgetOnAWallpaper() {
        home(Wallpaper.sample(ctx), "preview")
        demoWallpaper()?.let { home(it, "demo") }   // optional local picture, not in the repo
    }

    @Test fun tilesAreTranslucentWithoutWallpaperAndOpaqueFrostWithIt() {
        val plain = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        val insideTile = plain.getPixel(250, 60)
        assertTrue("plain glass lets the wallpaper through", Color.alpha(insideTile) in 1..200)

        val screen = Wallpaper.screen(ctx)
        Wallpaper.store(ctx, Bitmap.createBitmap(screen.x, screen.y, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawColor(Color.rgb(20, 60, 160))
        })
        val frosted = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        val p = frosted.getPixel(250, 60)
        assertEquals("frosted glass is opaque", 255, Color.alpha(p))
        assertTrue("and takes its colour from the wallpaper", Color.blue(p) > Color.red(p))
    }

    @Test fun gapsBetweenTilesStayClear() {
        val shot = render(Kind.CLOCK, Cal(40, 300, w, h, 0, 0))
        // The centre column is the gap between the clock tile and the pills.
        assertTrue(Color.alpha(shot.getPixel(w / 2, h / 4)) < 90)
    }

    @Test fun uncalibratedWidgetShowsTheAlignHintAndNoTapTargets() {
        val rv = WidgetRenderer.build(ctx, Kind.DOCK, 1, null, Point(w, h))
        val view = rv.apply(ctx, FrameLayout(ctx))
        assertEquals(View.GONE, view.findViewById<View>(R.id.t0).visibility)
        val calibrated = WidgetRenderer.build(ctx, Kind.DOCK, 1, Cal(0, 0, w, h, 0, 0), Point(w, h)).apply(ctx, FrameLayout(ctx))
        assertEquals(View.VISIBLE, calibrated.findViewById<View>(R.id.t0).visibility)
        assertEquals(View.VISIBLE, calibrated.findViewById<View>(R.id.t6).visibility)
        assertEquals(View.GONE, calibrated.findViewById<View>(R.id.t7).visibility)
        assertTrue(calibrated.findViewById<View>(R.id.t0).hasOnClickListeners())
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
