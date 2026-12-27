#!/usr/bin/env python3
"""Writes a rotated 112 megapixel JPEG with camera and location data: make_photo.py <file>"""

import os
import sys
from datetime import datetime, timezone

from PIL import Image, ImageDraw
from PIL.TiffImagePlugin import IFDRational

WIDTH, HEIGHT = 12240, 9180
STEP = 1020

across = Image.linear_gradient("L").rotate(90).resize((WIDTH, HEIGHT))
down = Image.linear_gradient("L").resize((WIDTH, HEIGHT))
photo = Image.merge("RGB", (across, down, Image.new("L", (WIDTH, HEIGHT), 120)))

# Fine lines and numbers show whether zooming in loads the full resolution in the right place.
draw = ImageDraw.Draw(photo)
for x in range(0, WIDTH, STEP):
    draw.line((x, 0, x, HEIGHT), fill="white", width=6)
    for y in range(0, HEIGHT, STEP):
        draw.line((0, y, WIDTH, y), fill="white", width=6)
        draw.text((x + 40, y + 40), f"{x // STEP}/{y // STEP}", fill="white")
        for line in range(20):
            draw.line((x + 400, y + 400 + line * 8, x + 700, y + 400 + line * 8), fill="black", width=2)


def degrees(*parts):
    return tuple(IFDRational(part) for part in parts)


exif = Image.Exif()
exif[0x010F] = "Zetilace"
exif[0x0110] = "Test Camera"
exif[0x0112] = 6
exif[0x8769] = {0x9003: "2001:01:01 12:00:00"}
exif[0x8825] = {1: "S", 2: degrees(6, 10, 30), 3: "E", 4: degrees(106, 49, 0)}
photo.save(sys.argv[1], quality=85, exif=exif)

# Android ignores dates without a time zone unless the file is from about the same time.
taken = datetime(2001, 1, 1, 12, tzinfo=timezone.utc).timestamp()
os.utime(sys.argv[1], (taken, taken))
