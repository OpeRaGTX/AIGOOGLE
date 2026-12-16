#!/usr/bin/env python3
"""SPN1: models, blockstates, items, loot, recipes and tags of the royal capital's blocks.
Run from tools/: python3 spn_assets.py (textures: gen_spn_tex.py)."""
import json, os
R = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources")
NS = "hearthholm"
STD = {"north": 0, "east": 90, "south": 180, "west": 270}


def w(rel, data):
    p = os.path.join(R, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def item(name, model=None):
    w(f"assets/{NS}/items/{name}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:block/{model or name}"}})


def loot(name, slab=False):
    entry = {"type": "minecraft:item", "name": f"{NS}:{name}"}
    if slab:
        entry["functions"] = [{"function": "minecraft:set_count", "add": False, "count": 2.0,
                               "conditions": [{"condition": "minecraft:block_state_property", "block": f"{NS}:{name}",
                                               "properties": {"type": "double"}}]},
                              {"function": "minecraft:explosion_decay"}]
    w(f"data/{NS}/loot_table/blocks/{name}.json", {"type": "minecraft:block", "pools": [
        {"condition": {"type": "minecraft:survives_explosion"} if not slab else None, "rolls": 1, "entries": [entry]}],
        "random_sequence": f"{NS}:blocks/{name}"})
    if slab:   # drop the null condition key
        p = os.path.join(R, f"data/{NS}/loot_table/blocks/{name}.json")
        d = json.load(open(p)); d["pools"][0].pop("condition"); w(f"data/{NS}/loot_table/blocks/{name}.json", d)


def cube(name, tex=None, side=None, top=None):
    if side:
        w(f"assets/{NS}/models/block/{name}.json", {"parent": "minecraft:block/cube_column",
            "textures": {"side": f"{NS}:block/{side}", "end": f"{NS}:block/{top}"}})
    else:
        w(f"assets/{NS}/models/block/{name}.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{tex or name}"}})
    w(f"assets/{NS}/blockstates/{name}.json", {"variants": {"": {"model": f"{NS}:block/{name}"}}})
    item(name); loot(name)


def stairs(name, tex, top=None):
    t = {"bottom": f"{NS}:block/{top or tex}", "top": f"{NS}:block/{top or tex}", "side": f"{NS}:block/{tex}"}
    for suffix, parent in (("", "stairs"), ("_inner", "inner_stairs"), ("_outer", "outer_stairs")):
        w(f"assets/{NS}/models/block/{name}{suffix}.json", {"parent": f"minecraft:block/{parent}", "textures": t})
    variants = {}
    for facing in ("east", "north", "south", "west"):
        for half in ("bottom", "top"):
            for shape in ("inner_left", "inner_right", "outer_left", "outer_right", "straight"):
                model = name + ("_inner" if shape.startswith("inner") else "_outer" if shape.startswith("outer") else "")
                y = {"east": 0, "south": 90, "west": 180, "north": 270}[facing]
                if shape in ("inner_left", "outer_left"):
                    y = (y + 270) % 360
                x = 0
                if half == "top":
                    x = 180
                    if shape in ("inner_left", "outer_left", "inner_right", "outer_right"):
                        y = (y + 90) % 360
                v = {"model": f"{NS}:block/{model}"}
                if x: v["x"] = x
                if y: v["y"] = y
                if x or y: v["uvlock"] = True
                variants[f"facing={facing},half={half},shape={shape}"] = v
    w(f"assets/{NS}/blockstates/{name}.json", {"variants": variants})
    item(name); loot(name)


def slab(name, tex, full, top=None):
    t = {"bottom": f"{NS}:block/{top or tex}", "top": f"{NS}:block/{top or tex}", "side": f"{NS}:block/{tex}"}
    w(f"assets/{NS}/models/block/{name}.json", {"parent": "minecraft:block/slab", "textures": t})
    w(f"assets/{NS}/models/block/{name}_top.json", {"parent": "minecraft:block/slab_top", "textures": t})
    w(f"assets/{NS}/blockstates/{name}.json", {"variants": {
        "type=bottom": {"model": f"{NS}:block/{name}"}, "type=top": {"model": f"{NS}:block/{name}_top"},
        "type=double": {"model": f"{NS}:block/{full}"}}})
    item(name); loot(name, slab=True)


def shaped(name, pattern, key, count=1):
    w(f"data/{NS}/recipe/{name}.json", {"type": "minecraft:crafting_shaped", "category": "building", "key": key,
        "pattern": pattern, "result": {"count": count, "id": f"{NS}:{name}"}})


def shapeless(name, ingredients, count=1):
    w(f"data/{NS}/recipe/{name}.json", {"type": "minecraft:crafting_shapeless", "category": "building",
        "ingredients": ingredients, "result": {"count": count, "id": f"{NS}:{name}"}})


def tag(rel, values):
    p = os.path.join(R, f"data/minecraft/tags/{rel}.json")
    old = json.load(open(p))["values"] if os.path.exists(p) else []
    for v in values:
        if f"{NS}:{v}" not in old:
            old.append(f"{NS}:{v}")
    w(f"data/minecraft/tags/{rel}.json", {"replace": False, "values": old})


# ---- roof tiles: royal blue and slate
for kind in ("royal", "slate"):
    cube(f"{kind}_tiles")
    stairs(f"{kind}_tile_stairs", f"{kind}_tiles")
    slab(f"{kind}_tile_slab", f"{kind}_tiles", f"{kind}_tiles")
    shaped(f"{kind}_tile_stairs", ["T  ", "TT ", "TTT"], {"T": f"{NS}:{kind}_tiles"}, 4)
    shaped(f"{kind}_tile_slab", ["TTT"], {"T": f"{NS}:{kind}_tiles"}, 6)
shaped("royal_tiles", ["TT", "TT"], {"T": "minecraft:blue_terracotta"}, 4)
shaped("slate_tiles", ["TF", "FT"], {"T": "minecraft:polished_deepslate", "F": "minecraft:flint"}, 4)

# ---- half-timbering: plaster infill, a cross and two braces (beams are vanilla dark logs/planks)
cube("plaster")
cube("timber_cross")
cube("timber_brace_left")
cube("timber_brace_right")
shaped("plaster", ["SB", "BS"], {"S": "#minecraft:sand", "B": "minecraft:bone_meal"}, 4)
shaped("timber_cross", ["PSP", "SPS", "PSP"], {"P": f"{NS}:plaster", "S": "minecraft:stick"}, 5)
shaped("timber_brace_left", ["PPS", "PSP", "SPP"], {"P": f"{NS}:plaster", "S": "minecraft:stick"}, 6)
shapeless("timber_brace_right", [f"{NS}:timber_brace_left"])
w(f"data/{NS}/recipe/timber_brace_left_from_right.json", {"type": "minecraft:crafting_shapeless", "category": "building",
    "ingredients": [f"{NS}:timber_brace_right"], "result": {"count": 1, "id": f"{NS}:timber_brace_left"}})

# ---- striped awnings (stairs + slab; the stripes run down the slope)
for colour, dye in (("blue", "minecraft:blue_wool"), ("gold", "minecraft:yellow_wool")):
    tex = f"{colour}_awning"
    w(f"assets/{NS}/models/block/{tex}_full.json", {"parent": "minecraft:block/cube_all", "textures": {"all": f"{NS}:block/{tex}"}})
    stairs(f"{colour}_awning_stairs", tex)
    slab(f"{colour}_awning_slab", tex, f"{tex}_full")
    shaped(f"{colour}_awning_stairs", ["W  ", "CW ", "WCW"], {"W": "minecraft:white_wool", "C": dye}, 4)
    shaped(f"{colour}_awning_slab", ["WCW"], {"W": "minecraft:white_wool", "C": dye}, 6)

# ---- royal tapestry: hangs one block down from where it is placed, against the wall behind it
w(f"assets/{NS}/models/block/royal_tapestry.json", {
    "textures": {"cloth": f"{NS}:block/royal_tapestry", "rod": f"{NS}:block/royal_tapestry_rod", "particle": f"{NS}:block/royal_tapestry"},
    "elements": [
        {"from": [1, -16, 15.2], "to": [15, 15, 15.6], "faces": {
            "north": {"uv": [0, 0.5, 16, 16], "texture": "#cloth"}, "south": {"uv": [16, 0.5, 0, 16], "texture": "#cloth"},
            "east": {"uv": [0, 0, 1, 16], "texture": "#cloth"}, "west": {"uv": [0, 0, 1, 16], "texture": "#cloth"}}},
        {"from": [0, 14.5, 14.5], "to": [16, 16, 16], "faces": {d: {"uv": [0, 0, 16, 2], "texture": "#rod"} for d in
                                                                 ("north", "south", "east", "west", "up", "down")}},
    ],
    "display": {"gui": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [0.45, 0.45, 0.45]},
                "fixed": {"rotation": [0, 180, 0], "translation": [0, 4, 0], "scale": [0.5, 0.5, 0.5]},
                "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]}}})
w(f"assets/{NS}/blockstates/royal_tapestry.json", {"variants": {
    f"facing={d}": ({"model": f"{NS}:block/royal_tapestry", "y": r} if r else {"model": f"{NS}:block/royal_tapestry"}) for d, r in STD.items()}})
item("royal_tapestry"); loot("royal_tapestry")
shaped("royal_tapestry", ["SSS", "BGB", "BBB"], {"S": "minecraft:stick", "B": "minecraft:blue_wool", "G": "minecraft:gold_ingot"})

# ---- race gate: a tall post with a chequered flag
w(f"assets/{NS}/models/block/race_gate.json", {
    "textures": {"post": "minecraft:block/stripped_dark_oak_log", "flag": f"{NS}:block/race_flag", "cap": "minecraft:block/gold_block",
                 "particle": "minecraft:block/stripped_dark_oak_log"},
    "elements": [
        {"from": [7, 0, 7], "to": [9, 30, 9], "faces": {d: {"uv": [7, 0, 9, 16], "texture": "#post"} for d in ("north", "south", "east", "west")}
         | {"up": {"uv": [7, 7, 9, 9], "texture": "#post"}, "down": {"uv": [7, 7, 9, 9], "texture": "#post"}}},
        {"from": [6.5, 30, 6.5], "to": [9.5, 31.5, 9.5], "faces": {d: {"uv": [0, 0, 3, 3], "texture": "#cap"} for d in
                                                                  ("north", "south", "east", "west", "up", "down")}},
        {"from": [6, 0, 6], "to": [10, 1, 10], "faces": {d: {"uv": [0, 0, 4, 1], "texture": "#post"} for d in
                                                       ("north", "south", "east", "west", "up", "down")}},
        {"from": [9, 18, 7.75], "to": [21, 29, 8.25], "faces": {
            "north": {"uv": [0, 0, 16, 16], "texture": "#flag"}, "south": {"uv": [16, 0, 0, 16], "texture": "#flag"},
            "up": {"uv": [0, 0, 16, 1], "texture": "#flag"}, "down": {"uv": [0, 15, 16, 16], "texture": "#flag"},
            "east": {"uv": [15, 0, 16, 16], "texture": "#flag"}}},
    ],
    "display": {"gui": {"rotation": [30, 225, 0], "translation": [-1, -3, 0], "scale": [0.45, 0.45, 0.45]},
                "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
                "fixed": {"rotation": [0, 0, 0], "translation": [0, -3, 0], "scale": [0.45, 0.45, 0.45]},
                "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 0, 0], "scale": [0.3, 0.3, 0.3]},
                "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -2, 0], "scale": [0.3, 0.3, 0.3]}}})
w(f"assets/{NS}/blockstates/race_gate.json", {"variants": {
    f"facing={d}": ({"model": f"{NS}:block/race_gate", "y": r} if r else {"model": f"{NS}:block/race_gate"}) for d, r in STD.items()}})
item("race_gate"); loot("race_gate")
shaped("race_gate", ["WK", "KW", "S "], {"W": "minecraft:white_wool", "K": "minecraft:black_wool", "S": "minecraft:stick"})

# ---- Amber leaded windows and rose boxes. Front = north; a solid wall sits just beyond z=16.
# Vanilla cube faces cull against adjacent walls. The two panes look out into the street and into the room.
pane = f"{NS}:block/leaded_window"
wood = f"{NS}:block/table_wood_dark"
w(f"assets/{NS}/models/block/leaded_window.json", {"parent": "minecraft:block/cube",
  "textures": {"particle": wood, "north": pane, "south": pane, "east": wood, "west": wood, "up": wood, "down": wood}})


def box_part(lo, hi, texture, uv=None, omit=(), top=None):
    faces = {}
    for side in ("north", "south", "east", "west", "up", "down"):
        if side in omit:
            continue
        face = {"texture": texture}
        if uv is not None:
            face["uv"] = uv
        if top and side == "up":
            face = {"texture": top}
        if side == "south" and hi[2] == 16:
            face["cullface"] = "south"
        faces[side] = face
    return {"from": lo, "to": hi, "faces": faces}


# One low-poly planter, a lip, a leafy centre and three flower heads in a stepped silhouette.
# The flower atlas has four 8x8 tiles. No cutout layers, block entities, animated meshes or ticking.
w(f"assets/{NS}/models/block/royal_flower_box.json", {
    "parent": "minecraft:block/block",
    "textures": {"particle": "#box", "box": f"{NS}:block/royal_flower_box", "wood": f"{NS}:block/flower_box_wood",
                 "leaves": f"{NS}:block/royal_foliage", "roses": f"{NS}:block/royal_blooms"},
    "elements": [
        box_part([0.5, 0, 8], [15.5, 5, 16], "#box", omit=("up",)),
        box_part([0, 5, 7], [16, 7, 16], "#box", top="#wood"),
        box_part([0.5, 7, 7.5], [15.5, 10, 15.5], "#leaves", omit=("down",)),
        box_part([1, 10, 9], [6, 15, 14], "#roses", [0, 0, 8, 8], omit=("down",)),
        box_part([6, 10, 8], [10, 13.5, 12], "#roses", [8, 0, 16, 8], omit=("down",)),
        box_part([10.5, 10, 9], [15, 14, 13.5], "#roses", [0, 8, 8, 16], omit=("down",)),
        box_part([6.5, 10, 12.5], [10, 14.5, 15.5], "#roses", [8, 8, 16, 16], omit=("down",)),
    ],
    "display": {"gui": {"rotation": [24, 210, 0], "translation": [1, -0.5, 0], "scale": [0.8, 0.8, 0.8]}}
})
for name in ("leaded_window", "royal_flower_box"):
    w(f"assets/{NS}/blockstates/{name}.json", {"variants": {
        f"facing={d}": {"model": f"{NS}:block/{name}", "y": r} for d, r in STD.items()}})
    item(name)
    loot(name)
shaped("leaded_window", ["PGP", "GTG", "PGP"],
       {"P": "#minecraft:planks", "G": "minecraft:glass_pane", "T": "minecraft:torch"}, 4)
shapeless("royal_flower_box", [f"{NS}:flower_box", "#minecraft:small_flowers", "#minecraft:small_flowers", "minecraft:gold_nugget"])

# ---- tags
PICK = ["royal_tiles", "royal_tile_stairs", "royal_tile_slab", "slate_tiles", "slate_tile_stairs", "slate_tile_slab", "plaster"]
tag("block/mineable/pickaxe", PICK)
tag("block/mineable/axe", ["timber_cross", "timber_brace_left", "timber_brace_right", "race_gate",
                           "leaded_window", "royal_flower_box"])
STAIRS = ["royal_tile_stairs", "slate_tile_stairs", "blue_awning_stairs", "gold_awning_stairs"]
SLABS = ["royal_tile_slab", "slate_tile_slab", "blue_awning_slab", "gold_awning_slab"]
for kind in ("block", "item"):
    tag(f"{kind}/stairs", STAIRS)
    tag(f"{kind}/slabs", SLABS)
print("spn assets written")
