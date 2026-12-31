#!/usr/bin/env python3
"""Generate SpruceTune icons + Play Store feature graphic (dark studio + acoustic guitar + mint needle).

Palette: #111718 background, #1A2224 card, mint #A6F0A8 accent, crisp text #E6ECEB,
warm spruce #E2B26F → #B6783E, rosewood #5A3A2A / #35231B, cream #EADFC8.

Emblem: a warm acoustic guitar drawn in vector-like polygons (headstock, neck with frets,
spruce top with soundhole, rosewood bridge, six strings, tuning pegs outside the headstock)
with a mint tuner-needle gauge centred on the soundhole, needle locked at 0.

Outputs:
  downloads/sprucetune-icon-512.png           (512x512 Play Console icon)
  downloads/sprucetune-icon-1024.png          (1024x1024 iOS AppIcon, no alpha)
  downloads/sprucetune-feature-1024x500.png   (1024x500 Play feature graphic)
  guitartuner-repo/app/src/main/res/mipmap-{mdpi..xxxhdpi}/ic_launcher.png,
      ic_launcher_round.png, ic_launcher_foreground.png
  guitartuner-ios-repo/MyGuitarTuner/Assets.xcassets/AppIcon.appiconset/AppIcon.png
"""
import math
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

REPO = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WS = os.path.dirname(REPO)
DOWNLOADS = os.path.join(WS, "downloads")
RES = os.path.join(REPO, "app", "src", "main", "res")
IOS_ICON = os.path.join(WS, "guitartuner-ios-repo", "MyGuitarTuner", "Assets.xcassets", "AppIcon.appiconset")

BG = (0x11, 0x17, 0x18)
CARD = (0x1A, 0x22, 0x24)
MINT = (0xA6, 0xF0, 0xA8)
MINT_DIM = (0x5C, 0x9A, 0x68)
TEXT = (0xE6, 0xEC, 0xEB)
MUTED = (0x8C, 0x9C, 0x99)
SPRUCE_HI = (0xE8, 0xBC, 0x7C)
SPRUCE_LO = (0xB0, 0x72, 0x3A)
ROSEWOOD = (0x5A, 0x3A, 0x2A)
ROSEWOOD_DARK = (0x35, 0x23, 0x1B)
CREAM = (0xEA, 0xDF, 0xC8)
BRASS = (0xB8, 0xA8, 0x8E)

FONT_SANS_BOLD = "/usr/share/fonts/truetype/liberation/LiberationSans-Bold.ttf"
FONT_SANS = "/usr/share/fonts/truetype/liberation/LiberationSans-Regular.ttf"
FONT_SERIF_BOLD = "/usr/share/fonts/truetype/liberation/LiberationSerif-Bold.ttf"
FONT_CJK = "/usr/share/fonts/pickle-hwp/NotoSansCJKkr-Regular.ttf"

EMBLEM = 1200


def studio_bg(w, h, glow_xy=(0.5, 0.42), glow_strength=40.0):
    """Dark studio gradient #1A2224 → #111718 with a soft mint radial glow."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    t = np.clip((x / max(1, w) * 0.25 + y / max(1, h) * 0.85), 0, 1)[..., None]
    c0 = np.array((0x1B, 0x24, 0x26), np.float32)
    c1 = np.array(BG, np.float32)
    col = c0 + (c1 - c0) * t
    img = Image.fromarray(np.clip(col, 0, 255).astype(np.uint8), "RGB").convert("RGBA")
    cx, cy = glow_xy[0] * w, glow_xy[1] * h
    r = np.sqrt((x - cx) ** 2 + (y - cy) ** 2) / (max(w, h) * 0.62)
    glow = np.clip(1.0 - r, 0, 1) ** 2.2 * glow_strength
    glow_rgba = Image.fromarray(
        np.dstack([
            np.full((h, w), MINT[0], np.uint8),
            np.full((h, w), MINT[1], np.uint8),
            np.full((h, w), MINT[2], np.uint8),
            np.clip(glow, 0, 255).astype(np.uint8),
        ]), "RGBA")
    img.alpha_composite(glow_rgba)
    return img


def _body_path_points(cx, top, bottom, half_w):
    """Points of an acoustic guitar body outline in 1200-space (top to bottom, right side then mirrored)."""
    pts = []
    # right side: (y_frac, width_frac) knots — upper bout, waist, lower bout
    knots = [
        (0.00, 0.10), (0.04, 0.52), (0.10, 0.78), (0.17, 0.78), (0.25, 0.56),
        (0.33, 0.50), (0.42, 0.60), (0.52, 0.92), (0.64, 1.00), (0.78, 0.94),
        (0.90, 0.66), (0.97, 0.30), (1.00, 0.0),
    ]
    h = bottom - top
    for f, wf in knots:
        pts.append((cx + half_w * wf, top + h * f))
    for f, wf in reversed(knots[:-1]):
        pts.append((cx - half_w * wf, top + h * f))
    return pts


def emblem_canonical():
    """RGBA emblem on a 1200x1200 transparent canvas, drawn at 2× then downsampled."""
    S = 2
    C = EMBLEM * S
    k = S
    layer = Image.new("RGBA", (C, C), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    def P(x, y):
        return (x * k, y * k)

    def R(x0, y0, x1, y1, **kw):
        d.rounded_rectangle([x0 * k, y0 * k, x1 * k, y1 * k], **kw)

    cx = 600

    # ── Neck ────────────────────────────────────────────────────────────────
    d.polygon([P(cx - 46, 300), P(cx + 46, 300), P(cx + 62, 700), P(cx - 62, 700)], fill=ROSEWOOD_DARK + (255,))
    # Frets
    scale_nut, scale_saddle = 300, 900
    for n in range(1, 13):
        fy = scale_nut + (scale_saddle - scale_nut) * (1 - 2 ** (-n / 12))
        if fy > 690:
            break
        hw = 46 + (fy - 300) / 400 * 16
        d.line([P(cx - hw, fy), P(cx + hw, fy)], fill=CREAM + (140,), width=int(5 * k))
    # Fret dots
    for n in (3, 5, 7, 9, 12):
        fy = scale_nut + (scale_saddle - scale_nut) * (1 - 2 ** (-n / 12))
        prev = scale_nut + (scale_saddle - scale_nut) * (1 - 2 ** (-(n - 1) / 12))
        d.ellipse([P(cx - 10, (fy + prev) / 2 - 10)[0], P(cx - 10, (fy + prev) / 2 - 10)[1],
                   P(cx + 10, (fy + prev) / 2 + 10)[0], P(cx + 10, (fy + prev) / 2 + 10)[1]], fill=CREAM + (150,))

    # ── Body ────────────────────────────────────────────────────────────────
    body_pts = _body_path_points(cx, 690, 1110, 262)
    body_mask = Image.new("L", (C, C), 0)
    ImageDraw.Draw(body_mask).polygon([P(x, y) for x, y in body_pts], fill=255)
    # vertical spruce gradient inside the body mask
    grad = np.zeros((C, C, 4), np.uint8)
    ys = np.linspace(0, 1, C, dtype=np.float32)[:, None]
    top_y, bot_y = 690 * k, 1110 * k
    f = np.clip((np.arange(C, dtype=np.float32)[:, None] - top_y) / (bot_y - top_y), 0, 1)
    c_hi = np.array(SPRUCE_HI, np.float32)
    c_lo = np.array(SPRUCE_LO, np.float32)
    c_end = np.array((0x8E, 0x59, 0x2C), np.float32)
    lo = c_hi + (c_lo - c_hi) * np.clip(f / 0.6, 0, 1)
    hi = c_lo + (c_end - c_lo) * np.clip((f - 0.6) / 0.4, 0, 1)
    col = np.where(f <= 0.6, lo, hi).astype(np.uint8)
    grad[..., :3] = np.broadcast_to(col[:, :, None, :], (C, C, 3)) if False else 0
    body_rgb = Image.fromarray(np.dstack([np.broadcast_to(col[:, 0:1], (C, C)).astype(np.uint8),
                                           np.broadcast_to(col[:, 1:2], (C, C)).astype(np.uint8),
                                           np.broadcast_to(col[:, 2:3], (C, C)).astype(np.uint8)]), "RGB").convert("RGBA")
    body_rgb.putalpha(body_mask)
    layer.alpha_composite(body_rgb)
    d = ImageDraw.Draw(layer)
    # binding
    d.line([P(x, y) for x, y in body_pts] + [P(body_pts[0][0], body_pts[0][1])], fill=ROSEWOOD_DARK + (255,), width=int(12 * k), joint="curve")
    # upper-bout sheen
    d.arc([P(cx - 200, 720), P(cx + 200, 900)], 200, 340, fill=(255, 255, 255, 26), width=int(14 * k))

    # Pickguard
    d.polygon([P(cx - 150, 950), P(cx - 190, 1000), P(cx - 130, 1075), P(cx - 72, 1040), P(cx - 80, 950)],
              fill=ROSEWOOD + (200,))

    # Bridge
    R(cx - 130, 1010, cx + 130, 1058, radius=int(20 * k), fill=ROSEWOOD_DARK + (255,))
    for i in range(6):
        px = cx + (i - 2.5) * 30
        d.ellipse([P(px - 8, 1040)[0], P(px - 8, 1040)[1], P(px + 8, 1040)[0], P(px + 8, 1040)[1]], fill=CREAM + (255,))

    # Strings (bridge → nut)
    for i in range(6):
        w = [9, 8, 7, 6, 5, 4][i]
        xb = cx + (i - 2.5) * 30
        xn = cx + (i - 2.5) * 18
        d.line([P(xb, 1036), P(xn, 304)], fill=CREAM + (205,), width=int(w * k))
    # Nut
    R(cx - 92, 286, cx + 92, 310, radius=int(8 * k), fill=CREAM + (255,))

    # ── Headstock ───────────────────────────────────────────────────────────
    d.polygon([P(cx - 88, 288), P(cx + 88, 288), P(cx + 72, 96), P(cx - 72, 96)], fill=ROSEWOOD + (255,))
    d.line([P(cx - 88, 288), P(cx - 72, 96), P(cx + 72, 96), P(cx + 88, 288)], fill=ROSEWOOD_DARK + (255,), width=int(8 * k), joint="curve")
    d.ellipse([P(cx - 16, 150)[0], P(cx - 16, 150)[1], P(cx + 16, 150)[0], P(cx + 16, 150)[1]], fill=CREAM + (150,))

    # ── Tuning pegs outside the headstock (left: E2/A2/D3, right: G3/B3/E4) ──
    peg_rows = [120, 176, 232]
    for row in peg_rows:
        for side in (-1, 1):
            edge = cx + side * 80
            outer = cx + side * 186
            d.line([P(edge, row), P(outer, row)], fill=BRASS + (255,), width=int(18 * k))
            d.ellipse([P(outer - 40, row - 34)[0], P(outer - 40, row - 34)[1], P(outer + 40, row + 34)[0], P(outer + 40, row + 34)[1]],
                      fill=BRASS + (255,))
            d.ellipse([P(outer - 11, row - 11)[0], P(outer - 11, row - 11)[1], P(outer + 11, row + 11)[0], P(outer + 11, row + 11)[1]],
                      fill=ROSEWOOD_DARK + (230,))

    # ── Mint tuner gauge centred on the soundhole ───────────────────────────
    hx, hy = cx, 910
    # soundhole
    d.ellipse([P(hx - 74, hy - 74)[0], P(hx - 74, hy - 74)[1], P(hx + 74, hy + 74)[0], P(hx + 74, hy + 74)[1]], fill=(0x14, 0x0C, 0x0A, 255))
    d.ellipse([P(hx - 94, hy - 94)[0], P(hx - 94, hy - 94)[1], P(hx + 94, hy + 94)[0], P(hx + 94, hy + 94)[1]], outline=CREAM + (120,), width=int(7 * k))
    gr = 168
    box = [P(hx - gr, hy - gr)[0], P(hx - gr, hy - gr)[1], P(hx + gr, hy + gr)[0], P(hx + gr, hy + gr)[1]]
    d.arc(box, 200, 140, fill=MINT + (255,), width=int(22 * k))
    # in-tune zone (top centre)
    d.arc(box, 266, 8, fill=MINT + (255,), width=int(30 * k))
    # ticks
    for c in (-50, -25, 0, 25, 50):
        ang = math.radians(270 + c / 50 * 70)
        r0, r1 = gr - 26, gr + 26
        d.line([P(hx + math.cos(ang) * r0, hy + math.sin(ang) * r0), P(hx + math.cos(ang) * r1, hy + math.sin(ang) * r1)],
               fill=(TEXT if c == 0 else MUTED) + (230,), width=int((12 if c == 0 else 8) * k))
    # needle pointing straight up (in tune)
    d.line([P(hx, hy), P(hx, hy - gr * 0.86)], fill=MINT + (255,), width=int(26 * k))
    d.ellipse([P(hx - 34, hy - 34)[0], P(hx - 34, hy - 34)[1], P(hx + 34, hy + 34)[0], P(hx + 34, hy + 34)[1]], fill=BG + (255,), outline=MINT + (255,), width=int(12 * k))
    d.ellipse([P(hx - 11, hy - 11)[0], P(hx - 11, hy - 11)[1], P(hx + 11, hy + 11)[0], P(hx + 11, hy + 11)[1]], fill=MINT + (255,))

    return layer.resize((EMBLEM, EMBLEM), Image.LANCZOS)


_EMBLEM_CACHE = None


def get_emblem():
    global _EMBLEM_CACHE
    if _EMBLEM_CACHE is None:
        _EMBLEM_CACHE = emblem_canonical()
    return _EMBLEM_CACHE


def paste_emblem(img, cx, cy, size):
    layer = get_emblem().resize((max(8, int(round(size))), max(8, int(round(size)))), Image.LANCZOS)
    img.alpha_composite(layer, (int(round(cx - size / 2)), int(round(cy - size / 2))))
    return img


def make_icon(n=1024):
    img = studio_bg(n, n, glow_xy=(0.5, 0.46), glow_strength=46.0)
    ring = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    rd = ImageDraw.Draw(ring)
    pad = n * 0.055
    rd.rounded_rectangle([pad, pad, n - pad, n - pad], radius=n * 0.20, outline=MINT + (70,), width=max(2, int(n * 0.008)))
    img.alpha_composite(ring)
    paste_emblem(img, n / 2, n / 2 + n * 0.005, n * 0.98)
    return img.convert("RGB")


def circle_alpha(img):
    w, h = img.size
    mask = Image.new("L", (w, h), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, w - 1, h - 1), fill=255)
    out = img.convert("RGBA")
    out.putalpha(mask)
    return out


def make_foreground(size=1080):
    fg = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    paste_emblem(fg, size / 2, size / 2, size * 0.82)
    return fg


def make_feature():
    W, H = 1024, 500
    img = studio_bg(W, H, glow_xy=(0.18, 0.30), glow_strength=52.0)

    # Left emblem in a soft studio disc
    disc = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    dd = ImageDraw.Draw(disc)
    dd.ellipse([40, 58, 364, 382], fill=(0x1A, 0x22, 0x24, 255), outline=MINT + (90,), width=3)
    img.alpha_composite(disc)
    paste_emblem(img, 202, 220, 300)

    d = ImageDraw.Draw(img)
    f_title = ImageFont.truetype(FONT_SERIF_BOLD, 76)
    f_sub = ImageFont.truetype(FONT_SANS_BOLD, 32)
    f_body_b = ImageFont.truetype(FONT_SANS_BOLD, 23)
    f_body = ImageFont.truetype(FONT_CJK, 22)
    f_small = ImageFont.truetype(FONT_SANS, 17)

    x0 = 404
    # "Spruce" in crisp text + "Tune" in mint
    w_spruce = d.textlength("Spruce", font=f_title)
    d.text((x0, 28), "Spruce", font=f_title, fill=TEXT)
    d.text((x0 + w_spruce, 28), "Tune", font=f_title, fill=MINT)

    d.text((x0, 126), "Acoustic Guitar Tuner", font=f_sub, fill=TEXT)
    d.line((x0, 176, x0 + 110, 176), fill=MINT, width=5)

    lines = [
        ("YIN pitch engine", " · ±3¢ lock-in chime"),
        ("6 presets · A4 432–445 Hz", " · Capo 1–12"),
        ("Offline · no recording", " · EN | 한국어"),
    ]
    y = 200
    for bold, rest in lines:
        d.text((x0, y), bold, font=f_body_b, fill=TEXT)
        wb = d.textlength(bold, font=f_body_b)
        d.text((x0 + wb, y), rest, font=f_body, fill=MUTED)
        y += 44
    d.text((x0, 344), "Standard · Drop D · Open G · Open D · Eb · Chromatic", font=f_small, fill=MINT_DIM)

    # Mint "in tune" chip bottom-right
    chip = "±3¢ · IN TUNE"
    tw = d.textlength(chip, font=f_body_b)
    d.rounded_rectangle([W - 30 - tw - 40, 406, W - 30, 454], radius=24, fill=CARD, outline=MINT, width=2)
    d.text((W - 30 - tw - 20, 414), chip, font=f_body_b, fill=MINT)
    return img.convert("RGB")


def main():
    os.makedirs(DOWNLOADS, exist_ok=True)
    master = make_icon(1024)
    assert master.size == (1024, 1024)
    master.resize((512, 512), Image.LANCZOS).save(os.path.join(DOWNLOADS, "sprucetune-icon-512.png"), "PNG", optimize=True)
    master.save(os.path.join(DOWNLOADS, "sprucetune-icon-1024.png"), "PNG", optimize=True)

    densities = {"mdpi": (48, 108), "hdpi": (72, 162), "xhdpi": (96, 216), "xxhdpi": (144, 324), "xxxhdpi": (192, 432)}
    round_master = circle_alpha(master)
    fg_master = make_foreground(1080)
    for name, (legacy_px, fg_px) in densities.items():
        d = os.path.join(RES, f"mipmap-{name}")
        os.makedirs(d, exist_ok=True)
        master.resize((legacy_px, legacy_px), Image.LANCZOS).convert("RGB").save(os.path.join(d, "ic_launcher.png"), "PNG", optimize=True)
        round_master.resize((legacy_px, legacy_px), Image.LANCZOS).save(os.path.join(d, "ic_launcher_round.png"), "PNG", optimize=True)
        fg_master.resize((fg_px, fg_px), Image.LANCZOS).save(os.path.join(d, "ic_launcher_foreground.png"), "PNG", optimize=True)
        print(f"mipmap-{name}: ic_launcher {legacy_px}px, round {legacy_px}px, foreground {fg_px}px")

    feat = make_feature()
    feat.save(os.path.join(DOWNLOADS, "sprucetune-feature-1024x500.png"), "PNG", optimize=True)

    os.makedirs(IOS_ICON, exist_ok=True)
    master.save(os.path.join(IOS_ICON, "AppIcon.png"), "PNG", optimize=True)
    print("downloads/sprucetune-icon-512.png, sprucetune-icon-1024.png, sprucetune-feature-1024x500.png (1024x500)")


if __name__ == "__main__":
    main()
