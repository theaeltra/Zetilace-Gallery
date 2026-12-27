#!/usr/bin/env python3
"""Writes small PNG files for the emulator tests: make_media.py <dir> <count>"""

import colorsys
import os
import struct
import sys
import zlib

SIZE = 256


def chunk(kind, data):
    checksum = zlib.crc32(kind + data)
    return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", checksum)


def png(hue):
    rows = bytearray()
    for y in range(SIZE):
        rgb = colorsys.hsv_to_rgb(hue, 0.6, 0.4 + 0.6 * y / SIZE)
        rows += b"\0" + bytes(int(c * 255) for c in rgb) * SIZE
    header = struct.pack(">IIBBBBB", SIZE, SIZE, 8, 2, 0, 0, 0)
    return (
        b"\x89PNG\r\n\x1a\n"
        + chunk(b"IHDR", header)
        + chunk(b"IDAT", zlib.compress(bytes(rows)))
        + chunk(b"IEND", b"")
    )


target, count = sys.argv[1], int(sys.argv[2])
os.makedirs(target, exist_ok=True)
for at in range(count):
    with open(os.path.join(target, f"IMG_{at + 1}.png"), "wb") as file:
        file.write(png(at / count))
