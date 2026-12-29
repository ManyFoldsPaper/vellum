#!/usr/bin/env python3
"""Generate original Vellum app launcher icons (no third-party art)."""
from PIL import Image, ImageDraw, ImageFilter
import math, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
D = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

THEMES = {
    "app":      ((86, 168, 255), (16, 72, 168), "page"),
    "settings": ((150, 160, 172), (55, 62, 72), "gear"),
    "browser":  ((90, 185, 255), (12, 86, 190), "compass"),
    "store":    ((110, 195, 255), (24, 96, 190), "bag"),
    "keyboard": ((240, 244, 249), (175, 184, 195), "keys"),
}

def rounded_mask(size, radius):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    return m

def draw_icon(kind, S):
    top, bot, glyph = THEMES[kind]
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    # vertical gradient
    grad = Image.new("RGB", (1, S))
    for y in range(S):
        t = y / max(1, S - 1)
        grad.putpixel((0, y), tuple(int(top[i] * (1 - t) + bot[i] * t) for i in range(3)))
    grad = grad.resize((S, S))
    img.paste(grad, (0, 0))
    d = ImageDraw.Draw(img, "RGBA")
    # top gloss
    gloss = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    gd = ImageDraw.Draw(gloss)
    gd.ellipse((-S * 0.25, -S * 0.72, S * 1.25, S * 0.52), fill=(255, 255, 255, 118))
    img = Image.alpha_composite(img, gloss)
    d = ImageDraw.Draw(img, "RGBA")
    u = S / 100.0
    if kind == "keyboard":
        # dark key caps on light body
        for r in range(3):
            for c in range(4 if r < 2 else 3):
                x0 = (14 + c * 19 + (10 if r == 2 else 0)) * u
                y0 = (24 + r * 19) * u
                d.rounded_rectangle((x0, y0, x0 + 14 * u, y0 + 14 * u), radius=3 * u, fill=(60, 68, 78, 235))
                d.rounded_rectangle((x0 + 1.5 * u, y0 + 1.5 * u, x0 + 12.5 * u, y0 + 6 * u), radius=2 * u, fill=(255, 255, 255, 45))
        d.rounded_rectangle((24 * u, 81 * u, 76 * u, 89 * u), radius=4 * u, fill=(60, 68, 78, 235))
    elif glyph == "page":
        # two stacked pages + V; vellum = parchment
        d.rounded_rectangle((27 * u, 17 * u, 77 * u, 78 * u), radius=7 * u, fill=(255, 255, 255, 70))
        d.rounded_rectangle((22 * u, 22 * u, 72 * u, 84 * u), radius=8 * u, fill=(250, 247, 240, 255))
        d.rounded_rectangle((22 * u, 22 * u, 72 * u, 84 * u), radius=8 * u, outline=(180, 170, 150, 160), width=max(1, int(u * 1.4)))
        # folded corner
        d.polygon([(58 * u, 22 * u), (72 * u, 36 * u), (58 * u, 36 * u)], fill=(224, 214, 196, 255))
        # V glyph in blue
        d.line([(33 * u, 43 * u), (47 * u, 73 * u), (61 * u, 43 * u)], fill=(24, 86, 180, 255), width=int(6.5 * u), joint="curve")
    elif glyph == "compass":
        d.ellipse((17 * u, 17 * u, 83 * u, 83 * u), fill=(250, 252, 255, 255), outline=(120, 140, 165, 180), width=int(1.2 * u))
        for a in range(0, 360, 30):
            ra = math.radians(a)
            d.line([(50 * u + 31 * u * math.cos(ra), 50 * u + 31 * u * math.sin(ra)), (50 * u + 34.5 * u * math.cos(ra), 50 * u + 34.5 * u * math.sin(ra))], fill=(90, 105, 125, 200), width=max(1, int(u)))
        # needle
        d.polygon([(50 * u, 22 * u), (57 * u, 50 * u), (43 * u, 50 * u)], fill=(220, 50, 40, 255))
        d.polygon([(50 * u, 22 * u), (53 * u, 50 * u), (47 * u, 50 * u)], fill=(255, 120, 100, 255))
        d.polygon([(50 * u, 78 * u), (57 * u, 50 * u), (43 * u, 50 * u)], fill=(240, 244, 250, 255))
        d.ellipse((46 * u, 46 * u, 54 * u, 54 * u), fill=(55, 65, 80, 255))
    elif glyph == "bag":
        d.rounded_rectangle((26 * u, 36 * u, 74 * u, 82 * u), radius=8 * u, fill=(250, 252, 255, 255))
        d.arc((35 * u, 18 * u, 65 * u, 52 * u), 180, 360, fill=(250, 252, 255, 255), width=int(5 * u))
        # A made of a compass-less stylized nib (original): blue chevron mark
        d.line([(38 * u, 62 * u), (50 * u, 46 * u), (62 * u, 62 * u)], fill=(26, 100, 200, 255), width=int(6 * u), joint="curve")
        d.line([(38 * u, 62 * u), (62 * u, 62 * u)], fill=(26, 100, 200, 255), width=int(6 * u))
    elif glyph == "gear":
        cx, cy = 50 * u, 50 * u
        pts = []
        teeth = 10
        for i in range(teeth * 4):
            a = 2 * math.pi * i / (teeth * 4)
            r = (37 if (i % 4) in (0, 1) else 29) * u
            pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
        d.polygon(pts, fill=(245, 247, 250, 255))
        d.ellipse((41 * u, 41 * u, 59 * u, 59 * u), fill=(66, 74, 86, 255))
        d.ellipse((46 * u, 46 * u, 54 * u, 54 * u), fill=(225, 230, 236, 255))
    # border + inner highlight
    d.rounded_rectangle((1 * u, 1 * u, 99 * u, 99 * u), radius=20 * u, outline=(0, 0, 0, 90), width=max(1, int(1.5 * u)))
    mask = rounded_mask(S, int(S * 0.2237))
    img.putalpha(mask)
    return img

def main():
    modules = {"app": "app", "settings": "settings", "browser": "browser", "store": "store", "keyboard": "keyboard"}
    for mod, kind in modules.items():
        for dens, size in D.items():
            outdir = os.path.join(ROOT, mod, "src", "main", "res", f"mipmap-{dens}")
            os.makedirs(outdir, exist_ok=True)
            img = draw_icon(kind, 512).resize((size, size), Image.LANCZOS)
            img.save(os.path.join(outdir, "ic_launcher.png"))
        # round icon for launchers that request it
        for dens, size in D.items():
            outdir = os.path.join(ROOT, mod, "src", "main", "res", f"mipmap-{dens}")
            img = draw_icon(kind, 512)
            mask = Image.new("L", (512, 512), 0)
            ImageDraw.Draw(mask).ellipse((0, 0, 511, 511), fill=255)
            img.putalpha(mask)
            img = img.resize((size, size), Image.LANCZOS)
            img.save(os.path.join(outdir, "ic_launcher_round.png"))
    print("icons generated")

if __name__ == "__main__":
    main()
