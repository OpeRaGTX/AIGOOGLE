"""SEA1: gilded town hall desk (season winner) and the three season cups (gold, silver, bronze). 32px."""
from pathlib import Path
from PIL import Image, ImageDraw

root = Path(__file__).resolve().parent
assets = root.parent / "src/main/resources/assets/hearthholm/textures/block"
GOLD = ["#5a2e12", "#a3601c", "#d99a2b", "#f6c85a", "#fff1a8"]
METALS = {
    "gold":   ["#4a240e", "#8f4f16", "#d08a22", "#f4c24c", "#ffe98f", "#fffbe0"],
    "silver": ["#2a2d38", "#5a6072", "#8e95a8", "#c4cad8", "#e8ecf4", "#ffffff"],
    "bronze": ["#2e140a", "#6a3417", "#a8582a", "#d4844a", "#f2b07a", "#ffe0c0"],
}

def save(im, name):
    for out in [assets, root / "tex32/block"]:
        out.mkdir(parents=True, exist_ok=True)
        im.save(out / (name + ".png"))

def frame(d, box, ramp):
    """A 2px gilded moulding: dark outline, mid body, highlight on top-left, shade on bottom-right."""
    x, y, r, b = box
    d.rectangle(box, outline=ramp[0])
    d.rectangle((x+1, y+1, r-1, b-1), outline=ramp[2])
    d.line([(x+1, b-1), (x+1, y+1), (r-1, y+1)], ramp[4])
    d.line([(x+2, b-1), (r-1, b-1), (r-1, y+2)], ramp[1])

def corner(d, x, y, ramp):
    d.rectangle((x, y, x+3, y+3), ramp[2], ramp[0])
    d.point((x+1, y+1), ramp[4]); d.point((x+2, y+2), ramp[1])

# --- gilded desk: the plain desk with a gold moulding, gold corner caps and gold handles
for face in ["front", "side", "top"]:
    im = Image.open(assets / f"town_hall_desk_{face}.png").convert("RGBA")
    d = ImageDraw.Draw(im)
    if face == "top":
        frame(d, (0, 0, 31, 31), GOLD)
        for x, y in [(0, 0), (28, 0), (0, 28), (28, 28)]: corner(d, x, y, GOLD)
    else:
        frame(d, (0, 0, 31, 31), GOLD)
        for x, y in [(0, 0), (28, 0), (0, 28), (28, 28)]: corner(d, x, y, GOLD)
        if face == "side":   # a small crest in the middle of the side panel
            d.polygon([(13, 12), (18, 12), (18, 17), (15, 20), (13, 17)], GOLD[2], GOLD[0])
            d.line([(14, 13), (14, 16)], GOLD[4])
        else:                # brighter handles on the drawers
            px = im.load()
            for yy in range(32):
                for xx in range(32):
                    r, g, b, a = px[xx, yy]
                    if a and r > 200 and g > 150 and b < 110:   # the old brass knobs
                        px[xx, yy] = (255, 226, 120, 255) if r + g > 420 else (230, 170, 50, 255)
    save(im, f"town_hall_desk_gilded_{face}")

# --- cups: one 32px sheet per metal. UV map: (0..16,0..16) bowl side, (16..32,0..16) bowl top (with inside),
#     (0..16,16..32) stem + base side, (16..32,16..32) base top / handle.
for name, m in METALS.items():
    im = Image.new("RGBA", (32, 32))
    d = ImageDraw.Draw(im)
    # bowl side: vertical shading, a bright stripe, a rim on top and an engraved band
    for x in range(16):
        c = m[1] if x < 2 else m[2] if x < 5 else m[3] if x < 9 else m[4] if x < 11 else m[3] if x < 14 else m[1]
        d.line((x, 0, x, 15), c)
    d.line((0, 0, 15, 0), m[5]); d.line((0, 1, 15, 1), m[3])
    d.line((0, 9, 15, 9), m[1]); d.line((0, 10, 15, 10), m[4])
    for x in (3, 7, 11): d.point((x, 5), m[5])
    # bowl top: rim ring and a dark inside
    d.rectangle((16, 0, 31, 15), m[3]); d.rectangle((17, 1, 30, 14), m[4])
    d.rectangle((18, 2, 29, 13), m[1]); d.rectangle((19, 3, 28, 12), m[0])
    d.line((19, 3, 28, 3), m[1])
    # stem and base side
    for x in range(16):
        c = m[1] if x < 3 else m[2] if x < 6 else m[3] if x < 9 else m[4] if x < 11 else m[2] if x < 14 else m[1]
        d.line((x, 16, x, 31), c)
    d.line((0, 16, 15, 16), m[4]); d.line((0, 24, 15, 24), m[5]); d.line((0, 31, 15, 31), m[0])
    # base top / handle
    d.rectangle((16, 16, 31, 31), m[2], m[0]); d.rectangle((18, 18, 29, 29), m[3], m[1])
    d.line((18, 18, 29, 18), m[5])
    save(im, f"season_cup_{name}")
print("ok")

# --- models, blockstates, item definitions, loot tables
import json
res = root.parent / "src/main/resources"
def dump(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n")

desk = json.loads((res / "assets/hearthholm/models/block/town_hall_desk.json").read_text())
desk["textures"] = {"particle": "hearthholm:block/town_hall_desk_gilded_side", "top": "hearthholm:block/town_hall_desk_gilded_top",
                    "side": "hearthholm:block/town_hall_desk_gilded_side", "front": "hearthholm:block/town_hall_desk_gilded_front"}
dump(res / "assets/hearthholm/models/block/town_hall_desk_gilded.json", desk)
ROT = {"north": 180, "east": 270, "south": 0, "west": 90}
def facing_variants(model, extra=""):
    out = {}
    for f, y in ROT.items():
        v = {"model": model}
        if y: v["y"] = y
        out[f"facing={f}{extra}"] = v
    return out
variants = {}
for g in ("false", "true"):
    variants.update(facing_variants("hearthholm:block/town_hall_desk" + ("_gilded" if g == "true" else ""), f",gilded={g}"))
dump(res / "assets/hearthholm/blockstates/town_hall_desk.json", {"variants": variants})

def faces(side, top, bottom=None):
    f = {d: {"uv": side, "texture": "#t"} for d in ("north", "south", "east", "west")}
    f["up"] = {"uv": top, "texture": "#t"}
    f["down"] = {"uv": bottom or top, "texture": "#t"}
    return f
cup_elements = [
    {"from": [4, 0, 4], "to": [12, 1.5, 12], "faces": faces([0, 14, 8, 15.5], [8, 8, 16, 16])},       # foot
    {"from": [6, 1.5, 6], "to": [10, 3, 10], "faces": faces([0, 12, 8, 13.5], [8, 8, 16, 16])},       # collar
    {"from": [7, 3, 7], "to": [9, 6, 9], "faces": faces([3, 8.5, 5, 11.5], [8, 8, 16, 16])},          # stem
    {"from": [5, 6, 5], "to": [11, 7, 11], "faces": faces([0, 4, 8, 5], [8, 8, 16, 16])},             # bowl bottom
    {"from": [4.5, 7, 4.5], "to": [11.5, 12, 11.5], "faces": faces([0, 0, 8, 5], [8, 0, 16, 8], [8, 8, 16, 16])},   # bowl
    {"from": [2.5, 8, 7.5], "to": [4.5, 9, 8.5], "faces": faces([0, 1, 2, 2], [8, 8, 10, 10])},        # left handle: low bar
    {"from": [2.5, 9, 7.5], "to": [3.5, 11, 8.5], "faces": faces([0, 1, 1, 3], [8, 8, 10, 10])},       # left handle: upright
    {"from": [2.5, 11, 7.5], "to": [4.5, 12, 8.5], "faces": faces([0, 1, 2, 2], [8, 8, 10, 10])},      # left handle: top bar
    {"from": [11.5, 8, 7.5], "to": [13.5, 9, 8.5], "faces": faces([0, 1, 2, 2], [8, 8, 10, 10])},
    {"from": [12.5, 9, 7.5], "to": [13.5, 11, 8.5], "faces": faces([0, 1, 1, 3], [8, 8, 10, 10])},
    {"from": [11.5, 11, 7.5], "to": [13.5, 12, 8.5], "faces": faces([0, 1, 2, 2], [8, 8, 10, 10])},
]
for metal in ("gold", "silver", "bronze"):
    name = f"season_cup_{metal}"
    dump(res / f"assets/hearthholm/models/block/{name}.json", {
        "parent": "block/block",
        "display": {"gui": {"rotation": [30, 225, 0], "translation": [0, 1.5, 0], "scale": [1.0, 1.0, 1.0]},
                    "ground": {"translation": [0, 3, 0], "scale": [0.5, 0.5, 0.5]},
                    "fixed": {"scale": [0.9, 0.9, 0.9]},
                    "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.5, 0.5, 0.5]},
                    "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.5, 0.5, 0.5]}},
        "textures": {"particle": f"hearthholm:block/{name}", "t": f"hearthholm:block/{name}"},
        "elements": cup_elements})
    dump(res / f"assets/hearthholm/blockstates/{name}.json", {"variants": facing_variants(f"hearthholm:block/{name}")})
    dump(res / f"assets/hearthholm/items/{name}.json", {"model": {"type": "minecraft:model", "model": f"hearthholm:block/{name}"}})
    dump(res / f"data/hearthholm/loot_table/blocks/{name}.json", {
        "type": "minecraft:block",
        "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"hearthholm:{name}",
                   "functions": [{"function": "minecraft:copy_components", "source": "block_entity", "include": ["minecraft:lore"]}]}]}],
        "random_sequence": f"hearthholm:blocks/{name}"})
print("assets ok")
