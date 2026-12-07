"""W1 assets (Claude): block models, blockstates, item definitions, loot tables and the research table recipe for the
engineer's wave. Textures come from gen_w1_tex.py. Run: python tools/w1_assets.py && python tools/gen_recipe_book.py"""
import json
import os

from c1_models import el

NS = "hearthholm"
R = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources")
T = lambda n: f"{NS}:block/{n}"
STD = {"north": 0, "east": 90, "south": 180, "west": 270}
DISPLAY = {"gui": {"rotation": [30, 225, 0], "translation": [0, 0, 0], "scale": [0.625, 0.625, 0.625]},
           "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.25, 0.25, 0.25]},
           "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [0.5, 0.5, 0.5]},
           "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375, 0.375, 0.375]},
           "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]},
           "firstperson_lefthand": {"rotation": [0, 225, 0], "translation": [0, 0, 0], "scale": [0.4, 0.4, 0.4]}}


def w(rel, data):
    p = os.path.join(R, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")
    print("wrote", rel)


def faces_set(e, **faces):
    for d, t in faces.items():
        e["faces"][d]["texture"] = t
    return e


def block(name, tex, elements):
    w(f"assets/{NS}/models/block/{name}.json", {"parent": "block/block", "display": DISPLAY, "textures": tex, "elements": elements})
    w(f"assets/{NS}/blockstates/{name}.json", {"variants": {
        f"facing={d}": ({"model": f"{NS}:block/{name}", "y": r} if r else {"model": f"{NS}:block/{name}"}) for d, r in STD.items()}})
    w(f"assets/{NS}/items/{name}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:block/{name}"}})
    w(f"data/{NS}/loot_table/blocks/{name}.json", {"type": "minecraft:block", "pools": [{
        "condition": {"type": "minecraft:survives_explosion"}, "rolls": 1,
        "entries": [{"type": "minecraft:item", "name": f"{NS}:{name}"}]}], "random_sequence": f"{NS}:blocks/{name}"})


def research_table():
    """A drafting desk: four legs, a drawer box, the top with a tilted drawing board (a biplane blueprint on it), an inkwell
    and a small brass lamp."""
    tex = {"particle": T("research_table_wood"), "wood": T("research_table_wood"), "front": T("research_table_front"),
           "board": T("research_table_board"), "brass": "minecraft:block/gold_block", "ink": "minecraft:block/black_concrete",
           "glow": "minecraft:block/glowstone"}
    E = [el([x, 0, z], [x + 2, 12, z + 2], "#wood") for x in (0, 14) for z in (0, 14)]
    E.append(faces_set(el([1, 7, 1], [15, 12, 15], "#wood"), north="#front"))
    E.append(el([0, 12, 0], [16, 13.5, 16], "#wood"))
    board = faces_set(el([2, 13.5, 5], [14, 14.5, 15], "#wood"), up="#board")
    board["rotation"] = {"angle": -22.5, "axis": "x", "origin": [8, 13.5, 15]}
    E.append(board)
    E.append(el([2.5, 13.5, 1.5], [4.5, 15.5, 3.5], "#ink"))          # inkwell
    E.append(el([12, 13.5, 1.5], [13.5, 17, 3], "#brass"))            # lamp stem
    E.append(el([11, 17, 0.5], [14.5, 18.5, 4], "#brass"))            # lamp shade
    E.append(el([11.5, 16.5, 1], [14, 17, 3.5], "#glow"))             # its light
    return tex, E


def searchlight():
    """An iron base plate and post, a yoke, and the lamp drum tilted up toward the sky with its glowing lens at the front."""
    tex = {"particle": T("searchlight_body"), "body": T("searchlight_body"), "lens": T("searchlight_lens"), "base": T("searchlight_base")}
    E = [el([3, 0, 3], [13, 2, 13], "#base"),
         el([7, 2, 7], [9, 7, 9], "#base"),
         el([3, 6, 7], [13, 7.5, 9], "#base"),
         el([3, 6, 7], [4.5, 11, 9], "#base"), el([11.5, 6, 7], [13, 11, 9], "#base")]
    drum = faces_set(el([4.5, 6.5, 3], [11.5, 13.5, 13], "#body"), north="#lens")
    drum["faces"]["north"]["uv"] = [0, 0, 16, 16]
    drum["rotation"] = {"angle": 22.5, "axis": "x", "origin": [8, 10, 8]}
    E.append(drum)
    return tex, E


block("research_table", *research_table())
block("searchlight", *searchlight())

for item in ("crop_duster", "ballista"):
    w(f"assets/{NS}/models/item/{item}.json", {"parent": "minecraft:item/generated", "textures": {"layer0": f"{NS}:item/{item}"}})
    w(f"assets/{NS}/items/{item}.json", {"model": {"type": "minecraft:model", "model": f"{NS}:item/{item}"}})

w(f"data/{NS}/recipe/research_table.json", {"type": "minecraft:crafting_shaped", "category": "misc",
    "key": {"R": "minecraft:paper", "B": "minecraft:book", "P": "#minecraft:planks", "C": "minecraft:crafting_table",
            "L": "#minecraft:logs", "I": "minecraft:iron_ingot"},
    "pattern": ["RBR", "PCP", "LIL"], "result": {"count": 1, "id": f"{NS}:research_table"}})
