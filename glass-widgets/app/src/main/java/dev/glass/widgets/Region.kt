package dev.glass.widgets

import android.content.Context
import android.icu.util.ULocale
import android.telephony.TelephonyManager
import android.text.format.DateFormat
import java.util.Locale

/**
 * The conventions of the country the phone is used in.
 *
 * The phone's language says little about that: a phone set to English (United States) in
 * Prague should still show °C and day.month. So the country comes from the SIM (its home
 * country), then from the mobile network, and only then from the language setting. Each
 * convention can also be fixed by hand in the settings.
 */
object Region {
    const val AUTO = "auto"

    /** Date formats offered in the settings: stored value to pattern. */
    val DATE_PATTERNS = linkedMapOf(
        "dmy_dot" to "dd.MM.yy", "dmy_slash" to "dd/MM/yy", "mdy" to "MM/dd/yy", "ymd" to "yy-MM-dd",
    )

    private val FAHRENHEIT = setOf("US", "BS", "BZ", "KY", "PW", "LR", "FM", "MH", "PR", "GU", "VI")

    /**
     * The language to dictate shopping in. A phone set to English is still used to say
     * "mléko" in Czechia, so the country decides where its language is known here.
     */
    fun speech(country: String): String = when (country) {
        "CZ" -> "cs-CZ"
        "SK" -> "sk-SK"
        else -> Locale.getDefault().toLanguageTag()
    }

    /** Upper-case ISO country code, or "" if nothing is known. */
    fun country(ctx: Context): String {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        val candidates = listOf(tm?.simCountryIso, tm?.networkCountryIso, Locale.getDefault().country)
        return candidates.firstOrNull { !it.isNullOrBlank() }.orEmpty().uppercase(Locale.ROOT)
    }

    /** @param mode [AUTO], "C" or "F" (Prefs.unitMode). */
    fun fahrenheit(mode: String, country: String, locale: Locale = Locale.getDefault()): Boolean = when (mode) {
        "C" -> false
        "F" -> true
        // A unit chosen in the phone's regional preferences (Android 14+) wins over the country.
        else -> when (locale.getUnicodeLocaleType("mu")) {
            "fahrenhe" -> true
            "celsius", "kelvin" -> false
            else -> country in FAHRENHEIT
        }
    }

    fun fahrenheit(ctx: Context, prefs: Prefs) = fahrenheit(prefs.unitMode, country(ctx))

    /** @param mode [AUTO] or a key of [DATE_PATTERNS] (Prefs.dateMode). */
    fun datePattern(mode: String, country: String): String {
        DATE_PATTERNS[mode]?.let { return it }
        // Order and separators as the country writes them, whatever language the phone speaks.
        val locale = if (country.isEmpty()) Locale.getDefault() else
            runCatching { ULocale.addLikelySubtags(ULocale("und", country)).toLocale() }.getOrDefault(Locale.getDefault())
        return DateFormat.getBestDateTimePattern(locale, "ddMMyy")
    }

    fun datePattern(ctx: Context, prefs: Prefs) = datePattern(prefs.dateMode, country(ctx))
}
