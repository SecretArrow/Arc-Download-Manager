#!/usr/bin/env python3
"""Generate Play Store-ready assets for Arc Download Manager (Pillow only).

Outputs:
  store/icon-512.png          512x512 full-bleed square (Play listing icon)
  store/feature-graphic.png   1024x500 banner (Play feature graphic / README hero)

Brand tokens mirror the launcher vectors ("Arc Orbit" mark, v3.0):
  res/drawable/ic_launcher_background.xml  (deep indigo -> violet -> pink diagonal)
  res/drawable/ic_launcher_foreground.xml  (white 252-degree ring + white download arrow)

Run: python3 tools/gen_play_assets.py
"""
import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont

OUT = Path(__file__).resolve().parent.parent / "store"
SS = 4  # supersample factor for anti-aliasing

# Brand tokens — must mirror res/drawable/ic_launcher_background.xml
BG_STOPS = [(0.0, (0x31, 0x2E, 0x81)), (0.55, (0x6D, 0x28, 0xD9)), (1.0, (0xDB, 0x27, 0x77))]
WHITE = (255, 255, 255)

# Logo geometry — must mirror res/drawable/ic_launcher_foreground.xml (108 viewport)
VP = 108.0
CX = CY = 54.0
RING_R = 27.0
RING_W = 9.0
# Ring terminals at math angles 216 / 324 degrees -> PIL screen angles 144 / 36
# (108-degree opening centered at the bottom; visible arc 252 degrees through the top)
RING_ARC = (144.0, 396.0)
ARROW_W = 8.4
SHAFT = ((54, 42.0), (54, 61.8))
CHEV = ((45.3, 53.6), (54, 61.8), (62.7, 53.6))


def diagonal_gradient(size, stops):
    """Linear gradient along the (0,0)->(w,h) diagonal, matching the SVG axis."""
    w, h = size
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    t = (xx / max(w - 1, 1) + yy / max(h - 1, 1)) / 2.0
    out = np.zeros((h, w, 3), np.uint8)
    for ch in range(3):
        pos = np.array([s[0] for s in stops], np.float32)
        vals = np.array([s[1][ch] for s in stops], np.float32)
        out[..., ch] = np.interp(t, pos, vals).astype(np.uint8)
    return Image.fromarray(out)


def draw_logo(canvas, ox, oy, s):
    """Draw the "Arc Orbit" mark (108-viewport geometry) scaled by s and offset by (ox, oy)."""
    def P(x, y):
        return (ox + x * s, oy + y * s)

    d = ImageDraw.Draw(canvas)

    def cap(p, radius, color):
        r = radius * s
        d.ellipse([p[0] - r, p[1] - r, p[0] + r, p[1] + r], fill=color)

    def seg(p1, p2, width, color):
        d.line([p1, p2], fill=color, width=max(1, int(round(width * s))))
        for p in (p1, p2):
            cap(p, width / 2.0, color)

    # Solid white ring: 252-degree sweep, opening at the bottom, round caps
    d.arc(
        [P(CX - RING_R, CY - RING_R)[0], P(CX - RING_R, CY - RING_R)[1],
         P(CX + RING_R, CY + RING_R)[0], P(CX + RING_R, CY + RING_R)[1]],
        RING_ARC[0], RING_ARC[1], fill=WHITE, width=max(1, int(round(RING_W * s))),
    )
    for ang in (216.0, 324.0):  # round the ring terminals
        rad = math.radians(ang)
        cap(P(CX + RING_R * math.cos(rad), CY - RING_R * math.sin(rad)), RING_W / 2.0, WHITE)

    # Download arrow (white)
    seg(P(*SHAFT[0]), P(*SHAFT[1]), ARROW_W, WHITE)
    seg(P(*CHEV[0]), P(*CHEV[1]), ARROW_W, WHITE)
    seg(P(*CHEV[1]), P(*CHEV[2]), ARROW_W, WHITE)


def load_font(size):
    for cand in (
        "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",
        "/usr/share/fonts/TTF/DejaVuSans-Bold.ttf",
        "C:/Windows/Fonts/arialbd.ttf",
    ):
        if Path(cand).exists():
            return ImageFont.truetype(cand, size)
    return ImageFont.load_default()


def make_icon():
    size = 512 * SS
    img = diagonal_gradient((size, size), BG_STOPS)
    draw_logo(img, ox=0, oy=0, s=size / VP)
    img = img.resize((512, 512), Image.LANCZOS)
    img.save(OUT / "icon-512.png", optimize=True)
    print("wrote", OUT / "icon-512.png")


def make_feature_graphic():
    w, h = 1024 * SS, 500 * SS
    img = diagonal_gradient((w, h), BG_STOPS)
    # Decorative arcs (brand motif), subtle translucent white
    overlay = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay)
    for i, rr in enumerate((int(h * 0.95), int(h * 0.75))):
        od.arc([int(w * 0.62) - rr, h // 2 - rr, int(w * 0.62) + rr, h // 2 + rr],
               200, 340, fill=(255, 255, 255, 38), width=3 * SS)
    img = Image.alpha_composite(img.convert("RGBA"), overlay).convert("RGB")
    d = ImageDraw.Draw(img)
    # Brand mark: the ring spans x 22.5..85.5 of the 108 viewport (outer diameter 63)
    # -> scale so the mark is 0.46*h tall; its right edge must clear the text block.
    s = 0.46 * h / 63.0
    draw_logo(img, ox=w * 0.035, oy=h / 2 - 54 * s, s=s)

    title_font = load_font(64 * SS)
    tag_font = load_font(26 * SS)
    tx = int(w * 0.365)
    max_w = w - tx - 24 * SS
    while d.textlength("Arc Download Manager", font=title_font) > max_w:
        title_font = ImageFont.truetype(title_font.path, title_font.size - 2 * SS) if hasattr(title_font, "path") else load_font(title_font.size - 2 * SS)
    d.text((tx, int(h * 0.33)), "Arc Download Manager", font=title_font, fill=WHITE)
    d.text((tx, int(h * 0.57)), "Fast  •  Segmented  •  HLS  •  Reliable", font=tag_font,
           fill=(221, 214, 254))
    img = img.resize((1024, 500), Image.LANCZOS)
    img.save(OUT / "feature-graphic.png", optimize=True)
    print("wrote", OUT / "feature-graphic.png")


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    make_icon()
    make_feature_graphic()
