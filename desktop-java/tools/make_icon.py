"""生成堆域浏览器的应用图标（与 icon/x-icon.svg 同构的蓝色 X）。

构建时由 CI 调用：
  python desktop-java/tools/make_icon.py
产物：
  desktop-java/src/main/resources/icon/app.png   256x256 透明底 PNG（窗口/任务栏图标，打进 jar）
  desktop-java/icon/app.ico                      多尺寸 ICO（jpackage --icon 用）
依赖 Pillow（CI 里 pip install pillow）。
"""
import os

from PIL import Image, ImageDraw

BASE = os.path.dirname(os.path.abspath(__file__))
RES_PNG = os.path.join(BASE, "..", "src", "main", "resources", "icon", "app.png")
ICO = os.path.join(BASE, "..", "icon", "app.ico")

COLOR = (47, 107, 228, 255)
SEGS = (((124, 124), (388, 388)), ((388, 124), (124, 388)))
STROKE = 78.0
CANVAS = 512.0
SS = 4  # 超采样倍数


def draw(size):
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    f = big / CANVAS
    w = STROKE * f
    r = w / 2.0
    for a, b in SEGS:
        p1 = (a[0] * f, a[1] * f)
        p2 = (b[0] * f, b[1] * f)
        d.line([p1, p2], fill=COLOR, width=int(round(w)))
        for p in (p1, p2):
            d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=COLOR)
    return img.resize((size, size), Image.LANCZOS)


def main():
    for path in (RES_PNG, ICO):
        os.makedirs(os.path.dirname(path), exist_ok=True)
    big = draw(256)
    big.save(RES_PNG, "PNG")
    big.save(ICO, "ICO", sizes=[(16, 16), (24, 24), (32, 32), (48, 48),
                                (64, 64), (128, 128), (256, 256)])
    print("png:", RES_PNG, os.path.getsize(RES_PNG))
    print("ico:", ICO, os.path.getsize(ICO))


if __name__ == "__main__":
    main()
