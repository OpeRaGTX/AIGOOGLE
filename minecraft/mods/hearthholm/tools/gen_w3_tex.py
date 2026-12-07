"""W3 art (Claude): item sprites for the ballista's special bolts (incendiary, explosive, chain) and the ballista mount
block (a heavy wooden turntable with an iron rim). Original pixel art. Run: python tools/gen_w3_tex.py"""
import os
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
WOOD = [(58, 38, 22), (84, 56, 32), (112, 78, 46), (140, 102, 62), (166, 126, 80)]
IRON = [(34, 36, 42), (58, 60, 68), (90, 92, 100), (128, 130, 138), (172, 174, 180), (214, 216, 220)]
FEATHER = [(150, 150, 146), (200, 200, 194), (236, 236, 230)]
RED = [(110, 26, 20), (160, 40, 28), (204, 66, 40)]
FIRE = [(150, 40, 14), (214, 84, 20), (244, 150, 40), (252, 214, 96), (255, 246, 196)]
CLOTH = [(62, 46, 30), (88, 66, 42), (112, 86, 56)]
POWDER = [(26, 26, 28), (44, 44, 48), (66, 64, 66)]


def put(im, x, y, c):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (255,))


def shaft(im, x0, y0, n):
    """A diagonal shaft rising to the upper right: dark lower edge, light upper edge."""
    for i in range(n):
        x, y = x0 + i, y0 - i
        put(im, x, y, WOOD[3])
        put(im, x + 1, y, WOOD[1])
        put(im, x, y - 1, WOOD[4]) if i % 3 == 0 else None


def fletching(im, x, y, col=FEATHER):
    # two vanes either side of the shaft's tail
    for k, (dx, dy) in enumerate(((0, -2), (-1, -1), (1, 0), (2, 1), (-1, -2), (2, 2))):
        put(im, x + dx, y + dy, col[min(2, k // 2)])
    put(im, x - 1, y + 1, col[0]); put(im, x, y + 2, col[1])
    put(im, x - 2, y + 2, RED[1]); put(im, x - 1, y + 3, RED[0])


def base(name):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    shaft(im, 3, 12, 8)
    fletching(im, 3, 12)
    return im


def head(im, x, y, metal=IRON):
    # a heavy broad bolt head pointing up-right
    for (dx, dy, c) in ((0, 0, 3), (1, -1, 4), (2, -2, 5), (1, 0, 2), (0, -1, 2), (2, -1, 3), (1, -2, 3), (3, -3, 5),
                        (-1, 0, 1), (0, 1, 1), (2, 0, 1), (0, -2, 1)):
        put(im, x + dx, y + dy, metal[c])


def incendiary():
    im = base("incendiary")
    # a pitch-soaked rag bundle tied behind the head, burning
    for (x, y, c) in ((9, 6, 1), (10, 6, 2), (9, 5, 2), (10, 5, 1), (11, 6, 0), (9, 7, 0), (8, 6, 0)):
        put(im, x, y, CLOTH[c])
    put(im, 10, 7, IRON[2]); put(im, 8, 5, IRON[2])     # the binding wire
    head(im, 11, 4)
    for (x, y, c) in ((8, 4, 2), (9, 3, 3), (10, 3, 2), (8, 3, 1), (9, 2, 4), (11, 2, 1), (7, 5, 1), (10, 2, 3), (8, 2, 0),
                      (12, 5, 1), (7, 4, 0)):
        put(im, x, y, FIRE[c])
    im.save(os.path.join(ROOT, "item", "incendiary_bolt.png"))


def explosive():
    im = base("explosive")
    # a small black-powder keg lashed to the shaft, with a red fuse
    for y in range(4, 9):
        for x in range(7, 11):
            edge = x in (7, 10)
            put(im, x, y, POWDER[0] if edge else POWDER[1 + (x + y) % 2])
    for x in range(7, 11):
        put(im, x, 5, IRON[3]); put(im, x, 7, IRON[3])
    put(im, 8, 6, POWDER[2])
    put(im, 6, 4, RED[2]); put(im, 5, 3, RED[1]); put(im, 5, 2, FIRE[3])   # the fuse and its spark
    head(im, 11, 4)
    im.save(os.path.join(ROOT, "item", "explosive_bolt.png"))


def chain():
    im = base("chain")
    # steel bands along the shaft and a long triple-barbed piercing head
    for (x, y) in ((6, 9), (8, 7)):
        put(im, x, y, IRON[4]); put(im, x + 1, y, IRON[2])
    for i in range(4):
        put(im, 10 + i, 5 - i, IRON[4 if i % 2 else 3])
        put(im, 11 + i, 5 - i, IRON[2])
    for (x, y, c) in ((14, 1, 5), (13, 1, 4), (14, 2, 4), (10, 3, 3), (9, 4, 2), (12, 6, 3), (13, 6, 2), (11, 2, 1), (12, 3, 1)):
        put(im, x, y, IRON[c])
    # a loose chain link hanging below
    for (x, y) in ((4, 14), (5, 15), (6, 14), (5, 13)):
        put(im, x, y, IRON[3])
    im.save(os.path.join(ROOT, "item", "chain_bolt.png"))


def mount():
    # top: a round turntable of dark planks, iron rim, iron pivot plate in the middle
    top = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            plank = WOOD[1 + ((x // 4) % 2)] if (y % 8) else WOOD[0]
            top.putpixel((x, y), plank + (255,))
    for y in range(16):
        for x in range(16):
            d = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            if 6.2 < d <= 7.4:
                put(top, x, y, IRON[3] if (x + y) % 5 else IRON[4])
            elif d <= 6.2:
                put(top, x, y, WOOD[2] if (x + y) % 7 else WOOD[3])
            if 6.2 < d <= 7.4 and (x in (1, 14) or y in (1, 14)):
                put(top, x, y, IRON[5])
    for y in range(6, 10):
        for x in range(6, 10):
            put(top, x, y, IRON[2] if x in (6, 9) or y in (6, 9) else IRON[3])
    put(top, 7, 7, IRON[5]); put(top, 8, 8, IRON[1])
    for (x, y) in ((7, 2), (2, 7), (12, 8), (8, 12)):   # the rails the ballista turns on
        put(top, x, y, IRON[1])
    top.save(os.path.join(ROOT, "block", "ballista_mount_top.png"))
    # side: thick vertical planks with two iron bands and rivets
    side = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = WOOD[1 + (x // 4) % 2] if x % 4 else WOOD[0]
            if (x * 7 + y * 3) % 11 == 0 and x % 4:
                c = WOOD[3]
            side.putpixel((x, y), c + (255,))
    for y in (2, 3, 12, 13):
        for x in range(16):
            put(side, x, y, IRON[2] if y in (3, 13) else IRON[3])
    for x in (1, 6, 10, 14):
        put(side, x, 2, IRON[5]); put(side, x, 12, IRON[5])
    for x in range(16):
        put(side, x, 0, WOOD[3]); put(side, x, 15, WOOD[0])
    side.save(os.path.join(ROOT, "block", "ballista_mount_side.png"))
    bottom = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            bottom.putpixel((x, y), (WOOD[1 + (y // 4) % 2] if y % 4 else WOOD[0]) + (255,))
    bottom.save(os.path.join(ROOT, "block", "ballista_mount_bottom.png"))


if __name__ == "__main__":
    incendiary(); explosive(); chain(); mount()
    print("ok")
