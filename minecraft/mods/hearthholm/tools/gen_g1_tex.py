"""G1 art (Claude): skins of the pet stone golem (the R6 skin with a red scarf), the flower, giant, rift and wooden golems,
their glow layers, the shard spirit, the four new golem hearts and five spawn eggs. Original pixel art painted per cube
face (the UV boxes match the client models in client/render/golem/*). Run: python tools/gen_g1_tex.py"""
import os
import random
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")

DIRT = [(58, 38, 24), (82, 56, 34), (104, 72, 44), (128, 92, 58), (150, 112, 72)]
GRASS = [(42, 82, 30), (60, 110, 38), (86, 140, 50), (118, 170, 64), (150, 196, 90)]
IRON = [(52, 54, 60), (84, 86, 94), (118, 120, 128), (152, 154, 160), (190, 192, 198), (222, 224, 228)]
COPPER = [(110, 52, 30), (156, 78, 44), (196, 108, 64), (224, 140, 92), (240, 176, 128)]
PATINA = [(54, 120, 104), (76, 156, 132), (110, 186, 160)]
RIFT = [(16, 10, 24), (30, 18, 44), (46, 28, 66), (64, 40, 90), (86, 56, 118)]
AMETHYST = [(98, 52, 156), (138, 84, 204), (178, 124, 236), (214, 172, 250), (240, 220, 255)]
CYAN = [(30, 110, 140), (56, 168, 196), (110, 220, 236), (190, 248, 255)]
BARK = [(46, 30, 18), (68, 46, 28), (92, 64, 38), (116, 84, 52), (140, 104, 66)]
RINGS = [(150, 116, 74), (176, 138, 90), (196, 160, 108)]
LEAF = [(30, 72, 28), (44, 100, 36), (62, 128, 46), (88, 156, 60), (120, 184, 80)]
STONE = [(46, 44, 48), (66, 64, 68), (90, 87, 90), (114, 110, 110), (138, 133, 128), (162, 156, 146)]
LEATHER = [(70, 42, 22), (98, 62, 34), (128, 86, 50)]
GLOW_AMBER = (255, 196, 80)
GLOW_GREEN = (170, 255, 120)
GLOW_VIOLET = (220, 150, 255)


def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (a,))


def faces(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def box(im, u, v, w, h, d, paint):
    """paint(face, x, y, fw, fh) -> colour or None for every pixel of every face of the cube."""
    for name, (x0, y0, fw, fh) in faces(u, v, w, h, d).items():
        for y in range(fh):
            for x in range(fw):
                c = paint(name, x, y, fw, fh)
                if c is not None:
                    put(im, x0 + x, y0 + y, c)


def noise(rnd, pal, base, spread=(-1, 0, 0, 0, 1)):
    return pal[max(0, min(len(pal) - 1, base + rnd.choice(spread)))]


# ---- materials -------------------------------------------------------------------------------------------------------
def dirt_mat(rnd, grass_top=True, drip=2):
    def p(face, x, y, fw, fh):
        if face == "top" and grass_top:
            return noise(rnd, GRASS, 2)
        if face in ("right", "left", "front", "back") and grass_top and y < drip + (rnd.random() < 0.4):
            return noise(rnd, GRASS, 1 if y else 2)
        c = noise(rnd, DIRT, 2)
        if rnd.random() < 0.05:
            c = STONE[3]
        return c
    return p


def bark_mat(rnd, rings=False):
    cols = {}

    def p(face, x, y, fw, fh):
        if face in ("top", "bottom") and rings:
            cx, cy = (fw - 1) / 2, (fh - 1) / 2
            r = max(abs(x - cx), abs(y - cy))
            if r >= min(fw, fh) / 2 - 1:
                return noise(rnd, BARK, 1)
            return RINGS[int(r) % 3]
        key = (face, x)
        if key not in cols:
            cols[key] = rnd.choice((1, 2, 2, 3))
        base = cols[key]
        if rnd.random() < 0.08:
            base -= 1
        return noise(rnd, BARK, base, (0, 0, 1))
    return p


def leaf_mat(rnd):
    def p(face, x, y, fw, fh):
        r = rnd.random()
        if r < 0.03:
            return (220, 60, 50)   # a red berry
        if r < 0.05:
            return (240, 230, 120)   # a blossom
        return noise(rnd, LEAF, 2, (-2, -1, 0, 0, 1, 1))
    return p


def iron_mat(rnd, seam=5, rivets=True):
    def p(face, x, y, fw, fh):
        if seam and y % seam == seam - 1:
            return IRON[1]
        if rivets and seam and y % seam == 1 and x in (1, fw - 2):
            return IRON[5]
        if x == 0 or x == fw - 1:
            return IRON[2]
        return noise(rnd, IRON, 3)
    return p


def copper_mat(rnd):
    def p(face, x, y, fw, fh):
        if rnd.random() < 0.12:
            return noise(rnd, PATINA, 1)
        return noise(rnd, COPPER, 2)
    return p


def rift_mat(rnd, veins=0.07):
    def p(face, x, y, fw, fh):
        if rnd.random() < veins:
            return AMETHYST[1]
        return noise(rnd, RIFT, 2)
    return p


def crystal_mat(rnd, pal):
    def p(face, x, y, fw, fh):
        if face in ("top",):
            return pal[-1]
        return pal[min(len(pal) - 1, max(0, len(pal) - 2 - (y * 2) // max(1, fh) + (x == 0)))]
    return p


def stone_mat(rnd, base=3):
    def p(face, x, y, fw, fh):
        return noise(rnd, STONE, base)
    return p


def solid(c):
    return lambda face, x, y, fw, fh: c


# ---- skins -----------------------------------------------------------------------------------------------------------
def pet_golem():
    src = Image.open(os.path.join(ROOT, "entity", "stone_golem.png")).convert("RGBA")
    im = src.copy()
    rnd = random.Random(61)
    RED = [(120, 22, 26), (170, 36, 40), (208, 58, 56), (236, 110, 96)]
    # body box texOffs(0,0) 10x9x7: a scarf around the top two rows of the four sides, the knot hanging on the front
    for name, (x0, y0, fw, fh) in faces(0, 0, 10, 9, 7).items():
        if name in ("top", "bottom"):
            continue
        for y in range(2):
            for x in range(fw):
                c = RED[2] if (x + y) % 4 else RED[3]
                put(im, x0 + x, y0 + y, c if y == 0 else RED[1])
    fx, fy = 7, 7
    for y, row in enumerate(("..##", "..##", "..#.", "...#")):
        for x, ch in enumerate(row):
            if ch == "#":
                put(im, fx + 1 + x, fy + 2 + y, RED[1] if y > 1 else RED[2])
    # mossy collar on the shoulder caps texOffs(0,42) 4x1x4 -> red pads
    box(im, 0, 42, 4, 1, 4, lambda f, x, y, fw, fh: RED[2] if (x + y) % 3 else RED[3])
    return im


def flower_golem():
    im = Image.new("RGBA", (64, 64))
    rnd = random.Random(7)
    box(im, 0, 0, 10, 9, 8, dirt_mat(rnd))                      # body
    head = dirt_mat(rnd, grass_top=False)

    def headp(face, x, y, fw, fh):
        if face == "front":
            if y == 2 and x in (1, 2, 5, 6):
                return (24, 18, 14) if x in (2, 5) else (40, 30, 20)
            if y == 1 and x in (2, 5):
                return (240, 236, 220)
            if y == 4 and 2 <= x <= 5:
                return (60, 34, 24) if x in (3, 4) else None
            if y == 3 and x in (0, 7):
                return (214, 120, 110)   # rosy cheeks
        return head(face, x, y, fw, fh)
    box(im, 0, 17, 8, 6, 7, headp)                              # head
    box(im, 0, 46, 9, 1, 8, lambda f, x, y, fw, fh: noise(rnd, GRASS, 2 if f == "top" else 1))   # grassy cap
    petals = {(36, 0): [(170, 24, 30), (214, 40, 40)], (48, 0): [(220, 180, 30), (250, 220, 60)],
              (36, 6): [(50, 90, 200), (90, 140, 240)], (48, 6): [(220, 140, 200), (246, 196, 230)]}
    for (u, v), pal in petals.items():
        def petal(f, x, y, fw, fh, pal=pal):
            if f == "top" and x == 1 and y == 1:
                return (250, 210, 60) if pal[0][0] < 200 or pal[0][1] < 150 else (130, 80, 20)
            return pal[(x + y) % 2]
        box(im, u, v, 3, 2, 3, petal)
    box(im, 36, 12, 1, 2, 1, solid(GRASS[1]))                    # stems
    arm = dirt_mat(rnd, grass_top=True, drip=3)
    box(im, 0, 32, 3, 8, 3, lambda f, x, y, fw, fh: noise(rnd, GRASS, 3) if (f != "top" and y >= fh - 2) else arm(f, x, y, fw, fh))
    box(im, 16, 32, 3, 4, 3, lambda f, x, y, fw, fh: noise(rnd, DIRT, 1) if y < fh - 1 else DIRT[0])
    return im


def giant_golem():
    im = Image.new("RGBA", (128, 128))
    glow = Image.new("RGBA", (128, 128))
    rnd = random.Random(19)
    iron = iron_mat(rnd)
    copper = copper_mat(rnd)

    def bodyp(f, x, y, fw, fh):
        if f in ("right", "left") and (x < 2 or x >= fw - 2):
            return copper(f, x, y, fw, fh)
        if f == "top" and y >= fh - 5 and 4 <= x < fw - 4:
            return noise(rnd, LEATHER, 1)   # the archer's saddle pad
        if f == "back" and y < 4 and 6 <= x < fw - 6:
            return noise(rnd, LEATHER, 1)
        return iron(f, x, y, fw, fh)
    box(im, 0, 0, 20, 16, 12, bodyp)
    box(im, 64, 0, 14, 9, 1, copper)                              # chest plate
    fx, fy = faces(64, 0, 14, 9, 1)["front"][:2]
    for y in range(3, 6):
        for x in range(5, 9):
            put(im, fx + x, fy + y, (255, 200, 90) if (x in (6, 7) and y == 4) else (220, 140, 40))
            put(glow, fx + x, fy + y, GLOW_AMBER)

    def headp(f, x, y, fw, fh):
        if f == "front":
            if y == 2:
                return copper(f, x, y, fw, fh)   # copper brow
            if y in (4, 5) and 1 <= x <= fw - 2:
                return (20, 18, 22)   # visor slit
        return iron(f, x, y, fw, fh)
    box(im, 0, 28, 10, 9, 9, headp)
    hx, hy = faces(0, 28, 10, 9, 9)["front"][:2]
    for x in (2, 3, 6, 7):
        put(im, hx + x, hy + 4, (255, 190, 70))
        put(glow, hx + x, hy + 4, GLOW_AMBER)
    box(im, 0, 46, 7, 24, 7, lambda f, x, y, fw, fh: copper(f, x, y, fw, fh) if (f != "top" and 14 <= y < 18) else iron(f, x, y, fw, fh))
    box(im, 28, 46, 7, 14, 7, lambda f, x, y, fw, fh: copper(f, x, y, fw, fh) if (f != "top" and 5 <= y < 7) else iron(f, x, y, fw, fh))
    # the little archer: a pebble golem with a green hood and a quiver
    st = stone_mat(rnd, 3)
    box(im, 64, 10, 5, 5, 3, lambda f, x, y, fw, fh: (noise(rnd, LEATHER, 1) if x in (1, 2, 3) else st(f, x, y, fw, fh)) if f == "back"
        else (LEATHER[0] if (f == "front" and x == y) else st(f, x, y, fw, fh)))
    bx, by = faces(64, 10, 5, 5, 3)["back"][:2]
    for x in (1, 3):
        put(im, bx + x, by, (236, 236, 230))   # arrow fletchings
    box(im, 80, 18, 2, 2, 3, st)

    def rhead(f, x, y, fw, fh):
        if f == "top" or y == 0:
            return noise(rnd, GRASS, 1)   # hood
        if f == "front" and y == 2 and x in (0, 3):
            return (255, 196, 80)
        return st(f, x, y, fw, fh)
    box(im, 64, 18, 4, 4, 4, rhead)
    rx, ry = faces(64, 18, 4, 4, 4)["front"][:2]
    for x in (0, 3):
        put(glow, rx + x, ry + 2, GLOW_AMBER)
    box(im, 88, 10, 2, 4, 2, st)
    box(im, 96, 10, 1, 8, 1, lambda f, x, y, fw, fh: (225, 225, 215) if f == "back" else BARK[3 if y in (0, fh - 1) else 2])
    return im, glow


def rift_golem():
    im = Image.new("RGBA", (64, 64))
    glow = Image.new("RGBA", (64, 64))
    rnd = random.Random(23)
    body = rift_mat(rnd)

    def bodyp(f, x, y, fw, fh):
        c = body(f, x, y, fw, fh)
        if f == "front" and 3 <= x <= 5 and 3 <= y <= 6:
            c = AMETHYST[3] if (x == 4 and y in (4, 5)) else AMETHYST[1]
        return c
    box(im, 0, 0, 9, 12, 6, bodyp)
    bxy = faces(0, 0, 9, 12, 6)
    for name, (x0, y0, fw, fh) in bxy.items():   # veins glow
        for y in range(fh):
            for x in range(fw):
                if im.getpixel((x0 + x, y0 + y))[:3] in (AMETHYST[1], AMETHYST[3]):
                    put(glow, x0 + x, y0 + y, GLOW_VIOLET, 200)

    def headp(f, x, y, fw, fh):
        if f == "front" and y in (3, 4) and 1 <= x <= 5:
            return AMETHYST[4] if y == 3 else AMETHYST[2]
        return noise(rnd, RIFT, 1)
    box(im, 30, 0, 7, 7, 6, headp)
    hx, hy = faces(30, 0, 7, 7, 6)["front"][:2]
    for x in range(1, 6):
        put(glow, hx + x, hy + 3, GLOW_VIOLET)
    box(im, 56, 0, 2, 5, 2, crystal_mat(rnd, AMETHYST))
    box(glow, 56, 0, 2, 5, 2, lambda f, x, y, fw, fh: GLOW_VIOLET)
    box(im, 56, 7, 2, 5, 2, crystal_mat(rnd, CYAN))
    box(glow, 56, 7, 2, 5, 2, lambda f, x, y, fw, fh: CYAN[3])
    arm = rift_mat(rnd, 0.03)
    box(im, 0, 18, 3, 13, 3, lambda f, x, y, fw, fh: AMETHYST[2] if (f != "top" and y >= fh - 2) else arm(f, x, y, fw, fh))
    box(im, 12, 18, 4, 10, 4, rift_mat(rnd, 0.04))
    return im, glow


def wood_golem():
    im = Image.new("RGBA", (128, 64))
    glow = Image.new("RGBA", (128, 64))
    rnd = random.Random(31)
    bark = bark_mat(rnd, rings=True)

    def bodyp(f, x, y, fw, fh):
        if f == "front" and 4 <= x <= 7 and 5 <= y <= 8:
            return (30, 18, 10) if (5 <= x <= 6 and 6 <= y <= 7) else BARK[0]   # a knot hole
        if f in ("front", "right", "left", "back") and y < 2 and rnd.random() < 0.3:
            return noise(rnd, LEAF, 2)   # moss on the shoulders
        return bark(f, x, y, fw, fh)
    box(im, 0, 0, 12, 14, 8, bodyp)

    def headp(f, x, y, fw, fh):
        if f == "front":
            if y == 3 and x in (1, 2, 5, 6):
                return (20, 12, 6)
            if y == 5 and 2 <= x <= 5:
                return (34, 20, 10)
        return bark(f, x, y, fw, fh)
    box(im, 40, 0, 8, 7, 8, headp)
    hx, hy = faces(40, 0, 8, 7, 8)["front"][:2]
    for x in (1, 2, 5, 6):
        put(im, hx + x, hy + 3, (150, 230, 90))
        put(glow, hx + x, hy + 3, GLOW_GREEN)
    box(im, 0, 22, 10, 4, 10, leaf_mat(rnd))
    arm = bark_mat(rnd)
    box(im, 40, 15, 4, 17, 4, lambda f, x, y, fw, fh: BARK[0] if (f != "top" and y >= fh - 3 and x % 2 == 0) else arm(f, x, y, fw, fh))
    box(im, 72, 0, 1, 4, 1, lambda f, x, y, fw, fh: LEAF[3] if y == 0 else BARK[2])
    box(im, 56, 15, 5, 9, 5, lambda f, x, y, fw, fh: BARK[0] if (f != "top" and y >= fh - 2 and (x + y) % 2) else arm(f, x, y, fw, fh))
    return im, glow


def shard_spirit():
    im = Image.new("RGBA", (32, 32))
    rnd = random.Random(5)
    box(im, 0, 0, 3, 8, 3, crystal_mat(rnd, CYAN))
    box(im, 12, 0, 1, 3, 1, crystal_mat(rnd, AMETHYST))
    return im


# ---- items -----------------------------------------------------------------------------------------------------------
HEART = [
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
    "................"]

EGG = [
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
    "................"]


def grid(rows, pal):
    im = Image.new("RGBA", (16, 16))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in pal:
                put(im, x, y, pal[ch])
    return im


def heart(light, mid, dark, a1, a2, a3, extra=None):
    im = grid(HEART, {"o": (28, 22, 20), "H": light, "S": mid, "d": dark, "a": a1, "G": a2, "W": a3})
    if extra:
        for (x, y), c in extra.items():
            put(im, x, y, c)
    return im


def egg(light, mid, dark, spot, spot2):
    return grid(EGG, {"o": (28, 22, 20), "H": light, "S": mid, "d": dark, "a": spot, "m": spot2})


def run():
    for sub in ("entity", "item"):
        os.makedirs(os.path.join(ROOT, sub), exist_ok=True)
    E = lambda n: os.path.join(ROOT, "entity", n)
    I = lambda n: os.path.join(ROOT, "item", n)
    pet_golem().save(E("pet_golem.png"))
    flower_golem().save(E("flower_golem.png"))
    g, gl = giant_golem()
    g.save(E("giant_golem.png")); gl.save(E("giant_golem_eyes.png"))
    r, rl = rift_golem()
    r.save(E("rift_golem.png")); rl.save(E("rift_golem_eyes.png"))
    w, wl = wood_golem()
    w.save(E("wood_golem.png")); wl.save(E("wood_golem_eyes.png"))
    shard_spirit().save(E("shard_spirit.png"))
    heart(DIRT[4], DIRT[2], DIRT[1], GRASS[2], (214, 40, 40), (250, 220, 60),
          {(6, 2): GRASS[2], (7, 1): (214, 40, 40), (10, 2): GRASS[3]}).save(I("flower_golem_heart.png"))
    heart(IRON[4], IRON[3], IRON[1], COPPER[1], COPPER[3], (255, 210, 120)).save(I("giant_golem_heart.png"))
    heart(RIFT[4], RIFT[3], RIFT[1], AMETHYST[1], AMETHYST[3], CYAN[3]).save(I("rift_golem_heart.png"))
    heart(BARK[4], BARK[3], BARK[1], LEAF[2], LEAF[3], (200, 255, 140), {(7, 1): LEAF[3], (8, 1): LEAF[2]}).save(I("wood_golem_heart.png"))
    egg(STONE[5], STONE[4], STONE[2], (208, 58, 56), (236, 110, 96)).save(I("pet_golem_spawn_egg.png"))
    egg(DIRT[4], DIRT[3], DIRT[1], (214, 40, 40), GRASS[2]).save(I("flower_golem_spawn_egg.png"))
    egg(IRON[5], IRON[4], IRON[2], COPPER[2], PATINA[1]).save(I("giant_golem_spawn_egg.png"))
    egg(RIFT[4], RIFT[3], RIFT[1], AMETHYST[3], CYAN[2]).save(I("rift_golem_spawn_egg.png"))
    egg(BARK[4], BARK[3], BARK[1], LEAF[3], LEAF[2]).save(I("wood_golem_spawn_egg.png"))
    print("G1 textures written")


if __name__ == "__main__":
    run()
