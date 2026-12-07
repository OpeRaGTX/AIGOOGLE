"""W1 art (Claude): the crop duster and ballista entity skins (UV boxes match client/render/CropDusterModel and BallistaModel),
the research table and searchlight block textures, item sprites for the crop duster and the ballista, and the engineer's
profession layer (brass goggles pushed up on the forehead, a tool belt, a pencil in the breast pocket).
Original pixel art. Run: python tools/gen_w1_tex.py"""
import os
import random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")

GREEN = [(40, 64, 36), (56, 86, 46), (72, 108, 58), (94, 134, 72), (122, 160, 92)]
CREAM = [(150, 134, 92), (178, 162, 114), (204, 188, 136), (226, 212, 160), (242, 232, 190)]
RED = [(96, 24, 22), (136, 36, 30), (176, 52, 40), (210, 82, 62)]
IRON = [(40, 42, 48), (66, 68, 76), (96, 98, 106), (130, 132, 140), (170, 172, 178), (210, 212, 216)]
TIRE = [(22, 22, 24), (36, 36, 40), (54, 54, 58)]
WOOD = [(70, 46, 26), (96, 64, 36), (124, 86, 50), (150, 108, 66), (172, 130, 84)]
DARKWOOD = [(44, 30, 20), (62, 42, 26), (80, 56, 34), (100, 72, 44)]
BRASS = [(110, 80, 30), (160, 120, 44), (204, 162, 70), (236, 204, 110)]
GLASS = [(96, 140, 160), (140, 186, 204), (190, 222, 232)]
BLUEPRINT = [(30, 60, 120), (42, 80, 150), (58, 100, 176)]
LINE = (196, 220, 248)
LEATHER = [(58, 34, 18), (84, 52, 28), (112, 72, 40)]


def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (a,))


def faces(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def box(im, u, v, w, h, d, paint):
    for name, (x0, y0, fw, fh) in faces(u, v, w, h, d).items():
        for y in range(fh):
            for x in range(fw):
                c = paint(name, x, y, fw, fh)
                if c is not None:
                    put(im, x0 + x, y0 + y, c)


def n(rnd, pal, base, spread=(-1, 0, 0, 0, 1)):
    return pal[max(0, min(len(pal) - 1, base + rnd.choice(spread)))]


def save(im, rel):
    p = os.path.join(ROOT, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)
    print("wrote", rel)


# ---- crop duster (128x128) ---------------------------------------------------------------------------------------------
def crop_duster():
    rnd = random.Random(11)
    im = Image.new("RGBA", (128, 128), (0, 0, 0, 0))

    def fuselage(face, x, y, fw, fh):
        if face in ("right", "left"):   # 30 long x 10 high: green with a cream cheat line and rivet seams
            if y == fh - 1:
                return GREEN[0]
            if y in (3, 4):
                return CREAM[3] if y == 3 else CREAM[2]
            if x % 6 == 5 and y not in (3, 4):
                return GREEN[3]
            if y == 0:
                return GREEN[3]
            return n(rnd, GREEN, 2)
        if face == "top":   # 10 wide x 30 deep: two open cockpits with padded rims
            for r0, r1 in ((7, 15), (19, 26)):
                if r0 <= y <= r1 and 2 <= x <= 7:
                    if y in (r0, r1) or x in (2, 7):
                        return LEATHER[2]
                    return (26, 20, 16) if (x + y) % 3 else (36, 28, 22)
            return GREEN[3] if x in (0, fw - 1) else n(rnd, GREEN, 2)
        if face == "bottom":
            return n(rnd, GREEN, 1)
        return GREEN[1]

    box(im, 0, 0, 10, 10, 30, fuselage)

    def boom(face, x, y, fw, fh):
        if face in ("right", "left"):
            if y == 2:
                return CREAM[3]
            if y == fh - 1:
                return GREEN[0]
            return n(rnd, GREEN, 2)
        return n(rnd, GREEN, 2 if face == "top" else 1)

    box(im, 0, 40, 6, 7, 14, boom)

    def cowling(face, x, y, fw, fh):
        if face == "front":   # radial engine: dark disc with seven cylinder heads
            cx, cy = (fw - 1) / 2, (fh - 1) / 2
            r = ((x - cx) ** 2 + (y - cy) ** 2) ** 0.5
            if r > 5.6:
                return RED[1]
            if r < 1.6:
                return IRON[1]
            import math
            a = math.atan2(y - cy, x - cx)
            k = (a / (2 * math.pi) * 7) % 1
            if 3 <= r <= 5 and (k < 0.35):
                return IRON[3] if r < 4 else IRON[2]
            return IRON[0]
        if face == "back":
            return RED[0]
        return RED[2] if (y + x) % 5 else RED[3]

    box(im, 80, 0, 12, 12, 4, cowling)

    def wing(face, x, y, fw, fh, span):
        if face in ("top", "bottom"):
            base = 3 if face == "top" else 1
            if x < 3:
                return GREEN[3] if face == "top" else GREEN[2]   # green wing tips
            if y == 0 or y == fh - 1:
                return CREAM[base - 1]
            if x % 5 == 0:
                return CREAM[base - 1]   # ribs
            return n(rnd, CREAM, base)
        return CREAM[1] if face != "right" else GREEN[2]

    box(im, 0, 64, 28, 2, 12, lambda f, x, y, fw, fh: wing(f, x, y, fw, fh, 28))
    box(im, 0, 78, 24, 2, 10, lambda f, x, y, fw, fh: wing(f, x, y, fw, fh, 24))

    def strut(face, x, y, fw, fh):
        return IRON[2] if y % 4 else IRON[3]

    box(im, 112, 0, 1, 14, 1, strut)

    def leg(face, x, y, fw, fh):
        return IRON[1]

    box(im, 116, 0, 1, 5, 1, leg)

    def stab(face, x, y, fw, fh):
        if face in ("top", "bottom"):
            return GREEN[3] if (x < 2 or x >= fw - 2) else n(rnd, CREAM, 3 if face == "top" else 1)
        return CREAM[1]

    box(im, 40, 40, 20, 1, 6, stab)

    def fin(face, x, y, fw, fh):
        if face in ("right", "left"):
            if y < 2:
                return RED[2]
            if y == 2:
                return CREAM[3]
            return n(rnd, GREEN, 2)
        return RED[2] if y < 2 else GREEN[2]

    box(im, 92, 40, 1, 9, 7, fin)

    def wheel(face, x, y, fw, fh):
        if face in ("right", "left"):   # 5x5 side: tyre ring, spoked hub
            if 1 <= x <= 3 and 1 <= y <= 3:
                return IRON[4] if (x, y) == (2, 2) else IRON[2]
            return TIRE[1]
        return TIRE[0] if y % 2 else TIRE[2]

    box(im, 108, 40, 2, 5, 5, wheel)

    def screen(face, x, y, fw, fh):
        if face == "front" or face == "back":
            if x in (0, fw - 1) or y == fh - 1:
                return IRON[1]
            return GLASS[2] if (x + y) % 4 == 0 else GLASS[1]
        return IRON[1]

    box(im, 80, 16, 8, 3, 1, screen)

    def blade(face, x, y, fw, fh):
        if y < 2 or y >= fh - 2:
            return RED[2]
        return WOOD[3] if (y % 3) else WOOD[2]

    box(im, 100, 16, 2, 20, 1, blade)

    def hub(face, x, y, fw, fh):
        return IRON[4] if face == "front" else IRON[3]

    box(im, 108, 16, 3, 3, 2, hub)
    save(im, "entity/crop_duster.png")


# ---- ballista (128x64) -------------------------------------------------------------------------------------------------
def ballista():
    rnd = random.Random(12)
    im = Image.new("RGBA", (128, 64), (0, 0, 0, 0))

    def wood(face, x, y, fw, fh):
        c = n(rnd, WOOD, 2)
        if face in ("right", "left", "front", "back") and y % 5 == 4:
            c = WOOD[1]
        return c

    def post(face, x, y, fw, fh):
        if face in ("right", "left", "front", "back") and y in (0, 1):
            return IRON[2]   # iron collar under the turntable
        return wood(face, x, y, fw, fh)

    box(im, 0, 0, 4, 10, 4, post)
    box(im, 0, 14, 16, 2, 3, lambda f, x, y, fw, fh: IRON[2] if f in ("right", "left") else n(rnd, DARKWOOD, 2))
    box(im, 0, 19, 3, 2, 16, lambda f, x, y, fw, fh: IRON[2] if f in ("front", "back") else n(rnd, DARKWOOD, 2))

    def turntable(face, x, y, fw, fh):
        if face == "top":
            return IRON[3] if (x in (0, fw - 1) or y in (0, fh - 1)) else IRON[2]
        return IRON[1] if x % 2 else IRON[2]

    box(im, 72, 8, 8, 2, 8, turntable)
    box(im, 72, 0, 5, 2, 5, lambda f, x, y, fw, fh: LEATHER[2] if f == "top" else n(rnd, WOOD, 2))
    box(im, 92, 0, 2, 5, 2, lambda f, x, y, fw, fh: n(rnd, WOOD, 1))

    def stock(face, x, y, fw, fh):
        if face == "top":   # the bolt groove down the middle
            return DARKWOOD[0] if x == 1 else n(rnd, WOOD, 3)
        if face in ("right", "left") and (x % 7 == 3):
            return IRON[3]   # iron bands
        return n(rnd, WOOD, 2)

    box(im, 0, 37, 3, 3, 22, stock)

    def arm(face, x, y, fw, fh):
        if face in ("front", "back", "top", "bottom") and x < 2:
            return IRON[3]   # iron tips at the outer end
        return n(rnd, DARKWOOD, 2) if face != "top" else n(rnd, DARKWOOD, 3)

    box(im, 40, 0, 12, 2, 2, arm)
    box(im, 0, 62, 24, 1, 1, lambda f, x, y, fw, fh: (222, 210, 176) if x % 3 else (196, 184, 150))

    def bolt(face, x, y, fw, fh):
        # 1 x 1 x 14: the front (z-) end carries the iron head, the back the fletching
        if face in ("right", "left", "top", "bottom"):
            if x < 3 if face in ("right", "left") else y < 3:
                return IRON[4]
            if x >= fw - 3 if face in ("right", "left") else y >= fh - 3:
                return RED[2]
            return WOOD[4]
        return IRON[4] if face == "front" else RED[2]

    box(im, 40, 6, 1, 1, 14, bolt)
    box(im, 100, 0, 5, 2, 2, lambda f, x, y, fw, fh: IRON[3] if f == "right" or f == "left" else IRON[2])
    save(im, "entity/ballista.png")


# ---- blocks (16x16) ------------------------------------------------------------------------------------------------------
def block_textures():
    rnd = random.Random(13)
    # research table: wooden top with a blueprint sheet on the drafting board
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = BLUEPRINT[1] if (x + y) % 7 else BLUEPRINT[2]
            if x in (0, 15) or y in (0, 15):
                c = BLUEPRINT[0]
            put(im, x, y, c)
    for x in range(3, 13):   # a biplane drawing: wings, fuselage, struts and a dimension line
        put(im, x, 4, LINE)
        put(im, x, 10, LINE)
    for y in range(3, 12):
        put(im, 8, y, LINE)
    for x in range(5, 12):
        put(im, x, 7, LINE)
    for y in (5, 6, 8, 9):
        put(im, 4, y, LINE)
        put(im, 12, y, LINE)
    for x in range(2, 14, 2):
        put(im, x, 13, (150, 180, 220))
    put(im, 13, 2, (240, 240, 250))
    put(im, 14, 2, (240, 240, 250))
    save(im, "block/research_table_board.png")

    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = n(rnd, WOOD, 3)
            if y % 4 == 3:
                c = WOOD[1]
            put(im, x, y, c)
    save(im, "block/research_table_wood.png")

    im = Image.new("RGBA", (16, 16))   # front: two drawers with brass pulls under the top
    for y in range(16):
        for x in range(16):
            c = n(rnd, WOOD, 2)
            if x in (0, 15) or y in (0, 15) or x == 8:
                c = DARKWOOD[1]
            put(im, x, y, c)
    for x0 in (3, 11):
        put(im, x0, 7, BRASS[3])
        put(im, x0 + 1, 7, BRASS[2])
    save(im, "block/research_table_front.png")

    # searchlight: riveted iron, the glowing lens and the iron base
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            c = n(rnd, IRON, 2)
            if y in (1, 14) and x % 3 == 1:
                c = IRON[4]
            if y in (0, 15):
                c = IRON[1]
            put(im, x, y, c)
    save(im, "block/searchlight_body.png")
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            r = ((x - 7.5) ** 2 + (y - 7.5) ** 2) ** 0.5
            c = (255, 252, 230) if r < 3 else (255, 236, 160) if r < 5 else (246, 206, 110) if r < 7 else BRASS[2]
            if r >= 7.2:
                c = BRASS[1]
            put(im, x, y, c)
    save(im, "block/searchlight_lens.png")
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            put(im, x, y, n(rnd, IRON, 1) if (x + y) % 5 else IRON[3])
    save(im, "block/searchlight_base.png")


# ---- items (16x16) -----------------------------------------------------------------------------------------------------
def items():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    O = (24, 20, 18)

    def row(y, x0, x1, c):
        for x in range(x0, x1 + 1):
            put(im, x, y, c)

    # crop duster, side view, nose to the left
    row(4, 3, 11, CREAM[3]); row(5, 3, 11, CREAM[1])           # upper wing
    row(11, 4, 10, CREAM[3])                                  # lower wing
    for y in (6, 7, 8, 9, 10):
        put(im, 4, y, IRON[2]); put(im, 10, y, IRON[2])        # struts
    row(7, 2, 13, GREEN[3]); row(8, 2, 13, CREAM[3]); row(9, 3, 12, GREEN[2])   # fuselage with cheat line
    row(6, 6, 8, GREEN[3]); put(im, 6, 5, GLASS[2])           # cockpit hump and windscreen
    for y in (6, 7, 8, 9, 10):
        put(im, 1, y, RED[2])                                  # cowling
    for y in range(4, 13):
        put(im, 0, y, WOOD[3] if 5 < y < 11 else RED[2])       # propeller
    for y in (4, 5, 6):
        put(im, 13, y, GREEN[3]); put(im, 14, y, RED[2] if y == 4 else GREEN[2])   # fin
    row(8, 13, 15, CREAM[2])                                   # stabiliser
    put(im, 5, 12, TIRE[0]); put(im, 5, 13, TIRE[1]); put(im, 6, 12, TIRE[1]); put(im, 6, 13, TIRE[0])   # wheel
    put(im, 14, 10, IRON[1])                                   # tail skid
    save(im, "item/crop_duster.png")

    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    # ballista, three-quarter view: bow across, long stock pointing up-right, tripod
    for i in range(10):
        put(im, 3 + i, 11 - i, WOOD[3] if i % 3 else IRON[3])                  # stock
    for i in range(6):
        put(im, 2 + i, 4 + i // 2, DARKWOOD[2]); put(im, 8 + i // 2, 10 - i // 3 + 1, DARKWOOD[2])
    for i in range(7):
        put(im, 3 + i, 5 + i, (222, 210, 176))                                 # string
    put(im, 12, 1, IRON[4]); put(im, 13, 1, IRON[4]); put(im, 13, 2, IRON[3])  # bolt head
    for y in range(11, 15):
        put(im, 7, y, WOOD[2])                                                  # post
    put(im, 5, 14, WOOD[1]); put(im, 6, 14, WOOD[1]); put(im, 8, 14, WOOD[1]); put(im, 9, 14, WOOD[1])
    put(im, 6, 11, IRON[3]); put(im, 7, 11, IRON[3]); put(im, 8, 11, IRON[3])  # turntable
    save(im, "item/ballista.png")


# ---- engineer profession layer (64x64 skin overlay) ----------------------------------------------------------------------
def engineer_layer():
    im = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
    strap = LEATHER[1]
    # goggle strap all round the hat layer at forehead height (hat layer side rows start at y=8)
    for x in range(32, 64):
        put(im, x, 9, strap)
    # two brass-rimmed lenses on the front of the hat layer (front face x 40..47, y 8..15)
    for lx in (40, 44):
        for dx in range(4):
            for dy in range(3):
                edge = dx in (0, 3) or dy in (0, 2)
                put(im, lx + dx, 8 + dy, BRASS[2] if edge else GLASS[2] if (dx + dy) % 2 else GLASS[1])
    # tool belt on the jacket layer (body front x 20..27, y 36..47; sides 16..19 / 28..31; back 32..39)
    for x in range(16, 40):
        put(im, x, 44, LEATHER[1])
    put(im, 23, 44, BRASS[3]); put(im, 24, 44, BRASS[2])
    put(im, 21, 45, IRON[3]); put(im, 21, 46, IRON[2])        # a wrench hanging from the belt
    put(im, 26, 45, (90, 60, 30)); put(im, 26, 46, (90, 60, 30))   # a hammer handle
    # breast pocket with a pencil
    for x in (25, 26):
        for y in (38, 39):
            put(im, x, y, (70, 76, 92))
    put(im, 26, 37, (230, 190, 60))
    save(im, "entity/settler/profession/engineer_wide.png")
    save(im, "entity/settler/profession/engineer_slim.png")


if __name__ == "__main__":
    crop_duster()
    ballista()
    block_textures()
    items()
    engineer_layer()
