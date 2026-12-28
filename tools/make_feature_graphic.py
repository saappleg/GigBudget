#!/usr/bin/env python3
"""Draw the 1024x500 Google Play feature graphic for Gig Budget.

Needs Pillow (`pip install pillow`) and a Roboto font folder. The fonts ship inside the
Robolectric test runtime, or point FONT_DIR at any folder with Roboto-Bold.ttf, Roboto-Medium.ttf
and Roboto-Regular.ttf.

    python3 tools/make_feature_graphic.py [docs/feature-graphic.png]

The output is a 24-bit PNG with no transparency, which is what Play asks for.
"""
import glob
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1024, 500
INK_TOP = (29, 36, 46)
INK_BOTTOM = (11, 14, 18)
PAPER = (247, 244, 236)
MARIGOLD = (255, 194, 75)
TEAL = (99, 217, 205)
MUTED = (180, 184, 195)


def font_dir():
    env = os.environ.get("FONT_DIR")
    if env:
        return env
    hits = sorted(glob.glob("/tmp/robolectric-nativeruntime-assets/fonts-*/fonts"))
    if hits:
        return hits[0]
    raise SystemExit("No font folder found. Set FONT_DIR to a folder with Roboto-*.ttf.")


def font(name, size):
    return ImageFont.truetype(os.path.join(font_dir(), name), size)


def background():
    img = Image.new("RGB", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(0, W, 1):
            t = (x / W * 0.35 + y / H * 0.65)
            px[x, y] = tuple(
                round(INK_TOP[i] + (INK_BOTTOM[i] - INK_TOP[i]) * t) for i in range(3)
            )
    return img.convert("RGBA")


def bloom(img, cx, cy, rx, ry, color, alpha):
    layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)
    d.ellipse((cx - rx, cy - ry, cx + rx, cy + ry), fill=color + (alpha,))
    layer = layer.filter(ImageFilter.GaussianBlur(110))
    return Image.alpha_composite(img, layer)


def icon(img, x, y, size):
    """The launcher dial, redrawn at [size] in a rounded ink tile at (x, y)."""
    scale = size / 108.0
    tile = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    d = ImageDraw.Draw(tile)
    d.rounded_rectangle((0, 0, size - 1, size - 1), radius=round(24 * scale), fill=(20, 24, 31, 255))

    # The dial centre is (54, 62) in the 108 viewBox; the arc rides its top half.
    cx, cy, r = 54 * scale, 62 * scale, 24.5 * scale
    stroke = max(3, round(6 * scale))
    d.arc((cx - r, cy - r, cx + r, cy + r), 210, 330, fill=(90, 94, 102, 255), width=stroke)
    d.arc((cx - r, cy - r, cx + r, cy + r), 210, 298, fill=MARIGOLD + (255,), width=stroke)
    ang = math.radians(-62)
    needle = 16 * scale
    d.line(
        (cx, cy, cx + needle * math.cos(ang), cy + needle * math.sin(ang)),
        fill=PAPER + (255,),
        width=max(3, round(4.5 * scale)),
    )
    pivot = max(3, round(5 * scale))
    d.ellipse((cx - pivot, cy - pivot, cx + pivot, cy + pivot), fill=PAPER + (255,))
    dot = max(2, round(2.4 * scale))
    d.ellipse((cx - dot, cy - dot, cx + dot, cy + dot), fill=(20, 24, 31, 255))
    stand_y = 80 * scale
    d.line(
        (42 * scale, stand_y, 66 * scale, stand_y),
        fill=(90, 94, 102, 255),
        width=max(2, round(4 * scale)),
    )
    img.alpha_composite(tile, (round(x), round(y)))


def text(img, xy, value, fnt, fill):
    ImageDraw.Draw(img).text(xy, value, font=fnt, fill=fill)


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "docs/feature-graphic.png"
    img = background()
    img = bloom(img, 900, 40, 380, 260, MARIGOLD, 70)
    img = bloom(img, 140, 520, 420, 260, TEAL, 45)

    # Accent hairline and the dial tile.
    d = ImageDraw.Draw(img, "RGBA")
    d.rounded_rectangle((88, 152, 96, 348), radius=4, fill=MARIGOLD + (255,))
    icon(img, 136, 178, 144)

    title_font = font("Roboto-Bold.ttf", 92)
    sub_font = font("Roboto-Medium.ttf", 36)
    body_font = font("Roboto-Regular.ttf", 25)
    chip_font = font("Roboto-Medium.ttf", 22)

    text(img, (330, 150), "Gig Budget", title_font, PAPER + (255,))
    text(img, (334, 262), "Every bill becomes a shift target.", sub_font, MARIGOLD + (255,))
    text(
        img,
        (334, 316),
        "Tonight's number, payouts, tax pack and backups.",
        body_font,
        MUTED + (255,),
    )

    chips = ["Works offline", "No account", "Tax pack", "Offer floor", "Backup health"]
    x, y = 334, 382
    for label in chips:
        tw = d.textlength(label, font=chip_font)
        w = tw + 36
        if x + w > W - 48:
            break
        # The tile is blended by hand: Pillow draws RGBA fills onto an RGBA image without
        # compositing, so a translucent white would come out as a near-white pill.
        d.rounded_rectangle((x, y, x + w, y + 44), radius=22, fill=(45, 50, 58, 255), outline=(74, 79, 88, 255))
        d.text((x + 18, y + 9), label, font=chip_font, fill=PAPER + (255,))
        x += w + 12

    final = img.convert("RGB")
    final.save(out, "PNG", optimize=True)
    print(f"wrote {out} {final.size[0]}x{final.size[1]} mode={final.mode}")


if __name__ == "__main__":
    main()
