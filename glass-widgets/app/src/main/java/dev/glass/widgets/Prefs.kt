package dev.glass.widgets

import android.content.Context

/** A configurable round button: which icon it shows, what it opens and how it is painted. */
data class Slot(val icon: String, val action: String, val style: String) {
    fun encode() = "$icon|$action|$style"

    companion object {
        const val GLASS = "glass"
        const val ACCENT = "accent"
        const val WHITE = "white"
        val STYLES = listOf(GLASS, ACCENT, WHITE)

        fun decode(s: String): Slot? = s.split("|").takeIf { it.size == 3 }?.let { Slot(it[0], it[1], it[2]) }
    }
}

/**
 * Where a widget sits on screen, in pixels, learned from a tap (see TapActivity).
 * [optW]/[optH] remember the launcher-reported size at that moment so a resize is noticed.
 */
data class Cal(val x: Int, val y: Int, val w: Int, val h: Int, val optW: Int, val optH: Int)

class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("glass", Context.MODE_PRIVATE)

    var name: String
        get() = sp.getString("name", "FRIEND")!!
        set(v) = sp.edit().putString("name", v).apply()
    var greeting: String
        get() = sp.getString("greeting", "HELLO,")!!
        set(v) = sp.edit().putString("greeting", v).apply()
    var accent: Int
        get() = sp.getInt("accent", DEFAULT_ACCENT)
        set(v) = sp.edit().putInt("accent", v).apply()

    /** 0..100, how strongly the wallpaper behind the glass is blurred. */
    var blur: Int
        get() = sp.getInt("blur", 55)
        set(v) = sp.edit().putInt("blur", v).apply()

    /** 0..100, how much of the live wallpaper shows through the frosted glass. */
    var clarity: Int
        get() = sp.getInt("clarity", 30)
        set(v) = sp.edit().putInt("clarity", v).apply()

    /** -100..100: below zero darkens the glass, above zero makes it milkier. */
    var tone: Int
        get() = sp.getInt("tone2", 6)
        set(v) = sp.edit().putInt("tone2", v).apply()

    /**
     * Where the stored backdrop came from: "" for none, "picked" for a picture the user chose,
     * or "live:<package>:<version>" when it was taken from the active live wallpaper.
     */
    var backdrop: String
        get() = sp.getString("backdrop", "")!!
        set(v) = sp.edit().putString("backdrop", v).apply()

    /**
     * false: dot-matrix digits painted by this app every minute (the original look).
     * true: system-font TextClocks drawn by the launcher, which tick even if the app is killed.
     */
    var systemClock: Boolean
        get() = sp.getBoolean("systemClock", false)
        set(v) = sp.edit().putBoolean("systemClock", v).apply()

    /** true: the weather follows the phone's location; false: the city chosen in the app. */
    var autoPlace: Boolean
        get() = sp.getBoolean("autoPlace", true)
        set(v) = sp.edit().putBoolean("autoPlace", v).apply()
    /** The settings screen asks for the location permission by itself only once. */
    var askedLocation: Boolean
        get() = sp.getBoolean("askedLocation", false)
        set(v) = sp.edit().putBoolean("askedLocation", v).apply()
    var placeAt: Long
        get() = sp.getLong("placeAt", 0)
        set(v) = sp.edit().putLong("placeAt", v).apply()

    var city: String
        get() = sp.getString("city", "")!!
        set(v) = sp.edit().putString("city", v).apply()
    var lat: Float
        get() = sp.getFloat("lat", Float.NaN)
        set(v) = sp.edit().putFloat("lat", v).apply()
    var lon: Float
        get() = sp.getFloat("lon", Float.NaN)
        set(v) = sp.edit().putFloat("lon", v).apply()
    val hasPlace get() = !lat.isNaN() && !lon.isNaN()

    var temp: Float
        get() = sp.getFloat("temp", Float.NaN)
        set(v) = sp.edit().putFloat("temp", v).apply()
    /** "C" or "F": the unit the stored temperature is in. */
    var tempUnit: String
        get() = sp.getString("tempUnit", "C")!!
        set(v) = sp.edit().putString("tempUnit", v).apply()
    /** "auto" (by country), "C" or "F": the unit the user wants; see Region. */
    var unitMode: String
        get() = sp.getString("unitMode", Region.AUTO)!!
        set(v) = sp.edit().putString("unitMode", v).apply()
    /** "auto" (by country) or a key of Region.DATE_PATTERNS. */
    var dateMode: String
        get() = sp.getString("dateMode", Region.AUTO)!!
        set(v) = sp.edit().putString("dateMode", v).apply()
    var weatherCode: Int
        get() = sp.getInt("wcode", -1)
        set(v) = sp.edit().putInt("wcode", v).apply()
    var isDay: Boolean
        get() = sp.getBoolean("isDay", true)
        set(v) = sp.edit().putBoolean("isDay", v).apply()
    /** The phone's version if it refused to change the volume from the widget (see VolumeLock), else "". */
    var volumeLock: String
        get() = sp.getString("volumeLock", "")!!
        set(v) = sp.edit().putString("volumeLock", v).apply()

    var weatherAt: Long
        get() = sp.getLong("weatherAt", 0)
        set(v) = sp.edit().putLong("weatherAt", v).apply()

    /** The way of passing buttons that worked for the player [pkg], if it was not the usual one (see Music). */
    fun musicWay(pkg: String): String? = sp.getString("way_$pkg", null)

    fun setMusicWay(pkg: String, way: String) = sp.edit().putString("way_$pkg", way).apply()

    fun slot(key: String): Slot =
        sp.getString("slot_$key", null)?.let(Slot::decode) ?: DEFAULT_SLOTS.getValue(key)

    fun setSlot(key: String, slot: Slot) = sp.edit().putString("slot_$key", slot.encode()).apply()

    /** What a tap on the fixed tile [key] opens (an Actions string). */
    fun action(key: String): String = sp.getString("act_$key", null) ?: DEFAULT_ACTIONS.getValue(key)

    /** The player to open when nothing plays, if the user has picked one. */
    val chosenPlayer: String? get() = sp.getString("act_music_app", null)?.takeIf { it.startsWith("app:") }

    fun setAction(key: String, action: String) = sp.edit().putString("act_$key", action).apply()

    /** The icon of a search-bar button, or null for the default that fits its action. */
    fun icon(key: String): String? = sp.getString("icon_$key", null)

    fun setIcon(key: String, icon: String) = sp.edit().putString("icon_$key", icon).apply()

    fun cal(id: Int): Cal? = sp.getString("cal_$id", null)?.split(",")?.mapNotNull { it.toIntOrNull() }
        ?.takeIf { it.size == 6 }?.let { Cal(it[0], it[1], it[2], it[3], it[4], it[5]) }

    fun setCal(id: Int, c: Cal) =
        sp.edit().putString("cal_$id", listOf(c.x, c.y, c.w, c.h, c.optW, c.optH).joinToString(",")).apply()

    fun clearCal(id: Int) = sp.edit().remove("cal_$id").apply()

    fun clearAllCals() {
        val e = sp.edit()
        sp.all.keys.filter { it.startsWith("cal_") }.forEach { e.remove(it) }
        e.apply()
    }

    companion object {
        const val DEFAULT_ACCENT = 0xFFCC3228.toInt()

        /** Keys in the order the settings screen lists them. */
        val SLOT_KEYS = listOf("dock1", "dock2", "dock3", "dock4", "social1", "social2")
        val SLOT_NAMES = mapOf(
            "dock1" to "Dock – 1. tlačítko", "dock2" to "Dock – 2. tlačítko",
            "dock3" to "Dock – 3. tlačítko", "dock4" to "Dock – 4. tlačítko",
            "social1" to "Profil – levé tlačítko", "social2" to "Profil – pravé tlačítko",
        )
        /** The tiles whose look is fixed but whose tap can be pointed anywhere. */
        val TILE_NAMES = linkedMapOf(
            "clock" to "Hodiny", "date" to "Datum", "weather" to "Počasí",
            "network" to "Síť", "battery" to "Baterie", "profile" to "Profil (dlaždice s pozdravem)",
            "search" to "Hledání – celý řádek", "mic" to "Hledání – mikrofon", "lens" to "Hledání – pravé tlačítko",
            "music_app" to "Přehrávač – aplikace, když nic nehraje",
        )
        val DEFAULT_ACTIONS = mapOf(
            "clock" to "builtin:alarms", "date" to "builtin:calendar", "weather" to "builtin:weather",
            "network" to "builtin:network", "battery" to "builtin:battery", "profile" to "builtin:system_settings",
            "search" to "builtin:browser", "mic" to "builtin:voice", "lens" to "builtin:lens",
            "music_app" to "app:" + Music.APPLE_MUSIC,
        )
        /** Tiles of the search bar: they also have an icon that can be changed. */
        val ICON_TILES = listOf("search", "mic", "lens")
        val DEFAULT_SLOTS = mapOf(
            "dock1" to Slot("phone_fill", "builtin:dial", Slot.GLASS),
            "dock2" to Slot("chat_lines", "builtin:sms", Slot.GLASS),
            "dock3" to Slot("camera_fill", "builtin:camera", Slot.GLASS),
            "dock4" to Slot("youtube_fill", "app:com.google.android.youtube", Slot.ACCENT),
            "social1" to Slot("facebook_fill", "app:com.facebook.katana", Slot.WHITE),
            "social2" to Slot("instagram_line", "app:com.instagram.android", Slot.ACCENT),
        )
    }
}
