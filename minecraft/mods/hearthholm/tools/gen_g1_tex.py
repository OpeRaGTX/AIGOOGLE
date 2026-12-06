"""Wave G1 art (orchestrator): shard tools, shard armour icons, the steel rod and the shard armour worn on the body.
Rift-steel look: dark blued steel with violet rift crystal set into edges and tips. Original pixel art.
Run: python tools/gen_g1_tex.py (writes only these files)."""
import math
import os
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")

OUTLINE = (22, 16, 32, 255)
STEEL = [(206, 212, 226), (156, 162, 182), (112, 116, 138), (76, 78, 98), (50, 50, 66)]   # light -> dark
CRYS = [(250, 232, 255), (226, 176, 255), (181, 94, 247), (126, 54, 196), (72, 26, 112)]
ROD = [(150, 154, 168), (104, 108, 122), (70, 72, 86)]
WRAP = [(150, 80, 200), (104, 46, 150)]


def save(im, rel):
    p = os.path.join(OUT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)


def outline(im, diag=False):
    px = im.load()
    filled = {(x, y) for y in range(16) for x in range(16) if px[x, y][3] > 0}
    nb = [(1, 0), (-1, 0), (0, 1), (0, -1)] + ([(1, 1), (-1, -1), (1, -1), (-1, 1)] if diag else [])
    for y in range(16):
        for x in range(16):
            if (x, y) not in filled and any((x + a, y + b) in filled for a, b in nb):
                px[x, y] = OUTLINE
    return im


def bez(p0, p1, p2, t):
    return ((1 - t) ** 2 * p0[0] + 2 * (1 - t) * t * p1[0] + t * t * p2[0],
            (1 - t) ** 2 * p0[1] + 2 * (1 - t) * t * p1[1] + t * t * p2[1])


def stroke(im, path, width, color, n=200):
    """Fills pixels within width(t)/2 of the sampled path; color(t, side, x, y) gets side = signed offset."""
    pts = [path(i / n) for i in range(n + 1)]
    px = im.load()
    for y in range(16):
        for x in range(16):
            cx, cy = x + 0.5, y + 0.5
            best, bt, bs = 99, 0, 0
            for i in range(n):
                (ax, ay), (bx, by) = pts[i], pts[i + 1]
                dx, dy = bx - ax, by - ay
                l2 = dx * dx + dy * dy or 1e-9
                u = max(0, min(1, ((cx - ax) * dx + (cy - ay) * dy) / l2))
                qx, qy = ax + u * dx, ay + u * dy
                d = math.hypot(cx - qx, cy - qy)
                if d < best:
                    best, bt = d, (i + u) / n
                    bs = (dx * (cy - ay) - dy * (cx - ax)) / math.sqrt(l2)
            if best <= width(bt) / 2:
                c = color(bt, bs, x, y)
                if c:
                    px[x, y] = c + (255,)


def rod(im, a, b, wrap=(0.12, 0.38)):
    """A steel rod handle from a (bottom) to b, with a violet grip wrap."""
    def col(t, s, x, y):
        if wrap[0] <= t <= wrap[1]:
            return WRAP[0] if (x + y) % 2 else WRAP[1]
        return ROD[0] if s < -0.2 else ROD[2] if s > 0.35 else ROD[1]
    stroke(im, lambda t: (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t), lambda t: 1.9, col)


def steel_col(edge_crystal_side=None, tips=()):
    def col(t, s, x, y):
        for lo, hi in tips:
            if lo <= t <= hi:
                k = min(t - lo, hi - t) / max(1e-6, hi - lo)
                return CRYS[1] if s < -0.3 else CRYS[2] if k < 0.35 or s < 0.4 else CRYS[3]
        if edge_crystal_side is not None and s * edge_crystal_side > 0.55:
            return CRYS[2] if (x + y) % 3 else CRYS[1]
        return STEEL[0] if s < -0.75 else STEEL[1] if s < -0.1 else STEEL[2] if s < 0.5 else STEEL[3]
    return col


def gem(im, x, y):
    px = im.load()
    for (dx, dy), c in (((0, 0), CRYS[1]), ((1, 0), CRYS[2]), ((0, 1), CRYS[2]), ((1, 1), CRYS[3])):
        px[x + dx, y + dy] = c + (255,)
    px[x, y] = CRYS[0] + (255,)


def pickaxe():
    im = Image.new("RGBA", (16, 16))
    rod(im, (1.6, 14.4), (9.5, 6.5))
    stroke(im, lambda t: bez((2.6, 4.2), (10.2, -1.6), (11.8, 13.4), t),
           lambda t: 1.4 + 1.3 * math.sin(math.pi * t), steel_col(tips=((0.0, 0.2), (0.8, 1.0))))
    gem(im, 8, 3)
    return outline(im)


def axe():
    im = Image.new("RGBA", (16, 16))
    rod(im, (1.6, 14.4), (11.5, 4.5))
    px = im.load()
    # the axe head: a broad bit on the upper left of the shaft, crystal along the cutting edge
    for y in range(16):
        for x in range(16):
            u, v = (x + 0.5) - 10.0, (y + 0.5) - 6.0         # around the eye of the axe
            a, b = (u - v) * 0.7071, (u + v) * 0.7071        # a along the shaft, b across (b < 0: blade side)
            if -3.6 <= a <= 3.2 and -6.2 <= b <= 1.2 and abs(a) <= 1.5 + (-b) * 0.5:
                edge = b < -4.9 + abs(a) * 0.3
                if edge:
                    c = CRYS[1] if a < -1 else CRYS[2] if a < 1.2 else CRYS[3]
                else:
                    c = STEEL[0] if a < -1.6 else STEEL[1] if a < 0.2 else STEEL[2] if a < 1.6 else STEEL[3]
                px[x, y] = c + (255,)
    gem(im, 10, 5)
    return outline(im)


def shovel():
    im = Image.new("RGBA", (16, 16))
    rod(im, (1.6, 14.4), (8.8, 7.2), wrap=(0.1, 0.34))
    px = im.load()
    for y in range(16):
        for x in range(16):
            u, v = (x + 0.5) - 11.0, (y + 0.5) - 5.0
            a, b = (u - v) * 0.7071, (u + v) * 0.7071        # a along the shaft (tip at +a)
            w = 2.6 - max(0, a - 1.2) * 1.1
            if -2.6 <= a <= 3.6 and abs(b) <= w:
                if a > 1.8 and abs(b) < w - 0.0 and a > 3.6 - (w - abs(b)) * 0.9:
                    c = CRYS[2]
                elif a > 2.3:
                    c = CRYS[1] if b < 0 else CRYS[2]
                else:
                    c = STEEL[0] if b < -1.4 else STEEL[1] if b < 0.2 else STEEL[2] if b < 1.5 else STEEL[3]
                px[x, y] = c + (255,)
    gem(im, 9, 6)
    return outline(im)


def hoe():
    im = Image.new("RGBA", (16, 16))
    rod(im, (1.6, 14.4), (10.6, 5.4))
    stroke(im, lambda t: bez((9.6, 4.0), (12.0, 1.2), (4.2, 1.6), t),
           lambda t: 2.4 - 0.9 * t, steel_col(tips=((0.72, 1.0),)))
    gem(im, 10, 3)
    return outline(im)


def sword():
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    # blade from the guard (4.6,11.4) to the tip (14.2,1.8): steel core, crystal edge on the lower right
    stroke(im, lambda t: (4.8 + 9.2 * t, 11.2 - 9.2 * t), lambda t: 2.9 - 1.3 * max(0, t - 0.75) * 4 * 0.5,
           lambda t, s, x, y: (CRYS[0] if t > 0.92 else CRYS[1] if s > 0.45 and t > 0.1 else CRYS[2] if s > 0.45
                               else STEEL[0] if s < -0.45 else STEEL[1] if s < 0.05 else STEEL[2]))
    # cross guard
    stroke(im, lambda t: (2.4 + 5.6 * t, 8.6 + 5.6 * t), lambda t: 1.6,
           lambda t, s, x, y: CRYS[2] if t < 0.18 or t > 0.82 else STEEL[2] if s > 0 else STEEL[1])
    rod(im, (1.2, 14.8), (4.2, 11.8), wrap=(0.0, 0.8))
    px[1, 14] = CRYS[2] + (255,)
    px[2, 14] = CRYS[3] + (255,)
    px[1, 13] = CRYS[1] + (255,)
    return outline(im)


def steel_rod():
    im = Image.new("RGBA", (16, 16))
    rod(im, (2.6, 13.4), (13.4, 2.6), wrap=(-1, -1))
    px = im.load()
    for x, y in ((3, 12), (12, 3)):
        px[x, y] = STEEL[0] + (255,)
    return outline(im)


def _sym(rows, pal):
    im = Image.new("RGBA", (16, 16))
    px = im.load()
    for j, half in enumerate(rows):
        row = half + half[::-1]
        for i, ch in enumerate(row):
            if ch != ".":
                c = pal[ch]
                if i >= 8 and ch in "ABC":      # the right half is in shadow
                    c = pal[{"A": "B", "B": "C", "C": "D"}[ch]]
                px[i, j] = c + (255,)
    return outline(im)


ARMOR_PAL = {"A": STEEL[0], "B": STEEL[1], "C": STEEL[2], "D": STEEL[3], "E": STEEL[4],
             "g": CRYS[0], "G": CRYS[1], "H": CRYS[2], "J": CRYS[3]}


def helmet():
    return _sym([
        "........",
        "........",
        "...BBBBB",
        "..ABBBHG",
        ".ABBCCHH",
        ".ABCDDDD",
        ".AC.....",
        ".HC.....",
        ".JD.....",
        "........",
        "........", "........", "........", "........", "........", "........"], ARMOR_PAL)


def chestplate():
    return _sym([
        "........",
        ".BB...BB",
        "ABBB.BBG",
        "ABBBBBGH",
        "ABDABBHH",
        ".D.ABBBG",
        "...ABBBB",
        "...ABCHH",
        "...ABBBG",
        "...ABBBB",
        "...ACCCH",
        "...ADDDD",
        "........", "........", "........", "........"], ARMOR_PAL)


def leggings():
    return _sym([
        "........",
        "..AHHHHH",
        "..ABBBBB",
        "..ABBCCD",
        "..ABBC..",
        "..ABGC..",
        "..ABHC..",
        "..ABBC..",
        "..ABBC..",
        "..ABBC..",
        "..AHHD..",
        "..DDDD..",
        "........", "........", "........", "........"], ARMOR_PAL)


def boots():
    return _sym([
        "........", "........", "........",
        ".AHHH...",
        ".ABBC...",
        ".ABCC...",
        ".ABGC...",
        ".ABHC...",
        ".ABBC...",
        "AABBCC..",
        "ABBBCD..",
        "HJHHHD..",
        "DDDDDD..",
        "........", "........", "........"], ARMOR_PAL)


# ------------------------------------------------------------- armour worn on the body (vanilla 64x32 layouts)
def box(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + d + w + d, v + d, w, h)}


def plate(x, y, w, h, face, accent=None):
    """Blued steel plate shading: lit top/left, darker bottom/right, riveted rim."""
    if accent and accent(x, y, w, h):
        return CRYS[2] if (x + y) % 2 else CRYS[1]
    i = {"front": 2, "top": 1, "right": 3, "left": 3, "back": 2, "bottom": 4}[face]
    band = y % 6
    if face != "top" and band == 5 and y < h - 1:
        i += 1                                  # seam between plates
    elif face != "top" and band == 0 and face == "front":
        i -= 1                                  # lit upper rim of each plate
    if face == "front" and x == 0:
        i -= 1
    if face == "front" and x == w - 1:
        i += 1
    if face == "front" and y == 1 and x in (0, w - 1) and h > 6:
        return STEEL[0]                         # rivets
    return STEEL[max(0, min(4, i))]


def paint(im, rect, face, accent=None, skip=None):
    x0, y0, w, h = rect
    px = im.load()
    for y in range(h):
        for x in range(w):
            if skip and skip(x, y, w, h):
                continue
            px[x0 + x, y0 + y] = plate(x, y, w, h, face, accent) + (255,)


def humanoid_layer():
    im = Image.new("RGBA", (64, 32))
    head = box(0, 0, 8, 8, 8)
    for f, r in head.items():
        if f == "bottom":
            continue
        if f == "front":
            paint(im, r, f, accent=lambda x, y, w, h: y == 1 and 2 <= x <= 5,
                  skip=lambda x, y, w, h: 2 <= y <= 6 and 1 <= x <= 6 and not (y <= 4 and x in (3, 4)))
        elif f in ("right", "left"):
            paint(im, r, f, accent=lambda x, y, w, h: y == 3 and 2 <= x <= 5, skip=lambda x, y, w, h: y >= 6 and x <= 2)
        else:
            paint(im, r, f, accent=lambda x, y, w, h: (f == "top" and 3 <= x <= 4) or (f == "back" and y == 1 and 2 <= x <= 5))
    body = box(16, 16, 8, 12, 4)
    for f, r in body.items():
        if f == "front":
            paint(im, r, f, accent=lambda x, y, w, h: (y in (2, 3) and 3 <= x <= 4) or (y == 8 and 1 <= x <= 6))
        else:
            paint(im, r, f, accent=lambda x, y, w, h: f == "back" and 4 <= y <= 5 and 3 <= x <= 4,
                  skip=lambda x, y, w, h: f in ("right", "left") and y >= 10)
    arm = box(40, 16, 4, 12, 4)
    for f, r in arm.items():
        paint(im, r, f, accent=lambda x, y, w, h: f in ("front", "right", "back", "left") and y == 3,
              skip=lambda x, y, w, h: f != "top" and y >= 9)
    leg = box(0, 16, 4, 12, 4)       # boots
    for f, r in leg.items():
        paint(im, r, f, accent=lambda x, y, w, h: f in ("front", "right", "left", "back") and y == 7,
              skip=lambda x, y, w, h: f in ("front", "right", "left", "back") and y < 7 or f == "top")
    return im


def leggings_layer():
    im = Image.new("RGBA", (64, 32))
    body = box(16, 16, 8, 12, 4)
    for f, r in body.items():
        if f in ("top",):
            continue
        paint(im, r, f, accent=lambda x, y, w, h: y == 8 and f == "front" and 3 <= x <= 4,
              skip=lambda x, y, w, h: y < 7)
    leg = box(0, 16, 4, 12, 4)
    for f, r in leg.items():
        if f == "top":
            continue
        paint(im, r, f, accent=lambda x, y, w, h: f == "front" and y == 4 and 1 <= x <= 2,
              skip=lambda x, y, w, h: y > 9)
    return im


def run():
    for name, fn in (("steel_rod", steel_rod), ("shard_pickaxe", pickaxe), ("shard_axe", axe), ("shard_shovel", shovel),
                     ("shard_hoe", hoe), ("shard_sword", sword), ("shard_helmet", helmet), ("shard_chestplate", chestplate),
                     ("shard_leggings", leggings), ("shard_boots", boots)):
        save(fn(), f"item/{name}.png")
    save(humanoid_layer(), "entity/equipment/humanoid/shard.png")
    save(leggings_layer(), "entity/equipment/humanoid_leggings/shard.png")
    eq = os.path.join(OUT, "..", "equipment", "shard.json")
    os.makedirs(os.path.dirname(eq), exist_ok=True)
    with open(eq, "w", encoding="utf-8") as f:
        f.write('{\n  "layers": {\n    "humanoid": [{"texture": "hearthholm:shard"}],\n'
                '    "humanoid_leggings": [{"texture": "hearthholm:shard"}]\n  }\n}\n')


if __name__ == "__main__":
    run()
