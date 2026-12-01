"""Wave B2 art: the theatre. Four stage costumes worn over the actor's skin (outer layers, like a profession outfit): the king,
the knight, the jester and the Ash Lord; the costume trunk (block) and the velvet stage curtain (block). Original pixel art.
Run: python tools/gen_b2_tex.py"""
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_g3_tex import outer, fill   # noqa: E402

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(5202)


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def n(c, k=4):
    return tuple(max(0, min(255, v + rnd.randint(-k, k))) for v in c[:3]) + (255,)


GOLD, GOLD_D, GOLD_L = (232, 186, 64), (176, 128, 34), (255, 230, 140)
ERMINE, ERMINE_D, SPOT = (244, 242, 236), (214, 210, 204), (30, 28, 30)


def faces(O, part, fn, skip=("bottom",)):
    for f, r in O[part].items():
        if f in skip:
            continue
        fill(im_ref[0], r, lambda x, y, w, h, f=f: fn(f, x, y, w, h))


im_ref = [None]


# ------------------------------------------------------------------------------------------------------------ king
ROBE, ROBE_D, ROBE_L = (150, 26, 40), (108, 16, 30), (184, 44, 56)


def king(slim):
    """A crimson robe to the knees with an ermine hem and cuffs, a gold chain of office, a gold crown with three points."""
    im = im_ref[0] = Image.new("RGBA", (64, 64))
    O = outer(slim)

    def body(f, x, y, w, h):
        if f == "top":
            return n(ERMINE, 3) if x in (0, w - 1) or y in (0, h - 1) else n(ROBE, 3)
        if y <= 1 and f in ("front", "back"):
            return n(ERMINE if (x + y) % 3 else SPOT, 2)                 # ermine collar
        if f == "front":
            if (y == 2 and x in (1, 6)) or (y == 3 and x in (2, 5)) or (y == 4 and x in (3, 4)):
                return GOLD if (x + y) % 2 else GOLD_L                     # the chain hanging in a V
            if y == 5 and x in (3, 4):
                return GOLD_D if x == 3 else GOLD                          # its medallion
            if x in (3, 4) and y >= 6:
                return n(ERMINE_D, 2) if y % 3 else SPOT                   # the ermine band down the opening
        if y == h - 1:
            return n(ERMINE, 2)
        return n(ROBE_L if (f == "front" and x in (2, 5)) else ROBE if y < 9 else ROBE_D, 3)
    faces(O, "body", body)
    for arm in ("rarm", "larm"):
        def sleeve(f, x, y, w, h):
            if f == "top":
                return n(ROBE, 3)
            if y >= 9:
                return SPOT if (y == 10 and x == 1) else n(ERMINE if y != 11 else ERMINE_D, 2)   # ermine cuffs
            return n(ROBE_D if y in (4, 8) else ROBE, 3)
        faces(O, arm, sleeve)
    for leg in ("rleg", "lleg"):
        def legs(f, x, y, w, h):
            if f == "top":
                return None
            if y <= 5:
                return n(ROBE_D if f in ("left", "right") else ROBE, 3)      # the robe falls to the knees
            if y == 6:
                return n(ERMINE, 2) if (x + leg.count("r")) % 3 else SPOT
            if y >= 9:
                return n((70, 40, 24), 3)                                  # boots
            return None
        faces(O, leg, legs, skip=("bottom", "top"))

    def crown(f, x, y, w, h):
        if f == "top":
            return GOLD_D if 1 <= x <= 6 and 1 <= y <= 6 else None
        if f == "bottom":
            return None
        if y == 2:
            if f == "front" and x in (3, 4):
                return (180, 30, 44)                                       # a ruby in the band
            return GOLD if x % 2 else GOLD_L
        if y == 1:
            return GOLD_D if x in (0, 1, 3, 4, 6, 7) else None
        if y == 0:
            return GOLD_L if x in (0, 3, 4, 7) else None                     # three points per face
        return None
    faces(O, "head", crown, skip=())
    return im


# ---------------------------------------------------------------------------------------------------------- knight
MAIL, MAIL_D, MAIL_L = (150, 154, 160), (104, 108, 116), (196, 200, 206)
TABARD, TABARD_D, CROSS = (234, 230, 220), (200, 196, 186), (170, 34, 40)
STEEL, STEEL_D = (176, 182, 190), (118, 124, 134)


def knight(slim):
    """Chainmail arms and legs, a white tabard with a red cross belted at the waist, a steel helm open at the face."""
    im = im_ref[0] = Image.new("RGBA", (64, 64))
    O = outer(slim)

    def mail(x, y):
        return n(MAIL_L if (x + y) % 2 == 0 and y % 2 == 0 else MAIL if (x + y) % 2 == 0 else MAIL_D, 2)

    def body(f, x, y, w, h):
        if f == "top":
            return mail(x, y)
        if f in ("left", "right"):
            return mail(x, y)
        if y == 8:
            return (110, 70, 34) if not (f == "front" and x in (3, 4)) else GOLD   # the belt and its buckle
        if f in ("front", "back"):
            if x in (3, 4) and y <= 10 or (y in (3, 4) and 1 <= x <= 6):
                return n(CROSS, 3)
            return n(TABARD if y < 9 else TABARD_D, 3)
        return mail(x, y)
    faces(O, "body", body)
    for arm in ("rarm", "larm"):
        def sleeve(f, x, y, w, h):
            if y <= 2 and f != "bottom":
                return n(STEEL if y < 2 else STEEL_D, 3)                       # pauldron
            if y >= 10:
                return n((92, 62, 36), 3)                                     # leather gauntlet
            return mail(x, y)
        faces(O, arm, sleeve)
    for leg in ("rleg", "lleg"):
        def legs(f, x, y, w, h):
            if f == "top":
                return None
            if y >= 9:
                return n(STEEL_D if y == 9 else STEEL, 3)                     # sabatons
            if f == "front" and y in (4, 5):
                return n(STEEL, 3)                                           # knee cop
            return mail(x, y)
        faces(O, leg, legs, skip=("bottom", "top"))

    def helm(f, x, y, w, h):
        if f == "bottom":
            return None
        if f == "top":
            return n(STEEL_D if x in (3, 4) else STEEL, 3)                    # a ridge along the crown
        if f == "front":
            if y <= 1:
                return n(STEEL, 3)
            if y == 2:
                return n(STEEL_D, 3)                                          # the brow of the helm
            if x in (0, 7):
                return n(STEEL, 3)                                            # cheek guards, the face stays open
            if x in (3, 4) and y <= 4:
                return n(STEEL_D, 3)                                          # nasal bar
            return None
        if f == "back":
            return n(STEEL if y < 6 else MAIL_D, 3)
        return n(STEEL if y < 6 else MAIL, 3) if not (y == 3 and x in (2, 3, 4)) else n(STEEL_D, 2)
    faces(O, "head", helm, skip=())
    return im


# ---------------------------------------------------------------------------------------------------------- jester
JR, JR_D, JY, JY_D = (196, 40, 46), (150, 28, 34), (236, 194, 52), (190, 148, 34)
JG, BELL = (52, 128, 72), (246, 214, 96)


def jester(slim):
    """Motley: red and yellow quarters swapped left/right and front/back, a diamond row on the chest, belled points on the
    collar, mismatched hose and a two-coloured hat with bells."""
    im = im_ref[0] = Image.new("RGBA", (64, 64))
    O = outer(slim)

    def body(f, x, y, w, h):
        left = x < w // 2
        top = y < 6
        red = (left == top) if f != "back" else (left != top)
        if f in ("front", "back") and y == 0:
            return BELL if x in (1, 6) else n(JG, 3)                      # the pointed collar with two bells
        if f in ("front", "back") and y == 1 and x in (0, 2, 5, 7):
            return n(JG, 3)
        if f == "front" and y == 4 and x in (1, 3, 5) or f == "front" and y in (3, 5) and x in (2, 4, 6):
            return n(JG, 2)                                               # a row of diamonds across the chest
        if f == "top":
            return n(JR if x < 4 else JY, 3)
        return n(JR if red else JY, 3) if y < 10 else n(JR_D if red else JY_D, 3)
    faces(O, "body", body)
    for arm, col, col_d in (("rarm", JY, JY_D), ("larm", JR, JR_D)):
        def sleeve(f, x, y, w, h, col=col, col_d=col_d):
            if y == 11:
                return BELL if x % 2 == 0 else n(JG, 3)                     # cuff points with bells
            if y in (5, 6):
                return n(JG, 3)                                            # a green band at the elbow
            return n(col if y < 8 else col_d, 3)
        faces(O, arm, sleeve)
    for leg, col in (("rleg", JR), ("lleg", JY)):
        def legs(f, x, y, w, h, col=col):
            if f == "top":
                return None
            if y >= 10:
                return n(JG, 3) if not (f == "front" and y == 11 and x == 1) else BELL   # curled green shoes
            return n(col, 3)
        faces(O, leg, legs, skip=("bottom", "top"))

    def hat(f, x, y, w, h):
        if f == "bottom":
            return None
        if f == "top":
            return n(JR if x < 4 else JY, 3)
        if f == "front":
            if y == 2:
                return n(JG, 3)                                            # the hat band
            if y <= 1:
                return n(JR if x < 4 else JY, 3)
            return None
        if f == "right":
            if y <= 2:
                return n(JR, 3) if y < 2 else n(JG, 3)
            if y in (3, 4) and x <= 1 or y == 5 and x == 0:
                return n(JR_D, 3)                                          # the red point flops down the side
            if y == 6 and x == 0:
                return BELL
            return None
        if f == "left":
            if y <= 2:
                return n(JY, 3) if y < 2 else n(JG, 3)
            if y in (3, 4) and x >= 6 or y == 5 and x == 7:
                return n(JY_D, 3)
            if y == 6 and x == 7:
                return BELL
            return None
        return n(JY if x < 4 else JR, 3) if y <= 3 else None                # back
    faces(O, "head", hat, skip=())
    return im


# -------------------------------------------------------------------------------------------------------- Ash Lord
ASH, ASH_D, ASH_L = (58, 54, 56), (36, 34, 36), (88, 82, 82)
EMBER, EMBER_L = (232, 104, 28), (255, 176, 64)


def ash_lord(slim):
    """The villain of the stage: a charcoal hooded robe veined with glowing ember cracks, a black half-mask with burning eye
    holes, smouldering sleeves."""
    im = im_ref[0] = Image.new("RGBA", (64, 64))
    O = outer(slim)
    cracks = {(1, 2), (2, 3), (2, 4), (3, 5), (5, 7), (6, 8), (6, 9), (5, 10), (1, 8), (2, 9)}

    def body(f, x, y, w, h):
        if f == "top":
            return n(ASH_D, 3)
        if f in ("front", "back") and (x, y) in cracks or f in ("left", "right") and (x * 2, y) in cracks:
            return EMBER if (x + y) % 3 else EMBER_L
        if f == "front" and x in (3, 4):
            return n(ASH_D, 2)                                            # the robe's dark opening
        return n(ASH if y < 10 else ASH_D, 4) if (x + y) % 5 else n(ASH_L, 3)
    faces(O, "body", body)
    for arm in ("rarm", "larm"):
        def sleeve(f, x, y, w, h):
            if y >= 10:
                return EMBER if (x + y) % 2 else n(ASH_D, 2)                # smouldering cuffs
            if f == "front" and (x, y) in ((1, 4), (2, 5), (1, 7)):
                return EMBER
            return n(ASH if y < 8 else ASH_D, 4)
        faces(O, arm, sleeve)
    for leg in ("rleg", "lleg"):
        def legs(f, x, y, w, h):
            if f == "top":
                return None
            if y <= 8:
                return n(ASH_D if f in ("left", "right") else ASH, 3)          # the robe hem
            if y == 9:
                return EMBER if x % 2 else n(ASH_D, 2)
            return None
        faces(O, leg, legs, skip=("bottom", "top"))

    def hood(f, x, y, w, h):
        if f == "bottom":
            return None
        if f == "top":
            return n(ASH_D, 3)
        if f == "front":
            if y <= 1:
                return n(ASH_D, 3)                                        # the hood's rim
            if x in (0, 7):
                return n(ASH, 3)
            if y == 4 and x in (2, 5):
                return EMBER_L                                            # burning eye holes
            if (y == 2 and x in (1, 6)) or (y == 3 and 1 <= x <= 6) or (y == 4 and x in (1, 3, 4, 6))                     or (y == 5 and x in (3, 4)):
                return (16, 14, 16)                                       # a black half-mask with horned brows and a beak
            if x in (1, 6) and y <= 6:
                return n(ASH_D, 2)                                        # the hood's shadow around the face
            return None
        return n(ASH if (x + y) % 4 else ASH_L, 3)
    faces(O, "head", hood, skip=())
    return im


# --------------------------------------------------------------------------------------------- costume trunk (block)
WOOD, WOOD_D, WOOD_L = (122, 74, 40), (86, 50, 26), (150, 96, 54)
IRON, IRON_D = (78, 76, 80), (50, 48, 52)


def planks_px(x, y):
    if y % 5 == 4:
        return n(WOOD_D, 3)
    return n(WOOD_L if (x * 7 + y * 3) % 11 == 0 else WOOD, 5)


def trunk_front():
    """Iron-banded wooden trunk, two painted masks (smiling gold, weeping blue) and a brass lock."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = planks_px(x, y)
            if x in (0, 15) or y in (0, 15) or y == 5:
                c = n(IRON, 3) if (x + y) % 4 else n(IRON_D, 2)
            im.putpixel((x, y), c)
    gold_mask = ["  ####  ", " ###### ", "##.##.##", "########", "#.####.#", "##....##", " ###### ", "  ####  "]
    blue_mask = ["  ####  ", " ###### ", "##.##.##", "########", "########", "##....##", "#.####.#", " ###### "]
    for gx, rows, col, dark in ((1, gold_mask, GOLD, (150, 90, 20)), (8, blue_mask, (88, 130, 196), (30, 46, 90))):
        for yy, row in enumerate(rows):
            for xx, ch in enumerate(row[:7]):
                if ch == "#":
                    im.putpixel((gx + xx, 7 + yy), n(col, 3))
                elif ch == ".":
                    im.putpixel((gx + xx, 7 + yy), dark)
    for (x, y) in ((7, 3), (8, 3), (7, 4), (8, 4)):
        im.putpixel((x, y), GOLD if y == 3 else GOLD_D)                   # the lock
    im.putpixel((5, 4), (176, 40, 52))                                    # a red ribbon caught under the lid
    im.putpixel((6, 4), (196, 52, 64))
    return im


def trunk_side():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = planks_px(x, y)
            if x in (0, 15) or y in (0, 15) or y == 5 or x in (4, 11):
                c = n(IRON, 3)
            if y == 8 and 6 <= x <= 9:
                c = n(IRON_D, 2)                                          # the handle
            im.putpixel((x, y), c)
    return im


def trunk_top():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = n(WOOD if (y // 3) % 2 else WOOD_L, 4)
            if x in (0, 15) or y in (0, 15) or x in (4, 11):
                c = n(IRON, 3)
            im.putpixel((x, y), c)
    for x in range(5, 11):
        im.putpixel((x, 1), n((176, 40, 52), 4))                          # a costume sleeve sticking out
    im.putpixel((6, 2), n((236, 194, 52), 3))
    return im


# ------------------------------------------------------------------------------------------- stage curtain (block)
VEL, VEL_D, VEL_L = (150, 22, 36), (96, 12, 24), (196, 52, 64)


def curtain(bottom):
    """Deep red velvet in vertical folds (light crest, dark trough). The lowest block of a column gets a gold fringe."""
    im = Image.new("RGBA", (16, 16))
    fold = [VEL_D, VEL, VEL_L, VEL_L, VEL, VEL_D, VEL_D, VEL]
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), n(fold[x % 8], 3))
    if bottom:
        for x in range(16):
            for y in (13, 14):
                im.putpixel((x, y), n(GOLD if y == 13 else GOLD_D, 3))
            if x % 2 == 0:
                im.putpixel((x, 15), n(GOLD_L, 3))                        # the tassels of the fringe
    return im


def run():
    for name, fn in (("costume_king", king), ("costume_knight", knight), ("costume_jester", jester), ("costume_ash_lord", ash_lord)):
        for slim in (False, True):
            save(fn(slim), f"entity/settler/profession/{name}_{'slim' if slim else 'wide'}.png")
    save(trunk_front(), "block/costume_trunk_front.png")
    save(trunk_side(), "block/costume_trunk_side.png")
    save(trunk_top(), "block/costume_trunk_top.png")
    save(curtain(False), "block/theatre_curtain.png")
    save(curtain(True), "block/theatre_curtain_bottom.png")
    print("B2 textures written")


if __name__ == "__main__":
    run()
