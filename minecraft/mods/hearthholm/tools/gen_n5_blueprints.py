#!/usr/bin/env python3
"""Wave N5: 13 new village buildings. Run from the mod folder: python tools/gen_n5_blueprints.py [--dump name] [--no-save]
Appends woodshed, bakery, smithy, carpenter_shop, herbalist_hut, greenhouse, mason_yard, stable, chapel, school, bathhouse, library and manor
to blueprints/index.json (append only: construction stakes store an index). Builds on the helpers of gen_h2_blueprints.py (same authoring frame:
x west->east, z from the front row backwards, layer 0 = floor, layer 1 = stake level).
Every building is validated like RoomScanner does (flood fill) and its functional signature is checked (workstation in the room, bookshelf count...)."""
import json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_h2_blueprints as H
from gen_h2_blueprints import (st, stairs, slab, log, door, trap, hh, small, Grid, Style, build_house, roof_at, fix_stairs, AIR, VEC,
                               LANTERN_UP, LANTERN_DOWN, CHIMNEY_CAP, PANE, parse_state, D)

NEW = ["woodshed", "bakery", "smithy", "carpenter_shop", "herbalist_hut", "greenhouse", "mason_yard", "stable", "chapel", "school", "bathhouse",
       "library", "manor"]
OUT = {}
INFO = {}


# ------------------------------------------------------------------ small helpers
def pane(color=None):
    return st((color + "_stained_glass_pane") if color else "glass_pane")


def fence(wood="oak"):
    return st(wood + "_fence")


def wall(mat):
    return st(mat + "_wall")


def furnace(kind, facing):
    return st(kind, facing=facing, lit=False)


def chest(facing):
    return st("chest", facing=facing)


def barrel():
    return st("barrel", facing="up")


def hay():
    return st("hay_block", axis="y")


def dbl_door(half, hinge, wood="oak"):
    return st(wood + "_door", facing="north", half=half, hinge=hinge, open=False)


def water():
    return st("water", level=0)


def flower(g, x, y, z, i):
    g.set(x, y, z, st(("poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy", "allium")[i % 6]))


def trim(g):
    """drops the empty top layers (the roof is lower than the authoring box)"""
    top = max(y for y in range(g.h) if any(c != AIR for r in g.c[y] for c in r))
    ng = Grid(g.w, top + 1, g.d)
    for y in range(top + 1):
        ng.c[y] = [row[:] for row in g.c[y]]
    return ng


def embed(big, small_g, dx, dz):
    for y in range(small_g.h):
        for z in range(small_g.d):
            for x in range(small_g.w):
                s = small_g.c[y][z][x]
                if s != AIR:
                    big.c[y][z + dz][x + dx] = s


def ties(g, xs, y, z0, z1, wood="spruce"):
    """tie beams across a vaulted room (no ceiling): logs along z at the given x columns, lanterns hang from them"""
    for x in xs:
        for z in range(z0, z1 + 1):
            if g.get(x, y, z) == AIR:
                g.set(x, y, z, log(wood, "z"))


# ------------------------------------------------------------------ the validator (a port of RoomScanner)
PASS_NAMES = ("wall_torch", "torch", "poppy", "dandelion", "cornflower", "azure_bluet", "oxeye_daisy", "allium", "water")


def passable(s):
    if s == AIR:
        return True
    n = s.split("[")[0]
    short = n.split(":")[-1]
    return short in PASS_NAMES or short.endswith("_carpet") or short in ("rug_red", "rug_blue", "hanging_herbs")


def scan(g, seed):
    """flood fill from a seed cell: (interior, boundary, doors, leaks)"""
    seen, q, bound, doors, leaks, roofless = {seed}, [seed], set(), 0, [], []
    while q:
        x, y, z = q.pop()
        if all(passable(g.get(x, yy, z)) for yy in range(y + 1, g.h)):
            roofless.append((x, y, z))
        for dx, dy, dz in ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1)):
            n = (x + dx, y + dy, z + dz)
            if n in seen or n in bound or n[1] < 0:   # below the blueprint is the ground
                continue
            if not (0 <= n[0] < g.w and 0 <= n[1] < g.h and 0 <= n[2] < g.d):
                leaks.append(n)
                continue
            if passable(g.get(*n)):
                seen.add(n)
                q.append(n)
            else:
                bound.add(n)
    for p in bound:
        s = g.get(*p)
        if "_door[" in s and "half=lower" in s:
            doors += 1
    return seen, bound, doors, leaks, roofless


def count(g, cells, name):
    return sum(1 for c in cells if g.get(*c).split("[")[0].split(":")[-1] == name)


def finish(name, g, seed=None, need=None, need_doors=1):
    """fix stair shapes, validate the room and its signature, remember the grid. need = {block short name: minimum count in the room}"""
    stairs_n = fix_stairs(g)
    g = trim(g)
    msg = f"{name}: {g.w}x{g.h}x{g.d}"
    if seed:
        seen, bound, doors, leaks, roofless = scan(g, seed)
        if leaks:
            raise SystemExit(f"{name}: room leaks out of the box at {leaks[:3]}")
        if roofless:
            raise SystemExit(f"{name}: roofless at {roofless[:3]}")
        if doors < need_doors:
            raise SystemExit(f"{name}: room has {doors} door(s), need {need_doors}")
        room = seen | bound
        for k, v in (need or {}).items():
            n = count(g, room, k)
            if n < v:
                raise SystemExit(f"{name}: room has {n} x {k}, need {v}")
        msg += f" room {len(seen)} cells, {doors} door(s)"
        INFO[name] = {"room": room, "interior": seen}
    blocks = sum(1 for y in range(g.h) for z in range(g.d) for x in range(g.w) if g.get(x, y, z) != AIR)
    msg += f", {blocks} blocks, stairs {stairs_n}"
    print(msg)
    OUT[name] = g
    return g


# ================================================================ 1. woodshed 7x7: open shed, gable to the street, the winter fuel inside
def woodshed():
    g = Grid(7, 9, 7)
    g.fill(1, 0, 1, 5, 0, 5, st("spruce_planks"))
    for x in (2, 3, 4):
        g.set(x, 0, 0, st("gravel"))
    # frame: posts at the four corners, a post in the middle of each long side, beams on top
    for (x, z) in ((1, 1), (5, 1), (1, 5), (5, 5), (1, 3), (5, 3)):
        for y in (1, 2, 3):
            g.set(x, y, z, log("spruce"))
    for x in (2, 3, 4):
        g.set(x, 3, 1, log("spruce", "x"))
        g.set(x, 3, 5, log("spruce", "x"))
        g.set(x, 3, 3, log("spruce", "x"))
    for z in (2, 4):
        g.set(1, 3, z, log("spruce", "z"))
        g.set(5, 3, z, log("spruce", "z"))
    # closed back wall, half-height plank walls on the long sides (the stacks show over them)
    for x in (2, 3, 4):
        for y in (1, 2):
            g.set(x, y, 5, st("spruce_planks"))
    for z in (2, 4):
        g.set(1, 1, z, st("spruce_planks"))
        g.set(5, 1, z, st("spruce_planks"))
    # roof: ridge along z, so the open gable faces the street
    wings = [(1, 1, 5, 5, "z")]
    for z in range(0, 7):
        for x in range(0, 7):
            y, kind, f = roof_at(wings, x, z, 3)
            if kind == "stair":
                g.set(x, y, z, stairs("spruce", f))
            else:
                g.set(x, y, z, st("spruce_planks"))
                g.set(x, y + 1, z, slab("spruce"))
    for x in (2, 3, 4):
        g.set(x, 4, 5, st("spruce_planks"))   # back gable closed
    # stock: stacked firewood piles along the back wall, a double chest, logs and the chopping stump
    for x in (2, 3, 4):
        g.furn(x, 1, 4, hh("firewood_pile", facing="north"))
    g.furn(2, 2, 4, hh("firewood_pile", facing="north"))
    g.furn(4, 2, 4, hh("firewood_pile", facing="north"))
    g.furn(2, 1, 2, chest("east"))
    g.furn(2, 1, 3, chest("east"))
    g.furn(4, 1, 2, st("stripped_oak_log", axis="y"))
    g.furn(4, 1, 3, log("oak", "z"))
    g.furn(4, 2, 3, log("oak", "z"))
    g.furn(3, 2, 3, LANTERN_DOWN)
    # outside: lamp, crates, a stacked log pile by the long side
    g.set(0, 1, 0, hh("lamp_post", facing="north"))
    g.furn(6, 1, 1, hh("firewood_pile", facing="west"))
    g.furn(6, 1, 2, hh("crate"))
    g.furn(6, 1, 4, log("oak", "z"))
    g.furn(6, 1, 5, log("oak", "z"))
    g.furn(6, 2, 5, log("oak", "z"))
    finish("woodshed", g)


# ================================================================ 2. bakery 11x8: shop windows, stove wall, long work table
def bakery():
    s = Style(plinth="cobblestone", floor="spruce_planks", wall="terracotta", corner="oak", beam="spruce", post=None, roof="oak", roof_block="oak_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 6, "x")], 11, 8, s, 5, yw=3, windows=[(3, 1), (7, 1), (1, 3), (5, 7)], chimney=(10, 4))
    g.set(4, 2, 0, hh("sign_cook", facing="north"))   # shop sign on the porch post (instead of the lantern)
    # the stove wall on the east side: stove, furnace, smoker, herbs and shelves above
    g.furn(8, 1, 3, hh("cook_stove", facing="west"))
    g.furn(8, 1, 4, furnace("furnace", "west"))
    g.furn(8, 1, 5, furnace("smoker", "west"))
    g.furn(8, 2, 4, hh("hanging_herbs", facing="west"))
    g.furn(8, 2, 5, hh("wall_shelf", facing="west"))
    g.furn(8, 2, 3, hh("wall_shelf", facing="west"))
    # flour store along the back wall
    g.furn(2, 1, 5, barrel())
    g.furn(3, 1, 5, barrel())
    g.furn(4, 1, 5, hh("crate"))
    g.furn(5, 1, 5, hh("crate"))
    g.furn(6, 1, 5, hh("firewood_pile", facing="north"))
    g.furn(3, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(4, 2, 5, hh("hanging_herbs", facing="north"))
    # the shop counter on the left, loaves on top
    for x in (2, 3, 4):
        g.furn(x, 1, 3, hh("counter", facing="north"))
    g.furn(2, 2, 3, small("plate_bread", 3))
    g.furn(3, 2, 3, small("plate_bread", 2))
    g.furn(4, 2, 3, small("candlestick"))
    # the baker's work table
    g.furn(6, 1, 4, hh("long_table", axis="x"))
    g.furn(7, 1, 4, hh("long_table", axis="x"))
    g.furn(6, 2, 4, small("plate_bread", 1))
    g.furn(7, 2, 4, small("mug", 2))
    g.furn(6, 1, 3, hh("stool", facing="south"))
    g.furn(7, 1, 3, hh("stool", facing="south"))
    for z in (2, 3, 4):
        g.furn(5, 1, z, hh("rug_red", facing="north"))
    g.furn(3, 3, 2, LANTERN_DOWN)
    g.furn(7, 3, 2, LANTERN_DOWN)
    g.furn(1, 1, 0, barrel())
    g.furn(9, 1, 0, hh("crate"))
    finish("bakery", g, (5, 1, 2), {"cook_stove": 1, "furnace": 1, "smoker": 1})


# ================================================================ 3. smithy 11x9: forge wall, anvil, quench cauldron
def smithy():
    s = Style(plinth="stone_bricks", floor="stone_bricks", wall="cobblestone", corner="spruce", beam="spruce", post=None, roof="stone_brick", roof_block="stone_bricks")
    g, F, perim, inner = build_house([(1, 1, 9, 7, "x")], 11, 9, s, 5, yw=3, windows=[(3, 1), (7, 1), (1, 4), (5, 8)], chimney=(10, 4))
    g.set(4, 2, 0, hh("sign_smith", facing="north"))
    # the forge on the east wall: furnace, blast furnace, furnace (the chimney stands behind it)
    g.furn(8, 1, 3, furnace("furnace", "west"))
    g.furn(8, 1, 4, furnace("blast_furnace", "west"))
    g.furn(8, 1, 5, furnace("furnace", "west"))
    g.furn(7, 1, 4, st("water_cauldron", level=3))
    g.furn(6, 1, 4, hh("smith_anvil", facing="north"))
    g.furn(5, 1, 4, hh("crate"))
    # weapon racks and the ore chest on the back wall, grindstone and racks on the west wall
    g.furn(2, 1, 6, hh("weapon_rack", facing="north"))
    g.furn(3, 1, 6, hh("weapon_rack", facing="north"))
    g.furn(4, 1, 6, chest("north"))
    g.furn(5, 1, 6, hh("crate"))
    g.furn(6, 1, 6, barrel())
    g.furn(7, 1, 6, hh("firewood_pile", facing="north"))
    g.furn(4, 2, 6, hh("wall_shelf", facing="north"))
    g.furn(5, 2, 6, hh("wall_shelf", facing="north"))
    g.furn(2, 1, 3, st("grindstone", face="floor", facing="east"))
    g.furn(2, 1, 4, hh("barrel_rack", facing="east"))
    g.furn(2, 1, 5, hh("barrel_rack", facing="east"))
    g.furn(3, 3, 3, LANTERN_DOWN)
    g.furn(6, 3, 5, LANTERN_DOWN)
    g.furn(1, 1, 0, hh("barrel_rack", facing="north"))
    g.furn(9, 1, 0, barrel())
    g.furn(0, 1, 2, hh("crate"))
    g.furn(0, 1, 6, hh("crate"))
    finish("smithy", g, (4, 1, 2), {"smith_anvil": 1, "furnace": 1, "blast_furnace": 1})


# ================================================================ 4. carpenter's shop 11x8: bench, racks, lumber yard
def carpenter_shop():
    s = Style(plinth="cobblestone", floor="oak_planks", wall="birch_planks", corner="oak", beam="oak", post="oak", roof="spruce", roof_block="spruce_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 6, "x")], 11, 8, s, 5, yw=3, windows=[(3, 1), (7, 1), (9, 3), (3, 7)], chimney=None)
    g.set(4, 2, 0, hh("sign_carpenter", facing="north"))
    g.furn(5, 1, 5, hh("carpenter_bench", facing="north"))
    g.furn(6, 1, 5, st("crafting_table"))
    g.furn(4, 1, 5, chest("north"))
    g.furn(7, 1, 5, hh("crate"))
    g.furn(8, 1, 5, hh("crate"))
    g.furn(3, 1, 5, hh("firewood_pile", facing="north"))
    g.furn(2, 1, 5, hh("firewood_pile", facing="north"))
    g.furn(3, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(7, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(8, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(2, 1, 3, hh("barrel_rack", facing="east"))
    g.furn(2, 1, 4, hh("barrel_rack", facing="east"))
    g.furn(8, 1, 4, hh("barrel_rack", facing="west"))
    g.furn(8, 1, 3, hh("crate"))
    # the saw table in the middle with a stool
    g.furn(4, 1, 3, hh("long_table", axis="x"))
    g.furn(5, 1, 3, hh("long_table", axis="x"))
    g.furn(4, 2, 3, small("mug", 1))
    g.furn(5, 2, 3, small("candlestick"))
    g.furn(4, 1, 2, hh("stool", facing="south"))
    for z in (2, 3, 4):
        g.furn(6, 1, z, hh("rug_red", facing="north"))
    g.furn(3, 3, 3, LANTERN_DOWN)
    g.furn(7, 3, 3, LANTERN_DOWN)
    # lumber yard: stacked logs on the west side, planks and crates on the east side
    for z in (2, 3, 4, 5):
        g.furn(0, 1, z, log("oak", "z"))
    for z in (3, 4):
        g.furn(0, 2, z, log("oak", "z"))
    g.furn(0, 1, 1, hh("firewood_pile", facing="west"))
    g.furn(10, 1, 2, hh("crate"))
    g.furn(10, 1, 6, hh("crate"))
    g.furn(10, 2, 6, hh("crate"))
    g.furn(10, 1, 5, st("oak_planks"))
    g.furn(10, 2, 5, st("oak_slab", type="bottom"))
    finish("carpenter_shop", g, (5, 1, 2), {"carpenter_bench": 1})


# ================================================================ 5. herbalist's hut 9x10: little house behind a flower garden
def herbalist_hut():
    s = Style(plinth="cobblestone", floor="spruce_planks", wall="spruce_planks", corner="oak", beam="oak", post=None, roof="oak", roof_block="oak_planks")
    h, F, perim, inner = build_house([(1, 1, 7, 5, "x")], 9, 7, s, 4, yw=3, windows=[(2, 1), (6, 1), (1, 3), (7, 3)], chimney=(8, 4), lamp=False)
    g = Grid(9, h.h, 10)
    embed(g, h, 0, 3)
    # the garden (rows 0..2): two flower beds on dirt, gravel path to the porch, fence posts with lanterns on the sides
    for x in range(0, 9):
        for z in range(0, 3):
            g.set(x, 0, z, st("gravel"))
    for x0 in (1, 5):
        for x in range(x0, x0 + 3):
            for z in (0, 1):
                g.set(x, 0, z, st("dirt"))
                flower(g, x, 1, z, x + z * 2 + x0)
    for x in (0, 8):
        for z in (0, 1, 2):
            g.set(x, 1, z, fence())
    g.set(0, 2, 0, LANTERN_UP)
    g.set(8, 2, 0, LANTERN_UP)
    g.set(4, 1, 0, hh("bench", facing="north"))
    for x in (1, 2, 6, 7):
        g.set(x, 1, 2, hh("flower_box", facing="north"))
    # inside: herbalist table at the back, drying herbs, shelves
    z0 = 3
    g.furn(4, 1, z0 + 4, hh("herbalist_table", facing="north"))
    g.furn(3, 1, z0 + 4, barrel())
    g.furn(5, 1, z0 + 4, st("composter", level=0))
    g.furn(3, 2, z0 + 4, hh("hanging_herbs", facing="north"))
    g.furn(4, 2, z0 + 4, hh("hanging_herbs", facing="north"))
    g.furn(5, 2, z0 + 4, hh("wall_shelf", facing="north"))
    g.furn(2, 2, z0 + 3, hh("hanging_herbs", facing="east"))
    g.furn(2, 1, z0 + 3, hh("crate"))
    g.furn(6, 1, z0 + 3, hh("round_table"))
    g.furn(6, 2, z0 + 3, small("bottles", 3))
    g.furn(5, 1, z0 + 3, hh("stool", facing="east"))
    g.furn(6, 2, z0 + 2, hh("hanging_herbs", facing="west"))
    for z in (z0 + 2, z0 + 3):
        g.furn(4, 1, z, hh("rug_blue", facing="north"))
    g.furn(3, 3, z0 + 3, LANTERN_DOWN)
    g.furn(5, 3, z0 + 3, LANTERN_DOWN)
    finish("herbalist_hut", g, (4, 1, z0 + 2), {"herbalist_table": 1})


# ================================================================ 6. greenhouse 13x9: glass house, two planters either side of an aisle, the farm marker
def greenhouse():
    g = Grid(13, 10, 9)
    X0, X1, Z0, Z1 = 1, 11, 1, 7
    g.fill(X0, 0, Z0, X1, 0, Z1, st("oak_planks"))
    posts_x, posts_z = (1, 4, 8, 11), (1, 4, 7)
    for z in range(Z0, Z1 + 1):
        for x in range(X0, X1 + 1):
            if not (x in (X0, X1) or z in (Z0, Z1)):
                continue
            corner = x in (X0, X1) and z in (Z0, Z1)
            post = (z in (Z0, Z1) and x in posts_x) or (x in (X0, X1) and z in posts_z)
            g.set(x, 0, z, st("stone_bricks"))
            for y in (1, 2, 3):
                g.set(x, y, z, log("oak") if (corner or post) else PANE)
            g.set(x, 4, z, log("oak") if corner else log("oak", "x" if z in (Z0, Z1) else "z"))
    # glass roof: stepped, ridge along x; the gable ends are panes
    for z in range(Z0, Z1 + 1):
        t = min(z - Z0, Z1 - z)
        for x in range(X0, X1 + 1):
            g.set(x, 5 + t, z, st("glass"))
    for x in (X0, X1):
        for z in range(Z0, Z1 + 1):
            for y in range(5, 5 + min(z - Z0, Z1 - z)):
                g.set(x, y, z, PANE)
    for y, half in ((1, "lower"), (2, "upper")):
        g.set(6, y, Z0, door(half))
    for x in (5, 6, 7):
        g.set(x, 0, 0, st("stone_bricks"))
    for x in (5, 7):
        g.set(x, 1, 0, fence())
        g.set(x, 2, 0, LANTERN_UP)
    # inside: planks aisle, two planters (dirt / water / dirt), farm marker in the aisle
    for x in list(range(2, 6)) + list(range(7, 11)):
        g.set(x, 0, 3, st("dirt"))
        g.set(x, 0, 4, water())
        g.set(x, 0, 5, st("dirt"))
    g.set(6, 1, 4, hh("farm_marker", facing="south"))
    g.set(2, 1, 6, barrel())
    g.set(3, 1, 6, hh("crate"))
    g.set(10, 1, 6, barrel())
    g.set(9, 1, 6, hh("crate"))
    for x in (3, 9):
        g.set(x, 1, 0, hh("flower_box", facing="north"))
    g.set(1, 1, 0, hh("lamp_post", facing="north"))
    g.set(11, 1, 0, hh("lamp_post", facing="north"))
    for (x, z) in ((3, 2), (9, 2), (3, 6), (9, 6)):   # lanterns hang from the glass roof
        g.set(x, 5, z, LANTERN_DOWN)
    finish("greenhouse", g, (6, 1, 2), {"farm_marker": 1})


# ================================================================ 7. mason's yard 13x10: stone workshop with an open yard and stone piles
def mason_yard():
    s = Style(plinth="cobblestone", floor="stone_bricks", wall="stone_bricks", corner="oak", beam="oak", post=None, roof="oak", roof_block="oak_planks")
    h, F, perim, inner = build_house([(1, 1, 9, 5, "x")], 11, 7, s, 5, yw=3, windows=[(3, 1), (7, 1), (1, 3), (9, 3)], chimney=(10, 3), lamp=False)
    g = Grid(13, h.h, 10)
    embed(g, h, 1, 3)
    for x in range(1, 12):
        for z in range(0, 3):
            g.set(x, 0, z, st("gravel"))
    for x in range(5, 8):
        g.set(x, 0, 0, st("cobblestone"))
    for z in (0, 1, 2):
        g.set(0, 1, z, wall("cobblestone"))
        g.set(12, 1, z, wall("cobblestone"))
    for x in (1, 2, 3, 4, 8, 9, 10, 11):
        g.set(x, 1, 0, wall("cobblestone"))
    for x in (4, 8):
        g.set(x, 2, 0, LANTERN_UP)
    # stone piles: a cobblestone heap on the left, dressed stone bricks on the right, a stonecutter out in the yard
    for x in (1, 2, 3):
        for z in (1, 2):
            g.set(x, 1, z, st("cobblestone"))
    for x in (1, 2):
        g.set(x, 2, 2, st("cobblestone"))
    g.set(3, 2, 2, st("cobblestone_stairs", facing="west", half="bottom", shape="straight"))
    g.set(1, 2, 1, slab("cobblestone"))
    g.set(2, 2, 1, slab("cobblestone"))
    g.set(1, 3, 2, slab("cobblestone"))
    for x in (9, 10, 11):
        g.set(x, 1, 2, st("stone_bricks"))
    for x in (10, 11):
        g.set(x, 2, 2, st("stone_bricks"))
        g.set(x, 1, 1, st("stone_brick_slab", type="bottom"))
    g.set(11, 3, 2, st("stone_brick_slab", type="bottom"))
    g.set(9, 2, 2, st("stone_brick_stairs", facing="west", half="bottom", shape="straight"))
    g.set(9, 1, 1, st("stone_brick_stairs", facing="north", half="bottom", shape="straight"))
    g.set(6, 1, 1, st("stonecutter", facing="north"))
    g.set(5, 1, 1, st("stone_slab", type="bottom"))
    g.set(7, 1, 1, st("stone_slab", type="bottom"))
    # inside (small-house cell + dx 1, dz 3)
    dx, dz = 1, 3
    g.furn(dx + 2, 1, dz + 4, furnace("furnace", "north"))
    g.furn(dx + 3, 1, dz + 4, hh("mason_table", facing="north"))
    g.furn(dx + 4, 1, dz + 4, st("stonecutter", facing="north"))
    g.furn(dx + 5, 1, dz + 4, chest("north"))
    g.furn(dx + 6, 1, dz + 4, hh("crate"))
    g.furn(dx + 7, 1, dz + 4, st("stone_bricks"))
    g.furn(dx + 8, 1, dz + 4, st("stone_bricks"))
    g.furn(dx + 8, 2, dz + 4, st("stone_bricks"))
    g.furn(dx + 3, 2, dz + 4, hh("wall_shelf", facing="north"))
    g.furn(dx + 5, 2, dz + 4, hh("wall_shelf", facing="north"))
    g.furn(dx + 2, 1, dz + 3, st("cobblestone"))
    g.furn(dx + 2, 2, dz + 3, st("cobblestone"))
    g.furn(dx + 2, 1, dz + 2, hh("barrel_rack", facing="east"))
    g.furn(dx + 8, 1, dz + 2, hh("barrel_rack", facing="west"))
    g.furn(dx + 8, 1, dz + 3, hh("crate"))
    g.furn(dx + 5, 1, dz + 3, hh("round_table"))
    g.furn(dx + 5, 2, dz + 3, small("candlestick"))
    g.furn(dx + 4, 1, dz + 3, hh("stool", facing="east"))
    g.furn(dx + 5, 1, dz + 2, hh("rug_red", facing="north"))
    g.furn(dx + 5, 3, dz + 3, LANTERN_DOWN)
    g.set(dx + 4, 2, dz + 0, hh("sign_mason", facing="north"))
    finish("mason_yard", g, (dx + 5, 1, dz + 2), {"mason_table": 1, "stonecutter": 1, "furnace": 1})


# ================================================================ 8. stable 11x9: barn with two open stalls, hay, a trough and the herd marker
def stable():
    s = Style(plinth="cobblestone", floor="oak_planks", wall="oak_planks", corner="spruce", beam="spruce", post="spruce", roof="spruce", roof_block="spruce_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 7, "x")], 11, 9, s, 5, yw=4, windows=[(2, 1, (2, 3)), (8, 1, (2, 3)), (1, 4, (2, 3)), (9, 4, (2, 3))],
                                     chimney=None, ceiling=False, lamp=False)
    # double doors (the second leaf next to the first); the porch fence moves to the outer sides of the pair
    for y, half in ((1, "lower"), (2, "upper")):
        g.set(6, y, 1, dbl_door(half, "right"))
    g.set(6, 1, 0, AIR)
    g.set(6, 2, 0, AIR)
    g.set(7, 1, 0, fence())
    g.set(7, 2, 0, LANTERN_UP)
    for x in (5, 6):
        g.set(x, 0, 0, st("oak_planks"))
    g.set(0, 1, 0, hh("lamp_post", facing="north"))
    g.set(10, 1, 0, hh("lamp_post", facing="north"))
    # stalls at the back (dirt floor): fence dividers, hay in each
    for x in range(2, 9):
        for z in (4, 5, 6):
            g.set(x, 0, z, st("dirt"))
    for x in (4, 7):
        for z in (4, 5, 6):
            g.set(x, 1, z, fence())
    g.furn(2, 1, 6, hay())
    g.furn(6, 1, 6, hay())
    # the trough: three water blocks sunk into the aisle, herd marker, tack chest and hay store at the east wall
    for x in (2, 3, 4):
        g.set(x, 0, 2, water())
    g.furn(8, 1, 3, hh("herd_marker", facing="south"))
    g.furn(8, 1, 5, chest("west"))
    g.furn(8, 1, 6, hay())
    g.furn(8, 2, 6, hay())
    g.furn(8, 1, 4, barrel())
    ties(g, (3, 6), 4, 2, 6)
    for x in (3, 6):
        g.set(x, 3, 3, LANTERN_DOWN)
    finish("stable", g, (5, 1, 2), None, need_doors=2)


# ================================================================ 9. chapel 9x11: nave, stained glass, the memorial stone as the altar
def chapel():
    s = Style(plinth="stone_bricks", floor="stone_bricks", wall="white_terracotta", corner="spruce", beam="spruce", post=None, roof="stone_brick", roof_block="stone_bricks")
    g, F, perim, inner = build_house([(1, 1, 7, 9, "z")], 9, 11, s, 4, yw=3, windows=[(1, 3), (1, 6), (7, 3), (7, 6), (2, 1), (6, 1)], chimney=None, ceiling=False, lamp=True)
    cols = ["blue", "yellow"]
    for i, (x, z) in enumerate([(1, 3), (1, 6), (7, 3), (7, 6)]):
        g.set(x, 2, z, pane(cols[i % 2]))
    for i, x in enumerate((3, 4, 5)):
        for y in (2, 3):
            g.set(x, y, 9, pane(["blue", "yellow", "blue"][i]))
    g.set(4, 4, 1, pane("yellow"))   # the rose window in the front gable
    g.set(4, 5, 1, pane("blue"))
    g.set(3, 4, 1, pane("blue"))
    g.set(5, 4, 1, pane("blue"))
    # altar: memorial stone with candles
    g.furn(4, 1, 8, hh("memorial_stone", facing="north", dedicated=False, hero_kind=0))
    g.furn(3, 1, 8, small("candles", 3, on_table=False))
    g.furn(5, 1, 8, small("candles", 3, on_table=False))
    g.furn(2, 1, 8, small("candlestick", 3, on_table=False))
    g.furn(6, 1, 8, small("candlestick", 3, on_table=False))
    # aisle carpet and pews (benches), lanterns from the ridge
    for z in range(2, 8):
        g.furn(4, 1, z, st("red_carpet"))
    for z in (3, 5):
        for x in (2, 3, 5, 6):
            g.furn(x, 1, z, hh("bench", facing="north"))
    for z in (3, 6):
        g.set(4, 5, z, LANTERN_DOWN)
    g.set(4, 6, 1, st("stone_brick_wall"))
    finish("chapel", g, (4, 1, 4), {"memorial_stone": 1, "candles": 2})


# ================================================================ 10. school 11x8: classroom with desks, lectern, cradles, board and books
def school():
    s = Style(plinth="cobblestone", floor="spruce_planks", wall="birch_planks", corner="spruce", beam="spruce", post=None, roof="spruce", roof_block="spruce_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 6, "x")], 11, 8, s, 5, yw=3, windows=[(3, 1), (7, 1), (1, 3), (9, 3), (3, 7), (7, 7)], chimney=(10, 5))
    g.furn(5, 1, 5, st("lectern", facing="south", has_book=False, powered=False))
    for x in (3, 4, 6, 7):
        g.furn(x, 1, 5, st("bookshelf"))
    for x in (3, 7):
        g.furn(x, 2, 5, st("bookshelf"))
    g.furn(4, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(6, 2, 5, hh("wall_shelf", facing="north"))
    g.furn(2, 1, 5, hh("cradle", facing="east"))
    g.furn(2, 1, 4, hh("cradle", facing="east"))
    g.furn(8, 1, 5, hh("bulletin_board", facing="north"))
    for x in (3, 4, 6, 7):
        g.furn(x, 1, 3, hh("long_table", axis="x"))
        g.furn(x, 1, 2, hh("stool", facing="south"))
    g.furn(3, 2, 3, small("candles", 1))
    g.furn(7, 2, 3, small("mug", 1))
    for z in (2, 3, 4):
        g.furn(5, 1, z, hh("rug_blue", facing="north"))
    g.furn(8, 1, 3, hh("crate"))
    g.furn(8, 1, 4, st("chest", facing="west"))
    g.furn(5, 3, 3, LANTERN_DOWN)
    g.furn(3, 3, 4, LANTERN_DOWN)
    g.furn(7, 3, 4, LANTERN_DOWN)
    g.set(0, 1, 2, hh("bench", facing="east"))
    g.set(0, 1, 3, hh("bench", facing="east"))
    finish("school", g, (5, 1, 2), {"cradle": 2, "lectern": 1})


# ================================================================ 11. bathhouse 11x9: pool, cauldrons, stone rim, boiler
def bathhouse():
    s = Style(plinth="stone_bricks", floor="stone_bricks", wall="white_terracotta", corner="birch", beam="birch", post=None, roof="birch", roof_block="birch_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 7, "x")], 11, 9, s, 5, yw=3, windows=[(3, 1), (7, 1), (1, 4), (9, 4), (5, 8)], chimney=(10, 6), ceiling=False)
    # the pool: 4 x 3 water blocks sunk into the floor (one deep) with a stone rim on three sides; the front stays open to wade in
    for x in range(4, 8):
        for z in range(3, 6):
            g.set(x, 0, z, water())
    for x in range(3, 8):
        g.set(x, 1, 6, st("stone_brick_slab", type="bottom"))
    for z in range(3, 6):
        g.set(3, 1, z, st("stone_brick_slab", type="bottom"))
        g.set(8, 1, z, st("stone_brick_slab", type="bottom"))
    # hot water cauldrons: one in the back corner, one by the door
    g.furn(2, 1, 6, st("water_cauldron", level=3))
    g.furn(8, 1, 2, st("water_cauldron", level=3))
    # benches along the west wall, towel racks, flower boxes
    g.furn(2, 1, 3, hh("bench", facing="east"))
    g.furn(2, 1, 4, hh("bench", facing="east"))
    g.furn(2, 1, 5, hh("bench", facing="east"))
    g.furn(2, 2, 4, hh("wall_shelf", facing="east"))
    g.furn(2, 1, 2, hh("barrel_rack", facing="east"))
    for x in (4, 5, 6):
        g.furn(x, 1, 2, hh("rug_blue", facing="north"))
    # the boiler in the back-east corner behind the pool rim
    g.furn(8, 1, 6, furnace("furnace", "west"))
    ties(g, (4, 7), 3, 2, 6)
    for (x, z) in ((4, 4), (7, 4)):
        g.set(x, 2, z, LANTERN_DOWN)
    finish("bathhouse", g, (5, 1, 2), {"water_cauldron": 2})


# ================================================================ 12. library 11x9: tall reading hall, bookshelf walls, lectern
def library():
    s = Style(plinth="stone_bricks", floor="spruce_planks", wall="stone_bricks", corner="spruce", beam="spruce", post="spruce", roof="oak", roof_block="oak_planks")
    g, F, perim, inner = build_house([(1, 1, 9, 7, "x")], 11, 9, s, 5, yw=4, windows=[(3, 1, (2, 3)), (7, 1, (2, 3)), (1, 4, (2, 3)), (9, 4, (2, 3))], chimney=(10, 6), ceiling=False)
    # bookshelf wall at the back (two blocks of three columns, 2 high) and two on the west wall: 14 in all
    for x in (2, 3, 4, 6, 7, 8):
        for y in (1, 2):
            g.furn(x, y, 6, st("bookshelf"))
    for y in (1, 2):
        g.furn(2, y, 4, st("bookshelf"))
    g.furn(5, 1, 6, st("lectern", facing="south", has_book=False, powered=False))
    g.furn(5, 2, 6, hh("wall_shelf", facing="north"))
    for x in (2, 3, 4, 6, 7, 8):
        g.furn(x, 3, 6, hh("wall_shelf", facing="north"))
    # reading tables with chairs and candlesticks, a rug runner
    for tx in (3, 7):
        g.furn(tx, 1, 3, hh("round_table"))
        g.furn(tx, 2, 3, small("candlestick", 1))
        g.furn(tx - 1, 1, 3, hh("chair", facing="east"))
        g.furn(tx + 1, 1, 3, hh("chair", facing="west"))
    for z in (2, 3, 4, 5):
        g.furn(5, 1, z, hh("rug_red", facing="north"))
    g.furn(8, 1, 4, st("chest", facing="west"))
    g.furn(8, 1, 5, hh("crate"))
    ties(g, (3, 7), 4, 2, 6)
    for (x, z) in ((3, 4), (7, 4), (3, 2), (7, 2)):
        g.set(x, 3, z, LANTERN_DOWN)
    finish("library", g, (5, 1, 2), {"bookshelf": 12, "lectern": 1})


# ================================================================ 13. manor 11x9: two floors, four beds, hall with a fireplace
def manor():
    s = Style(plinth="stone_bricks", floor="oak_planks", wall="white_terracotta", corner="spruce", beam="spruce", post="spruce", roof="stone_brick", roof_block="stone_bricks")
    wins = [(3, 1, (2, 3)), (7, 1, (2, 3)), (3, 1, (5,)), (7, 1, (5,)), (1, 3, (2, 3)), (1, 5, (5,)), (9, 5, (5,)), (5, 7, (5,)), (3, 7, (2, 3)), (7, 7, (2, 3)), (9, 3, (2, 3))]
    g, F, perim, inner = build_house([(1, 1, 9, 7, "x")], 11, 9, s, 5, yw=6, windows=wins, chimney=(10, 5), awning=True, ceiling=False)
    # middle floor: a band of beams around, stairs along the back wall (x 2..5 at z 6) with the floor open above their lower part
    for (x, z) in perim:
        if "_log" in g.get(x, 4, z):
            continue
        g.set(x, 4, z, log("spruce", "x" if z in (1, 7) else "z"))
    for (x, z) in inner:
        if not (2 <= x <= 4 and z == 6):
            g.set(x, 4, z, st("oak_planks"))
    for i, x in enumerate((2, 3, 4, 5)):
        g.set(x, 1 + i, 6, stairs("oak", "east"))
    # ground floor: hall with a long table, chairs, rugs, fireplace on the east wall
    for x in (4, 5, 6):
        g.furn(x, 1, 4, hh("long_table", axis="x"))
    g.furn(4, 2, 4, small("plate_roast"))
    g.furn(5, 2, 4, small("candles", 3))
    g.furn(6, 2, 4, small("mug", 2))
    for x in (4, 6):
        g.furn(x, 1, 3, hh("chair", facing="south"))
        g.furn(x, 1, 5, hh("chair", facing="north"))
    for x in (4, 5, 6, 7):
        g.furn(x, 1, 2, hh("rug_red", facing="north"))
    g.furn(5, 1, 3, hh("rug_red", facing="north"))
    g.furn(5, 1, 5, hh("rug_red", facing="north"))
    # fireplace: stone brick surround with a campfire; the chimney stands behind it outside
    g.furn(8, 1, 3, st("stone_bricks"))
    g.furn(8, 1, 5, st("stone_bricks"))
    g.furn(8, 2, 3, st("stone_bricks"))
    g.furn(8, 2, 4, st("stone_bricks"))
    g.furn(8, 2, 5, st("stone_bricks"))
    g.furn(8, 1, 4, st("campfire", facing="west", lit=True, signal_fire=False, waterlogged=False))
    g.furn(7, 1, 3, hh("stool", facing="east"))
    g.furn(7, 1, 5, hh("stool", facing="east"))
    g.furn(2, 1, 2, chest("south"))
    g.furn(3, 1, 2, hh("crate"))
    g.furn(2, 2, 3, hh("wall_shelf", facing="east"))
    g.furn(8, 1, 2, barrel())
    g.furn(5, 3, 3, LANTERN_DOWN)
    g.furn(5, 3, 5, LANTERN_DOWN)
    # upstairs: four beds along the front wall (between the windows), night tables, a reading corner
    for x, c in ((2, "red"), (4, "red"), (6, "blue"), (8, "blue")):
        g.bed(x, 2, c, y=5)
    for x in (3, 5, 7):
        g.furn(x, 5, 2, hh("crate"))
    for x in (4, 5, 6, 7, 8):
        g.furn(x, 5, 4, hh("rug_blue", facing="north"))
    g.furn(8, 5, 5, hh("round_table"))
    g.furn(8, 6, 5, small("candles", 2))
    g.furn(7, 5, 5, hh("chair", facing="east"))
    g.furn(2, 5, 5, st("chest", facing="east"))
    g.furn(2, 6, 5, hh("wall_shelf", facing="east"))
    for (x, z) in ((3, 4), (7, 4)):   # lanterns hang from the ridge
        g.set(x, 8, z, LANTERN_DOWN)
    finish("manor", g, (5, 1, 2), {"campfire": 1}, need_doors=1)


BUILDERS = [woodshed, bakery, smithy, carpenter_shop, herbalist_hut, greenhouse, mason_yard, stable, chapel, school, bathhouse, library, manor]


def main():
    args = sys.argv[1:]
    for fn in BUILDERS:
        fn()
    if "--no-save" in args:
        return
    for n, g in OUT.items():
        g.save(n)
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
