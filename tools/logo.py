#!/usr/bin/env python3
"""Draws the app-logo options as one picture: build/logo/options.png.

Every logo is described in Android's icon space: a 108 x 108 square of which
the middle circle (72 wide) is what a phone shows, and the middle 66 is always
safe. Shapes are either LCD segments (bars with pointed ends) or squares on a
4-unit grid, the same pixel size the first logo used.

    python3 tools/logo.py            # all options, one sheet
    python3 tools/logo.py --apply B  # put option B into the Android app
    python3 tools/logo.py --readme B # the picture at the top of the README
"""
import math
import os
import sys

from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONTS = os.path.join(ROOT, "android/app/src/main/assets/fonts")
OUT = os.path.join(ROOT, "build/logo")

GROUND = (0xC3, 0xCC, 0xAA)
INK = (0x1C, 0x24, 0x16)
GHOST = 0.13  # how dark an unlit segment is, 0 to 1


def seg(p, q, t=7.0, gap=1.6):
    """An LCD segment from p to q: a bar with pointed ends, pulled in a little so neighbours do not touch."""
    (x1, y1), (x2, y2) = p, q
    d = math.hypot(x2 - x1, y2 - y1)
    ux, uy = (x2 - x1) / d, (y2 - y1) / d
    nx, ny = -uy, ux
    x1, y1, x2, y2 = x1 + ux * gap, y1 + uy * gap, x2 - ux * gap, y2 - uy * gap
    h = t / 2
    return [
        (x1, y1),
        (x1 + ux * h + nx * h, y1 + uy * h + ny * h),
        (x2 - ux * h + nx * h, y2 - uy * h + ny * h),
        (x2, y2),
        (x2 - ux * h - nx * h, y2 - uy * h - ny * h),
        (x1 + ux * h - nx * h, y1 + uy * h - ny * h),
    ]


def box(cx, cy, w, h=None):
    h = w if h is None else h
    return [(cx - w / 2, cy - h / 2), (cx + w / 2, cy - h / 2), (cx + w / 2, cy + h / 2), (cx - w / 2, cy + h / 2)]


def grid(rows, cell=4.0):
    """Squares for a pixel drawing, centred in the icon."""
    n = len(rows)
    o = 54 - n * cell / 2
    out = []
    for y, row in enumerate(rows):
        x = 0
        while x < len(row):
            if row[x] == "#":
                x2 = x
                while x2 < len(row) and row[x2] == "#":
                    x2 += 1
                out.append([(o + x * cell, o + y * cell), (o + x2 * cell, o + y * cell), (o + x2 * cell, o + (y + 1) * cell), (o + x * cell, o + (y + 1) * cell)])
                x = x2
            else:
                x += 1
    return out


def digit(lit, left=39.0, top=27.0, w=30.0, h=54.0, t=7.0):
    """A seven-segment digit. Segments are named a to g, clockwise from the top, g in the middle."""
    r, mid, bottom = left + w, top + h / 2, top + h
    where = {
        "a": ((left, top), (r, top)),
        "b": ((r, top), (r, mid)),
        "c": ((r, mid), (r, bottom)),
        "d": ((left, bottom), (r, bottom)),
        "e": ((left, mid), (left, bottom)),
        "f": ((left, top), (left, mid)),
        "g": ((left, mid), (r, mid)),
    }
    on = [seg(*where[k], t=t) for k in lit]
    off = [seg(*where[k], t=t) for k in where if k not in lit]
    return on, off


def house(colon):
    apex, el, er, bl, br = (54, 28), (33, 49), (75, 49), (33, 77), (75, 77)
    on = [seg(el, apex), seg(apex, er), seg(el, bl), seg(er, br), seg(bl, br)]
    off = [seg(el, er)]
    if colon:
        on += [box(54, 59, 6), box(54, 69, 6)]
    return on, off


def face():
    on = [box(43, 41, 9), box(65, 41, 9), seg((34, 54), (34, 73)), seg((34, 73), (74, 73)), seg((74, 54), (74, 73))]
    return on, []


PIXEL_HOUSE = [
    "............",
    ".....##.....",
    "....####....",
    "...##..##...",
    "..##....##..",
    ".##......##.",
    "##........##",
    ".#........#.",
    ".#..####..#.",
    ".#..#..#..#.",
    ".#..#..#..#.",
    ".####..####.",
]

SUN = [  # the logo the app has now
    ".....##.....",
    "............",
    "..#......#..",
    "....####....",
    "...######...",
    "#..######..#",
    "#..######..#",
    "...######...",
    "....####....",
    "..#......#..",
    "............",
    ".....##.....",
]

DARK_GROUND = (0x1D, 0x21, 0x1B)
DARK_INK = (0xC3, 0xCC, 0xAA)

PIXEL_N = [
    "............",
    ".##......##.",
    ".###.....##.",
    ".####....##.",
    ".##.##...##.",
    ".##..##..##.",
    ".##...##.##.",
    ".##....####.",
    ".##.....###.",
    ".##......##.",
    ".##......##.",
    "............",
]

TILE_N = [
    "................",
    ".##############.",
    ".##############.",
    ".##..######..##.",
    ".##...#####..##.",
    ".##....####..##.",
    ".##..#..###..##.",
    ".##..##..##..##.",
    ".##..###..#..##.",
    ".##..####....##.",
    ".##..#####...##.",
    ".##..######..##.",
    ".##..######..##.",
    ".##############.",
    ".##############.",
    "................",
]


def big_n():
    """A capital N as an old 14-segment display draws it: two uprights and a slanted bar, the unlit bars faint."""
    left, right, top, mid, bottom = 37.0, 71.0, 27.0, 54.0, 81.0
    on = [
        seg((left, top), (left, mid)), seg((left, mid), (left, bottom)),
        seg((right, top), (right, mid)), seg((right, mid), (right, bottom)),
        seg((left + 6, top + 5), (54, mid), t=6.0, gap=1.0), seg((54, mid), (right - 6, bottom - 5), t=6.0, gap=1.0),
    ]
    off = [seg((left, top), (right, top)), seg((left, bottom), (right, bottom))]
    return on, off


OPTIONS = [
    ("A", "Segment house", "Home, built from the clock's bars", house(False)),
    ("B", "House with colon", "Home plus the clock's two dots", house(True)),
    ("C", "Segment face", "Clock dots as eyes, a segment smile", face()),
    ("D", "Segment letter", "h for home; can be the name's first letter", digit("fegc")),
    ("E", "Pixel house", "Same pixel style as the app icons", (grid(PIXEL_HOUSE), [])),
    ("now", "Current", "What the app has today", (grid(SUN), [])),
    ("N1", "Pixel N", "Chunky N in the app icons' pixel style", (grid(PIXEL_N), [])),
    ("N2", "N tile", "Like the launcher's own letter tiles", (grid(TILE_N, 3.0), [])),
    ("N3", "Segment N", "N as an old LCD draws it, unlit bars faint", big_n()),
    ("N4", "Small n", "n on a clock digit, unlit bars faint", digit("egc")),
]


def rows(text):
    return text.split()


def centred(on, k):
    """Scales a drawing and puts it in the exact middle of the icon."""
    xs, ys = [x for p in on for x, _ in p], [y for p in on for _, y in p]
    cx, cy = (min(xs) + max(xs)) / 2, (min(ys) + max(ys)) / 2
    return [[(54 + (x - cx) * k, 54 + (y - cy) * k) for x, y in p] for p in on], []


# The round for the name Pixo Home: simple ones, all in dark (a face and four squares were dropped by the user).
PIXO = [
    ("P1", "Pixel P", "Thinner lines and a bigger opening", (grid(rows("""
        .#######.. .########. .##....##. .##....##. .##....##. .########. .#######.. .##....... .##....... .##......."""), 4.8), [])),
    ("P2", "Clock P", "Only the lit bars, a little thicker", centred(digit("abefg", t=9.0)[0], 0.86)),
    ("P3", "Solid house", "Pixel house, filled in so it is bolder when small", (grid(rows("""
        .....##..... ....####.... ...######... ..########.. .##########. ############
        .##########. .##########. .####..####. .####..####. .####..####. ............"""), 4.6), [])),
    ("P6", "One pixel", "A single pixel in a frame: the o in Pixo", ([
        box(54, 54, 14), box(54, 33, 48, 6), box(54, 75, 48, 6), box(33, 54, 6, 48), box(75, 54, 6, 48)], [])),
]
OPTIONS += PIXO


def mix(a, b, k):
    return tuple(round(a[i] * (1 - k) + b[i] * k) for i in range(3))


def icon(shapes, size, ground=GROUND, ink=INK, shape="circle"):
    """The icon as a phone shows it: the middle 72 units, cut to a circle (or a rounded square)."""
    on, off = shapes
    k = 4 * size / 72.0  # draw 4x too big, then shrink, for smooth edges
    full = Image.new("RGB", (round(108 * k), round(108 * k)), ground)
    d = ImageDraw.Draw(full)
    for poly in off:
        d.polygon([(x * k, y * k) for x, y in poly], fill=mix(ground, ink, GHOST))
    for poly in on:
        d.polygon([(x * k, y * k) for x, y in poly], fill=ink)
    crop = full.crop((round(18 * k), round(18 * k), round(90 * k), round(90 * k))).resize((size * 4, size * 4), Image.LANCZOS)
    mask = Image.new("L", crop.size, 0)
    md = ImageDraw.Draw(mask)
    if shape == "circle":
        md.ellipse((0, 0, crop.size[0] - 1, crop.size[1] - 1), fill=255)
    else:
        md.rounded_rectangle((0, 0, crop.size[0] - 1, crop.size[1] - 1), radius=crop.size[0] * 0.24, fill=255)
    out = Image.new("RGBA", crop.size, (0, 0, 0, 0))
    out.paste(crop, (0, 0), mask)
    return out.resize((size, size), Image.LANCZOS)


def font(name, size, weight=None):
    f = ImageFont.truetype(os.path.join(FONTS, name), size)
    if weight is not None:
        try:
            f.set_variation_by_axes([weight])
        except (OSError, AttributeError):
            pass
    return f


def wrap(d, text, f, width):
    lines, cur = [], ""
    for word in text.split():
        trial = (cur + " " + word).strip()
        if cur and d.textlength(trial, font=f) > width:
            lines.append(cur)
            cur = word
        else:
            cur = trial
    return lines + [cur]


def sheet(names, options=None, title="Logo options", out="options.png", ground=GROUND, ink=INK):
    options = options or OPTIONS
    back, text, dim = (38, 40, 38), (232, 234, 226), (150, 154, 144)
    tile, pad, cols, row_h = 330, 34, 3, 356
    rows = (len(options) + cols - 1) // cols
    top = 92
    names_h = 250 if names else 0
    w = pad * 2 + cols * tile
    h = top + rows * row_h + names_h + pad
    img = Image.new("RGB", (w, h), back)
    d = ImageDraw.Draw(img)
    big, small, tiny = font("handjet.ttf", 44, 600), font("handjet.ttf", 32, 500), font("handjet.ttf", 24, 400)
    d.text((pad, 20), title, font=big, fill=text)
    d.text((pad, 62), "Under each: phone size, rounded square, one colour on light, one colour on dark", font=tiny, fill=dim)
    for i, (key, name, why, shapes) in enumerate(options):
        x = pad + (i % cols) * tile
        y = top + 16 + (i // cols) * row_h
        big_icon = icon(shapes, 176, ground=ground, ink=ink)
        img.paste(big_icon, (x, y), big_icon)
        for j, im in enumerate([
            icon(shapes, 52, ground=ground, ink=ink),
            icon(shapes, 52, ground=ground, ink=ink, shape="square"),
            icon(shapes, 52, ground=(226, 232, 214), ink=(52, 70, 40)),
            icon(shapes, 52, ground=(44, 54, 38), ink=(205, 218, 180)),
        ]):
            img.paste(im, (x + 196 + (j % 2) * 62, y + 26 + (j // 2) * 62), im)
        d.text((x, y + 188), key + "  " + name, font=small, fill=text)
        for j, line in enumerate(wrap(d, why, tiny, tile - 30)[:2]):
            d.text((x, y + 226 + j * 26), line, font=tiny, fill=dim)
    if names:
        y = top + rows * row_h + 6
        d.text((pad, y), "Name options", font=big, fill=text)
        d.text((pad + 250, y + 14), "shown in the app's own font", font=tiny, fill=dim)
        y += 62
        gap = 14
        nw = (w - pad * 2 - gap * (len(names) - 1)) // len(names)
        for i, (name, why) in enumerate(names):
            x = pad + i * (nw + gap)
            d.rectangle((x, y, x + nw, y + 150), fill=GROUND)
            size = 62
            f = font("handjet.ttf", size, 700)
            while d.textlength(name, font=f) > nw - 24:
                size -= 2
                f = font("handjet.ttf", size, 700)
            d.text((x + (nw - d.textlength(name, font=f)) / 2, y + 22 + (62 - size) // 2), name, font=f, fill=INK)
            for j, line in enumerate(wrap(d, why, tiny, nw - 20)[:2]):
                d.text((x + (nw - d.textlength(line, font=tiny)) / 2, y + 96 + j * 24), line, font=tiny, fill=mix(GROUND, INK, 0.7))
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, out)
    img.save(path)
    return path


def apply(key, colour="C3CCAA"):
    """Writes the chosen logo into the Android app as a vector drawing (also used for the one-colour themed icon)."""
    shapes = next(o[3] for o in OPTIONS if o[0] == key)
    on, off = shapes

    def path(polys):
        return "".join("M" + "L".join("%.2f,%.2f" % (x, y) for x, y in poly) + "z" for poly in polys)

    xml = [
        '<?xml version="1.0" encoding="utf-8"?>',
        '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
        '    android:width="108dp"',
        '    android:height="108dp"',
        '    android:viewportWidth="108"',
        '    android:viewportHeight="108">',
    ]
    if off:
        xml += ['    <path', '        android:fillColor="#%02X%s"' % (round(GHOST * 255), colour), '        android:pathData="%s" />' % path(off)]
    xml += ['    <path', '        android:fillColor="#%s"' % colour, '        android:pathData="%s" />' % path(on), '</vector>', '']
    out = os.path.join(ROOT, "android/app/src/main/res/drawable/ic_launcher_foreground.xml")
    with open(out, "w") as f:
        f.write("\n".join(xml))
    return out


NAMES = [
    ("Nirob", "Bangla for quiet"),
    ("Quartz", "like the quartz digital watch"),
    ("Segment", "the bars that draw the clock"),
    ("Ghori", "Bangla for clock"),
    ("Pocket LCD", "says what it is"),
]

def preview(key):
    """One logo in dark, big and at phone sizes: build/logo/logo.png."""
    shapes = next(o[3] for o in OPTIONS if o[0] == key)
    img = Image.new("RGB", (560, 300), (38, 40, 38))
    kinds = [
        (220, 20, 40, dict(ground=DARK_GROUND, ink=DARK_INK)),
        (96, 270, 40, dict(ground=DARK_GROUND, ink=DARK_INK, shape="square")),
        (56, 270, 160, dict(ground=DARK_GROUND, ink=DARK_INK)),
        (56, 340, 160, dict(ground=(226, 232, 214), ink=(52, 70, 40))),
        (56, 410, 160, dict(ground=(44, 54, 38), ink=(205, 218, 180))),
        (36, 480, 170, dict(ground=DARK_GROUND, ink=DARK_INK)),
    ]
    for size, x, y, how in kinds:
        im = icon(shapes, size, **how)
        img.paste(im, (x, y), im)
    os.makedirs(OUT, exist_ok=True)
    path = os.path.join(OUT, "logo.png")
    img.save(path)
    return path


if __name__ == "__main__":
    if "--dark" in sys.argv:
        order = ["N1", "N2", "N3", "N4", "E", "C"]
        keep = [next(o for o in OPTIONS if o[0] == k) for k in order]
        print(sheet([], keep, "Logo in dark", "dark.png", DARK_GROUND, DARK_INK))
    elif "--preview" in sys.argv:
        print(preview(sys.argv[sys.argv.index("--preview") + 1]))
    elif "--readme" in sys.argv:
        key = sys.argv[sys.argv.index("--readme") + 1]
        path = os.path.join(ROOT, "screens/show/logo.png")
        icon(next(o[3] for o in OPTIONS if o[0] == key), 256, ground=DARK_GROUND, ink=DARK_INK, shape="square").save(path, optimize=True)
        print(path)
    elif "--apply" in sys.argv:
        print(apply(sys.argv[sys.argv.index("--apply") + 1]))
    else:
        print(sheet(NAMES if "--no-names" not in sys.argv else []))
