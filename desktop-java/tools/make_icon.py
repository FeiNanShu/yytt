"""Build the app icon by rasterizing res/drawable/ic_launcher.xml (the Android launcher icon).

CI usage: python desktop-java/tools/make_icon.py
Outputs:
  desktop-java/src/main/resources/icon/app.png   256x256 opaque PNG (window/taskbar icon, packed into jar)
  desktop-java/icon/app.ico                      16..256 ICO built by hand (all 32bpp BMP frames)

The artwork is a full-bleed square, so every frame is written fully opaque. Writing the ICO
by hand avoids the broken small-size frames Pillow produces for RGBA sources (Windows showed a
black box for those).
"""
import os
import re
import struct
import xml.etree.ElementTree as ET

from PIL import Image, ImageDraw

BASE = os.path.dirname(os.path.abspath(__file__))
SRC_XML = os.path.join(BASE, "..", "..", "res", "drawable", "ic_launcher.xml")
RES_PNG = os.path.join(BASE, "..", "src", "main", "resources", "icon", "app.png")
ICO = os.path.join(BASE, "..", "icon", "app.ico")
NS = "{http://schemas.android.com/apk/res/android}"
SIZE = 256
SS = 3
ICO_SIZES = (16, 24, 32, 48, 64, 128, 256)

NUM = re.compile(r"-?[0-9]+(?:[.][0-9]+)?")
CMD = re.compile(r"([MLQZmlqz])([^MLQZmlqz]*)")


def parse_path(data):
    subs = []
    pts = []
    last = (0.0, 0.0)
    for cmd, arg in CMD.findall(data):
        nums = [float(n) for n in NUM.findall(arg)]
        c = cmd.upper()
        rel = cmd.islower()
        if c == "M":
            if len(pts) >= 3:
                subs.append(pts)
            pts = []
            for i in range(0, len(nums) - 1, 2):
                x, y = nums[i], nums[i + 1]
                if rel:
                    x, y = x + last[0], y + last[1]
                last = (x, y)
                if i == 0:
                    pts = [(x, y)]
                else:
                    pts.append((x, y))
        elif c == "L":
            for i in range(0, len(nums) - 1, 2):
                x, y = nums[i], nums[i + 1]
                if rel:
                    x, y = x + last[0], y + last[1]
                last = (x, y)
                pts.append((x, y))
        elif c == "Q":
            for i in range(0, len(nums) - 3, 4):
                cx, cy, x, y = nums[i:i + 4]
                if rel:
                    cx, cy = cx + last[0], cy + last[1]
                    x, y = x + last[0], y + last[1]
                x0, y0 = last
                for k in range(1, 9):
                    t = k / 8.0
                    pts.append(((1 - t) ** 2 * x0 + 2 * (1 - t) * t * cx + t * t * x,
                                (1 - t) ** 2 * y0 + 2 * (1 - t) * t * cy + t * t * y))
                last = (x, y)
        elif c == "Z":
            if len(pts) >= 3:
                subs.append(pts)
            pts = []
    if len(pts) >= 3:
        subs.append(pts)
    return subs


def parse_color(s):
    s = (s or "#FF000000").lstrip("#")
    if len(s) == 6:
        s = "FF" + s
    a, r, g, b = (int(s[i:i + 2], 16) for i in (0, 2, 4, 6))
    return r, g, b, a


def load_shapes():
    root = ET.parse(SRC_XML).getroot()
    vw = float(root.get(NS + "viewportWidth") or 0)
    vh = float(root.get(NS + "viewportHeight") or 0)
    shapes = []
    for el in root.iter():
        if not el.tag.endswith("path"):
            continue
        data = el.get(NS + "pathData")
        if not data:
            continue
        color = parse_color(el.get(NS + "fillColor"))
        fa = float(el.get(NS + "fillAlpha") or 1.0)
        shapes.append((parse_path(data), (color[0], color[1], color[2], int(round(color[3] * fa)))))
    return vw, vh, shapes


def render(size):
    vw, vh, shapes = load_shapes()
    big = size * SS
    sx, sy = big / (vw or 1), big / (vh or 1)
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    for subs, color in shapes:
        mask = Image.new("L", (big, big), 0)
        d = ImageDraw.Draw(mask)
        for pts in subs:
            d.polygon([(x * sx, y * sy) for x, y in pts], fill=255)
        img = Image.composite(Image.new("RGBA", (big, big), color), img, mask)
    img = img.resize((size, size), Image.LANCZOS)
    flat = Image.new("RGB", (size, size), (70, 145, 220))
    flat.paste(img, (0, 0), img)
    return flat


def dib_frame(img):
    """32bpp BMP frame (bottom-up BGRA) + empty AND mask, as used inside .ico."""
    w, h = img.size
    px = img.convert("RGB").load()
    rows = []
    for y in range(h - 1, -1, -1):
        row = bytearray()
        for x in range(w):
            r, g, b = px[x, y]
            row += bytes((b, g, r, 255))
        rows.append(bytes(row))
    pixels = b"".join(rows)
    mask = bytes(((w + 31) // 32) * 4) * h
    hdr = struct.pack("<IiiHHIIiiII", 40, w, h * 2, 1, 32, 0, len(pixels), 0, 0, 0, 0)
    return hdr + pixels + mask


def write_ico(path, base):
    frames = []
    for s in ICO_SIZES:
        img = base if s == base.size[0] else base.resize((s, s), Image.LANCZOS)
        frames.append((s, dib_frame(img)))
    offset = 6 + 16 * len(frames)
    dirs = b""
    data = b""
    for s, frame in frames:
        dirs += struct.pack("<BBBBHHII", s % 256, s % 256, 0, 0, 1, 32, len(frame), offset)
        offset += len(frame)
        data += frame
    out = struct.pack("<HHH", 0, 1, len(frames)) + dirs + data
    with open(path, "wb") as f:
        f.write(out)


def main():
    for path in (RES_PNG, ICO):
        os.makedirs(os.path.dirname(path), exist_ok=True)
    big = render(SIZE)
    big.save(RES_PNG, "PNG")
    write_ico(ICO, big)
    print("png:", RES_PNG, os.path.getsize(RES_PNG), big.mode, big.size)
    print("ico:", ICO, os.path.getsize(ICO))


if __name__ == "__main__":
    main()
