"""Wave G4 art (orchestrator): textures of the four great-building hearts (cathedral altar, lighthouse fire, great anvil,
founder's plinth). Original pixel art, 16x16. Run: python tools/gen_g4_tex.py"""
import os
import random
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(4404)


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def n(c, k=5):
    return tuple(max(0, min(255, v + rnd.randint(-k, k))) for v in c[:3]) + (255,)


def new():
    return Image.new("RGBA", (16, 16))


MARBLE = [(244, 240, 232), (226, 222, 214), (204, 200, 194), (168, 164, 160)]
GOLD = [(255, 236, 140), (240, 196, 72), (196, 142, 40), (128, 84, 26)]
CLOTH = [(178, 38, 44), (142, 26, 34), (104, 18, 26)]
BRASS = [(236, 204, 120), (200, 158, 70), (150, 108, 44), (92, 62, 28)]
FLAME = [(255, 252, 214), (255, 226, 120), (255, 170, 50), (232, 104, 28)]
STEEL = [(152, 160, 170), (118, 124, 134), (86, 92, 102), (58, 62, 70), (38, 40, 46)]
RUNE = [(255, 210, 120), (255, 150, 50), (200, 80, 30)]
STONE = [(196, 192, 182), (170, 166, 158), (140, 137, 131), (108, 106, 102)]
BRONZE = [(214, 160, 96), (176, 122, 66), (128, 84, 48), (82, 54, 34)]


def marble():
    im = new()
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), n(MARBLE[0 if (x * 3 + y) % 7 else 1], 3))
    for x, y in ((1, 3), (2, 4), (3, 4), (4, 5), (5, 5), (6, 6), (9, 10), (10, 10), (11, 11), (12, 12), (13, 12), (8, 1), (9, 2)):
        im.putpixel((x, y), n(MARBLE[3], 4))                    # grey veins
    for x, y in ((7, 6), (8, 7), (12, 3), (3, 12)):
        im.putpixel((x, y), n(GOLD[2], 4))                      # gold flecks
    return im


def gold_trim():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 1 if 3 <= y <= 12 else (0 if y in (2, 13) else 2)
            if y in (0, 15):
                i = 3
            if 5 <= y <= 10 and (x + y) % 4 == 0:
                i = 2                                           # chased lozenges
            im.putpixel((x, y), n(GOLD[i], 4))
    return im


def altar_cloth():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 0 if (x + y) % 5 else 1
            if x in (0, 15) or y == 15:
                i = 2
            im.putpixel((x, y), n(CLOTH[i], 4))
    for x in range(16):
        im.putpixel((x, 0), n(GOLD[1], 4))
        im.putpixel((x, 1), n(GOLD[2], 4))
        im.putpixel((x, 13), n(GOLD[2], 3))
        if x % 2 == 0:
            im.putpixel((x, 14), n(GOLD[1], 4))                 # fringe
    # emblem: the hearth flame inside a sun ring
    ring = [(6, 4), (7, 3), (8, 3), (9, 4), (10, 5), (10, 6), (10, 7), (9, 8), (8, 9), (7, 9), (6, 8), (5, 7), (5, 6), (5, 5)]
    for p in ring:
        im.putpixel(p, n(GOLD[1], 3))
    for p in ((7, 5), (8, 5), (7, 6), (8, 6), (8, 4), (7, 7)):
        im.putpixel(p, n(GOLD[0], 3))
    for p in ((7, 11), (8, 11), (7, 10), (8, 10)):
        im.putpixel(p, n(GOLD[2], 3))
    return im


def candle_wax():
    im = new()
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), n((238, 228, 196) if x % 4 else (218, 206, 170), 3))
    for y in range(3):
        im.putpixel((5, y), (255, 214, 110, 255))
        im.putpixel((10, y), (255, 214, 110, 255))
    return im


def brass():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 1
            if x in (0, 15) or y in (0, 15):
                i = 3
            elif x in (1, 14) or y in (1, 14):
                i = 2
            elif (x - y) % 6 == 0:
                i = 0
            im.putpixel((x, y), n(BRASS[i], 4))
    for p in ((3, 3), (12, 3), (3, 12), (12, 12)):
        im.putpixel(p, n(BRASS[0], 2))                          # rivets
    return im


def lens():
    im = new()
    for y in range(16):
        for x in range(16):
            d = abs(x - 7.5) + abs(y - 7.5)
            c = FLAME[0] if d < 4 else FLAME[1] if d < 8 else (250, 236, 176)
            im.putpixel((x, y), n(c, 3))
    for x in range(16):
        for y in (0, 5, 10, 15):
            im.putpixel((x, y), n(BRASS[2], 3))                 # lens rings
    for y in range(16):
        im.putpixel((0, y), n(BRASS[2], 3))
        im.putpixel((15, y), n(BRASS[2], 3))
    return im


def flame():
    im = new()
    for y in range(16):
        for x in range(16):
            w = 7 - abs(y - 10) // 2 - (0 if y > 6 else (6 - y) // 2)
            dx = abs(x - 7.5)
            if dx <= w:
                i = 0 if dx < w * 0.35 else 1 if dx < w * 0.7 else 2
                if y > 13:
                    i = min(3, i + 1)
                im.putpixel((x, y), n(FLAME[i], 4))
            else:
                im.putpixel((x, y), n(FLAME[3], 6))
    return im


def steel():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 2 if (x * 7 + y * 3) % 11 else 3
            if y == 0:
                i = 1
            im.putpixel((x, y), n(STEEL[i], 3))
    for x in range(16):
        im.putpixel((x, 15), n(STEEL[4], 2))
    return im


def steel_top():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 1 if 2 <= x <= 13 else 2
            if (x + y * 2) % 13 == 0:
                i = 0                                           # hammer-polished glints
            im.putpixel((x, y), n(STEEL[i], 4))
    for x in range(16):
        im.putpixel((x, 0), n(STEEL[3], 2))
        im.putpixel((x, 15), n(STEEL[3], 2))
    return im


def rune_steel():
    im = steel()
    # the forge rune: a glowing hammer-and-flame inlay
    for p in ((7, 3), (8, 3), (6, 4), (9, 4), (7, 5), (8, 5), (7, 6), (8, 6), (7, 7), (8, 7), (5, 8), (6, 8), (9, 8), (10, 8),
              (7, 9), (8, 9), (7, 10), (8, 10), (7, 11), (8, 11), (6, 12), (9, 12)):
        im.putpixel(p, n(RUNE[1], 4))
    for p in ((7, 4), (8, 4), (7, 8), (8, 8)):
        im.putpixel(p, n(RUNE[0], 3))
    for p in ((6, 3), (9, 3), (6, 11), (9, 11)):
        im.putpixel(p, n(RUNE[2], 3))
    return im


def plinth():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 1 if (x // 4 + y // 4) % 2 else 0
            if y in (0, 15):
                i = 3
            elif y in (1, 14):
                i = 2
            im.putpixel((x, y), n(STONE[i], 4))
    return im


def plaque():
    im = plinth()
    for y in range(4, 12):
        for x in range(2, 14):
            edge = x in (2, 13) or y in (4, 11)
            im.putpixel((x, y), n(BRONZE[3] if edge else BRONZE[1], 4))
    for y in (6, 8, 10):
        for x in range(4, 12):
            if (x + y) % 3:
                im.putpixel((x, y), n(BRONZE[0] if y == 6 else BRONZE[2], 3))   # engraved lines, the name brighter
    return im


def bronze():
    im = new()
    for y in range(16):
        for x in range(16):
            i = 1 if (x + y * 3) % 7 else 0
            if (x * 5 + y) % 13 == 0:
                i = 2
            im.putpixel((x, y), n(BRONZE[i], 5))
    for p in ((3, 9), (10, 4), (12, 12)):
        im.putpixel(p, n((92, 150, 120), 6))                    # a little verdigris
    return im


def run():
    for name, fn in (("great_marble", marble), ("great_gold", gold_trim), ("great_altar_cloth", altar_cloth), ("great_candle", candle_wax),
                     ("great_brass", brass), ("great_lens", lens), ("great_flame", flame), ("great_steel", steel),
                     ("great_steel_top", steel_top), ("great_rune", rune_steel), ("great_plinth", plinth), ("great_plaque", plaque),
                     ("great_bronze", bronze)):
        save(fn(), f"block/{name}.png")
    print("G4 textures written")


if __name__ == "__main__":
    run()
