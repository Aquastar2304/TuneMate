"""Draw every TuneMate icon from the logo (scripts/vinyl_logo.py).

    python scripts/make_icons.py

Writes the Android launcher icons (legacy, round, and adaptive layers
including the themed-icon monochrome one), the launch-screen logo, and the
web icons in frontend/public.

The geometry matches frontend/src/components/Logo.jsx exactly (a 324 x 300
box): two rounded bars, and a smile that is the band between two circular
arcs closed with round caps. Drawn at 4x and scaled down for smooth edges.
"""

import math
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "mobile" / "android" / "app" / "src" / "main" / "res"
WEB = ROOT / "frontend" / "public"

BOX_W, BOX_H = 324, 300
BARS = [(79, 78, 64, 94, 18), (172, 10, 64, 162, 18)]      # x, y, w, h, radius
SMILE_TOP = ((23, 183), (161, 224), (299, 183))            # three points each
SMILE_BOTTOM = ((313, 211), (161, 292), (9, 211))

LAVENDER_LIGHT = (196, 181, 253)
LAVENDER = (167, 139, 250)
VIOLET = (124, 58, 237)
INK = (18, 13, 31)
NIGHT = (9, 9, 11)
WHITE = (255, 255, 255)
SS = 4


# ------------------------------------------------------------- geometry
def _circle(p1, p2, p3):
    (ax, ay), (bx, by), (cx, cy) = p1, p2, p3
    d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
    ux = ((ax * ax + ay * ay) * (by - cy) + (bx * bx + by * by) * (cy - ay)
          + (cx * cx + cy * cy) * (ay - by)) / d
    uy = ((ax * ax + ay * ay) * (cx - bx) + (bx * bx + by * by) * (ax - cx)
          + (cx * cx + cy * cy) * (bx - ax)) / d
    return ux, uy, math.dist((ux, uy), p1)


def _arc(p1, p2, p3, n=90):
    """Points on the circle through p1, p2, p3, from p1 to p3 via p2."""
    cx, cy, r = _circle(p1, p2, p3)
    a1 = math.atan2(p1[1] - cy, p1[0] - cx)
    sweep = (math.atan2(p3[1] - cy, p3[0] - cx) - a1) % (2 * math.pi)
    best = min((sweep, sweep - 2 * math.pi), key=lambda d: math.dist(
        (cx + r * math.cos(a1 + d / 2), cy + r * math.sin(a1 + d / 2)), p2))
    return [(cx + r * math.cos(a1 + best * i / n), cy + r * math.sin(a1 + best * i / n))
            for i in range(n + 1)]


def _cap(a, b, away_from, n=16):
    """A half circle from a to b, bulging away from a point inside the shape."""
    cx, cy = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
    r = math.dist(a, b) / 2
    a0 = math.atan2(a[1] - cy, a[0] - cx)
    options = [[(cx + r * math.cos(a0 + s * math.pi * i / n),
                 cy + r * math.sin(a0 + s * math.pi * i / n)) for i in range(n + 1)]
               for s in (1, -1)]
    return max(options, key=lambda pts: math.dist(pts[n // 2], away_from))


def smile_outline():
    inside = (161, 250)
    top = _arc(*SMILE_TOP)
    bottom = _arc(*SMILE_BOTTOM)
    right = _cap(SMILE_TOP[2], SMILE_BOTTOM[0], inside)
    left = _cap(SMILE_BOTTOM[2], SMILE_TOP[0], inside)
    return top + right[1:] + bottom[1:] + left[1:]


# -------------------------------------------------------------- drawing
def gradient(size, top, bottom):
    img = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(img)
    for y in range(size):
        t = y / max(size - 1, 1)
        draw.line([(0, y), (size, y)],
                  fill=tuple(round(a + (b - a) * t) for a, b in zip(top, bottom)) + (255,))
    return img


def mark(size, colour, width_share):
    """The logo, `width_share` of the canvas wide, centred, on transparent."""
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    k = big * width_share / BOX_W
    ox = (big - BOX_W * k) / 2
    oy = (big - BOX_H * k) / 2
    for x, y, w, h, r in BARS:
        draw.rounded_rectangle([ox + x * k, oy + y * k, ox + (x + w) * k, oy + (y + h) * k],
                               radius=r * k, fill=colour + (255,))
    draw.polygon([(ox + x * k, oy + y * k) for x, y in smile_outline()], fill=colour + (255,))
    return img.resize((size, size), Image.LANCZOS)


def icon(size, shape="square", width_share=0.56):
    """Lavender tile, dark mark: the full app icon."""
    img = gradient(size, LAVENDER_LIGHT, VIOLET)
    img.alpha_composite(mark(size, INK, width_share))
    if shape == "square":
        return img
    mask = Image.new("L", (size * SS, size * SS), 0)
    d = ImageDraw.Draw(mask)
    if shape == "round":
        d.ellipse([0, 0, size * SS - 1, size * SS - 1], fill=255)
    else:
        d.rounded_rectangle([0, 0, size * SS - 1, size * SS - 1],
                            radius=size * SS * 0.22, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask.resize((size, size), Image.LANCZOS))
    return out


def record_icon(size, shape="square", share=0.8):
    """Dark tile with the record drawn in light lines: the app icon."""
    from vinyl_logo import render
    img = gradient(size, (36, 26, 64), NIGHT)
    img.alpha_composite(render(size, share=share, detail=size >= 96))
    if shape == "square":
        return img
    mask = Image.new("L", (size * SS, size * SS), 0)
    d = ImageDraw.Draw(mask)
    if shape == "round":
        d.ellipse([0, 0, size * SS - 1, size * SS - 1], fill=255)
    else:
        d.rounded_rectangle([0, 0, size * SS - 1, size * SS - 1],
                            radius=size * SS * 0.22, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask.resize((size, size), Image.LANCZOS))
    return out


def main() -> None:
    from vinyl_logo import render
    densities = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
    for name, scale in densities.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        launcher = round(48 * scale)
        layer = round(108 * scale)
        record_icon(launcher, "rounded", 0.86).save(folder / "ic_launcher.png")
        record_icon(launcher, "round", 0.8).save(folder / "ic_launcher_round.png")
        # Adaptive layers: the record stays inside the 66dp safe zone.
        render(layer, share=0.62, detail=layer >= 216).save(folder / "ic_launcher_foreground.png")
        gradient(layer, (36, 26, 64), NIGHT).save(folder / "ic_launcher_background.png")
        render(layer, fg=WHITE, accent=WHITE, share=0.62, detail=False).save(
            folder / "ic_launcher_monochrome.png")

    # Launch screen: the record on the app's black, exactly as the web
    # intro starts. Android shows this at 240dp; 85% wide is 204dp, the
    # size of the logo in frontend/src/intro.css.
    drawable = RES / "drawable-nodpi"
    drawable.mkdir(parents=True, exist_ok=True)
    render(960, share=0.85).save(drawable / "splash_logo.png")
    for splash in RES.glob("drawable*/splash.png"):
        w, h = Image.open(splash).size
        Image.new("RGB", (w, h), NIGHT).save(splash)

    record_icon(192, share=0.8).save(WEB / "icon-192.png")
    record_icon(512, share=0.8).save(WEB / "icon-512.png")
    record_icon(180, "rounded", 0.86).save(WEB / "apple-touch-icon.png")
    record_icon(64, "rounded", 0.9).save(WEB / "favicon.png")
    print("icons written")


if __name__ == "__main__":
    import sys
    sys.path.insert(0, str(Path(__file__).resolve().parent))
    main()
