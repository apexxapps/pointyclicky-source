#!/usr/bin/env python3
"""The Android icon, made from the iOS one (Twin's mapping: an adaptive icon).

The iOS icon (PointyClicky/Resources/Assets.xcassets/AppIcon.appiconset/icon.png) is pixel art on
the app's ink: the mark (the wordmark, the magnifying glass and the clicking hand) on one flat
colour. This reads it at its own pixel grid and writes the mark, pixel for pixel, as vectors:

  res/drawable/ic_launcher_mark.xml   the adaptive icon's foreground, and the launch screen's icon
  res/drawable/ic_launcher_mono.xml   the same in one colour, for themed icons
  res/drawable/ic_stat_mark.xml       the notification's small icon: the mark's silhouette

The background layer is the ink (@color/ink). The mark takes the same share of the visible circle
(72 of the 108 dp) as of the iOS square, made smaller only if its corners would leave the 66 dp
safe zone. Run from android/:  ~/.venvs/twin/bin/python tools/icon.py
"""
from __future__ import annotations

import math
from collections import Counter, defaultdict
from functools import reduce
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent.parent
IOS = HERE.parent / "PointyClicky/Resources/Assets.xcassets/AppIcon.appiconset/icon.png"
RES = HERE / "app/src/main/res/drawable"


def grid(im: Image.Image) -> int:
    """The art's pixel size: the greatest common divisor of every run of one colour."""
    w, h = im.size
    px = im.load()
    runs = []
    for y in range(0, h, 7):
        c = 1
        for x in range(1, w):
            if px[x, y] == px[x - 1, y]:
                c += 1
            else:
                runs.append(c); c = 1
        runs.append(c)
    return reduce(math.gcd, runs)


def main() -> None:
    im = Image.open(IOS).convert("RGB")
    g = grid(im)
    n = im.size[0] // g
    art = im.resize((n, n), Image.NEAREST)
    bg = Counter(art.getdata()).most_common(1)[0][0]
    px = art.load()
    mark = [(x, y) for y in range(n) for x in range(n) if px[x, y] != bg]
    x0 = min(x for x, _ in mark); x1 = max(x for x, _ in mark) + 1
    y0 = min(y for _, y in mark); y1 = max(y for _, y in mark) + 1
    mw, mh = x1 - x0, y1 - y0
    # The iOS square is the icon's whole face; Android shows a 72 dp circle of the 108.
    share = max(mw, mh) / n
    size = share * 72                      # dp across the mark's longer side
    unit = size / max(mw, mh)              # dp per art pixel
    half = math.hypot(mw, mh) / 2 * unit
    if half > 33:                          # corners out of the safe zone: smaller
        unit *= 33 / half
    ox = 54 - mw * unit / 2
    oy = 54 - mh * unit / 2
    print(f"grid {g} px, art {n}x{n}, ink #{bg[0]:02X}{bg[1]:02X}{bg[2]:02X}, mark {mw}x{mh} art px, {unit:.3f} dp each")

    def runs(include) -> dict:
        """Horizontal runs of one colour per row, as path data, by colour."""
        by = defaultdict(list)
        for y in range(y0, y1):
            x = x0
            while x < x1:
                c = px[x, y]
                if not include(c):
                    x += 1; continue
                start = x
                while x < x1 and px[x, y] == c:
                    x += 1
                by[c].append((start, y, x - start))
        return by

    def blocks(rects) -> list:
        """Runs repeated on the rows below joined into one rectangle each: (x, top, width, bottom).
        A launcher, like the status bar, won't draw an icon whose paths are too long to load: the
        per-row runs came to 120 KB and the Pixel's drawer showed Android's robot (27 Nov 2026)."""
        rows = defaultdict(set)
        for rx, ry, w in rects:
            rows[ry].add((rx, w))
        out, open_ = [], {}
        for y in range(y0, y1 + 1):
            here = rows.get(y, set())
            for key in list(open_):
                if key not in here:
                    out.append((key[0], open_.pop(key), key[1], y))
            for key in here:
                open_.setdefault(key, y)
        return out

    def path(rects, colour: str) -> str:
        d = " ".join(f"M{ox + (rx - x0) * unit:.2f},{oy + (top - y0) * unit:.2f}h{w * unit:.2f}v{(bottom - top) * unit:.2f}h{-w * unit:.2f}z"
                     for rx, top, w, bottom in blocks(rects))
        return f'    <path android:fillColor="{colour}" android:pathData="{d}" />'

    def vector(paths: list[str], note: str, size_dp: int = 108, viewport: float = 108) -> str:
        return (f'<?xml version="1.0" encoding="utf-8"?>\n<!-- {note} Made by android/tools/icon.py from the iOS icon: never edited by hand. -->\n'
                f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{size_dp}dp" android:height="{size_dp}dp"\n'
                f'    android:viewportWidth="{viewport}" android:viewportHeight="{viewport}">\n' + "\n".join(paths) + "\n</vector>\n")

    colour = runs(lambda c: c != bg)
    RES.mkdir(parents=True, exist_ok=True)
    (RES / "ic_launcher_mark.xml").write_text(vector(
        [path(r, f"#{c[0]:02X}{c[1]:02X}{c[2]:02X}") for c, r in colour.items()],
        "The mark, pixel for pixel, inside the adaptive icon's safe zone."))
    # The small icon: the same silhouette on 24 dp, filling it as a status-bar glyph does.
    # One colour, so runs across colours join, and a run repeated on the rows below is one
    # rectangle: the system's status bar refuses a small icon whose path is too long to load
    # (the per-colour runs came to 115 KB, and every download notification crashed the app,
    # BadUserInitiatedJobNotificationException, 26 Nov 2026).
    s_unit = 22 / max(mw, mh)
    sox, soy = 12 - mw * s_unit / 2, 12 - mh * s_unit / 2
    rows = defaultdict(list)
    for y in range(y0, y1):
        x = x0
        while x < x1:
            if px[x, y] == bg:
                x += 1; continue
            start = x
            while x < x1 and px[x, y] != bg:
                x += 1
            rows[y].append((start, x - start))
    # Themed icons: the silhouette in one colour (runs across colours joined).
    silhouette = [(start, y, w) for y, rs in rows.items() for start, w in rs]
    (RES / "ic_launcher_mono.xml").write_text(vector([path(silhouette, "#FFFFFFFF")], "The mark in one colour: themed icons tint it."))
    rects, open_ = [], {}
    for y in range(y0, y1 + 1):
        here = set(rows.get(y, []))
        for key in list(open_):
            if key not in here:
                rects.append((key[0], open_.pop(key), key[1], y))
        for key in here:
            open_.setdefault(key, y)
    d = " ".join(f"M{sox + (rx - x0) * s_unit:.3f},{soy + (top - y0) * s_unit:.3f}h{w * s_unit:.3f}v{(bottom - top) * s_unit:.3f}h{-w * s_unit:.3f}z"
                 for rx, top, w, bottom in rects)
    (RES / "ic_stat_mark.xml").write_text(vector([f'    <path android:fillColor="#FFFFFFFF" android:pathData="{d}" />'],
                                                 "The notification's small icon: white on clear, alpha only.", 24, 24))


if __name__ == "__main__":
    main()
