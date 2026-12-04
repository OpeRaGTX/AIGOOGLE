"""Wave R6 art: the miner's stone golem (64x64 entity skin + glow layer), the guard's iron trap (block + item), the golem
heart, the golem spawn egg and the "ensnared" effect icon. Original pixel art. Run: python tools/gen_r6_tex.py"""
import os
import random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")

# ---- palettes --------------------------------------------------------------------------------------------------------
STONE = [(46, 44, 48), (66, 64, 68), (90, 87, 90), (114, 110, 110), (138, 133, 128), (162, 156, 146), (186, 179, 166)]
MOSS = [(44, 70, 30), (66, 98, 40), (92, 128, 52), (124, 156, 70)]
WOOD = [(52, 34, 20), (78, 52, 30), (104, 70, 40), (132, 92, 54)]
IRON = [(40, 40, 46), (70, 72, 80), (108, 110, 118), (150, 152, 160), (196, 198, 204)]
AMBER = [(150, 70, 14), (214, 120, 26), (255, 178, 52), (255, 222, 130), (255, 248, 210)]


def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (a,))


def stone_face(im, x0, y0, w, h, base, rnd, seams=4, offset=0, moss_top=0, crack=0):
    """A face of fitted stones: value noise around `base`, darker seams every `seams` rows with staggered joints,
    lit top-left edge of each stone, optional moss creeping down from the top edge and hairline cracks."""
    if not seams:
        seams = 999
    for y in range(h):
        row = (y + offset) // seams
        seam_row = (y + offset) % seams == seams - 1
        joint = (row * 3 + rnd.randint(0, 1)) % max(3, w // 2 + 1)
        for x in range(w):
            v = base + rnd.choice((-1, 0, 0, 0, 1))
            if seam_row:
                v = base - 2
            elif seams < 999 and w >= 5 and (x - joint) % max(3, w // 2 + 1) == 0:
                v = base - 2
            elif (y + offset) % seams == 0:
                v = base + 1
            put(im, x0 + x, y0 + y, STONE[max(0, min(6, v))])
    for _ in range(crack):
        cx, cy = x0 + rnd.randrange(w), y0 + rnd.randrange(h)
        for _ in range(rnd.randint(2, 4)):
            put(im, cx, cy, STONE[0])
            cx += rnd.choice((-1, 0, 1))
            cy += 1
            if not (y0 <= cy < y0 + h and x0 <= cx < x0 + w):
                break
    if moss_top:
        for x in range(w):
            depth = moss_top + rnd.choice((-1, 0, 0, 1)) if moss_top > 1 else rnd.choice((0, 1, 1))
            for y in range(max(0, depth)):
                put(im, x0 + x, y0 + y, MOSS[min(3, max(0, 2 - y + rnd.choice((0, 1))))])


def moss_face(im, x0, y0, w, h, rnd, stone_base=4, cover=0.75):
    for y in range(h):
        for x in range(w):
            if rnd.random() < cover:
                put(im, x0 + x, y0 + y, MOSS[rnd.choice((1, 2, 2, 3))])
            else:
                put(im, x0 + x, y0 + y, STONE[stone_base + rnd.choice((-1, 0))])


def box_faces(u, v, w, h, d):
    """Vanilla cube UV: name -> (x, y, width, height). 'front' is the -z (north) face the model looks out of."""
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def golem():
    rnd = random.Random(626)
    im = Image.new("RGBA", (64, 64))
    glow = Image.new("RGBA", (64, 64))

    # torso 10x9x7 @ (0,0): mossy back and shoulders, carved chest plate around the core
    f = box_faces(0, 0, 10, 9, 7)
    moss_face(im, *f["top"], rnd, cover=0.8)
    stone_face(im, *f["bottom"], 2, rnd, seams=7)
    for side in ("right", "left"):
        stone_face(im, *f[side], 3, rnd, seams=3, moss_top=2, crack=1)
    stone_face(im, *f["back"], 3, rnd, seams=3, moss_top=2, crack=2)
    x, y, w, h = f["front"]
    stone_face(im, x, y, w, h, 4, rnd, seams=3, moss_top=1, crack=1)
    for i in range(w):   # chest plate: a chiselled frame two pixels in from the sides
        put(im, x + i, y + h - 1, STONE[2])
    for j in range(1, h - 1):
        put(im, x + 1, y + j, STONE[2])
        put(im, x + w - 2, y + j, STONE[5])
    # rune lines from the core across the chest (glow layer + dark grooves on the skin)
    for (gx, gy) in [(2, 3), (3, 3), (6, 3), (7, 3), (2, 4), (7, 4), (2, 5), (7, 5), (3, 6), (6, 6), (4, 7), (5, 7)]:
        put(im, x + gx, y + gy, STONE[1])
        put(glow, x + gx, y + gy, AMBER[1], 170)

    # shoulder caps 4x1x4 @ (0,42): thick moss
    f = box_faces(0, 42, 4, 1, 4)
    for k, r in f.items():
        moss_face(im, *r, rnd, cover=0.95 if k == "top" else 0.7)

    # the rune core 3x3x1 @ (52,16): a cut amber stone
    f = box_faces(52, 16, 3, 3, 1)
    for k, (fx, fy, fw, fh) in f.items():
        for j in range(fh):
            for i in range(fw):
                put(im, fx + i, fy + j, AMBER[0] if k != "front" else AMBER[1])
                put(glow, fx + i, fy + j, AMBER[1], 255)
    fx, fy, _, _ = f["front"]
    for (i, j, c) in [(1, 1, 4), (0, 1, 2), (2, 1, 2), (1, 0, 3), (1, 2, 3), (0, 0, 1), (2, 2, 1), (2, 0, 2), (0, 2, 2)]:
        put(im, fx + i, fy + j, AMBER[c])
        put(glow, fx + i, fy + j, AMBER[c], 255)

    # head 7x5x6 @ (34,0): a blunt block, moss cap, deep-set eyes under the brow, a cracked jaw line
    f = box_faces(34, 0, 7, 5, 6)
    moss_face(im, *f["top"], rnd, cover=0.65)
    stone_face(im, *f["bottom"], 2, rnd, seams=6)
    for side in ("right", "left", "back"):
        stone_face(im, *f[side], 3, rnd, seams=5, moss_top=1, crack=1)
    x, y, w, h = f["front"]
    stone_face(im, x, y, w, h, 4, rnd, seams=9)
    for i in range(w):
        put(im, x + i, y, STONE[5])
        put(im, x + i, y + 3, STONE[2] if i not in (0, w - 1) else STONE[3])
    put(im, x + 3, y + 2, STONE[5])          # nose ridge
    put(im, x + 3, y + 1, STONE[5])
    for ex in (1, 2, 4, 5):                  # eye sockets row 2, lit in the glow layer
        put(im, x + ex, y + 2, STONE[0])
        put(glow, x + ex, y + 2, AMBER[3] if ex in (2, 4) else AMBER[2], 255)
    for i in (1, 2, 4, 5):
        put(im, x + i, y + 4, STONE[3])

    # brow 7x1x1 @ (44,32): a heavy overhanging ridge
    f = box_faces(44, 32, 7, 1, 1)
    for k, r in f.items():
        if k == "top":
            moss_face(im, *r, rnd, cover=0.5)
        else:
            stone_face(im, *r, 5 if k == "front" else 3, rnd, seams=0)

    # arms 4x11x4 @ (0,16): stacked stone drums with a band of moss at the shoulder
    f = box_faces(0, 16, 4, 11, 4)
    moss_face(im, *f["top"], rnd, cover=0.9)
    stone_face(im, *f["bottom"], 2, rnd, seams=0)
    for k in ("right", "front", "left", "back"):
        base = {"front": 4, "back": 3}.get(k, 3)
        stone_face(im, *f[k], base, rnd, seams=4, offset=1, moss_top=2 if k != "front" else 1, crack=1)

    # fists 5x3x5 @ (16,16): heavy knuckles, the striking faces worn bright
    f = box_faces(16, 16, 5, 3, 5)
    stone_face(im, *f["top"], 3, rnd, seams=0)
    fx, fy, fw, fh = f["bottom"]
    stone_face(im, fx, fy, fw, fh, 5, rnd, seams=0)
    for k in ("right", "front", "left", "back"):
        fx, fy, fw, fh = f[k]
        stone_face(im, fx, fy, fw, fh, 4, rnd, seams=0)
        for i in range(fw):
            put(im, fx + i, fy, STONE[2])
        if k == "front":
            for i in range(0, fw, 2):
                put(im, fx + i, fy + 1, STONE[6])
                put(im, fx + i, fy + 2, STONE[5])

    # legs 4x5x4 @ (36,16): short pillars with mossy feet
    f = box_faces(36, 16, 4, 5, 4)
    stone_face(im, *f["top"], 3, rnd, seams=0)
    stone_face(im, *f["bottom"], 2, rnd, seams=0)
    for k in ("right", "front", "left", "back"):
        fx, fy, fw, fh = f[k]
        stone_face(im, fx, fy, fw, fh, 4 if k == "front" else 3, rnd, seams=3, offset=1)
        for i in range(fw):
            if rnd.random() < 0.6:
                put(im, fx + i, fy + fh - 1, MOSS[rnd.choice((0, 1))])

    # back basket 8x6x4 @ (0,32): dark planks bound with two iron straps
    f = box_faces(0, 32, 8, 6, 4)
    for k, (fx, fy, fw, fh) in f.items():
        for j in range(fh):
            for i in range(fw):
                c = WOOD[2 + rnd.choice((0, 0, 1, -1))]
                if k in ("front", "back", "right", "left") and j % 3 == 2:
                    c = WOOD[0]
                if k == "top":
                    c = WOOD[0] if 0 < i < fw - 1 and 0 < j < fh - 1 else WOOD[3]   # open mouth of the basket
                put(im, fx + i, fy + j, c)
        if k in ("front", "back", "right", "left"):
            for j in range(fh):
                put(im, fx, fy + j, IRON[2])
                put(im, fx + fw - 1, fy + j, IRON[1])
            for i in range(fw):
                put(im, fx + i, fy + 1, IRON[2] if i % 3 else IRON[3])
                put(im, fx + i, fy + fh - 2, IRON[1] if i % 3 else IRON[3])

    # ore piles in the basket (24,32) and (24,36): cobble with coal, iron, copper, gold and a lapis fleck
    specks = [(30, 30, 34), (216, 164, 128), (226, 132, 84), (250, 214, 74), (52, 90, 190), (226, 226, 226)]
    for (u, v, w, h, d) in [(24, 32, 7, 1, 3), (24, 36, 5, 1, 2)]:
        for k, (fx, fy, fw, fh) in box_faces(u, v, w, h, d).items():
            for j in range(fh):
                for i in range(fw):
                    c = STONE[rnd.choice((2, 3, 3, 4, 5))]
                    if rnd.random() < 0.22:
                        c = rnd.choice(specks)
                    put(im, fx + i, fy + j, c)
    return im, glow


# ---- iron trap --------------------------------------------------------------------------------------------------------
def trap_open():
    """Top view of a set trap: a ring of open jaws with teeth pointing in, the round pan in the middle, two leaf
    springs to the sides, a chain off one end. Transparent between the parts (cutout)."""
    im = Image.new("RGBA", (16, 16))
    c = 7.5
    for y in range(16):
        for x in range(16):
            dx, dy = (x - c) / 1.0, (y - c) / 1.25
            r = (dx * dx + dy * dy) ** 0.5
            if 5.6 <= r < 7.0:
                put(im, x, y, IRON[3] if (x + y) % 3 else IRON[4] if dx < 0 else IRON[2])
            elif 4.6 <= r < 5.6 and (x + y) % 2 == 0 and abs(dy) > 1:
                put(im, x, y, IRON[4])            # teeth
            elif r < 2.6:
                put(im, x, y, IRON[2] if r < 1.6 else IRON[1])
            elif r < 3.4 and abs(dx) > abs(dy):
                put(im, x, y, IRON[1])
    for x in range(0, 16):                        # the hinge bar across the middle
        if im.getpixel((x, 7))[3] == 0 or x in (0, 15):
            put(im, x, 7, IRON[1])
            put(im, x, 8, IRON[0])
    for x in (0, 1, 14, 15):                      # spring ends
        for y in (6, 9):
            put(im, x, y, IRON[2])
    put(im, 8, 8, IRON[4])
    return im


def trap_jaws():
    """Side view of the shut jaws: an arch of two interlocked toothed bows (used on the standing plate)."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            dx, dy = (x - 7.5) / 6.0, (15.5 - y) / 7.0
            r = (dx * dx + dy * dy) ** 0.5
            if 0.82 <= r <= 1.0:
                put(im, x, y, IRON[3] if y < 12 else IRON[2])
            elif 0.66 <= r < 0.82 and y < 14 and (x % 2 == 0):
                put(im, x, y, IRON[4] if x < 8 else IRON[3])
    for x in range(16):
        put(im, x, 15, IRON[1])
    return im


def trap_metal():
    rnd = random.Random(7)
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            v = 2 + rnd.choice((-1, 0, 0, 1))
            if rnd.random() < 0.06:
                put(im, x, y, (112, 70, 44))          # a fleck of rust
            else:
                put(im, x, y, IRON[v])
    return im


def grid(rows, pal):
    im = Image.new("RGBA", (16, 16))
    assert len(rows) == 16
    for y, r in enumerate(rows):
        assert len(r) == 16, (y, r)
        for x, ch in enumerate(r):
            if ch != ".":
                put(im, x, y, pal[ch])
    return im


def trap_item():
    return grid([
        "................",
        "................",
        "....oooooooo....",
        "...oHMHMHMHMo...",
        "..oHo.t.t.t.oMo.",
        "..oM.t.t.t.t.Ho.",
        "..oH...........o",
        "..oMo..oooo..oMo",
        "ooooooooPPoooooo",
        "oSSSSSSoPPoSSSSo",
        "ooooooooooooooo.",
        "....oDDDDDDo....",
        ".....oooooo.....",
        "................",
        "................",
        "................"],
        {"o": (28, 28, 34), "H": IRON[4], "M": IRON[3], "t": IRON[4], "S": IRON[2], "P": IRON[3], "D": IRON[1]})


def golem_heart():
    return grid([
        "................",
        "................",
        "...ooo....ooo...",
        "..oHSSo..oHSSo..",
        ".oHSSSSooSSSSdo.",
        ".oSSSSSaaSSSSdo.",
        ".oSSSSaGGaSSSdo.",
        ".oSSSaGWWGaSddo.",
        "..oSSSaGGaSSdo..",
        "..oSSSSaaSSddo..",
        "...oSSSSSSddo...",
        "....oSSSSddo....",
        ".....oSSddo.....",
        "......oddo......",
        ".......oo.......",
        "................"],
        {"o": (30, 28, 32), "H": STONE[6], "S": STONE[4], "d": STONE[2], "a": AMBER[1], "G": AMBER[2], "W": AMBER[4]})


def golem_egg():
    return grid([
        "................",
        "......oooo......",
        ".....oHSSSo.....",
        "....oHSSaSSo....",
        "....oSSSSSdo....",
        "...oHSmSSSSdo...",
        "...oSmmSSaSdo...",
        "...oSSSSSSSdo...",
        "..oSaSSSSmmSdo..",
        "..oSSSSSSSmSdo..",
        "..oSSSSaSSSddo..",
        "..oSSSSSSSSddo..",
        "...oSSSSSSddo...",
        "....oddddddo....",
        ".....oooooo.....",
        "................"],
        {"o": (30, 28, 32), "H": STONE[6], "S": STONE[4], "d": STONE[2], "a": AMBER[2], "m": MOSS[2]})


def ensnared_icon():
    im = Image.new("RGBA", (18, 18))
    jaws = trap_jaws()
    for y in range(16):
        for x in range(16):
            p = jaws.getpixel((x, y))
            if p[3]:
                put(im, x + 1, y + 1, p[:3])
    for x in range(2, 16):
        put(im, x, 16, IRON[0])
    put(im, 9, 3, (190, 40, 40))
    put(im, 9, 4, (150, 24, 24))
    return im


def run():
    g, glow = golem()
    for sub in ("entity", "block", "item", "mob_effect"):
        os.makedirs(os.path.join(ROOT, sub), exist_ok=True)
    g.save(os.path.join(ROOT, "entity", "stone_golem.png"))
    glow.save(os.path.join(ROOT, "entity", "stone_golem_eyes.png"))
    trap_open().save(os.path.join(ROOT, "block", "iron_trap_open.png"))
    trap_jaws().save(os.path.join(ROOT, "block", "iron_trap_jaws.png"))
    trap_metal().save(os.path.join(ROOT, "block", "iron_trap_metal.png"))
    trap_item().save(os.path.join(ROOT, "item", "iron_trap.png"))
    golem_heart().save(os.path.join(ROOT, "item", "golem_heart.png"))
    golem_egg().save(os.path.join(ROOT, "item", "stone_golem_spawn_egg.png"))
    ensnared_icon().save(os.path.join(ROOT, "mob_effect", "ensnared.png"))
    print("R6 textures written")


if __name__ == "__main__":
    run()
