"""Wave C1 art (redrawn by the orchestrator): item icons (cloth, warm_coat, wool_hat), detail textures for the
loom station and tailor table 3D models, the warm-clothing skin layers composed onto settlers
(``entity/settler/clothing/*``) and the weaver/tailor profession outfits. Original pixel art.

Run standalone (``python tools/gen_c1_tex.py``) to rewrite only these files, or via gen_textures.py."""
import os
import random
from PIL import Image

rnd = random.Random(1201)


def _rows(im, rows, pal, ox=0, oy=0):
    for j, row in enumerate(rows):
        assert len(row) == 16, (j, row, len(row))
        for i, ch in enumerate(row):
            if ch != ".":
                im.putpixel((ox + i, oy + j), pal[ch] + (255,))


def _n(v, k=6):
    return max(0, min(255, v + rnd.randint(-k, k)))


# ------------------------------------------------------------------------------------------------ item icons
def cloth_icon():
    """A bolt of woven linen lying diagonally: spiral end cap, weave, two madder-red bands, a tied twine."""
    im = Image.new("RGBA", (16, 16))
    ax, ay = 3.6, 11.4            # centre of the visible end cap
    dx, dy = 0.7071, -0.7071      # roll axis (towards the top right)
    nx, ny = 0.7071, 0.7071       # across the roll (towards the bottom right = shadow side)
    R, L = 3.4, 10.2
    inside = {}
    for y in range(16):
        for x in range(16):
            px, py = x + 0.5 - ax, y + 0.5 - ay
            t, s = px * dx + py * dy, px * nx + py * ny
            cap = (t / (R * 0.5)) ** 2 + (s / R) ** 2 <= 1.0
            body = 0 <= t <= L and abs(s) <= R
            tip = (t - L) / (R * 0.5)
            far = t > L and tip ** 2 + (s / R) ** 2 <= 1.0
            if cap:
                inside[(x, y)] = ("cap", t, s)
            elif body or far:
                inside[(x, y)] = ("body", t, s)
    LIN = [(250, 242, 222), (236, 224, 196), (218, 202, 170), (190, 172, 140), (156, 136, 108)]
    RED = [(214, 92, 70), (184, 66, 50), (150, 46, 38), (116, 34, 30)]
    for (x, y), (kind, t, s) in inside.items():
        if kind == "cap":
            r = (t / 0.5) ** 2 + s ** 2
            ring = int((r ** 0.5) * 1.15) % 2
            c = LIN[3] if ring else LIN[1]
            if r < 0.8:
                c = (120, 96, 66)  # the wooden core
        else:
            k = (s + R) / (2 * R)          # 0 = lit edge, 1 = shadow edge
            idx = 0 if k < 0.16 else 1 if k < 0.45 else 2 if k < 0.75 else 3
            band = 1.6 <= t <= 2.7 or L - 2.7 <= t <= L - 1.6
            if band:
                c = RED[min(3, idx)]
            else:
                c = LIN[idx]
                if (x + y) % 2 == 0 and idx in (1, 2):   # weave
                    c = tuple(max(0, v - 10) for v in c)
            if 5.6 <= t <= 6.4:                       # twine
                c = (132, 104, 64) if idx < 2 else (98, 74, 44)
        im.putpixel((x, y), c + (255,))
    OUT = (74, 54, 38, 255)
    for y in range(16):
        for x in range(16):
            if (x, y) in inside:
                continue
            if any((x + ex, y + ey) in inside for ex, ey in ((1, 0), (-1, 0), (0, 1), (0, -1))):
                im.putpixel((x, y), OUT)
    return im


def warm_coat_icon():
    """A long brown wool kaftan: fur collar and placket, fur cuffs and hem, a leather belt with a brass buckle."""
    im = Image.new("RGBA", (16, 16))
    pal = {
        "o": (50, 30, 20), "H": (176, 116, 70), "L": (150, 94, 56), "B": (124, 76, 44), "D": (96, 56, 32),
        "d": (76, 44, 26), "F": (242, 232, 210), "f": (214, 198, 168), "g": (180, 160, 128),
        "K": (64, 40, 26), "Y": (232, 190, 92), "y": (176, 132, 56), "T": (220, 176, 96),
    }
    _rows(im, [
        "................",
        ".....oFFFFo.....",
        "...ooFfggfFoo...",
        "..oHLLFffFBBDo..",
        ".oHLLBBFfBBBDDo.",
        ".oHLoLBFfTBoBDo.",
        ".oLBoLBFfBBoBDo.",
        ".oLBoKKYyKKoBdo.",
        ".oLBoLBFfBBoBdo.",
        ".oLBoLBFfTBoBdo.",
        ".oFfoLBFfBBoFgo.",
        "..oo.LBFfBBDoo..",
        "....oLBFfBBDo...",
        "...oHLBFfBBDDo..",
        "...oFFFfFfFfgo..",
        "....oooooooooo..",
    ], pal)
    return im


def wool_hat_icon():
    """A knitted red wool cap with a pompom, a cream Nordic band and a ribbed cream cuff."""
    im = Image.new("RGBA", (16, 16))
    pal = {
        "o": (72, 26, 24), "P": (220, 96, 72), "R": (182, 54, 44), "r": (140, 36, 32), "q": (108, 26, 26),
        "W": (244, 236, 216), "w": (212, 198, 170), "v": (176, 160, 132),
    }
    _rows(im, [
        "................",
        "......oooo......",
        ".....oWWWwo.....",
        ".....oWWwvo.....",
        "....ooPRRroo....",
        "...oPPRRRRrro...",
        "..oPRRRRRrRrqo..",
        "..oPRWRRWRRWqo..",
        ".oPWRWRWRWRWrqo.",
        ".oPRWRRWRRWRrqo.",
        ".oPRRRRRrRrRrqo.",
        "oWWWWWWWWWWWwwvo",
        "owWwWwWwWwWwWwvo",
        "oWwWwWwWwWwWwwvo",
        ".oooooooooooooo.",
        "................",
    ], pal)
    return im


# ------------------------------------------------------------------------------- block detail textures
def _woven(base, stripe_rows=(), stripe=(176, 66, 50)):
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r, g, b = base
            if (x + y) % 2 == 0:
                r, g, b = r - 14, g - 14, b - 16
            if x % 4 == 0:
                r, g, b = r - 8, g - 8, b - 8
            if y in stripe_rows:
                r, g, b = stripe if x % 2 else tuple(v - 18 for v in stripe)
            im.putpixel((x, y), (_n(r, 3), _n(g, 3), _n(b, 3), 255))
    return im


def loom_cloth():
    """Finished linen on the loom / folded cloth: cream weave with two madder stripes."""
    return _woven((236, 224, 196), stripe_rows=(3, 4, 11, 12))


def loom_warp():
    """Warp threads and the warp roll: tightly wound cream yarn (rows = individual turns)."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = 226 if y % 2 == 0 else 200
            if (x * 3 + y) % 7 == 0:
                v -= 14
            im.putpixel((x, y), (_n(v, 3), _n(v - 10, 3), _n(v - 30, 3), 255))
    return im


def tailor_felt():
    """Green felt cutting mat with a chalk grid and a chalked pattern line."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (62, 98, 70)
            if x % 5 == 0 or y % 5 == 0:
                c = (88, 128, 94)
            im.putpixel((x, y), (_n(c[0], 4), _n(c[1], 4), _n(c[2], 4), 255))
    for x, y in ((2, 3), (3, 3), (4, 4), (5, 5), (6, 5), (7, 6), (8, 7), (9, 7), (10, 8), (11, 9), (12, 9)):
        im.putpixel((x, y), (232, 236, 224, 255))
    return im


def tailor_tape():
    """Yellow measuring tape with black tick marks."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = (232, 196, 72) if y % 4 else (196, 156, 48)
            if y % 4 == 1 and (x % 4 == 0 or (x % 2 == 0 and y % 8 == 1)):
                c = (52, 40, 28)
            im.putpixel((x, y), c + (255,))
    return im


def tailor_cloth():
    """A folded indigo wool cloth (second colour on the tailor table)."""
    return _woven((70, 96, 150), stripe_rows=(7,), stripe=(214, 192, 120))


# ------------------------------------------------------------------- settler skin layers (64x64, player UV)
def _gray(v, a=255):
    v = max(0, min(255, int(v)))
    return (v, v, v, a)


def clothing_layers(m):
    """``clothing/coat_{wide,slim}`` (grey, tinted per resident), ``clothing/coat_trim_{wide,slim}`` (fur, belt,
    toggles, untinted), ``clothing/hat`` (grey knit, tinted) and ``clothing/hat_trim`` (cream cuff, band, pompom)."""
    FUR = [(244, 236, 216), (222, 208, 180), (196, 178, 146)]
    BELT, BUCKLE, TOGGLE = (66, 42, 28), (226, 186, 90), (214, 170, 96)
    SH = {"front": 0, "top": 14, "bottom": -30, "right": -16, "left": -16, "back": -22}
    for slim in (False, True):
        P = m.parts(slim, True)
        coat, trim = m.img(), m.img()

        def wool(face, x, y, base=226):
            return _gray(_n(base + SH[face] - y * 1.2, 5) - ((x + y) % 2) * 6)

        # torso
        B = P["body"]
        for face in ("front", "back", "right", "left", "top", "bottom"):
            x0, y0, w, h = B[face]
            for y in range(h):
                for x in range(w):
                    X, Y = x0 + x, y0 + y
                    if face == "front":
                        if y < 7 and 2 <= x <= 5:
                            continue                      # open front shows the shirt / profession apron
                        if y == 7:
                            trim.putpixel((X, Y), BUCKLE + (255,) if x in (3, 4) else BELT + (255,))
                            continue
                        if (y < 7 and x in (1, 6)) or (y > 7 and x == 4) or y == 0:
                            trim.putpixel((X, Y), FUR[1 if x in (4, 6) else 0] + (255,))
                            continue
                        if y in (2, 5) and x in (0, 7):
                            trim.putpixel((X, Y), TOGGLE + (255,))
                            continue
                        coat.putpixel((X, Y), wool(face, x, y))
                    elif face == "back" and y == 7:
                        trim.putpixel((X, Y), BELT + (255,))
                    elif face in ("right", "left") and y == 7:
                        trim.putpixel((X, Y), BELT + (255,))
                    elif face == "top" and 2 <= x <= 5:
                        trim.putpixel((X, Y), FUR[0 if y < 2 else 1] + (255,))   # fur collar
                    else:
                        coat.putpixel((X, Y), wool(face, x, y))
        # sleeves: wool with a fur cuff
        for arm in ("rarm", "larm"):
            A = P[arm]
            for face in ("front", "back", "right", "left", "top", "bottom"):
                x0, y0, w, h = A[face]
                for y in range(h):
                    for x in range(w):
                        X, Y = x0 + x, y0 + y
                        if face not in ("top", "bottom") and y >= 10:
                            trim.putpixel((X, Y), FUR[0 if y == 10 else 2] + (255,))
                        elif face == "bottom":
                            trim.putpixel((X, Y), FUR[2] + (255,))
                        else:
                            coat.putpixel((X, Y), wool(face, x, y, 220))
        # long skirts over the thighs with a fur hem
        for leg in ("rleg", "lleg"):
            G = P[leg]
            for face in ("front", "back", "right", "left"):
                x0, y0, w, h = G[face]
                for y in range(6):
                    for x in range(w):
                        X, Y = x0 + x, y0 + y
                        if y == 5:
                            trim.putpixel((X, Y), FUR[1] + (255,))
                        else:
                            coat.putpixel((X, Y), wool(face, x, y + 8, 220))
        arms = "slim" if slim else "wide"
        m.save(coat, f"entity/settler/clothing/coat_{arms}.png")
        m.save(trim, f"entity/settler/clothing/coat_trim_{arms}.png")

    # knitted cap over the head overlay: knit crown, Nordic dots, cream ribbed cuff over the ears, pompom on top
    H = m.parts(False, True)["head"]
    hat, htrim = m.img(), m.img()
    knit_rows = {"front": 2, "right": 3, "left": 3, "back": 4}
    for face, (x0, y0, w, h) in H.items():
        if face == "bottom":
            continue
        for y in range(h):
            for x in range(w):
                X, Y = x0 + x, y0 + y
                if face == "top":
                    if 3 <= x <= 4 and 3 <= y <= 4:
                        htrim.putpixel((X, Y), FUR[0] + (255,))
                    elif 2 <= x <= 5 and 2 <= y <= 5 and (x + y) % 2:
                        htrim.putpixel((X, Y), FUR[1] + (255,))
                    else:
                        hat.putpixel((X, Y), _gray(_n(238 - abs(x - 3.5) * 4 - abs(y - 3.5) * 4, 4) - (x % 2) * 10))
                    continue
                cuff = knit_rows[face]
                if y < cuff:
                    if y == 1 and x % 3 == 1 and face != "front":
                        htrim.putpixel((X, Y), FUR[0] + (255,))      # Nordic dots
                    else:
                        hat.putpixel((X, Y), _gray(_n(222 + SH[face] - y * 3, 4) - (x % 2) * 12))
                elif y < cuff + (1 if face == "front" else 2):
                    htrim.putpixel((X, Y), FUR[x % 2] + (255,))       # ribbed cuff
    m.save(hat, "entity/settler/clothing/hat.png")
    m.save(htrim, "entity/settler/clothing/hat_trim.png")


def profession_outfits(m):
    """Weaver: undyed linen apron with a woven madder border and a yarn skein at the belt.
    Tailor: dark waistcoat with brass buttons, a measuring tape over the neck, a red pincushion on the wrist."""
    for slim in (False, True):
        O = m.parts(slim, True)
        arms = "slim" if slim else "wide"
        # ---- weaver
        w_im = m.img()
        B, RL, LL = O["body"], O["rleg"], O["lleg"]
        x0, y0, _, _ = B["front"]
        for y in range(3, 12):
            for x in range(1, 7):
                c = (234, 222, 194) if (x + y) % 2 else (220, 206, 176)
                if y == 3:
                    c = (150, 112, 74)                         # apron string
                w_im.putpixel((x0 + x, y0 + y), c + (255,))
        for x in range(0, 8):
            w_im.putpixel((x0 + x, y0 + 3), (150, 112, 74, 255))
        for face in ("right", "left", "back"):
            fx, fy, fw, _ = B[face]
            for x in range(fw):
                w_im.putpixel((fx + x, fy + 3), (150, 112, 74, 255))
        for x, y, c in ((6, 5, (172, 84, 120)), (7, 5, (150, 66, 104)), (6, 6, (150, 66, 104)), (7, 6, (122, 50, 86))):
            w_im.putpixel((x0 + x, y0 + y), c + (255,))       # lilac yarn skein
        for leg, cols in ((RL, range(1, 4)), (LL, range(0, 3))):
            lx, ly, _, _ = leg["front"]
            for y in range(0, 6):
                for x in cols:
                    c = (234, 222, 194) if (x + y) % 2 else (220, 206, 176)
                    if y >= 4:
                        c = (178, 66, 52) if (x + y) % 2 else (230, 196, 120)   # woven border
                    w_im.putpixel((lx + x, ly + y), c + (255,))
        m.save(w_im, f"entity/settler/profession/weaver_{arms}.png")

        # ---- tailor
        t_im = m.img()
        VEST, VEST_D, BTN = (58, 52, 70), (42, 38, 52), (226, 186, 90)
        for face in ("front", "right", "left", "back"):
            fx, fy, fw, fh = B[face]
            for y in range(0, 10):
                for x in range(fw):
                    if face == "front" and 3 <= x <= 4 and y < 2:
                        continue                                # V neck
                    c = VEST if (face == "front") else VEST_D
                    if face == "front" and x in (3, 4) and y in (3, 5, 7):
                        c = BTN
                    t_im.putpixel((fx + x, fy + y), c + (255,))
        fx, fy, _, _ = B["front"]
        for y in range(0, 9):                                   # tape hanging from the neck on both sides
            for x in (2, 5):
                c = (52, 40, 28) if y % 3 == 1 else (234, 198, 74)
                t_im.putpixel((fx + x, fy + y), c + (255,))
        tx, ty, tw, _ = B["top"]
        for x in (2, 5):
            for y in range(4):
                t_im.putpixel((tx + x, ty + y), (234, 198, 74, 255))
        lx, ly, lw, _ = O["larm"]["front"]
        for y in (8, 9):                                        # pincushion with pins
            for x in range(lw):
                c = (190, 52, 48) if (x + y) % 2 else (162, 40, 38)
                if y == 8 and x == 1:
                    c = (220, 224, 230)
                t_im.putpixel((lx + x, ly + y), c + (255,))
        m.save(t_im, f"entity/settler/profession/tailor_{arms}.png")


OBSOLETE = ["block/loom_station_front.png", "block/loom_station_side.png", "block/loom_station_top.png",
            "block/tailor_table_front.png", "block/tailor_table_side.png", "block/tailor_table_top.png"]


def run(m):
    rnd.seed(1201)
    for name, fn in (("cloth", cloth_icon), ("warm_coat", warm_coat_icon), ("wool_hat", wool_hat_icon)):
        m.save(fn(), f"item/{name}.png")
    for name, fn in (("loom_cloth", loom_cloth), ("loom_warp", loom_warp), ("tailor_felt", tailor_felt),
                     ("tailor_tape", tailor_tape), ("tailor_cloth", tailor_cloth)):
        m.save(fn(), f"block/{name}.png")
    clothing_layers(m)
    profession_outfits(m)
    for rel in OBSOLETE:
        p = os.path.join(m.OUT, rel)
        if os.path.exists(p):
            os.remove(p)


if __name__ == "__main__":
    import types
    shim = types.SimpleNamespace()
    shim.OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
    shim.img = lambda w=64, h=64: Image.new("RGBA", (w, h), (0, 0, 0, 0))

    def _save(im, rel):
        p = os.path.join(shim.OUT, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        im.save(p)
    shim.save = _save

    def _box(u, v, w, h, d):
        return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
                "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + d + w + d, v + d, w, h)}

    def _parts(slim, outer=False):
        aw = 3 if slim else 4
        if not outer:
            return {"head": _box(0, 0, 8, 8, 8), "body": _box(16, 16, 8, 12, 4), "rarm": _box(40, 16, aw, 12, 4),
                    "larm": _box(32, 48, aw, 12, 4), "rleg": _box(0, 16, 4, 12, 4), "lleg": _box(16, 48, 4, 12, 4)}
        return {"head": _box(32, 0, 8, 8, 8), "body": _box(16, 32, 8, 12, 4), "rarm": _box(40, 32, aw, 12, 4),
                "larm": _box(48, 48, aw, 12, 4), "rleg": _box(0, 32, 4, 12, 4), "lleg": _box(0, 48, 4, 12, 4)}
    shim.parts = _parts
    run(shim)
