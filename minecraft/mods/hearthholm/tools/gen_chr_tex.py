"""CHR (Claude): art of the new Founder's Chronicle.

textures/gui/chronicle.png (512x256): the open book 384x240 at (0,0) - leather cover, brass corners, two parchment pages
with a gutter; at x=384 the sprites: 12 bookmark ribbons 26x16 (y 0..191), arrows 18x12 (prev/next, idle/hover) at
(384,192), an ornament 64x7 at (384,216), a small fleuron 9x9 at (448,216).
textures/item/founders_chronicle.png (32x32): a leather book with a brass clasp and a hearth emblem.
"""
import os, random
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
TEX = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(1207)

LEATHER = [(46, 24, 16), (64, 34, 22), (84, 46, 28), (104, 60, 36), (126, 76, 46)]
BRASS = [(92, 62, 22), (150, 108, 40), (204, 160, 70), (240, 206, 120)]
PAPER = (236, 220, 184)
PAPER_DK = (214, 192, 150)
EDGE = (180, 150, 104)
INK = (70, 56, 38)
RIBBONS = [(176, 52, 40), (196, 120, 40), (70, 120, 64), (60, 96, 150), (128, 68, 128), (150, 40, 52),
           (184, 152, 60), (46, 110, 110), (120, 84, 52), (90, 90, 120), (160, 90, 70), (88, 130, 70)]


def lerp(a, b, t):
    return tuple(int(a[i] + (b[i] - a[i]) * t) for i in range(3))


def book(img):
    W, H = 384, 240
    px = img.load()
    # cover: leather with grain and a darker rim
    for y in range(H):
        for x in range(W):
            rim = min(x, y, W - 1 - x, H - 1 - y)
            base = LEATHER[2] if rim > 3 else LEATHER[1] if rim > 1 else LEATHER[0]
            n = rnd.random()
            if n < 0.12:
                base = LEATHER[1] if base != LEATHER[0] else base
            elif n > 0.95:
                base = LEATHER[3]
            px[x, y] = base + (255,)
    # stitched line along the cover rim
    for x in range(5, W - 5):
        if x % 4 < 2:
            px[x, 4] = LEATHER[4] + (255,)
            px[x, H - 5] = LEATHER[4] + (255,)
    for y in range(5, H - 5):
        if y % 4 < 2:
            px[4, y] = LEATHER[4] + (255,)
            px[W - 5, y] = LEATHER[4] + (255,)
    # page block: stacked edges under the pages (bottom and outer sides)
    for i in range(3):
        c = lerp(EDGE, PAPER_DK, i / 3)
        for x in range(9 - i, W - 9 + i):
            px[x, H - 10 + i] = c + (255,)
        for y in range(9, H - 9 + i):
            px[9 - i, y] = c + (255,)
            px[W - 10 + i, y] = c + (255,)
    # two pages
    for side in (0, 1):
        x0, x1 = (10, 191) if side == 0 else (193, 374)
        for y in range(8, H - 10):
            for x in range(x0, x1):
                # distance to the gutter and to the outer edges for ageing
                g = (x1 - x) if side == 0 else (x - x0)
                outer = min(x - x0, x1 - 1 - x, y - 8, H - 11 - y)
                t = 0.0
                if outer < 6:
                    t += (6 - outer) / 6 * 0.45
                if g < 14:
                    t += (14 - g) / 14 * 0.55
                c = lerp(PAPER, PAPER_DK, min(1.0, t))
                n = rnd.random()
                if n < 0.05:
                    c = lerp(c, PAPER_DK, 0.35)
                elif n > 0.985:
                    c = lerp(c, EDGE, 0.4)
                px[x, y] = c + (255,)
        # page fibres: a few faint horizontal streaks
        for _ in range(26):
            y = rnd.randrange(12, H - 14)
            x = rnd.randrange(x0 + 6, x1 - 30)
            for k in range(rnd.randrange(8, 26)):
                if x + k < x1 - 4:
                    r, gg, b, _a = px[x + k, y]
                    px[x + k, y] = lerp((r, gg, b), PAPER_DK, 0.25) + (255,)
    # gutter: a dark crease and the binding thread
    for y in range(8, H - 10):
        px[191, y] = (150, 120, 84, 255)
        px[192, y] = (120, 92, 60, 255)
        px[190, y] = lerp(px[190, y][:3], (150, 120, 84), 0.5) + (255,)
        px[193, y] = lerp(px[193, y][:3], (150, 120, 84), 0.5) + (255,)
    # brass corner fittings
    for (cx, cy, sx, sy) in ((0, 0, 1, 1), (W - 1, 0, -1, 1), (0, H - 1, 1, -1), (W - 1, H - 1, -1, -1)):
        for d in range(11):
            for e in range(11 - d):
                x, y = cx + sx * d, cy + sy * e
                edge = d == 10 - e or d == 0 or e == 0
                c = BRASS[1] if edge else BRASS[2]
                if d + e < 3:
                    c = BRASS[3]
                if d == 10 - e:
                    c = BRASS[0]
                px[x, y] = c + (255,)
        # rivet
        x, y = cx + sx * 3, cy + sy * 3
        px[x, y] = BRASS[0] + (255,)


def ribbon(img, x0, y0, col):
    d = ImageDraw.Draw(img)
    dark = lerp(col, (0, 0, 0), 0.35)
    light = lerp(col, (255, 255, 255), 0.25)
    w, h = 26, 16
    d.rectangle([x0, y0, x0 + w - 1, y0 + h - 1], fill=col + (255,))
    d.line([x0, y0, x0 + w - 1, y0], fill=light + (255,))
    d.line([x0, y0 + h - 1, x0 + w - 1, y0 + h - 1], fill=dark + (255,))
    # swallow-tail notch on the left end
    for k in range(5):
        for y in range(y0 + 8 - (5 - k), y0 + 8 + (5 - k)):
            img.putpixel((x0 + k, y), (0, 0, 0, 0))
    for y in range(y0 + 1, y0 + h - 1):
        img.putpixel((x0 + w - 1, y), dark + (255,))


def arrow(img, x0, y0, right, hover):
    col = (122, 46, 28) if hover else INK
    hi = (206, 132, 70) if hover else (140, 116, 84)
    pts = set()
    for x in range(1, 11):
        pts.add((x, 5)); pts.add((x, 6))
    for k in range(7):          # head: rows shrink towards the tip
        for y in range(k, 12 - k):
            pts.add((10 + k, y))
    pts.add((0, 4)); pts.add((0, 7)); pts.add((1, 4)); pts.add((1, 7))   # feather nocks
    for (x, y) in pts:
        if 0 <= y < 12:
            img.putpixel((x0 + (x if right else 17 - x), y0 + y), col + (255,))
    for x in range(2, 14):
        img.putpixel((x0 + (x if right else 17 - x), y0 + 5), hi + (255,))


def ornament(img, x0, y0):
    c = (122, 46, 28)
    m = (150, 120, 84)
    for x in range(64):
        img.putpixel((x0 + x, y0 + 3), m + (255,))
    for k in range(4):
        img.putpixel((x0 + 32 - k, y0 + 3 - k), c + (255,))
        img.putpixel((x0 + 32 + k, y0 + 3 - k), c + (255,))
        img.putpixel((x0 + 32 - k, y0 + 3 + k), c + (255,))
        img.putpixel((x0 + 32 + k, y0 + 3 + k), c + (255,))
    for x in (2, 61):
        for dy in (-1, 0, 1):
            img.putpixel((x0 + x, y0 + 3 + dy), c + (255,))


def fleuron(img, x0, y0):
    c = (122, 46, 28)
    for (x, y) in ((4, 0), (3, 1), (5, 1), (4, 2), (1, 3), (7, 3), (0, 4), (2, 4), (4, 4), (6, 4), (8, 4), (1, 5),
                   (7, 5), (4, 6), (3, 7), (5, 7), (4, 8), (4, 3), (4, 5)):
        img.putpixel((x0 + x, y0 + y), c + (255,))


def gui():
    img = Image.new("RGBA", (512, 256), (0, 0, 0, 0))
    book(img)
    for i, col in enumerate(RIBBONS):
        ribbon(img, 384, i * 16, col)
    arrow(img, 384, 192, False, False)
    arrow(img, 402, 192, True, False)
    arrow(img, 420, 192, False, True)
    arrow(img, 438, 192, True, True)
    ornament(img, 384, 216)
    fleuron(img, 448, 216)
    out = os.path.join(TEX, "gui", "chronicle.png")
    img.save(out)
    return out


def icon():
    """32x32: a closed leather book seen at a slight angle, pages on the right, brass clasp, hearth emblem."""
    im = Image.new("RGBA", (32, 32), (0, 0, 0, 0))
    p = im.load()
    OUT = (36, 18, 12)
    # page block (right and bottom edge)
    for y in range(6, 29):
        for x in range(24, 28):
            p[x, y] = (226, 208, 168, 255) if (y % 2 == 0 or x == 27) else (200, 178, 136, 255)
    for x in range(6, 28):
        for y in (27, 28):
            p[x, y] = (210, 188, 146, 255) if x % 2 else (226, 208, 168, 255)
    # cover
    for y in range(3, 27):
        for x in range(4, 25):
            t = (x - 4) / 20
            c = LEATHER[3] if t < 0.15 else LEATHER[2] if t < 0.8 else LEATHER[1]
            if (x * 7 + y * 13) % 11 == 0:
                c = lerp(c, LEATHER[0], 0.4)
            p[x, y] = c + (255,)
    # spine highlight and bands
    for y in range(3, 27):
        p[4, y] = LEATHER[4] + (255,)
        p[5, y] = LEATHER[3] + (255,)
    for y in (7, 22):
        for x in range(4, 8):
            p[x, y] = BRASS[1] + (255,)
    # tooled frame on the cover
    for x in range(9, 22):
        p[x, 6] = BRASS[1] + (255,)
        p[x, 23] = BRASS[0] + (255,)
    for y in range(6, 24):
        p[9, y] = BRASS[1] + (255,)
        p[21, y] = BRASS[0] + (255,)
    # hearth emblem: a flame over a small hearth arch
    flame = [(15, 9), (14, 10), (15, 10), (16, 10), (14, 11), (15, 11), (16, 11), (13, 12), (14, 12), (15, 12),
             (16, 12), (17, 12), (13, 13), (14, 13), (15, 13), (16, 13), (17, 13), (14, 14), (15, 14), (16, 14)]
    for (x, y) in flame:
        p[x, y] = (238, 150, 52, 255)
    for (x, y) in ((15, 11), (15, 12), (15, 13), (14, 13), (16, 13)):
        p[x, y] = (252, 214, 110, 255)
    for x in range(12, 19):
        p[x, 16] = BRASS[2] + (255,)
    for y in (17, 18, 19):
        p[12, y] = BRASS[2] + (255,)
        p[18, y] = BRASS[2] + (255,)
    for x in range(12, 19):
        p[x, 20] = BRASS[1] + (255,)
    # clasp across the page edge
    for x in range(21, 29):
        for y in (14, 15, 16):
            p[x, y] = (BRASS[3] if y == 14 else BRASS[2] if y == 15 else BRASS[1]) + (255,)
    p[27, 15] = BRASS[0] + (255,)
    # outline
    src = im.copy().load()
    for y in range(32):
        for x in range(32):
            if src[x, y][3] == 0 and any(0 <= x + dx < 32 and 0 <= y + dy < 32 and src[x + dx, y + dy][3] > 0
                                         for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                p[x, y] = OUT + (255,)
    for path in (os.path.join(TEX, "item", "founders_chronicle.png"),
                 os.path.join(HERE, "tex32", "item", "founders_chronicle.png")):
        if os.path.isdir(os.path.dirname(path)):
            im.save(path)
    return im


if __name__ == "__main__":
    print(gui())
    icon()
