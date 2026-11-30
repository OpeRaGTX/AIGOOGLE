"""Wave G2 art (orchestrator): Ashborn fort materials and decor (charred log/planks, brazier, war banner), the hearth
banner of a captured outpost and the fort map icon. Original pixel art. Run: python tools/gen_g2_tex.py"""
import os
import random
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(2202)


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def n(c, k=5):
    return tuple(max(0, min(255, v + rnd.randint(-k, k))) for v in c[:3]) + (255,)


CHAR = [(64, 56, 54), (46, 40, 39), (32, 28, 28), (22, 19, 20), (14, 12, 13)]   # light -> dark soot
EMBER = [(255, 214, 110), (255, 150, 40), (214, 78, 24), (130, 36, 18)]


def charred_log_side():
    im = Image.new("RGBA", (16, 16))
    for x in range(16):
        groove = x in (2, 6, 7, 11, 14)
        for y in range(16):
            i = 3 if groove else (1 if (x + y // 3) % 5 == 0 else 2)
            if (y + x * 5) % 9 == 0:
                i = 0                                   # cracked, greyed char scales
            im.putpixel((x, y), n(CHAR[i], 3))
    # ember cracks glowing in two of the grooves
    for x, ys in ((6, range(4, 8)), (11, range(10, 12))):     # two thin smouldering cracks, dim at the ends
        for k, y in enumerate(ys):
            im.putpixel((x, y), EMBER[3] + (255,) if k in (0, len(ys) - 1) else EMBER[2] + (255,))
    im.putpixel((6, 5), EMBER[1] + (255,))
    return im


def charred_log_top():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r = max(abs(x - 7.5), abs(y - 7.5))
            if r > 6.6:
                c = CHAR[3]                              # bark ring
            else:
                ring = int(r) % 2
                c = (78, 58, 44) if ring else (58, 42, 32)   # charcoal heart with a little wood left
                if r < 0.8:
                    c = EMBER[3]                         # a faint glow in the very heart
            im.putpixel((x, y), n(c, 3))
    return im


def charred_planks():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            row = y // 4
            seam = y % 4 == 3
            off = (row * 5) % 16
            joint = (x + off) % 16 == 0
            i = 3 if seam or joint else (1 if (x * 3 + y) % 7 == 0 else 2)
            im.putpixel((x, y), n(CHAR[i], 4))
    for x, y in ((3, 1), (12, 5), (7, 9), (14, 13), (1, 13)):
        im.putpixel((x, y), (96, 90, 86, 255))          # grey ash flecks
    return im


def brazier_iron():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = 58 + (12 if y % 4 == 0 else 0) - (10 if x % 5 == 4 else 0)
            im.putpixel((x, y), n((v, v - 4, v - 2), 4))
    for x in range(0, 16, 4):
        im.putpixel((x, 2), (120, 112, 108, 255))       # rivets
        im.putpixel((x, 10), (120, 112, 108, 255))
    return im


def brazier_coals():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            k = (x * 7 + y * 13) % 11
            c = EMBER[0] if k == 0 else EMBER[1] if k < 3 else EMBER[2] if k < 6 else (40, 22, 18)
            im.putpixel((x, y), n(c, 6))
    return im


def brazier_flame():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = EMBER[0] if y < 5 else EMBER[1] if y < 11 else EMBER[2]
            if (x + y) % 5 == 0:
                c = (255, 240, 180)
            im.putpixel((x, y), c + (255,))
    return im


def _banner(base, dark, border, emblem_rows, pal):
    """Banner cloth in the chieftain_banner layout: face uv x 2..14, y 0..13; edge column 0."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = base if (x + y) % 2 else dark
            if y == 0 or x in (2, 13) or y == 12:
                c = border
            im.putpixel((x, y), n(c, 3))
    for j, row in enumerate(emblem_rows):
        for i, ch in enumerate(row):
            if ch != ".":
                im.putpixel((3 + i, 2 + j), pal[ch] + (255,))
    return im


def ash_war_banner():
    """Soot-black cloth, a smouldering red hem and the Ashborn sigil: a clawed flame over three ash streaks."""
    return _banner((34, 30, 32), (26, 22, 24), (120, 30, 22), [
        "....FF....",
        "...FYF....",
        "..FYYF.F..",
        ".FYOYFFF..",
        ".FOOOYF...",
        "FOROROF...",
        ".FRRRF....",
        "..F.F.....",
        ".G..G..G..",
        "G..G..G...",
    ], {"F": EMBER[2], "Y": EMBER[0], "O": EMBER[1], "R": EMBER[3], "G": (110, 104, 100)})


def hearth_banner():
    """Hearthholm blue with a gold border and the hearth emblem: a gold house with a flame in its door."""
    return _banner((46, 72, 140), (38, 60, 120), (214, 172, 72), [
        "....YY....",
        "...YYYY...",
        "..YYYYYY..",
        ".YYYYYYYY.",
        "..Y....Y..",
        "..Y.OO.Y..",
        "..Y.FO.Y..",
        "..Y.FF.Y..",
        "..YYYYYY..",
        "..........",
    ], {"Y": (232, 194, 88), "O": EMBER[0], "F": EMBER[1]})


def fort_map():
    """A singed parchment map: a red trail to a black palisade mark, burnt corner."""
    im = Image.new("RGBA", (16, 16))
    P = [(232, 214, 168), (214, 192, 142), (186, 160, 112), (120, 92, 62)]
    for y in range(1, 15):
        for x in range(1, 15):
            c = P[0] if (x * 3 + y * 5) % 9 else P[1]
            if x in (1, 14) or y in (1, 14):
                c = P[2]
            im.putpixel((x, y), n(c, 3))
    for x, y in ((12, 1), (13, 1), (13, 2), (14, 2), (14, 3), (14, 1)):
        im.putpixel((x, y), (0, 0, 0, 0))               # burnt-off corner
    for x, y in ((11, 1), (12, 2), (13, 3), (14, 4)):
        im.putpixel((x, y), (60, 40, 28, 255))
    trail = [(3, 12), (4, 11), (5, 11), (6, 10), (6, 9), (7, 8), (8, 8), (9, 7)]
    for i, (x, y) in enumerate(trail):
        if i % 2 == 0:
            im.putpixel((x, y), (176, 44, 36, 255))
    for x, y in ((9, 4), (10, 4), (11, 4), (9, 5), (11, 5), (9, 6), (10, 6), (11, 6)):
        im.putpixel((x, y), (36, 30, 30, 255))          # the palisade square
    im.putpixel((10, 5), EMBER[1] + (255,))
    im.putpixel((3, 3), (90, 110, 70, 255))
    im.putpixel((4, 3), (90, 110, 70, 255))
    im.putpixel((3, 4), (90, 110, 70, 255))
    for y in range(16):
        for x in range(16):
            if im.getpixel((x, y))[3] == 0 and any(0 <= x + a < 16 and 0 <= y + b < 16 and im.getpixel((x + a, y + b))[3] > 0
                                                   and im.getpixel((x + a, y + b))[:3] != (60, 40, 28)
                                                   for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                im.putpixel((x, y), (82, 60, 40, 255))
    return im


def run():
    for name, fn in (("charred_log", charred_log_side), ("charred_log_top", charred_log_top), ("charred_planks", charred_planks),
                     ("ash_brazier_iron", brazier_iron), ("ash_brazier_coals", brazier_coals), ("ash_brazier_flame", brazier_flame),
                     ("ash_war_banner", ash_war_banner), ("hearth_banner", hearth_banner)):
        save(fn(), f"block/{name}.png")
    save(fort_map(), "item/fort_map.png")


if __name__ == "__main__":
    run()
