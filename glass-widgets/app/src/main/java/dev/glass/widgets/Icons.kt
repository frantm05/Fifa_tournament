package dev.glass.widgets

import android.content.Context

/** The bundled icon set. Icons ship inside the APK, so they cannot go missing at runtime. */
object Icons {
    /** Icons offered for the configurable buttons. */
    val PICKABLE = listOf(
        "phone_fill", "chat_lines", "message_2_fill", "message_3_fill", "chat_1_fill", "chat_3_fill", "mail_fill",
        "camera_fill", "camera_lens_fill", "image_fill", "gallery_fill", "youtube_fill", "google_fill",
        "facebook_fill", "instagram_line", "messenger_fill", "whatsapp_fill", "telegram_fill",
        "discord_fill", "twitter_x_fill", "tiktok_fill", "snapchat_fill", "reddit_fill", "linkedin_fill",
        "github_fill", "spotify_fill", "twitch_fill", "steam_fill", "chrome_fill",
        "global_fill", "mic_fill", "music_2_fill", "play_fill", "podcast_fill", "radio_fill", "speaker_hifi_fill", "headphone_fill", "gamepad_fill", "map_pin_fill",
        "map_fill", "compass_fill", "calendar_event_fill", "alarm_fill", "time_fill", "calculator_fill",
        "folder_fill", "file_list_fill", "sticky_note_fill", "wallet_fill", "bank_card_fill",
        "shopping_bag_fill", "basket_fill", "settings_3_fill", "user_fill", "home_fill", "notification_fill",
        "search_line", "wifi_fill", "bluetooth_fill", "sun_fill", "moon_clear_fill", "flashlight_fill",
    )

    fun id(ctx: Context, name: String): Int {
        val id = ctx.resources.getIdentifier("ic_$name", "drawable", ctx.packageName)
        return if (id != 0) id else R.drawable.ic_settings_3_fill
    }
}
