"""Generates pixel-art textures, 3D block models, and blockstate/item JSONs for the Memorial Stone."""
from pathlib import Path
import json
from PIL import Image

ROOT = Path(r"D:\local mode\minecraft\mods\hearthholm\src\main\resources\assets\hearthholm")
TEX_DIR = ROOT / "textures" / "block"
MODEL_DIR = ROOT / "models" / "block"
STATE_FILE = ROOT / "blockstates" / "memorial_stone.json"
ITEM_FILE = ROOT / "items" / "memorial_stone.json"

TEX_DIR.mkdir(parents=True, exist_ok=True)
MODEL_DIR.mkdir(parents=True, exist_ok=True)


def new_img():
    return Image.new("RGBA", (16, 16), (0, 0, 0, 0))


def fill_stone(img, dark=False):
    # Rich carved granite/slate stone grain (16x16 seamless pattern)
    pal = [(82, 84, 90, 255), (96, 98, 104, 255), (112, 114, 120, 255), (70, 72, 78, 255)]
    if dark:
        pal = [(46, 48, 56, 255), (56, 59, 68, 255), (68, 72, 82, 255), (36, 38, 45, 255)]
    px = img.load()
    for y in range(16):
        for x in range(16):
            h = (x * 73 + y * 139 + (x * y) * 17) % 11
            c = pal[0]
            if h in (2, 7):
                c = pal[1]
            elif h == 5:
                c = pal[2]
            elif h == 9 or y in (0, 15) or x in (0, 15):
                c = pal[3]
            px[x, y] = c
    return img


def rect(img, x0, y0, x1, y1, col):
    px = img.load()
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            if 0 <= x < 16 and 0 <= y < 16:
                px[x, y] = col


def draw_border(img, c_outer, c_inner):
    rect(img, 0, 0, 15, 0, c_outer)
    rect(img, 0, 15, 15, 15, c_outer)
    rect(img, 0, 0, 0, 15, c_outer)
    rect(img, 15, 0, 15, 15, c_outer)
    rect(img, 1, 1, 14, 1, c_inner)
    rect(img, 1, 14, 14, 14, c_inner)
    rect(img, 1, 1, 1, 14, c_inner)
    rect(img, 14, 1, 14, 14, c_inner)


def gen_textures():
    # Base side stone + top
    side = fill_stone(new_img(), dark=False)
    rect(side, 0, 0, 15, 0, (132, 134, 140, 255))
    rect(side, 0, 15, 15, 15, (60, 62, 68, 255))
    side.save(TEX_DIR / "memorial_stone.png")

    top = fill_stone(new_img(), dark=False)
    draw_border(top, (66, 68, 74, 255), (128, 130, 136, 255))
    top.save(TEX_DIR / "memorial_stone_top.png")

    gold_hi = (255, 224, 102, 255)
    gold_mid = (218, 170, 52, 255)
    gold_dk = (146, 104, 26, 255)
    crimson = (168, 42, 42, 255)
    silver = (210, 222, 232, 255)

    # Blank plaque
    blank = fill_stone(new_img(), dark=True)
    draw_border(blank, (108, 110, 118, 255), (62, 64, 72, 255))
    for r in (4, 7, 10):
        rect(blank, 4, r, 11, r, (78, 82, 92, 255))
    blank.save(TEX_DIR / "memorial_plaque_blank.png")

    # Hero defender plaque: gold trim, crimson banner backing, crossed silver sword + shield emblem
    hero = fill_stone(new_img(), dark=True)
    draw_border(hero, gold_dk, gold_mid)
    hero.putpixel((1, 1), gold_hi)
    hero.putpixel((14, 1), gold_hi)
    hero.putpixel((1, 14), gold_hi)
    hero.putpixel((14, 14), gold_hi)
    rect(hero, 4, 3, 11, 10, crimson)
    # Vertical sword hilt + silver blade center, golden shield rim
    rect(hero, 5, 4, 10, 9, gold_mid)
    rect(hero, 6, 5, 9, 8, (46, 54, 78, 255))
    rect(hero, 7, 3, 8, 9, silver)
    hero.putpixel((7, 2), gold_hi)
    hero.putpixel((8, 2), gold_hi)
    rect(hero, 6, 10, 9, 10, gold_hi)
    rect(hero, 4, 12, 11, 12, gold_hi)
    hero.save(TEX_DIR / "memorial_plaque_hero.png")

    # Crafter plaque: bronze/gold border + golden anvil / hammer emblem
    craft = fill_stone(new_img(), dark=True)
    draw_border(craft, (124, 92, 54, 255), gold_mid)
    rect(craft, 4, 5, 11, 6, silver)
    rect(craft, 5, 7, 10, 8, (140, 148, 158, 255))
    rect(craft, 6, 9, 9, 10, gold_mid)
    rect(craft, 4, 10, 11, 11, gold_dk)
    rect(craft, 4, 13, 11, 13, gold_mid)
    craft.save(TEX_DIR / "memorial_plaque_craft.png")

    # Peaceful civilian plaque: laurel wreath + golden blossom
    peace = fill_stone(new_img(), dark=True)
    draw_border(peace, (86, 116, 74, 255), gold_mid)
    leaf = (92, 168, 86, 255)
    leaf_hi = (128, 206, 112, 255)
    for (lx, ly) in [(4, 6), (4, 8), (5, 10), (11, 6), (11, 8), (10, 10)]:
        peace.putpixel((lx, ly), leaf)
    for (lx, ly) in [(5, 5), (5, 9), (6, 11), (10, 5), (10, 9), (9, 11)]:
        peace.putpixel((lx, ly), leaf_hi)
    rect(peace, 7, 6, 8, 7, gold_hi)
    peace.putpixel((7, 5), (235, 96, 96, 255))
    peace.putpixel((8, 8), (235, 96, 96, 255))
    rect(peace, 4, 13, 11, 13, gold_mid)
    peace.save(TEX_DIR / "memorial_plaque_peace.png")

    # Vigil candle texture
    candle = new_img()
    rect(candle, 0, 0, 15, 7, (242, 232, 204, 255))
    rect(candle, 0, 8, 15, 15, (218, 204, 172, 255))
    rect(candle, 4, 1, 11, 4, (255, 198, 72, 255))
    rect(candle, 6, 2, 9, 3, (255, 245, 175, 255))
    candle.save(TEX_DIR / "memorial_candle.png")

    # Floral tribute texture
    flowers = new_img()
    rect(flowers, 0, 8, 15, 15, (72, 138, 66, 255))
    rect(flowers, 2, 4, 6, 9, (224, 68, 76, 255))
    rect(flowers, 9, 5, 13, 10, (246, 202, 68, 255))
    rect(flowers, 6, 2, 10, 7, (238, 116, 146, 255))
    flowers.save(TEX_DIR / "memorial_flowers.png")


def cube(frm, to, faces):
    return {"from": frm, "to": to, "faces": faces}


def all_faces(tex, cull_down=False):
    f = {}
    for d in ("north", "east", "south", "west", "up", "down"):
        entry = {"texture": tex}
        if cull_down and d == "down":
            entry["cullface"] = "down"
        f[d] = entry
    return f


def make_model(kind: int):
    # kind: 0 = blank, 1 = defender (sword & shield + vigil candle), 2 = crafter (+ candle), 3 = peaceful (+ candle + flowers)
    plaque_tex = {
        0: "hearthholm:block/memorial_plaque_blank",
        1: "hearthholm:block/memorial_plaque_hero",
        2: "hearthholm:block/memorial_plaque_craft",
        3: "hearthholm:block/memorial_plaque_peace",
    }[kind]

    elements = [
        # Stepped wide stone plinth (0..4)
        cube([2, 0, 2], [14, 3, 14], {
            "north": {"texture": "#stone"},
            "east": {"texture": "#stone"},
            "south": {"texture": "#stone"},
            "west": {"texture": "#stone"},
            "up": {"texture": "#top"},
            "down": {"texture": "#top", "cullface": "down"},
        }),
        # Second tier plinth collar (3..5)
        cube([3, 3, 4], [13, 5, 12], {
            "north": {"texture": "#stone"},
            "east": {"texture": "#stone"},
            "south": {"texture": "#stone"},
            "west": {"texture": "#stone"},
            "up": {"texture": "#top"},
            "down": {"texture": "#top"},
        }),
        # Tall main stele body (5..15)
        cube([4, 5, 5], [12, 15, 11], {
            "north": {"texture": "#stone"},
            "east": {"texture": "#stone"},
            "south": {"texture": "#stone"},
            "west": {"texture": "#stone"},
            "up": {"texture": "#top"},
            "down": {"texture": "#top"},
        }),
        # Carved top cap (15..16)
        cube([3, 15, 4], [13, 16, 12], {
            "north": {"texture": "#stone"},
            "east": {"texture": "#stone"},
            "south": {"texture": "#stone"},
            "west": {"texture": "#stone"},
            "up": {"texture": "#top"},
            "down": {"texture": "#top"},
        }),
        # Front recessed plaque facing north (z=4.5..5.2)
        cube([4.5, 6, 4.4], [11.5, 14, 5.1], {
            "north": {"texture": "#plaque", "uv": [0, 0, 16, 16]},
            "east": {"texture": "#stone"},
            "west": {"texture": "#stone"},
            "up": {"texture": "#stone"},
            "down": {"texture": "#stone"},
            "south": {"texture": "#stone"},
        }),
    ]

    textures = {
        "particle": "hearthholm:block/memorial_stone",
        "stone": "hearthholm:block/memorial_stone",
        "top": "hearthholm:block/memorial_stone_top",
        "plaque": plaque_tex,
        "candle": "hearthholm:block/memorial_candle",
        "flowers": "hearthholm:block/memorial_flowers",
    }

    if kind >= 1:
        # Side buttress pillars + lit vigil candle on top of pedestal front ledge
        elements.append(cube([3.2, 5, 5.3], [4.2, 13.5, 10.7], all_faces("#top")))
        elements.append(cube([11.8, 5, 5.3], [12.8, 13.5, 10.7], all_faces("#top")))
        # Vigil candle body on top of stele cap (y=16..18.5)
        elements.append(cube([7.2, 16, 7.2], [8.8, 18.2, 8.8], {
            "north": {"texture": "#candle", "uv": [2, 8, 14, 16]},
            "east": {"texture": "#candle", "uv": [2, 8, 14, 16]},
            "south": {"texture": "#candle", "uv": [2, 8, 14, 16]},
            "west": {"texture": "#candle", "uv": [2, 8, 14, 16]},
            "up": {"texture": "#candle", "uv": [2, 8, 14, 16]},
            "down": {"texture": "#candle", "uv": [2, 8, 14, 16]},
        }))
        # Bright glowing candle flame
        elements.append(cube([7.6, 18.2, 7.6], [8.4, 19.3, 8.4], {
            d: {"texture": "#candle", "uv": [5, 1, 11, 5]} for d in ("north", "east", "south", "west", "up", "down")
        }))

    if kind == 1:
        # Hero monument extra golden finial crown flanking the candle
        elements.append(cube([5.5, 16, 6.2], [10.5, 16.6, 9.8], {
            d: {"texture": "#plaque", "uv": [1, 1, 14, 3]} for d in ("north", "east", "south", "west", "up", "down")
        }))

    if kind == 3:
        # Floral tribute cluster resting cleanly on the front plinth ledge
        elements.append(cube([4, 3, 2.2], [7, 5, 4], {
            d: {"texture": "#flowers", "uv": [0, 0, 16, 16]} for d in ("north", "east", "south", "west", "up", "down")
        }))
        elements.append(cube([9, 3, 2.2], [12, 5, 4], {
            d: {"texture": "#flowers", "uv": [0, 0, 16, 16]} for d in ("north", "east", "south", "west", "up", "down")
        }))

    model = {
        "parent": "minecraft:block/block",
        "textures": textures,
        "elements": elements,
    }
    (MODEL_DIR / f"memorial_stone_{kind}.json").write_text(json.dumps(model, indent=2) + "\n", encoding="utf-8")


def gen_state_and_item():
    rot = {"north": 0, "east": 90, "south": 180, "west": 270}
    variants = {}
    for dedicated in ("false", "true"):
        for facing, y in rot.items():
            for kind in (0, 1, 2, 3):
                effective_kind = 0 if dedicated == "false" else kind
                key = f"dedicated={dedicated},facing={facing},hero_kind={kind}"
                entry = {"model": f"hearthholm:block/memorial_stone_{effective_kind}"}
                if y != 0:
                    entry["y"] = y
                variants[key] = entry
    STATE_FILE.parent.mkdir(parents=True, exist_ok=True)
    STATE_FILE.write_text(json.dumps({"variants": variants}, indent=2) + "\n", encoding="utf-8")

    ITEM_FILE.parent.mkdir(parents=True, exist_ok=True)
    ITEM_FILE.write_text(json.dumps({"model": {"type": "minecraft:model", "model": "hearthholm:block/memorial_stone_1"}}, indent=2) + "\n", encoding="utf-8")


if __name__ == "__main__":
    gen_textures()
    for k in range(4):
        make_model(k)
    gen_state_and_item()
    print("Generated memorial_stone textures, 4 models, 32 blockstate variants, and item JSON.")
