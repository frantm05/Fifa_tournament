#!/usr/bin/env python3
"""Converts Remix Icon SVGs into Android vector drawables (res/drawable/ic_*.xml).

Usage: python3 make_icons.py <remixicon/icons dir> <res/drawable dir>
"""
import pathlib, re, sys

ICONS = """
phone-fill message-2-fill message-3-fill chat-1-fill chat-3-fill mail-fill camera-fill camera-lens-fill
image-fill gallery-fill youtube-fill google-fill facebook-fill instagram-line messenger-fill whatsapp-fill
telegram-fill discord-fill twitter-x-fill tiktok-fill snapchat-fill reddit-fill linkedin-fill github-fill
spotify-fill netflix-fill twitch-fill steam-fill chrome-fill global-fill mic-fill music-2-fill
headphone-fill gamepad-fill map-pin-fill map-fill compass-fill calendar-event-fill calendar-2-fill
alarm-fill time-fill calculator-fill folder-fill file-list-fill sticky-note-fill wallet-fill
bank-card-fill shopping-bag-fill settings-3-fill user-fill home-fill notification-fill search-line
refresh-line sim-card-2-fill flashlight-fill wifi-fill bluetooth-fill
sun-fill moon-clear-fill sun-cloudy-fill moon-cloudy-fill cloudy-fill cloudy-2-fill foggy-fill mist-fill
drizzle-fill rainy-fill showers-fill heavy-showers-fill snowy-fill thunderstorms-fill hail-fill
""".split()

TEMPLATE = """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp"
    android:height="24dp"
    android:viewportWidth="24"
    android:viewportHeight="24">
%s
</vector>
"""

def main(src, dst):
    src, dst = pathlib.Path(src), pathlib.Path(dst)
    index = {p.stem: p for p in src.glob("*/*.svg")}
    for name in ICONS:
        svg = index[name].read_text()
        paths = re.findall(r'<path[^>]*\sd="([^"]+)"', svg)
        assert paths, name
        body = "\n".join('    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />' % d for d in paths)
        out = dst / ("ic_" + name.replace("-", "_") + ".xml")
        out.write_text(TEMPLATE % body)
    print("wrote", len(ICONS), "icons")

if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
