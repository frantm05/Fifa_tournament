#!/usr/bin/env python3
"""Converts Phosphor icons (MIT) into Android vector drawables (res/drawable/ic_*.xml)
and adds the few icons drawn for this app (CUSTOM).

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
    "youtube_fill": "youtube-logo-fill", "google_fill": "google-logo-bold",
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
    # shopping list
    "basket_fill": "basket-fill", "plus_line": "plus-bold", "check_fill": "check-fat-fill",
    "close_line": "x-bold", "drag_line": "dots-six-vertical-bold",
    # music player
    "play_fill": "play-fill", "pause_fill": "pause-fill", "speaker_high_fill": "speaker-high-fill",
    "speaker_low_fill": "speaker-low-fill", "speaker_hifi_fill": "speaker-hifi-fill",
    "phone_speaker_fill": "device-mobile-speaker-fill", "podcast_fill": "microphone-stage-fill", "radio_fill": "broadcast-fill",
    # weather
    "sun_fill": "sun-fill", "moon_clear_fill": "moon-fill", "sun_cloudy_fill": "cloud-sun-fill",
    "moon_cloudy_fill": "cloud-moon-fill", "cloudy_fill": "cloud-fill", "cloudy_2_fill": "cloud-fill",
    "foggy_fill": "cloud-fog-fill", "mist_fill": "cloud-fog-fill", "drizzle_fill": "cloud-rain-fill",
    "rainy_fill": "cloud-rain-fill", "showers_fill": "cloud-rain-fill", "heavy_showers_fill": "cloud-rain-fill",
    "snowy_fill": "cloud-snow-fill", "thunderstorms_fill": "cloud-lightning-fill", "hail_fill": "cloud-snow-fill",
}

# Drawn for this app where Phosphor has nothing that reads well small. Phosphor's Facebook logo
# is an "f" cut out of a filled circle, which turns into a blob on a round button: a plain "f".
CUSTOM = {
    "facebook_fill": "M146,230V146h28a8,8,0,0,0,7.9-6.7l4-24A8,8,0,0,0,178,106H146V88c0-12.5,6.5-20,21-20h13a8,8,0,0,0,8-8V36.6"
                     "a8,8,0,0,0-6.9-7.9A150,150,0,0,0,161,27c-32.5,0-53,20.5-53,54v25H82a8,8,0,0,0-8,8v24a8,8,0,0,0,8,8h26v84"
                     "a8,8,0,0,0,8,8h22A8,8,0,0,0,146,230Z",
}

# Next and previous: Phosphor's own bar is square, which looks foreign beside its round play and
# pause. Here it is Phosphor's play triangle with a bar as round as the ones of the pause icon.
SKIP_BAR = "M213.6,35.8a16,16,0,0,1,16,16V204.2a16,16,0,0,1-32,0V51.8A16,16,0,0,1,213.6,35.8Z"
SKIP = """    <group%s>
        <group android:scaleX="0.9" android:scaleY="0.9" android:translateX="-31.2" android:translateY="12.8">
            <path android:fillColor="#FFFFFFFF" android:pathData="%s" />
        </group>
        <path android:fillColor="#FFFFFFFF" android:pathData="%s" />
    </group>"""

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
    for name, d in CUSTOM.items():
        body = '    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />' % d
        (dst / ("ic_" + name + ".xml")).write_text(TEMPLATE % body)
    play = re.search(r'<path[^>]*\sd="([^"]+)"', (src / "fill/play-fill.svg").read_text()).group(1)
    for name, mirrored in (("skip_next_fill", ""), ("skip_prev_fill", ' android:pivotX="128" android:scaleX="-1"')):
        (dst / ("ic_" + name + ".xml")).write_text(TEMPLATE % (SKIP % (mirrored, play, SKIP_BAR)))
    print("wrote", len(ICONS), "Phosphor icons and", len(CUSTOM), "of our own, and the two skip icons")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
