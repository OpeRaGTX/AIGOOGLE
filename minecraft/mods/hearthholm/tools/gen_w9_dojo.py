#!/usr/bin/env python3
"""Wave W9: the samurai camp (a dojo) as a fort blueprint, forts/samurai_dojo.json + .meta.json.
Same frame as gen_g2_forts.py: x west->east, z from the gate (z=0), layer 0 = ground cover, layer 1 = ground level,
"north" in block states = towards the gate. Run: python tools/gen_w9_dojo.py"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_g2_forts import Fort  # noqa: E402
from gen_h2_blueprints import st  # noqa: E402

RED = st("red_terracotta")
TILE = st("deepslate_tiles")
POST = st("dark_oak_log", axis="y")
BEAM = st("dark_oak_log", axis="x")
PANEL = st("white_wool")
FLOOR = st("spruce_planks")
STONE = st("stone_bricks")
FENCE = "minecraft:dark_oak_fence"
SAKURA_LOG = st("cherry_log", axis="y")
SAKURA = st("cherry_leaves", distance=1, persistent=True, waterlogged=False)


def tile_stair(facing):
    return st("deepslate_tile_stairs", facing=facing, half="bottom", shape="straight", waterlogged=False)


def samurai_dojo():
    f = Fort("samurai_dojo", 17, 10, 17, 909)
    g = f.g
    f.ground(0, 0, 16, 16, (("gravel", 5), ("coarse_dirt", 3), ("moss_block", 2), ("podzol", 1)))
    f.path(7, 0, 9, 7, "polished_andesite")

    # low wall: a stone course with a dark fence on top, the gate gap at the front
    ring = [(x, 0) for x in range(17)] + [(x, 16) for x in range(17)] + [(0, z) for z in range(1, 16)] + [(16, z) for z in range(1, 16)]
    for x, z in ring:
        if 6 <= x <= 10 and z == 0:
            continue
        g.set(x, 1, z, STONE)
        g.set(x, 2, z, FENCE)

    # torii gate over the path: two posts, a tie beam that runs past them, a red lintel and a black cap
    for x in (6, 10):
        for y in range(1, 5):
            g.set(x, y, 1, RED)
    for x in range(5, 12):
        if x not in (6, 10):
            g.set(x, 3, 1, RED)                     # nuki (tie beam)
        g.set(x, 5, 1, RED)                         # shimaki (lintel)
    for x in range(4, 13):
        g.set(x, 6, 1, st("blackstone_slab", type="bottom", waterlogged=False))   # kasagi (cap)
    g.set(8, 4, 1, st("black_wool"))                # gakuzuka (the name plaque)

    # stone lanterns along the path
    for x in (5, 11):
        g.set(x, 1, 5, st("andesite_wall", up=True, north="none", south="none", east="none", west="none", waterlogged=False))
        g.set(x, 2, 5, st("lantern", hanging=False, waterlogged=False))
        g.set(x, 3, 5, st("stone_brick_slab", type="bottom", waterlogged=False))

    # sakura trees in the front corners
    for tx, tz in ((2, 3), (14, 3)):
        for y in range(1, 4):
            g.set(tx, y, tz, SAKURA_LOG)
        for y in (3, 4, 5):
            r = 2 if y < 5 else 1
            for dz in range(-r, r + 1):
                for dx in range(-r, r + 1):
                    if abs(dx) == r and abs(dz) == r and r > 1:
                        continue
                    x, z = tx + dx, tz + dz
                    if 0 <= x < 17 and 0 < z < 16 and g.get(x, y, z) == "minecraft:air":
                        g.set(x, y, z, SAKURA)
        g.set(tx, 6, tz, SAKURA)

    # training straw dummies in the yard
    for x in (3, 13):
        g.set(x, 1, 6, st("hay_block", axis="y"))
        g.set(x, 2, 6, st("carved_pumpkin", facing="north"))

    # the dojo hall x 3..13, z 8..15
    for z in range(8, 16):
        for x in range(3, 14):
            g.set(x, 0, z, FLOOR)
    for z in range(8, 16):
        for x in range(3, 14):
            edge_x, edge_z = x in (3, 13), z in (8, 15)
            if not (edge_x or edge_z):
                continue
            for y in range(1, 4):
                if z == 8 and 7 <= x <= 9 and y <= 2:
                    continue                          # the wide door
                post = (edge_x and edge_z) or (edge_z and x % 3 == 0) or (edge_x and z % 3 == 2)
                g.set(x, y, z, POST if post else PANEL)
    for x in range(3, 14):                            # beam over the door row
        g.set(x, 3, 8, BEAM)

    # hipped tile roof, tier by tier
    tiers = [(2, 14, 7, 16), (3, 13, 8, 15), (4, 12, 9, 14), (5, 11, 10, 13), (6, 10, 11, 12)]
    for i, (x0, x1, z0, z1) in enumerate(tiers):
        y = 4 + i
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                edge = x in (x0, x1) or z in (z0, z1)
                corner = x in (x0, x1) and z in (z0, z1)
                if not edge or corner or i == len(tiers) - 1:
                    g.set(x, y, z, TILE)
                elif z == z0:
                    g.set(x, y, z, tile_stair("south"))
                elif z == z1:
                    g.set(x, y, z, tile_stair("north"))
                elif x == x0:
                    g.set(x, y, z, tile_stair("east"))
                else:
                    g.set(x, y, z, tile_stair("west"))
    for x in range(6, 11):
        g.set(x, 9, 11, st("deepslate_tile_slab", type="bottom", waterlogged=False))
        g.set(x, 9, 12, st("deepslate_tile_slab", type="bottom", waterlogged=False))

    # inside: a weapon wall, mats, lanterns, the chest at the back
    for x in range(5, 12):
        for z in range(10, 14):
            if (x + z) % 2 == 0:
                g.set(x, 1, z, st("green_carpet"))
    for x in (4, 12):
        g.set(x, 1, 14, st("lantern", hanging=False, waterlogged=False))
    g.set(6, 1, 14, st("barrel", facing="up", open=False))
    g.set(10, 1, 14, st("barrel", facing="up", open=False))
    f.chest(8, 1, 14, "dojo")
    g.set(8, 2, 15, st("red_wool"))                   # a red scroll on the back wall

    f.m.pop("banner")                                  # no war banner: a dojo cannot be taken as an outpost
    f.m["garrison"] = [[6, 1, 4], [10, 1, 4], [8, 1, 6], [5, 1, 11], [11, 1, 11], [8, 1, 12]]
    f.save()


if __name__ == "__main__":
    samurai_dojo()
    print("samurai_dojo written")
