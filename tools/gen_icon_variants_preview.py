#!/usr/bin/env python3
"""Render the 6 launcher-icon variants as a contact sheet for visual review.

Mirrors the adaptive-icon resources added in v3.1:
  res/drawable/ic_launcher_bg_{nebula,ocean,sunset,emerald,graphite}.xml
  (orbit uses the original ic_launcher_background.xml gradient)

Run: python3 tools/gen_icon_variants_preview.py
Output: /tmp/icon_variants.png (2x3 grid, 320px tiles with names)
"""
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import math

from PIL import Image, ImageDraw, ImageFont
from gen_play_assets import SS, VP, diagonal_gradient, draw_logo

VARIANTS = {
    "Orbit":    [(0.0, (0x31, 0x2E, 0x81)), (0.55, (0x6D, 0x28, 0xD9)), (1.0, (0xDB, 0x27, 0x77))],
    "Nebula":   [(0.0, (0x1E, 0x29, 0x3B)), (0.55, (0x31, 0x2E, 0x81)), (1.0, (0x7C, 0x3A, 0xED))],
    "Ocean":    [(0.0, (0x08, 0x2F, 0x49)), (0.55, (0x03, 0x69, 0xA1)), (1.0, (0x22, 0xD3, 0xEE))],
    "Sunset":   [(0.0, (0x83, 0x18, 0x43)), (0.55, (0xDB, 0x27, 0x77)), (1.0, (0xF0, 0xA1, 0x59))],
    "Emerald":  [(0.0, (0x02, 0x2C, 0x22)), (0.55, (0x04, 0x78, 0x57)), (1.0, (0x34, 0xD3, 0x99))],
    "Graphite": [(0.0, (0x0B, 0x0B, 0x12)), (0.55, (0x26, 0x26, 0x3A)), (1.0, (0x3F, 0x3F, 0x5C))],
}

TILE = 320
LABEL = 44
COLS, ROWS = 3, 2
SHEET = Image.new("RGB", (COLS * TILE, ROWS * (TILE + LABEL)), (24, 24, 28))

try:
    font = ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf", 24)
except OSError:
    font = ImageFont.load_default()

for i, (name, stops) in enumerate(VARIANTS.items()):
    size = TILE * SS
    icon = diagonal_gradient((size, size), stops)
    # Full-bleed icon preview (adaptive icons crop the outer 18/108 for the safe zone;
    # the launcher mask is roughly the inner 72/108 circle)
    draw_logo(icon, 0, 0, size / VP)
    icon = icon.resize((TILE, TILE), Image.LANCZOS)
    # Rounded-square mask preview approximating the launcher shape
    mask = Image.new("L", (TILE * 2, TILE * 2), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, TILE * 2 - 1, TILE * 2 - 1], radius=int(TILE * 0.24), fill=255)
    mask = mask.resize((TILE, TILE), Image.LANCZOS)
    tile = Image.new("RGBA", (TILE, TILE), (0, 0, 0, 0))
    tile.paste(icon, (0, 0), mask)

    cx, cy = (i % COLS) * TILE, (i // COLS) * (TILE + LABEL)
    SHEET.paste(tile, (cx, cy), tile)
    d = ImageDraw.Draw(SHEET)
    w = d.textlength(name, font=font)
    d.text((cx + (TILE - w) / 2, cy + TILE + 8), name, fill=(235, 235, 240), font=font)

SHEET.save("/tmp/icon_variants.png")
print("saved /tmp/icon_variants.png", SHEET.size)
