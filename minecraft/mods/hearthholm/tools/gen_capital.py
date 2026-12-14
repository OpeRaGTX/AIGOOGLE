#!/usr/bin/env python3
"""SPN2: the royal capital (server spawn), 224x224 blocks, drawn block by block.

Writes src/main/resources/data/hearthholm/capital/capital.bin (gzip: palette + RLE of the voxels + the design
surface) and capital_marks.json (spawn point, arena, NPC spots, plinths, race gates, ...). The mod pastes it with
/hearthholm spawn build (CapitalJob), blending the outer ring into the landscape around it.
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
rnd = random.Random(1914)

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
    if inside(x, y, z):
        G[x + HALF, y - YB, z + HALF] = pid(state)


def getb(x, y, z):
    if not inside(x, y, z):
        return "minecraft:air"
    return PALETTE[G[x + HALF, y - YB, z + HALF]]


def isair(x, y, z):
    return getb(x, y, z) == "minecraft:air"


def fill(x0, y0, z0, x1, y1, z1, state):
    xa, xb = sorted((x0, x1)); ya, yb = sorted((y0, y1)); za, zb = sorted((z0, z1))
    xa, za = max(xa, -HALF), max(za, -HALF); xb, zb = min(xb, HALF - 1), min(zb, HALF - 1)
    ya, yb = max(ya, YB), min(yb, YB + H - 1)
    if xa > xb or ya > yb or za > zb:
        return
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
    return pick((st("stone_bricks"), 40), (st("polished_andesite"), 22), (st("andesite"), 10), (st("cracked_stone_bricks"), 7),
                (st("tuff_bricks"), 8), (st("cobblestone"), 6), (st("mossy_stone_bricks"), 3))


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


# ------------------------------------------------------------------ terrain
def river_z(x):
    # bends south under the castle bluff, so the castle stays clear of the blend ring on the north edge
    return -70 + 5 * math.sin(x / 23.0) + 2 * math.sin(x / 9.0) - 3 * math.exp(-((x - 56) / 8.0) ** 2) + 10 * math.exp(-((x - 94) / 16.0) ** 2)


HILL = (84, -87, 14, 12)   # castle hill: centre x, z, plateau half-size, height


def hill_h(x, z):
    """A square plateau with rounded corners and soft grassy slopes (11 blocks) all round."""
    cx, cz, r, h = HILL
    ax, az = max(0, abs(x - cx) - r + 4), max(0, abs(z - cz) - r + 4)
    d = math.hypot(ax, az) - 4
    if d <= 0:
        return h
    f = 11.0
    if d >= f:
        return 0
    return int(round(h * math.cos(d / f * math.pi / 2) ** 2))


def terrain():
    stone, deep = pid(st("stone")), pid(st("deepslate"))
    for x in range(-HALF, HALF):
        for z in range(-HALF, HALF):
            ix, iz = x + HALF, z + HALF
            top = hill_h(x, z)
            dz = abs(z - river_z(x))
            water = dz < 5
            bed = -4 if dz < 3 else -3 if dz < 5 else None
            if water:
                top = -2 if dz < 3 else -2
            G[ix, 0:4, iz] = deep
            G[ix, 4:top - YB - 3, iz] = stone
            G[ix, max(4, top - YB - 3):top - YB, iz] = pid(DIRT)
            G[ix, top - YB, iz] = pid(GRASS)
            if water:
                floor = bed
                G[ix, 4:floor - YB, iz] = stone
                G[ix, floor - YB, iz] = pid(pick((st("gravel"), 3), (st("sand"), 2), (st("clay"), 1)))
                G[ix, floor - YB + 1:0 - YB, iz] = pid(st("water", level="0"))
                top = -1
            elif dz < 7:      # sandy banks
                G[ix, top - YB, iz] = pid(pick((st("sand"), 2), (st("gravel"), 1), (GRASS, 2)))
            SURF[ix, iz] = top


def is_river(x, z, pad=0):
    return abs(z - river_z(x)) < 5 + pad


# ------------------------------------------------------------------ small furniture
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


def planter(x0, z0, x1, z1, y=1):
    """A raised flower bed with a stone kerb, a hedge rim and flowers."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            if edge:
                setb(x, y, z, st("stone_brick_slab", type="bottom", waterlogged="false"))
            else:
                setb(x, y - 1, z, GRASS)
                setb(x, y, z, pick((st("red_tulip"), 3), (st("poppy"), 3), (st("cornflower"), 2), (st("oxeye_daisy"), 2),
                                   (st("azure_bluet"), 2), (st("short_grass"), 2), (st("azalea_leaves", distance="1", persistent="true", waterlogged="false"), 2)))


def bench(x, z, facing, y=1):
    setb(x, y, z, st("hh:bench", facing=facing))


# ------------------------------------------------------------------ houses
def window(f, u, y, v, tall=2):
    for dy in range(tall):
        f.set(u, y + dy, v, st("glass_pane", north="false", south="false", east="false", west="false", waterlogged="false"))


def house(ox, oz, facing, w=7, d=7, floors=2, roof="royal", style=None, sign=None, door_u=None, interior="home"):
    """A half-timbered town house. (ox, oz) is the front-left corner seen from the street; the front faces `facing`.
    Ground floor: stone; upper floors: plaster in a dark timber frame with crosses and braces; gable roof along u."""
    f = Frame(ox, oz, facing)
    style = style if style is not None else rnd.randrange(3)
    door_u = door_u if door_u is not None else w // 2
    fh = 4                                    # floor height
    top = fh * floors                         # last wall row y
    # clear and foundation
    f.fill(-1, 1, -1, w, top + w // 2 + 6, d, AIR)
    for u in range(w):
        for v in range(d):
            f.set(u, 0, v, foundation_stone() if u in (0, w - 1) or v in (0, d - 1) else st("spruce_planks"))
    # walls
    for fl in range(floors):
        y0 = 1 + fl * fh
        for y in range(y0, y0 + fh):
            for u in range(w):
                for v in range(d):
                    edge_u, edge_v = u in (0, w - 1), v in (0, d - 1)
                    if not (edge_u or edge_v):
                        continue
                    corner = edge_u and edge_v
                    if fl == 0:
                        s = st("stone_bricks") if corner else wall_stone()
                    else:
                        beam_row = y == y0
                        post = corner or (edge_v and u % 3 == 0) or (edge_u and v % 3 == 0)
                        if beam_row:
                            s = LOG_X if edge_v and not corner else LOG_Z if edge_u and not corner else LOG_Y
                        elif post:
                            s = LOG_Y
                        else:
                            panel = (u if edge_v else v) // 3
                            mid = y == y0 + 2
                            if style == 0 and mid and panel % 2 == 1:
                                s = st("hh:timber_cross")
                            elif style == 1 and y == y0 + 1:
                                s = st("hh:timber_brace_left") if (u if edge_v else v) % 3 == 1 else st("hh:timber_brace_right")
                            else:
                                s = PLASTER
                    f.set(u, y, v, s)
            # floor of the next storey
        if fl > 0:
            for u in range(1, w - 1):
                for v in range(1, d - 1):
                    f.set(u, y0, v, st("spruce_planks"))
    # windows: ground floor every third block, upper floors in the plaster panels, with flower boxes outside
    for fl in range(floors):
        y = 2 + fl * fh
        for u in range(2, w - 2, 2 if w <= 7 else 3):
            if fl == 0 and abs(u - door_u) <= 1:
                continue
            window(f, u, y, 0)
            window(f, u, y, d - 1)
            if fl > 0:
                f.set(u, y - 1, -1, st("hh:flower_box", facing="north"))
        for v in range(2, d - 2, 3):
            window(f, 0, y, v); window(f, w - 1, y, v)
    # door, step, lantern and an optional shop sign
    f.set(door_u, 1, 0, st("spruce_door", facing="south", half="lower", hinge="left", open="false", powered="false"))
    f.set(door_u, 2, 0, st("spruce_door", facing="south", half="upper", hinge="left", open="false", powered="false"))
    f.set(door_u, 0, -1, stairs("stone_brick_stairs", "south"))
    f.set(door_u + 1, 3, -1, st("lantern", hanging="false", waterlogged="false"))
    f.set(door_u + 1, 2, -1, st("spruce_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
    if sign:
        f.set(door_u - 1, 3, -1, st(sign, facing="north"))
    # gable roof along u (ridge parallel to the street), 1 block overhang on all sides
    sm, sl, sb = ROOFS[roof]
    span = d + 2
    rise = (span + 1) // 2
    for i in range(rise):
        y = top + 1 + i
        for u in range(-1, w + 1):
            vf, vb = -1 + i, d - i
            if vf < vb:
                f.set(u, y, vf, stairs(sm, "south"))
                f.set(u, y, vb, stairs(sm, "north"))
            if vf + 1 == vb - 1:
                f.set(u, y, vf + 1, slab(sl, "bottom") if True else sb)
            if u in (-1, w):
                continue
            for v in range(vf + 1, vb):
                if u in (0, w - 1):          # gable ends: plaster in a timber frame
                    f.set(u, y, v, LOG_Y if v == d // 2 else PLASTER)
    if span % 2 == 1:
        for u in range(-1, w + 1):
            f.set(u, top + rise, d // 2, slab(sl))
    else:
        pass
    # chimney on the back slope
    cu = w - 2
    for y in range(1, top + rise + 2):
        f.set(cu, y, d - 2, st("bricks") if y > top else f.get(cu, y, d - 2) if y <= top and f.get(cu, y, d - 2) != AIR else st("bricks"))
    f.set(cu, top + rise + 2, d - 2, st("campfire", facing="north", lit="true", signal_fire="false", waterlogged="false"))
    # interior: lanterns on each floor, a bed upstairs, a table and chairs below
    for fl in range(floors):
        y = 1 + fl * fh + (0 if fl == 0 else 1)
        f.set(w // 2, 1 + fl * fh + fh - 1, d // 2, LANTERN_H)
        if interior == "home":
            if fl == floors - 1 and floors > 1:
                f.set(1, y, d - 2, st("red_bed", facing="north", part="head", occupied="false"))
                f.set(1, y, d - 3, st("red_bed", facing="north", part="foot", occupied="false"))
                f.set(w - 2, y, 1, st("barrel", facing="up", open="false"))
            elif fl == 0:
                f.set(w // 2, y, d // 2 + 1, st("hh:round_table"))
                f.set(w // 2 - 1, y, d // 2 + 1, st("hh:chair", facing="east"))
                f.set(w // 2 + 1, y, d // 2 + 1, st("hh:chair", facing="west"))
    # a ladder to the upper floors in the back right corner
    for y in range(1, top + 1):
        f.set(w - 2, y, d - 2, st("ladder", facing="north", waterlogged="false"))
    for fl in range(1, floors):
        f.set(w - 2, 1 + fl * fh, d - 2, st("ladder", facing="north", waterlogged="false"))
    return f


# ------------------------------------------------------------------ town layout
TOWN = 60          # walls at x, z = +-TOWN
PLAZA_R = 21
AVE = 3            # avenue half width


def road(x0, z0, x1, z1, y=0):
    for x in range(min(x0, x1), max(x0, x1) + 1):
        for z in range(min(z0, z1), max(z0, z1) + 1):
            setb(x, y, z, paving())
            for yy in range(1, 6):
                if getb(x, yy, z).startswith("minecraft:short_grass") or getb(x, yy, z).endswith("leaves"):
                    setb(x, yy, z, AIR)


def plaza():
    blue, gold = st("blue_concrete"), st("yellow_concrete")
    for x in range(-PLAZA_R - 1, PLAZA_R + 2):
        for z in range(-PLAZA_R - 1, PLAZA_R + 2):
            r = math.hypot(x, z)
            if r > PLAZA_R + 0.5:
                continue
            s = paving()
            if 15.0 <= r < 16.0:
                a = math.atan2(z, x)
                s = blue if int((a + math.pi) / (2 * math.pi) * 96) % 2 == 0 else gold
            elif 9.0 <= r < 9.8 or 16.6 <= r < 17.4:
                s = st("polished_andesite")
            elif r < 9.0:
                s = pick((st("smooth_stone"), 3), (st("polished_andesite"), 2), (st("stone_bricks"), 2))
            setb(x, 0, z, s)
    # gazebo: 8 timber pillars on a stone ring, a blue tiled dome with a gold spire, the well in the middle
    R = 6
    pillars = [(round(R * math.cos(a)), round(R * math.sin(a))) for a in [i * math.pi / 4 for i in range(8)]]
    for x in range(-R - 1, R + 2):
        for z in range(-R - 1, R + 2):
            r = math.hypot(x, z)
            if r <= R + 0.6:
                setb(x, 0, z, st("polished_andesite") if r > R - 0.6 else st("smooth_stone"))
                setb(x, 1, z, AIR)
    for (x, z) in pillars:
        for y in range(1, 6):
            setb(x, y, z, LOG_Y)
        setb(x, 1, z, st("stone_bricks"))
        setb(x, 5, z, st("chiseled_stone_bricks"))
    # ring beam
    for a in range(0, 360, 3):
        x, z = round(R * math.cos(math.radians(a))), round(R * math.sin(math.radians(a)))
        setb(x, 6, z, LOG_Y if (x, z) in pillars else st("spruce_planks"))
    # dome: a cone of royal tile stairs facing outwards, stepped in from radius R+1 to the spire
    for layer in range(0, 8):
        rr = R + 1.2 - layer * 0.95
        y = 6 + layer
        if rr < 0.8:
            break
        for x in range(-R - 2, R + 3):
            for z in range(-R - 2, R + 3):
                r = math.hypot(x, z)
                if rr - 1.0 < r <= rr:
                    # face away from the centre on the dominant axis
                    if abs(x) >= abs(z):
                        fc = "west" if x > 0 else "east"
                    else:
                        fc = "north" if z > 0 else "south"
                    setb(x, y, z, stairs("hh:royal_tile_stairs", fc))
                elif r <= rr - 1.0:
                    setb(x, y, z, st("hh:royal_tiles"))
    top_y = 6 + 7
    for y in range(top_y - 1, top_y + 3):
        setb(0, y, 0, st("gold_block") if y < top_y + 1 else st("lightning_rod", facing="up", powered="false", waterlogged="false"))
    setb(0, top_y + 3, 0, st("end_rod", facing="up"))
    # golden trim on the dome's lowest ring
    for (x, z) in pillars:
        sx, sz = int(math.copysign(1, x)) if x else 0, int(math.copysign(1, z)) if z else 0
        setb(x + sx, 6, z + sz, st("hh:gold_awning_slab", type="top", waterlogged="false"))
    # hanging lanterns under the ring and tapestries on four pillars
    for (x, z) in pillars:
        setb(int(x * 0.66), 5, int(z * 0.66), LANTERN_H)
    # the well: a stone ring with water and a little roof of its own is under the dome already
    for x in range(-2, 3):
        for z in range(-2, 3):
            r = math.hypot(x, z)
            if r <= 2.2:
                setb(x, 0, z, st("stone_bricks"))
                setb(x, 1, z, st("stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false") if r > 1.2 else AIR)
            if r <= 1.2:
                setb(x, 0, z, st("water", level="0"))
                setb(x, -1, z, st("water", level="0"))
                setb(x, -2, z, st("stone_bricks"))
    for (x, z) in [(-1, -2), (1, -2), (-1, 2), (1, 2)]:
        pass
    # benches and planters around the plaza, eight lamp posts
    for i in range(8):
        a = i * math.pi / 4 + math.pi / 8
        cx, cz = round(12.5 * math.cos(a)), round(12.5 * math.sin(a))
        planter(cx - 2, cz - 2, cx + 2, cz + 2)
        tree(cx, cz, y=1, kind="oak", r=2.4, trunk=4)
        # two benches facing the centre beside each planter
        fx = "west" if cx > 0 else "east"
        fz = "north" if cz > 0 else "south"
        bench(cx + (3 if cx > 0 else -3), cz, fx)
        bench(cx, cz + (3 if cz > 0 else -3), fz)
    for i in range(8):
        a = i * math.pi / 4
        lamp(round(19 * math.cos(a)) + (2 if i % 2 == 0 and False else 0), round(19 * math.sin(a)))


def town_walls():
    t = TOWN
    for x in range(-t, t + 1):
        for z in range(-t, t + 1):
            on = max(abs(x), abs(z))
            if on < t - 2:
                continue
            for y in range(1, 9):
                setb(x, y, z, wall_stone())
            setb(x, 0, z, st("stone_bricks"))
            # walkway on top; crenellations on the outer edge
            if on == t:
                if (x + z) % 2 == 0:
                    setb(x, 9, z, st("stone_bricks"))
                    setb(x, 10, z, slab("stone_brick_slab"))
                else:
                    setb(x, 9, z, slab("stone_brick_slab"))
            elif on == t - 2:
                setb(x, 9, z, st("stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false"))
    # a band of darker stone at the base on the outer face
    for i in range(-t, t + 1):
        for (x, z) in ((i, -t), (i, t), (-t, i), (t, i)):
            setb(x, 1, z, st("mossy_stone_bricks") if rnd.random() < 0.3 else st("cobblestone"))
            setb(x, 2, z, st("stone_bricks"))
    # lanterns on the walkway every 8 blocks
    for i in range(-t + 4, t - 3, 8):
        for (x, z) in ((i, -t + 2), (i, t - 2), (-t + 2, i), (t - 2, i)):
            setb(x, 10, z, LANTERN)
            MARKS["guard_path"].append([x, 9, z])
    # stairs up to the walkway beside each gate (inside)
    for side in DIRS:
        dx, dz = DV[side]
        for k in range(8):
            # run along the wall, starting 8 blocks east/south of the gate
            if side in ("north", "south"):
                x, z = 9 + k, (t - 3) * dz
                fc = "west"
                setb(x, 1 + k, z, stairs("stone_brick_stairs", fc))
                for y in range(1, 1 + k):
                    setb(x, y, z, st("stone_bricks"))
            else:
                x, z = (t - 3) * dx, 9 + k
                fc = "north"
                setb(x, 1 + k, z, stairs("stone_brick_stairs", fc))
                for y in range(1, 1 + k):
                    setb(x, y, z, st("stone_bricks"))


def round_tower(cx, cz, r=5, height=16, roof_h=9, flag=True):
    for x in range(cx - r - 1, cx + r + 2):
        for z in range(cz - r - 1, cz + r + 2):
            d = math.hypot(x - cx, z - cz)
            if d <= r + 0.5:
                setb(x, 0, z, st("stone_bricks"))
                for y in range(1, height + 1):
                    setb(x, y, z, wall_stone() if d > r - 0.7 else AIR)
                setb(x, 8, z, st("spruce_planks") if d <= r - 0.7 else getb(x, 8, z))
                setb(x, height, z, st("spruce_planks") if d <= r - 0.7 else getb(x, height, z))
            if r + 0.5 < d <= r + 1.5:   # corbelled parapet ring
                setb(x, height, z, st("stone_brick_stairs", facing=("west" if x > cx else "east") if abs(x - cx) >= abs(z - cz) else ("north" if z > cz else "south"),
                                       half="top", shape="straight", waterlogged="false"))
    # arrow slits
    for y in (4, 11):
        for (dx, dz) in ((r, 0), (-r, 0), (0, r), (0, -r)):
            setb(cx + dx, y, cz + dz, st("iron_bars", north="false", south="false", east="false", west="false", waterlogged="false"))
            setb(cx + dx, y + 1, cz + dz, st("iron_bars", north="false", south="false", east="false", west="false", waterlogged="false"))
    # cone roof
    for layer in range(roof_h):
        rr = r + 1.3 - layer * (r + 1.3) / roof_h
        y = height + 1 + layer
        for x in range(cx - r - 2, cx + r + 3):
            for z in range(cz - r - 2, cz + r + 3):
                d = math.hypot(x - cx, z - cz)
                if rr - 1.0 < d <= rr:
                    fc = ("west" if x > cx else "east") if abs(x - cx) >= abs(z - cz) else ("north" if z > cz else "south")
                    setb(x, y, z, stairs("hh:royal_tile_stairs", fc))
                elif d <= rr - 1.0:
                    setb(x, y, z, st("hh:royal_tiles"))
    ty = height + roof_h + 1
    setb(cx, ty - 1, cz, st("hh:royal_tiles"))
    setb(cx, ty, cz, st("gold_block"))
    if flag:
        for y in range(ty + 1, ty + 5):
            setb(cx, y, cz, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
        MARKS["banners"].append({"pos": [cx, ty + 5, cz], "color": "blue", "wall": False})
    # lantern inside
    setb(cx, height - 1, cz, LANTERN_H)


def gatehouse(side):
    """Twin towers and an arch over the avenue at the middle of a wall side; tapestries on the outer face."""
    t = TOWN
    dx, dz = DV[side]
    along = (1, 0) if side in ("north", "south") else (0, 1)
    out = (dx, dz)

    def P(a, b):   # a along the wall, b outwards
        return along[0] * a + out[0] * b + t * dx, along[1] * a + out[1] * b + t * dz
    # open the gate passage (5 wide, 6 high) through the wall
    for a in range(-3, 4):
        for b in range(-4, 3):
            x, z = P(a, b)
            setb(x, 0, z, paving())
            for y in range(1, 7):
                setb(x, y, z, AIR)
            setb(x, 7, z, wall_stone() if abs(a) < 3 else getb(x, 7, z))
    # pointed arch: stairs on the corners
    for b in range(-4, 3):
        for a, fc_local in ((-3, 1), (3, -1)):
            x, z = P(a, b)
            setb(x, 6, z, stairs("stone_brick_stairs", "east" if (along[0] * fc_local) > 0 else "west" if along[0] else ("south" if fc_local > 0 else "north"), half="top"))
    # twin towers
    for a in (-7, 7):
        x, z = P(a, 1)
        round_tower(x, z, r=3, height=13, roof_h=7)
    # portcullis teeth at the top of the arch, outer face
    for a in range(-2, 3):
        x, z = P(a, 2)
        setb(x, 6, z, st("iron_bars", north="false", south="false", east="false", west="false", waterlogged="false"))
    # tapestries on the outer face beside the arch and a lantern on each side
    for a in (-4, 4):
        x, z = P(a, 3)
        MARKS["lights"].append([x, 5, z])
        setb(x, 8, z, st("hh:royal_tapestry", facing=side))
        setb(x, 3, z, st("wall_torch", facing=side) if False else AIR)
    for a in (-4, 4):
        x, z = P(a, -3)
        setb(x, 8, z, st("hh:royal_tapestry", facing=turn(side, 2)))


def avenues():
    t = TOWN
    for side in DIRS:
        dx, dz = DV[side]
        if side in ("north", "south"):
            road(-AVE, PLAZA_R * dz, AVE, (t + 4) * dz)
        else:
            road(PLAZA_R * dx, -AVE, (t + 4) * dx, AVE)
    # inner lanes in the quadrants (more frontage for houses)
    for (x0, z0, x1, z1) in ((37, 13, 39, TOWN - 4), (13, -TOWN + 4, 15, -52), (-TOWN + 4, 40, -6, 42), (-TOWN + 4, 13, -6, 14)):
        road(x0, z0, x1, z1)
    # ring road just inside the walls (3 wide) and a ring around the plaza is the plaza itself
    for i in range(-t + 3, t - 2):
        for w_ in range(3):
            for (x, z) in ((i, -t + 3 + w_), (i, t - 3 - w_), (-t + 3 + w_, i), (t - 3 - w_, i)):
                setb(x, 0, z, paving())


# ------------------------------------------------------------------ districts
def arena():
    """NW: the tournament arena - a sand oval inside a stone barrier, stands with awnings on the long sides."""
    cx, cz, a, b = -31, -30, 16, 11
    lo = [cx - a, 1, cz - b]
    hi = [cx + a, 7, cz + b]
    for x in range(cx - a - 8, cx + a + 9):
        for z in range(cz - b - 8, cz + b + 9):
            e = ((x - cx) / a) ** 2 + ((z - cz) / b) ** 2
            e2 = ((x - cx) / (a + 7)) ** 2 + ((z - cz) / (b + 7)) ** 2
            if e <= 1.0:
                setb(x, 0, z, st("sand") if rnd.random() < 0.85 else st("smooth_sandstone"))
                for y in range(1, 12):
                    setb(x, y, z, AIR)
            elif e2 <= 1.0:
                # stands: tiers rising away from the arena
                k = int((math.sqrt(e) - 1.0) / (math.sqrt(1.0 * ((a + 7) / a) ** 2) - 1.0) * 6)
                tier = min(5, max(0, int(round((math.sqrt(e) - 1.0) * 9))))
                for y in range(1, 12):
                    setb(x, y, z, AIR)
                setb(x, 0, z, st("stone_bricks"))
                if tier == 0:
                    setb(x, 1, z, st("polished_andesite_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false") if False else st("stone_bricks"))
                    setb(x, 2, z, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
                else:
                    for y in range(1, tier + 1):
                        setb(x, y, z, st("stone_bricks"))
                    # seats: spruce stairs facing the arena on the dominant axis
                    dxr, dzr = (x - cx) / a, (z - cz) / b
                    fc = ("west" if dxr > 0 else "east") if abs(dxr) > abs(dzr) else ("north" if dzr > 0 else "south")
                    setb(x, tier + 1, z, stairs("spruce_stairs", fc))
                    if tier == 5:
                        setb(x, tier + 1, z, st("stone_bricks"))
                        setb(x, tier + 2, z, st("stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false"))
    # entrance from the plaza side (south-east of the oval), gate posts, banners, the tournament table
    for k in range(-1, 2):
        for d in range(0, 9):
            x, z = cx + a - 2 + d, cz + b - 2 + d + k
            setb(x, 0, z, paving())
            for y in range(1, 9):
                setb(x, y, z, AIR)
    gx, gz = cx + a + 6, cz + b + 7
    setb(gx + 2, 1, gz - 1, st("hh:tournament_table", facing="south"))
    MARKS["arena"] = {"lo": lo, "hi": hi, "table": [gx + 2, 1, gz - 1]}
    # awnings over the north and south stands, striped blue and gold, on dark oak posts
    for side in (-1, 1):
        zz = cz + side * (b + 7)
        for x in range(cx - a + 2, cx + a - 1):
            for y in range(1, 11):
                pass
            colour = "hh:blue_awning_slab" if (x // 3) % 2 == 0 else "hh:gold_awning_slab"
            for dz_ in range(0, 6):
                z = zz - side * dz_
                e = ((x - cx) / a) ** 2 + ((z - cz) / b) ** 2
                if e > 1.25:
                    setb(x, 11 - dz_ // 2, z, st(colour[3:] if False else colour, type="bottom", waterlogged="false"))
        for x in range(cx - a + 2, cx + a - 1, 6):
            for y in range(1, 11):
                setb(x, y, zz, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
            MARKS["banners"].append({"pos": [x, 12, zz], "color": "blue" if (x // 6) % 2 else "yellow", "wall": False})
    # lamps around the arena floor
    for i in range(10):
        ang = i * 2 * math.pi / 10
        x, z = round(cx + (a + 1) * math.cos(ang)), round(cz + (b + 1) * math.sin(ang))
        setb(x, 3, z, LANTERN)


def market():
    """SW: the market - two rows of stalls with striped awnings, carts and crates, and the royal exchange hall."""
    stalls = []
    for row, z in enumerate((22, 34)):
        for i, x in enumerate(range(-50, -10, 8)):
            stalls.append((x, z, "south" if row == 0 else "north", (i + row) % 2))
    for (x, z, fc, col) in stalls:
        # 5 wide stall: counter (market_stall block) in the middle, fence posts, an awning sloping to the front
        aw_st = "hh:blue_awning_stairs" if col else "hh:gold_awning_stairs"
        aw_sl = "hh:blue_awning_slab" if col else "hh:gold_awning_slab"
        f = Frame(x, z, fc)
        for u in range(0, 5):
            for v in range(0, 3):
                f.set(u, 0, v, paving())
        for u in (0, 4):
            for y in (1, 2, 3):
                f.set(u, y, 2, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
                f.set(u, y, 0, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
        for u in range(0, 5):
            f.set(u, 4, 0, stairs(aw_st, "north"))
            f.set(u, 4, 1, slab(aw_sl, "top"))
            f.set(u, 4, 2, slab(aw_sl, "top"))
        f.set(2, 1, 0, st("hh:market_stall", facing="north"))
        f.set(1, 1, 0, pick((st("barrel", facing="up", open="false"), 2), (st("hh:crate"), 2), (st("hay_block", axis="y"), 1)))
        f.set(3, 1, 0, pick((st("hh:crate"), 2), (st("composter", level="7"), 1), (st("barrel", facing="up", open="true"), 1)))
        f.set(2, 3, 1, LANTERN_H)
        MARKS["npc"].append({"kind": "merchant", "pos": list(f.w(2, 1)) [:1] + [1] + list(f.w(2, 1))[1:]})
    # paving between the rows
    for x in range(-52, -8):
        for z in range(26, 34):
            setb(x, 0, z, paving())
    # a hay cart and a fountain-trough in the middle of the market lane
    for (x, z) in ((-45, 29), (-19, 30)):
        setb(x, 1, z, st("hay_block", axis="x")); setb(x + 1, 1, z, st("hay_block", axis="x"))
        setb(x, 2, z, st("hay_block", axis="y"))
        setb(x - 1, 1, z, st("spruce_trapdoor", facing="west", half="bottom", open="true", powered="false", waterlogged="false"))
    lamp(-32, 30); lamp(-12, 30, facing="west")
    # the royal exchange: auction table, contract board and the state treasury in a stone hall facing the avenue
    f = house(-15, 46, "east", w=11, d=9, floors=2, roof="royal", style=0, door_u=5, interior="hall")
    # f's front faces east: local (u, v) - place the service blocks inside along the back wall
    f.set(3, 1, 6, st("hh:auction_table", facing="north"))
    f.set(5, 1, 7, st("hh:contract_board", facing="north"))
    f.set(7, 1, 6, st("hh:state_treasury", facing="north"))
    f.set(5, 1, 3, st("hh:round_table"))
    MARKS["exchange"] = [list(f.w(5, 2))[0], 1, list(f.w(5, 2))[1]]


def tavern():
    """SE: the tavern "The Golden Lily" with a stage, and a beer garden under lanterns."""
    f = house(6, 26, "west", w=17, d=11, floors=3, roof="slate", style=1, door_u=8, sign="hh:sign_tavern", interior="tavern")
    # ground floor: kegs on the back wall, long tables with benches, a stage with curtains on the far end
    for u in range(2, 15, 3):
        f.set(u, 1, 9, st("hh:tavern_keg", facing="north"))
    for row in (3, 6):
        for u in range(2, 12):
            f.set(u, 1, row, st("hh:long_table", axis="x", a="false", b="false"))
            f.set(u, 1, row - 1, st("hh:bench", facing="south"))
            f.set(u, 1, row + 1, st("hh:bench", facing="north"))
    for v in range(1, 10):
        f.set(14, 1, v, st("spruce_planks")); f.set(15, 1, v, st("spruce_planks"))
    for v in range(2, 9):
        f.set(15, 2, v, st("hh:theatre_curtain", facing="west", bottom="true"))
        f.set(15, 3, v, st("hh:theatre_curtain", facing="west", bottom="false"))
    MARKS["tavern"] = [list(f.w(8, 5))[0], 1, list(f.w(8, 5))[1]]
    for u in (4, 8, 12):
        MARKS["npc"].append({"kind": "patron", "pos": [list(f.w(u, 2))[0], 1, list(f.w(u, 2))[1]]})
    # beer garden in front: tables, lanterns on posts, a hedge
    for x in range(6, 19):
        for z in range(29, 40):
            setb(x, 0, z, st("spruce_planks") if (x + z) % 5 else st("stripped_spruce_log", axis="z"))
            for y in range(1, 6):
                setb(x, y, z, AIR)
    for x in (8, 12, 16):
        for z in (31, 35):
            setb(x, 1, z + 1, st("hh:round_table")); setb(x - 1, 1, z + 1, st("hh:stool", facing="east")); setb(x + 1, 1, z + 1, st("hh:stool", facing="west"))
    for (x, z) in ((6, 29), (18, 29), (6, 39), (18, 39)):
        for y in (1, 2, 3):
            setb(x, y, z, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
        setb(x, 4, z, LANTERN)
    for x in range(7, 18):
        setb(x, 1, 39, st("oak_leaves", distance="1", persistent="true", waterlogged="false"))
    # a notice board by the door
    setb(5, 1, 19, st("hh:notice_board", facing="west"))


def hall_of_fame():
    """NE: the Hall of Fame - a temple on a stepped base with stone columns, a podium with the season cups and plinths."""
    x0, z0, x1, z1 = 16, -50, 44, -20
    for x in range(x0 - 2, x1 + 3):
        for z in range(z0 - 2, z1 + 3):
            for y in range(1, 22):
                setb(x, y, z, AIR)
            step = min(x - (x0 - 2), (x1 + 2) - x, z - (z0 - 2), (z1 + 2) - z)
            setb(x, 0, z, st("polished_andesite"))
            if step >= 1:
                setb(x, 1, z, st("smooth_stone") if step >= 2 else slab("smooth_stone_slab"))
    floor = 2
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            setb(x, floor - 1, z, st("polished_diorite") if (x + z) % 2 else st("smooth_stone"))
    # columns on the perimeter every 4 blocks, entablature, a low hipped roof of royal tiles
    for x in range(x0, x1 + 1, 4):
        for z in (z0, z1):
            for y in range(floor, floor + 9):
                setb(x, y, z, st("quartz_pillar", axis="y") if y > floor else st("chiseled_stone_bricks"))
    for z in range(z0, z1 + 1, 4):
        for x in (x0, x1):
            for y in range(floor, floor + 9):
                setb(x, y, z, st("quartz_pillar", axis="y") if y > floor else st("chiseled_stone_bricks"))
    # back and side walls (open front facing the avenue on the west)
    for x in range(x0, x1 + 1):
        for y in range(floor, floor + 9):
            if getb(x, y, z0) == AIR:
                setb(x, y, z0, st("smooth_stone") if y % 4 else st("polished_andesite"))
            if getb(x, y, z1) == AIR:
                setb(x, y, z1, st("smooth_stone") if y % 4 else st("polished_andesite"))
    for z in range(z0, z1 + 1):
        for y in range(floor, floor + 9):
            if getb(x1, y, z) == AIR:
                setb(x1, y, z, st("smooth_stone") if y % 4 else st("polished_andesite"))
    for x in range(x0 - 1, x1 + 2):
        for z in range(z0 - 1, z1 + 2):
            setb(x, floor + 9, z, st("chiseled_stone_bricks") if (x in (x0 - 1, x1 + 1) or z in (z0 - 1, z1 + 1)) and (x + z) % 4 == 0 else st("smooth_stone"))
    # hip roof
    for k in range(0, 9):
        y = floor + 10 + k
        xa, xb, za, zb = x0 - 1 + k, x1 + 1 - k, z0 - 1 + k, z1 + 1 - k
        if xa > xb or za > zb:
            break
        for x in range(xa, xb + 1):
            setb(x, y, za, stairs("hh:royal_tile_stairs", "south"))
            setb(x, y, zb, stairs("hh:royal_tile_stairs", "north"))
        for z in range(za + 1, zb):
            setb(xa, y, z, stairs("hh:royal_tile_stairs", "east"))
            setb(xb, y, z, stairs("hh:royal_tile_stairs", "west"))
        for x in range(xa + 1, xb):
            for z in range(za + 1, zb):
                setb(x, y, z, st("hh:royal_tiles"))
    # podium with the three season cups at the back (east), tapestries behind it
    px, pz = x1 - 3, (z0 + z1) // 2
    for dz, h, cup in ((0, 3, "gold"), (-2, 2, "silver"), (2, 1, "bronze")):
        for y in range(floor, floor + h):
            setb(px, y, pz + dz, st("polished_andesite") if y < floor + h - 1 else st("gold_block") if cup == "gold" else st("iron_block") if cup == "silver" else st("copper_block"))
        setb(px, floor + h, pz + dz, st(f"hh:season_cup_{cup}", facing="west"))
    for dz in (-4, 4):
        setb(x1 - 1, floor + 6, pz + dz, st("hh:royal_tapestry", facing="west"))
    # plinths for the heroes (armor stands with heads are set by the mod): two rows facing the aisle
    for x in range(x0 + 4, x1 - 5, 4):
        for z, fc in ((z0 + 4, "south"), (z1 - 4, "north")):
            setb(x, floor, z, st("polished_andesite"))
            setb(x, floor + 1, z, st("chiseled_stone_bricks"))
            MARKS["plinths"].append({"pos": [x, floor + 2, z], "facing": fc})
            setb(x, floor + 5, z, LANTERN)
    for x in range(x0 + 2, x1 - 1, 5):
        setb(x, floor + 8, (z0 + z1) // 2, LANTERN_H)
    MARKS["hall"] = [x0 + 2, floor, (z0 + z1) // 2]


PAVING_NAMES = ("stone_bricks", "polished_andesite", "andesite", "cracked_stone_bricks", "tuff_bricks", "cobblestone", "mossy_stone_bricks")


def is_paved(x, z):
    n = getb(x, 0, z).split(":")[1].split("[")[0]
    return n in PAVING_NAMES and isair(x, 1, z)


def free_lot(f, w, d):
    for u in range(-1, w + 1):
        for v in range(0, d + 1):
            x, z = f.w(u, v)
            if max(abs(x), abs(z)) > TOWN - 6:
                return False
            if getb(x, 0, z) != GRASS:
                return False
            for y in range(1, 16):
                if not isair(x, y, z):
                    return False
    return True


def fill_houses():
    """Town houses fronting every street: each grass cell beside a paved cell is a candidate front; the widest house
    whose lot (plus a one-block alley on each side) is still free goes there. Centre first, so the plaza fills best."""
    cands = []
    for x in range(-TOWN + 4, TOWN - 3):
        for z in range(-TOWN + 4, TOWN - 3):
            if getb(x, 0, z) != GRASS or not isair(x, 1, z):
                continue
            for side in DIRS:
                dx, dz = DV[side]
                if is_paved(x + dx, z + dz):
                    cands.append((math.hypot(x, z) + rnd.random(), x, z, side))
    cands.sort()
    n = 0
    for _, x, z, side in cands:
        if getb(x, 0, z) != GRASS:
            continue
        for w in (9, 8, 7, 6):
            d = 7 if w < 9 else 8
            # the candidate cell is the front-left corner; try it also as the front-right corner
            placed = False
            for shift in (0, -(w - 1)):
                f = Frame(x, z, side)
                ox, oz = f.w(shift, 0)
                f = Frame(ox, oz, side)
                if free_lot(f, w, d):
                    floors = 3 if rnd.random() < 0.3 else 2
                    house(ox, oz, side, w=w, d=d, floors=floors, roof=pick(("royal", 5), ("slate", 4)), style=n % 3)
                    if n % 3 == 0:
                        MARKS["npc"].append({"kind": "townsfolk", "pos": [Frame(ox, oz, side).w(w // 2, -2)[0], 1, Frame(ox, oz, side).w(w // 2, -2)[1]]})
                    n += 1
                    placed = True
                    break
            if placed:
                break
    print("houses", n)


def greenery_in_town():
    for x in range(-TOWN + 6, TOWN - 5, 3):
        for z in range(-TOWN + 6, TOWN - 5, 3):
            if getb(x, 0, z) == GRASS and all(getb(x + a, 1, z + b) == AIR for a in (-2, 0, 2) for b in (-2, 0, 2)) \
                    and all(getb(x + a, 0, z + b) == GRASS for a in (-2, 0, 2) for b in (-2, 0, 2)):
                r = rnd.random()
                if r < 0.22:
                    tree(x, z, kind=pick(("oak", 5), ("birch", 2), ("cherry", 1)), r=rnd.uniform(2.0, 2.8), trunk=rnd.randint(3, 5))
                elif r < 0.5:
                    setb(x, 1, z, pick((st("short_grass"), 4), (st("poppy"), 1), (st("dandelion"), 1), (st("cornflower"), 1)))
    # lamp posts along the avenues every 9 blocks
    for k in range(PLAZA_R + 5, TOWN - 4, 9):
        for (x, z, fc) in ((AVE + 1, k, "west"), (-AVE - 1, -k, "east"), (k, -AVE - 1, "south"), (-k, AVE + 1, "north"),
                           (-AVE - 1, k, "east"), (AVE + 1, -k, "west"), (k, AVE + 1, "north"), (-k, -AVE - 1, "south")):
            if getb(x, 1, z) == AIR:
                lamp(x, z, facing=fc)


# ------------------------------------------------------------------ outside the walls
def bridge():
    """North avenue continues over the river on a stone arch bridge with lamp posts."""
    zc = int(round(river_z(0)))
    road(-AVE, -TOWN - 4, AVE, -HALF + MARGIN)
    for z in range(zc - 9, zc + 10):
        for x in range(-AVE - 1, AVE + 2):
            arch = int(3 * math.cos((z - zc) / 9 * math.pi / 2))
            yb = 0 + (1 if abs(z - zc) < 6 else 0)
            for y in range(-3, yb + 1):
                if y >= yb - 0 or abs(x) == AVE + 1:
                    setb(x, y, z, st("stone_bricks") if y < yb else paving())
            for y in range(-3, -3 + 3 - arch + 1):
                pass
            if abs(x) == AVE + 1:
                setb(x, yb + 1, z, st("stone_brick_wall", up="true", north="none", south="none", east="none", west="none", waterlogged="false"))
            else:
                for y in range(-4, yb):
                    if is_river(x, z) and y < yb - 1 and y >= -3 and abs(z - zc) < 3:
                        setb(x, y, z, st("water", level="0") if y < -1 else AIR if y < yb - 1 else st("stone_bricks"))
    for z in (zc - 6, zc + 6):
        for x in (-AVE - 1, AVE + 1):
            lamp(x, z, y=2)


def castle():
    cx, cz, r, hh = HILL
    top = hh
    # the hilltop is the plateau of hill_h; where the river cuts the slope the bank shows bare stone (terrain())
    # curtain wall 21x21 with corner towers
    s = 10
    for x in range(cx - s, cx + s + 1):
        for z in range(cz - s, cz + s + 1):
            on = max(abs(x - cx), abs(z - cz))
            if on in (s, s - 1):
                for y in range(top + 1, top + 9):
                    setb(x, y, z, wall_stone())
                if on == s:
                    setb(x, top + 9, z, st("stone_bricks") if (x + z) % 2 == 0 else AIR)
            elif on < s - 1:
                setb(x, top, z, paving() if (x - cx) % 6 == 0 or (z - cz) % 6 == 0 else GRASS)
    # the keep
    k = 6
    for x in range(cx - k, cx + k + 1):
        for z in range(cz - k, cz + k + 1):
            on = max(abs(x - cx), abs(z - cz))
            for y in range(top + 1, top + 22):
                setb(x, y, z, wall_stone() if on == k else AIR)
            setb(x, top + 11, z, st("spruce_planks") if on < k else wall_stone())
    for y in (top + 4, top + 15):
        for (a, b) in ((0, -k), (0, k), (-k, 0), (k, 0)):
            for yy in (y, y + 1):
                setb(cx + a, yy, cz + b, st("glass_pane", north="false", south="false", east="false", west="false", waterlogged="false"))
    # keep roof: a pyramid of royal tiles
    for i in range(0, k + 2):
        y = top + 22 + i
        a = k + 1 - i
        if a < 0:
            break
        for x in range(cx - a, cx + a + 1):
            setb(x, y, cz - a, stairs("hh:royal_tile_stairs", "south")); setb(x, y, cz + a, stairs("hh:royal_tile_stairs", "north"))
        for z in range(cz - a + 1, cz + a):
            setb(cx - a, y, z, stairs("hh:royal_tile_stairs", "east")); setb(cx + a, y, z, stairs("hh:royal_tile_stairs", "west"))
            for x in range(cx - a + 1, cx + a):
                setb(x, y, z, st("hh:royal_tiles"))
    setb(cx, top + 22 + k + 2, cz, st("gold_block"))
    for y in range(top + 22 + k + 3, top + 22 + k + 7):
        setb(cx, y, cz, st("dark_oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
    MARKS["banners"].append({"pos": [cx, top + 22 + k + 7, cz], "color": "blue", "wall": False})
    # keep tapestries over the door (west face) and the door itself
    setb(cx - k, top + 1, cz, AIR); setb(cx - k, top + 2, cz, AIR); setb(cx - k, top + 3, cz, AIR)
    setb(cx - k - 1, top + 8, cz - 2, st("hh:royal_tapestry", facing="west"))
    setb(cx - k - 1, top + 8, cz + 2, st("hh:royal_tapestry", facing="west"))
    # corner towers of the curtain wall (shifted on top of the hill)
    for (a, b) in ((-s, -s), (s, -s), (-s, s), (s, s)):
        x, z = cx + a, cz + b
        if inside(x, 0, z):
            tower_on(x, z, top)
    # the gate in the west wall and a road down the hill towards the bridge
    for z in range(cz - 2, cz + 3):
        for x in (cx - s, cx - s + 1):
            for y in range(top + 1, top + 6):
                setb(x, y, z, AIR)
            setb(x, top, z, paving())
    # down the slope and west along the river to the north road (over the bridge to the town's north gate)
    for x in range(cx - s - 1, AVE, -1):
        for dz in range(-2, 3):
            z = cz + dz
            y = max(hill_h(x, cz + dz), 0)
            for yy in range(y + 1, y + 6):
                setb(x, yy, z, AIR)
            setb(x, y, z, paving() if abs(dz) == 2 else st("dirt_path"))
            for yy in range(0, y):
                setb(x, yy, z, DIRT)
            SURF[x + HALF, z + HALF] = y


def tower_on(cx, cz, base, r=3, height=13):
    """A round tower standing on a raised base (the castle hill)."""
    for x in range(cx - r - 1, cx + r + 2):
        for z in range(cz - r - 1, cz + r + 2):
            d = math.hypot(x - cx, z - cz)
            if d <= r + 0.5:
                for y in range(base + 1, base + height + 1):
                    setb(x, y, z, wall_stone() if d > r - 0.7 else AIR)
    for layer in range(7):
        rr = r + 1.3 - layer * (r + 1.3) / 7
        y = base + height + 1 + layer
        for x in range(cx - r - 2, cx + r + 3):
            for z in range(cz - r - 2, cz + r + 3):
                d = math.hypot(x - cx, z - cz)
                if rr - 1.0 < d <= rr:
                    fc = ("west" if x > cx else "east") if abs(x - cx) >= abs(z - cz) else ("north" if z > cz else "south")
                    setb(x, y, z, stairs("hh:royal_tile_stairs", fc))
                elif d <= rr - 1.0:
                    setb(x, y, z, st("hh:royal_tiles"))
    setb(cx, base + height + 8, cz, st("gold_block"))


def fields():
    """West of the town: crop strips with water channels, a pasture and a little farmstead."""
    crops = [st("wheat", age="7"), st("carrots", age="7"), st("potatoes", age="7"), st("beetroots", age="3")]
    for bi, x0 in enumerate(range(-HALF + MARGIN + 2, -TOWN - 8, 11)):
        for bj, z0 in enumerate(range(-52, 58, 11)):
            crop = crops[(bi + bj) % 4]
            for x in range(x0, x0 + 9):
                for z in range(z0, z0 + 9):
                    if is_river(x, z, 2):
                        continue
                    if z == z0 + 4:
                        setb(x, 0, z, st("water", level="0"))
                    else:
                        setb(x, 0, z, st("farmland", moisture="7"))
                        setb(x, 1, z, crop)
            for x in range(x0 - 1, x0 + 10):
                for z in (z0 - 1, z0 + 9):
                    setb(x, 0, z, st("dirt_path"))
    # pasture south-west with fences
    px0, pz0, px1, pz1 = -HALF + MARGIN + 2, 66, -TOWN - 10, HALF - MARGIN - 4
    for x in range(px0, px1 + 1):
        for z in range(pz0, pz1 + 1):
            if x in (px0, px1) or z in (pz0, pz1):
                setb(x, 1, z, st("oak_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
    setb(px1, 1, (pz0 + pz1) // 2, st("oak_fence_gate", facing="east", in_wall="false", open="false", powered="false"))
    for i in range(10):
        MARKS["animals"].append({"type": "sheep" if i % 2 else "cow",
                                 "pos": [rnd.randint(px0 + 3, px1 - 3), 1, rnd.randint(pz0 + 3, pz1 - 3)]})
    # a barn and haystacks
    house(-HALF + MARGIN + 6, 54, "south", w=9, d=7, floors=1, roof="spruce", style=2)
    for (x, z) in ((-78, 58), (-76, 60), (-80, 61)):
        setb(x, 1, z, st("hay_block", axis="y")); setb(x, 2, z, st("hay_block", axis="y"))


def race_track():
    """East of the town: an oval horse track with race gates; the archery range in the infield."""
    cx, cz, a, b = 87, 26, 17, 62
    for x in range(cx - a - 3, cx + a + 4):
        for z in range(cz - b - 3, cz + b + 4):
            if not inside(x, 0, z) or max(abs(x), abs(z)) > HALF - MARGIN:
                continue
            e = math.sqrt(((x - cx) / a) ** 2 + ((z - cz) / b) ** 2)
            w_in, w_out = 1 - 3.5 / a, 1 + 0.4 / a
            if w_in <= e <= 1.0 + 0.6 / a:
                setb(x, 0, z, st("coarse_dirt") if rnd.random() < 0.3 else st("dirt_path"))
                for y in range(1, 4):
                    setb(x, y, z, AIR)
            elif 1.0 + 0.6 / a < e <= 1.0 + 1.6 / a or w_in - 1.0 / a <= e < w_in:
                setb(x, 1, z, st("white_concrete") if False else st("birch_fence", north="false", south="false", east="false", west="false", waterlogged="false"))
    gates = [(cx - a + 1, cz, "start"), (cx, cz - b + 1, "cp1"), (cx + a - 1, cz, "cp2"), (cx, cz + b - 1, "cp3")]
    for (x, z, kind) in gates:
        # a gap in both fences where the gate stands, gate posts on both sides of the track
        MARKS["race_gates"].append({"pos": [x, 1, z], "kind": kind})
        if kind in ("start",):
            for zz in (z - 3, z + 3):
                setb(x - 1, 1, zz, st("hh:race_gate", facing="east"))
                setb(x + 1, 1, zz, st("hh:race_gate", facing="east"))
        else:
            if kind == "cp2":
                setb(x, 1, z - 3, st("hh:race_gate", facing="west")); setb(x, 1, z + 3, st("hh:race_gate", facing="west"))
            else:
                setb(x - 3, 1, z, st("hh:race_gate", facing="south")); setb(x + 3, 1, z, st("hh:race_gate", facing="south"))
    # the start: a stable with hitching posts outside the east gate, by the start line
    house(66, 34, "east", w=7, d=7, floors=1, roof="spruce", style=1)
    MARKS["stable"] = [64, 1, 30]
    # archery range in the infield: a shooting line, targets on hay at 15/22/30 blocks
    lx, lz = cx - 9, cz - 30
    for z in range(lz - 3, lz + 4):
        setb(lx, 0, z, st("stripped_spruce_log", axis="z"))
    setb(lx - 1, 1, lz, st("lectern", facing="east", has_book="false", powered="false"))
    targets = []
    for i, dist in enumerate((10, 15, 19)):
        for dz in (-2, 2):
            tx, tz = lx + dist, lz + dz + (i - 1) * 1
            setb(tx, 1, tz, st("hay_block", axis="y"))
            setb(tx, 2, tz, st("target", power="0"))
            targets.append([tx, 2, tz])
    MARKS["archery"] = {"line": [lx, 1, lz], "lectern": [lx - 1, 1, lz], "targets": targets}


def approach():
    """South: the road from the edge of the capital to the main gate, lined with trees and lamp posts."""
    road(-AVE, TOWN + 3, AVE, HALF - MARGIN)
    for z in range(TOWN + 8, HALF - MARGIN - 2, 8):
        for x in (-AVE - 3, AVE + 3):
            tree(x, z, kind="oak" if (z // 8) % 2 else "birch", r=2.3, trunk=4)
        lamp(-AVE - 1, z + 4, facing="east"); lamp(AVE + 1, z + 4, facing="west")
    # the east and west avenues continue out of the gates as dirt roads
    for x0, x1 in ((TOWN + 3, HALF - MARGIN), (-HALF + MARGIN, -TOWN - 3)):
        for x in range(x0, x1 + 1):
            for z in range(-2, 3):
                setb(x, 0, z, st("dirt_path") if abs(z) < 2 else paving())
                for y in range(1, 5):
                    setb(x, y, z, AIR)


def outside_trees():
    for _ in range(170):
        x, z = rnd.randint(-HALF + MARGIN, HALF - MARGIN - 1), rnd.randint(-HALF + MARGIN, HALF - MARGIN - 1)
        if max(abs(x), abs(z)) < TOWN + 6 or is_river(x, z, 3):
            continue
        y = int(SURF[x + HALF, z + HALF])
        if getb(x, y, z) != GRASS:
            continue
        if any(getb(x + a, y + 1, z + b) != AIR for a in (-2, 0, 2) for b in (-2, 0, 2)):
            continue
        if any(getb(x + a, y, z + b) != GRASS for a in (-2, 0, 2) for b in (-2, 0, 2)):
            continue
        tree(x, z, y=y + 1, kind=pick(("oak", 6), ("birch", 3), ("spruce", 2), ("dark", 1)), r=rnd.uniform(2.2, 3.2), trunk=rnd.randint(4, 6))


def town_lights_and_guards():
    MARKS["spawn"] = {"pos": [0, 1, TOWN - 8], "yaw": 180.0}
    for (x, z) in ((-8, 0), (8, 0), (0, -8), (0, 8)):
        MARKS["npc"].append({"kind": "townsfolk", "pos": [x, 1, z]})
    for (x, z) in ((-5, TOWN - 5), (5, TOWN - 5), (-5, -TOWN + 5), (5, -TOWN + 5), (TOWN - 5, -5), (TOWN - 5, 5), (-TOWN + 5, -5), (-TOWN + 5, 5)):
        MARKS["npc"].append({"kind": "gate_guard", "pos": [x, 1, z]})
    MARKS["signpost"] = [AVE + 3, 1, PLAZA_R + 2]
    setb(AVE + 3, 1, PLAZA_R + 2, st("hh:signpost", facing="south"))


# ------------------------------------------------------------------ write
def build():
    terrain()
    avenues()
    plaza()
    town_walls()
    for s in DIRS:
        gatehouse(s)
    for (x, z) in ((-TOWN, -TOWN), (TOWN, -TOWN), (-TOWN, TOWN), (TOWN, TOWN)):
        round_tower(x, z)
    arena()
    market()
    tavern()
    hall_of_fame()
    fill_houses()
    greenery_in_town()
    bridge()
    castle()
    fields()
    race_track()
    approach()
    outside_trees()
    town_lights_and_guards()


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
    with gzip.open(os.path.join(OUT, "capital.bin"), "wb", compresslevel=9) as f:
        f.write(buf.getvalue())
    with open(os.path.join(OUT, "capital_marks.json"), "w", encoding="utf-8") as f:
        json.dump(MARKS, f, indent=1)
    size = os.path.getsize(os.path.join(OUT, "capital.bin"))
    print(f"capital: palette {len(PALETTE)}, runs {len(starts)}, {size // 1024} KB, npc {len(MARKS['npc'])}")


def preview(path):
    from PIL import Image
    colours = {}

    def colour(s):
        if s in colours:
            return colours[s]
        n = s.split("[")[0].split(":")[1]
        table = [("water", (52, 98, 200)), ("royal_tile", (46, 74, 170)), ("slate_tile", (70, 74, 88)), ("leaves", (60, 130, 50)),
                 ("grass", (96, 160, 70)), ("sand", (220, 205, 150)), ("farmland", (110, 80, 50)), ("wheat", (210, 190, 80)),
                 ("carrots", (230, 140, 40)), ("potatoes", (180, 170, 80)), ("beetroots", (160, 50, 60)), ("path", (150, 125, 80)),
                 ("dirt", (130, 95, 60)), ("plaster", (235, 228, 210)), ("awning", (230, 190, 60)), ("blue_concrete", (40, 60, 160)),
                 ("yellow_concrete", (230, 190, 40)), ("gold", (240, 200, 60)), ("spruce", (110, 80, 50)), ("log", (70, 50, 30)),
                 ("fence", (120, 90, 60)), ("quartz", (235, 230, 225)), ("smooth_stone", (170, 170, 170)), ("diorite", (200, 200, 200)),
                 ("lamp", (250, 220, 120)), ("lantern", (250, 220, 120)), ("stone_brick", (150, 150, 150)), ("brick", (150, 70, 50)), ("hay", (200, 170, 40)),
                 ("stone", (140, 140, 140)), ("andesite", (135, 135, 135)), ("cobble", (120, 120, 120)), ("tuff", (110, 110, 100))]
        c = (200, 0, 200)
        for k, v in table:
            if k in n:
                c = v
                break
        colours[s] = c
        return c
    img = Image.new("RGB", (W, W))
    px = img.load()
    for ix in range(W):
        for iz in range(W):
            col = G[ix, :, iz]
            nz = np.flatnonzero(col)
            if len(nz) == 0:
                continue
            top = nz[-1]
            c = colour(PALETTE[col[top]])
            shade = 0.75 + 0.25 * min(1.0, (top - 12) / 20.0) if top > 12 else 0.8
            px[ix, iz] = tuple(max(0, min(255, int(v * shade))) for v in c)
    img = img.resize((W * 4, W * 4), Image.NEAREST)
    img.save(path)
    print("preview", path)


if __name__ == "__main__":
    build()
    write()
    if "--preview" in sys.argv:
        preview(sys.argv[sys.argv.index("--preview") + 1] if len(sys.argv) > sys.argv.index("--preview") + 1 else "/tmp/capital.png")
