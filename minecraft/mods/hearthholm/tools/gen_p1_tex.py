"""Wave P1 art (orchestrator): item sprites of the craftsmen's spare-time work - trade goods of five workshops and the cook's
lunch basket. Original pixel art, 16x16, dark outline like the other Hearthholm items. Run: python tools/gen_p1_tex.py"""
import math
import os
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures", "item")


def grid(rows, pal):
    im = Image.new("RGBA", (16, 16))
    assert len(rows) == 16, len(rows)
    for y, r in enumerate(rows):
        assert len(r) == 16, (y, r, len(r))
        for x, ch in enumerate(r):
            if ch != ".":
                im.putpixel((x, y), pal[ch] + (255,))
    return im


# ---- carpenter: a carved wooden casket with iron corners and a brass lock --------------------------------------------
def carpentry_goods():
    return grid([
        "................",
        "................",
        "................",
        "..oooooooooooo..",
        ".oLLLLLLLLLLLLo.",
        ".oLHLLLLLLLLHLo.",
        ".oMMMMMMMMMMMMo.",
        ".oIWWWWggWWWWIo.",
        ".oWcWcWgGWcWcWo.",
        ".oWWcWWggWWcWWo.",
        ".oWcWcWWWWcWcWo.",
        ".oWWWWWWWWWWWWo.",
        ".oIDDDDDDDDDDIo.",
        ".oooooooooooooo.",
        "................",
        "................"],
        {"o": (46, 28, 18), "L": (180, 128, 74), "H": (220, 172, 110), "M": (104, 66, 36), "W": (152, 100, 56),
         "c": (198, 150, 94), "D": (100, 62, 34), "I": (156, 158, 166), "g": (232, 186, 72), "G": (122, 82, 30)})


# ---- mason: a carved stone urn ------------------------------------------------------------------------------------
def masonry_goods():
    return grid([
        "................",
        "....oooooooo....",
        "...oHHSSSSSSo...",
        "...oddddddddo...",
        "....oSSSSSSo....",
        "...oSHSSSSSSo...",
        "..oSHSSSSSSSSo..",
        "..oSHSpSpSpSSo..",
        "..oSSpSpSpSpSo..",
        "..oSHSSSSSSSSo..",
        "..oSSSSSSSSSdo..",
        "...oSSSSSSSdo...",
        "....oddddddo....",
        "...oHSSSSSSSo...",
        "...oddddddddo...",
        "....oooooooo...."],
        {"o": (52, 50, 48), "S": (178, 174, 166), "H": (218, 214, 206), "d": (118, 114, 108), "p": (92, 88, 84)})


# ---- smith: a forged horseshoe -----------------------------------------------------------------------------------
def smithy_goods():
    return grid([
        "................",
        "..ooo......ooo..",
        ".oHSo......oSDo.",
        ".oHno......onDo.",
        ".oHSo......oSDo.",
        ".oHSo......oSDo.",
        ".oHno......onDo.",
        ".oHSo......oSDo.",
        ".oHSSo....oSSDo.",
        "..oHSSooooSSDo..",
        "..oHSSSSSSSSDo..",
        "...oHSnSSnSDo...",
        "....ooSSSSDoo...",
        "......oooooo....",
        "................",
        "................"],
        {"o": (34, 34, 40), "S": (150, 156, 166), "H": (204, 210, 218), "D": (86, 90, 100), "n": (40, 40, 46),
         "k": (126, 130, 138), "t": (90, 94, 102)})


# ---- weaver: three balls of dyed yarn ---------------------------------------------------------------------------------
def ball(im, cx, cy, r, col, seed):
    lite = tuple(min(255, int(v * 1.28) + 18) for v in col)
    dark = tuple(int(v * 0.62) for v in col)
    line = tuple(int(v * 0.78) for v in col)
    out = tuple(int(v * 0.32) for v in col)
    for y in range(16):
        for x in range(16):
            dx, dy = x + 0.5 - cx, y + 0.5 - cy
            d = math.hypot(dx, dy)
            if d > r:
                continue
            c = col
            if (x * 2 + y * (1 + seed % 2) + seed) % 3 == 0:
                c = line                                  # wound strands
            if dx + dy < -r * 0.75:
                c = lite
            elif dx + dy > r * 0.7:
                c = dark
            if d > r - 1:
                c = out
            im.putpixel((x, y), c + (255,))


def weaving_goods():
    im = Image.new("RGBA", (16, 16))
    ball(im, 8.0, 4.8, 4.3, (232, 190, 62), 1)            # mustard on top, behind
    ball(im, 4.8, 10.6, 4.4, (192, 52, 52), 2)            # madder red
    ball(im, 11.2, 10.8, 4.4, (62, 102, 186), 3)          # woad blue
    for x, y in ((12, 15), (13, 15), (14, 14), (15, 14)):  # a loose strand
        im.putpixel((x, y), (40, 62, 120, 255))
    return im


# ---- tailor: a stack of folded garments tied with a ribbon -------------------------------------------------------------
def layer(im, y0, h, col, x0=2, x1=13):
    lite = tuple(min(255, int(v * 1.22) + 14) for v in col)
    dark = tuple(int(v * 0.66) for v in col)
    out = tuple(int(v * 0.34) for v in col)
    for y in range(y0, y0 + h):
        for x in range(x0, x1 + 1):
            edge = x in (x0, x1) or y in (y0, y0 + h - 1)
            corner = x in (x0, x1) and y in (y0, y0 + h - 1)
            if corner:
                continue
            c = out if edge else (lite if y == y0 + 1 else dark if y == y0 + h - 2 else col)
            im.putpixel((x, y), c + (255,))


def tailoring_goods():
    im = Image.new("RGBA", (16, 16))
    layer(im, 11, 4, (128, 86, 52), 1, 14)                # brown wool trousers
    layer(im, 8, 4, (226, 214, 184), 2, 13)               # linen shirt
    layer(im, 5, 4, (70, 128, 82), 3, 12)                 # green tunic
    rib, rib_d = (196, 40, 48), (120, 20, 28)
    for y in range(5, 15):
        im.putpixel((7, y), rib + (255,))
        im.putpixel((8, y), rib_d + (255,))
    for x, y, c in ((5, 3, rib_d), (6, 3, rib), (6, 4, rib), (9, 3, rib), (10, 3, rib_d), (9, 4, rib),   # the bow
                    (7, 4, rib), (8, 4, rib_d), (4, 4, rib_d), (11, 4, rib_d), (5, 2, (60, 10, 14)), (10, 2, (60, 10, 14))):
        im.putpixel((x, y), c + (255,))
    return im


# ---- cook: a wicker lunch basket with bread and a checked cloth -------------------------------------------------------
def lunch_basket():
    im = Image.new("RGBA", (16, 16))
    wick, wick_l, wick_d, out = (196, 146, 78), (226, 182, 108), (138, 96, 46), (66, 42, 20)
    # handle
    for t in range(0, 181, 6):
        a = math.radians(t)
        x, y = 7.5 + 5.2 * math.cos(a), 7.2 - 5.4 * math.sin(a)
        im.putpixel((int(round(x)), int(round(y))), out + (255,))
        xi, yi = 7.5 + 4.3 * math.cos(a), 7.4 - 4.5 * math.sin(a)
        im.putpixel((int(round(xi)), int(round(yi))), wick_l + (255,))
    # bread loaf peeking out (left) and a bottle neck (right)
    for x, y, c in ((4, 5, (120, 70, 30)), (5, 5, (120, 70, 30)), (6, 5, (120, 70, 30)), (3, 6, (120, 70, 30)),
                    (4, 6, (214, 150, 74)), (5, 6, (232, 176, 96)), (6, 6, (214, 150, 74)), (7, 6, (120, 70, 30)),
                    (10, 4, (40, 70, 44)), (11, 4, (40, 70, 44)), (10, 5, (70, 120, 76)), (11, 5, (52, 96, 58)),
                    (10, 6, (70, 120, 76)), (11, 6, (52, 96, 58)), (10, 3, (150, 110, 70)), (11, 3, (150, 110, 70))):
        im.putpixel((x, y), c + (255,))
    # checked cloth over the rim
    for x in range(2, 14):
        for y in (7, 8):
            red = ((x // 2) + y) % 2 == 0
            im.putpixel((x, y), ((200, 46, 50) if red else (240, 232, 218)) + (255,))
    for y in (9, 10):                                     # the cloth's hanging corner
        im.putpixel((3, y), ((200, 46, 50) if y == 9 else (240, 232, 218)) + (255,))
    # basket body (trapezoid, woven)
    for y in range(9, 15):
        inset = (y - 9) // 3
        for x in range(1 + inset, 15 - inset):
            edge = x in (1 + inset, 14 - inset) or y == 14
            if edge:
                c = out
            else:
                c = wick_l if (x + (y // 2) * 2) % 4 == 0 else wick_d if (x + y) % 4 == 2 else wick
            im.putpixel((x, y), c + (255,))
    for x in range(1, 15):
        im.putpixel((x, 9), (wick_d if x % 2 else wick_l) + (255,))     # rim braid
    im.putpixel((1, 9), out + (255,))
    im.putpixel((14, 9), out + (255,))
    for y in (9, 10):
        im.putpixel((3, y), ((200, 46, 50) if y == 9 else (240, 232, 218)) + (255,))
    return im


ITEMS = (("carpentry_goods", carpentry_goods), ("masonry_goods", masonry_goods), ("smithy_goods", smithy_goods),
         ("weaving_goods", weaving_goods), ("tailoring_goods", tailoring_goods), ("lunch_basket", lunch_basket))


def run():
    os.makedirs(OUT, exist_ok=True)
    for name, fn in ITEMS:
        fn().save(os.path.join(OUT, name + ".png"))
    print("P1 item textures written")


if __name__ == "__main__":
    run()
