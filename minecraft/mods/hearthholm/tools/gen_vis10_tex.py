#!/usr/bin/env python3
"""Wave VIS10: hand-drawn 32x32 masters of the old furniture, racks, stakes and marker signs, and new 8x8 particles.
Block masters go to tools/tex32/block/ (hd_tex.py copies them as they are) and to the assets; particles straight to
the assets (they replace the gen_ambience_tex.py frames of the same names).
    python3 tools/gen_vis10_tex.py [name ...]      then look at tools/tex32/_vis10_sheet.png"""
import os, sys, random
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", ".claude", "skills", "pixel-art-studio", "scripts"))
from pixelstudio import Sprite
from PIL import Image, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT32 = os.path.join(HERE, "tex32", "block")
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures")

# light from the top left; shadows cooler and deeper, highlights warmer
OAK = ["#2c1a10", "#4a2d1a", "#6a4226", "#8a5a33", "#a87443", "#c48f58", "#ddb077"]
WALNUT = ["#1b110b", "#2e1c12", "#43291a", "#5a3823", "#73492d", "#8d5d3a", "#a97a50"]
PALE = ["#4f3720", "#7a5834", "#9c7647", "#bb9460", "#d3ae76", "#e6c892", "#f5e2b4"]
IRON = ["#1f2129", "#363a47", "#565c6e", "#80889a", "#bcc3d1", "#eef2f8"]
BRASS = ["#4a2c0c", "#7d5216", "#b98427", "#e3b543", "#fde58a"]
RED = ["#33090f", "#661420", "#9c2230", "#cf3c43", "#f07a6c"]
GREEN = ["#14301a", "#215228", "#327a38", "#4fa64c", "#8fd071"]
BLUE = ["#121f3d", "#1f3a6e", "#2f5ea6", "#4f8bd6", "#9cc6f2"]
STONE = ["#25252c", "#3f3f48", "#5e5e68", "#85858f", "#b0b0b8", "#dcdce2"]
STRAW = ["#5a3d10", "#8a6418", "#bd8f24", "#e2bb3c", "#f7e083"]
ROPE = ["#3e2b14", "#6b4c26", "#957040", "#bf9a62", "#e0c48e"]


def sprite():
    return Sprite(32, 32)


# ---------------------------------------------------------------- building blocks

def boards(s, x0, y0, x1, y1, pal, n=4, horiz=True, seed=1, nails=False, joints=True, knots=True):
    """Planks inside the box: per-board tone, a dark seam and a warm lit edge, grain streaks, butt joints, knots."""
    rng = random.Random(seed)
    span = (y1 - y0 + 1) if horiz else (x1 - x0 + 1)
    edges = [round(i * span / n) for i in range(n + 1)]
    for b in range(n):
        a, z = edges[b], edges[b + 1] - 1
        base = pal[3] if (b + seed) % 3 else pal[4]
        if b % 2 == 1 and rng.random() < 0.5:
            base = pal[4]
        if horiz:
            s.rect(x0, y0 + a, x1, y0 + z, base)
            s.line(x0, y0 + a, x1, y0 + a, pal[5])            # lit top edge
            s.line(x0, y0 + z, x1, y0 + z, pal[1])            # seam below
            length = x1 - x0 + 1
            for _ in range(max(2, (z - a) // 2 + 1)):         # grain
                gy = y0 + a + 1 + rng.randrange(max(1, z - a - 1))
                gx = x0 + rng.randrange(length)
                gl = rng.randrange(4, 12)
                s.line(gx, gy, min(x1, gx + gl), gy, pal[2])
                if rng.random() < 0.5:
                    hx = x0 + rng.randrange(length)
                    s.line(hx, gy, min(x1, hx + rng.randrange(2, 5)), gy, pal[5])
            if joints and length > 16 and rng.random() < 0.8:  # a butt joint somewhere along
                jx = x0 + rng.randrange(6, length - 6)
                s.line(jx, y0 + a + 1, jx, y0 + z - 1, pal[1])
                s.line(jx + 1, y0 + a + 1, jx + 1, y0 + z - 1, pal[5])
                if nails:
                    nail(s, jx - 2, y0 + a + 1 + (z - a) // 2 - 1)
                    nail(s, jx + 3, y0 + a + 1 + (z - a) // 2 - 1)
            if knots and rng.random() < 0.35 and z - a >= 4:
                kx, ky = x0 + rng.randrange(3, length - 4), y0 + a + (z - a) // 2
                s.rect(kx, ky, kx + 2, ky, pal[1]); s.px(kx + 1, ky - 1, pal[2]); s.px(kx + 1, ky + 1, pal[5])
            if nails and b % 2 == 0:   # every other board is nailed at its ends
                nail(s, x0 + 1 + (b // 2) % 2, y0 + a + 1 + (z - a) // 2 - 1)
        else:
            s.rect(x0 + a, y0, x0 + z, y1, base)
            s.line(x0 + a, y0, x0 + a, y1, pal[5])
            s.line(x0 + z, y0, x0 + z, y1, pal[1])
            length = y1 - y0 + 1
            for _ in range(max(2, (z - a) // 2 + 1)):
                gx = x0 + a + 1 + rng.randrange(max(1, z - a - 1))
                gy = y0 + rng.randrange(length)
                s.line(gx, gy, gx, min(y1, gy + rng.randrange(4, 12)), pal[2])
                if rng.random() < 0.5:
                    hy = y0 + rng.randrange(length)
                    s.line(gx, hy, gx, min(y1, hy + rng.randrange(2, 5)), pal[5])
            if knots and rng.random() < 0.35 and z - a >= 4:
                kx, ky = x0 + a + (z - a) // 2, y0 + rng.randrange(3, length - 4)
                s.rect(kx, ky, kx, ky + 2, pal[1]); s.px(kx - 1, ky + 1, pal[2]); s.px(kx + 1, ky + 1, pal[5])
            if nails:
                nail(s, x0 + a + 1 + (z - a) // 2 - 1, y0 + 1)
                nail(s, x0 + a + 1 + (z - a) // 2 - 1, y1 - 2)


def nail(s, x, y):
    s.px(x, y, IRON[3]); s.px(x + 1, y, IRON[2]); s.px(x, y + 1, IRON[2]); s.px(x + 1, y + 1, IRON[1])


def bevel(s, x0, y0, x1, y1, pal, w=2):
    """A frame: lit top/left, shaded bottom/right, dark outer line."""
    for i in range(w):
        s.line(x0 + i, y0 + i, x1 - i, y0 + i, pal[5] if i == 0 else pal[4])
        s.line(x0 + i, y0 + i, x0 + i, y1 - i, pal[5] if i == 0 else pal[4])
        s.line(x0 + i, y1 - i, x1 - i, y1 - i, pal[1] if i == 0 else pal[2])
        s.line(x1 - i, y0 + i, x1 - i, y1 - i, pal[1] if i == 0 else pal[2])
    s.rect(x0, y0, x1, y1, pal[0], fill=False)


def ring(s, cx, cy, r, c):
    s.circle(cx, cy, r, c, fill=False)


# ---------------------------------------------------------------- furniture

def table_wood():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, True, seed=3, nails=True); return s


def table_wood_dark():
    s = sprite(); boards(s, 0, 0, 31, 31, WALNUT, 4, False, seed=5, joints=False); return s


def chair_wood():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, True, seed=7); return s


def bench_wood():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 3, True, seed=11, nails=True); return s


def shelf_wood():
    s = sprite(); boards(s, 0, 0, 31, 31, WALNUT, 4, True, seed=13, nails=True); return s


def long_table_top():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, False, seed=17, nails=True); return s


def table_top():
    """The round top: boards with a turned, darker rim and a worn, lighter middle."""
    s = sprite()
    boards(s, 0, 0, 31, 31, OAK, 4, True, seed=19, joints=False)
    for y in range(32):
        for x in range(32):
            d = ((x - 15.5) ** 2 + (y - 15.5) ** 2) ** 0.5
            if 13.6 <= d < 15.2:
                s.px(x, y, OAK[2] if (x + y) % 5 else OAK[1])
            elif d >= 15.2:
                s.px(x, y, OAK[1])
            elif d < 6 and (x * 7 + y * 3) % 11 == 0:
                s.px(x, y, OAK[6])
    return s


def stool_top():
    """A sawn seat: end grain with growth rings, a crack and a lit rim."""
    s = sprite()
    s.rect(0, 0, 31, 31, OAK[4])
    for r, c in ((14, OAK[3]), (11, OAK[5]), (8, OAK[3]), (5, OAK[5]), (2, OAK[3])):
        ring(s, 15, 15, r, c)
    s.px(15, 15, OAK[2])
    s.line(16, 16, 25, 22, OAK[1]); s.line(17, 16, 26, 22, OAK[5])
    for i in range(32):
        s.px(i, 0, OAK[5]); s.px(0, i, OAK[5]); s.px(i, 31, OAK[1]); s.px(31, i, OAK[1])
    return s


def counter_top():
    s = sprite(); boards(s, 0, 0, 31, 31, WALNUT, 2, True, seed=23, joints=False)
    for x in range(2, 30, 6):
        s.px(x, 3, WALNUT[6]); s.px(x + 3, 19, WALNUT[6])   # polish glints
    return s


def counter_side():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, False, seed=29, joints=False); bevel(s, 0, 0, 31, 31, WALNUT, 3); return s


def counter_front():
    """A framed panel with a brass coin plate: the tavern counter."""
    s = sprite()
    boards(s, 0, 0, 31, 31, OAK, 4, False, seed=31, joints=False)
    bevel(s, 0, 0, 31, 31, WALNUT, 3)
    bevel(s, 7, 8, 24, 23, WALNUT, 1)
    s.circle(15, 15, 4, BRASS[1], fill=True); s.circle(15, 15, 3, BRASS[3], fill=True)
    s.circle(15, 15, 1, BRASS[2], fill=True); s.px(14, 13, BRASS[4]); s.px(13, 14, BRASS[4])
    for x, y in ((4, 4), (27, 4), (4, 27), (27, 27)):
        nail(s, x, y)
    return s


def crate(seed, pal=OAK):
    """Frame and a diagonal brace, nailed."""
    s = sprite()
    boards(s, 0, 0, 31, 31, pal, 4, True, seed=seed, joints=False, knots=False)
    for i in range(-1, 2):   # brace, top-left to bottom-right, lit on its upper side
        for t in range(4, 28):
            s.px(t + i, t, pal[4] if i < 0 else pal[3])
    for t in range(4, 28):
        s.px(t + 2, t, pal[1])
    bevel(s, 0, 0, 31, 31, pal, 4)
    for x, y in ((1, 1), (29, 1), (1, 29), (29, 29), (14, 14)):
        nail(s, x, y)
    return s


def crate_side():
    return crate(37)


def market_stall_crate():
    return crate(41, PALE)


def crate_top():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, False, seed=43, joints=False); bevel(s, 0, 0, 31, 31, OAK, 4)
    for x, y in ((1, 1), (29, 1), (1, 29), (29, 29)):
        nail(s, x, y)
    return s


def flower_box_wood():
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 3, True, seed=47, nails=True); bevel(s, 0, 0, 31, 31, WALNUT, 2); return s


def barrel_side():
    """Staves along the barrel, two iron hoops across, rivets."""
    s = sprite()
    boards(s, 0, 0, 31, 31, OAK, 6, True, seed=53, joints=False, knots=False)
    for hx in (5, 24):
        s.rect(hx, 0, hx + 2, 31, IRON[2])
        s.line(hx, 0, hx, 31, IRON[4]); s.line(hx + 2, 0, hx + 2, 31, IRON[1])
        for y in range(2, 32, 6):
            s.px(hx + 1, y, IRON[5]); s.px(hx + 1, y + 1, IRON[1])
    return s


def barrel_end():
    """The lid: boards across a round end, an iron rim, a bung."""
    s = sprite()
    s.rect(0, 0, 31, 31, IRON[1])
    boards(s, 2, 2, 29, 29, OAK, 4, False, seed=59, joints=False, knots=False)
    for y in range(32):
        for x in range(32):
            d = ((x - 15.5) ** 2 + (y - 15.5) ** 2) ** 0.5
            if 13.5 <= d < 15.5:
                s.px(x, y, IRON[3] if (x < 16 and y < 16) else IRON[2])
            elif d >= 15.5:
                s.px(x, y, IRON[0])
    s.circle(21, 15, 2, WALNUT[1], fill=True); s.circle(21, 15, 1, WALNUT[3], fill=True); s.px(20, 14, WALNUT[5])
    return s


# ---------------------------------------------------------------- the weapon rack

def weapon_rack_bar():
    s = sprite(); boards(s, 0, 0, 31, 31, WALNUT, 8, True, seed=61, joints=False, knots=False); return s


def weapon_rack_side():
    s = sprite(); boards(s, 0, 0, 31, 31, WALNUT, 4, False, seed=67, joints=False); return s


def weapon_rack_front():
    """The back board with a sword, an axe and a spear hung on pegs: outlined, lit from the top left."""
    s = sprite()
    boards(s, 0, 0, 31, 31, WALNUT, 4, False, seed=71, joints=False, knots=False)
    for y in (6, 22):   # the two cross bars and their pegs (the real bars sit in front of these rows)
        s.rect(0, y, 31, y + 3, WALNUT[4]); s.line(0, y, 31, y, WALNUT[6]); s.line(0, y + 3, 31, y + 3, WALNUT[0])
    # sword, point up
    s.rect(5, 2, 7, 22, IRON[0]); s.rect(6, 3, 6, 21, IRON[4]); s.px(6, 2, IRON[5])
    s.line(7, 4, 7, 21, IRON[3])
    s.rect(3, 22, 9, 23, BRASS[1]); s.line(3, 22, 9, 22, BRASS[3])
    s.rect(5, 24, 7, 28, WALNUT[0]); s.rect(6, 24, 6, 28, RED[2]); s.rect(5, 29, 7, 30, BRASS[2]); s.px(5, 29, BRASS[4])
    # axe
    s.rect(15, 4, 16, 29, WALNUT[0]); s.line(15, 5, 15, 28, OAK[5]); s.line(16, 5, 16, 28, OAK[3])
    s.polygon([(17, 4), (23, 2), (24, 3), (24, 12), (23, 13), (17, 11)], IRON[0])
    s.polygon([(17, 5), (22, 3), (23, 4), (23, 11), (22, 12), (17, 10)], IRON[3])
    s.line(23, 4, 23, 11, IRON[5]); s.line(18, 6, 21, 5, IRON[4]); s.rect(17, 9, 21, 10, IRON[2])
    # spear
    s.rect(26, 9, 27, 30, WALNUT[0]); s.line(26, 10, 26, 30, OAK[5]); s.line(27, 10, 27, 30, OAK[3])
    s.polygon([(26, 1), (24, 6), (26, 9), (27, 9), (29, 6), (27, 1)], IRON[0])
    s.polygon([(26, 2), (25, 6), (26, 8), (27, 8), (28, 6), (27, 2)], IRON[3])
    s.line(26, 3, 26, 7, IRON[5]); s.rect(25, 9, 28, 10, ROPE[2]); s.line(25, 9, 28, 9, ROPE[4])
    return s


# ---------------------------------------------------------------- stakes and marker signs

def boundary_stake():
    """Atlas (16-unit UVs x2): post x0-7 y6-31, its cap x0-5 y0-3, end grain x8-13 y0-5, rope band x16-23 y16-17,
    pennant x16-27 y0-7."""
    s = sprite()
    boards(s, 0, 6, 7, 31, PALE, 2, False, seed=73, joints=False, knots=False)   # the post
    for y in range(8, 32, 5):
        s.px(1 + (y % 3), y, PALE[1])                                              # axe nicks
    s.rect(0, 0, 5, 3, PALE[3]); s.line(0, 0, 5, 0, PALE[6]); s.line(0, 3, 5, 3, PALE[1])   # cap
    s.rect(8, 0, 13, 5, PALE[4]); ring(s, 10, 2, 2, PALE[2]); s.px(10, 2, PALE[1])            # end grain
    s.rect(16, 16, 23, 17, ROPE[2])
    for x in range(16, 24):
        s.px(x, 16 + (x % 2), ROPE[4]); s.px(x, 17 - (x % 2), ROPE[1])                    # twisted rope
    # pennant: crimson with a gold edge and a forked tail, light at the pole side
    s.rect(16, 0, 27, 7, RED[2])
    s.line(16, 0, 27, 0, RED[3]); s.line(16, 1, 25, 1, RED[4])
    s.line(16, 7, 27, 7, RED[1]); s.line(16, 6, 27, 6, RED[1])
    for y in range(8):
        s.px(16, y, BRASS[3])
    s.px(26, 3, None); s.px(27, 3, None); s.px(27, 2, None); s.px(27, 4, None)   # fork
    s.rect(19, 2, 21, 4, BRASS[3]); s.px(19, 2, BRASS[4]); s.px(21, 4, BRASS[1])  # a gold token
    return s


def marker_post():
    """The post of every work marker (centre x14-17 used) and the sign's edges (row 0, column 0)."""
    s = sprite(); boards(s, 0, 0, 31, 31, OAK, 4, False, seed=79, joints=False, knots=False)
    s.rect(14, 0, 17, 31, OAK[3]); s.line(14, 0, 14, 31, OAK[5]); s.line(15, 0, 15, 31, OAK[4]); s.line(17, 0, 17, 31, OAK[1])
    for y in range(3, 32, 7):
        s.px(16, y, OAK[2]); s.px(15, y + 2, OAK[6])
    return s


def sign_board(seed=83):
    """A pale board for the sign area (rows 4-27): two planks, a dark rim, nails at the corners."""
    s = sprite()
    boards(s, 0, 0, 31, 31, PALE, 2, True, seed=seed, joints=False, knots=False)
    bevel(s, 0, 4, 31, 27, OAK, 2)
    s.rect(0, 0, 31, 3, OAK[3]); s.rect(0, 28, 31, 31, OAK[3])
    for x, y in ((2, 6), (28, 6), (2, 24), (28, 24)):
        nail(s, x, y)
    return s


def construction_sign():
    s = sign_board(89)
    # a hammer, crossed with a saw, above a hazard band
    s.rect(7, 18, 24, 21, STRAW[3])
    for x in range(7, 25):
        if (x // 2) % 2 == 0:
            s.line(x, 18, x, 21, IRON[0])
    s.rect(7, 18, 24, 21, OAK[0], fill=False)
    s.line(10, 16, 18, 8, WALNUT[0]); s.line(11, 16, 19, 8, OAK[5]); s.line(11, 17, 19, 9, OAK[2])   # handle
    s.polygon([(16, 6), (20, 6), (23, 9), (21, 11), (18, 8), (16, 8)], IRON[0])
    s.polygon([(17, 7), (20, 7), (22, 9), (21, 10), (18, 7)], IRON[3]); s.px(17, 7, IRON[5])
    return s


def patrol_sign():
    s = sign_board(109)
    s.polygon([(9, 7), (22, 7), (22, 15), (15, 23), (9, 15)], IRON[0])   # a shield
    s.polygon([(10, 8), (21, 8), (21, 15), (15, 21), (10, 15)], BLUE[2])
    s.polygon([(10, 8), (15, 8), (15, 21), (10, 15)], BLUE[3])
    s.line(10, 8, 21, 8, BLUE[4]); s.rect(14, 10, 16, 18, BRASS[3]); s.rect(12, 12, 18, 13, BRASS[3]); s.px(14, 10, BRASS[4])
    return s


def p_sprite():
    return Sprite(8, 8)


def ember(i):
    """A glowing coal flake that cools: white-hot core, orange, red rim; the last frame is grey ash."""
    s = p_sprite()
    if i == 0:
        s.polygon([(3, 1), (5, 2), (6, 4), (4, 6), (2, 5), (1, 3)], "#b8321a")
        s.polygon([(3, 2), (5, 3), (5, 4), (4, 5), (2, 4)], "#f08a2a"); s.px(3, 3, "#fff3b0"); s.px(4, 3, "#ffd060")
    elif i == 1:
        s.polygon([(3, 2), (5, 3), (5, 5), (3, 5), (2, 4)], "#8f2414"); s.px(3, 3, "#e8661e"); s.px(4, 4, "#c84a18")
    else:
        for x, y, c in ((3, 3, "#8a847c"), (4, 3, "#6e6862"), (4, 4, "#5c5650"), (2, 4, "#6e6862"), (5, 5, "#4c4642")):
            s.px(x, y, c)
    return s


def spark(i):
    """A four-pointed spark that flares and breaks into motes."""
    s = p_sprite()
    W, Y, O = "#fffbe0", "#ffd860", "#f08c20"
    if i == 0:
        s.px(3, 3, W); s.px(4, 3, Y); s.px(3, 4, Y)
    elif i == 1:
        s.rect(3, 3, 4, 4, W); s.px(3, 2, Y); s.px(4, 5, Y); s.px(2, 4, Y); s.px(5, 3, Y)
    elif i == 2:
        s.rect(3, 3, 4, 4, W)
        for d in (1, 2):
            s.px(3, 3 - d, Y if d == 1 else O); s.px(4, 4 + d, Y if d == 1 else O)
            s.px(3 - d, 4, Y if d == 1 else O); s.px(4 + d, 3, Y if d == 1 else O)
        s.px(2, 2, O); s.px(5, 5, O)
    else:
        for x, y, c in ((1, 2, Y), (5, 1, O), (6, 5, Y), (2, 6, O), (4, 4, W)):
            s.px(x, y, c)
    return s


def dust(i):
    """A lumpy dust puff (light top-left), growing and thinning out."""
    s = p_sprite()
    L, M, D = "#f2ece0", "#cfc6b4", "#a39a88"
    if i == 0:
        s.rect(3, 3, 4, 4, M); s.px(3, 3, L)
    elif i == 1:
        s.circle(4, 4, 2, M, fill=True); s.px(3, 2, L); s.px(2, 3, L); s.px(3, 3, L); s.px(5, 5, D); s.px(6, 4, D)
    elif i == 2:
        s.circle(3, 4, 2, M, fill=True); s.circle(5, 3, 2, M, fill=True)
        s.px(3, 2, L); s.px(4, 2, L); s.px(2, 3, L); s.px(5, 1, L); s.px(6, 5, D); s.px(4, 6, D); s.px(5, 5, D)
    else:
        for x, y, c in ((2, 2, L), (5, 2, M), (1, 4, M), (6, 4, D), (3, 5, M), (5, 6, D), (3, 3, L)):
            s.px(x, y, c)
    return s


# ---------------------------------------------------------------- items (32x32, outline in the darkest tone)

CRUST = ["#3e220c", "#6e3f16", "#a86a28", "#d49440", "#efbd6a", "#fbe2a6"]
RYE = ["#2e1a0e", "#53301a", "#7a4a28", "#9c6638", "#bd8752", "#d9ab78"]
APPLE = ["#4a3a10", "#86702a", "#c2a63e", "#e6cf6a"]
BERRY = ["#240c2c", "#4a1a52", "#7a2c80", "#b056a8"]
MEAT = ["#3a120c", "#6e2618", "#a03a22", "#cc6a44"]
HONEY = ["#5a2e04", "#9a5a08", "#d8901a", "#f6c444", "#fff0a0"]
CHEESE = ["#6a4a08", "#a87c14", "#e0b42c", "#f6d862", "#fff3b0"]
CLOTH = ["#1c2a4a", "#2e4a7e", "#4a72b4", "#7ea4dc", "#c4dcf6"]
CREAM = ["#6a5a40", "#a8946c", "#d8c8a0", "#f4ead0"]


def item():
    return Sprite(32, 32)


def finish(s, out):
    s.outline(out, where="outside")
    return s


def dish(s):
    """A tin pie dish seen from above at an angle."""
    s.ellipse(2, 13, 29, 29, IRON[1]); s.ellipse(3, 13, 28, 28, IRON[2])
    s.line(4, 20, 4, 25, IRON[4]); s.line(5, 26, 8, 27, IRON[3])


def crust_top(s, inner):
    s.ellipse(1, 6, 30, 24, CRUST[1]); s.ellipse(2, 6, 29, 23, CRUST[3])
    s.ellipse(5, 9, 26, 20, inner)
    import math
    for i in range(24):   # crimped rim
        a = i / 24 * 2 * math.pi
        x, y = 15.5 + 13 * math.cos(a), 14.5 + 8 * math.sin(a)
        s.px(round(x), round(y), CRUST[4] if math.sin(a) < 0.2 else CRUST[2])


def lattice(s, fill_col):
    for k in range(-24, 40, 6):
        for t in range(32):
            x, y = k + t, t
            if 0 <= x < 32 and s.get(x, y) and s.get(x, y)[:3] == _rgb(fill_col):
                s.px(x, y, CRUST[4])
            x2 = k + t + 1
            if 0 <= x2 < 32 and s.get(x2, y) and s.get(x2, y)[:3] == _rgb(fill_col):
                s.px(x2, y, CRUST[2])
            x3 = k - t + 40
            if 0 <= x3 < 32 and s.get(x3, y) and s.get(x3, y)[:3] == _rgb(fill_col):
                s.px(x3, y, CRUST[4])


def _rgb(h):
    h = h.lstrip("#"); return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def lattice_pie(fill):
    s = item(); dish(s); crust_top(s, fill[2])
    for x, y in ((9, 12), (14, 15), (20, 11), (18, 17), (11, 17), (23, 15)):
        s.px(x, y, fill[3]); s.px(x + 1, y + 1, fill[1])
    lattice(s, fill[2])
    return finish(s, CRUST[0])


def apple_pie():
    return lattice_pie(APPLE)


def berry_pie():
    return lattice_pie(BERRY)


def closed_pie(vent):
    s = item(); dish(s); crust_top(s, CRUST[4])
    s.ellipse(7, 10, 22, 17, CRUST[5], only=CRUST[4])          # glazed dome light
    s.ellipse(12, 15, 27, 20, CRUST[3], only=CRUST[4])
    vent(s)
    return finish(s, CRUST[0])


def meat_pie():
    def vent(s):
        for x0 in (11, 15, 19):
            s.line(x0, 12, x0 + 2, 16, CRUST[1]); s.px(x0 + 1, 12, MEAT[3])
        for x, y in ((10, 3), (13, 1), (12, 4), (19, 2), (20, 4)):
            s.px(x, y, "#e8e8f0")   # steam
    return closed_pie(vent)


def fish_pie():
    def vent(s):
        for x0, d in ((10, 0), (16, 1), (22, 0)):   # fish heads looking out of the crust
            s.rect(x0, 9 - d, x0 + 2, 13 - d, IRON[3]); s.line(x0, 9 - d, x0, 13 - d, IRON[4])
            s.px(x0 + 1, 10 - d, IRON[0]); s.px(x0 + 1, 8 - d, IRON[2]); s.line(x0 - 1, 13 - d, x0 + 3, 13 - d, CRUST[1])
    return closed_pie(vent)


def honey_pie():
    s = item(); dish(s); crust_top(s, HONEY[2])
    for y in range(10, 21, 3):   # honeycomb pattern
        for x in range(6 + (y // 3) % 2 * 2, 27, 4):
            if s.get(x, y) and s.get(x, y)[:3] == _rgb(HONEY[2]):
                s.px(x, y, HONEY[1]); s.px(x + 1, y, HONEY[3])
    s.line(8, 11, 12, 10, HONEY[4]); s.px(9, 12, HONEY[4])
    return finish(s, CRUST[0])


def honey_bun():
    s = item()
    s.ellipse(3, 10, 28, 28, CRUST[1]); s.ellipse(3, 9, 28, 26, CRUST[3])
    s.ellipse(5, 9, 24, 21, CRUST[4], only=CRUST[3]); s.ellipse(7, 10, 17, 16, CRUST[5], only=CRUST[4])
    s.ellipse(6, 7, 25, 15, HONEY[2]); s.ellipse(8, 7, 20, 12, HONEY[3], only=HONEY[2])   # honey glaze
    for x, l in ((8, 4), (14, 6), (21, 3), (24, 5)):
        s.line(x, 13, x, 13 + l, HONEY[2]); s.px(x, 13 + l, HONEY[1])
    s.line(9, 8, 12, 8, HONEY[4]); s.px(10, 9, HONEY[4])
    return finish(s, CRUST[0])


def loaf(pal, flour):
    s = item()
    s.polygon([(3, 19), (8, 11), (18, 7), (27, 8), (29, 12), (26, 20), (16, 25), (6, 25)], pal[1])
    s.polygon([(4, 18), (9, 11), (18, 8), (26, 9), (28, 12), (25, 19), (16, 23), (6, 23)], pal[3])
    s.polygon([(6, 16), (10, 11), (18, 9), (24, 10), (20, 14), (11, 17)], pal[4])
    for k in range(4):   # diagonal scores
        x = 9 + k * 5
        s.line(x, 18 - k, x + 3, 12 - k, pal[1]); s.line(x + 1, 18 - k, x + 4, 12 - k, pal[5])
    for x, y in flour:
        s.px(x, y, "#f2ead8")
    return finish(s, pal[0])


def rye_loaf():
    return loaf(RYE, ((10, 12), (15, 10), (21, 10), (13, 15), (24, 12)))


def field_bread():
    s = item()
    s.ellipse(3, 7, 28, 27, CRUST[1]); s.ellipse(3, 7, 27, 25, CRUST[3])
    s.ellipse(5, 8, 20, 18, CRUST[4], only=CRUST[3]); s.ellipse(7, 9, 14, 13, CRUST[5], only=CRUST[4])
    s.line(9, 16, 22, 16, CRUST[1]); s.line(15, 10, 15, 22, CRUST[1])          # cross score
    s.line(9, 15, 22, 15, CRUST[5]); s.line(14, 10, 14, 22, CRUST[5])
    for x, y in ((10, 11), (19, 12), (11, 20), (21, 19)):
        s.px(x, y, "#f2ead8")
    return finish(s, CRUST[0])


def cheese_wedge():
    s = item()
    s.polygon([(3, 20), (27, 8), (29, 12), (29, 22), (5, 27), (3, 24)], CHEESE[1])   # the rind side
    s.polygon([(3, 20), (27, 8), (29, 12), (5, 23)], CHEESE[3])                       # the top
    s.polygon([(5, 23), (29, 12), (29, 22), (5, 27)], CHEESE[2])                      # the cut face
    s.line(3, 20, 27, 8, CHEESE[4]); s.line(5, 23, 29, 12, CHEESE[1])
    for x, y, r in ((12, 23, 1), (20, 19, 2), (25, 17, 1), (16, 13, 1)):
        s.circle(x, y, r, CHEESE[1], fill=True); s.px(x - r, y - r if r > 1 else y, CHEESE[0])
    s.line(3, 21, 3, 24, "#b04a20"); s.line(4, 24, 5, 27, "#b04a20")                 # red wax rind
    return finish(s, CHEESE[0])


def sausage():
    s = item()
    for cx, cy in ((7, 22), (14, 16), (22, 12)):
        s.ellipse(cx - 5, cy - 4, cx + 5, cy + 4, MEAT[1]); s.ellipse(cx - 5, cy - 4, cx + 4, cy + 3, MEAT[2])
        s.ellipse(cx - 4, cy - 3, cx, cy, MEAT[3], only=MEAT[2]); s.px(cx - 3, cy - 2, "#f0b090")
    for x, y in ((10, 19), (18, 14)):   # string ties
        s.rect(x, y - 1, x + 1, y + 1, CREAM[2]); s.px(x, y - 1, CREAM[3])
    s.line(26, 9, 29, 6, CREAM[2]); s.px(29, 5, CREAM[1])
    return finish(s, MEAT[0])


def steel_rod():
    s = item()
    for i in range(22):   # a 3 px bar from bottom left to top right: lit edge, body, shade
        x, y = 5 + i, 26 - i
        s.px(x, y - 1, IRON[4]); s.px(x, y, IRON[3]); s.px(x + 1, y, IRON[2]); s.px(x + 1, y + 1, IRON[1])
    for x, y in ((9, 21), (16, 14), (23, 7)):
        s.px(x, y - 1, IRON[5])
    s.rect(4, 25, 6, 27, IRON[2]); s.px(4, 25, IRON[4]); s.rect(26, 4, 28, 6, IRON[2]); s.px(26, 4, IRON[5])
    return finish(s, IRON[0])


def cloth():
    """Two folds of blue cloth stacked, a cream stripe along each, seen from the front and above."""
    s = item()
    for top, pal in ((16, CLOTH), (8, CLOTH)):
        s.polygon([(4, top + 4), (10, top), (28, top), (22, top + 4)], pal[3])           # top face
        s.rect(4, top + 4, 22, top + 10, pal[2])                                          # front with the fold
        s.polygon([(22, top + 4), (28, top), (28, top + 6), (22, top + 10)], pal[1])     # side
        s.line(4, top + 4, 22, top + 4, pal[4]); s.line(10, top, 28, top, pal[4])
        s.line(4, top + 7, 22, top + 7, pal[1]); s.line(4, top + 8, 22, top + 8, pal[3])  # the fold line
        s.line(13, top + 4, 13, top + 10, CREAM[2]); s.line(14, top + 4, 14, top + 10, CREAM[3])
        s.line(14, top + 4, 20, top, CREAM[3])
        s.line(4, top + 10, 22, top + 10, pal[1])
    return finish(s, CLOTH[0])

def lute():
    s = item()
    s.ellipse(2, 13, 18, 29, OAK[1]); s.ellipse(3, 14, 17, 28, OAK[4])     # body
    s.ellipse(4, 15, 12, 23, OAK[5], only=OAK[4])
    for x in range(5, 17, 3):
        s.line(x, 15, x + 2, 28, OAK[3], only=OAK[4])                    # staves of the back
    s.circle(10, 21, 2, WALNUT[0], fill=True); s.px(9, 20, WALNUT[2])     # sound hole
    s.rect(7, 25, 11, 26, WALNUT[1])                                      # bridge
    for i in range(12):   # neck up to the right
        s.px(14 + i, 17 - i, WALNUT[2]); s.px(15 + i, 17 - i, WALNUT[3]); s.px(15 + i, 18 - i, WALNUT[1])
    s.polygon([(26, 5), (29, 2), (30, 4), (28, 8)], WALNUT[2]); s.px(27, 3, IRON[4]); s.px(29, 5, IRON[4])   # bent pegbox
    s.line(9, 25, 27, 6, CREAM[3])                                         # strings
    return finish(s, WALNUT[0])


def fishing_net():
    s = item()
    for y in range(6, 28):   # a draped net: a diamond mesh, wider at the bottom
        half = 6 + (y - 6) * 8 // 22
        for x in range(15 - half, 17 + half):
            if (x + y) % 4 == 0 or (x - y) % 4 == 0:
                s.px(x, y, ROPE[3] if y < 18 else ROPE[2])
    s.line(8, 6, 23, 6, ROPE[1]); s.line(8, 5, 23, 5, ROPE[4])   # the top rope
    for x in (6, 12, 19, 25):   # corks on the bottom edge
        s.rect(x, 26, x + 2, 28, "#c46a2a"); s.px(x, 26, "#f0a060")
    return finish(s, ROPE[0])


ITEMS = ("apple_pie", "berry_pie", "meat_pie", "fish_pie", "honey_pie", "honey_bun", "rye_loaf", "field_bread",
         "cheese_wedge", "sausage", "steel_rod", "cloth", "lute", "fishing_net")


BLOCKS = {n: f for n, f in list(globals().items()) if callable(f) and n in (
    "table_wood", "table_wood_dark", "chair_wood", "bench_wood", "shelf_wood", "long_table_top", "table_top", "stool_top",
    "counter_top", "counter_side", "counter_front", "crate_side", "crate_top", "market_stall_crate", "flower_box_wood",
    "barrel_side", "barrel_end", "weapon_rack_bar", "weapon_rack_side", "weapon_rack_front", "boundary_stake",
    "marker_post", "construction_sign", "patrol_sign")}
PARTICLES = {**{f"ash_ember_{i}": (lambda i=i: ember(i)) for i in range(3)},
             **{f"hearth_spark_{i}": (lambda i=i: spark(i)) for i in range(4)},
             **{f"build_dust_{i}": (lambda i=i: dust(i)) for i in range(4)}}


def main(names):
    os.makedirs(OUT32, exist_ok=True)
    done = []
    for n, f in BLOCKS.items():
        if names and n not in names:
            continue
        s = f()
        s.save_png(os.path.join(OUT32, n + ".png"))
        s.save_png(os.path.join(ASSETS, "block", n + ".png"))
        done.append(os.path.join(OUT32, n + ".png"))
    os.makedirs(os.path.join(HERE, "tex32", "item"), exist_ok=True)
    for n in ITEMS:
        if names and n not in names:
            continue
        s = globals()[n]()
        p = os.path.join(HERE, "tex32", "item", n + ".png")
        s.save_png(p)
        s.save_png(os.path.join(ASSETS, "item", n + ".png"))
        done.append(p)
    for n, f in PARTICLES.items():
        if names and n not in names:
            continue
        p = os.path.join(ASSETS, "particle", n + ".png")
        f().save_png(p)
        done.append(p)
    # contact sheet at 4x (particles 16x), labelled
    cell, cols = 136, 8
    rows = (len(done) + cols - 1) // cols
    sheet = Image.new("RGB", (cols * cell, rows * (cell + 12)), (52, 52, 60))
    d = ImageDraw.Draw(sheet)
    for i, p in enumerate(done):
        im = Image.open(p).convert("RGBA").resize((128, 128), Image.NEAREST)
        x, y = (i % cols) * cell, (i // cols) * (cell + 12)
        sheet.paste(im, (x + 4, y + 4), im)
        d.text((x + 4, y + cell - 2), os.path.basename(p)[:-4], fill=(255, 255, 255))
    sheet.save(os.path.join(HERE, "tex32", "_vis10_sheet.png"))
    print(len(done), "textures")


if __name__ == "__main__":
    main(sys.argv[1:])
