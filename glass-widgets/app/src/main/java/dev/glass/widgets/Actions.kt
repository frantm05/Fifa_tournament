package dev.glass.widgets

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast

/** What a tap opens. Actions are strings: "app:<package>" or "builtin:<name>". */
object Actions {
    private const val GOOGLE = "com.google.android.googlequicksearchbox"

    val BUILTINS = linkedMapOf(
        "builtin:dial" to "Telefon (číselník)",
        "builtin:sms" to "Zprávy",
        "builtin:camera" to "Fotoaparát",
        "builtin:calendar" to "Kalendář",
        "builtin:alarms" to "Budíky",
        "builtin:search" to "Hledání Google",
        "builtin:settings" to "Nastavení Glass Widgets",
    )

    /** The action behind a tap key: configurable slots first, fixed tiles otherwise. */
    fun forKey(prefs: Prefs, key: String): String = when (key) {
        in Prefs.SLOT_KEYS -> prefs.slot(key).action
        "clock" -> "builtin:alarms"
        "date" -> "builtin:calendar"
        "weather" -> "builtin:weather"
        "network" -> "builtin:network"
        "battery" -> "builtin:battery"
        "profile" -> "builtin:settings"
        "search" -> "builtin:search"
        "mic" -> "builtin:voice"
        "lens" -> "builtin:lens"
        else -> "builtin:settings"
    }

    /** What a screen reader says for the piece [key]. */
    fun describe(ctx: Context, prefs: Prefs, key: String): String = when (key) {
        "clock" -> "Hodiny, otevře budíky"
        "date" -> "Datum, otevře kalendář"
        "weather" -> "Počasí"
        "network" -> "Síť"
        "battery" -> "Baterie"
        "profile" -> "Nastavení Glass Widgets"
        "search" -> "Hledání Google"
        "mic" -> "Hlasové hledání"
        "lens" -> "Google Lens"
        else -> label(ctx, forKey(prefs, key))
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
        if (action == "builtin:weather") {
            if (Prefs(ctx).hasPlace) {
                RefreshJob.now(ctx)
                Toast.makeText(ctx.applicationContext, "Aktualizuji počasí…", Toast.LENGTH_SHORT).show()
                return
            }
        }
        for (intent in candidates(ctx, action)) {
            try {
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: Exception) {
                // not installed or not allowed: try the next candidate
            }
        }
        Toast.makeText(ctx.applicationContext, "Nepodařilo se otevřít: ${label(ctx, action)}", Toast.LENGTH_SHORT).show()
    }

    private fun candidates(ctx: Context, action: String): List<Intent> {
        val pm = ctx.packageManager
        fun app(pkg: String) = pm.getLaunchIntentForPackage(pkg)
        // From the weather tile the settings open on the question the tile is waiting for.
        val settings = Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_ASK_LOCATION, action == "builtin:weather")
        return when (action) {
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
            "builtin:weather", "builtin:settings" -> listOf(settings)
            else -> listOfNotNull(app(action.removePrefix("app:")))
        }
    }
}
