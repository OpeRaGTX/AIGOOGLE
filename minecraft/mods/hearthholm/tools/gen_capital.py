#!/usr/bin/env python3
"""Royal capital • The Fountain Court. A 224×224 city, its marches and tournament grounds.

Writes src/main/resources/data/hearthholm/capital/capital.bin (gzip: palette + RLE of the voxels + the design
surface) and capital_marks.json (spawn point, arena, NPC spots, plinths, race gates, ...). The mod pastes it with
/hearthholm spawn build (Capital.Job), blending the outer ring into the landscape around it.
Run from tools/: python3 gen_capital.py [--preview]   (--preview writes a top-down map to the scratchpad)

Local coordinates: x east, z south, both -112..111; y = 0 is the ground level, the box spans y -12..59.
"""
import gzip
import io
import json
import math
import os
import random
import struct
import sys

import numpy as np

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "data", "hearthholm", "capital")
W = 224            # x and z size
YB = -12           # lowest y of the box
H = 72             # box height
HALF = W // 2
MARGIN = 12        # outer ring blended into the landscape by the mod
rnd = random.Random(72419)

# ------------------------------------------------------------------ voxels and palette
PALETTE = ["minecraft:air"]
PIDX = {"minecraft:air": 0}
G = np.zeros((W, H, W), dtype=np.int16)          # [x][y][z]
SURF = np.zeros((W, W), dtype=np.int16)          # design surface y per column
MARKS = {"npc": [], "guard_path": [], "plinths": [], "race_gates": [], "archery": {}, "banners": [], "animals": [],
         "lights": []}


def st(name, **props):
    ns = "hearthholm" if name.startswith("hh:") else "minecraft"
    name = name[3:] if name.startswith("hh:") else name
    if props:
        return f"{ns}:{name}[" + ",".join(f"{k}={str(v).lower()}" for k, v in sorted(props.items())) + "]"
    return f"{ns}:{name}"


def pid(state):
    i = PIDX.get(state)
    if i is None:
        i = len(PALETTE)
        PALETTE.append(state)
        PIDX[state] = i
    return i


def inside(x, y, z):
    return -HALF <= x < HALF and YB <= y < YB + H and -HALF <= z < HALF


def setb(x, y, z, state):
    if not inside(x, y, z):
        raise ValueError(f'outside capital: {(x, y, z)} {state}')
    G[x + HALF, y - YB, z + HALF] = pid(state)


def getb(x, y, z):
    if not inside(x, y, z):
        return "minecraft:air"
    return PALETTE[G[x + HALF, y - YB, z + HALF]]


def isair(x, y, z):
    return getb(x, y, z) == "minecraft:air"


def fill(x0, y0, z0, x1, y1, z1, state):
    xa, xb = sorted((x0, x1)); ya, yb = sorted((y0, y1)); za, zb = sorted((z0, z1))
    if not (inside(xa, ya, za) and inside(xb, yb, zb)):
        raise ValueError(f"outside capital: {(xa, ya, za)}..{(xb, yb, zb)}")
    G[xa + HALF:xb + HALF + 1, ya - YB:yb - YB + 1, za + HALF:zb + HALF + 1] = pid(state)


def pick(*weighted):
    """pick(("a", 5), ("b", 1)) -> a random state by weight."""
    tot = sum(w for _, w in weighted)
    r = rnd.random() * tot
    for s, w in weighted:
        r -= w
        if r <= 0:
            return s
    return weighted[-1][0]


# ------------------------------------------------------------------ orientation
DIRS = ["north", "east", "south", "west"]
DV = {"north": (0, -1), "east": (1, 0), "south": (0, 1), "west": (-1, 0)}


def turn(d, n):
    return DIRS[(DIRS.index(d) + n) % 4]


def rot_state(s, n):
    """Rotates facing/axis/connection properties of a state string by n clockwise quarter turns."""
    if n % 4 == 0 or "[" not in s:
        return s
    head, props = s[:-1].split("[")
    out = {}
    for kv in props.split(","):
        k, v = kv.split("=")
        if k == "facing" and v in DIRS:
            v = turn(v, n)
        elif k in DIRS:
            k = turn(k, n)
        elif k == "axis" and v in ("x", "z") and n % 2:
            v = "z" if v == "x" else "x"
        out[k] = v
    return head + "[" + ",".join(f"{k}={v}" for k, v in sorted(out.items())) + "]"


class Frame:
    """A building's local frame: u to the right (seen from the street), v going back from the front, y up.
    The front faces `facing`; (ox, oz) is the world position of local (0, 0)."""

    def __init__(self, ox, oz, facing, y0=0):
        self.ox, self.oz, self.y0 = ox, oz, y0
        self.n = DIRS.index(facing)          # turns from local north
        self.facing = facing

    def w(self, u, v):
        # local north = front; local (u, v): u east, v south before the rotation
        x, z = u, v
        for _ in range(self.n):
            x, z = -z, x
        return self.ox + x, self.oz + z

    def set(self, u, y, v, state):
        x, z = self.w(u, v)
        setb(x, self.y0 + y, z, rot_state(state, self.n))

    def get(self, u, y, v):
        x, z = self.w(u, v)
        return getb(x, self.y0 + y, z)

    def fill(self, u0, y0, v0, u1, y1, v1, state):
        for u in range(min(u0, u1), max(u0, u1) + 1):
            for v in range(min(v0, v1), max(v0, v1) + 1):
                for y in range(min(y0, y1), max(y0, y1) + 1):
                    self.set(u, y, v, state)

    def d(self, local_dir):
        """World direction of a local direction ('north' = the front)."""
        return turn(local_dir, self.n)


# ------------------------------------------------------------------ materials
def paving():
    return pick((st("stone_bricks"), 45), (st("polished_andesite"), 32), (st("andesite"), 8),
                (st("cracked_stone_bricks"), 4), (st("smooth_stone"), 16))


def wall_stone():
    return pick((st("stone_bricks"), 60), (st("cracked_stone_bricks"), 10), (st("mossy_stone_bricks"), 9), (st("andesite"), 6),
                (st("cobblestone"), 5))


def foundation_stone():
    return pick((st("cobblestone"), 5), (st("mossy_cobblestone"), 2), (st("stone_bricks"), 4), (st("andesite"), 2))


AIR = "minecraft:air"
GRASS = st("grass_block", snowy="false")
DIRT = st("dirt")
LOG_Y = st("stripped_dark_oak_log", axis="y")
LOG_X = st("stripped_dark_oak_log", axis="x")
LOG_Z = st("stripped_dark_oak_log", axis="z")
PLASTER = st("hh:plaster")
LANTERN = st("lantern", hanging="false", waterlogged="false")
LANTERN_H = st("lantern", hanging="true", waterlogged="false")


def stairs(mat, facing, half="bottom", shape="straight"):
    return st(mat, facing=facing, half=half, shape=shape, waterlogged="false")


def slab(mat, typ="bottom"):
    return st(mat, type=typ, waterlogged="false")


ROOFS = {
    "royal": ("hh:royal_tile_stairs", "hh:royal_tile_slab", "hh:royal_tiles"),
    "slate": ("hh:slate_tile_stairs", "hh:slate_tile_slab", "hh:slate_tiles"),
    "spruce": ("spruce_stairs", "spruce_slab", "spruce_planks"),
}



# The 12-block grading band is terrain only. No building, NPC or checkpoint is
# placed there: its columns can move independently when the operator builds.
WALL = 64
PLAZA_R = 27
KEEP = (71, -87, 9)
STONE = st("stone_bricks")
CAP = st("chiseled_stone_bricks")
BAND = st("polished_andesite")
WHITE = st("smooth_stone")
BLUE = st("blue_concrete")
GOLD = st("yellow_concrete")
GILT = st("gold_block")
TIMBER = st("spruce_planks")
DARK = st("dark_oak_planks")
POST = st("dark_oak_fence")
CHAIN = st("iron_chain", axis="y", waterlogged=False)
WATER = st("water", level=0)
BRICK = st("deepslate_bricks")
EDGE = slab("stone_brick_slab")
CRATE = st("hh:crate")
BALE = st("hay_block", axis="y")
LEAF = st("oak_leaves", persistent=True, distance=1, waterlogged=False)
BLOSSOM = st("flowering_azalea_leaves", persistent=True, distance=1, waterlogged=False)
FLOWERS = ("red_tulip", "poppy", "white_tulip", "cornflower", "oxeye_daisy", "orange_tulip")
SIDES = (-1, 1)


def up(x, z, low, high, state):
    if low <= high:
        fill(x, low, z, x, high, z, state)


def mark(kind, x, z, y=1):
    MARKS["npc"].append({"kind": kind, "pos": [x, y, z]})


def pennant(x, y, z, colour="blue"):
    # Banner designs/patterns require block-entity data and are placed in post().
    MARKS["banners"].append({"pos": [x, y, z], "color": colour, "wall": False})


def signpost(x, z, facing, y=1):
    setb(x, y, z, st("hh:signpost", facing=facing))
    MARKS.setdefault("signposts", []).append([x, y, z])


def lantern(x, top, z, drop=1):
    """Suspended fixture, 'top' is the lowest full block in the supporting beam."""
    up(x, z, top - drop + 1, top - 1, CHAIN)
    setb(x, top - drop, z, LANTERN_H)


def river_z(x):
    return -76 + 2.1 * math.sin(x / 13) + 5.3 * math.exp(-((x - 73) / 19) ** 2)


def hill_h(x, z):
    cx, cz, h = KEEP
    # A low, rocky bluff; the south retaining wall keeps the reach below it clear.
    dx, dz = max(0, abs(x - cx) - 9), max(0, abs(z - cz) - 9)
    slope = max(0, math.hypot(dx, dz) - 3)
    return round(h * max(0, 1 - slope / 12))


def terrain():
    G[:, :4, :] = pid(st("deepslate"))
    G[:, 4:-YB - 3, :] = pid(st("stone"))
    for x in range(-HALF, HALF):
        for z in range(-HALF, HALF):
            ix, iz = x + HALF, z + HALF
            top = hill_h(x, z)
            # Both river heads close *before* the blend ring, even on a cliff.
            off = math.hypot(z - river_z(x), max(0, abs(x) - 92))
            width = 4.65 + math.sin(x / 11) - (1.3 if x >= 54 else 0)
            if off < width and (z >= -74 or x < 54):
                bed = -4 if off + 1.4 < width else -3
                up(x, z, -8, bed - 1, st("stone"))
                setb(x, bed, z, pick((st("gravel"), 4), (st("sand"), 2), (st("clay"), 1)))
                up(x, z, bed + 1, -1, WATER)
                top = -1
            else:
                if top:
                    up(x, z, -8, top - 3, st("stone"))
                up(x, z, top - 2, top - 1, DIRT)
                bank = off < width + 1.5
                setb(x, top, z, pick((st("gravel"), 1), (st("sand"), 2), (GRASS, 3)) if bank else GRASS)
            SURF[ix, iz] = top


def road(x0, z0, x1, z1, material=None):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for z in range(min(z0, z1), max(z0, z1) + 1):
            setb(x, 0, z, material or paving())


def streets():
    # Cathedral walk and plaza are deliberately broad. The two northern gates and
    # the dividing street leave a sightline to the river on either side of the clock.
    for x in range(-68, 69):
        for z in range(-68, 69):
            ax, az = abs(x), abs(z)
            rim = max(ax, az)
            if 57 <= rim <= 60 or (ax <= 11 and 19 <= z <= 56):
                setb(x, 0, z, paving())
            if (ax <= 5 and z >= 17) or (az <= 5 and ax >= 16):
                dist, length = (ax, az) if z >= 17 else (az, ax)
                s = (BRICK if dist == 5 else WHITE if dist == 4 else
                     CAP if dist == 0 and length % 5 == 0 else paving())
                setb(x, 0, z, s)
            if -68 <= z <= -16:
                c = min(14, round(8 + (-z - 16) * 0.25))
                if abs(ax - c) <= 4:
                    setb(x, 0, z, BAND if abs(ax - c) == 4 else paving())
    for d in SIDES:
        # Open lanes connect each district to the ring road and to the plaza.
        road(d * 7, -23, d * 58, -18)
        road(d * 54, -56, d * 58, 56)
        road(d * 26, 5, d * 29, 57)
        road(d * 7, 28, d * 56, 30)
        road(d * 8, 43, d * 57, 46)
        road(d * 19, -55, d * 55, -54)
        road(d * 19, -56, d * 21, -23)
        road(d * 7, 7, d * 53, 10)
        road(d * 29, 18, d * 56, 20)
        road(d * 20, 19, d * 24, 54)
    road(-16, -58, 16, -52)


# ---------------------------------------------------------------------------- detail kit
def lamp(x, z, y=1, facing="south"):
    setb(x, y, z, st("hh:lamp_post", facing=facing, lit="true"))


def tree(x, z, y=1, kind="oak", r=2.6, trunk=4):
    logs = {"oak": "oak_log", "birch": "birch_log", "spruce": "spruce_log", "cherry": "cherry_log", "dark": "dark_oak_log"}
    leaves = {"oak": "oak_leaves", "birch": "birch_leaves", "spruce": "spruce_leaves", "cherry": "cherry_leaves", "dark": "dark_oak_leaves"}
    leaf = st(leaves[kind], distance="1", persistent="true", waterlogged="false")
    for dy in range(trunk):
        setb(x, y + dy, z, st(logs[kind], axis="y"))
    cy = y + trunk
    rr = int(math.ceil(r))
    for dx in range(-rr, rr + 1):
        for dz in range(-rr, rr + 1):
            for dy in range(-rr, rr + 1):
                d = math.sqrt(dx * dx + dz * dz + (dy * 1.25) ** 2)
                if d <= r + rnd.uniform(-0.35, 0.2) and isair(x + dx, cy + dy, z + dz):
                    setb(x + dx, cy + dy, z + dz, leaf)
    setb(x, cy, z, st(logs[kind], axis="y"))



def lamp_standard(x, z, y=1):
    """Tall corner beacon; small street lights use the existing iron lamp model."""
    setb(x, y, z, CAP)
    up(x, z, y + 1, y + 3, POST)
    setb(x, y + 4, z, LANTERN)


def planter(x, z, east_west=True, size=5, tree_kind=None):
    """Low curbed island with colour at knee-height, not a solid wall of foliage."""
    for u in range(-(size // 2), size // 2 + 1):
        for v in (-1, 0, 1):
            xx, zz = (x + u, z + v) if east_west else (x + v, z + u)
            if abs(u) == size // 2 or v:
                setb(xx, 1, zz, EDGE)
            else:
                setb(xx, 0, zz, GRASS)
                setb(xx, 1, zz, st(rnd.choice(FLOWERS)))
    if tree_kind:
        tree(x, z, kind=tree_kind, r=2.35, trunk=5)


def bench(x, z, facing, y=1):
    setb(x, y, z, st("hh:bench", facing=facing))


def terrace_table(x, z, dish="plate_bread", y=1):
    setb(x, y, z, st("hh:round_table"))
    setb(x, y + 1, z, st("hh:" + dish, facing="north", count=1, on_table=True))
    bench(x - 1, z, "east", y)
    bench(x + 1, z, "west", y)


def flower_box(f, u, y, v, facing):
    f.set(u, y, v, st("hh:royal_flower_box", facing=facing))


def tapestry(f, u, y, v, outward="north"):
    # The two-block custom model extends into the cell below its anchor.
    f.set(u, y, v, st("hh:royal_tapestry", facing=outward))


def wagon(x, z, facing, goods=BALE):
    f = Frame(x, z, facing)
    for u in (-1, 1):
        f.fill(u, 1, -2, u, 1, 0, st("spruce_fence"))
        for v in (0, 3):
            f.set(2 * u, 1, v, st("stripped_spruce_log", axis="x"))
            f.set(2 * u, 2, v, slab("dark_oak_slab"))
    f.fill(-1, 1, 0, 1, 1, 3, TIMBER)
    for u in (-1, 0, 1):
        for v in (0, 1, 2, 3):
            f.set(u, 2, v, goods)
    for v in (1, 2):
        f.set(0, 3, v, goods)
    for u in SIDES:
        for v in (1, 2):
            f.set(u, 3, v, slab("spruce_slab"))


# ---------------------------------------------------------------------------- Fountain Court
def fountain():
    """Eight piers sit *off* the axes, so the water stays visible from all four streets."""
    piers = [(a * x, b * z) for a in SIDES for b in SIDES for x, z in ((7, 3), (3, 7))]
    for x in range(-10, 11):
        for z in range(-10, 11):
            a, b = sorted((abs(x), abs(z)), reverse=True)
            octagon = max(a, (a + b) / 1.4)
            if octagon < 8.5:
                setb(x, 0, z, BAND if octagon > 7.5 else WHITE)
            if octagon <= 3.65:
                setb(x, 0, z, st("prismarine_bricks"))
                if octagon > 2.4:
                    setb(x, 1, z, CAP if (a, b) == (3, 0) else STONE)
                else:
                    setb(x, 1, z, WATER)
            # Carved skirt under the eaves with an exposed annular timber beam.
            if 6.2 <= octagon <= 8.2:
                setb(x, 7, z, LOG_X if abs(z) > abs(x) else LOG_Z)
            if 7.25 < octagon <= 9.3:
                setb(x, 8, z, GILT if b in (0, 4) and a == 9 else CAP if b == 3 else STONE)
            # Closed lap seams and a low, deeply projecting tiled roof. Only the
            # first and last courses are filled; the rest is hollow, not solid ore.
            for i, radius in enumerate((9.4, 8.0, 6.8, 5.5, 4.5, 3.6, 2.55, 1.5)):
                d = radius - octagon
                if d < 0 or (i not in (0, 7) and d > 2.7):
                    continue
                y = 9 + i
                fc = ("west" if x > 0 else "east") if abs(x) >= abs(z) else ("north" if z > 0 else "south")
                tile = stairs("hh:royal_tile_stairs", fc) if d < 1 else st("hh:royal_tiles")
                setb(x, y, z, tile)
    for x, z in piers:
        xnorm, znorm = (1 if x > 0 else -1), (1 if z > 0 else -1)
        dx, dz = (xnorm, 0) if abs(x) > abs(z) else (0, znorm)
        fc = ("east" if dx > 0 else "west") if dx else ("south" if dz > 0 else "north")
        for y, material in enumerate((STONE, CAP, LOG_Y, LOG_Y, LOG_Y, GILT, LOG_Y, CAP), start=1):
            setb(x, y, z, material)
        for u, v, facing in ((1, 0, "west"), (-1, 0, "east"), (0, -1, "south"), (0, 1, "north")):
            setb(x + u, 1, z + v, stairs("stone_brick_stairs", facing))
            setb(x + u, 6, z + v, stairs("dark_oak_stairs", facing, "top"))
        setb(x + dx, 5, z + dz, st("hh:royal_tapestry", facing=fc))
        setb(x + 2 * dx, 8, z + 2 * dz, GILT)
        lantern(x - dx * 2, 9, z - dz * 2, 4)
    for x, z in ((0, 7), (0, -7), (7, 0), (-7, 0)):
        lantern(x, 7, z, 2)
    # Luminous inlaid basin. The water's four orthogonal neighbours are solid;
    # the spring has no free source at the top that could spill into the court.
    setb(0, 1, 0, st("sea_lantern"))
    setb(0, 2, 0, st("prismarine_wall"))
    setb(0, 3, 0, st("sea_lantern"))
    for dx, dz in DV.values():
        setb(dx, 3, dz, slab("prismarine_brick_slab", "top"))
    setb(0, 4, 0, GILT)
    lantern(0, 9, 0, 3)
    up(0, 0, 16, 17, GILT)
    up(0, 0, 18, 19, POST)
    setb(0, 20, 0, GILT)
    setb(0, 21, 0, st("end_rod", facing="up"))


def stall(x, z, facing, blue, index):
    """Front centre (x,z). Each counter leaves an unobstructed staffed bay behind."""
    f = Frame(x, z, facing)
    shade = "hh:blue_awning" if blue else "hh:gold_awning"
    f.fill(-3, 0, -1, 3, 0, 3, BAND)
    for u in range(-3, 4):
        for v in range(-1, 4):
            if v == -1:
                s = stairs(shade + "_stairs" if u % 2 else "quartz_stairs", "south")
            elif v in (0, 3):
                s = st("blue_wool" if blue else "yellow_wool") if u % 2 else st("white_wool")
            else:
                s = slab(shade + "_slab" if u % 2 else "quartz_slab")
            f.set(u, 4 if v not in (1, 2) else 5, v, s)
            if v in (1, 2):
                f.set(u, 4, v, LOG_X)
    for u in SIDES:
        for v in (0, 3):
            f.fill(u * 3, 1, v, u * 3, 3, v, POST)
        f.set(u * 2, 1, 0, CRATE if (index + u) % 3 else BALE)
        f.set(u, 1, 0, st("hh:counter", facing="north"))
        item = ("plate_bread", "bottles", "mug", "plate_roast", "plate_fish")[(index + u) % 5]
        f.set(u, 2, 0, st("hh:" + item, count=1, facing="north", on_table=True))
        f.set(u * 2, 3, 1, LANTERN_H)
    f.set(0, 1, 0, st("hh:market_stall", facing="north"))
    f.set(-2, 1, 3, CRATE)
    f.set(2, 1, 3, st("hh:barrel_rack", facing="north"))
    mark("merchant", *f.w(0, 1))


def plaza():
    for x in range(-PLAZA_R, PLAZA_R + 1):
        for z in range(-PLAZA_R, PLAZA_R + 1):
            r = math.hypot(x, z)
            if r > PLAZA_R + 0.5:
                continue
            a = math.atan2(z, x)
            ax, az = sorted((abs(x), abs(z)))
            if 14.65 <= r < 15.7:
                # Court colours alternate in measured runs, not voxel noise.
                stone = BLUE if math.cos(16 * a) > -0.28 else GOLD
            elif 13.5 <= r < 14.65 or 15.7 <= r < 16.45:
                stone = WHITE
            elif 9.3 <= r < 10.3 or 24.5 <= r < 25.45:
                stone = BAND
            elif ax + abs(az - 12) <= 2:
                stone = CAP if ax == 0 and az == 12 else GOLD if ax == 0 else st("smooth_sandstone")
            elif az - ax <= 1 and 10 < r < 14:
                stone = st("smooth_sandstone")
            elif r < 13.5:
                stone = WHITE if (ax + az) % 5 else BAND
            else:
                stone = paving()
            setb(x, 0, z, stone)
    fountain()
    for a in SIDES:
        for b in SIDES:
            # Four curved garden islands. Keep axes and both diagonal shopping
            # approaches open, and keep crowns behind the benches and the roof.
            for u in range(8, 18):
                for v in range(8, 18):
                    r = math.hypot(u, v)
                    if not 17.3 <= r <= 20.5:
                        continue
                    x, z = a * u, b * v
                    if u in (8, 17) or v in (8, 17) or r < 18 or r > 19.7:
                        setb(x, 1, z, EDGE)
                    else:
                        setb(x, 0, z, GRASS)
                        setb(x, 1, z, st(rnd.choice(FLOWERS)) if u % 3 else LEAF)
            tree(a * 13, b * 13, r=2.3, trunk=5)
            for k in (9, 10, 11):
                bench(a * k, b * 13, "north" if b > 0 else "south")
                bench(a * 13, b * k, "west" if a > 0 else "east")
            lamp_standard(a * 16, b * 7)
            lamp_standard(a * 7, b * 16)
            stall(a * 22, b * 9, "west" if a > 0 else "east", a != b, a + b + 3)
        stall(a * 12, 22, "north", a > 0, a + 2)
        planter(a * 6, 25, east_west=False, size=7)
        for z in (22, 28):
            setb(a * 6, 1, z, CAP)
            setb(a * 6, 2, z, LANTERN)
        for x in (-3, 3):
            bench(x, a * 20, "north" if a == 1 else "south")
    MARKS["plaza"] = [0, 1, 10]
    for x, z in ((-4, 11), (5, 12), (10, 2), (-11, -3), (12, -4), (-5, -10)):
        mark("townsfolk", x, z)
    signpost(4, 23, "south")
    MARKS["signpost"] = MARKS["signposts"][0]


def arrival():
    """The parade arch is a raised overlook, not an empty spawn at the end of a street."""
    for z in range(31, 42):
        h = min(3, z - 30, 42 - z)
        for x in range(-8, 9):
            up(x, z, 1, h - 1, STONE)
            if 34 <= z <= 38:
                s = (BLUE if abs(x) in (4, 5) else GILT if abs(x) == 3 else
                     CAP if (abs(x) + abs(z - 36)) % 4 == 0 else WHITE)
            else:
                fc = "south" if z < 36 else "north"
                s = stairs("hh:royal_tile_stairs" if abs(x) == 4 else "stone_brick_stairs", fc)
            setb(x, h, z, s)
            if abs(x) in (7, 8):
                setb(x, h, z, STONE)
                setb(x, h + 1, z, EDGE if abs(x) == 7 else LEAF)
    for a in SIDES:
        x = a * 7
        fill(x - 1, 4, 35, x + 1, 12, 37, STONE)
        for u in (-1, 0, 1):
            for z in (35, 37):
                up(x + u, z, 5, 11, LOG_Y if u else PLASTER)
                setb(x + u, 12, z, CAP)
        for z, fc in ((34, "north"), (38, "south")):
            setb(x, 11, z, st("hh:royal_tapestry", facing=fc))
            setb(x, 8, z, GILT)
            lantern(x, 8, z, 2)
        for z in (31, 41):
            setb(x, 2, z, CAP)
            setb(x, 3, z, LANTERN)
        for u in range(3):
            for z in range(35, 38):
                setb(a * (5 - u), 10 + u, z, stairs("dark_oak_stairs", "east" if a > 0 else "west", "top"))
                up(a * (5 - u), z, 11 + u, 12, TIMBER)
    fill(-8, 13, 35, 8, 13, 37, LOG_X)
    for v in range(4):
        for a in SIDES:
            for x in range(-9, 10):
                setb(x, 14 + v, 36 + a * (3 - v), stairs("hh:slate_tile_stairs", "north" if a > 0 else "south")
                     if v < 3 else slab("hh:slate_tile_slab"))
            if v < 3:
                fill(-8, 14 + v, 34 + v, 8, 14 + v, 38 - v, DARK)
    for x in (-7, 7):
        setb(x, 17, 36, GILT)
        up(x, 36, 18, 19, POST)
        pennant(x, 20, 36)
    for x in (-3, 3):
        lantern(x, 13, 36, 3)
    MARKS["spawn"] = {"pos": [0, 4, 36], "yaw": 180.0}


# ---------------------------------------------------------------------------- street frontages
def house(x, z, facing, w=9, d=8, floors=2, roof="slate", trade=None, smoking=False):
    """A street-facing gable, deep eaves, supported flower boxes and furnished floors.

    The frame is centred on the front door. Facades rhythmically reveal stone,
    honey plaster and crossed timber behind the lower coloured window boxes.
    """
    assert w % 2 and w >= 7 and d >= 6
    f = Frame(x, z, facing)
    radius, top = w // 2, floors * 4
    f.fill(-radius, 0, 0, radius, 0, d - 1, TIMBER)
    for u in range(-radius, radius + 1):
        for v in range(d):
            across, end = abs(u) == radius, v in (0, d - 1)
            if not (across or end):
                continue
            p = u if end else v
            post = (across and end) or (not end and v % 4 == 0) or (end and (abs(u) == 1 or abs(u) % 4 == 0))
            f.set(u, 0, v, STONE)
            for y in range(1, top + 1):
                if y == 1:
                    s = CAP if post else foundation_stone()
                elif y % 4 == 0:
                    s = LOG_X if end else LOG_Z
                elif post:
                    s = LOG_Y
                elif y % 4 == 1:
                    s = st("hh:timber_brace_left" if p % 2 else "hh:timber_brace_right")
                elif y % 4 == 2 and (p + v) % 3 == 0:
                    s = st("hh:timber_cross")
                else:
                    s = PLASTER
                f.set(u, y, v, s)
    for level in range(floors):
        base = level * 4
        if level:
            f.fill(-radius + 1, base, 1, radius - 1, base, d - 2, TIMBER)
        for u in SIDES:
            if radius >= 6:
                windows = (2, 3, 5)
            elif radius >= 4:
                windows = (2, 3)
            else:
                windows = (2,)
            for j, width in enumerate(windows):
                for v, direction in ((0, "north"), (d - 1, "south")):
                    # Lit street pairs, with some clear rear and side glass.
                    s = st("hh:leaded_window", facing=direction) if v == 0 else st("glass_pane")
                    f.fill(u * width, base + 2, v, u * width, base + 3, v, s)
                if level == 0 or j % 2 == 0:
                    flower_box(f, u * width, base + 1, -1, "north")
            for v in range(2, d - 2, 3):
                outward = "east" if u > 0 else "west"
                f.fill(u * radius, base + 2, v, u * radius, base + 3, v,
                       st("hh:leaded_window", facing=outward) if v == 2 else st("glass_pane"))
                flower_box(f, u * (radius + 1), base + 1, v, outward)
        # A real beam over the light, even on a single-storey house.
        f.fill(-radius + 1, base + 4, d // 2, radius - 1, base + 4, d // 2, LOG_X)
        f.set(0, base + 3, d // 2, LANTERN_H)
    for y, half in ((1, "lower"), (2, "upper")):
        f.set(0, y, 0, st("spruce_door", facing="south", half=half, hinge="left", powered=False, open=False))
    f.set(0, 0, -1, CAP)
    f.set(0, 0, -2, BAND)
    for u in range(-radius, radius + 1):
        f.set(u, 4, -1, LOG_X)
        if abs(u) in (radius, 1):
            f.set(u, 3, -1, stairs("dark_oak_stairs", "south", "top"))
    f.set(0, 3, -1, LANTERN_H)
    if trade in ("cook", "smith", "carpenter", "mason", "tavern"):
        f.set(1, 3, -1, st("hh:sign_" + trade, facing="north"))
    elif trade == "exchange":
        tapestry(f, 0, 7, -1)
    elif floors > 1:
        f.fill(0, 6, 0, 0, 7, 0, st("hh:timber_cross"))
    # Slatted eaves, dark bargeboards and exposed central ridge beam.
    sm, sl, _ = ROOFS[roof]
    for k in range(radius + 2):
        y = top + 1 + k
        a = radius + 1 - k
        for v in (-1, d):
            for u in range(-a + 1, a):
                if abs(u) == a - 1:
                    f.set(u, y, v, stairs("dark_oak_stairs", "west" if u < 0 else "east", "top"))
        for v in (0, d - 1):
            for u in range(-a + 1, a):
                wall = LOG_Y if u == 0 else st("hh:timber_cross") if y == top + 1 else PLASTER
                if abs(u) == a - 1 and u:
                    wall = st("hh:timber_brace_left" if u < 0 else "hh:timber_brace_right")
                f.set(u, y, v, wall)
        for v in range(-1, d + 1):
            if a:
                for u in SIDES:
                    stairs_kind = "dark_oak_stairs" if v in (-1, d) else sm
                    f.set(a * u, y, v, stairs(stairs_kind, "west" if u == 1 else "east"))
            else:
                f.set(0, y, v, slab(sl))
                f.set(0, y - 1, v, LOG_Z)
    for u in SIDES:
        if radius >= 4:
            f.set(u, top + 2, 0, st("hh:leaded_window", facing="north"))
        f.set(radius * u, top, -1, LOG_Z)
    # Upstairs rooms have a ladder backed by solid planks, never a window.
    if floors > 1:
        u = radius - 1
        f.fill(u, 1, d - 1, u, top, d - 1, LOG_Y)
        f.fill(u, 1, d - 2, u, top - 1, d - 2, st("ladder", facing="north", waterlogged=False))
        for y in range(5, top, 4):
            f.set(-radius + 1, y, 1, st("hh:crate"))
            f.set(-radius + 1, y, 2, st("bookshelf"))
            for v, part in ((d - 2, "head"), (d - 3, "foot")):
                f.set(-radius + 1, y, v, st("blue_bed", facing="south", part=part, occupied=False))
            f.set(1, y, 2, st("hh:round_table"))
            f.set(0, y, 2, st("hh:chair", facing="east"))
            f.set(1, y + 1, 2, st("hh:candles", facing="south", count=1, on_table=True))
    # Brick flues are offset from the ladder; smoke is reserved for active hearths.
    cu, cv = -radius + 2, d - 3
    f.fill(cu, top + 1, cv, cu, top + radius + 2, cv, st("bricks"))
    f.set(cu, top + radius + 3, cv, st("campfire", facing="north", lit=True, signal_fire=False, waterlogged=False)
          if smoking else st("hh:chimney_cap", facing="north"))
    if trade not in ("tavern", "exchange"):
        for v in range(2, d - 2):
            f.set(-radius + 1, 1, v, st("hh:counter", facing="east"))
        f.set(-radius + 1, 2, 2, st("hh:plate_bread", count=1, facing="east", on_table=True))
        f.set(1, 1, d // 2, st("hh:round_table"))
        f.set(1, 1, d // 2 - 1, st("hh:chair", facing="south"))
        f.set(1, 1, d // 2 + 1, st("hh:chair", facing="north"))
        f.set(-radius + 1, 1, d - 2, st("hh:firewood_pile", facing="north"))
        f.set(0, 1, d - 2, st("bookshelf") if trade is None else st("hh:barrel_rack", facing="north"))
    return f


def districts():
    # Pre-planned footprints keep both frontages and alleys accessible. The eaves
    # of neighbouring houses never occupy a gate, a service block or an NPC stand.
    for a in SIDES:
        fc = "west" if a > 0 else "east"
        for b in SIDES:
            front = "north" if b > 0 else "south"
            house(a * 33, b * 9, front, 11, 8, trade="cook" if a == b else "carpenter", smoking=a == b)
            house(a * 49, b * 9, front, 11, 8, trade="mason" if b < 0 else "smith")
            planter(a * 41, b * 8, east_west=False, tree_kind="oak")
            lamp(a * 28, b * 5, facing=front)
            lamp(a * 38, b * 5, facing=front)
            lamp(a * 49, b * 5, facing=front)
            mark("townsfolk", a * 35, b * 5)
        # The row of lodges behind the stalls has its own front door and side lane.
        house(a * 17, 26, fc, 9, 8, floors=2, trade="smith" if a < 0 else "cook")
        house(a * 11, 54, fc, 7, 9, floors=2, trade="mason" if a > 0 else None)
        house(a * 33, 48, "north", 11, 8, floors=2)
        house(a * 48, 48, "north", 11, 8, floors=2, smoking=a > 0)
        planter(a * 41, 51, east_west=False, size=7, tree_kind="birch")
        lamp(a * 8, 49, facing=fc)
        planter(a * 7, 53, east_west=False, size=5)
        for x in (24, 30, 51):
            lamp(a * x, 45, facing="north")
        for x in (28, 50):
            lamp(a * x, -19, facing="south")
        for z in (-29, -39, -49):
            lamp(a * 9, z, facing="east" if a > 0 else "west")
        for z in (31, 44):
            lamp(a * 10, z, facing=fc)
        signpost(a * 49, 3, fc)
        mark("townsfolk", a * 11, 44)
    # The exchange and inn are both street-facing through a clear central aisle.
    f = house(-13, 39, "east", 13, 11, 2, trade="exchange")
    for u, name in ((-4, "auction_table"), (0, "contract_board"), (4, "state_treasury")):
        f.set(u, 1, 8, st("hh:" + name, facing="north"))
        f.set(u, 3, 9, st("hh:royal_tapestry", facing="north"))
    for u in (-4, 4):
        for v in range(2, 6):
            f.set(u, 1, v, st("hh:counter", facing="east" if u < 0 else "west"))
        f.set(u, 2, 4, st("hh:bottles", count=2, on_table=True, facing="north"))
    MARKS["exchange"] = [-16, 1, 39]
    f = house(13, 39, "west", 13, 11, 2, trade="tavern", smoking=True)
    for u in (-4, -2, 2, 4):
        f.set(u, 1, 9, st("hh:tavern_keg", facing="north"))
    for u in (-3, 3):
        for v in (3, 6):
            f.set(u, 1, v, st("hh:round_table"))
            f.set(u, 2, v, st("hh:plate_roast" if v == 3 else "hh:mug", count=1, facing="north", on_table=True))
            for off in SIDES:
                f.set(u + off, 1, v, st("hh:bench", facing="west" if off > 0 else "east"))
    for u, v in ((-4, 4), (3, 4), (2, 7)):
        mark("patron", *f.w(u, v))
    MARKS["tavern"] = [16, 1, 39]
    setb(11, 1, 42, st("hh:notice_board", facing="west"))
    # West grain exchange and covered market.
    road(-55, 19, -28, 42)
    for n, x in enumerate((-50, -41, -32)):
        stall(x, 23, "south", n % 2, n + 7)
        stall(x, 38, "north", (n + 1) % 2, n + 9)
    wagon(-49, 30, "north")
    wagon(-34, 31, "south", CRATE)
    for x in (-54, -45, -37, -28):
        lamp_standard(x, 26)
        lamp_standard(x, 35)
    for dx in SIDES:
        planter(-41 + dx * 3, 30, east_west=False, size=5)
        bench(-41 + dx, 30, "east" if dx < 0 else "west")
    mark("townsfolk", -47, 27)
    mark("townsfolk", -37, 33)
    # East: the summer theatre. A horseshoe of tables faces the proscenium;
    # the riser, both side approaches and the area behind the curtains are walkable.
    road(28, 19, 55, 42)
    fill(29, 0, 26, 50, 0, 41, TIMBER)
    for x in (30, 36, 42, 48):
        for z in (30, 35, 40):
            terrace_table(x, z, "plate_bread" if x % 4 else "mug")
    fill(30, 1, 20, 49, 1, 25, DARK)
    fill(31, 2, 20, 48, 6, 20, LOG_X)
    for x in range(31, 49):
        setb(x, 1, 26, stairs("spruce_stairs", "north"))
        setb(x, 6, 24, LOG_X)
        for z in range(20, 26):
            setb(x, 7, z, st("blue_wool") if x % 4 <= 1 else st("yellow_wool"))
        if x < 35 or x > 44:
            for y in range(2, 6):
                setb(x, y, 21, st("hh:theatre_curtain", facing="south", bottom=y % 2 == 0))
    for x in (31, 48):
        up(x, 24, 2, 6, LOG_Y)
    for x in (34, 39, 44):
        lantern(x, 6, 24)
    for x in (28, 51):
        for z in (28, 36, 42):
            lamp_standard(x, z)
    for x in (32, 46):
        mark("patron", x, 32)
    MARKS["stage"] = [39, 2, 23]


# ---------------------------------------------------------------------------- competitive quarter
def arena():
    """All spectator seating is outside the exact rectangular PvP bounds."""
    x0, x1, z0, z1 = -52, -22, -50, -28
    cx, cz = (x0 + x1) // 2, (z0 + z1) // 2
    for x in range(x0 - 5, x1 + 5):
        for z in range(z0 - 6, z1 + 7):
            dx, dz = abs(x - cx), abs(z - cz)
            if x0 <= x <= x1 and z0 <= z <= z1:
                material = (st("smooth_sandstone") if dx == 15 or dz == 11 or dx + dz == 5 else
                            st("sandstone") if x == cx or dz == 0 else st("sand"))
                setb(x, 0, z, material)
                continue
            # Four unobstructed entrances. Grandstands are stepped and have
            # dedicated access stairs on either side of their centre aisles.
            if dz <= 1 or dx <= 1:
                setb(x, 0, z, paving())
                continue
            distance = max(dx - 15, dz - 11)
            setb(x, 0, z, STONE)
            if distance == 1:
                setb(x, 1, z, CAP if (x + z) % 4 == 0 else STONE)
                setb(x, 2, z, POST)
            elif distance <= 5:
                north_south = dz - 11 >= dx - 15
                fc = ("north" if z < cz else "south") if north_south else ("west" if x < cx else "east")
                aisle = dx in (2, 3, 12) if north_south else dz in (2, 3)
                tier = distance - 1
                up(x, z, 1, tier - 1, STONE)
                setb(x, tier, z, stairs("stone_brick_stairs" if aisle else "spruce_stairs", fc))
            else:
                up(x, z, 1, 4, STONE)
                setb(x, 5, z, st("stone_brick_wall"))
    for side in SIDES:
        for zoff in (-2, 2):
            x, z = cx + side * 16, cz + zoff
            up(x, z, 1, 4, CAP)
            setb(x, 5, z, LANTERN)
        for off in (-2, 2):
            x, z = cx + off, cz + 12 * side
            up(x, z, 1, 4, CAP)
            setb(x, 5, z, LANTERN)
        # Four striped canopies. Full beams beneath every hoist, not a floating
        # row of half slabs. The centre passages are 3 blocks wide throughout.
        for s in SIDES:
            for i in range(3, 17):
                x = cx + s * i
                for j in range(13, 18):
                    z = cz + side * j
                    y = 8 + (j - 13) // 2
                    fabric = "hh:blue_awning_slab" if i % 6 < 3 else "hh:gold_awning_slab"
                    setb(x, y, z, slab(fabric, "top" if j % 2 == 0 else "bottom"))
                if i in (3, 9, 16):
                    z = cz + 17 * side
                    up(x, z, 5, 10, LOG_Y)
                    pennant(x, 11, z, "blue" if i % 2 else "yellow")
                    for j in range(13, 17):
                        setb(x, 7 + (j - 13) // 2, cz + side * j, LOG_Z)
                    lantern(x, 7, cz + side * 13, 1)
    tx, tz = -17, -26
    road(-20, -28, -15, -23)
    setb(tx, 1, tz, st("hh:tournament_table", facing="south"))
    for x in (tx - 2, tx + 2):
        lamp(x, tz, facing="south")
    MARKS["arena"] = {"lo": [x0, 1, z0], "hi": [x1, 8, z1], "table": [tx, 1, tz]}


def hall_of_fame():
    """Vaulted gallery, looking from the western colonnade towards the podium."""
    x0, x1, z0, z1 = 22, 54, -54, -26
    mid = (z0 + z1) // 2
    for x in range(x0 - 2, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            setb(x, 0, z, STONE)
            if x < x0:
                setb(x, 1, z, stairs("stone_brick_stairs", "east") if x == x0 - 1 else AIR)
                continue
            dz = abs(z - mid)
            surface = (GOLD if dz == 3 else BLUE if dz < 3 else
                       BAND if dz in (6, 11) or x % 6 == 0 else WHITE)
            setb(x, 1, z, surface)
    for z in (z0, z1):
        for x in range(x0, x1 + 1):
            up(x, z, 2, 9, LOG_Y if (x - 2) % 4 == 0 else PLASTER)
            if (x - 2) % 4 in (1, 2):
                up(x, z, 4, 7, st("hh:leaded_window", facing="north" if z == z0 else "south"))
            else:
                setb(x, 3, z, st("hh:timber_cross"))
            setb(x, 10, z, LOG_X)
    for z in range(z0, z1 + 1):
        up(x1, z, 2, 10, WHITE if z % 4 else st("quartz_pillar", axis="y"))
        for x in (x0, x1):
            setb(x, 11, z, CAP if z % 4 == 0 else STONE)
    # Four bays and a broad centre opening. Brass trim echoes the fountain.
    for z in (z0, z0 + 5, z0 + 10, z1 - 10, z1 - 5, z1):
        for x in (x0, x0 + 1):
            up(x, z, 2, 10, st("quartz_pillar", axis="y"))
            setb(x, 2, z, CAP)
            setb(x, 9, z, GILT)
            setb(x, 10, z, CAP)
        setb(x0 - 1, 8, z, st("hh:royal_tapestry", facing="west"))
    for x in range(x0, x1 - 1, 8):
        fill(x, 10, z0, x, 10, z1, LOG_Z)
        for dz in (-6, 0, 6):
            lantern(x, 10, mid + dz, 2 if dz else 4)
    # Crown of the gallery. A shallow hip, solid ceiling and a central lantern
    # strip avoid filling several thousand hidden blocks with solid roof tiles.
    fill(x0 - 1, 11, z0 - 1, x1 + 1, 11, z1 + 1, TIMBER)
    for i in range(8):
        y = 12 + i
        a, b = x0 - 1 + i, x1 + 1 - i
        c, d = z0 - 1 + i, z1 + 1 - i
        for x in range(a, b + 1):
            for z in range(c, d + 1):
                edge = min(x - a, b - x, z - c, d - z)
                if edge == 0:
                    fc = "south" if z == c else "north" if z == d else "east" if x == a else "west"
                    setb(x, y, z, stairs("hh:royal_tile_stairs", fc))
                elif edge == 1 or i == 7:
                    setb(x, y, z, st("hh:royal_tiles"))
    for dz in (-3, 3):
        fill(32, 20, mid + dz, 44, 20, mid + dz, LOG_X)
    fill(32, 20, mid - 2, 44, 20, mid + 2, st("glass"))
    fill(32, 21, mid, 44, 21, mid, slab("hh:royal_tile_slab"))
    for dz, h, cup in ((0, 3, "gold"), (-3, 2, "silver"), (3, 1, "bronze")):
        x, z = x1 - 4, mid + dz
        up(x, z, 2, h + 1, BAND)
        setb(x, h + 1, z, GILT if cup == "gold" else st("iron_block") if cup == "silver" else st("copper_block"))
        setb(x, h + 2, z, st(f"hh:season_cup_{cup}", facing="west"))
    for dz in (-5, 0, 5):
        setb(x1 - 1, 8, mid + dz, st("hh:royal_tapestry", facing="west"))
    for x in range(27, 48, 4):
        for z, fc in ((z0 + 5, "south"), (z1 - 5, "north")):
            setb(x, 2, z, BAND)
            setb(x, 3, z, CAP)
            MARKS["plinths"].append({"pos": [x, 4, z], "facing": fc})
            setb(x, 10, z, LOG_X)
            lantern(x, 10, z, 3)
    MARKS["hall"] = [x0 + 2, 2, mid]


def clock_court():
    # A central bell tower on the island between the two river roads. Open air
    # gallery at grade: no opaque wall on the line of sight beyond the fountain.
    road(-8, -55, 8, -21)
    for x in (-4, 4):
        for z in (-46, -38):
            up(x, z, 1, 8, STONE)
            setb(x, 1, z, CAP)
            setb(x, 7, z, GILT)
        for z in (-33, -51):
            planter(x, z, size=5, tree_kind="birch")
    fill(-5, 8, -47, 5, 8, -37, LOG_X)
    for a in SIDES:
        for s in SIDES:
            lantern(a * 3, 8, -42 + s * 3, 3)
    for x in range(-4, 5):
        for z in range(-46, -37):
            if max(abs(x), abs(z + 42)) == 4:
                up(x, z, 9, 17, LOG_Y if abs(x) == abs(z + 42) else PLASTER)
    for side in DIRS:
        dx, dz = DV[side]
        f = Frame(4 * dx, -42 + 4 * dz, side)
        for u in range(-3, 4):
            for v in range(-3, 4):
                r = math.hypot(u, v)
                if r <= 3.5:
                    tile = DARK if r > 2.55 else st("smooth_sandstone")
                    if (abs(u) == 3 and not v) or (abs(v) == 3 and not u):
                        tile = GILT
                    if (u == 0 and v >= 0) or (v == 0 and u in (1, 2)):
                        tile = BRICK
                    f.set(u, 13 + v, 0, tile)
        f.set(0, 13, -1, GILT)
        f.set(0, 9, -1, stairs("dark_oak_stairs", "south", "top"))
        f.set(0, 10, -1, LANTERN)
    fill(-5, 18, -47, 5, 18, -37, LOG_X)
    for x in (-3, 3):
        for z in (-45, -39):
            up(x, z, 19, 21, LOG_Y)
    fill(-3, 22, -45, 3, 22, -39, LOG_X)
    up(0, -42, 20, 21, GILT)
    hipped_cap(0, -42, 23, 4, "slate")
    pennant(0, 29, -42)
    signpost(4, -26, "south")


# ---------------------------------------------------------------------------- fortifications
def hipped_cap(x, z, base, r, kind="royal"):
    sm, _, block = ROOFS[kind]
    for k in range(r + 1):
        a, y = r - k, base + k
        if a == 0:
            setb(x, y, z, GILT)
            break
        for u in range(-a, a + 1):
            for v in range(-a, a + 1):
                dist = max(abs(u), abs(v))
                if dist == a:
                    face = ("north" if v > 0 else "south") if abs(v) >= abs(u) else ("west" if u > 0 else "east")
                    setb(x + u, y, z + v, stairs(sm, face))
                elif k == 0 or dist == a - 1:
                    setb(x + u, y, z + v, st(block))
    setb(x, base + r + 1, z, POST)


def bastion(x, z, radius, gallery, base=0, roof="slate"):
    """Chamfered stone tower with corbelled open lantern gallery and signal flag."""
    for dx in range(-radius, radius + 1):
        for dz in range(-radius, radius + 1):
            a, b = sorted((abs(dx), abs(dz)), reverse=True)
            if b == radius:
                continue
            xx, zz = x + dx, z + dz
            setb(xx, base, zz, STONE)
            shell = a == radius or b == radius - 1
            for y in range(1, gallery + 1):
                material = wall_stone() if shell else AIR
                if y in (1, 2, 8, gallery):
                    material = BRICK if y == 1 else CAP if y == 2 and b == 1 else STONE
                if b == 0 and a == radius and y in (4, 5, 11, 12):
                    material = st("iron_bars")
                setb(xx, base + y, zz, material)
    deck = base + gallery
    for u in SIDES:
        for v in SIDES:
            up(x + u * (radius - 1), z + v * (radius - 1), deck + 1, deck + 4, LOG_Y)
        for i in range(-radius + 1, radius):
            setb(x + u * radius, deck + 1, z + i, POST)
            setb(x + i, deck + 1, z + u * radius, POST)
        setb(x, deck + 2, z + radius * u, LANTERN)
        setb(x + radius * u, deck + 2, z, LANTERN)
    fill(x - radius, deck + 5, z - radius, x + radius, deck + 5, z + radius, DARK)
    lantern(x, deck + 5, z, 2)
    hipped_cap(x, z, deck + 6, radius + 1, roof)
    tip = deck + radius + 8
    setb(x, tip + 1, z, POST)
    pennant(x, tip + 2, z)


def gate(x, z, facing):
    f = Frame(x, z, facing)
    for u in (-8, 8):
        tx, tz = f.w(u, 2)
        bastion(tx, tz, 3, 12)
        tapestry(f, u, 7, -2)
        tapestry(f, u, 7, 6, "south")
        for k in (-1, 1):
            f.set(u + k, 3, -2, stairs("stone_brick_stairs", "south", "top"))
            f.set(u + k, 4, -2, LANTERN)
        mark("gate_guard", *f.w(5 * (1 if u > 0 else -1), 7))
    for v in range(-1, 6):
        for u in range(-5, 6):
            a = abs(u)
            underside = 7 if a <= 2 else 6 if a == 3 else 5 if a == 4 else 1
            if a < 5:
                f.set(u, 0, v, BAND if a == 4 else paving())
                f.fill(u, 1, v, u, underside - 1, v, AIR)
            f.fill(u, underside, v, u, 8, v, STONE)
            if a in (3, 4):
                f.set(u, underside, v, stairs("stone_brick_stairs", "west" if u < 0 else "east", "top"))
            elif a < 3 and v == 0:
                f.set(u, underside - 1, v, st("iron_bars"))
            if v in (-1, 5):
                if a == 0:
                    f.set(u, 7, v, GILT)
                f.set(u, 8, v, CAP if a % 2 == 0 else BAND)
                f.set(u, 9, v, STONE if a % 2 == 0 else EDGE)
        for u in (-4, 4):
            if v in (0, 4):
                f.set(u, 5, v, LOG_X)
                f.set(u, 4, v, LANTERN_H)
                tx, tz = f.w(u, v)
                MARKS["lights"].append([tx, 4, tz])
    for u in (-3, 3):
        f.set(u, 10, 0, LOG_Y)
        f.set(u, 9, 0, CAP)
        f.set(u, 11, 0, GILT)


def walls():
    t = WALL
    for side in DIRS:
        dx, dz = DV[side]
        f = Frame(t * dx, t * dz, side)
        for u in range(-t, t + 1):
            for v in range(5):
                for y in range(1, 9):
                    if v in (0, 4):
                        material = BRICK if y == 1 else BAND if y == 7 else wall_stone()
                    else:
                        material = STONE
                    f.set(u, y, v, material)
            for v in (0, 4):
                f.set(u, 9, v, STONE if not u % 3 else EDGE)
                if not u % 3:
                    f.set(u, 10, v, EDGE)
            if u % 12 == 0:
                for v in (-1, 5):
                    f.fill(u, 1, v, u, 6, v, STONE)
                    f.set(u, 7, v, CAP)
                    f.set(u, 8, v, LANTERN)
            elif u % 12 == 6:
                tapestry(f, u, 6, -1)
                tapestry(f, u, 6, 5, "south")
        # One flight per side, wide enough for a player to pass a patrol.
        for k in range(8):
            for v in (5, 6):
                if k:
                    f.fill(28 + k, 1, v, 28 + k, k, v, STONE)
                f.set(28 + k, k + 1, v, stairs("stone_brick_stairs", "east"))
        for u in (35, 36):
            f.fill(u, 9, 4, u, 10, 4, AIR)
            f.fill(u, 1, 5, u, 8, 5, STONE)
        for c in ((-14, 14) if side == "north" else (0,)):
            x, z = f.w(c, 0)
            gate(x, z, side)
    for a in SIDES:
        for b in SIDES:
            bastion(a * 62, b * 62, 4, 15)
    # Continuous two-block-wide walk through the towers *above* the arches.
    # Markers are clockwise; quarters map to separate wall guard spawns.
    for side in DIRS:
        dx, dz = DV[side]
        f = Frame(t * dx, t * dz, side)
        for u in range(-62, 63):
            for v in (2, 3):
                f.set(u, 8, v, STONE)
                f.fill(u, 9, v, u, 11, v, AIR)
            if u % 8 == 0:
                xx, zz = f.w(u, 2)
                MARKS["guard_path"].append([xx, 9, zz])


# ---------------------------------------------------------------------------- equestrian park
def race_track():
    """A true stadium (parallel straights joined by semicircles). A constant width
    at the bends avoids the pinch and shot-through infield of an anisotropic oval.
    The outer fence stops at x=99, before the terrain blending starts at x=100.
    """
    cx, radius, north, south = 83, 13, -40, 74
    for x in range(67, 100):
        for z in range(north - 16, south + 17):
            off = math.hypot(x - cx, max(0, north - z, z - south)) - radius
            if abs(off) <= 2.55:
                material = st("coarse_dirt") if rnd.randrange(4) else st("dirt")
                setb(x, 0, z, material)
            elif abs(off) <= 3.55:
                setb(x, 1, z, st("birch_fence"))
    # Infield crossings. Clear both sides of the west straight and keep its
    # bed level. All other arches leave at least five blocks of headroom.
    for z0 in (0, 46):
        fill(67, 1, z0 - 2, 73, 1, z0 + 2, AIR)
        road(66, z0 - 2, 77, z0 + 2, TIMBER)
    road(75, -7, 78, 48, st("dirt_path"))
    road(76, -4, 88, 1)
    road(77, 30, 87, 34, TIMBER)
    road(74, 44, 79, 48, TIMBER)
    checkpoints = [
        (70, 32, "start", "north"),
        (83, -53, "cp1", "east"),
        (96, 17, "cp2", "south"),
        (83, 87, "cp3", "west"),
    ]
    for x, z, kind, facing in checkpoints:
        f = Frame(x, z, facing)
        MARKS["race_gates"].append({"pos": [x, 1, z], "kind": kind})
        for u in range(-3, 4):
            f.set(u, 0, 0, WHITE if u % 2 else BRICK)
            f.set(u, 0, 1, BRICK if u % 2 else WHITE)
            f.set(u, 6, 0, LOG_X)
            f.set(u, 7, 0, slab("hh:blue_awning_slab" if u % 2 == 0 else "hh:gold_awning_slab"))
        for u in SIDES:
            f.fill(3 * u, 1, 0, 3 * u, 7, 0, LOG_Y)
            f.set(3 * u, 1, -1, st("hh:race_gate", facing="north"))
            f.set(3 * u, 1, 1, st("hh:race_gate", facing="south"))
            f.set(3 * u, 8, 0, LANTERN)
        # A chevron after each checkpoint points along the racing direction.
        for i in range(3):
            for s in SIDES:
                f.set(i * s, 0, -5 + i, GOLD if kind == "start" else WHITE)
    # Stable block: four actual horse berths and a six-wide side opening.
    fill(79, 0, 38, 90, 0, 51, TIMBER)
    for x in (79, 83, 87, 90):
        for z in (38, 51):
            up(x, z, 1, 6, LOG_Y)
            setb(x, 1, z, STONE)
    for z in range(38, 52):
        setb(90, 1, z, POST)
        setb(90, 2, z, POST)
    for x in range(79, 91):
        for z in (38, 51):
            if getb(x, 1, z) == AIR:
                setb(x, 1, z, POST)
        for v in (-1, 1):
            for k in range(8):
                z = (37 + k) if v < 0 else (52 - k)
                if k:
                    setb(x, 6 + k, z, TIMBER)
                    if x in (79, 90):
                        up(x, z, 7, 6 + k, LOG_Y if k == 7 else PLASTER)
                        if k in (4, 5):
                            setb(x, 8, z, st("hh:leaded_window", facing="west" if x == 79 else "east"))
                setb(x, 7 + k, z, stairs("spruce_stairs", "south" if v < 0 else "north"))
    for x in (79, 90):
        fill(x, 6, 38, x, 6, 51, LOG_Z)
        for z in (40, 49):
            up(x, z, 1, 6, LOG_Y)
            lantern(x, 6, z + (1 if z == 40 else -1))
    for x in (81, 84, 87):
        setb(x, 1, 39, BALE)
        setb(x, 1, 50, CRATE)
    MARKS["stable"] = [81, 1, 45]
    for x in (79, 89):
        lamp_standard(x, 33)
    # Spectators stay in the infield. The planted low backs face away from track.
    for z in (7, 12, 17, 22, 27):
        for x in (80, 86):
            bench(x, z, "west" if x == 80 else "east")
        if z != 17:
            planter(83, z, size=5, tree_kind="oak" if z in (12, 22) else None)
    signpost(79, 3, "west")
    for z in (5, 24, 53):
        lamp(76, z, facing="west")
    # Range faces north. All six aim lines are distinct and cross no fixtures;
    # the near/medium/far tiers map to the game's 1x/2x/3x distance bands.
    road(78, -9, 89, -4)
    for x in range(77, 90):
        setb(x, 0, -8, LOG_X)
        up(x, -34, 1, 4, TIMBER)
        setb(x, 5, -34, slab("spruce_slab"))
    for x in (76, 90):
        fill(x, 1, -34, x, 1, -10, POST)
        for z in (-34, -26, -18, -10):
            up(x, z, 1, 3, LOG_Y)
            setb(x, 4, z, LANTERN)
    targets = []
    for distance, half_gap in ((9, 4), (15, 2), (22, 1)):
        for d in SIDES:
            x, z = 83 + d * half_gap, -8 - distance
            setb(x, 1, z, BALE)
            setb(x, 2, z, st("target", power=0))
            setb(x, 1, z - 1, BALE)
            setb(x, 2, z - 1, BALE)
            targets.append([x, 2, z])
    setb(82, 1, -6, st("lectern", facing="south", has_book=False, powered=False))
    MARKS["archery"] = {"line": [83, 1, -8], "lectern": [82, 1, -6], "targets": targets}
    signpost(79, -5, "south")
    # The home straight gets an orchard. Keep crowns and trunks clear of riders.
    for z in (57, 65, 73):
        for x in (79, 86):
            tree(x, z, kind="cherry" if x == 86 else "oak", trunk=5)


# ---------------------------------------------------------------------------- river terraces
def bridge(cx):
    """A nine-wide bridge with a true navigable gap beneath the crown."""
    mid = round(river_z(cx))
    road(cx - 4, -95, cx + 4, -67)
    for z in range(mid - 9, mid + 10):
        distance = abs(z - mid)
        y = min(3, 10 - distance)
        ramp = distance >= 7
        for dx in range(-4, 5):
            x = cx + dx
            side = abs(dx) == 4
            if distance <= 5:
                up(x, z, 0, y - 1, AIR)
            elif distance <= 8:
                up(x, z, -4, y - 1, STONE)
            if side:
                if distance in (6, 7):
                    up(x, z, -4, y + 1, STONE)
                setb(x, y, z, STONE)
                setb(x, y + 1, z, st("stone_brick_wall"))
                if distance in (0, 6):
                    setb(x, y + 2, z, LANTERN)
            else:
                setb(x, y, z, stairs("stone_brick_stairs", "north" if z > mid else "south")
                     if ramp else BAND if abs(dx) == 3 else paving())
    for x in (cx - 4, cx + 4):
        for z in (mid - 9, mid + 9):
            setb(x, 0, z, STONE)


def castle():
    """Twin-court keep on the northern bluff with a processional stair and lit throne room."""
    cx, cz, base = KEEP
    for u in range(-11, 12):
        for v in range(-11, 12):
            x, z = cx + u, cz + v
            if max(abs(u), abs(v)) >= 10:
                up(x, z, 0, base, wall_stone())
            setb(x, base, z, paving())
            if max(abs(u), abs(v)) == 9:
                up(x, z, base + 1, base + 7, STONE)
                if (x + z) % 2 == 0:
                    setb(x, base + 8, z, CAP)
            if abs(u) <= 5 and abs(v) <= 6:
                edge = abs(u) == 5 or abs(v) == 6
                if edge:
                    up(x, z, base + 1, base + 18, wall_stone())
                    for y in (base + 8, base + 15, base + 18):
                        setb(x, y, z, BAND)
                    if abs(u) == 5 and v in (-3, 0, 3) or abs(v) == 6 and u in (-3, 0, 3):
                        fc = ("west" if u < 0 else "east") if abs(u) == 5 else ("north" if v < 0 else "south")
                        for y in (4, 11):
                            up(x, z, base + y, base + y + 2, st("hh:leaded_window", facing=fc))
                else:
                    setb(x, base + 9, z, TIMBER)
                    setb(x, base + 18, z, TIMBER)
    for u in SIDES:
        for v in SIDES:
            bastion(cx + u * 9, cz + v * 9, 3, 10, base, "royal")
    for dx in (-9, -5):
        fill(cx + dx, base + 1, cz - 1, cx + dx, base + 4, cz + 1, AIR)
        for i in SIDES:
            setb(cx + dx - 1, base + 6, cz + i * 3, st("hh:royal_tapestry", facing="west"))
    for x in (cx - 2, cx + 2):
        for z in (cz - 3, cz + 3):
            lantern(x, base + 9, z, 3)
    fill(cx - 5, base, cz - 1, cx + 2, base, cz + 1, BLUE)
    setb(cx + 3, base + 1, cz, GILT)
    setb(cx + 3, base + 2, cz, st("hh:chair", facing="west"))
    for dz in (-3, 3):
        setb(cx + 3, base + 1, cz + dz, GILT)
        setb(cx + 3, base + 2, cz + dz, LANTERN)
    up(cx + 4, cz + 4, base + 1, base + 10, st("ladder", facing="west", waterlogged=False))
    hipped_cap(cx, cz, base + 19, 7, "royal")
    pennant(cx, base + 28, cz)
    # West road meets the stepped bluff with no >1-block risers.
    for x in range(20, cx - 9):
        h = max(0, min(base, x - 48))
        for dz in range(-3, 4):
            z = cz + dz
            up(x, z, 0, h, STONE)
            up(x, z, h + 1, base + 1, AIR)
            if abs(dz) <= 2:
                setb(x, h, z, stairs("stone_brick_stairs", "east") if 48 < x <= 48 + base else paving())
            elif h > 0:
                setb(x, h + 1, z, st("stone_brick_wall"))
                if x in (49, 54, 59):
                    setb(x, h + 2, z, LANTERN)
            SURF[x + HALF, z + HALF] = h
    MARKS["castle"] = [cx - 8, base + 1, cz]


def waterfront():
    road(-93, -94, 49, -90)
    road(-18, -96, 19, -86)
    road(-18, -99, -10, -94)
    road(10, -99, 18, -94)
    road(14, -90, 21, -85)
    for x in (-14, 14):
        bridge(x)
    signpost(6, -89, "south")
    castle()
    # Riverside boatshed with a timber jetty and mooring piles.
    house(-39, -89, "south", 11, 7, 2, trade="carpenter")
    fill(-45, 0, -88, -32, 0, -83, TIMBER)
    fill(-34, 0, -83, -32, 0, -76, TIMBER)
    for x in (-34, -32):
        for z in (-82, -76):
            up(x, z, -4, 1, LOG_Y)
            setb(x, 2, z, LANTERN)
    for x, z in ((-40, -84), (-39, -84), (-43, -86)):
        setb(x, 1, z, CRATE)
    for x in (-83, -73, -60, -51, -26, 28, 38):
        tree(x, -96, kind="birch", r=2.1, trunk=4)


# ---------------------------------------------------------------------------- farm belt
def field(x0, z0, x1, z1, crop):
    """Crop strips around a stone-slabbed irrigation spine, each ≤4 from water."""
    age = 3 if crop == "beetroots" else 7
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if (x - x0) % 9 == 4:
                setb(x, 0, z, st("spruce_slab", type="bottom", waterlogged=True))
            else:
                setb(x, 0, z, st("farmland", moisture=7))
                setb(x, 1, z, st(crop, age=age if rnd.random() > 0.18 else age - 1))
    for x in (x0 - 1, x1 + 1):
        for z in (z0 - 1, z1 + 1):
            setb(x, 1, z, st("oak_fence"))


def windmill():
    x, z = -47, 81
    for y in range(1, 16):
        r = 4 if y <= 4 else 3 if y <= 10 else 2
        for dx in range(-r, r + 1):
            for dz in range(-r, r + 1):
                edge = max(abs(dx), abs(dz)) == r
                if not edge and y not in (5, 11, 15):
                    continue
                mat = STONE if y <= 4 else LOG_Y if abs(dx) == abs(dz) else PLASTER
                setb(x + dx, y, z + dz, mat if edge else TIMBER)
    fill(x + 4, 1, z - 1, x + 4, 3, z + 1, AIR)
    for dx in SIDES:
        setb(x + dx * 3, 7, z, st("hh:leaded_window", facing="east" if dx > 0 else "west"))
    hipped_cap(x, z, 16, 4, "slate")
    up(x - 3, z + 1, 1, 12, LOG_Y)
    up(x - 2, z + 1, 1, 12, st("ladder", facing="east", waterlogged=False))
    fill(x, 12, z - 6, x, 12, z - 2, LOG_Z)
    # Four offset cloth sails in front of the gable.
    for side in range(4):
        def blade(u, v, block):
            for _ in range(side):
                u, v = -v, u
            setb(x + u, 12 + v, z - 6, block)
        for i in range(1, 11):
            blade(i, 0, LOG_X if side % 2 == 0 else LOG_Y)
            if i >= 3:
                blade(i, 1, st("white_wool"))
                blade(i, 2, st("white_wool") if i < 10 else BLUE)
    setb(x, 12, z - 7, CAP)


def farmland():
    crops = ("wheat", "carrots", "wheat", "potatoes", "beetroots")
    for a, x0 in enumerate((-97, -87, -77)):
        for b, (z0, z1) in enumerate(((-57, -44), (-40, -25), (-21, -6), (6, 18), (22, 35), (39, 55))):
            field(x0, z0, x0 + 8, z1, crops[(a + b) % len(crops)])
    road(-99, -3, -66, 3, st("dirt_path"))
    road(-98, 57, -68, 61, st("dirt_path"))
    road(-91, 56, -87, 68, st("dirt_path"))
    signpost(-71, 3, "east")
    for x, z in ((-71, 20), (-71, -23), (-97, 59), (-83, 59)):
        lamp(x, z)
    # Southwest pastures have an actual gate and a separated hayloft.
    for x in range(-97, -68):
        for z in (68, 96):
            setb(x, 1, z, st("oak_fence"))
    for z in range(68, 97):
        for x in (-97, -69):
            setb(x, 1, z, st("oak_fence"))
    setb(-89, 1, 68, st("oak_fence_gate", facing="north", in_wall=False, open=False, powered=False))
    setb(-69, 1, 82, st("oak_fence_gate", facing="east", in_wall=False, open=False, powered=False))
    for i, (x, z) in enumerate(((-92, 74), (-88, 80), (-91, 86), (-86, 87), (-82, 76),
                                (-74, 82), (-83, 91), (-77, 88))):
        MARKS["animals"].append({"type": "sheep" if i % 2 else "cow", "pos": [x, 1, z]})
    house(-79, 72, "south", 9, 7, floors=1, roof="spruce", trade="farm")
    fill(-95, 1, 93, -91, 1, 94, BALE)
    fill(-94, 2, 94, -92, 2, 94, BALE)
    for x in (-73, -93):
        tree(x, 89, trunk=4, r=2.35)
    windmill()
    road(-68, 80, -42, 84, st("dirt_path"))
    road(-42, 80, -40, 96, st("dirt_path"))
    for x0 in (-37, -27, -17, 10, 20, 30):
        field(x0, 71, x0 + 8, 85, "wheat" if x0 % 3 else "potatoes")
        field(x0, 89, x0 + 8, 96, "wheat")
    # Orchard and bee garden. Foliage is persistent to avoid the leaf-distance
    # cascades a forest of generated saplings would produce on first load.
    for x in (44, 51, 58):
        for z in (73, 81, 89, 96):
            tree(x, z, trunk=4, kind="cherry" if (z + x) % 2 else "oak", r=2.5)
    wagon(-34, 87, "east")
    road(-4, 66, 4, 103)
    for a in SIDES:
        for z in (72, 81, 90, 96):
            tree(a * 7, z, trunk=5, kind="birch" if z == 81 else "oak", r=2.45)
            lamp_standard(a * 5, z - 2)
        for z in range(68, 98):
            if z % 3 == 0:
                setb(a * 6, 1, z, st(rnd.choice(FLOWERS)))
        signpost(a * 4, 69, "south")


def landscape():
    # A deliberately quiet 12-block grading apron. Structured objects and all
    # fluids stay in the inner 200x200. Wildflowers break up unwalked turf.
    pasture_posts = {(m['pos'][0], m['pos'][2]) for m in MARKS['animals']}
    for x in range(-99, 100):
        for z in range(-99, 100):
            y = int(SURF[x + HALF, z + HALF])
            if ((x, z) in pasture_posts or getb(x, y, z) != GRASS or not isair(x, y + 1, z) or
                    abs(x) < 64 and abs(z) < 64 or 66 <= x <= 99 and -58 <= z <= 91):
                continue
            if rnd.random() < 0.10:
                setb(x, y + 1, z, st(rnd.choice(FLOWERS)) if rnd.randrange(4) == 0 else st("short_grass"))
    for x, z in ((-95, -86), (-83, -87), (-66, -87), (-56, -86), (-25, -86),
                 (-95, -66), (-85, -64), (-74, -65), (-28, -67), (2, -68),
                 (33, -68), (46, -68), (84, -60), (94, -63), (62, 87), (-58, 92)):
        tree(x, z, r=2.55, trunk=5, kind="oak" if x % 2 else "birch")


def build():
    """Re-run in the same process and get the same state ids, NPCs, and gzip bytes."""
    rnd.seed(72419)
    G.fill(0)
    SURF.fill(0)
    PALETTE[:] = [AIR]
    PIDX.clear()
    PIDX[AIR] = 0
    MARKS.clear()
    MARKS.update(npc=[], guard_path=[], plinths=[], race_gates=[], archery={}, banners=[], animals=[], lights=[])
    terrain()
    streets()
    plaza()
    arrival()
    districts()
    arena()
    hall_of_fame()
    clock_court()
    walls()
    race_track()
    waterfront()
    farmland()
    landscape()


def varint(n, out):
    while True:
        b = n & 0x7F
        n >>= 7
        if n:
            out.write(bytes([b | 0x80]))
        else:
            out.write(bytes([b]))
            return


def write():
    os.makedirs(OUT, exist_ok=True)
    buf = io.BytesIO()
    buf.write(b"HHCAP1")
    buf.write(struct.pack(">iiii", W, H, W, -YB))
    buf.write(struct.pack(">ii", len(PALETTE), MARGIN))
    for s in PALETTE:
        b = s.encode("utf-8")
        buf.write(struct.pack(">H", len(b)))
        buf.write(b)
    # voxels column by column (x, then z, then y bottom-up), run-length encoded
    flat = G.transpose(0, 2, 1).reshape(-1)
    n = len(flat)
    change = np.flatnonzero(np.diff(flat)) + 1
    starts = np.concatenate(([0], change))
    ends = np.concatenate((change, [n]))
    runs = io.BytesIO()
    for s_, e_ in zip(starts.tolist(), ends.tolist()):
        varint(e_ - s_, runs)
        varint(int(flat[s_]), runs)
    rb = runs.getvalue()
    buf.write(struct.pack(">i", len(starts)))
    buf.write(rb)
    for v in SURF.reshape(-1).tolist():   # x-major
        buf.write(struct.pack(">h", v))
    with gzip.GzipFile(os.path.join(OUT, "capital.bin"), "wb", compresslevel=9, mtime=0) as f:
        f.write(buf.getvalue())
    with open(os.path.join(OUT, "capital_marks.json"), "w", encoding="utf-8") as f:
        json.dump(MARKS, f, indent=1)
    size = os.path.getsize(os.path.join(OUT, "capital.bin"))
    print(f"capital: palette {len(PALETTE)}, runs {len(starts)}, {size // 1024} KB, npc {len(MARKS['npc'])}")


def preview(path):
    from PIL import Image
    # Shade neighbouring columns so steps, roofs and water have readable depth.
    # Compare material names only; "waterlogged=false" must never match "water".
    colours = {
        "water": "448fc8", "royal_tile": "3155b5", "slate_tile": "525269",
        "cherry_leaves": "e1afbe", "azalea": "759b49", "leaves": "498143",
        "grass": "83a95f", "sand": "e5ca8a", "farmland": "72512e", "wheat": "dcbc45",
        "carrots": "a3ab45", "potatoes": "94b14e", "beetroots": "97624e",
        "path": "bb975b", "dirt": "a17b50", "plaster": "f2e7cb", "blue_awning": "5377b6",
        "gold_awning": "f2bf52", "blue": "3158a5", "yellow": "eaba43", "gold": "f7ca55",
        "white": "f8efda", "spruce": "95663b", "log": "725235", "fence": "82633d",
        "quartz": "fff3d5", "smooth_stone": "c7bfac", "lamp": "ffe281", "lantern": "ffce62",
        "campfire": "e49b49", "stone_brick": "aa9f91", "deepslate": "585960", "brick": "a15437",
        "hay": "d6b549", "stone": "a7a69b", "andesite": "999c9a", "cobble": "868277",
        "flower": "d8696d", "poppy": "cd4743", "daisy": "e8e5cc", "tulip": "ef9b7d",
        "glass": "82aeb6", "end_rod": "fff5d5", "target": "e16a56", "gravel": "baaf9d",
        "dark_oak": "573e30", "table": "8f5e41", "bench": "946846", "crate": "a77a46",
    }
    swatches = []
    for s in PALETTE:
        name = s.split("[")[0].split(":")[1]
        colour = next((v for k, v in colours.items() if k in name), "997b58")
        swatches.append(list(bytes.fromhex(colour)))
    heights = H - 1 - (G[:, ::-1, :] != 0).argmax(axis=1)
    tile = np.take_along_axis(G, heights[:, None, :], axis=1)[:, 0, :]
    dx, dz = np.gradient(heights.astype(float))
    relief = np.clip(0.96 + 0.06 * dx + 0.1 * dz, 0.68, 1.18)
    rgb = np.clip(np.array(swatches)[tile] * relief[:, :, None], 0, 255)
    img = Image.fromarray(rgb.transpose(1, 0, 2).astype("uint8"))
    img = img.resize((W * 5, W * 5), Image.NEAREST)
    img.save(path)
    print("preview", path)


if __name__ == "__main__":
    build()
    write()
    if "--preview" in sys.argv:
        preview(sys.argv[sys.argv.index("--preview") + 1] if len(sys.argv) > sys.argv.index("--preview") + 1 else "/tmp/capital.png")
