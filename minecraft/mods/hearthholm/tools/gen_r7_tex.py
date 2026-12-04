"""Wave R7 art (Claude): the herder's shepherd dog (64x64 entity skin for client/render/ShepherdDogModel) and the
fisher's net (block textures + item). Original pixel art. Run: python tools/gen_r7_tex.py [preview_dir]"""
import math
import os
import random
import sys
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures")

WHITE = [(176, 168, 156), (204, 197, 185), (224, 219, 208), (238, 234, 225), (250, 248, 242)]
BLACK = [(22, 20, 22), (36, 33, 34), (52, 47, 46), (70, 63, 60)]
TAN = [(110, 62, 28), (142, 84, 40), (172, 110, 56), (198, 138, 78)]
PINK = (206, 96, 104)


def put(im, x, y, c, a=255):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (a,))


def box_faces(u, v, w, h, d):
    return {"top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d), "right": (u, v + d, d, h),
            "front": (u + d, v + d, w, h), "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h)}


def fur(im, x0, y0, w, h, ramp, base, rnd, streak=True):
    """Long fur: soft value noise with short vertical strands (lighter tips over darker roots)."""
    for x in range(w):
        phase = rnd.randint(0, 2)
        for y in range(h):
            v = base + rnd.choice((-1, 0, 0, 0, 1))
            if streak and (y + phase) % 3 == 2:
                v -= 1
            put(im, x0 + x, y0 + y, ramp[max(0, min(len(ramp) - 1, v))])


def dog():
    rnd = random.Random(1907)
    im = Image.new("RGBA", (64, 64))

    # body 7x7x12 @ (0,0): white with a black saddle over the back and the upper flanks
    f = box_faces(0, 0, 7, 7, 12)
    x, y, w, h = f["top"]                       # 7 wide (x) by 12 deep (z)
    fur(im, x, y, w, h, BLACK, 2, rnd)
    for j in range(h):                          # white creeps in at the shoulders and the rump
        if j < 2 or j > h - 3:
            for i in range(w):
                if rnd.random() < 0.7:
                    put(im, x + i, y + j, WHITE[3 + rnd.choice((0, 1))])
    fur(im, *f["bottom"], WHITE, 1, rnd)
    for side in ("right", "left"):
        x, y, w, h = f[side]                    # 12 along the body by 7 tall
        fur(im, x, y, w, h, WHITE, 3, rnd)
        for i in range(w):
            depth = 4 if 2 <= i <= w - 3 else 2 if 1 <= i <= w - 2 else 0
            depth += rnd.choice((-1, 0, 0, 1)) if depth else 0
            for j in range(max(0, depth)):
                put(im, x + i, y + j, BLACK[1 + rnd.choice((0, 1, 1))])
    x, y, w, h = f["back"]                      # the rump: black top, white breeches
    fur(im, x, y, w, h, WHITE, 3, rnd)
    for i in range(w):
        for j in range(2 + rnd.choice((0, 1))):
            put(im, x + i, y + j, BLACK[2])
    fur(im, *f["front"], WHITE, 3, rnd)

    # ruff 9x8x5 @ (0,19): a thick white mane on chest and neck
    for k, r in box_faces(0, 19, 9, 8, 5).items():
        fur(im, *r, WHITE, 3 if k != "bottom" else 2, rnd)
        if k == "top":
            rx, ry, rw, rh = r
            for i in range(rw):                 # the black saddle reaches the top of the neck
                for j in range(rh):
                    if j >= rh - 2 and 1 <= i <= rw - 2:
                        put(im, rx + i, ry + j, BLACK[2])

    # head 6x6x5 @ (38,0): black crown and ears, tan brows and cheeks, white blaze down to the muzzle
    f = box_faces(38, 0, 6, 6, 5)
    fur(im, *f["top"], BLACK, 2, rnd, streak=False)
    tx, ty, tw, th = f["top"]
    for j in range(th):                         # the blaze runs over the forehead
        put(im, tx + 2, ty + j, WHITE[3])
        put(im, tx + 3, ty + j, WHITE[4])
    fur(im, *f["bottom"], WHITE, 2, rnd)
    for side in ("right", "left"):
        x, y, w, h = f[side]
        fur(im, x, y, w, h, BLACK, 2, rnd, streak=False)
        for i in range(w):
            put(im, x + i, y + 3, TAN[2])
            put(im, x + i, y + 4, TAN[1] if i % 2 else TAN[2])
            put(im, x + i, y + 5, WHITE[3])
    fur(im, *f["back"], BLACK, 2, rnd, streak=False)
    x, y, w, h = f["front"]                     # the face (6x6); the muzzle box covers rows 3..5 of the middle
    for j in range(h):
        for i in range(w):
            c = BLACK[2 + rnd.choice((0, 0, 1))]
            if i in (2, 3):
                c = WHITE[4] if j < 3 else WHITE[3]
            if j >= 3 and i in (0, 5):
                c = TAN[2]
            if j >= 4 and i in (1, 4):
                c = WHITE[3]
            put(im, x + i, y + j, c)
    put(im, x + 1, y + 1, TAN[3])               # brow spots
    put(im, x + 4, y + 1, TAN[3])
    put(im, x + 1, y + 2, (44, 26, 14))         # eyes: dark brown with a glint
    put(im, x + 4, y + 2, (44, 26, 14))
    put(im, x + 0, y + 2, TAN[1])
    put(im, x + 5, y + 2, TAN[1])
    put(im, x + 1, y + 3, TAN[2])
    put(im, x + 4, y + 3, TAN[2])

    # muzzle 3x3x3 @ (38,11): white, black nose on the tip, a dark lip line, pink tongue under it
    f = box_faces(38, 11, 3, 3, 3)
    for k, r in f.items():
        fur(im, *r, WHITE, 3, rnd, streak=False)
    x, y, w, h = f["front"]
    put(im, x + 1, y, BLACK[0])                 # the nose
    put(im, x + 1, y + 1, BLACK[2])
    put(im, x, y + 2, BLACK[3])                 # corners of the mouth
    put(im, x + 2, y + 2, BLACK[3])
    put(im, x + 1, y + 2, PINK)
    x, y, w, h = f["top"]
    for i in range(w):
        put(im, x + i, y + h - 1, BLACK[1] if i == 1 else WHITE[3])   # the nose seen from above
    x, y, w, h = f["bottom"]
    for i in range(w):
        for j in range(h):
            put(im, x + i, y + j, PINK if j < 2 else WHITE[2])
    for side in ("right", "left"):
        x, y, w, h = f[side]
        for i in range(w):
            put(im, x + i, y + 2, BLACK[2])

    # ears 1x4x2 @ (50,11): hanging, black with tan tips
    for k, (x, y, w, h) in box_faces(50, 11, 1, 4, 2).items():
        for j in range(h):
            for i in range(w):
                put(im, x + i, y + j, TAN[1] if (k not in ("top", "bottom") and j == h - 1) else BLACK[1 + rnd.choice((0, 1))])

    # tail 3x3x7 @ (28,19): a big white plume with a few dark hairs near the root
    for k, r in box_faces(28, 19, 3, 3, 7).items():
        fur(im, *r, WHITE, 3, rnd)
    for k in ("right", "left", "top"):
        x, y, w, h = box_faces(28, 19, 3, 3, 7)[k]
        for _ in range(3):
            put(im, x + rnd.randrange(w), y + rnd.randrange(h), BLACK[3])

    # legs 3x7x3 @ (0,32): white, feathered at the back, grey paws
    for k, (x, y, w, h) in box_faces(0, 32, 3, 7, 3).items():
        fur(im, x, y, w, h, WHITE, 3, rnd)
        if k not in ("top", "bottom"):
            for i in range(w):
                put(im, x + i, y + h - 1, WHITE[1])
        if k == "bottom":
            for i in range(w):
                for j in range(h):
                    put(im, x + i, y + j, BLACK[3] if (i + j) % 2 else WHITE[0])

    # the catch in the mouth 3x2x3 @ (48,19): a rabbit-brown carcass with a pale belly
    for k, (x, y, w, h) in box_faces(48, 19, 3, 2, 3).items():
        for j in range(h):
            for i in range(w):
                c = (150, 110, 74) if k != "bottom" else (214, 190, 160)
                if rnd.random() < 0.25:
                    c = (120, 84, 54)
                put(im, x + i, y + j, c)
    return im


# ---- the fisher's net --------------------------------------------------------------------------------------------------
TWINE = [(92, 74, 52), (128, 106, 76), (168, 146, 108)]
CORK = [(150, 44, 32), (200, 70, 46), (232, 218, 196)]


def net(full):
    """Top view of a net floating on the water: a diamond mesh of tarred twine with knots, a rope border, cork floats in
    the corners; with a catch, fish shapes in the mesh."""
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            if (x + y) % 4 == 0 or (x - y) % 4 == 0:
                put(im, x, y, TWINE[1] if (x + y) % 8 else TWINE[2])
    for y in range(16):
        for x in range(16):
            if (x + y) % 4 == 0 and (x - y) % 4 == 0:
                put(im, x, y, TWINE[0])         # knots
    for i in range(16):
        for (x, y) in ((i, 0), (i, 15), (0, i), (15, i)):
            put(im, x, y, TWINE[0] if i % 3 else TWINE[2])
    for (cx, cy) in ((1, 1), (13, 1), (1, 13), (13, 13)):
        for dy in range(2):
            for dx in range(2):
                put(im, cx + dx, cy + dy, CORK[1] if dy == 0 else CORK[0])
        put(im, cx, cy, CORK[2])
    if full:
        fish = [((4, 5), (178, 190, 200), (120, 134, 150)), ((9, 9), (226, 128, 96), (170, 84, 62)), ((5, 10), (178, 190, 200), (120, 134, 150))]
        for (fx, fy), body, fin in fish:
            for dx in range(4):
                put(im, fx + dx, fy, body)
                if 0 < dx < 3:
                    put(im, fx + dx, fy + 1, fin if dx == 2 else body)
            put(im, fx + 4, fy - 1, fin)
            put(im, fx + 4, fy + 1, fin)
            put(im, fx, fy, (30, 30, 34))
    return im


def net_item():
    rows = [
        "................",
        "......oooo......",
        "....oo.t.too....",
        "...o.t.t.t.to...",
        "..o.tKt.tKt.to..",
        "..ot.t.t.t.t.o..",
        ".o.tKt.tKt.tKto.",
        ".ot.t.t.t.t.t.o.",
        ".o.tKt.tKt.tKto.",
        "..ot.t.t.t.t.o..",
        "..oCo.t.t.t.oCo.",
        "...oo.t.t.t.oo..",
        ".....oooooo.....",
        "................",
        "................",
        "................"]
    pal = {"o": TWINE[0], "t": TWINE[2], "K": TWINE[0], "C": CORK[1]}
    im = Image.new("RGBA", (16, 16))
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch != ".":
                put(im, x, y, pal[ch])
    return im


def dog_egg():
    rows = [
        "................",
        "......oooo......",
        ".....oWWKKo.....",
        "....oWWKKKKo....",
        "....oWWWKKWo....",
        "...oWHWWWWWdo...",
        "...oWWWWTWWdo...",
        "...oKKWWWWWdo...",
        "..oKKKWWWWWWdo..",
        "..oKKWWWWKKWdo..",
        "..oWWWWWKKKWdo..",
        "..oWWTWWWKWddo..",
        "...oWWWWWWddo...",
        "....oddddddo....",
        ".....oooooo.....",
        "................"]
    pal = {"o": BLACK[0], "W": WHITE[3], "H": WHITE[4], "d": WHITE[1], "K": BLACK[2], "T": TAN[2]}
    im = Image.new("RGBA", (16, 16))
    for y, r in enumerate(rows):
        for x, ch in enumerate(r):
            if ch != ".":
                put(im, x, y, pal[ch])
    return im


# ---- preview: an isometric render of the dog model (painter's algorithm over box faces) ---------------------------------
DOG_PARTS = [   # (name, uv, (x,y,z) min, (w,h,d), pivot, xRot, mirror)
    ("body", (0, 0), (-3.5, -3.5, -6), (7, 7, 12), (0, 13.5, 0), 0, False),
    ("ruff", (0, 19), (-4.5, -4, -6.5), (9, 8, 5), (0, 13.5, 0), 0, False),
    ("head", (38, 0), (-3, -3.5, -4), (6, 6, 5), (0, 10.5, -7), 0, False),
    ("snout", (38, 11), (-1.5, -0.5, -7), (3, 3, 3), (0, 10.5, -7), 0, False),
    ("ear_r", (50, 11), (-4, -3.5, -2.5), (1, 4, 2), (0, 10.5, -7), 0, False),
    ("ear_l", (50, 11), (3, -3.5, -2.5), (1, 4, 2), (0, 10.5, -7), 0, True),
    ("tail", (28, 19), (-1.5, -1.5, 0), (3, 3, 7), (0, 11, 5.5), 1.7, False),
    ("leg_rf", (0, 32), (-1.5, 0, -1.5), (3, 7, 3), (-2, 17, -4), 0, False),
    ("leg_lf", (0, 32), (-1.5, 0, -1.5), (3, 7, 3), (2, 17, -4), 0, True),
    ("leg_rh", (0, 32), (-1.5, 0, -1.5), (3, 7, 3), (-2, 17, 4.5), 0, False),
    ("leg_lh", (0, 32), (-1.5, 0, -1.5), (3, 7, 3), (2, 17, 4.5), 0, True),
]


def preview(tex, yaw_deg, out, scale=14):
    yaw, pitch = math.radians(yaw_deg), math.radians(28)
    quads = []

    def world(part, p):
        (_, _, mn, size, pivot, xr, _) = part
        x, y, z = p
        cy, sy = math.cos(xr), math.sin(xr)
        y, z = y * cy - z * sy, y * sy + z * cy
        return x + pivot[0], y + pivot[1], z + pivot[2]

    def view(p):
        x, y, z = p
        x, z = x * math.cos(yaw) - z * math.sin(yaw), x * math.sin(yaw) + z * math.cos(yaw)
        y, z = y * math.cos(pitch) - z * math.sin(pitch), y * math.sin(pitch) + z * math.cos(pitch)
        return x, y, z

    for part in DOG_PARTS:
        name, (u, v), mn, (w, h, d), pivot, xr, mirror = part
        x0, y0, z0 = mn
        x1, y1, z1 = x0 + w, y0 + h, z0 + d
        faces = box_faces(u, v, w, h, d)
        # face -> (texture rect, corner function (s,t) in [0..1] -> local point); s along texture x, t along texture y
        defs = {
            "front": (faces["front"], lambda s, t: (x1 - s * w if not mirror else x0 + s * w, y0 + t * h, z0)),
            "back": (faces["back"], lambda s, t: (x0 + s * w if not mirror else x1 - s * w, y0 + t * h, z1)),
            "right": (faces["right"], lambda s, t: (x1 if not mirror else x0, y0 + t * h, z1 - s * d)),
            "left": (faces["left"], lambda s, t: (x0 if not mirror else x1, y0 + t * h, z0 + s * d)),
            "top": (faces["top"], lambda s, t: (x1 - s * w if not mirror else x0 + s * w, y0, z0 + t * d)),
            "bottom": (faces["bottom"], lambda s, t: (x1 - s * w if not mirror else x0 + s * w, y1, z0 + t * d)),
        }
        for k, ((fx, fy, fw, fh), fn) in defs.items():
            for j in range(fh):
                for i in range(fw):
                    c = tex.getpixel((fx + i, fy + j))
                    if c[3] == 0:
                        continue
                    pts = [view(world(part, fn((i + a) / fw, (j + b) / fh))) for a, b in ((0, 0), (1, 0), (1, 1), (0, 1))]
                    depth = sum(p[2] for p in pts) / 4
                    shade = {"top": 1.0, "front": 0.9, "back": 0.75, "right": 0.82, "left": 0.82, "bottom": 0.6}[k]
                    quads.append((depth, pts, tuple(int(ch * shade) for ch in c[:3])))
    img = Image.new("RGB", (420, 360), (122, 160, 190))
    dr = ImageDraw.Draw(img)
    for depth, pts, col in sorted(quads, key=lambda q: -q[0]):
        dr.polygon([(210 + p[0] * scale, 40 + p[1] * scale) for p in pts], fill=col)
    img.save(out)


def run():
    for sub in ("entity", "block", "item"):
        os.makedirs(os.path.join(ROOT, sub), exist_ok=True)
    d = dog()
    d.save(os.path.join(ROOT, "entity", "shepherd_dog.png"))
    net(False).save(os.path.join(ROOT, "block", "fishing_net.png"))
    net(True).save(os.path.join(ROOT, "block", "fishing_net_full.png"))
    net_item().save(os.path.join(ROOT, "item", "fishing_net.png"))
    dog_egg().save(os.path.join(ROOT, "item", "shepherd_dog_spawn_egg.png"))
    if len(sys.argv) > 1:
        out = sys.argv[1]
        preview(d, 35, os.path.join(out, "dog_a.png"))
        preview(d, 145, os.path.join(out, "dog_b.png"))
        preview(d, 90, os.path.join(out, "dog_c.png"))
        d.resize((512, 512), Image.NEAREST).save(os.path.join(out, "dog_tex.png"))
    print("R7 textures written")


if __name__ == "__main__":
    run()
