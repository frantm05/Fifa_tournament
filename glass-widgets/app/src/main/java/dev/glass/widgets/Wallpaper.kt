package dev.glass.widgets

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.ImageDecoder
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.view.WindowManager
import dev.glass.widgets.core.Blur
import dev.glass.widgets.core.centerCrop
import java.io.File
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Keeps the picture the glass is made from.
 *
 * A widget cannot see what the launcher draws behind it. For a live wallpaper this app knows
 * (see [KNOWN_LIVE]) it takes the home-screen picture straight from that wallpaper's own
 * files; otherwise the user hands the app the wallpaper or a screenshot of an empty home
 * screen. The picture is stored at screen size in `wall.jpg`, and a small pre-blurred copy
 * in `frost.png` is what the tiles sample.
 */
object Wallpaper {
    /** The frost image is this many times smaller than the screen. */
    const val SCALE = 8

    /**
     * Live wallpapers whose home screen is a still picture with moving light on top, and the
     * asset that holds that picture. It is shown centre-cropped at 1:1, exactly as [store] crops.
     */
    val KNOWN_LIVE = mapOf("cz.astro.wallpaper" to "red_plate.jpg")

    /** Prefixes of [Prefs.backdrop]: found by itself, or picked in the app while Android did not report it as set. */
    private const val AUTO = "live:"
    private const val FORCED = "liveforced:"

    private var cached: Bitmap? = null
    private var cachedStamp = 0L

    private fun wallFile(ctx: Context) = File(ctx.filesDir, "wall.jpg")
    private fun frostFile(ctx: Context) = File(ctx.filesDir, "frost.png")

    fun exists(ctx: Context) = frostFile(ctx).exists()

    /** Changes whenever the picture behind the glass does. */
    fun stamp(ctx: Context): Long = frostFile(ctx).lastModified()

    /** Physical screen size in portrait pixels: the space tap coordinates are reported in. */
    fun screen(ctx: Context): Point {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        return Point(min(b.width(), b.height()), max(b.width(), b.height()))
    }

    /** The package of the live wallpaper that is set right now, or null for a still picture. */
    fun livePackage(ctx: Context): String? = try {
        WallpaperManager.getInstance(ctx).wallpaperInfo?.packageName
    } catch (e: Exception) {
        null
    }

    /** The known live wallpapers that are installed, whether or not one of them is set. */
    fun installedKnown(ctx: Context): List<String> = KNOWN_LIVE.keys.filter {
        try { ctx.packageManager.getPackageInfo(it, 0); true } catch (e: Exception) { false }
    }

    /**
     * Keeps the backdrop in step with the live wallpaper: takes the picture of a known one,
     * and drops such a picture again once that wallpaper is no longer set. A picture the user
     * chose by hand is left alone. Reads and blurs a picture, so call off the main thread.
     * @return true if the backdrop changed and the widgets need repainting.
     */
    @Synchronized
    fun syncWithLiveWallpaper(ctx: Context): Boolean {
        val prefs = Prefs(ctx)
        val current = prefs.backdrop
        val pkg = livePackage(ctx)
        if (current.startsWith(FORCED)) {
            // Chosen by hand in the app: only follow updates of that wallpaper's files.
            return useLive(ctx, current.split(":")[1], FORCED)
        }
        if (pkg != null && pkg in KNOWN_LIVE) {
            return if (current == "picked") false else useLive(ctx, pkg, AUTO)
        }
        if (!current.startsWith(AUTO)) return false
        clear(ctx)
        return true
    }

    /** Takes the backdrop from the known live wallpaper [pkg] because the user said so. */
    @Synchronized
    fun useLiveWallpaper(ctx: Context, pkg: String): Boolean {
        Prefs(ctx).backdrop = ""
        return useLive(ctx, pkg, if (livePackage(ctx) == pkg) AUTO else FORCED)
    }

    private fun useLive(ctx: Context, pkg: String, mode: String): Boolean {
        val prefs = Prefs(ctx)
        val asset = KNOWN_LIVE[pkg] ?: return false
        return try {
            val stamp = "$mode$pkg:${ctx.packageManager.getPackageInfo(pkg, 0).lastUpdateTime}:${screen(ctx)}"
            if (prefs.backdrop == stamp && exists(ctx)) return false
            val picture = ctx.createPackageContext(pkg, 0).assets.open(asset).use { BitmapFactory.decodeStream(it) }
                ?: return false
            store(ctx, picture)
            prefs.backdrop = stamp
            true
        } catch (e: Exception) {
            false   // the wallpaper app is gone or changed its files: keep whatever backdrop there is
        }
    }

    /** Whether the stored backdrop was taken from a live wallpaper's own picture. */
    fun fromLive(ctx: Context) = Prefs(ctx).backdrop.let { it.startsWith(AUTO) || it.startsWith(FORCED) }

    /** Stores [uri] centre-cropped to the screen, as a launcher would show it. */
    fun import(ctx: Context, uri: Uri) {
        val screen = screen(ctx)
        val src = ImageDecoder.createSource(ctx.contentResolver, uri)
        val decoded = ImageDecoder.decodeBitmap(src) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val s = max(screen.x.toFloat() / info.size.width, screen.y.toFloat() / info.size.height)
            if (s < 1f) d.setTargetSize(ceil(info.size.width * s).toInt(), ceil(info.size.height * s).toInt())
        }
        store(ctx, decoded)
        Prefs(ctx).backdrop = "picked"
    }

    /** Stores [picture] centre-cropped to the screen and rebuilds the frost. */
    fun store(ctx: Context, picture: Bitmap) {
        val screen = screen(ctx)
        val crop = centerCrop(picture.width, picture.height, screen.x, screen.y)
        val cropped = Bitmap.createBitmap(
            picture, crop.x.roundToInt(), crop.y.roundToInt(),
            min(crop.w.roundToInt(), picture.width - crop.x.roundToInt()),
            min(crop.h.roundToInt(), picture.height - crop.y.roundToInt()),
        )
        val wall = Bitmap.createScaledBitmap(cropped, screen.x, screen.y, true)
        wallFile(ctx).outputStream().use { wall.compress(Bitmap.CompressFormat.JPEG, 93, it) }
        buildFrost(ctx)
    }

    /** A red nebula with stars and a few bright clouds: a wallpaper to try the glass on. */
    fun sample(ctx: Context): Bitmap {
        val screen = screen(ctx)
        val w = screen.x.toFloat(); val h = screen.y.toFloat()
        val bmp = Bitmap.createBitmap(screen.x, screen.y, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, w, h,
            intArrayOf(0xFF3A0B09.toInt(), 0xFFB83A30.toInt(), 0xFF5E1410.toInt(), 0xFF1E0605.toInt()),
            floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
        canvas.drawPaint(paint)
        val rnd = java.util.Random(3)
        repeat(14) {
            val cx = rnd.nextFloat() * w; val cy = rnd.nextFloat() * h; val r = w * (0.12f + rnd.nextFloat() * 0.22f)
            val glow = if (it % 3 == 0) 0x66FFB0A0 else 0x55200404
            paint.shader = RadialGradient(cx, cy, r, glow, glow and 0x00FFFFFF, Shader.TileMode.CLAMP)
            canvas.drawCircle(cx, cy, r, paint)
        }
        paint.shader = null
        repeat(900) {
            paint.color = Color.argb(60 + rnd.nextInt(180), 255, 225, 220)
            canvas.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * h, w * (0.0006f + rnd.nextFloat() * 0.0022f), paint)
        }
        return bmp
    }

    /** Re-creates the blurred copy; call after the blur setting changes. */
    fun buildFrost(ctx: Context) {
        val file = wallFile(ctx)
        if (!file.exists()) return
        var bmp = BitmapFactory.decodeFile(file.path) ?: return
        // Halve step by step: one big bilinear jump would alias stars and fine detail.
        var factor = 1
        while (factor < SCALE) {
            bmp = Bitmap.createScaledBitmap(bmp, max(1, bmp.width / 2), max(1, bmp.height / 2), true)
            factor *= 2
        }
        val w = bmp.width; val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        Blur.blur(px, w, h, (Prefs(ctx).blur / 100f * 9).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        frostFile(ctx).outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        synchronized(this) { cached = out; cachedStamp = frostFile(ctx).lastModified() }
    }

    fun frost(ctx: Context): Bitmap? = synchronized(this) {
        val file = frostFile(ctx)
        if (!file.exists()) return null
        if (cached == null || cachedStamp != file.lastModified()) {
            cached = BitmapFactory.decodeFile(file.path)
            cachedStamp = file.lastModified()
        }
        cached
    }

    /** A sharp piece of the stored wallpaper, used behind the previews in the app. */
    fun region(ctx: Context, rect: Rect): Bitmap? {
        val file = wallFile(ctx)
        if (!file.exists()) return null
        return try {
            val decoder = BitmapRegionDecoder.newInstance(file.path)
            val bounds = Rect(0, 0, decoder.width, decoder.height)
            if (!bounds.contains(rect)) return null
            decoder.decodeRegion(rect, null)
        } catch (e: Exception) {
            null
        }
    }

    fun clear(ctx: Context) {
        wallFile(ctx).delete()
        frostFile(ctx).delete()
        Prefs(ctx).backdrop = ""
        synchronized(this) { cached = null }
    }

    /** Makes the stored picture the system wallpaper, so glass and wallpaper match exactly. */
    fun applyAsSystemWallpaper(ctx: Context): Boolean {
        val bmp = BitmapFactory.decodeFile(wallFile(ctx).path) ?: return false
        WallpaperManager.getInstance(ctx).setBitmap(bmp, null, true, WallpaperManager.FLAG_SYSTEM)
        return true
    }
}
