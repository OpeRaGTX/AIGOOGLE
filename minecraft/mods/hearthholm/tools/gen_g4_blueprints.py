#!/usr/bin/env python3
"""Wave G4 (orchestrator): the four great buildings - cathedral, lighthouse, great forge, founder's monument.
Run from the mod folder: python tools/gen_g4_blueprints.py
Same authoring frame as the other blueprints (gen_h2_blueprints.py): x west->east, z from the front (north, the stake side)
backwards, layer 0 = ground, layer 1 = stake level. Survival blocks only (no grass, no bells). Appends the four names to
blueprints/index.json and prints, for each heart, the built-block count GreatWorks counts around it."""
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_h2_blueprints import AIR, D, st, hh, small, fix_stairs  # noqa: E402
from gen_g3_villages import VGrid  # noqa: E402

NEW = ["cathedral", "lighthouse", "great_forge", "founder_monument"]
OUT = {}
HEART = {}

SB, CSB, PD, PA = st("stone_bricks"), st("chiseled_stone_bricks"), st("polished_diorite"), st("polished_andesite")
DOP, DOL = st("dark_oak_planks"), st("dark_oak_log", axis="y")


def stair(mat, facing, half="bottom"):
    return st(mat + "_stairs", facing=facing, half=half, shape="straight")


def door(wood, half, hinge="left"):
    return st(wood + "_door", facing="north", half=half, hinge=hinge, open=False, powered=False)


def put_door(g, x, y, z, wood="dark_oak", hinge="left"):
    g.set(x, y, z, door(wood, "lower", hinge))
    g.set(x, y + 1, z, door(wood, "upper", hinge))


def post(x, y, z, g, wood="dark_oak"):
    g.set(x, y, z, st(wood + "_fence"))
    g.set(x, y + 1, z, st("lantern", hanging=False, waterlogged=False))


def connect(g):
    """Explicit side connections for fences, panes and bars (the instant placer does no shape updates)."""
    dirs = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}
    thin = ("_fence", "glass_pane", "iron_bars")
    no = ("lantern", "door", "slab", "stairs", "carpet", "ladder", "chain", "bench", "candle", "hearthholm:", "leaves", "rod",
          "anvil", "grindstone", "barrel", "furnace", "table")

    def joins(s):
        if s in (AIR, None):
            return False
        if any(t in s for t in thin):
            return True
        return not any(k in s for k in no)

    for y in range(g.h):
        for z in range(g.d):
            for x in range(g.w):
                s = g.get(x, y, z)
                base = s.split("[")[0]
                if not any(base.endswith(t) for t in thin):
                    continue
                props = {d: (0 <= x + dx < g.w and 0 <= z + dz < g.d and joins(g.get(x + dx, y, z + dz))) for d, (dx, dz) in dirs.items()}
                props["waterlogged"] = False
                g.set(x, y, z, st(base.split(":")[1], **props))


NATURAL = ("dirt", "grass", "stone", "sand", "gravel", "leaves", "poppy", "dandelion", "flower")


def counted(s):
    if s in (AIR, None) or "carpet" in s:
        return False
    base = s.split("[")[0].split(":")[1]
    return base not in ("dirt", "stone", "sand", "gravel") and "leaves" not in base


def finish(name, g, heart, reach, below, above):
    print(name, "stairs", fix_stairs(g))
    connect(g)
    hx, hy, hz = heart
    n = 0
    for y in range(max(0, hy - below), min(g.h, hy + above + 1)):
        for z in range(max(0, hz - reach), min(g.d, hz + reach + 1)):
            for x in range(max(0, hx - reach), min(g.w, hx + reach + 1)):
                if counted(g.get(x, y, z)):
                    n += 1
    total = sum(counted(g.get(x, y, z)) for y in range(g.h) for z in range(g.d) for x in range(g.w))
    print(f"{name}: {g.w}x{g.h}x{g.d}, {total} blocks, {n} counted around the heart {heart}")
    OUT[name] = g
    HEART[name] = (heart, n)


# ================================================================ cathedral 15x21x27: twin towers, buttressed nave, apse
def cathedral():
    W, H, Dp = 15, 21, 27
    g = VGrid(W, H, Dp)
    glass = ["blue", "yellow", "red", "light_blue"]

    def fill(x0, y0, z0, x1, y1, z1, s):
        g.fill(x0, y0, z0, x1, y1, z1, s)

    # foundation and the raised floor (walk at layer 2)
    fill(2, 0, 2, 12, 1, 23, SB)
    fill(4, 0, 24, 10, 1, 26, SB)
    fill(4, 0, 0, 10, 0, 1, SB)
    for x in range(3, 12):
        for z in range(3, 23):
            g.set(x, 1, z, PD if (x + z) % 2 == 0 else st("smooth_stone"))
    for x in range(5, 10):
        for z in (24, 25):
            g.set(x, 1, z, PD)
    for x in range(4, 11):                              # front steps up to the portal
        g.set(x, 1, 1, SB)
        g.set(x, 1, 0, stair("stone_brick", "south"))
    # nave walls
    for y in range(2, 11):
        for z in range(2, 24):
            g.set(2, y, z, SB)
            g.set(12, y, z, SB)
        for x in range(2, 13):
            g.set(x, y, 2, SB)
            g.set(x, y, 23, SB)
    for y in (2, 10):                                   # chiselled courses
        for z in range(3, 23, 4):
            g.set(2, y, z, CSB)
            g.set(12, y, z, CSB)
    # buttresses with stair caps
    for z in (5, 9, 13, 17, 21):
        for x, f in ((1, "east"), (13, "west")):
            fill(x, 0, z, x, 7, z, SB)
            g.set(x, 8, z, stair("stone_brick", f))
    # tall stained-glass windows between the buttresses
    for i, z in enumerate((7, 11, 15, 19)):
        for y in range(4, 9):
            c = glass[(i + (y == 8)) % len(glass)]
            g.set(2, y, z, st(c + "_stained_glass_pane"))
            g.set(12, y, z, st(c + "_stained_glass_pane"))
        g.set(2, 9, z, stair("stone_brick", "east", "top"))
        g.set(12, 9, z, stair("stone_brick", "west", "top"))
    # the portal
    put_door(g, 7, 2, 2)
    for y in range(2, 6):
        g.set(6, y, 2, CSB)
        g.set(8, y, 2, CSB)
    g.set(7, 4, 2, CSB)
    g.set(7, 5, 2, CSB)
    g.set(6, 6, 2, stair("stone_brick", "west"))
    g.set(8, 6, 2, stair("stone_brick", "east"))
    g.set(7, 6, 2, CSB)
    g.set(7, 7, 2, stair("stone_brick", "north", "bottom"))
    for x in (5, 9):                                    # lancets beside the portal
        for y in range(4, 8):
            g.set(x, y, 2, st("light_blue_stained_glass_pane"))
    # roof: steep gable along z, dark oak, vaulted inside
    for k in range(6):
        y = 11 + k
        for z in range(1, 25):
            g.set(1 + k, y, z, stair("dark_oak", "east"))
            g.set(13 - k, y, z, stair("dark_oak", "west"))
            if k >= 1:
                g.set(1 + k, y - 1, z, DOP)
                g.set(13 - k, y - 1, z, DOP)
    for z in range(1, 25):
        g.set(7, 16, z, DOP)
        g.set(7, 17, z, st("dark_oak_slab", type="bottom", waterlogged=False))
    # gables with the rose window
    for k in range(5):
        for x in range(2 + k, 13 - k):
            g.set(x, 11 + k, 2, SB)
            g.set(x, 11 + k, 23, SB)
    rose = {(7, 11): "red", (6, 12): "blue", (7, 12): "yellow", (8, 12): "blue", (6, 13): "blue", (7, 13): "yellow", (8, 13): "blue",
            (7, 14): "red"}
    for (x, y), c in rose.items():
        g.set(x, y, 2, st(c + "_stained_glass_pane"))
    for (x, y) in ((5, 12), (9, 12), (5, 13), (9, 13)):
        g.set(x, y, 2, CSB)
    # apse behind the altar
    for y in range(2, 8):
        for z in range(24, 27):
            g.set(4, y, z, SB)
            g.set(10, y, z, SB)
        for x in range(4, 11):
            g.set(x, y, 26, SB)
    for x in range(5, 10):
        for y in range(2, 7):
            g.set(x, y, 23, AIR)                        # the arch into the apse
    g.set(5, 7, 23, stair("stone_brick", "east", "top"))
    g.set(9, 7, 23, stair("stone_brick", "west", "top"))
    for x in range(6, 9):
        for y in range(3, 7):
            g.set(x, y, 26, st(("orange" if y < 5 else "yellow") + "_stained_glass_pane"))
    for x in range(3, 12):
        for z in range(24, 28 - 1):
            if 4 <= x <= 10:
                g.set(x, 8, z, st("stone_brick_slab", type="bottom", waterlogged=False))
    for x in range(4, 11):
        g.set(x, 8, 26, stair("stone_brick", "north"))
    # twin towers at the front corners (hollow, a belfry window and a short spire)
    for tx in (0, 11):
        for y in range(0, 16):
            for x in range(tx, tx + 4):
                for z in range(0, 4):
                    edge = x in (tx, tx + 3) or z in (0, 3)
                    g.set(x, y, z, (SB if y not in (5, 11) else CSB) if (edge or y in (0, 1, 15)) else AIR)
        for y in (13, 14):                              # belfry openings
            for a in (tx + 1, tx + 2):
                g.set(a, y, 0, AIR)
                g.set(a, y, 3, AIR)
            for b in (1, 2):
                g.set(tx, y, b, AIR)
                g.set(tx + 3, y, b, AIR)
        g.set(tx + 1, 14, 1, st("lantern", hanging=True, waterlogged=False))
        for y, z in ((7, 0), (9, 0)):
            g.set(tx + 1, y, z, st("glass_pane"))
            g.set(tx + 2, y, z, st("glass_pane"))
        # spire: a ring of stairs, then a 2x2 cap and a stone point
        for x in range(tx, tx + 4):
            for z in range(0, 4):
                if x in (tx, tx + 3) or z in (0, 3):
                    f = "south" if z == 0 else "north" if z == 3 else "east" if x == tx else "west"
                    g.set(x, 16, z, stair("dark_oak", f))
                else:
                    g.set(x, 16, z, DOP)
        for x in (tx + 1, tx + 2):
            g.set(x, 17, 1, stair("dark_oak", "south"))
            g.set(x, 17, 2, stair("dark_oak", "north"))
        g.set(tx + 1 + (tx == 0), 18, 1 + (tx == 0), st("lightning_rod", facing="up", powered=False, waterlogged=False))
    # interior: aisle, pews, chandeliers, the altar and candles
    for z in range(3, 21):
        g.set(7, 2, z, st("red_carpet"))
    for z in range(6, 20, 2):
        for x in (4, 5, 9, 10):
            g.set(x, 2, z, hh("bench", facing="north"))
    for z in (7, 12, 17):
        for y in (13, 14, 15):
            g.set(7, y, z, st("iron_chain", axis="y", waterlogged=False))
        g.set(7, 12, z, st("lantern", hanging=True, waterlogged=False))
    g.set(7, 2, 21, hh("cathedral_altar", facing="north"))
    g.set(6, 2, 21, small("candles", 3, on_table=False))
    g.set(8, 2, 21, small("candles", 3, on_table=False))
    g.set(5, 2, 22, small("candlestick", 3, on_table=False))
    g.set(9, 2, 22, small("candlestick", 3, on_table=False))
    for x in (6, 7, 8):
        g.set(x, 2, 25, small("candles", 2, on_table=False))
    for z in (3, 22):
        g.set(3, 2, z, st("lantern", hanging=False, waterlogged=False))
        g.set(11, 2, z, st("lantern", hanging=False, waterlogged=False))
    finish("cathedral", g, (7, 2, 21), reach=9, below=3, above=18)


# ================================================================ lighthouse 11x27x11: white tower with red bands, gallery, lantern room
def lighthouse():
    W, H = 11, 27
    g = VGrid(W, H, W)
    for x in range(W):
        for z in range(W):
            g.set(x, 0, z, SB)
            border = x in (0, 10) or z in (0, 10)
            g.set(x, 1, z, st("stone_brick_slab", type="bottom", waterlogged=False) if border else SB)
    for x in (4, 5, 6):
        g.set(x, 1, 0, stair("stone_brick", "south"))
    octo = lambda x, z, a, b: a <= x <= b and a <= z <= b and not (x in (a, b) and z in (a, b))
    for y in range(2, 20):
        mat = SB if y < 5 else st("red_terracotta") if y in (8, 9, 14, 15) else PD
        for x in range(2, 9):
            for z in range(2, 9):
                if octo(x, z, 2, 8) and (x in (2, 8) or z in (2, 8) or (x, z) in ((3, 3), (7, 3), (3, 7), (7, 7))):
                    g.set(x, y, z, mat)
    put_door(g, 5, 2, 2)
    g.set(5, 4, 2, CSB)
    for y, (x, z) in ((7, (5, 2)), (11, (2, 5)), (11, (8, 5)), (13, (5, 2)), (17, (2, 5)), (17, (8, 5))):
        g.set(x, y, z, st("glass_pane"))
    for y in range(2, 21):
        g.set(5, y, 7, st("ladder", facing="north", waterlogged=False))
    # gallery: corbelled floor, bars railing
    for x in range(1, 10):
        for z in range(1, 10):
            if octo(x, z, 1, 9):
                g.set(x, 19, z, st("stone_brick_slab", type="top", waterlogged=False) if not octo(x, z, 2, 8) else g.get(x, 19, z))
    for x in range(W):
        for z in range(W):
            if octo(x, z, 0, 10):
                g.set(x, 20, z, SB)
                if not octo(x, z, 1, 9):
                    g.set(x, 21, z, st("iron_bars"))
    g.set(5, 20, 7, st("ladder", facing="north", waterlogged=False))
    g.set(5, 20, 8, SB)
    # lantern room: glass walls with diorite posts, the fire in the middle
    for y in range(21, 24):
        for x in range(2, 9):
            for z in range(2, 9):
                if octo(x, z, 2, 8) and (x in (2, 8) or z in (2, 8)):
                    g.set(x, y, z, st("glass"))
    put_door(g, 5, 21, 2)
    g.set(5, 21, 5, hh("lighthouse_fire", facing="north"))
    # copper cap and the lightning rod
    for x in range(2, 9):
        for z in range(2, 9):
            if octo(x, z, 2, 8):
                edge = x in (2, 8) or z in (2, 8) or (x, z) in ((3, 3), (7, 3), (3, 7), (7, 7))
                if edge:
                    f = "south" if z <= 3 and 3 <= x <= 7 else "north" if z >= 7 and 3 <= x <= 7 else "east" if x <= 3 else "west"
                    g.set(x, 24, z, stair("waxed_cut_copper", f))
                else:
                    g.set(x, 24, z, st("waxed_cut_copper"))
    for x in range(4, 7):
        for z in range(4, 7):
            if (x, z) == (5, 5):
                g.set(x, 25, z, st("waxed_copper_block"))
            else:
                f = "south" if z == 4 else "north" if z == 6 else "east" if x == 4 else "west"
                g.set(x, 25, z, stair("waxed_cut_copper", f))
    g.set(5, 26, 5, st("lightning_rod", facing="up", powered=False, waterlogged=False))
    for x, z in ((1, 1), (9, 1), (1, 9), (9, 9)):
        post(x, 2, z, g)
    finish("lighthouse", g, (5, 21, 5), reach=6, below=21, above=6)


# ================================================================ great forge 15x15x13: stone and timber hall, two chimneys, the great anvil
def great_forge():
    W, H, Dp = 15, 15, 13
    g = VGrid(W, H, Dp)
    for x in range(1, 14):
        for z in range(1, 12):
            g.set(x, 0, z, PA if (x + z) % 3 else SB)
    for x in range(5, 10):
        g.set(x, 0, 0, st("cobblestone"))
    for y in range(1, 7):
        for x in range(1, 14):
            for z in range(1, 12):
                if x in (1, 13) or z in (1, 11):
                    g.set(x, y, z, SB if y <= 2 else st("spruce_planks"))
    for x in (1, 4, 7, 10, 13):
        for z in (1, 11):
            if x != 7 or z == 11:
                for y in range(1, 7):
                    g.set(x, y, z, DOL)
    for z in (4, 8):
        for x in (1, 13):
            for y in range(1, 7):
                g.set(x, y, z, DOL)
    for x in range(1, 14):                              # wall plates
        g.set(x, 6, 1, st("dark_oak_log", axis="x"))
        g.set(x, 6, 11, st("dark_oak_log", axis="x"))
    # the wide front opening with a lintel
    for x in range(5, 10):
        for y in range(1, 5):
            g.set(x, y, 1, AIR)
        g.set(x, 5, 1, st("dark_oak_log", axis="x"))
    g.set(5, 4, 1, stair("stone_brick", "east", "top"))
    g.set(9, 4, 1, stair("stone_brick", "west", "top"))
    for x in (3, 11):
        for y in (3, 4):
            g.set(x, y, 1, st("glass_pane"))
    for z in (2, 6, 10):
        for y in (3, 4):
            g.set(1, y, z, st("glass_pane"))
            g.set(13, y, z, st("glass_pane"))
    # roof: gable along x, ridge over z = 6
    for k in range(6):
        y = 7 + k
        for x in range(0, 15):
            g.set(x, y, k, stair("dark_oak", "south"))
            g.set(x, y, 12 - k, stair("dark_oak", "north"))
            if k >= 1:
                g.set(x, y - 1, k, DOP)
                g.set(x, y - 1, 12 - k, DOP)
    for x in range(0, 15):
        g.set(x, 12, 6, DOP)
        g.set(x, 13, 6, st("dark_oak_slab", type="bottom", waterlogged=False))
    for k in range(5):                                  # timbered gable ends
        for z in range(2 + k, 11 - k):
            g.set(1, 7 + k, z, st("spruce_planks"))
            g.set(13, 7 + k, z, st("spruce_planks"))
    g.set(1, 9, 6, st("glass_pane"))
    g.set(13, 9, 6, st("glass_pane"))
    # tie beam with lanterns
    for x in range(2, 13):
        g.set(x, 7, 6, st("dark_oak_log", axis="x"))
    for x in (4, 7, 10):
        g.set(x, 6, 6, st("lantern", hanging=True, waterlogged=False))
    # chimneys through the back slope
    for cx in (3, 11):
        for y in range(1, 14):
            g.set(cx, y, 11, st("bricks"))
        g.set(cx, 14, 11, hh("chimney_cap", facing="north"))
        g.set(cx, 1, 10, st("blast_furnace", facing="north", lit=False))
        g.set(cx - 1, 1, 10, st("furnace", facing="north", lit=False))
        g.set(cx + 1, 1, 10, st("furnace", facing="north", lit=False))
        g.set(cx, 2, 10, st("bricks"))
        g.set(cx, 3, 10, st("brick_stairs", facing="south", half="bottom", shape="straight"))
    # the work floor
    g.set(7, 1, 6, hh("great_anvil", facing="north"))
    g.set(4, 1, 6, st("anvil", facing="north"))
    g.set(10, 1, 6, st("anvil", facing="north"))
    g.set(4, 1, 3, st("grindstone", face="floor", facing="north"))
    g.set(10, 1, 3, st("smithing_table"))
    g.set(7, 1, 10, st("cauldron"))
    for z in (2, 3):
        g.set(12, 1, z, st("barrel", facing="up", open=False))
    g.set(2, 1, 2, st("barrel", facing="up", open=False))
    g.set(2, 1, 3, st("crafting_table"))
    for x in range(5, 10):
        for z in range(4, 9):
            if (x, z) != (7, 6) and 5 <= x <= 9 and z in (4, 8):
                g.set(x, 0, z, st("bricks"))
    # outside: a log pile and lamp posts
    for z in range(3, 9):
        g.set(0, 1, z, st("spruce_log", axis="z"))
        if z % 2:
            g.set(0, 2, z, st("spruce_log", axis="z"))
    for z in (3, 5, 7, 9):
        g.set(14, 1, z, st("barrel", facing="up", open=False))
    post(4, 1, 0, g)
    post(10, 1, 0, g)
    finish("great_forge", g, (7, 1, 6), reach=8, below=2, above=13)


# ================================================================ founder's monument 13x12x13: a copper founder on a pedestal in a round plaza
def founder_monument():
    W, H = 13, 12
    g = VGrid(W, H, W)
    c = 6
    for x in range(W):
        for z in range(W):
            d = math.hypot(x - c, z - c)
            if d <= 6.4:
                ring = round(d)
                g.set(x, 0, z, CSB if ring == 0 else SB if ring % 2 else PA)
    for x in range(W):                                  # a box hedge with four gaps
        for z in range(W):
            d = math.hypot(x - c, z - c)
            if 5.6 < d <= 6.4 and abs(x - c) > 1 and abs(z - c) > 1:
                g.set(x, 1, z, st("oak_leaves", persistent=True, distance=1, waterlogged=False))
    for x in range(4, 9):                               # pedestal: a step and the plinth
        for z in range(4, 9):
            g.set(x, 1, z, st("stone_brick_slab", type="bottom", waterlogged=False))
    for x in range(5, 8):
        for z in range(5, 8):
            g.set(x, 1, z, SB)
            g.set(x, 2, z, PA)
    for x in (5, 6, 7):
        g.set(x, 1, 4, stair("stone_brick", "south"))
    g.set(6, 1, 3, hh("founder_plinth", facing="north"))
    # the founder, in waxed copper: legs, torso, cloak, head, a raised lantern
    CU, CUT, CHC = st("waxed_copper_block"), st("waxed_cut_copper"), st("waxed_chiseled_copper")
    for y in (3, 4):
        g.set(5, y, 6, CUT)
        g.set(7, y, 6, CUT)
    for y in (5, 6):
        for x in (5, 6, 7):
            g.set(x, y, 6, CU)
    for y in (5, 6):
        for x in (5, 6, 7):
            g.set(x, y, 7, CUT)                         # the cloak over the shoulders
    g.set(5, 4, 7, stair("waxed_cut_copper", "north", "top"))
    g.set(7, 4, 7, stair("waxed_cut_copper", "north", "top"))
    g.set(4, 6, 6, CUT)                                 # the lowered left arm
    g.set(4, 5, 6, CUT)
    g.set(6, 4, 6, st("waxed_cut_copper_slab", type="top", waterlogged=False))   # hips over the parted legs
    g.set(6, 7, 6, CHC)                                 # head
    g.set(6, 8, 6, st("waxed_cut_copper_slab", type="bottom", waterlogged=False))   # the founder's cap
    for y in (6, 7, 8):
        g.set(8, y, 6, CUT)                             # the raised right arm
    g.set(8, 9, 6, st("lantern", hanging=False, waterlogged=False))
    # benches, lamp posts, the path from the front
    for x, z, f in ((3, 9, "north"), (9, 9, "north"), (3, 3, "south"), (9, 3, "south")):
        g.set(x, 1, z, hh("bench", facing=f))
    for x, z in ((2, 2), (10, 2), (2, 10), (10, 10)):
        post(x, 1, z, g)
    finish("founder_monument", g, (6, 1, 3), reach=7, below=2, above=9)


def main():
    for fn in (cathedral, lighthouse, great_forge, founder_monument):
        fn()
    for n, g in OUT.items():
        g.save_to(os.path.join(D, n + ".json"))
    idx = os.path.join(D, "index.json")
    data = json.load(open(idx, encoding="utf-8"))
    for n in NEW:
        if n not in data["blueprints"]:
            data["blueprints"].append(n)
    with open(idx, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)
        f.write("\n")
    print("index:", len(data["blueprints"]), "blueprints")


if __name__ == "__main__":
    main()
