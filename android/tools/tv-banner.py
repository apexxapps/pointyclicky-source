#!/usr/bin/env python3
"""The Android TV launcher's banner, made from the tvOS app's own art (never drawn by hand).

The tvOS Top Shelf image (PointyClickyTV/Assets.xcassets, Top Shelf Image, 1920x720) is the iOS
icon's art (121x83 pixels) at x5 on the icon's ink (#16161B). This reads the art back at its own
pixel and writes Android TV's banner, 320x180 (xhdpi, Google's size), the art at x2, centred on the
ink, nearest-neighbour:

  tv/src/main/res/drawable-xhdpi/banner.png

Run from android/:  ~/.venvs/twin/bin/python tools/tv-banner.py
"""
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent.parent
SHELF = HERE.parent / "PointyClickyTV/Assets.xcassets/App Icon & Top Shelf Image.brandassets/Top Shelf Image.imageset/top-shelf-1920x720.png"
OUT = HERE / "tv/src/main/res/drawable-xhdpi/banner.png"
INK = (0x16, 0x16, 0x1B)
ZOOM_IN, ZOOM_OUT, SIZE = 5, 2, (320, 180)

im = Image.open(SHELF).convert("RGB")
w, h = im.size
xs = [x for x in range(w) for y in range(0, h, ZOOM_IN) if im.getpixel((x, y)) != INK]
ys = [y for y in range(h) for x in range(0, w, ZOOM_IN) if im.getpixel((x, y)) != INK]
left, top, right, bottom = min(xs), min(ys), max(xs) + 1, max(ys) + 1
art = im.crop((left, top, right, bottom))
art = art.resize((art.width // ZOOM_IN, art.height // ZOOM_IN), Image.NEAREST)        # back to its own pixel
art = art.resize((art.width * ZOOM_OUT, art.height * ZOOM_OUT), Image.NEAREST)
banner = Image.new("RGB", SIZE, INK)
banner.paste(art, ((SIZE[0] - art.width) // 2, (SIZE[1] - art.height) // 2))
OUT.parent.mkdir(parents=True, exist_ok=True)
banner.save(OUT)
print(f"{OUT.relative_to(HERE)}: art {art.width}x{art.height} on {SIZE[0]}x{SIZE[1]}")
