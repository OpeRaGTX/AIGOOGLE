#!/usr/bin/env python3
"""Wave G2 (orchestrator): the Ashborn fort layouts as blueprints in data/hearthholm/blueprints/forts/ plus a marker file
<name>.meta.json per fort (chests, war banner, cage gate, prisoner / archer / captain / garrison spots, rift) for the G2
code. Frame as in gen_h2_blueprints.py: x west->east, z from the front row (z=0 = gate side), layer 0 = ground cover,
layer 1 = ground level. "north" in block states = towards the gate. Markers use the same (x, layer, z) frame:
world = Blueprint.toWorld(stake, facing, x, layer, z).
Run: python tools/gen_g2_forts.py"""
import json
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_h2_blueprints import Grid, AIR, D, st, hh  # noqa: E402

FD = os.path.join(D, "forts")
LOG = hh("charred_log", axis="y")
LOGX = hh("charred_log", axis="x")
LOGZ = hh("charred_log", axis="z")
PLANK = hh("charred_planks")
DPL = st("dark_oak_planks")
DSLAB_TOP = st("dark_oak_slab", type="top")
FENCE = "minecraft:dark_oak_fence"
BARS = "minecraft:iron_bars"
SKULL = st("skeleton_skull", rotation=8)          # faces the gate
FIRE = st("campfire", facing="north", lit=True, signal_fire=False, waterlogged=False)


def brazier(f="north"):
    return hh("ash_brazier", facing=f)


def banner(f="north"):
    return hh("ash_war_banner", facing=f)


class Fort:
    def __init__(self, name, w, h, d, seed):
        self.name, self.g, self.rnd = name, Grid(w, h, d), random.Random(seed)
        self.m = {"chests": [], "banner": None, "cage_gate": None, "prisoners": [], "archers": [], "captain": None,
                  "garrison": [], "rift": None}

    # ---- ground
    def ground(self, x0, z0, x1, z1, mix=(("coarse_dirt", 6), ("gravel", 3), ("soul_soil", 1))):
        pool = [m for m, k in mix for _ in range(k)]
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                self.g.set(x, 0, z, st(self.rnd.choice(pool)))

    def path(self, x0, z0, x1, z1, block="dirt_path"):
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                self.g.set(x, 0, z, st(block))

    # ---- walls: jagged charred-log palisade, skulls on a few posts
    def wall(self, x0, z0, x1, z1, base=4, gate=None, skulls=()):
        cells = [(x, z0) for x in range(x0, x1 + 1)] + [(x, z1) for x in range(x0, x1 + 1)] + \
                [(x0, z) for z in range(z0 + 1, z1)] + [(x1, z) for z in range(z0 + 1, z1)]
        for x, z in cells:
            if gate and gate[0] <= x <= gate[1] and z == z0:
                continue
            top = base + ((x * 7 + z * 13) % 3 == 0)
            post = LOG if self.rnd.random() < 0.72 else st("dark_oak_log", axis="y")   # charred and half-burnt posts mixed
            for y in range(1, top + 1):
                self.g.set(x, y, z, post)
            if (x, z) in skulls:
                self.g.set(x, top + 1, z, SKULL)

    def gatehouse(self, x0, x1, z, h=6):
        """Log pillars either side of the gap, a horizontal log lintel, braziers on top."""
        for x in (x0 - 1, x1 + 1):
            for y in range(1, h + 1):
                self.g.set(x, y, z, LOG)
        for x in range(x0 - 1, x1 + 2):
            self.g.set(x, 4, z, LOGX)
        self.g.set(x0 - 1, h + 1, z, brazier())
        self.g.set(x1 + 1, h + 1, z, brazier())

    # ---- a 5x5 watch tower: planked walls, ladder, platform at layer 5, fence parapet, brazier and banner on top
    def tower(self, x0, z0, door="south"):
        g = self.g
        for dz in range(5):
            for dx in range(5):
                x, z = x0 + dx, z0 + dz
                corner = dx in (0, 4) and dz in (0, 4)
                ring = dx in (0, 4) or dz in (0, 4)
                if corner:
                    for y in range(1, 9):
                        g.set(x, y, z, LOG)
                elif ring:
                    for y in range(1, 5):
                        g.set(x, y, z, PLANK)
                    if y_slit := (dx == 2 or dz == 2):
                        g.set(x, 3, z, AIR)                    # arrow slits
                    g.set(x, 5, z, DPL)
                    g.set(x, 6, z, FENCE)
                else:
                    g.set(x, 5, z, DPL)
                    g.set(x, 1, z, AIR)
        # door on the inner side, ladder against the opposite inner wall
        side = {"south": (2, 4), "north": (2, 0), "east": (4, 2), "west": (0, 2)}[door]
        g.set(x0 + side[0], 1, z0 + side[1], AIR)
        g.set(x0 + side[0], 2, z0 + side[1], AIR)
        g.set(x0 + side[0], 3, z0 + side[1], PLANK)
        lad = {"south": ((2, 1), "south"), "north": ((2, 3), "north"), "east": ((1, 2), "east"), "west": ((3, 2), "west")}[door]
        (lx, lz), lf = lad
        for y in range(1, 6):
            g.set(x0 + lx, y, z0 + lz, st("ladder", facing=lf, waterlogged=False))
        g.set(x0 + 1, 6, z0 + 1, brazier()) if (lx, lz) != (1, 1) else g.set(x0 + 3, 6, z0 + 3, brazier())
        self.m["archers"] += [[x0 + 2, 6, z0 + 2], [x0 + 3, 6, z0 + 1] if (lx, lz) != (3, 1) else [x0 + 1, 6, z0 + 3]]

    # ---- an A-frame wool tent opening to the gate, carpet inside
    def tent(self, x0, z0, w, d, wool="black_wool", carpet="black_carpet", stripe=None):
        g = self.g
        half = w // 2
        for dz in range(d):
            for dx in range(w):
                x, z = x0 + dx, z0 + dz
                lvl = half - abs(dx - half)            # 0 at the edges, half at the ridge
                g.set(x, lvl + 1, z, st(stripe if stripe and dz == d // 2 else wool))
                if dz == d - 1:                         # closed back wall
                    for y in range(1, lvl + 1):
                        g.set(x, y, z, st(wool))
                elif 0 < dx < w - 1:
                    g.set(x, 1, z, st(carpet))
        g.set(x0 + half, half + 2, z0, FENCE)            # ridge pole
        return x0 + half

    def longhouse(self, x0, z0, w, d, roof_y=4):
        """Open-sided barracks: log posts, a slab roof, a plank back wall."""
        g = self.g
        for dz in range(d):
            for dx in range(w):
                x, z = x0 + dx, z0 + dz
                if dx in (0, w - 1) and dz % 3 == 0 or (dx in (0, w - 1) and dz == d - 1):
                    for y in range(1, roof_y):
                        g.set(x, y, z, LOG)
                if dz == d - 1 and 0 < dx < w - 1:
                    for y in range(1, roof_y):
                        g.set(x, y, z, PLANK)
                g.set(x, roof_y, z, DSLAB_TOP)
        for dx in range(-1, w + 1):                       # overhanging eaves of plank stairs would need more cells; a log beam
            g.set(x0 + max(0, min(w - 1, dx)), roof_y, z0, LOGX)

    def chest(self, x, y, z, kind, facing="north"):
        self.g.set(x, y, z, st("chest", facing=facing, type="single", waterlogged=False))
        self.m["chests"].append({"pos": [x, y, z], "kind": kind})

    def cage(self, x0, z0):
        """5x5 iron-bar cage (3x3 inside), slab roof, a palisade gate in the front (north) side."""
        g = self.g
        for dz in range(5):
            for dx in range(5):
                x, z = x0 + dx, z0 + dz
                ring = dx in (0, 4) or dz in (0, 4)
                if dx in (0, 4) and dz in (0, 4):
                    for y in range(1, 3):
                        g.set(x, y, z, LOG)
                elif ring:
                    for y in range(1, 3):
                        g.set(x, y, z, BARS)
                g.set(x, 3, z, DSLAB_TOP)
                if not ring:
                    g.set(x, 0, z, st("coarse_dirt"))
        g.set(x0 + 2, 1, z0, hh("palisade_gate", facing="north", half="lower", hinge="left", open=False, powered=False))
        g.set(x0 + 2, 2, z0, hh("palisade_gate", facing="north", half="upper", hinge="left", open=False, powered=False))
        g.set(x0 + 1, 1, z0 + 3, st("hay_block", axis="y"))
        self.m["cage_gate"] = [x0 + 2, 1, z0]
        self.m["prisoners"] = [[x0 + 1, 1, z0 + 1], [x0 + 3, 1, z0 + 1], [x0 + 2, 1, z0 + 2], [x0 + 3, 1, z0 + 3]]

    def skull_pole(self, x, z, h=2):
        for y in range(1, h + 1):
            self.g.set(x, y, z, FENCE)
        self.g.set(x, h + 1, z, SKULL)

    def connect(self):
        """Fences and iron bars get explicit side connections (the instant builder may place without shape updates)."""
        g = self.g
        dirs = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}

        def solid(s):
            return s not in (AIR, None) and not any(k in s for k in ("carpet", "ladder", "skull", "campfire", "brazier",
                                                                     "banner", "chest", "slab", "gate", "torch"))
        for y in range(g.h):
            for z in range(g.d):
                for x in range(g.w):
                    s = g.get(x, y, z)
                    if s not in (FENCE, BARS):
                        continue
                    props = {}
                    for dname, (dx, dz) in dirs.items():
                        nx, nz = x + dx, z + dz
                        ok = 0 <= nx < g.w and 0 <= nz < g.d and solid(g.get(nx, y, nz))
                        props[dname] = ok
                    props["waterlogged"] = False
                    g.set(x, y, z, st(s.split(":")[1], **props))

    def save(self):
        self.connect()
        os.makedirs(FD, exist_ok=True)
        self.g.save("forts/" + self.name)
        with open(os.path.join(FD, self.name + ".meta.json"), "w", encoding="utf-8") as f:
            json.dump({"size": [self.g.w, self.g.h, self.g.d]} | self.m, f, indent=1)
            f.write("\n")


def ash_camp():
    f = Fort("ash_camp", 13, 8, 13, 101)
    g = f.g
    f.ground(0, 0, 12, 12)
    f.path(5, 4, 7, 8, "gravel")
    # a crude ring of stakes with a gap at the front
    for x, z in [(x, 0) for x in range(1, 12)] + [(x, 12) for x in range(1, 12)] + [(0, z) for z in range(1, 12)] + [(12, z) for z in range(1, 12)]:
        if 5 <= x <= 7 and z == 0 or (x + z) % 2:
            continue
        for y in range(1, 3 + ((x * 3 + z) % 2)):
            g.set(x, y, z, LOG)
    f.skull_pole(4, 0)
    f.skull_pole(8, 0)
    # the fire and log seats
    g.set(6, 1, 6, FIRE)
    g.set(6, 1, 4, LOGX); g.set(6, 1, 8, LOGX); g.set(4, 1, 6, LOGZ); g.set(8, 1, 6, LOGZ)
    # two tents at the back, a barrel and the chest
    f.tent(1, 7, 5, 4, "black_wool", "gray_carpet")
    f.tent(7, 7, 5, 4, "gray_wool", "black_carpet", stripe="red_wool")
    g.set(2, 1, 9, st("barrel", facing="up", open=False))
    f.chest(9, 1, 9, "camp")
    # watch post: a 2x2 log stand with a ladder
    for x in (1, 2):
        for z in (1, 2):
            for y in range(1, 4):
                g.set(x, y, z, LOG)
    for y in range(1, 4):
        g.set(3, y, 2, st("ladder", facing="east", waterlogged=False))
    g.set(1, 4, 1, brazier())
    f.m["archers"] = [[2, 4, 2]]
    g.set(6, 1, 2, banner())
    f.m["banner"] = [6, 1, 2]
    f.m["garrison"] = [[5, 1, 5], [7, 1, 5], [5, 1, 7], [7, 1, 7]]
    f.save()


def ash_fort():
    W = 27
    f = Fort("ash_fort", W, 11, W, 202)
    g = f.g
    f.ground(0, 0, W - 1, W - 1)
    f.path(12, 0, 14, 16)
    f.wall(0, 0, W - 1, W - 1, base=4, gate=(12, 14), skulls=((6, 0), (20, 0), (0, 13), (W - 1, 13)))
    f.gatehouse(12, 14, 0)
    for x0, z0, door in ((0, 0, "south"), (W - 5, 0, "south"), (0, W - 5, "north"), (W - 5, W - 5, "north")):
        f.tower(x0, z0, door)
    # the captain's tent: big, black with a red stripe, chest at the back, the war banner at its door
    f.tent(9, 18, 9, 7, "black_wool", "red_carpet", stripe="red_wool")
    f.chest(13, 1, 23, "captain")
    g.set(11, 1, 22, brazier()); g.set(15, 1, 22, brazier())
    g.set(13, 1, 17, banner())
    f.m["banner"] = [13, 1, 17]
    f.m["captain"] = [13, 1, 20]
    # barracks on the left, forge on the right
    f.longhouse(5, 7, 6, 8)
    for z in (8, 10, 12):
        g.set(7, 1, z, st("black_carpet")); g.set(8, 1, z, st("black_carpet"))
    g.set(6, 1, 13, st("barrel", facing="up", open=False))
    f.chest(9, 1, 13, "fort")
    for x0, z0 in ((17, 8),):
        for dz in range(5):
            for dx in range(5):
                g.set(x0 + dx, 0, z0 + dz, st("polished_blackstone"))
        g.set(18, 1, 12, st("blast_furnace", facing="north", lit=True))
        g.set(19, 1, 12, st("blast_furnace", facing="north", lit=True))
        g.set(20, 1, 10, st("anvil", facing="east"))
        g.set(17, 1, 12, st("smithing_table"))
        g.set(21, 1, 12, st("coal_block"))
        g.set(21, 2, 12, brazier())
        f.chest(17, 1, 9, "fort", "east")
        for x, z in ((17, 8), (21, 8), (17, 12), (21, 12)):
            if g.get(x, 1, z) == AIR:
                for y in range(1, 4):
                    g.set(x, y, z, LOG)
        for dz in range(5):
            for dx in range(5):
                g.set(x0 + dx, 4, z0 + dz, DSLAB_TOP)
    # the prisoners' cage at the back right, skull poles and a central fire
    f.cage(20, 18)
    g.set(13, 1, 12, FIRE)
    for x, z in ((11, 12), (15, 12)):
        g.set(x, 1, z, LOGZ)
    f.skull_pole(10, 3)
    f.skull_pole(16, 3)
    g.set(4, 1, 17, st("hay_block", axis="y")); g.set(5, 1, 17, st("hay_block", axis="x")); g.set(4, 2, 17, st("barrel", facing="up", open=False))
    f.m["garrison"] = [[12, 1, 11], [14, 1, 11], [7, 1, 9], [8, 1, 11], [19, 1, 11], [13, 1, 15], [6, 1, 17], [18, 1, 16]]
    f.save()


def ash_warcamp():
    W = 35
    f = Fort("ash_warcamp", W, 11, W, 303)
    g = f.g
    f.ground(0, 0, W - 1, W - 1, mix=(("coarse_dirt", 4), ("gravel", 3), ("soul_soil", 3), ("tuff", 1)))
    f.path(16, 0, 18, 13)
    f.wall(0, 0, W - 1, W - 1, base=3, gate=(16, 18), skulls=((8, 0), (26, 0)))
    f.wall(4, 4, W - 5, W - 5, base=5, gate=(16, 18), skulls=((10, 4), (24, 4), (4, 17), (W - 5, 17)))
    f.gatehouse(16, 18, 4, h=7)
    # the killing ground between the two palisades: braziers on posts and skull poles
    for x, z in ((2, 2), (32, 2), (2, 32), (32, 32), (10, 2), (24, 2), (2, 17), (32, 17), (17, 32)):
        for y in (1, 2):
            g.set(x, y, z, FENCE)
        g.set(x, 3, z, brazier())
    for x, z in ((6, 2), (28, 2), (2, 9), (32, 9), (2, 25), (32, 25)):
        f.skull_pole(x, z, 2)
    for x in (13, 21):   # outer gate posts
        for y in range(1, 6):
            g.set(x, y, 0, LOG)
        g.set(x, 6, 0, brazier())
    for x0, z0, door in ((4, 4, "south"), (W - 9, 4, "south"), (4, W - 9, "north"), (W - 9, W - 9, "north")):
        f.tower(x0, z0, door)
    # the rift dais in the middle: blackstone steps, crying obsidian, braziers, the rift core
    c = 17
    for dz in range(-3, 4):
        for dx in range(-3, 4):
            g.set(c + dx, 0, c + dz, st("polished_blackstone_bricks"))
            if max(abs(dx), abs(dz)) <= 2:
                g.set(c + dx, 1, c + dz, st("polished_blackstone"))
            if max(abs(dx), abs(dz)) <= 1:
                g.set(c + dx, 2, c + dz, st("crying_obsidian") if (dx + dz) % 2 else st("polished_blackstone"))
    g.set(c, 3, c, hh("rift_core"))
    for dx, dz in ((-2, -2), (2, -2), (-2, 2), (2, 2)):
        g.set(c + dx, 2, c + dz, brazier())
    f.m["rift"] = [c, 3, c]
    # captain's war tent at the back, two barracks, forge corner, cage
    f.tent(12, 23, 11, 7, "black_wool", "red_carpet", stripe="red_wool")
    f.chest(17, 1, 28, "warcamp")
    g.set(17, 1, 22, banner())
    f.m["banner"] = [17, 1, 22]
    f.m["captain"] = [17, 1, 25]
    f.longhouse(6, 10, 6, 9)
    f.longhouse(23, 10, 6, 9)
    f.chest(10, 1, 17, "fort")
    f.chest(24, 1, 17, "fort")
    for x0 in (7, 24):
        for z in (11, 13, 15):
            g.set(x0, 1, z, st("black_carpet")); g.set(x0 + 1, 1, z, st("black_carpet"))
    f.cage(24, 22)
    g.set(8, 1, 22, st("blast_furnace", facing="north", lit=True)); g.set(9, 1, 22, st("anvil", facing="east"))
    g.set(10, 1, 22, st("coal_block")); g.set(10, 2, 22, brazier())
    f.chest(8, 1, 24, "fort")
    for x, z in ((14, 8), (20, 8), (12, 20), (22, 20)):
        f.skull_pole(x, z, 3)
    f.m["garrison"] = [[c - 4, 1, c - 4], [c + 4, 1, c - 4], [c - 4, 1, c + 4], [c + 4, 1, c + 4], [8, 1, 12], [9, 1, 14],
                       [25, 1, 12], [26, 1, 14], [17, 1, 9], [15, 1, 21], [19, 1, 21], [9, 1, 23]]
    f.save()


if __name__ == "__main__":
    ash_camp()
    ash_fort()
    ash_warcamp()
    print("forts written to", FD)
