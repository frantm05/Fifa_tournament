package dev.glass.widgets

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

data class Place(val name: String, val detail: String, val lat: Float, val lon: Float)

/** Weather from Open-Meteo: free, no account, no API key. Call off the main thread. */
object WeatherRepo {
    private const val MAX_AGE_MS = 40 * 60 * 1000L

    /** @return true if new data was stored. */
    fun refresh(ctx: Context, force: Boolean = false): Boolean {
        val prefs = Prefs(ctx)
        Locator.update(ctx, wait = true)   // a move to another place resets weatherAt
        if (!prefs.hasPlace) return false
        val unit = if (fahrenheit(Locale.getDefault())) "F" else "C"
        if (!force && unit == prefs.tempUnit && System.currentTimeMillis() - prefs.weatherAt < MAX_AGE_MS) return false
        val json = get(
            "https://api.open-meteo.com/v1/forecast?latitude=${prefs.lat}&longitude=${prefs.lon}" +
                "&current=temperature_2m,weather_code,is_day&timezone=auto" +
                if (unit == "F") "&temperature_unit=fahrenheit" else ""
        )
        val current = JSONObject(json).getJSONObject("current")
        prefs.tempUnit = unit
        prefs.temp = current.getDouble("temperature_2m").toFloat()
        prefs.weatherCode = current.getInt("weather_code")
        prefs.isDay = current.optInt("is_day", 1) == 1
        prefs.weatherAt = System.currentTimeMillis()
        return true
    }

    /**
     * Whether temperatures are shown in Fahrenheit: the unit chosen in the phone's regional
     * preferences if there is one, otherwise what the region uses.
     */
    fun fahrenheit(locale: Locale): Boolean = when (locale.getUnicodeLocaleType("mu")) {
        "fahrenhe" -> true
        "celsius", "kelvin" -> false
        else -> locale.country in FAHRENHEIT_REGIONS
    }

    private val FAHRENHEIT_REGIONS = setOf("US", "BS", "BZ", "KY", "PW", "LR", "FM", "MH", "PR", "GU", "VI")

    fun search(query: String): List<Place> {
        val json = get(
            "https://geocoding-api.open-meteo.com/v1/search?count=8&language=cs&format=json&name=" +
                URLEncoder.encode(query, "UTF-8")
        )
        val results = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).map { i ->
            val r = results.getJSONObject(i)
            val detail = listOf(r.optString("admin1"), r.optString("country")).filter { it.isNotBlank() }.joinToString(", ")
            Place(r.getString("name"), detail, r.getDouble("latitude").toFloat(), r.getDouble("longitude").toFloat())
        }
    }

    private fun get(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        try {
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}
