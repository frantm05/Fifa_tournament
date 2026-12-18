package dev.glass.widgets

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class UnitsTest {
    @Test fun temperatureUnitFollowsTheCountryNotTheLanguage() {
        // A phone set to English (United States) that is used in Czechia.
        assertFalse(Region.fahrenheit(Region.AUTO, "CZ", Locale.US))
        assertFalse(Region.fahrenheit(Region.AUTO, "GB", Locale.US))
        assertTrue(Region.fahrenheit(Region.AUTO, "US", Locale.forLanguageTag("cs-CZ")))
    }

    @Test fun aUnitChosenInThePhonesRegionalPreferencesWinsOverTheCountry() {
        assertTrue(Region.fahrenheit(Region.AUTO, "CZ", Locale.forLanguageTag("cs-CZ-u-mu-fahrenhe")))
        assertFalse(Region.fahrenheit(Region.AUTO, "US", Locale.forLanguageTag("en-US-u-mu-celsius")))
    }

    @Test fun aUnitChosenInTheAppWinsOverEverything() {
        assertFalse(Region.fahrenheit("C", "US", Locale.US))
        assertTrue(Region.fahrenheit("F", "CZ", Locale.forLanguageTag("cs-CZ")))
    }

    @Test fun aStoredTemperatureIsShownInTheWantedUnit() {
        assertEquals("0°C", WidgetRenderer.temperature(32f, "F", fahrenheit = false))
        assertEquals("32°F", WidgetRenderer.temperature(0f, "C", fahrenheit = true))
        assertEquals("-2°C", WidgetRenderer.temperature(-1.6f, "C", fahrenheit = false))
    }
}
