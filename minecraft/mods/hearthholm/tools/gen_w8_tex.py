"""W8 art (Claude): the Samurai nation - samurai and ninja skins, the shadow clone, the ninja gear armour layer and the
item icons (ninja mask, ninja suit, tamahagane, shadow silk). Run: python tools/gen_w8_tex.py"""
import os, random
from PIL import Image

T = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")
rnd = random.Random(26)


def img(w=64, h=64):
    return Image.new("RGBA", (w, h), (0, 0, 0, 0))


def save(im, rel):
    p = os.path.join(T, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    im.save(p)
    print(rel)


def box(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + d + w + d, v + d, w, h)}


def parts(outer=False):
    if not outer:
        return {"head": box(0, 0, 8, 8, 8), "body": box(16, 16, 8, 12, 4), "rarm": box(40, 16, 4, 12, 4),
                "larm": box(32, 48, 4, 12, 4), "rleg": box(0, 16, 4, 12, 4), "lleg": box(16, 48, 4, 12, 4)}
    return {"head": box(32, 0, 8, 8, 8), "body": box(16, 32, 8, 12, 4), "rarm": box(40, 32, 4, 12, 4),
            "larm": box(48, 48, 4, 12, 4), "rleg": box(0, 32, 4, 12, 4), "lleg": box(0, 48, 4, 12, 4)}


SHADE = {"front": 0, "top": 12, "bottom": -28, "right": -14, "left": -14, "back": -20}


def sk(f):
    return 1 + SHADE[f] / 255


def c3(c, k=1.0, n=0, a=255):
    r, g, b = c >> 16 & 255, c >> 8 & 255, c & 255
    j = rnd.randint(-n, n) if n else 0
    return (max(0, min(255, int(r * k) + j)), max(0, min(255, int(g * k) + j)), max(0, min(255, int(b * k) + j)), a)


def fill_face(im, rect, fn):
    x0, y0, w, h = rect
    for y in range(h):
        for x in range(w):
            c = fn(x, y, w, h)
            if c is not None:
                im.putpixel((x0 + x, y0 + y), c)


def fill_part(im, part, fn, faces=("top", "bottom", "right", "front", "left", "back")):
    for f in faces:
        fill_face(im, part[f], lambda x, y, w, h, f=f: fn(f, x, y, w, h))


SKIN = 0xC99A6E


def face(im, fx, fy, eye=0x1A1410, brow=0x2A1E18, beard=None):
    for x in (1, 2, 5, 6):
        im.putpixel((fx + x, fy + 3), c3(brow))
    for x in (1, 2, 5, 6):
        im.putpixel((fx + x, fy + 4), (236, 232, 226, 255) if x in (1, 6) else c3(eye))
    if beard is not None:
        for x in (2, 3, 4, 5):
            im.putpixel((fx + x, fy + 6), c3(beard))
        im.putpixel((fx + 1, fy + 7), c3(beard)); im.putpixel((fx + 6, fy + 7), c3(beard))


# ---------------------------------------------------------------- samurai
def samurai_skin():
    im = img()
    P, O = parts(), parts(True)
    for part in P.values():
        fill_part(im, part, lambda f, x, y, w, h: c3(SKIN, sk(f), 5))
    face(im, 8, 8, beard=0x2A1E18)
    fill_face(im, P["head"]["top"], lambda x, y, w, h: c3(0x1E1814, 1, 4))            # topknot hair under the helm
    RED, LACE, GOLD, NAVY = 0x9C2420, 0x1C1A22, 0xD4A93C, 0x23263A
    # hakama trousers and white tabi
    for leg in ("rleg", "lleg"):
        fill_part(im, P[leg], lambda f, x, y, w, h: None if f == "top" else c3(0xE6E2D8, sk(f), 4) if y >= 10 or f == "bottom" else c3(NAVY, sk(f), 5))
    # do (chest armour): red lacquer plates with dark lacing rows, gold rivets
    def do(f, x, y, w, h):
        if f == "bottom": return None
        if y % 3 == 2: return c3(LACE, sk(f), 3)
        if f == "front" and y == 0 and x in (1, 6): return c3(GOLD)
        return c3(RED, sk(f) * (0.92 if y % 3 == 1 else 1.0), 5)
    fill_part(im, P["body"], do)
    fill_face(im, P["body"]["front"], lambda x, y, w, h: c3(0x2A2420) if y in (9, 10) else None)   # obi
    fill_face(im, P["body"]["front"], lambda x, y, w, h: c3(GOLD) if y == 9 and x in (3, 4) else None)
    for arm in ("rarm", "larm"):
        fill_part(im, P[arm], lambda f, x, y, w, h: None if f in ("bottom",) else c3(NAVY, sk(f), 4) if y < 9 else c3(SKIN, sk(f), 4))
        fill_part(im, P[arm], lambda f, x, y, w, h: c3(0x2A2420, sk(f)) if f not in ("top", "bottom") and y == 9 else None)   # kote cuff
    # sode (shoulder plates) on the outer arm layer
    for arm in ("rarm", "larm"):
        fill_part(im, O[arm], lambda f, x, y, w, h: (c3(LACE, sk(f)) if y % 2 else c3(RED, sk(f), 4)) if f == "top" or (f != "bottom" and y < 4) else None)
    # kusazuri (skirt plates) over the hips on the outer body layer
    fill_part(im, O["body"], lambda f, x, y, w, h: (c3(LACE, sk(f)) if y == 11 else c3(RED, sk(f) * 0.9, 4)) if f in ("front", "back", "right", "left") and y >= 10 else None)
    # kabuto helm on the hat layer: dark iron bowl, neck guard, gold crest
    H = O["head"]
    fill_face(im, H["top"], lambda x, y, w, h: c3(0x2C2E36, 1.1, 4) if (x + y) % 4 else c3(0x5A5E68))
    for f in ("right", "left", "back"):
        fill_face(im, H[f], lambda x, y, w, h, f=f: (c3(LACE, sk(f)) if y == 6 else c3(0x2C2E36, sk(f), 4)) if y < 3 or y >= 5 else None)
    fill_face(im, H["front"], lambda x, y, w, h: c3(0x2C2E36, 1, 4) if y < 2 else None)
    fill_face(im, H["front"], lambda x, y, w, h: c3(GOLD) if (y == 0 and x in (1, 2, 5, 6)) or (y == 1 and x in (3, 4)) else None)
    return im


# ---------------------------------------------------------------- ninja
def ninja_skin():
    im = img()
    P, O = parts(), parts(True)
    BLACK, WRAP, SASH = 0x17161C, 0x26242E, 0x8C1E22
    for name, part in P.items():
        fill_part(im, part, lambda f, x, y, w, h: c3(BLACK, sk(f), 4))
    # eye slit with skin and eyes
    fill_face(im, P["head"]["front"], lambda x, y, w, h: c3(SKIN, 1, 4) if y in (3, 4) and 1 <= x <= 6 else None)
    for x in (2, 5):
        im.putpixel((8 + x, 8 + 4), (20, 16, 14, 255))
    for x in (1, 6):
        im.putpixel((8 + x, 8 + 4), (230, 226, 220, 255))
    # wrapped forearms and shins: lighter bands
    for limb in ("rarm", "larm", "rleg", "lleg"):
        fill_part(im, P[limb], lambda f, x, y, w, h: c3(WRAP, sk(f), 4) if f not in ("top", "bottom") and y >= 6 and (x + y) % 3 == 0 else None)
    # sash with a knot, a cross strap for the blade on the back
    fill_part(im, P["body"], lambda f, x, y, w, h: c3(SASH, sk(f), 5) if f not in ("top", "bottom") and y in (8, 9) else None)
    fill_face(im, P["body"]["front"], lambda x, y, w, h: c3(0x5C1418) if y == 10 and x in (5, 6) else None)
    fill_face(im, P["body"]["back"], lambda x, y, w, h: c3(0x3A2A1E) if x == y or x == y - 1 else None)
    # hood folds on the hat layer
    H = O["head"]
    fill_face(im, H["top"], lambda x, y, w, h: c3(WRAP, 1, 5))
    for f in ("right", "left", "back"):
        fill_face(im, H[f], lambda x, y, w, h, f=f: c3(WRAP, sk(f), 5) if y < 3 or y > 5 else None)
    fill_face(im, H["back"], lambda x, y, w, h: c3(SASH) if y == 4 and x in (3, 4) else None)   # the knot of the mask
    return im


# ---------------------------------------------------------------- shadow clone
def clone_skin():
    im = img()
    P = parts()
    for name, part in P.items():
        def fn(f, x, y, w, h):
            v = rnd.random()
            if v < 0.08: return c3(0x5B2C8C, sk(f))
            if v < 0.12: return c3(0x0A080E)
            return c3(0x1C1726, sk(f), 6)
        fill_part(im, part, fn)
    for x in (1, 2, 5, 6):
        im.putpixel((8 + x, 8 + 4), (196, 120, 255, 255) if x in (2, 5) else (120, 60, 190, 255))
    return im


# ---------------------------------------------------------------- ninja gear armour layer (64x32 humanoid)
def ninja_armor():
    im = img(64, 32)
    BLACK, WRAP, SASH = 0x1A1920, 0x2C2A36, 0x9A2026
    head, body = box(0, 0, 8, 8, 8), box(16, 16, 8, 12, 4)
    rarm = box(40, 16, 4, 12, 4)
    fill_part(im, head, lambda f, x, y, w, h: None if f == "bottom" else c3(WRAP if (x + y) % 5 == 0 else BLACK, sk(f), 4))
    fill_face(im, head["front"], lambda x, y, w, h: (0, 0, 0, 0) if y in (3, 4) and 1 <= x <= 6 else None)   # the eye slit
    fill_face(im, head["back"], lambda x, y, w, h: c3(SASH) if y == 4 and x in (3, 4) else None)
    fill_part(im, body, lambda f, x, y, w, h: None if f == "bottom" else c3(SASH, sk(f), 4) if y in (8, 9) else c3(WRAP if x == y % 8 else BLACK, sk(f), 4))
    fill_part(im, rarm, lambda f, x, y, w, h: None if f == "bottom" else c3(WRAP if (x + y) % 3 == 0 and y > 5 else BLACK, sk(f), 4))
    return im


# ---------------------------------------------------------------- item icons
def icon(rows, pal):
    im = img(16, 16)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                im.putpixel((x, y), pal[ch])
    return im


PAL = {
    "o": (16, 14, 20, 255), "k": (30, 28, 36, 255), "K": (48, 45, 58, 255), "L": (72, 68, 86, 255),
    "r": (150, 30, 34, 255), "R": (204, 58, 54, 255), "e": (232, 226, 214, 255),
    "s": (64, 66, 76, 255), "S": (112, 116, 128, 255), "w": (196, 202, 214, 255), "W": (252, 252, 255, 255),
    "v": (54, 28, 86, 255), "V": (96, 54, 146, 255), "x": (150, 104, 210, 255), "X": (214, 184, 250, 255),
    "g": (90, 60, 30, 255),
}

MASK = [
    "................",
    "....oooooooo....",
    "...oKKKKKKKKo...",
    "..oKLKKKKKKLKo..",
    "..oKKKKKKKKKKo..",
    "..ooooooooooooR.",
    "..o.e.oooo.e.orR",
    "..ooooooooooooR.",
    "..oKKKKKKKKKKor.",
    "..oKKKLKKLKKKo.R",
    "...oKKKKKKKKo..r",
    "....okKKKKko....",
    ".....oookoo.....",
    "................",
    "................",
    "................",
]
SUIT = [
    "................",
    "...oooo..oooo...",
    "..oKKKKooKKKKo..",
    ".oKKLKKKKKKLKKo.",
    ".oKKKKoKKoKKKKo.",
    ".oKKKKKoo.KKKKo.",
    ".ookKKKKKKKKkoo.",
    "..okKKKKKKKKko..",
    "..orrrrRRrrrro..",
    "..okKKKrrKKKko..",
    "..okKKKrRKKKko..",
    "..okKKKKKKKKko..",
    "..okKKKoKKKKko..",
    "..okKKoooKKKko..",
    "..oooo...oooo...",
    "................",
]
TAMA = [
    "................",
    "................",
    "................",
    "......oooo......",
    "....ooSwSSoo....",
    "...oSWsSSwSSo...",
    "..oSssSWSssSSo..",
    "..osSSssSSwSso..",
    ".osSsWSssSsSSso.",
    ".ossSSssSWsSsso.",
    ".osssssSSsssso..",
    "..ooosssssooo...",
    ".....ooooo......",
    "................",
    "................",
    "................",
]
SILK = [
    "................",
    "................",
    "..........ooo...",
    "........ooVxVo..",
    "......ooVVXxvo..",
    "....ooVVxXVvo...",
    "...oVVxXVVvvo...",
    "..oVxXVVVvvo....",
    "..oXVVVvvvo.....",
    "..ovvvvvoo......",
    "...oooooVxo.....",
    "........oVxo....",
    ".........oVo....",
    "..........o.....",
    "................",
    "................",
]

save(samurai_skin(), "entity/ashborn/samurai.png")
save(ninja_skin(), "entity/ashborn/ninja.png")
save(clone_skin(), "entity/ashborn/shadow_clone.png")
save(ninja_armor(), "entity/equipment/humanoid/ninja.png")
save(icon(MASK, PAL), "item/ninja_mask.png")
save(icon(SUIT, PAL), "item/ninja_suit.png")
save(icon(TAMA, PAL), "item/tamahagane.png")
save(icon(SILK, PAL), "item/shadow_silk.png")


# ---------------------------------------------------------------- spawn eggs: the Ashborn raider egg recoloured
def recolor_egg(base, spot, out):
    im = Image.open(os.path.join(T, "item", "ash_raider_spawn_egg.png")).convert("RGBA")
    px = im.load()
    for y in range(im.height):
        for x in range(im.width):
            r, g, b, a = px[x, y]
            if a == 0:
                continue
            lum = (r * 30 + g * 59 + b * 11) / 100 / 255
            c = spot if (max(r, g, b) - min(r, g, b)) > 40 else base
            px[x, y] = tuple(int(min(255, ch * (0.35 + lum * 0.9))) for ch in c) + (a,)
    save(im, "item/" + out)


recolor_egg((176, 40, 36), (230, 190, 70), "samurai_spawn_egg.png")
recolor_egg((40, 38, 50), (176, 36, 40), "ninja_spawn_egg.png")
