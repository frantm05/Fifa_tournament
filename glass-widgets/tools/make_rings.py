#!/usr/bin/env python3
"""Draws the moving parts of the music player as drawables: res/drawable/music_ring.xml (how far
the song is) and music_volume*.xml (how loud it is).

They follow a level: the widget only tells the launcher how many dots to light. New pictures
sent every few seconds would pile up in the launcher until Android refuses the widget.
Only the lit dots are here; the unlit ones are part of the picture below (see MusicView).

The numbers are those of RecordLayout in core/Layout.kt, in its units.
Usage: python3 make_rings.py <res/drawable dir>
"""
import math, pathlib, sys

DIAL, DOTS, RING_R, DOT = 692, 60, 315, 15
BEADS, BEADS_R, BEAD, SPREAD, STRIP_X, STRIP_W, STRIP_H = 9, 424, 16, 13, 394, 48, 228
HEAD = 1.55   # the last lit dot, where the song is now

def circle(cx, cy, d):
    r = d / 2
    return "M%.2f,%.2fa%.2f,%.2f 0 1,0 %.2f,0a%.2f,%.2f 0 1,0 -%.2f,0z" % (cx - r, cy, r, r, d, r, r, d)

def vector(w, h, path):
    return """<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="%ddp" android:height="%ddp" android:viewportWidth="%d" android:viewportHeight="%d">
    <path android:fillColor="#FFFFFFFF" android:pathData="%s" />
</vector>
""" % (w // 4, h // 4, w, h, path)

def levels(dst, name, count, picture):
    items = ['    <item android:drawable="@android:color/transparent" android:maxLevel="0" />']
    for n in range(1, count + 1):
        (dst / ("%s_%02d.xml" % (name, n))).write_text(picture(n))
        items.append('    <item android:drawable="@drawable/%s_%02d" android:maxLevel="%d" />' % (name, n, n))
    (dst / (name + ".xml")).write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n<!-- Made by tools/make_rings.py. The level is the number of lit dots. -->\n'
        '<level-list xmlns:android="http://schemas.android.com/apk/res/android">\n' + "\n".join(items) + "\n</level-list>\n")

def ring():
    """One level list per dot, all in one layer list. The launcher keeps a bitmap as large as the
    whole ring for every vector it has ever drawn, which sixty of them would make 120 MB; it keeps
    nothing for shapes."""
    size = DOT * HEAD
    shrink = "%.3f%%" % ((1 - 1 / HEAD) / 2 * 100)
    oval = '<shape android:shape="oval"><solid android:color="#FFFFFFFF" /></shape>'
    out = ['<?xml version="1.0" encoding="utf-8"?>', '<!-- Made by tools/make_rings.py. The level is the number of lit dots; the last one is larger. -->',
           '<layer-list xmlns:android="http://schemas.android.com/apk/res/android" android:paddingMode="stack">']
    for i in range(DOTS):
        a = math.radians(-90 + 360 * i / DOTS)
        x, y = (DIAL / 2 + RING_R * f(a) - size / 2 for f in (math.cos, math.sin))
        left, top, right, bottom = ("%.3f%%" % (100 * v / DIAL) for v in (x, y, DIAL - x - size, DIAL - y - size))
        out.append(f"""    <item><inset android:insetLeft="{left}" android:insetTop="{top}" android:insetRight="{right}" android:insetBottom="{bottom}"><level-list>
        <item android:drawable="@android:color/transparent" android:maxLevel="{i}" />
        <item android:maxLevel="{i + 1}">{oval}</item>
        <item android:maxLevel="{DOTS}"><inset android:inset="{shrink}">{oval}</inset></item>
    </level-list></inset></item>""")
    return "\n".join(out + ["</layer-list>", ""])

def volume(n):
    at = lambda i: math.radians(SPREAD - 2 * SPREAD * i / (BEADS - 1))   # quiet at the bottom
    return vector(STRIP_W, STRIP_H, "".join(circle(BEADS_R * math.cos(at(i)) - STRIP_X, STRIP_H / 2 + BEADS_R * math.sin(at(i)), BEAD) for i in range(n)))

if __name__ == "__main__":
    out = pathlib.Path(sys.argv[1])
    (out / "music_ring.xml").write_text(ring())
    levels(out, "music_volume", BEADS, volume)
    print("wrote the ring and", BEADS, "volumes")
