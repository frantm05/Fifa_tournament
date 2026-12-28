package dev.glass.widgets

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast

/** What a tap opens. Actions are strings: "app:<package>" or "builtin:<name>". */
object Actions {
    private const val GOOGLE = "com.google.android.googlequicksearchbox"
    private val WEATHER_APPS = listOf("com.miui.weather2", "com.google.android.apps.weather", "com.sec.android.daemonapp")

    val BUILTINS = linkedMapOf(
        "builtin:browser" to "Výchozí prohlížeč",
        "builtin:search" to "Hledání Google",
        "builtin:voice" to "Hlasové hledání",
        "builtin:lens" to "Google Lens",
        "builtin:dial" to "Telefon (číselník)",
        "builtin:sms" to "Zprávy",
        "builtin:camera" to "Fotoaparát",
        "builtin:calendar" to "Kalendář",
        "builtin:alarms" to "Budíky",
        "builtin:weather" to "Aplikace Počasí (a obnovit data)",
        "builtin:system_settings" to "Nastavení telefonu",
        "builtin:network" to "Nastavení sítě",
        "builtin:battery" to "Baterie",
        "builtin:shopping" to "Nákupní seznam",
        "builtin:shopping_add" to "Nákupní seznam – přidat položku",
        "builtin:shopping_mic" to "Nákupní seznam – nadiktovat",
        "builtin:music" to "Přehrávač hudby",
        "builtin:settings" to "Nastavení Glass Widgets",
    )

    /** The action behind a tap key. Every tile can be pointed elsewhere in the settings. */
    fun forKey(prefs: Prefs, key: String): String = when (key) {
        in Prefs.SLOT_KEYS -> prefs.slot(key).action
        in Prefs.DEFAULT_ACTIONS -> prefs.action(key)
        "shopping", "shopping_mic", "shopping_add" -> "builtin:$key"
        else -> "builtin:settings"
    }

    /** What a screen reader says for the piece [key]. */
    fun describe(ctx: Context, prefs: Prefs, key: String): String {
        if (key.startsWith(ShoppingView.AGAIN)) return "Přidat na seznam: ${key.removePrefix(ShoppingView.AGAIN)}"
        val opens = label(ctx, forKey(prefs, key))
        return Prefs.TILE_NAMES[key]?.let { "$it, otevře: $opens" } ?: opens
    }

    /** The icon of a search-bar button: the chosen one, or one that fits what the button opens. */
    fun iconFor(prefs: Prefs, key: String): String = prefs.icon(key) ?: when (key) {
        "search" -> if (prefs.action(key) == "builtin:search") "google_fill" else "search_line"
        "mic" -> "mic_fill"
        else -> "camera_lens_fill"
    }

    fun label(ctx: Context, action: String): String {
        BUILTINS[action]?.let { return it }
        val pkg = action.removePrefix("app:")
        return try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            "$pkg (není nainstalováno)"
        }
    }

    fun run(ctx: Context, action: String) {
        if (action == "builtin:weather" && Prefs(ctx).hasPlace) RefreshJob.now(ctx)
        for (intent in candidates(ctx, action)) {
            try {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // not installed or not allowed: try the next candidate
            }
        }
        val message = if (action == "builtin:weather") "Počasí se aktualizuje. Aplikaci, kterou má dlaždice otevírat, vybereš v Glass Widgets."
        else "Nepodařilo se otevřít: ${label(ctx, action)}"
        Toast.makeText(ctx.applicationContext, message, Toast.LENGTH_LONG).show()
    }

    /** The package of the browser that opens web links by default, if one is set. */
    fun defaultBrowser(ctx: Context): String? {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val pkg = ctx.packageManager.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return pkg?.takeIf { it != "android" && !it.contains("resolver", ignoreCase = true) }
    }

    private fun musicSetup(ctx: Context) = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_SECTION, MainActivity.MUSIC)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    private fun candidates(ctx: Context, action: String): List<Intent> {
        val pm = ctx.packageManager
        fun app(pkg: String) = pm.getLaunchIntentForPackage(pkg)
        // From the weather tile the settings open on the question the tile is waiting for.
        val settings = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_LOCATION, action == "builtin:weather")
        return when (action) {
            "builtin:browser" -> listOfNotNull(
                defaultBrowser(ctx)?.let(::app),
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
                Intent(Intent.ACTION_WEB_SEARCH),
            )
            "builtin:system_settings" -> listOf(Intent(Settings.ACTION_SETTINGS))
            "builtin:dial" -> listOf(Intent(Intent.ACTION_DIAL))
            "builtin:sms" -> listOf(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
            "builtin:camera" -> listOf(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            "builtin:calendar" -> listOf(
                Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR),
                Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/${System.currentTimeMillis()}")),
            )
            "builtin:alarms" -> listOf(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            "builtin:network" -> listOf(Intent(Settings.ACTION_DATA_USAGE_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            "builtin:battery" -> listOf(Intent(Intent.ACTION_POWER_USAGE_SUMMARY), Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            "builtin:search" -> listOfNotNull(
                Intent("android.search.action.GLOBAL_SEARCH").setPackage(GOOGLE),
                app(GOOGLE),
                Intent(Intent.ACTION_WEB_SEARCH),
            )
            "builtin:voice" -> listOfNotNull(
                Intent("android.speech.action.WEB_SEARCH").setPackage(GOOGLE),
                Intent(Intent.ACTION_VOICE_COMMAND),
                app(GOOGLE),
            )
            "builtin:lens" -> listOfNotNull(
                Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).setPackage(GOOGLE),
                app("com.google.ar.lens"),
                app(GOOGLE),
            )
            // With a place known the tile opens a weather app; without one, the question it waits for.
            "builtin:weather" -> if (Prefs(ctx).hasPlace) WEATHER_APPS.mapNotNull(::app) else listOf(settings)
            "builtin:settings" -> listOf(settings)
            // Without access to what is playing there is nothing to control; the settings lead the user to it.
            "builtin:music" -> listOf(if (Music.allowed(ctx)) Intent(ctx, MusicActivity::class.java) else musicSetup(ctx))
            "builtin:music_output" -> listOf(Intent(ctx, MusicActivity::class.java).putExtra(MusicActivity.EXTRA_OUTPUT, true))
            "builtin:music_setup" -> listOf(musicSetup(ctx))
            "builtin:shopping", "builtin:shopping_add", "builtin:shopping_mic" ->
                listOf(Intent(ctx, ShoppingActivity::class.java).putExtra(ShoppingActivity.EXTRA_MODE, action.removePrefix("builtin:")))
            else -> listOfNotNull(app(action.removePrefix("app:")))
        }
    }
}
