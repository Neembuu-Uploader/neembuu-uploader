"""Wrap a PNG image in a Windows .ico file (Windows Vista and later read PNG icons).

Usage: python png_to_ico.py ICON.png ICON.ico
"""
import struct
import sys

png = open(sys.argv[1], "rb").read()
if png[:8] != b"\x89PNG\r\n\x1a\n":
    sys.exit(f"{sys.argv[1]} is not a PNG file")
width, height = struct.unpack(">II", png[16:24])
if width > 256 or height > 256:
    sys.exit(f"{sys.argv[1]} is {width}x{height}; an icon can be at most 256x256")
header = struct.pack("<HHH", 0, 1, 1)
entry = struct.pack("<BBBBHHII", width % 256, height % 256, 0, 0, 1, 32, len(png), 6 + 16)
with open(sys.argv[2], "wb") as ico:
    ico.write(header + entry + png)
