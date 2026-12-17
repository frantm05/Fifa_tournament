package dev.glass.widgets.core

/** What the weather tile shows for a WMO weather code (the codes Open-Meteo returns). */
data class WeatherLook(val label: String, val icon: String)

object WeatherCodes {
    fun look(code: Int, isDay: Boolean): WeatherLook = when (code) {
        0 -> WeatherLook("CLEAR", if (isDay) "sun_fill" else "moon_clear_fill")
        1 -> WeatherLook("MCLEAR", if (isDay) "sun_fill" else "moon_clear_fill")
        2 -> WeatherLook("PCLOUDY", if (isDay) "sun_cloudy_fill" else "moon_cloudy_fill")
        3 -> WeatherLook("CLOUDY", "cloudy_fill")
        45, 48 -> WeatherLook("FOG", "foggy_fill")
        51, 53, 55, 56, 57 -> WeatherLook("DRIZZLE", "drizzle_fill")
        61, 63 -> WeatherLook("RAIN", "rainy_fill")
        65 -> WeatherLook("HVY RAIN", "heavy_showers_fill")
        66, 67 -> WeatherLook("FRZ RAIN", "hail_fill")
        71, 73, 75, 77 -> WeatherLook("SNOW", "snowy_fill")
        80, 81 -> WeatherLook("SHOWERS", "showers_fill")
        82 -> WeatherLook("HVY RAIN", "heavy_showers_fill")
        85, 86 -> WeatherLook("SNOW", "snowy_fill")
        95 -> WeatherLook("STORM", "thunderstorms_fill")
        96, 99 -> WeatherLook("HAIL", "thunderstorms_fill")
        else -> WeatherLook("WEATHER", "cloudy_2_fill")
    }
}
