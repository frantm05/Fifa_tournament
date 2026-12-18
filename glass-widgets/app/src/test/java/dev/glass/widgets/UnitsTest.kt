package dev.glass.widgets

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class UnitsTest {
    @Test fun temperatureUnitFollowsTheRegion() {
        assertFalse(WeatherRepo.fahrenheit(Locale.forLanguageTag("cs-CZ")))
        assertFalse(WeatherRepo.fahrenheit(Locale.forLanguageTag("en-GB")))
        assertTrue(WeatherRepo.fahrenheit(Locale.forLanguageTag("en-US")))
    }

    @Test fun aUnitChosenInThePhonesRegionalPreferencesWins() {
        assertTrue(WeatherRepo.fahrenheit(Locale.forLanguageTag("cs-CZ-u-mu-fahrenhe")))
        assertFalse(WeatherRepo.fahrenheit(Locale.forLanguageTag("en-US-u-mu-celsius")))
    }
}
