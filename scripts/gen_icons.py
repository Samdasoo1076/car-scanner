#!/usr/bin/env python3
"""Draws the launcher icon: a dark gauge with a cyan scale and an orange needle."""
import math
from pathlib import Path
from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / 'app/src/main/res'
SIZE = 512
DENSITIES = {'mdpi': 48, 'hdpi': 72, 'xhdpi': 96, 'xxhdpi': 144, 'xxxhdpi': 192}


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def arc_points(cx, cy, radius, start_deg, end_deg, steps=120):
    points = []
    for i in range(steps + 1):
        angle = math.radians(start_deg + (end_deg - start_deg) * i / steps)
        points.append((cx + radius * math.cos(angle), cy + radius * math.sin(angle)))
    return points


def base():
    img = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    # Rounded-square background with a vertical gradient.
    for y in range(SIZE):
        t = y / (SIZE - 1)
        d.line([(0, y), (SIZE, y)], fill=lerp((9, 13, 20), (16, 30, 42), t) + (255,))
    mask = Image.new('L', (SIZE, SIZE), 0)
    ImageDraw.Draw(mask).rounded_rectangle([8, 8, SIZE - 9, SIZE - 9], radius=110, fill=255)
    img.putalpha(mask)

    cx, cy, radius = SIZE / 2, SIZE / 2 + 14, 168
    # Glow behind the dial.
    glow = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
    gd = ImageDraw.Draw(glow)
    for r, alpha in ((radius + 40, 16), (radius + 22, 24), (radius + 8, 30)):
        gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(0, 212, 255, alpha))
    img = Image.alpha_composite(img, glow)

    d = ImageDraw.Draw(img)
    # Dial face.
    d.ellipse([cx - radius, cy - radius, cx + radius, cy + radius], fill=(12, 18, 26, 255),
              outline=(30, 46, 60, 255), width=6)
    # Cyan scale arc.
    d.line(arc_points(cx, cy, radius - 26, 140, 400), fill=(0, 212, 255, 255), width=16, joint='curve')
    # Red zone.
    d.line(arc_points(cx, cy, radius - 26, 352, 400), fill=(255, 69, 58, 255), width=16, joint='curve')

    # Ticks.
    for i in range(9):
        angle = math.radians(140 + 260 * i / 8)
        outer = radius - 52
        inner = outer - (34 if i % 2 == 0 else 20)
        d.line([(cx + inner * math.cos(angle), cy + inner * math.sin(angle)),
                (cx + outer * math.cos(angle), cy + outer * math.sin(angle))],
               fill=(210, 226, 240, 255) if i % 2 == 0 else (100, 122, 140, 255), width=8 if i % 2 == 0 else 5)

    # Needle pointing at ~65 % of the scale.
    needle_angle = math.radians(140 + 260 * 0.66)
    length = radius - 66
    d.line([(cx - 26 * math.cos(needle_angle), cy - 26 * math.sin(needle_angle)),
            (cx + length * math.cos(needle_angle), cy + length * math.sin(needle_angle))],
           fill=(255, 138, 0, 255), width=18)
    d.ellipse([cx - 30, cy - 30, cx + 30, cy + 30], fill=(255, 138, 0, 255))
    d.ellipse([cx - 13, cy - 13, cx + 13, cy + 13], fill=(10, 15, 22, 255))
    return img


def main():
    icon = base()
    for density, size in DENSITIES.items():
        folder = RES / ('mipmap-' + density)
        folder.mkdir(parents=True, exist_ok=True)
        icon.resize((size, size), Image.LANCZOS).save(folder / 'ic_launcher.png')
        # Round variant: same art, circular crop.
        round_icon = Image.new('RGBA', (SIZE, SIZE), (0, 0, 0, 0))
        round_icon.paste(icon, (0, 0))
        mask = Image.new('L', (SIZE, SIZE), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, SIZE - 1, SIZE - 1], fill=255)
        round_icon.putalpha(mask)
        round_icon.resize((size, size), Image.LANCZOS).save(folder / 'ic_launcher_round.png')
    # A larger copy for the README / preview.
    icon.save(ROOT / 'dist' / 'icon-512.png')
    print('icons written')


if __name__ == '__main__':
    main()
