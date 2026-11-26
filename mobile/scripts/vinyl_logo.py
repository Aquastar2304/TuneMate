"""The TuneMate logo: a record, its grooves, a tonearm, and a hand on it.

One geometry, three outputs, so every place shows the same mark:

    python scripts/vinyl_logo.py

  - frontend/src/components/logoGeometry.js  (the React logo reads it)
  - the launch intro SVG inside frontend/index.html, between markers
  - make_icons.py imports render() for the app icons and launch screen

All coordinates are in a 400 x 400 box centred on the record (200, 200).
The grooves are rings with a small gap each, at different angles, so the
record can be seen to turn; the hand is cut out of the grooves and drawn
as an outline in the same line weight.
"""

import json
import math
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]

CENTRE = (200, 200)
OUTER = (152, 3.2)                       # radius, line width
GROOVES = [140 - 6 * i for i in range(12)]
GROOVE_W = 1.7
GAP_DEG = 12
LABEL = (60, 2.4)
SPINDLE = 5.5
MARK = (44, 200, 250, 2.4)               # label marker arc: r, from, to, width
PIVOT = (352, 58, 10, 3)                 # tonearm pivot: x, y, r, width
ARM = ((352, 68), (336, 206), 3)
HEAD = (325, 204, 22, 28, 5)             # tonearm head: x, y, w, h, r
OUTLINE_W = 2.0                          # the hand's outline

_ANGLE = math.radians(-40)
_D = (math.cos(_ANGLE), math.sin(_ANGLE))
_N = (-_D[1], _D[0])
_P = (104, 330)
_FINGERS = [(-28, 36, 13), (-9.5, 50, 13.5), (9.5, 54, 13.5), (28, 42, 12.5)]


def gap_at(i: int) -> int:
    return (i * 47 + 20) % 360


def hand_capsules():
    """The hand as round-capped strokes: ((x1, y1), (x2, y2), width)."""
    out = []
    base = (_P[0] + _D[0] * 34, _P[1] + _D[1] * 34)
    for off, length, width in _FINGERS:
        s = (base[0] + _N[0] * off, base[1] + _N[1] * off)
        out.append((s, (s[0] + _D[0] * length, s[1] + _D[1] * length), width))
    ta = math.radians(-40 + 62)
    t0 = (_P[0] + _N[0] * 30 + _D[0] * 2, _P[1] + _N[1] * 30 + _D[1] * 2)
    out.append((t0, (t0[0] + math.cos(ta) * 38, t0[1] + math.sin(ta) * 38), 13))
    out.append((_P, (_P[0] - _D[0] * 130, _P[1] - _D[1] * 130), 54))
    out.append(((_P[0] + _D[0] * 24, _P[1] + _D[1] * 24), _P, 66))
    return [((round(a[0], 1), round(a[1], 1)), (round(b[0], 1), round(b[1], 1)), w)
            for a, b, w in out]


# ------------------------------------------------------------- web output
def geometry() -> dict:
    return {
        "centre": CENTRE, "outer": OUTER, "grooves": GROOVES, "grooveWidth": GROOVE_W,
        "gapDeg": GAP_DEG, "gaps": [gap_at(i) for i in range(len(GROOVES))],
        "label": LABEL, "spindle": SPINDLE, "mark": MARK,
        "pivot": PIVOT, "arm": ARM, "head": HEAD,
        "hand": hand_capsules(), "outlineWidth": OUTLINE_W,
    }


def _arc_path(r, a0, a1):
    cx, cy = CENTRE
    x0, y0 = cx + r * math.cos(math.radians(a0)), cy + r * math.sin(math.radians(a0))
    x1, y1 = cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))
    large = 1 if (a1 - a0) % 360 > 180 else 0
    return f"M{x0:.1f} {y0:.1f}A{r} {r} 0 {large} 1 {x1:.1f} {y1:.1f}"


def intro_svg() -> str:
    """Static SVG for index.html: the intro animates it with CSS classes."""
    cx, cy = CENTRE
    keep = 1 - GAP_DEG / 360
    rings = "\n".join(
        f'            <circle class="groove" style="--i:{i}" cx="{cx}" cy="{cy}" r="{r}" '
        f'pathLength="100" stroke-dasharray="{keep * 100:.2f} {GAP_DEG / 3.6:.2f}" '
        f'transform="rotate({gap_at(i) + GAP_DEG / 2} {cx} {cy})" />'
        for i, r in enumerate(GROOVES))
    glints = "\n".join(
        f'            <circle class="glint" style="--i:{i}" cx="{cx}" cy="{cy}" r="{r}" pathLength="100" />'
        for i, r in enumerate(GROOVES) if i % 2 == 0)
    caps = "".join(
        f'<line x1="{a[0]}" y1="{a[1]}" x2="{b[0]}" y2="{b[1]}" stroke-width="{w}" />'
        for a, b, w in hand_capsules())
    caps_outline = "".join(
        f'<line x1="{a[0]}" y1="{a[1]}" x2="{b[0]}" y2="{b[1]}" stroke-width="{w + 2 * OUTLINE_W}" />'
        for a, b, w in hand_capsules())
    mr, m0, m1, mw = MARK
    px, py, pr, pw = PIVOT
    (a1, a2, aw) = ARM
    hx, hy, hw, hh, hr = HEAD
    return f'''      <svg class="intro-logo" viewBox="0 0 400 400" xmlns="http://www.w3.org/2000/svg" fill="none" stroke="currentColor">
        <defs>
          <mask id="intro-cut" maskUnits="userSpaceOnUse" x="0" y="0" width="400" height="400">
            <rect width="400" height="400" fill="#fff" stroke="none" />
            <g class="hand" stroke="#000" stroke-linecap="round">{caps}</g>
          </mask>
          <clipPath id="intro-disc"><circle cx="{cx}" cy="{cy}" r="{OUTER[0] + 2}" /></clipPath>
        </defs>
        <g mask="url(#intro-cut)">
          <g class="disc">
            <circle cx="{cx}" cy="{cy}" r="{OUTER[0]}" stroke-width="{OUTER[1]}" />
{rings}
            <g class="glints" stroke-width="{GROOVE_W + 0.6}">
{glints}
            </g>
            <circle cx="{cx}" cy="{cy}" r="{LABEL[0]}" stroke-width="{LABEL[1]}" />
            <path d="{_arc_path(mr, m0, m1)}" stroke-width="{mw}" stroke-linecap="round" />
            <circle cx="{cx}" cy="{cy}" r="{SPINDLE}" fill="currentColor" stroke="none" />
          </g>
        </g>
        <g clip-path="url(#intro-disc)" mask="url(#intro-cut)">
          <g class="hand" stroke-linecap="round">{caps_outline}</g>
        </g>
        <g class="arm" stroke-linecap="round">
          <circle cx="{px}" cy="{py}" r="{pr}" stroke-width="{pw}" />
          <line x1="{a1[0]}" y1="{a1[1]}" x2="{a2[0]}" y2="{a2[1]}" stroke-width="{aw}" />
          <rect x="{hx}" y="{hy}" width="{hw}" height="{hh}" rx="{hr}" fill="#a78bfa" stroke="none" />
        </g>
      </svg>'''


def write_web() -> None:
    js = ROOT / "frontend" / "src" / "components" / "logoGeometry.js"
    js.write_text(
        "/* Generated by mobile/scripts/vinyl_logo.py. Do not edit by hand: change\n"
        " * the geometry there and run it, so the icons and the intro match. */\n"
        f"export const LOGO = {json.dumps(geometry())};\n", encoding="utf-8")

    page = ROOT / "frontend" / "index.html"
    html = page.read_text(encoding="utf-8")
    start, end = "<!-- logo:start -->", "<!-- logo:end -->"
    block = f"{start}\n{intro_svg()}\n      {end}"
    if start in html:
        html = re.sub(re.escape(start) + r".*?" + re.escape(end), lambda _: block,
                      html, flags=re.S)
    else:
        html = re.sub(r'<svg class="intro-logo".*?</svg>', lambda _: block, html, flags=re.S)
    page.write_text(html, encoding="utf-8", newline="")
    print("wrote logoGeometry.js and the intro SVG")


# ----------------------------------------------------------- image output
def render(size, fg=(236, 232, 255), accent=(167, 139, 250), share=0.9, detail=True):
    """The logo as an RGBA image on transparent. `detail=False` keeps every
    other groove, for small sizes where twelve lines would blur."""
    from PIL import Image, ImageChops, ImageDraw, ImageFilter

    ss = 4
    big = size * ss
    k = big * share / 400
    o = (big - 400 * k) / 2

    def tx(v):
        return o + v * k

    lines = Image.new("RGBA", (big, big), (0, 0, 0, 0))
    draw = ImageDraw.Draw(lines)
    cx, cy = CENTRE

    def ring(r, w, gap=None):
        box = [tx(cx - r), tx(cy - r), tx(cx + r), tx(cy + r)]
        width = max(1, round(w * k))
        if gap is None:
            draw.ellipse(box, outline=fg + (255,), width=width)
        else:
            draw.arc(box, gap + GAP_DEG / 2, gap + 360 - GAP_DEG / 2,
                     fill=fg + (255,), width=width)

    ring(*OUTER)
    for i, r in enumerate(GROOVES):
        if detail or i % 2 == 0:
            ring(r, GROOVE_W * (1 if detail else 1.6), gap_at(i))
    ring(*LABEL)
    mr, m0, m1, mw = MARK
    draw.arc([tx(cx - mr), tx(cy - mr), tx(cx + mr), tx(cy + mr)], m0, m1,
             fill=fg + (255,), width=max(1, round(mw * k)))
    draw.ellipse([tx(cx - SPINDLE), tx(cy - SPINDLE), tx(cx + SPINDLE), tx(cy + SPINDLE)],
                 fill=fg + (255,))

    # Cut the hand out of the record, then draw its outline.
    mask = Image.new("L", (big, big), 255)
    m = ImageDraw.Draw(mask)
    for a, b, w in hand_capsules():
        m.line([tx(a[0]), tx(a[1]), tx(b[0]), tx(b[1])], fill=0, width=round(w * k))
        for p in (a, b):
            m.ellipse([tx(p[0]) - w * k / 2, tx(p[1]) - w * k / 2,
                       tx(p[0]) + w * k / 2, tx(p[1]) + w * k / 2], fill=0)
    lines.putalpha(ImageChops.multiply(lines.getchannel("A"), mask))
    hand = ImageChops.invert(mask)
    grow = max(3, round(OUTLINE_W * k * (1 if detail else 1.5))) | 1
    edge = ImageChops.subtract(hand.filter(ImageFilter.MaxFilter(grow * 2 + 1)), hand)
    disc = Image.new("L", (big, big), 0)
    ImageDraw.Draw(disc).ellipse([tx(cx - OUTER[0] - 2), tx(cy - OUTER[0] - 2),
                                  tx(cx + OUTER[0] + 2), tx(cy + OUTER[0] + 2)], fill=255)
    outline = Image.new("RGBA", (big, big), fg + (255,))
    outline.putalpha(ImageChops.multiply(edge, disc))
    lines.alpha_composite(outline)

    # The tonearm, over everything.
    px, py, pr, pw = PIVOT
    draw = ImageDraw.Draw(lines)
    draw.ellipse([tx(px - pr), tx(py - pr), tx(px + pr), tx(py + pr)],
                 outline=fg + (255,), width=max(1, round(pw * k)))
    (a, b, w) = ARM
    draw.line([tx(a[0]), tx(a[1]), tx(b[0]), tx(b[1])], fill=fg + (255,),
              width=max(1, round(w * k)))
    hx, hy, hw, hh, hr = HEAD
    draw.rounded_rectangle([tx(hx), tx(hy), tx(hx + hw), tx(hy + hh)], radius=hr * k,
                           fill=accent + (255,))
    return lines.resize((size, size), Image.LANCZOS)


if __name__ == "__main__":
    write_web()
