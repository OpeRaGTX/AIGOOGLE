#!/usr/bin/env python3
"""Wave G3 (orchestrator): the three neighbour village layouts (forest / fishing / mining) as single blueprints in
data/hearthholm/blueprints/villages/ plus <name>.meta.json markers (elder, residents, market, beds, gates, raid spawns,
fire spots, messenger start). Vanilla blocks only (plus the village banner), so an instant build never registers anything
with a player settlement. Frame as in gen_g2_forts.py: x west->east, z from the front gate (z = 0), layer 0 = ground
cover ('~' keeps the ground), layer 1 = ground level; "north" = towards the front gate.
Run: python tools/gen_g3_villages.py"""
import json
import os
import random
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_h2_blueprints import Grid, AIR, D, st, hh  # noqa: E402

VD = os.path.join(D, "villages")
POOL = ("LPRcDdGTCKbBlpMfhtFgSsWwXxYyZzAaEeHIiJjkmnoqruvVNOQU0123456789@#$%&*+=?!/<>"
        + "ÀÁÂÃÄÅÆÇÈÉÊËÌÍÎÏÐÑÒÓÔÕÖØÙÚÛÜÝÞßàáâãäåæçèéêëìíîïðñòóôõöøùúûüýþÿ"
        + "АБВГДЕЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯабвгдежзийклмнопрстуфхцчшщъыьэюя")
assert len(set(POOL)) == len(POOL) and not set(POOL) & set(".~ ")


class VGrid(Grid):
    def save_to(self, path):
        pal, rev, layers = {}, {}, []
        for y in range(self.h):
            rows = []
            for z in range(self.d):
                row = ""
                for x in range(self.w):
                    s = self.c[y][z][x]
                    if y == 0 and s == AIR:
                        s = None
                    if s is None:
                        row += "~"
                    elif s == AIR:
                        row += "."
                    else:
                        if s not in rev:
                            rev[s] = POOL[len(rev)]
                            pal[rev[s]] = s
                        row += rev[s]
                rows.append(row)
            layers.append(rows)
        with open(path, "w", encoding="utf-8") as f:
            json.dump({"palette": pal, "layers": layers}, f, indent=1, ensure_ascii=False)
            f.write("\n")
        return len(pal)


OPP = {"north": "south", "south": "north", "east": "west", "west": "east"}


class Village:
    def __init__(self, name, kind, size, h, seed, wood, logw, roof, wool):
        self.name, self.kind, self.W = name, kind, size
        self.g = VGrid(size, h, size)
        self.rnd = random.Random(seed)
        self.wood, self.logw, self.roof, self.wool = wood, logw, roof, wool
        self.m = {"kind": kind, "elder": None, "residents": [], "market": [], "beds": [], "gates": [], "banner": None,
                  "raid_spawns": [], "fire_spots": [], "messenger_start": None, "hall": None}

    # ---- primitives
    def s(self, x, y, z, b):
        self.g.set(x, y, z, b)

    def free(self, x, y, z):
        return self.g.get(x, y, z) == AIR

    def path(self, x0, z0, x1, z1, b="dirt_path"):
        for z in range(min(z0, z1), max(z0, z1) + 1):
            for x in range(min(x0, x1), max(x0, x1) + 1):
                self.s(x, 0, z, st(b))

    def lamp(self, x, z, h=2):
        for y in range(1, h + 1):
            self.s(x, y, z, "minecraft:" + self.wood + "_fence")
        self.s(x, h + 1, z, st("lantern", hanging=False, waterlogged=False))

    # ---- a gabled house; door on `door` side; returns interior box
    def house(self, x0, z0, w, d, door="east", hw=None, beds=1, wall=None, base=None, extras=True, ridge="x"):
        g, W = self.g, self.wood
        hw = hw or self.rnd.choice((3, 3, 4))
        wall = wall or st(W + "_planks")
        frame = st(self.logw + "_log", axis="y")
        x1, z1 = x0 + w - 1, z0 + d - 1
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                self.s(x, 0, z, base or st(W + "_planks"))
                edge = x in (x0, x1) or z in (z0, z1)
                corner = x in (x0, x1) and z in (z0, z1)
                for y in range(1, hw + 1):
                    self.s(x, y, z, frame if corner else (wall if edge else AIR))
        # windows in the middle of each wall, glass panes
        for (x, z) in ((x0 + w // 2, z0), (x0 + w // 2, z1), (x0, z0 + d // 2), (x1, z0 + d // 2)):
            self.s(x, 2, z, "minecraft:glass_pane")
        # door
        dx, dz = {"north": (x0 + w // 2, z0), "south": (x0 + w // 2, z1), "west": (x0, z0 + d // 2), "east": (x1, z0 + d // 2)}[door]
        if door in ("east", "west"):
            dz = z0 + 1 if d > 4 else dz
        self.s(dx, 1, dz, st(W + "_door", facing=door, half="lower", hinge="left", open=False, powered=False))
        self.s(dx, 2, dz, st(W + "_door", facing=door, half="upper", hinge="left", open=False, powered=False))
        if door in ("east", "west"):
            self.s(dx, 2, z0 + d // 2, wall)   # the side window moves away from the door
        out = {"north": (dx, dz - 1), "south": (dx, dz + 1), "east": (dx + 1, dz), "west": (dx - 1, dz)}[door]
        # gabled roof, eaves one block out; ridge across the street (along x) by default, so every gable faces the street
        R = self.roof
        if ridge == "z":
            half = (w + 1) // 2
            for k in range(half + 1):
                y = hw + k
                lx, rx = x0 - 1 + k, x1 + 1 - k
                for z in range(z0 - 1, z1 + 2):
                    if lx < rx:
                        self.s(lx, y, z, st(R + "_stairs", facing="east", half="bottom", shape="straight", waterlogged=False))
                        self.s(rx, y, z, st(R + "_stairs", facing="west", half="bottom", shape="straight", waterlogged=False))
                    elif lx == rx:
                        self.s(lx, y, z, st(R + "_slab", type="bottom", waterlogged=False))
                if k >= 1:
                    for x in range(lx + 1, rx):
                        for z in (z0, z1):
                            self.s(x, y, z, wall)
        else:
            half = (d + 1) // 2
            for k in range(half + 1):
                y = hw + k
                lz, rz = z0 - 1 + k, z1 + 1 - k
                for x in range(x0 - 1, x1 + 2):
                    if lz < rz:
                        self.s(x, y, lz, st(R + "_stairs", facing="south", half="bottom", shape="straight", waterlogged=False))
                        self.s(x, y, rz, st(R + "_stairs", facing="north", half="bottom", shape="straight", waterlogged=False))
                    elif lz == rz:
                        self.s(x, y, lz, st(R + "_slab", type="bottom", waterlogged=False))
                if k >= 1:
                    for z in range(lz + 1, rz):
                        for x in (x0, x1):
                            self.s(x, y, z, wall)
            if extras and self.free(x0 + w // 2, hw + half + 1, z0 + d // 2) and hw + half + 1 < self.g.h:
                self.s(x0 + w // 2, hw + half, z0 + d // 2 + 1, st("cobblestone"))      # a chimney
                self.s(x0 + w // 2, hw + half + 1, z0 + d // 2 + 1, st("cobblestone_wall", north="none", south="none", east="none", west="none", up=True, waterlogged=False))
        # inside: beds along the back wall, a lantern, a table or barrel
        placed = 0
        for i in range(beds):
            bx = x0 + 1 + i * 2
            if bx >= x1:
                break
            if self.free(bx, 1, z1 - 2) and self.free(bx, 1, z1 - 1):
                self.s(bx, 1, z1 - 2, st(self.wool + "_bed", facing="south", part="foot", occupied=False))
                self.s(bx, 1, z1 - 1, st(self.wool + "_bed", facing="south", part="head", occupied=False))
                self.m["beds"].append([bx, 1, z1 - 2])
                placed += 1
        if extras:
            if self.free(x1 - 1, 1, z0 + 1):
                self.s(x1 - 1, 1, z0 + 1, st("barrel", facing="up", open=False))
            if self.free(x0 + 1, 1, z0 + 1):
                self.s(x0 + 1, 1, z0 + 1, st("crafting_table"))
            self.s(x0 + 1, hw, z0 + 1, st("lantern", hanging=True, waterlogged=False)) if self.g.get(x0 + 1, hw + 1, z0 + 1) != AIR else None
        self.m["residents"].append([x0 + w // 2, 1, z0 + d // 2])
        self.m["fire_spots"].append([x0 + w // 2, hw + 1, z0 + d // 2])
        return out

    def stall(self, x0, z0, canopy, goods):
        """A 3x2 market stall: fence posts, a wool canopy, barrels and a goods block on the counter."""
        F = "minecraft:" + self.wood + "_fence"
        for x, z in ((x0, z0), (x0 + 2, z0), (x0, z0 + 1), (x0 + 2, z0 + 1)):
            self.s(x, 1, z, F)
            self.s(x, 2, z, F)
        for x in range(x0, x0 + 3):
            for z in range(z0, z0 + 2):
                self.s(x, 3, z, st(canopy))
        self.s(x0 + 1, 1, z0, st(self.wood + "_slab", type="top", waterlogged=False))
        self.s(x0 + 1, 2, z0, goods)
        self.s(x0 + 1, 1, z0 + 1, st("barrel", facing="up", open=False))
        self.m["market"].append([x0 + 1, 1, z0 - 1])

    def palisade(self, gates):
        """Fence ring with log posts every 4 blocks and lanterns, open gateways under a log arch."""
        W = self.W
        F = "minecraft:" + self.wood + "_fence"
        LOGX = st(self.logw + "_log", axis="x")
        ring = [(x, 0) for x in range(W)] + [(x, W - 1) for x in range(W)] + [(0, z) for z in range(1, W - 1)] + [(W - 1, z) for z in range(1, W - 1)]
        for x, z in ring:
            if any(gx - 1 <= x <= gx + 1 and z == gz for gx, gz in gates):
                continue
            post = (x + z) % 4 == 0 or (x in (0, W - 1) and z in (0, W - 1))
            if post:
                for y in (1, 2):
                    self.s(x, y, z, st(self.logw + "_log", axis="y"))
                if (x + z) % 8 == 0:
                    self.s(x, 3, z, st("lantern", hanging=False, waterlogged=False))
            else:
                self.s(x, 1, z, F)
                self.s(x, 2, z, F)
        for gx, gz in gates:
            for x in (gx - 2, gx + 2):
                for y in (1, 2, 3):
                    self.s(x, y, gz, st(self.logw + "_log", axis="y"))
                self.s(x, 4, gz, st("lantern", hanging=False, waterlogged=False))
            for x in range(gx - 2, gx + 3):
                self.s(x, 4, gz, LOGX) if x not in (gx - 2, gx + 2) else None
            self.m["gates"].append([gx, 1, gz])
            out = -3 if gz == 0 else W + 2
            self.m["raid_spawns"].append([gx, 1, out])

    def plaza(self, cx, cz, r=4, b="cobblestone"):
        for z in range(cz - r, cz + r + 1):
            for x in range(cx - r, cx + r + 1):
                if abs(x - cx) + abs(z - cz) <= r + 2:
                    self.s(x, 0, z, st(b if (x + z) % 3 else "andesite"))

    def well(self, cx, cz):
        for z in range(cz - 1, cz + 2):
            for x in range(cx - 1, cx + 2):
                self.s(x, 0, z, st("cobblestone"))
                if (x, z) != (cx, cz):
                    self.s(x, 1, z, st("cobblestone_wall", north="none", south="none", east="none", west="none", up=True, waterlogged=False))
        self.s(cx, 0, cz, st("water", level=0))
        for x, z in ((cx - 1, cz - 1), (cx + 1, cz - 1), (cx - 1, cz + 1), (cx + 1, cz + 1)):
            self.s(x, 2, z, "minecraft:" + self.wood + "_fence")
        for z in range(cz - 1, cz + 2):
            for x in range(cx - 1, cx + 2):
                self.s(x, 3, z, st(self.roof + "_slab", type="bottom", waterlogged=False))

    def field(self, x0, z0, w, d, crop):
        for z in range(z0, z0 + d):
            for x in range(x0, x0 + w):
                if z == z0 + d // 2:
                    self.s(x, 0, z, st("water", level=0))
                    continue
                self.s(x, 0, z, st("farmland", moisture=7))
                self.s(x, 1, z, st(crop, age=self.rnd.randint(2, 7) if crop != "beetroots" else self.rnd.randint(1, 3)))
        for z in range(z0 - 1, z0 + d + 1):
            for x in (x0 - 1, x0 + w):
                self.s(x, 1, z, st("oak_log", axis="z")) if z in (z0 - 1, z0 + d) else None

    def flowers(self, spots):
        pool = ["poppy", "dandelion", "cornflower", "oxeye_daisy", "azure_bluet", "allium"]
        for x, z in spots:
            if self.free(x, 1, z):
                self.s(x, 1, z, st(self.rnd.choice(pool)))

    def tree(self, x, z, wood):
        """A small decorative tree (persistent leaves so it never decays)."""
        h = self.rnd.randint(4, 5)
        for y in range(1, h + 1):
            self.s(x, y, z, st(wood + "_log", axis="y"))
        for y in range(h - 1, h + 2):
            r = 2 if y < h + 1 else 1
            for dz in range(-r, r + 1):
                for dx in range(-r, r + 1):
                    if (dx or dz or y > h) and abs(dx) + abs(dz) <= r + 1 and 0 < x + dx < self.W - 1 and 0 < z + dz < self.W - 1:
                        if self.free(x + dx, y, z + dz):
                            self.s(x + dx, y, z + dz, st(wood + "_leaves", persistent=True, distance=1, waterlogged=False))

    def banner(self, x, z, facing="north"):
        self.s(x, 1, z, hh("village_banner_" + self.kind, facing=facing))
        self.m["banner"] = [x, 1, z]

    def connect(self):
        g = self.g
        dirs = {"north": (0, -1), "south": (0, 1), "east": (1, 0), "west": (-1, 0)}
        thin = ("fence", "glass_pane", "iron_bars")

        def joins(s, me):
            if s in (AIR, None):
                return False
            if any(t in s for t in thin):
                return True
            return not any(k in s for k in ("lantern", "door", "bed", "flower", "poppy", "dandelion", "cornflower", "daisy",
                                            "bluet", "allium", "slab", "stairs", "banner", "wheat", "carrots", "potatoes",
                                            "beetroots", "water", "rail", "torch", "wall", "carpet", "barrel", "table",
                                            "ladder", "chain", "trapdoor", "campfire", "composter"))
        for y in range(g.h):
            for z in range(g.d):
                for x in range(g.w):
                    s = g.get(x, y, z)
                    if not any(s.endswith(t) for t in ("_fence", "glass_pane", "iron_bars")):
                        continue
                    props = {d: (0 <= x + dx < g.w and 0 <= z + dz < g.d and joins(g.get(x + dx, y, z + dz), s))
                             for d, (dx, dz) in dirs.items()}
                    props["waterlogged"] = False
                    g.set(x, y, z, st(s.split(":")[1], **props))

    def save(self):
        self.connect()
        os.makedirs(VD, exist_ok=True)
        n = self.g.save_to(os.path.join(VD, self.name + ".json"))
        with open(os.path.join(VD, self.name + ".meta.json"), "w", encoding="utf-8") as f:
            json.dump({"size": [self.g.w, self.g.h, self.g.d]} | self.m, f, indent=1)
            f.write("\n")
        print(self.name, "palette", n, "beds", len(self.m["beds"]))


def common(v, hall_wall=None, hall_base=None):
    """Shared plan: palisade with front and back gates, a main street, the plaza with the well, banner and the hall."""
    W, c = v.W, v.W // 2
    v.palisade([(c, 0), (c, W - 1)])
    v.path(c - 1, 1, c + 1, W - 2)
    v.plaza(c, c)
    v.well(c, c)
    v.banner(c, c - 4)
    # the elder's hall behind the plaza, door to the plaza (north)
    hw, hd = 11, 8
    hx, hz = c - hw // 2, c + 9
    v.house(hx, hz, hw, hd, door="north", hw=4, beds=2, wall=hall_wall, base=hall_base, extras=False, ridge="z")
    v.s(c - 2, 1, hz + 2, st("lectern", facing="north", has_book=False, powered=False))
    for x in range(c - 2, c + 3):
        v.s(x, 1, hz + 4, st(v.wool + "_carpet"))
    v.s(c + 3, 1, hz + 2, st(v.wood + "_stairs", facing="west", half="bottom", shape="straight", waterlogged=False))
    v.m["hall"] = [hx, 1, hz, hw, hd]
    v.m["elder"] = [c, 1, hz - 1]                     # stands at the hall door, facing the plaza
    v.m["messenger_start"] = [c, 1, 2]
    v.lamp(c - 3, c - 5)
    v.lamp(c + 3, c - 5)
    return c


def forest_village():
    v = Village("village_forest", "forest", 41, 13, 401, "spruce", "spruce", "spruce", "green")
    c = common(v, hall_wall=st("stripped_spruce_log", axis="y"))
    # houses along the street, doors to the street
    for z0 in (3, 12, 21):
        v.house(c - 12, z0, 7, 6, door="east")
        v.house(c + 6, z0, 7, 6, door="west")
        v.path(c - 5, z0 + 1, c - 2, z0 + 1)
        v.path(c + 2, z0 + 1, c + 5, z0 + 1)
    # lumber yard in the back left: stacked logs, a sawhorse, the chopping block
    for z in range(31, 36):
        for x in range(3, 8):
            v.s(x, 1, z, st("spruce_log", axis="z"))
            if z < 34:
                v.s(x, 2, z, st("spruce_log", axis="z"))
    for x in range(10, 13):
        v.s(x, 1, 33, st("stripped_spruce_log", axis="x"))
    v.s(10, 2, 33, st("spruce_fence", north=False, south=False, east=False, west=False, waterlogged=False))
    v.s(14, 1, 32, st("spruce_log", axis="y"))
    v.m["market"].append([12, 1, 31])
    v.stall(c - 5, c - 2, "green_wool", st("spruce_log", axis="y"))
    v.stall(c + 3, c - 2, "brown_wool", st("oak_log", axis="y"))
    v.field(c + 7, 31, 8, 5, "potatoes")
    v.flowers([(c - 6, 10), (c + 5, 10), (c - 6, 20), (c + 5, 20), (c - 4, c + 1), (c + 4, c + 1)])
    v.m["residents"] += [[c, 1, 18], [8, 1, 33], [c + 10, 1, 30]]
    for x, z in ((4, 4), (36, 4), (4, 26), (36, 27)):
        v.tree(x, z, "spruce")
    v.save()


def fishing_village():
    v = Village("village_fishing", "fishing", 41, 13, 402, "birch", "birch", "oak", "light_blue")
    c = common(v, hall_wall=st("white_terracotta"))
    for z0 in (3, 12):
        v.house(c - 12, z0, 7, 6, door="east", wall=st("birch_planks"))
        v.house(c + 6, z0, 7, 6, door="west", wall=st("birch_planks"))
        v.path(c - 5, z0 + 1, c - 2, z0 + 1)
        v.path(c + 2, z0 + 1, c + 5, z0 + 1)
    v.house(c - 12, 21, 7, 6, door="east", wall=st("birch_planks"))
    # the pond with a jetty in the back right, drying racks and fish barrels beside it
    px, pz = 27, 28
    for z in range(pz, pz + 8):
        for x in range(px, px + 13):
            edge = x in (px, px + 12) or z in (pz, pz + 7)
            v.s(x, 0, z, st("sand") if edge else st("water", level=0))
    for z in range(pz + 1, pz + 6):
        v.s(px + 5, 0, z, st("oak_planks"))
        v.s(px + 5, 1, z, AIR)
    for x, z in ((px + 4, pz + 5), (px + 6, pz + 5)):
        v.s(x, 1, z, st("oak_fence", north=False, south=False, east=False, west=False, waterlogged=False))
    for x, z in ((px + 9, pz + 3), (px + 2, pz + 4), (px + 10, pz + 5)):
        v.s(x, 1, z, st("lily_pad"))
    for x in (px + 1, px + 3):
        for z in (pz - 3, pz - 2):
            v.s(x, 1, z, st("birch_fence", north=False, south=False, east=False, west=False, waterlogged=False))
        v.s(x, 2, pz - 3, st("birch_fence", north=False, south=False, east=False, west=False, waterlogged=False))
    v.s(px + 2, 2, pz - 3, st("birch_trapdoor", facing="north", half="top", open=False, powered=False, waterlogged=False))
    for x in (px + 6, px + 7, px + 8):
        v.s(x, 1, pz - 2, st("barrel", facing="up", open=False))
    v.s(px + 7, 2, pz - 2, st("barrel", facing="up", open=False))
    v.m["market"].append([px + 7, 1, pz - 3])
    v.m["residents"] += [[px + 5, 1, pz + 4], [px + 2, 1, pz - 1]]
    v.stall(c - 5, c - 2, "light_blue_wool", st("dried_kelp_block"))
    v.stall(c + 3, c - 2, "white_wool", st("hay_block", axis="y"))
    v.field(4, 31, 9, 5, "wheat")
    v.flowers([(c - 6, 11), (c + 5, 11), (c - 4, c + 1), (c + 4, c + 1), (c + 3, 26)])
    for x, z in ((4, 4), (36, 4), (c + 9, 23)):
        v.tree(x, z, "birch")
    v.save()


def mining_village():
    v = Village("village_mining", "mining", 41, 13, 403, "dark_oak", "dark_oak", "dark_oak", "gray")
    c = common(v, hall_wall=st("stone_bricks"), hall_base=st("polished_andesite"))
    for z0 in (3, 12, 21):
        v.house(c - 12, z0, 7, 6, door="east", wall=st("cobblestone"), base=st("cobblestone"))
        if z0 != 21:
            v.house(c + 6, z0, 7, 6, door="west", wall=st("cobblestone"), base=st("cobblestone"))
        v.path(c - 5, z0 + 1, c - 2, z0 + 1)
        if z0 != 21:
            v.path(c + 2, z0 + 1, c + 5, z0 + 1, "gravel")
    # the forge on the right
    fx, fz = c + 6, 21
    for z in range(fz, fz + 6):
        for x in range(fx, fx + 7):
            v.s(x, 0, z, st("stone_bricks"))
            if (x in (fx, fx + 6)) and (z in (fz, fz + 5)):
                for y in range(1, 4):
                    v.s(x, y, z, st("dark_oak_log", axis="y"))
            v.s(x, 4, z, st("dark_oak_slab", type="bottom", waterlogged=False))
    v.s(fx + 1, 1, fz + 4, st("blast_furnace", facing="north", lit=True))
    v.s(fx + 2, 1, fz + 4, st("blast_furnace", facing="north", lit=True))
    v.s(fx + 4, 1, fz + 2, st("anvil", facing="east"))
    v.s(fx + 5, 1, fz + 4, st("smithing_table"))
    v.s(fx + 3, 1, fz + 4, st("coal_block"))
    v.s(fx + 3, 2, fz + 4, st("campfire", facing="north", lit=True, signal_fire=False, waterlogged=False))
    v.m["market"].append([fx + 3, 1, fz + 1])
    v.m["residents"].append([fx + 3, 1, fz + 2])
    v.m["fire_spots"].append([fx + 3, 4, fz + 3])
    # the mine entrance in the back left: a stone mound with a timbered adit and a rail track to the plaza
    mx, mz = 3, 30
    for z in range(mz, mz + 8):
        for x in range(mx, mx + 10):
            hgt = 4 - max(abs(x - (mx + 4.5)) // 2, abs(z - (mz + 4)) // 2)
            for y in range(1, int(max(1, hgt)) + 1):
                v.s(x, y, z, st("stone") if (x + y + z) % 5 else st("andesite"))
    for z in range(mz, mz + 5):
        for x in (mx + 4, mx + 5):
            for y in (1, 2):
                v.s(x, y, z, AIR)
        v.s(mx + 4, 0, z, st("gravel"))
        v.s(mx + 5, 0, z, st("gravel"))
    for x in (mx + 3, mx + 6):
        for y in (1, 2):
            v.s(x, y, mz, st("dark_oak_log", axis="y"))
    for x in range(mx + 3, mx + 7):
        v.s(x, 3, mz, st("dark_oak_log", axis="x"))
    for z in range(mz - 4, mz + 5):
        v.s(mx + 4, 1, z, st("rail", shape="north_south", waterlogged=False))
    v.s(mx + 5, 1, mz - 3, st("raw_iron_block"))
    v.s(mx + 6, 1, mz - 3, st("coal_block"))
    v.s(mx + 5, 1, mz - 2, st("chest", facing="west", type="single", waterlogged=False))
    v.m["residents"].append([mx + 5, 1, mz - 4])
    v.stall(c - 5, c - 2, "gray_wool", st("iron_block"))
    v.stall(c + 3, c - 2, "orange_wool", st("coal_block"))
    v.field(c + 7, 31, 8, 5, "carrots")
    for x, z in ((4, 4), (36, 4)):
        v.tree(x, z, "dark_oak")
    v.save()


if __name__ == "__main__":
    forest_village()
    fishing_village()
    mining_village()
    print("villages written to", VD)
