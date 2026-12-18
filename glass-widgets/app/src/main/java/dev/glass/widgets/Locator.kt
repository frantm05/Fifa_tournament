package dev.glass.widgets

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The phone's own position for the weather tile, so no city has to be typed.
 *
 * Only the approximate location is asked for, and it is rounded to about a kilometre before
 * it is stored or sent to the weather service. Without the "all the time" permission Android
 * hands a position over only while the app is in front, so it is also refreshed whenever the
 * settings are open or a widget is tapped.
 */
object Locator {
    private const val FRESH_MS = 2 * 60 * 60 * 1000L

    fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun allowedInBackground(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED

    /**
     * Stores the phone's position if the weather follows it and Android allows reading it now.
     * @param wait ask for a new fix (up to a few seconds) when nothing recent is known; must then
     *   be called off the main thread.
     * @return true if the stored place moved far enough to matter for the weather.
     */
    fun update(ctx: Context, wait: Boolean): Boolean {
        val prefs = Prefs(ctx)
        if (!prefs.autoPlace || !allowed(ctx)) return false
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return false
        var best = lastKnown(lm)
        if (wait && (best == null || System.currentTimeMillis() - best.time > FRESH_MS)) {
            best = current(lm) ?: best
        }
        best ?: return false
        return store(prefs, best.latitude, best.longitude)
    }

    /** Rounds to 0.01° (about 1 km) and stores; public for tests. */
    fun store(prefs: Prefs, latitude: Double, longitude: Double): Boolean {
        val lat = (latitude * 100).roundToInt() / 100f
        val lon = (longitude * 100).roundToInt() / 100f
        val moved = !prefs.hasPlace || abs(lat - prefs.lat) > 0.045f || abs(lon - prefs.lon) > 0.045f
        prefs.placeAt = System.currentTimeMillis()
        if (!moved) return false
        prefs.lat = lat; prefs.lon = lon
        prefs.city = ""
        prefs.weatherAt = 0   // the stored weather belongs to the old place
        return true
    }

    private fun lastKnown(lm: LocationManager): Location? {
        var best: Location? = null
        for (provider in lm.getProviders(true)) {
            val l = try { lm.getLastKnownLocation(provider) } catch (e: SecurityException) { null } ?: continue
            if (best == null || l.time > best.time) best = l
        }
        return best
    }

    private fun current(lm: LocationManager): Location? {
        val enabled = lm.getProviders(true)
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in enabled } ?: return null
        val done = CountDownLatch(1)
        var result: Location? = null
        val cancel = CancellationSignal()
        val executor = Executors.newSingleThreadExecutor()
        try {
            lm.getCurrentLocation(provider, cancel, executor) { result = it; done.countDown() }
            done.await(8, TimeUnit.SECONDS)
        } catch (e: SecurityException) {
            // permission was taken away in the meantime
        } finally {
            cancel.cancel()
            executor.shutdown()
        }
        return result
    }
}
