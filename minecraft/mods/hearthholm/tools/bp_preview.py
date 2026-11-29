#!/usr/bin/env python3
"""Wave N5: tiny cabinet-projection voxel preview of a blueprint JSON (no textures, flat colours) for a quick look at silhouettes and roofs
before the real in-game screenshots. Usage: python tools/bp_preview.py out.png name [name ...] [--view front|back|left|right]
Front (row z=0) is at the bottom, depth goes up-right; front, top and right (x max) faces are visible."""
import json, os, sys
from PIL import Image, ImageDraw

D = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "data", "hearthholm", "blueprints")

COL = {
    "oak_planks": (176, 140, 84), "spruce_planks": (113, 82, 48), "birch_planks": (205, 190, 130), "dark_oak_planks": (66, 43, 21),
    "oak_log": (110, 85, 50), "spruce_log": (60, 40, 20), "birch_log": (210, 210, 200), "dark_oak_log": (45, 30, 15), "stripped_oak_log": (170, 135, 80),
    "stripped_spruce_log": (120, 90, 55), "cobblestone": (125, 125, 125), "stone_bricks": (130, 130, 130), "stone": (125, 125, 125),
    "mossy_cobblestone": (95, 120, 95), "mossy_stone_bricks": (100, 125, 100), "smooth_stone": (160, 160, 160), "andesite": (135, 135, 135),
    "terracotta": (152, 94, 68), "white_terracotta": (210, 178, 161), "glass": (180, 220, 235), "glass_pane": (180, 220, 235), "gravel": (130, 125, 120),
    "dirt": (134, 96, 67), "coarse_dirt": (119, 85, 59), "farmland": (95, 58, 30), "water": (50, 90, 210), "hay_block": (200, 170, 30), "bookshelf": (120, 85, 50),
    "sandstone": (216, 203, 155), "smooth_sandstone": (222, 210, 165), "bricks": (150, 90, 75), "red_wool": (160, 40, 35), "white_wool": (230, 230, 230),
    "red_carpet": (160, 40, 35), "white_carpet": (230, 230, 230), "furnace": (110, 110, 110), "blast_furnace": (90, 90, 95), "smoker": (115, 100, 90),
    "chest": (160, 110, 40), "barrel": (140, 100, 60), "lantern": (255, 200, 90), "wall_torch": (255, 200, 90), "torch": (255, 200, 90),
    "ladder": (150, 115, 65), "oak_door": (150, 115, 65), "oak_fence": (170, 135, 80), "spruce_fence": (110, 80, 45), "cauldron": (60, 60, 65),
    "water_cauldron": (60, 60, 65), "stonecutter": (140, 140, 145), "lectern": (150, 115, 65), "composter": (110, 80, 40), "grass_block": (95, 150, 60),
    "stone_brick_wall": (130, 130, 130), "cobblestone_wall": (125, 125, 125), "spruce_trapdoor": (110, 80, 45), "oak_trapdoor": (170, 135, 80),
    "poppy": (200, 40, 40), "dandelion": (240, 220, 40), "cornflower": (70, 90, 200), "flower_pot": (150, 80, 60), "iron_bars": (140, 140, 140),
    "polished_andesite": (140, 140, 140), "smooth_quartz": (235, 230, 225), "quartz_block": (235, 230, 225), "dark_oak_door": (70, 45, 20),
    "spruce_door": (110, 80, 45), "birch_door": (200, 185, 125), "iron_door": (200, 200, 200), "barrier": (255, 0, 255), "air": None,
}
HH = (120, 90, 120)


def base(name):
    return name.split("[")[0].split(":")[-1]


def props(s):
    if "[" not in s:
        return {}
    return dict(kv.split("=") for kv in s.split("[", 1)[1].rstrip("]").split(","))


def color(s):
    n = base(s)
    if n in COL:
        return COL[n]
    for suffix in ("_planks", "_log", "_wool", "_carpet", "_terracotta", "_stairs", "_slab", "_bed", "_stained_glass_pane", "_stained_glass"):
        if n.endswith(suffix):
            core = n[: -len(suffix)]
            for k in (core + "_planks", core + "_log", core + "_wool", core + "_terracotta"):
                if k in COL:
                    return COL[k]
            if core in ("red", "brick", "stone_brick", "cobblestone", "spruce", "oak", "birch", "dark_oak", "sandstone", "smooth_stone", "mossy_cobblestone"):
                alt = {"stone_brick": "stone_bricks", "brick": "bricks", "red": "red_wool"}.get(core, core)
                for k in (alt, alt + "_planks"):
                    if k in COL:
                        return COL[k]
            if suffix.startswith("_stained"):
                return (150, 120, 200)
    return HH if s.startswith("hearthholm:") else (255, 0, 255)


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)


def boxes(s):
    """list of (x0,y0,z0,x1,y1,z1) fractions inside the cell"""
    n = base(s)
    p = props(s)
    if n.endswith("_stairs"):
        top = p.get("half") == "top"
        f = p.get("facing", "north")
        lo, hi = (0.5, 1.0) if top else (0.0, 0.5)
        out = [(0, lo, 0, 1, hi, 1)]
        up = (0.5, 1.0) if not top else (0.0, 0.5)
        # tall part is on the side the stair faces (ascends toward facing)
        out.append({"north": (0, up[0], 0, 1, up[1], 0.5), "south": (0, up[0], 0.5, 1, up[1], 1), "west": (0, up[0], 0, 0.5, up[1], 1),
                    "east": (0.5, up[0], 0, 1, up[1], 1)}[f])
        return out
    if n.endswith("_slab"):
        t = p.get("type", "bottom")
        if t == "double":
            return [(0, 0, 0, 1, 1, 1)]
        return [(0, 0.5, 0, 1, 1, 1)] if t == "top" else [(0, 0, 0, 1, 0.5, 1)]
    if n.endswith("_fence") or n.endswith("_wall") or n == "iron_bars" or n.endswith("glass_pane") or n == "glass_pane":
        return [(0.4, 0, 0.4, 0.6, 1.0, 0.6)]
    if n.endswith("_carpet") or n in ("rug_red", "rug_blue", "hearthholm:rug_red"):
        return [(0, 0, 0, 1, 0.08, 1)]
    if n.endswith("_door") or n.endswith("_trapdoor") or n == "ladder" or n.endswith("sign") or n in ("wall_torch",):
        return [(0.1, 0, 0.1, 0.9, 1.0, 0.25)] if n != "wall_torch" else [(0.4, 0.3, 0.4, 0.6, 0.9, 0.6)]
    if n in ("lantern", "torch", "poppy", "dandelion", "cornflower", "flower_pot"):
        return [(0.3, 0, 0.3, 0.7, 0.6, 0.7)]
    if n.endswith("_bed"):
        return [(0, 0, 0, 1, 0.55, 1)]
    if n in ("water",):
        return [(0, 0, 0, 1, 0.9, 1)]
    if n in ("farmland",):
        return [(0, 0, 0, 1, 0.9, 1)]
    if s.startswith("hearthholm:"):
        if n in ("candles", "candlestick", "mug", "bottles", "plate_bread", "plate_fish", "plate_roast"):
            return [(0.3, 0, 0.3, 0.7, 0.5, 0.7)]
        if n.startswith("rug"):
            return [(0, 0, 0, 1, 0.08, 1)]
        return [(0.1, 0, 0.1, 0.9, 0.8, 0.9)]
    return [(0, 0, 0, 1, 1, 1)]


def render(layers, pal, scale=14, view="front"):
    h, d, w = len(layers), len(layers[0]), len(layers[0][0])
    cells = {}
    for y in range(h):
        for z in range(d):
            for x in range(w):
                c = layers[y][z][x]
                if c in ".~ ":
                    continue
                cells[(x, y, z)] = pal[c]
    def tf(x, z):
        return {"front": (x, z), "back": (w - 1 - x, d - 1 - z), "left": (z, w - 1 - x), "right": (d - 1 - z, x)}[view]
    W2, D2 = (w, d) if view in ("front", "back") else (d, w)
    s = scale
    img = Image.new("RGB", (int((W2 + D2 * 0.5 + 2) * s), int((h + D2 * 0.5 + 2) * s)), (150, 190, 235))
    dr = ImageDraw.Draw(img, "RGBA")
    H = img.size[1]
    ox, oy = s * 0.5, H - s * 1.0
    def P(x, y, z):
        return (ox + (x + 0.5 * z) * s, oy - (y + 0.5 * z) * s)
    order = sorted(cells, key=lambda k: (-tf(k[0], k[2])[1], k[1], tf(k[0], k[2])[0]))
    for (x, y, z) in order:
        st = cells[(x, y, z)]
        col = color(st)
        tx, tz = tf(x, z)
        alpha = 170 if "glass" in st else 255
        for (a0, b0, c0, a1, b1, c1) in boxes(st):
            if view != "front":
                # rotate the box fractions along with the cell
                pts = {"back": lambda a, c: (1 - a, 1 - c), "left": lambda a, c: (c, 1 - a), "right": lambda a, c: (1 - c, a)}[view]
                (p0x, p0z), (p1x, p1z) = pts(a0, c0), pts(a1, c1)
                a0, a1 = min(p0x, p1x), max(p0x, p1x)
                c0, c1 = min(p0z, p1z), max(p0z, p1z)
            X0, X1, Y0, Y1, Z0, Z1 = tx + a0, tx + a1, y + b0, y + b1, tz + c0, tz + c1
            dr.polygon([P(X0, Y1, Z0), P(X1, Y1, Z0), P(X1, Y1, Z1), P(X0, Y1, Z1)], fill=shade(col, 1.15) + (alpha,))   # top
            dr.polygon([P(X0, Y0, Z0), P(X1, Y0, Z0), P(X1, Y1, Z0), P(X0, Y1, Z0)], fill=shade(col, 0.95) + (alpha,))   # front
            dr.polygon([P(X1, Y0, Z0), P(X1, Y0, Z1), P(X1, Y1, Z1), P(X1, Y1, Z0)], fill=shade(col, 0.7) + (alpha,))    # right
    return img


def load(name):
    j = json.load(open(os.path.join(D, name + ".json"), encoding="utf-8"))
    return j["layers"], j["palette"]


def main():
    args = sys.argv[1:]
    view = "front"
    if "--view" in args:
        i = args.index("--view")
        view = args[i + 1]
        del args[i:i + 2]
    out, names = args[0], args[1:]
    imgs = [render(*load(n), view=view) for n in names]
    W = sum(i.size[0] for i in imgs)
    Hh = max(i.size[1] for i in imgs)
    sheet = Image.new("RGB", (W, Hh), (150, 190, 235))
    x = 0
    for i in imgs:
        sheet.paste(i, (x, Hh - i.size[1]))
        x += i.size[0]
    sheet.save(out)
    print("saved", out, sheet.size)


if __name__ == "__main__":
    main()
