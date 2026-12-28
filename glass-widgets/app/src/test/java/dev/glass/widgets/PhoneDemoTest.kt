package dev.glass.widgets

import android.appwidget.AppWidgetHostView
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Point
import android.os.BatteryManager
import android.view.View
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.Date

/**
 * Paints the three widgets on a 1280x2772 screen where they sit on the owner's phone, over a
 * local picture of the wallpaper (src/debug/assets/demo_wall.jpg, not in the repository).
 * Writes build/shots/phone_*.png; skipped when the picture is not there.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w465dp-h1008dp-440dpi")
class PhoneDemoTest {
    @Test fun paintsTheHomeScreen() {
        val picture = File("src/debug/assets/demo_wall.jpg")
        assumeTrue(picture.exists())
        val ctx: Context = RuntimeEnvironment.getApplication()
        ctx.sendStickyBroadcast(Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 33).putExtra(BatteryManager.EXTRA_SCALE, 100))
        Prefs(ctx).apply { name = "MATTHEW"; lat = 49.2f; lon = 16.61f; temp = -1.6f; weatherCode = 2; isDay = false; clarity = 51; blur = 78; tone = -24 }
        Wallpaper.store(ctx, BitmapFactory.decodeFile(picture.path))
        paint(ctx, "phone_home", Cal(103, 459, 1074, 546, 0, 0) to Kind.CLOCK, Cal(103, 1069, 1074, 546, 0, 0) to Kind.INFO, Cal(103, 1665, 1074, 546, 0, 0) to Kind.DOCK)

        // The shopping list, four rows tall, on a page of its own: in use, just ticked, all empty, not placed yet.
        val place = Cal(103, 459, 1074, 1156, 0, 0) to Kind.SHOPPING
        paint(ctx, "phone_shopping_empty", place)
        Shopping.add(ctx, "Mléko 2 l, Chléb, Kuřecí prsa 500 g, Toaletní papír 8 ks, Vejce 10 ks, Máslo, Banány 6 ks")
        Shopping.items(ctx).takeLast(3).forEach { Shopping.toggle(ctx, it.id) }
        Shopping.settle(ctx)
        paint(ctx, "phone_shopping", place)
        Shopping.toggle(ctx, Shopping.items(ctx)[1].id)
        paint(ctx, "phone_shopping_ticked", place)
        paint(ctx, "phone_shopping_unplaced", place, placed = false)
        for (mode in listOf(ShoppingActivity.MODE_ADD, ShoppingActivity.MODE_LIST)) {
            val activity = Robolectric.buildActivity(ShoppingActivity::class.java, Intent().putExtra(ShoppingActivity.EXTRA_MODE, mode)).setup().get()
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val shot = BitmapFactory.decodeFile(File(shots, "phone_shopping.png").path).copy(Bitmap.Config.ARGB_8888, true)
            Canvas(shot).apply { drawColor(0x73000000); activity.window.decorView.draw(this) }
            File(shots, "phone_panel_$mode.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** The music player in every state the design was approved in, and its panel. */
    @Test fun paintsThePlayer() {
        val picture = File("src/debug/assets/demo_wall.jpg")
        assumeTrue(picture.exists())
        val ctx: Context = RuntimeEnvironment.getApplication()
        Prefs(ctx).apply { clarity = 51; blur = 78; tone = -24 }
        Wallpaper.store(ctx, BitmapFactory.decodeFile(picture.path))
        val place = Cal(103, 459, 1074, 1156, 0, 0) to Kind.MUSIC
        val sleeve = BitmapFactory.decodeFile("src/debug/assets/demo_cover.png") ?: FakePlayer.sleeve()
        paint(ctx, "phone_music_connect", place)
        FakePlayer.allow(ctx, true)
        paint(ctx, "phone_music_new", place)
        ctx.getSystemService(android.media.AudioManager::class.java).setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 10, 0)
        val player = FakePlayer(ctx).song("Night Drive", "Nova Signal", cover = sleeve).plays()
        paint(ctx, "phone_music", place)
        paint(ctx, "phone_music_unplaced", place, placed = false)
        panel("phone_music", "phone_panel_music")
        player.song("Echo Chamber (Extended Version)", "The Long Distance Runners").pauses(160_000)
        paint(ctx, "phone_music_paused", place)
        player.song("Epizoda 48 – Příběh čerstvě pražené kávy", "Ranní káva", cover = null) { putString(android.media.MediaMetadata.METADATA_KEY_GENRE, "Podcast") }.plays(50_000)
        paint(ctx, "phone_music_podcast", place)
        panel("phone_music_podcast", "phone_panel_podcast")
        player.song("Půlnoční vlak", "Modrá zóna", cover = sleeve).pauses()
        Music.Last.save(ctx, Music.read(ctx))
        shadowOf(ctx.getSystemService(android.media.session.MediaSessionManager::class.java)).clearControllers()
        paint(ctx, "phone_music_idle", place)
    }

    /** The player's panel over the picture [behind]. */
    private fun panel(behind: String, name: String) {
        val c = Robolectric.buildActivity(MusicActivity::class.java).setup()
        repeat(5) { Thread.sleep(200); shadowOf(android.os.Looper.getMainLooper()).idle() }
        val shot = BitmapFactory.decodeFile(File(shots, "$behind.png").path).copy(Bitmap.Config.ARGB_8888, true)
        Canvas(shot).apply { drawColor(0x73000000); c.get().window.decorView.draw(this) }
        File(shots, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        c.pause().stop().destroy()
    }

    private val shots = File(System.getProperty("glass.shots") ?: "build/shots").apply { mkdirs() }

    private fun paint(ctx: Context, name: String, vararg widgets: Pair<Cal, Kind>, placed: Boolean = true) {
        val home = BitmapFactory.decodeFile(File(ctx.filesDir, "wall.jpg").path).copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(home)
        val now = Date(1_797_593_640_000L)
        widgets.forEach { (cal, kind) ->
            val view = WidgetRenderer.build(ctx, kind, 1, cal.takeIf { placed }, Point(cal.w, cal.h), interactive = !placed, now = now)
                .apply(ctx, AppWidgetHostView(ctx))
            view.measure(View.MeasureSpec.makeMeasureSpec(cal.w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(cal.h, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, cal.w, cal.h)
            canvas.save()
            canvas.translate(cal.x.toFloat(), cal.y.toFloat())
            view.draw(canvas)
            canvas.restore()
        }
        File(shots, "$name.png").outputStream().use { home.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
