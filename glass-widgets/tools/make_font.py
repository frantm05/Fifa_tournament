#!/usr/bin/env python3
"""Generates GlassDot, a 5x7 dot-matrix TrueType font used by every widget.

Glyph bitmaps for printable ASCII come from oled-font-5x7 (MIT, column-encoded,
bit 0 = top row). The degree sign and the accented capitals of the European languages in
Latin script are built here: Czech for the shopping list, the rest for titles of songs.
Usage: python3 make_font.py <out.ttf>
"""
import math, re, sys, pathlib
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

HERE = pathlib.Path(__file__).parent
PITCH = 100          # distance between dot centres, font units
RADIUS = 50          # dots touch, like the original widgets
ADVANCE = 6 * PITCH  # 5 dots + 1 dot of spacing
LEFT = PITCH // 2    # centre of column 0

def load_ascii():
    src = (HERE / "oled-font-5x7.js").read_text()
    src = re.sub(r"//.*", "", src.split("fontData")[1])       # comments contain "[" and "]"
    data = [int(h, 16) for h in re.findall(r"0x([0-9A-Fa-f]{2})", src.split("]")[0])]
    glyphs = {}
    for i in range(len(data) // 5):
        cols = data[i * 5:i * 5 + 5]
        dots = {(c, r) for c in range(5) for r in range(8) if cols[c] >> r & 1}
        glyphs[0x20 + i] = dots
    return glyphs

def rows(*lines, top=0):
    return {(c, top + r) for r, line in enumerate(lines) for c, ch in enumerate(line) if ch == "#"}

ACUTE = rows("...#.", "..#..", top=-2)
CARON = rows(".#.#.", "..#..", top=-2)
RING = rows("..#..", ".#.#.", "..#..", top=-3)
DOTS = rows(".#.#.", top=-2)
GRAVE = rows(".#...", "..#..", top=-2)
CIRCUMFLEX = rows("..#..", ".#.#.", top=-2)
TILDE = rows(".##.#", "#.##.", top=-3)
DOUBLE_ACUTE = rows("..#.#", ".#.#.", top=-2)
DOT = rows("..#..", top=-2)
BREVE = rows("#...#", ".###.", top=-2)
CEDILLA = rows("..#..", ".#...", top=7)
OGONEK = rows("...#.", "...##", top=7)
BEFORE_L = rows("...#.", "..#..", top=0)
ACCENTED = {
    "Á": ("A", ACUTE), "É": ("E", ACUTE), "Í": ("I", ACUTE), "Ó": ("O", ACUTE),
    "Ú": ("U", ACUTE), "Ý": ("Y", ACUTE), "Č": ("C", CARON), "Ď": ("D", CARON),
    "Ě": ("E", CARON), "Ň": ("N", CARON), "Ř": ("R", CARON), "Š": ("S", CARON),
    "Ť": ("T", CARON), "Ž": ("Z", CARON), "Ů": ("U", RING),
    "Ä": ("A", DOTS), "Ë": ("E", DOTS), "Ï": ("I", DOTS), "Ö": ("O", DOTS), "Ü": ("U", DOTS), "Ÿ": ("Y", DOTS),
    "À": ("A", GRAVE), "È": ("E", GRAVE), "Ì": ("I", GRAVE), "Ò": ("O", GRAVE), "Ù": ("U", GRAVE),
    "Â": ("A", CIRCUMFLEX), "Ê": ("E", CIRCUMFLEX), "Î": ("I", CIRCUMFLEX), "Ô": ("O", CIRCUMFLEX), "Û": ("U", CIRCUMFLEX),
    "Ã": ("A", TILDE), "Ñ": ("N", TILDE), "Õ": ("O", TILDE), "Å": ("A", RING), "Ő": ("O", DOUBLE_ACUTE), "Ű": ("U", DOUBLE_ACUTE),
    "Ć": ("C", ACUTE), "Ń": ("N", ACUTE), "Ś": ("S", ACUTE), "Ź": ("Z", ACUTE), "Ŕ": ("R", ACUTE), "Ĺ": ("L", ACUTE),
    "Ż": ("Z", DOT), "İ": ("I", DOT), "Ğ": ("G", BREVE), "Ă": ("A", BREVE),
    "Ç": ("C", CEDILLA), "Ş": ("S", CEDILLA), "Ą": ("A", OGONEK), "Ę": ("E", OGONEK),
    "Ľ": ("L", BEFORE_L),
}
# Letters that are not a base with something added.
OTHER = {
    "Ø": rows(".####", "#..##", "#.#.#", "#.#.#", "#.#.#", "##..#", "####."),
    "Ł": rows(".#...", ".#...", ".#.#.", ".##..", "##...", ".#...", ".####"),
    "Đ": rows("####.", ".#..#", ".#..#", "###.#", ".#..#", ".#..#", "####."),
    "Æ": rows(".####", "#.#..", "#.#..", "#####", "#.#..", "#.#..", "#.###"),
    "Œ": rows(".####", "#.#..", "#.#..", "#.###", "#.#..", "#.#..", ".####"),
    "¿": rows("..#..", ".....", "..#..", ".#...", "#....", "#...#", ".###."),
    "¡": rows("..#..", ".....", "..#..", "..#..", "..#..", "..#..", "..#.."),
}

def circle(pen, cx, cy, r):
    n = 8
    k = r / math.cos(math.pi / n)
    pts = []
    for i in range(n):
        a_off = -(2 * math.pi * (i + 0.5) / n)   # clockwise = filled in TrueType
        a_on = -(2 * math.pi * (i + 1) / n)
        pts.append(((cx + k * math.cos(a_off), cy + k * math.sin(a_off)),
                    (cx + r * math.cos(a_on), cy + r * math.sin(a_on))))
    pen.moveTo((cx + r, cy))
    for off, on in pts:
        pen.qCurveTo(off, on)
    pen.closePath()

def bearing(dots):
    """Left side bearing: where the ink really starts. Renderers place a glyph's left edge at
    this value, so a glyph whose first columns are empty (1, I, :) would otherwise slide left."""
    return min(c for c, _ in dots) * PITCH + LEFT - RADIUS if dots else 0

def draw(dots):
    pen = TTGlyphPen(None)
    for c, r in sorted(dots):
        circle(pen, LEFT + c * PITCH, (6 - r) * PITCH + RADIUS, RADIUS)
    return pen.glyph()

def main(out):
    ascii_glyphs = load_ascii()
    chars = {cp: dots for cp, dots in ascii_glyphs.items() if cp <= 0x7E}
    chars[0xB0] = rows(".##..", "#..#.", "#..#.", ".##..")          # degree
    chars[ord("0")] = rows(".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###.")   # no slash
    chars[ord("3")] = rows(".###.", "#...#", "....#", "..##.", "....#", "#...#", ".###.")
    for cp in range(ord("a"), ord("z") + 1):                         # widgets are all-caps
        chars[cp] = chars[cp - 32]
    for ch, (base, accent) in ACCENTED.items():
        chars[ord(ch)] = ascii_glyphs[ord(base)] | accent
        if len(ch.lower()) == 1:
            chars[ord(ch.lower())] = chars[ord(ch)]                  # widgets are all-caps
    for ch, dots in OTHER.items():
        chars[ord(ch)] = dots
        if ch.lower() != ch:
            chars[ord(ch.lower())] = dots
    names, cmap, glyphs, metrics = [".notdef"], {}, {}, {}
    box = rows("#####", "#...#", "#...#", "#...#", "#...#", "#...#", "#####")
    glyphs[".notdef"] = draw(box)
    metrics[".notdef"] = (ADVANCE, bearing(box))
    seen = {}
    for cp in sorted(chars):
        key = frozenset(chars[cp])
        if key in seen:
            cmap[cp] = seen[key]
            continue
        name = "uni%04X" % cp
        seen[key] = name
        names.append(name); cmap[cp] = name
        glyphs[name] = draw(chars[cp])
        metrics[name] = (ADVANCE, bearing(chars[cp]))
    fb = FontBuilder(1000, isTTF=True)
    fb.setupGlyphOrder(names)
    fb.setupCharacterMap(cmap)
    fb.setupGlyf(glyphs)
    fb.setupHorizontalMetrics(metrics)
    fb.setupHorizontalHeader(ascent=800, descent=-100)
    fb.setupNameTable({"familyName": "GlassDot", "styleName": "Regular"})
    fb.setupOS2(sTypoAscender=800, sTypoDescender=-100, sTypoLineGap=0,
                usWinAscent=1000, usWinDescent=100, sCapHeight=700, sxHeight=500)
    fb.setupPost(isFixedPitch=1)
    fb.save(out)
    print("wrote", out, len(names), "glyphs")

if __name__ == "__main__":
    main(sys.argv[1])
