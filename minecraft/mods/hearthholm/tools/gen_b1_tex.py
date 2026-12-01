"""Wave B1 art (orchestrator): the bard's parti-coloured doublet and feathered cap (profession overlay, outer layers), the lute
(item), the notice board (block textures) and the town gazette's paper (GUI). Original pixel art.
Run: python tools/gen_b1_tex.py"""
import math
import os
import random
import sys

from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_g3_tex import outer, fill   # noqa: E402  (same skin-layout helpers as the elder and the messenger)

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(5101)


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def n(c, k=4):
    return tuple(max(0, min(255, v + rnd.randint(-k, k))) for v in c[:3]) + (255,)


# ----------------------------------------------------------------------------------------------------- bard outfit
TEAL, TEAL_D = (38, 124, 128), (26, 92, 96)
MUST, MUST_D = (214, 164, 52), (170, 124, 34)
GOLD = (246, 214, 110)
BELT, BUCKLE = (92, 58, 30), (236, 200, 96)
HOSE, HOSE_D = (128, 38, 50), (98, 28, 38)
BOOT = (86, 56, 34)
CAP, CAP_D, FEATHER, FEATHER_D = (176, 40, 46), (132, 28, 34), (246, 244, 236), (200, 200, 196)
FRILL = (238, 232, 216)


def bard(slim):
    """A parti-coloured doublet (teal and mustard halves, swapped on the back), gold buttons, a belt, puffed sleeves of the
    opposite colour with linen frills; red hose with boot tops; a red cap with a gold band and a white feather on the left."""
    im = Image.new("RGBA", (64, 64))
    O = outer(slim)
    for f, r in O["body"].items():
        if f == "bottom":
            continue

        def body(x, y, w, h, f=f):
            if f == "top":
                return n(TEAL if x < 4 else MUST, 3)
            if y == 9:
                if f == "front" and x in (3, 4):
                    return BUCKLE
                return n(BELT, 3)
            left_half = x < w // 2
            if f == "front":
                if x in (3, 4) and y in (2, 5, 7):
                    return GOLD                                         # buttons down the seam
                if y == 0 and x in (2, 3, 4, 5):
                    return FRILL                                        # linen collar
                return n(TEAL if left_half else MUST, 3) if y < 9 else n(TEAL_D if left_half else MUST_D, 3)
            if f == "back":
                return n(MUST if left_half else TEAL, 3) if y < 9 else n(MUST_D if left_half else TEAL_D, 3)
            if f == "right":
                return n(TEAL_D if y >= 10 else TEAL, 3)
            return n(MUST_D if y >= 10 else MUST, 3)                    # left side
        fill(im, r, body)
    for arm, col, col_d in (("rarm", MUST, MUST_D), ("larm", TEAL, TEAL_D)):
        for f, r in O[arm].items():
            if f == "bottom":
                continue

            def sleeve(x, y, w, h, f=f, col=col, col_d=col_d):
                if f == "top":
                    return n(col, 3)
                if y >= 10:
                    return FRILL if (x + y) % 2 == 0 else (218, 210, 192)   # frilled cuffs
                if y in (3, 7):
                    return n(col_d, 3)                                  # puffed-sleeve slashes
                return n(col, 3)
            fill(im, r, sleeve)
    for leg in ("rleg", "lleg"):
        for f, r in O[leg].items():
            if f in ("top", "bottom"):
                continue
            fill(im, r, lambda x, y, w, h, f=f: n(BOOT, 3) if y >= 8 else n(HOSE if f in ("front", "back") else HOSE_D, 3))
    for f, r in O["head"].items():
        if f == "bottom":
            continue

        def cap(x, y, w, h, f=f):
            if f == "top":
                return n(CAP, 3)
            if f == "left" and ((x == 5 and y <= 3) or (x == 6 and y <= 1) or (x == 4 and y in (2, 3))):
                return FEATHER if y < 3 else FEATHER_D                  # the feather on the left side
            if y <= 1:
                return n(CAP_D if f == "back" else CAP, 3)
            if y == 2:
                return GOLD if f in ("front", "left", "right") else n(CAP_D, 3)   # gold band
            if f == "back" and y == 3:
                return n(CAP_D, 3)
            if f in ("left", "right") and y == 3 and (x <= 1 if f == "right" else x >= 6):
                return n(CAP_D, 3)                                  # the cap slopes down to the nape
            return None
        fill(im, r, cap)
    return im


# ------------------------------------------------------------------------------------------------------------ lute
def lute():
    rows = [
        ".............pp.",
        "............pkkp",
        "...........nkp..",
        "..........nn....",
        ".........nf.....",
        "........nn......",
        ".......nf.......",
        "....ooon........",
        "..ooLLWWo.......",
        ".oLLWWWWWo......",
        ".oLWWrrWWDo.....",
        "oLWWrhhrWDo.....",
        "oLWWrhhrWDo.....",
        "oWWWWrrWDDo.....",
        "oWWsssWDDo......",
        ".oooooooo......."]
    pal = {"o": (58, 32, 14), "L": (228, 168, 92), "W": (194, 126, 60), "D": (138, 84, 36), "r": (230, 196, 128),
           "h": (44, 24, 10), "s": (84, 50, 22), "n": (100, 60, 28), "f": (222, 200, 140), "k": (66, 38, 18), "p": (232, 210, 150)}
    im = Image.new("RGBA", (16, 16))
    for y, r in enumerate(rows):
        assert len(r) == 16, (y, r)
        for x, ch in enumerate(r):
            if ch != ".":
                im.putpixel((x, y), n(pal[ch], 2))
    return im


# ------------------------------------------------------------------------------------------------- notice board
PLANK, PLANK_L, PLANK_D, FRAME, FRAME_D = (156, 112, 66), (182, 136, 84), (116, 80, 44), (88, 56, 30), (62, 38, 20)
PAPER, PAPER_D, INK, PIN_R, PIN_B = (236, 226, 196), (206, 192, 156), (82, 70, 58), (196, 44, 44), (60, 96, 180)


def board_front():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = PLANK_D if y % 4 == 3 else (PLANK_L if (x * 3 + y * 7) % 11 == 0 else PLANK)
            if x in (0, 15) or y in (0, 15):
                c = FRAME if (x + y) % 2 else FRAME_D
            im.putpixel((x, y), n(c, 3))
    # the gazette, big sheet on the left: masthead, two columns of lines
    for y in range(2, 13):
        for x in range(2, 9):
            c = PAPER if (x, y) != (8, 12) else PAPER_D
            if y == 3 and 3 <= x <= 7:
                c = INK                                        # masthead
            elif y == 4:
                c = PAPER_D
            elif y >= 6 and y % 2 == 0 and x != 5 and 3 <= x <= 7:
                c = (130, 118, 100)                            # text lines in two columns
            im.putpixel((x, y), n(c, 2))
    im.putpixel((5, 2), PIN_R + (255,))
    # a small notice top right with a blue pin
    for y in range(2, 7):
        for x in range(10, 14):
            im.putpixel((x, y), n(PAPER if y != 6 else PAPER_D, 2))
    for x in (11, 12):
        im.putpixel((x, 4), (130, 118, 100, 255))
    im.putpixel((11, 2), PIN_B + (255,))
    # a torn note bottom right, slightly askew
    for y, xs in ((9, range(10, 14)), (10, range(10, 14)), (11, range(11, 14)), (12, range(11, 13))):
        for x in xs:
            im.putpixel((x, y), n(PAPER, 2))
    im.putpixel((12, 10), (130, 118, 100, 255))
    im.putpixel((13, 9), PIN_R + (255,))
    return im


def board_back():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = PLANK_D if y % 4 == 3 else PLANK
            if x in (0, 15) or y in (0, 15):
                c = FRAME_D
            if x in (4, 11) and 0 < y < 15:
                c = FRAME                                      # battens holding the planks
            im.putpixel((x, y), n(c, 3))
    return im


def board_post():
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = FRAME if (x + (y // 3)) % 4 else FRAME_D
            im.putpixel((x, y), n(c, 3))
    return im


# ------------------------------------------------------------------------------------------------- gazette paper
def gazette_gui():
    """256x256 sheet; the paper panel is 240x200 at (0, 0). Masthead band y 6..30, rule y 33, column gap x 118..121 from y 40."""
    im = Image.new("RGBA", (256, 256))
    W, H = 240, 200
    base = (232, 220, 188)
    for y in range(H):
        for x in range(W):
            edge = min(x, y, W - 1 - x, H - 1 - y)
            k = max(0.0, 1.0 - edge / 10.0)                   # foxed, darker edges
            v = rnd.randint(-5, 5)
            c = tuple(max(0, min(255, int(ch * (1 - 0.16 * k)) + v)) for ch in base)
            im.putpixel((x, y), c + (255,))
    for _ in range(7):                                         # a few faint stains
        sx, sy, sr = rnd.randint(20, W - 20), rnd.randint(40, H - 20), rnd.randint(5, 11)
        for y in range(sy - sr, sy + sr):
            for x in range(sx - sr, sx + sr):
                if 0 <= x < W and 0 <= y < H and math.hypot(x - sx, y - sy) < sr:
                    r, g, b, a = im.getpixel((x, y))
                    im.putpixel((x, y), (max(0, r - 7), max(0, g - 9), max(0, b - 14), 255))
    INKC, INK2 = (70, 56, 42), (128, 108, 84)
    for x in range(0, W):                                      # the outline
        im.putpixel((x, 0), INKC + (255,))
        im.putpixel((x, H - 1), INKC + (255,))
    for y in range(H):
        im.putpixel((0, y), INKC + (255,))
        im.putpixel((W - 1, y), INKC + (255,))
    for x in range(8, W - 8):                                  # masthead rules: thick over thin, and under it
        im.putpixel((x, 6), INKC + (255,))
        im.putpixel((x, 7), INKC + (255,))
        im.putpixel((x, 9), INK2 + (255,))
        im.putpixel((x, 30), INK2 + (255,))
        im.putpixel((x, 32), INKC + (255,))
        im.putpixel((x, 33), INKC + (255,))
    for cx in (20, W - 21):                                    # hearth-flame ornaments either side of the title
        for y in range(12, 28):
            for x in range(cx - 6, cx + 7):
                d = abs(x - cx) / 6.0 + abs(y - 22) / 7.0
                top = y < 22 and abs(x - cx) <= (y - 12) * 0.55
                if (d < 1.0 and y >= 18) or top:
                    im.putpixel((x, y), ((196, 120, 52) if abs(x - cx) < 2 and y > 16 else (150, 72, 40)) + (255,))
    for y in range(40, H - 10):                                # the column gap
        if y % 2 == 0:
            im.putpixel((119, y), INK2 + (255,))
            im.putpixel((120, y), INK2 + (255,))
    return im


def run():
    for slim in (False, True):
        save(bard(slim), f"entity/settler/profession/bard_{'slim' if slim else 'wide'}.png")
    save(lute(), "item/lute.png")
    save(board_front(), "block/notice_board_front.png")
    save(board_back(), "block/notice_board_back.png")
    save(board_post(), "block/notice_board_post.png")
    save(gazette_gui(), "gui/gazette.png")
    print("B1 textures written")


if __name__ == "__main__":
    run()
