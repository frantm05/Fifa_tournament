package dev.glass.widgets.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCodesTest {
    @Test fun clearSkyFollowsDayAndNight() {
        assertEquals("sun_fill", WeatherCodes.look(0, true).icon)
        assertEquals("moon_clear_fill", WeatherCodes.look(0, false).icon)
    }

    @Test fun everyWmoCodeHasAShortLabel() {
        val codes = listOf(0, 1, 2, 3, 45, 48, 51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 71, 73, 75, 77, 80, 81, 82, 85, 86, 95, 96, 99)
        codes.forEach {
            val look = WeatherCodes.look(it, true)
            assertTrue("$it -> ${look.label}", look.label.length in 3..8 && look.label != "WEATHER")
        }
    }

    @Test fun unknownCodeFallsBack() {
        assertEquals("WEATHER", WeatherCodes.look(1234, true).label)
    }
}
