#!/usr/bin/env python3
"""Compose the Play listing phone screenshots (1080x1920) from the Robolectric renders.

The app's own rendered screens are written by `ScreenshotRenderTest` to
`app/build/screenshots/`. This script frames five of them on the Gig Budget ink canvas with a
short caption, because the raw renders are 1233x2673, which is taller than the 9:16 Play accepts.
These are renders of the real Compose UI from the JVM test host, not captures from a phone.

    python3 tools/make_listing_screenshots.py

Needs Pillow and Roboto fonts (see tools/make_feature_graphic.py for FONT_DIR).
"""
import glob
import os
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

W, H = 1080, 1920
INK_TOP = (23, 28, 36)
INK_BOTTOM = (9, 12, 16)
PAPER = (247, 244, 236)
MARIGOLD = (255, 194, 75)
MUTED = (170, 175, 185)
BORDER = (46, 52, 61)

SHOTS = [
    ("01-tonight", "tonight-light", "TONIGHT", "See what is covered and what to earn next"),
    ("02-plan", "plan-light", "PLAN", "See how bills are funded across the week"),
    ("03-money", "balances-dark", "MONEY", "Balances, pending payouts and safe to spend"),
    ("04-weeks", "history-light", "WEEKS", "What the last weeks paid, night by night"),
    ("05-coach", "coach-dark", "COACH", "Check an offer against your earning floor"),
]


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


def canvas():
    img = Image.new("RGB", (W, H))
    px = img.load()
    for y in range(H):
        for x in range(W):
            t = x / W * 0.3 + y / H * 0.7
            px[x, y] = tuple(round(INK_TOP[i] + (INK_BOTTOM[i] - INK_TOP[i]) * t) for i in range(3))
    img = img.convert("RGBA")
    for cx, cy, rx, ry, color, alpha in ((980, 60, 420, 300, MARIGOLD, 46), (60, 1880, 460, 300, (99, 217, 205), 26)):
        layer = Image.new("RGBA", (W, H), (0, 0, 0, 0))
        ImageDraw.Draw(layer).ellipse((cx - rx, cy - ry, cx + rx, cy + ry), fill=color + (alpha,))
        img = Image.alpha_composite(img, layer.filter(ImageFilter.GaussianBlur(120)))
    return img


def screen_frame(source):
    """Top screen of a render (1233 wide), scaled to 760 px wide with rounded corners."""
    im = Image.open(source).convert("RGB")
    im = im.crop((0, 0, im.width, min(im.height, 2673)))
    width = 760
    height = round(im.height * width / im.width)
    im = im.resize((width, height), Image.LANCZOS)
    mask = Image.new("L", (width, height), 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, width - 1, height - 1), radius=42, fill=255)
    frame = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    frame.paste(im, (0, 0), mask)
    ImageDraw.Draw(frame).rounded_rectangle(
        (0, 0, width - 1, height - 1), radius=42, outline=BORDER + (255,), width=2
    )
    return frame


def main():
    root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    src_dir = os.environ.get("GIGBUDGET_SCREENSHOT_DIR", os.path.join(root, "app", "build", "screenshots"))
    out_dir = os.environ.get("GIGBUDGET_LISTING_DIR", os.path.join(root, "docs", "screenshots"))
    os.makedirs(out_dir, exist_ok=True)

    base = canvas()
    # Soft shadow behind the phone frame, painted once before any frame goes on.
    shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((150, 104, 930, 1760), radius=46, fill=(0, 0, 0, 150))
    base_shadow = Image.alpha_composite(base, shadow.filter(ImageFilter.GaussianBlur(26)))

    kicker_font = font("Roboto-Bold.ttf", 27)
    caption_font = font("Roboto-Medium.ttf", 37)

    for name, source, kicker, caption in SHOTS:
        src = os.path.join(src_dir, source + ".png")
        if not os.path.exists(src):
            raise SystemExit(f"Missing render {src}; run :app:testDebugUnitTest first.")
        img = base_shadow.copy()
        frame = screen_frame(src)
        img.alpha_composite(frame, (160, 96))
        d = ImageDraw.Draw(img, "RGBA")
        # Letter-spaced kicker, then the caption, both centred.
        spacing = 4
        kw = sum(d.textlength(ch, font=kicker_font) + spacing for ch in kicker) - spacing
        kx = (W - kw) / 2
        for ch in kicker:
            d.text((kx, 1790), ch, font=kicker_font, fill=MARIGOLD + (255,))
            kx += d.textlength(ch, font=kicker_font) + spacing
        cw = d.textlength(caption, font=caption_font)
        d.text(((W - cw) / 2, 1832), caption, font=caption_font, fill=PAPER + (255,))
        out = os.path.join(out_dir, name + ".png")
        img.convert("RGB").save(out, "PNG", optimize=True)
        print(f"wrote {out} {W}x{H}")


if __name__ == "__main__":
    sys.exit(main())
