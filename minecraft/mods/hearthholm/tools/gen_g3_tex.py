"""Wave G3 art (orchestrator): the neighbour village banners (forest / fishing / mining), the village elder's robe and the
messenger's travelling cloak (profession overlays on the settler skin, outer layers). Original pixel art.
Run: python tools/gen_g3_tex.py"""
import os
import random
from PIL import Image

import gen_g2_tex as g2

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(3303)


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def box(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + d + w + d, v + d, w, h)}


def outer(slim):
    aw = 3 if slim else 4
    return {"head": box(32, 0, 8, 8, 8), "body": box(16, 32, 8, 12, 4), "rarm": box(40, 32, aw, 12, 4),
            "larm": box(48, 48, aw, 12, 4), "rleg": box(0, 32, 4, 12, 4), "lleg": box(0, 48, 4, 12, 4)}


def n(c, k=4):
    return tuple(max(0, min(255, v + rnd.randint(-k, k))) for v in c[:3]) + (255,)


def fill(im, rect, fn):
    x0, y0, w, h = rect
    for y in range(h):
        for x in range(w):
            c = fn(x, y, w, h)
            if c:
                im.putpixel((x0 + x, y0 + y), c if len(c) == 4 else c + (255,))


# ------------------------------------------------------------------------------------------- village banners
def banners():
    forest = g2._banner((52, 96, 52), (44, 82, 44), (214, 172, 72), [
        "....GG....",
        "...GGGG...",
        "..GGGGGG..",
        "...GGGG...",
        "..GGGGGG..",
        ".GGGGGGGG.",
        "....TT....",
        "....TT....",
        "..YYYYYY..",
        "..........",
    ], {"G": (226, 192, 92), "T": (150, 104, 58), "Y": (232, 200, 110)})        # a gold spruce on forest green
    fishing = g2._banner((44, 110, 120), (36, 94, 104), (232, 230, 220), [
        "..........",
        "..WW......",
        ".WWWWW..W.",
        "WWWBWWWWW.",
        ".WWWWW..W.",
        "..WW......",
        "..........",
        "~~..~~..~~",
        ".~~~~~~~~.",
        "..........",
    ], {"W": (240, 240, 232), "B": (36, 60, 70), "~": (150, 206, 214)})        # a white fish over waves on teal
    mining = g2._banner((86, 86, 92), (72, 72, 78), (200, 112, 48), [
        "...OOOO...",
        "..OO..OO..",
        ".OO....OO.",
        "....HH....",
        "....HH....",
        "....HH....",
        "....HH....",
        "....HH....",
        ".II.II.II.",
        "..........",
    ], {"O": (226, 134, 56), "H": (150, 104, 58), "I": (180, 180, 188)})       # an orange pick over ore on slate
    for name, im in (("village_banner_forest", forest), ("village_banner_fishing", fishing), ("village_banner_mining", mining)):
        save(im, f"block/{name}.png")


# ------------------------------------------------------------------------------------------- outfits
def elder(slim):
    """A long burgundy robe with gold trim and a chain of office; a dark felt cap with a gold band."""
    im = Image.new("RGBA", (64, 64))
    O = outer(slim)
    ROBE, ROBE_D, GOLD, GOLD_D = (122, 36, 44), (92, 26, 34), (226, 186, 92), (176, 136, 60)
    for f, r in O["body"].items():
        if f == "bottom":
            continue
        def body(x, y, w, h, f=f):
            if f == "front":
                if x in (3, 4) and y >= 2:
                    return GOLD if y % 3 else GOLD_D                    # gold placket down the robe
                if y in (2, 3) and x in (1, 2, 5, 6) and (y == 2) == (x in (2, 5)):
                    return GOLD                                         # chain of office
                if y == 4 and x in (2, 5):
                    return GOLD
                if y == 5 and x in (3, 4):
                    return (240, 210, 120)                              # the medallion
            if f == "top":
                return GOLD_D if 2 <= x <= 5 else ROBE_D
            return n(ROBE if f == "front" else ROBE_D, 3)
        fill(im, r, body)
    for arm in ("rarm", "larm"):
        for f, r in O[arm].items():
            fill(im, r, lambda x, y, w, h, f=f: (GOLD if y >= 10 and f != "top" else n(ROBE_D if f != "front" else ROBE, 3))
                 if f != "bottom" else None)
    for leg in ("rleg", "lleg"):
        for f, r in O[leg].items():
            if f in ("top", "bottom"):
                continue
            fill(im, r, lambda x, y, w, h, f=f: (GOLD_D if y == 9 else n(ROBE_D if f != "front" else ROBE, 3)) if y <= 9 else None)
    CAP, CAP_D = (54, 42, 40), (40, 30, 30)
    for f, r in O["head"].items():
        if f == "bottom":
            continue
        rows = {"top": 99, "front": 2, "right": 2, "left": 2, "back": 3}[f]
        fill(im, r, lambda x, y, w, h, f=f, rows=rows: (n(CAP if f in ("top", "front") else CAP_D, 3) if f == "top" or y < rows - 1
                                                         else GOLD if y == rows - 1 else None))
    return im


def messenger(slim):
    """A grey-green travelling cloak (back and sides), a leather satchel strap across the chest, a rolled hood."""
    im = Image.new("RGBA", (64, 64))
    O = outer(slim)
    CLOAK, CLOAK_D, STRAP, BAG, BUCKLE = (92, 104, 76), (72, 82, 60), (110, 72, 44), (130, 88, 52), (210, 180, 90)
    for f, r in O["body"].items():
        if f in ("back", "right", "left"):
            fill(im, r, lambda x, y, w, h, f=f: n(CLOAK if f == "back" else CLOAK_D, 3))
        elif f == "top":
            fill(im, r, lambda x, y, w, h: n(CLOAK, 3) if y < 2 else (n(CLOAK_D, 3) if x in (0, 7) else None))
        elif f == "front":
            def front(x, y, w, h):
                if x in (0, 7):
                    return n(CLOAK_D, 3)                                # cloak edges seen from the front
                if x == 1 + y // 2 and y < 12:
                    return STRAP                                        # strap from the left shoulder down to the right hip
                if y == 0 and 2 <= x <= 5:
                    return (232, 194, 88) if x in (3, 4) else None      # cloak clasp
                return None
            fill(im, r, front)
    for f, r in O["rleg"].items():
        if f in ("right", "front") and r:
            fill(im, r, lambda x, y, w, h, f=f: (BAG if (f == "right" and y < 4) or (f == "front" and y < 4 and x == 0) else
                                                 BUCKLE if f == "right" and y == 1 and x in (1, 2) else None))
    for arm in ("rarm", "larm"):
        for f, r in O[arm].items():
            if f in ("top", "back", "right" if arm == "rarm" else "left"):
                fill(im, r, lambda x, y, w, h: n(CLOAK_D, 3) if y < 5 else None)
    for f, r in O["head"].items():
        if f == "back":
            fill(im, r, lambda x, y, w, h: n(CLOAK, 3) if y >= 6 else None)    # the hood rolled down on the neck
        elif f in ("right", "left"):
            fill(im, r, lambda x, y, w, h: n(CLOAK_D, 3) if y >= 7 and x >= 4 else None)
    return im


def run():
    banners()
    for slim in (False, True):
        arms = "slim" if slim else "wide"
        save(elder(slim), f"entity/settler/profession/village_elder_{arms}.png")
        save(messenger(slim), f"entity/settler/profession/village_messenger_{arms}.png")


if __name__ == "__main__":
    import sys
    sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
    run()
