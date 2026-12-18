package dev.glass.widgets

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Point
import android.os.BatteryManager
import android.view.View
import android.widget.FrameLayout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Date

/**
 * Paints the three widgets on a 1280x2772 screen where they sit on the owner's phone, over a
 * local picture of the wallpaper (src/debug/assets/demo_wall.jpg, not in the repository).
 * Writes build/shots/phone_home.png; skipped when the picture is not there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w465dp-h1008dp-440dpi")
class PhoneDemoTest {
    @Test fun paintsTheHomeScreen() {
        val picture = File("src/debug/assets/demo_wall.jpg")
        assumeTrue(picture.exists())
        val ctx: Context = RuntimeEnvironment.getApplication()
        val shots = File(System.getProperty("glass.shots") ?: "build/shots").apply { mkdirs() }
        ctx.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 33).putExtra(BatteryManager.EXTRA_SCALE, 100))
        Prefs(ctx).apply { name = "MATTHEW"; lat = 49.2f; lon = 16.61f; temp = -1.6f; weatherCode = 2; isDay = false }
        Wallpaper.store(ctx, BitmapFactory.decodeFile(picture.path))
        val home = BitmapFactory.decodeFile(File(ctx.filesDir, "wall.jpg").path).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(home)
        val now = Date(1_797_593_640_000L)
        listOf(Kind.CLOCK to 459, Kind.INFO to 1069, Kind.DOCK to 1665).forEach { (kind, top) ->
            val cal = Cal(103, top, 1074, 546, 0, 0)
            val view = WidgetRenderer.build(ctx, kind, 1, cal, Point(cal.w, cal.h), interactive = false, now = now)
                .apply(ctx, FrameLayout(ctx))
            view.measure(View.MeasureSpec.makeMeasureSpec(cal.w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(cal.h, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, cal.w, cal.h)
            canvas.save()
            canvas.translate(cal.x.toFloat(), cal.y.toFloat())
            view.draw(canvas)
            canvas.restore()
        }
        File(shots, "phone_home.png").outputStream().use { home.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
