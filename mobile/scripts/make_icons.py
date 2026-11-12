"""Draw the TuneMate icon: a lavender ball mid-bounce, with its trail.

    python scripts/make_icons.py

Writes the Android launcher icons (legacy, round and adaptive layers),
the launch splash images, and the web app icons in frontend/public. The
mark matches the animated intro: a ball that bounces in before the
wordmark appears. Drawn at 4x and scaled down, so the edges stay smooth.
"""

from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "mobile" / "android" / "app" / "src" / "main" / "res"
WEB = ROOT / "frontend" / "public"

BG_TOP = (36, 22, 66)        # deep violet
BG_BOTTOM = (9, 9, 11)       # the app's background
BALL = (167, 139, 250)       # --accent
GROUND = (244, 244, 246)
SS = 4                       # supersampling factor


def gradient(size: int) -> Image.Image:
    img = Image.new("RGBA", (size, size))
    draw = ImageDraw.Draw(img)
    for y in range(size):
        t = y / max(size - 1, 1)
        colour = tuple(round(a + (b - a) * t) for a, b in zip(BG_TOP, BG_BOTTOM))
        draw.line([(0, y), (size, y)], fill=colour + (255,))
    return img


def mark(size: int) -> Image.Image:
    """The ball, two fading echoes on its arc, and a short ground line.
    Laid out inside the central two thirds, the adaptive-icon safe zone."""
    big = size * SS
    img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(img)
    u = big / 108                              # one dp of a 108dp layer

    def ball(cx, cy, r, alpha):
        draw.ellipse([(cx - r) * u, (cy - r) * u, (cx + r) * u, (cy + r) * u],
                     fill=BALL + (alpha,))

    ball(35, 43, 5.5, 70)                      # the arc, oldest echo first
    ball(48.5, 35.5, 7.5, 140)
    ball(63, 55, 12, 255)                      # the ball, about to land
    draw.rounded_rectangle([47 * u, 74 * u, 79 * u, 77.2 * u],
                           radius=1.7 * u, fill=GROUND + (90,))
    return img.resize((size, size), Image.LANCZOS)


def full(size: int, shape: str = "square") -> Image.Image:
    """Background and mark together, for legacy and web icons."""
    img = gradient(size)
    img.alpha_composite(mark(size))
    if shape == "square":
        return img
    mask = Image.new("L", (size * SS, size * SS), 0)
    d = ImageDraw.Draw(mask)
    if shape == "round":
        d.ellipse([0, 0, size * SS - 1, size * SS - 1], fill=255)
    else:                                      # rounded square
        d.rounded_rectangle([0, 0, size * SS - 1, size * SS - 1],
                            radius=size * SS * 0.22, fill=255)
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(img, (0, 0), mask.resize((size, size), Image.LANCZOS))
    return out


def main() -> None:
    densities = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
    for name, scale in densities.items():
        folder = RES / f"mipmap-{name}"
        folder.mkdir(parents=True, exist_ok=True)
        launcher = round(48 * scale)
        layer = round(108 * scale)
        full(launcher, "rounded").save(folder / "ic_launcher.png")
        full(launcher, "round").save(folder / "ic_launcher_round.png")
        mark(layer).save(folder / "ic_launcher_foreground.png")
        gradient(layer).save(folder / "ic_launcher_background.png")

    # Launch splash: the plain app background. The animated intro on the
    # web page follows straight after, so nothing is drawn here.
    for splash in RES.glob("drawable*/splash.png"):
        w, h = Image.open(splash).size
        Image.new("RGB", (w, h), BG_BOTTOM).save(splash)

    full(192).save(WEB / "icon-192.png")
    full(512).save(WEB / "icon-512.png")
    full(180, "rounded").save(WEB / "apple-touch-icon.png")
    full(64, "rounded").save(WEB / "favicon.png")
    print("icons written")


if __name__ == "__main__":
    main()
