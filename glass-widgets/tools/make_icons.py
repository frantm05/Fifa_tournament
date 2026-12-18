#!/usr/bin/env python3
"""Converts Phosphor icons (MIT) into Android vector drawables (res/drawable/ic_*.xml).

The drawable names are the ones the app has used since 1.0 (they are stored in the
settings of installed widgets), so each maps to the Phosphor icon that replaces it.

Usage: python3 make_icons.py <@phosphor-icons/core>/assets <res/drawable dir>
"""
import pathlib, re, sys

ICONS = {
    # communication
    "phone_fill": "phone-fill", "chat_lines": "chat-circle-text-fill", "message_2_fill": "chat-fill",
    "message_3_fill": "chat-teardrop-fill", "chat_1_fill": "chat-circle-fill", "chat_3_fill": "chat-circle-dots-fill",
    "mail_fill": "envelope-simple-fill",
    # camera and pictures
    "camera_fill": "camera-fill", "camera_lens_fill": "aperture-fill", "image_fill": "image-fill",
    "gallery_fill": "images-fill",
    # brands
    "youtube_fill": "youtube-logo-fill", "google_fill": "google-logo-bold", "facebook_fill": "facebook-logo-fill",
    "instagram_line": "instagram-logo-bold", "messenger_fill": "messenger-logo-fill",
    "whatsapp_fill": "whatsapp-logo-fill", "telegram_fill": "telegram-logo-fill", "discord_fill": "discord-logo-fill",
    "twitter_x_fill": "x-logo-bold", "tiktok_fill": "tiktok-logo-fill", "snapchat_fill": "snapchat-logo-fill",
    "reddit_fill": "reddit-logo-fill", "linkedin_fill": "linkedin-logo-fill", "github_fill": "github-logo-fill",
    "spotify_fill": "spotify-logo-fill", "twitch_fill": "twitch-logo-fill", "steam_fill": "steam-logo-fill",
    "chrome_fill": "google-chrome-logo-fill",
    # everyday
    "global_fill": "globe-simple-fill", "mic_fill": "microphone-fill", "music_2_fill": "music-notes-fill",
    "headphone_fill": "headphones-fill", "gamepad_fill": "game-controller-fill", "map_pin_fill": "map-pin-fill",
    "map_fill": "map-trifold-fill", "compass_fill": "compass-fill", "calendar_event_fill": "calendar-check-fill",
    "calendar_2_fill": "calendar-dots-fill", "alarm_fill": "alarm-fill", "time_fill": "clock-fill",
    "calculator_fill": "calculator-fill", "folder_fill": "folder-fill", "file_list_fill": "file-text-fill",
    "sticky_note_fill": "note-fill", "wallet_fill": "wallet-fill", "bank_card_fill": "credit-card-fill",
    "shopping_bag_fill": "shopping-bag-fill", "settings_3_fill": "gear-fill", "user_fill": "user-fill",
    "home_fill": "house-fill", "notification_fill": "bell-fill", "search_line": "magnifying-glass-bold",
    "refresh_line": "arrows-clockwise-bold", "sim_card_2_fill": "sim-card-fill", "flashlight_fill": "lightning-fill",
    "wifi_fill": "wifi-high-bold", "bluetooth_fill": "bluetooth-bold", "gps_fill": "gps-fix-fill",
    # weather
    "sun_fill": "sun-fill", "moon_clear_fill": "moon-fill", "sun_cloudy_fill": "cloud-sun-fill",
    "moon_cloudy_fill": "cloud-moon-fill", "cloudy_fill": "cloud-fill", "cloudy_2_fill": "cloud-fill",
    "foggy_fill": "cloud-fog-fill", "mist_fill": "cloud-fog-fill", "drizzle_fill": "cloud-rain-fill",
    "rainy_fill": "cloud-rain-fill", "showers_fill": "cloud-rain-fill", "heavy_showers_fill": "cloud-rain-fill",
    "snowy_fill": "cloud-snow-fill", "thunderstorms_fill": "cloud-lightning-fill", "hail_fill": "cloud-snow-fill",
}

TEMPLATE = """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="256"
    android:viewportHeight="256">
%s
</vector>
"""

def main(src, dst):
    src, dst = pathlib.Path(src), pathlib.Path(dst)
    for name, icon in ICONS.items():
        weight = icon.rsplit("-", 1)[1]
        svg = (src / weight / (icon + ".svg")).read_text()
        paths = re.findall(r'<path[^>]*\sd="([^"]+)"', svg)
        assert paths and "<circle" not in svg and "<rect" not in svg and "<line" not in svg, icon
        body = "\n".join('    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />' % d for d in paths)
        (dst / ("ic_" + name + ".xml")).write_text(TEMPLATE % body)
    print("wrote", len(ICONS), "icons")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
