#!/usr/bin/env python3
"""SPN1: 32px textures of the royal capital's blocks - roof tiles, plaster and timber, awnings, tapestry, race flag.
Light from the top left, hue-shifted ramps, no semitransparent pixels."""
import math
import random
from pathlib import Path
from PIL import Image

root = Path(__file__).resolve().parent
assets = root.parent / "src/main/resources/assets/hearthholm/textures/block"

ROYAL = ["#101a4a", "#1a2d75", "#24409e", "#3159c2", "#5582df", "#9cbcf2"]
SLATE = ["#1b1d26", "#2b2f3b", "#3c4150", "#535a6b", "#717a8c", "#a3abba"]
PLASTER = ["#c9bea6", "#d9cfb8", "#e6dec9", "#efe9d8", "#f7f3e8"]
BEAM = ["#24160b", "#38240f", "#4b3218", "#5f4223", "#77562f"]
GOLD = ["#5c3d0c", "#8c6214", "#c4921f", "#ecbf3c", "#ffe38a"]
BLUE_CLOTH = ["#16285e", "#1e3a8f", "#2a4fb3", "#3f68cf"]
WHITE_CLOTH = ["#b9bfcc", "#d6dbe4", "#eceff4", "#ffffff"]
GOLD_CLOTH = ["#9a6410", "#c98b16", "#e8b02c", "#f8d35e"]


def rgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4)) + (255,)


def save(im, name):
    for out in (assets, root / "tex32/block"):
        out.mkdir(parents=True, exist_ok=True)
        im.save(out / f"{name}.png")


def tiles(ramp, seed):
    """Overlapping shingles in staggered rows: a dark gap, a shadow band under the row above, a lit lip at the bottom."""
    rnd = random.Random(seed)
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    for r in range(4):
        y0 = r * 8
        off = 4 if r % 2 else 0
        for c in range(-1, 5):
            x0 = c * 8 + off
            tone = rnd.choice((0, 0, 0, 1, -1))   # a few tiles a shade lighter or darker
            for dy in range(8):
                for dx in range(8):
                    x = (x0 + dx) % 32
                    y = y0 + dy
                    if dx == 0:
                        k = 0                       # the vertical gap between two tiles
                    elif dy == 0:
                        k = 0
                    elif dy <= 2:
                        k = 1                       # shadow of the row above
                    elif dy == 7:
                        k = 4 if dx in (1, 2) else 3   # the lit lip, brightest on the left
                        if dx == 7: k = 2
                    else:
                        k = 2 if dx < 6 else 1      # the body; the right edge turns away from the light
                        if dx == 1 and dy == 3: k = 3
                    k = max(0, min(len(ramp) - 2, k + (tone if k not in (0,) else 0)))
                    if dy == 7 and dx == 1 and rnd.random() < 0.5:
                        k = len(ramp) - 1           # a glint on some lips
                    px[x, y] = rgb(ramp[k])
            if dy == 7:
                pass
    # rounded bottom corners of each tile: the gap shows through
    for r in range(4):
        y = r * 8 + 7
        off = 4 if r % 2 else 0
        for c in range(-1, 5):
            px[(c * 8 + off + 7) % 32, y] = rgb(ramp[1])
    return im


def plaster(seed=7):
    rnd = random.Random(seed)
    im = Image.new("RGBA", (32, 32), rgb(PLASTER[2]))
    px = im.load()
    for y in range(32):
        for x in range(32):
            v = rnd.random()
            if v < 0.10: px[x, y] = rgb(PLASTER[1])
            elif v < 0.16: px[x, y] = rgb(PLASTER[3])
            elif v < 0.18: px[x, y] = rgb(PLASTER[0])
    # soft trowel strokes: short lighter streaks
    for _ in range(6):
        x, y = rnd.randrange(32), rnd.randrange(32)
        for i in range(rnd.randint(3, 6)):
            px[(x + i) % 32, y] = rgb(PLASTER[3])
    return im


def beam_line(im, a, b, width=4):
    """A wooden beam from a to b (pixel centres), with an outline, a lit upper edge and grain."""
    px = im.load()
    ax, ay = a
    bx, by = b
    length = math.hypot(bx - ax, by - ay)
    nx, ny = -(by - ay) / length, (bx - ax) / length   # normal
    half = width / 2
    for y in range(32):
        for x in range(32):
            cx, cy = x + 0.5, y + 0.5
            t = ((cx - ax) * (bx - ax) + (cy - ay) * (by - ay)) / (length * length)
            # the beam repeats every 32 px so that a wall of these blocks shows unbroken beams
            d = min(((cx + ox - ax) * nx + (cy - ay) * ny for ox in (-32, 0, 32)), key=abs)
            if abs(d) > half + 0.6:
                continue
            if abs(d) > half - 0.4:
                col = BEAM[0]                         # outline
            else:
                s = (d + half) / width                # 0 .. 1 across the beam
                lit = s < 0.3 if ny < 0 else s > 0.7  # the side facing up-left catches the light
                col = BEAM[3] if lit else BEAM[2]
                if int(t * length) % 7 == 3 and abs(d) < half - 1:
                    col = BEAM[1]                     # grain
            px[x, y] = rgb(col)


def timber(kind):
    im = plaster(11 if kind == "cross" else 12)
    if kind in ("cross", "left"):
        beam_line(im, (0, 32), (32, 0))
    if kind in ("cross", "right"):
        beam_line(im, (0, 0), (32, 32))
    if kind == "cross":   # an iron peg where the beams cross
        px = im.load()
        for (x, y), c in {(15, 15): "#5b5f66", (16, 15): "#8a9099", (15, 16): "#3b3e44", (16, 16): "#5b5f66"}.items():
            px[x, y] = rgb(c)
    return im


def awning(main):
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    for y in range(32):
        for x in range(32):
            stripe = (x // 4) % 2
            ramp = main if stripe == 0 else WHITE_CLOTH
            k = 2
            if x % 4 == 3: k = 1              # the fold shadow on the right edge of each stripe
            if x % 4 == 0: k = 3 if stripe else 2
            if y in (15, 16): k = max(0, k - 1)   # a stitched seam across the middle
            if y == 0: k = min(3, k + 1)          # the top edge catches the light
            px[x, y] = rgb(ramp[k])
    for x in range(0, 32, 2):                     # stitches on the seam
        px[x, 15] = rgb(main[0] if (x // 4) % 2 == 0 else WHITE_CLOTH[0])
    return im


LILY = [
    ".......#.......",
    "......###......",
    "......###......",
    ".....#####.....",
    ".....#####.....",
    ".##..#####..##.",
    "####.#####.####",
    "##.##.###.##.##",
    "#...#.###.#...#",
    "#....#####....#",
    ".....#####.....",
    "..###########..",
    "..###########..",
    ".....#####.....",
    "....###.###....",
    "...###...###...",
    "..##.......##..",
]


def tapestry():
    w, h = 32, 64
    im = Image.new("RGBA", (w, h))
    px = im.load()
    rnd = random.Random(5)
    notch = lambda x: 6 - abs(x - 15.5) * 6 / 16    # the swallowtail: the cloth ends in a shallow V
    for y in range(h):
        for x in range(w):
            if y >= h - 7 and (h - 1 - y) < notch(x):
                continue
            k = 1
            if (x + y) % 6 == 0 and (x // 3 + y // 3) % 2 == 0: k = 2   # a faint damask diamond weave
            if rnd.random() < 0.05: k = 0
            px[x, y] = rgb(BLUE_CLOTH[k])
    # gold border inside the edge, following the swallowtail at the bottom
    for y in range(h):
        for x in range(w):
            if px[x, y][3] == 0:
                continue
            edge = x in (0, w - 1)
            border = x in (2, w - 3) and 3 <= y < h - 9
            top = y in (3,) and 2 <= x <= w - 3
            if edge:
                px[x, y] = rgb(BLUE_CLOTH[0])
            elif border or top:
                px[x, y] = rgb(GOLD[3] if (x <= 2 or y == 3) else GOLD[2])
    # bottom fringe: gold along the V
    for x in range(w):
        for y in range(h - 1, 0, -1):
            if px[x, y][3]:
                px[x, y] = rgb(GOLD[2] if x % 2 else GOLD[3])
                px[x, y - 1] = rgb(GOLD[1])
                break
    # the lily, centred, with a dark outline and light from the top left
    lw, lh = len(LILY[0]), len(LILY)
    ox, oy = (w - lw) // 2, 14
    mask = {(ox + i, oy + j) for j, row in enumerate(LILY) for i, ch in enumerate(row) if ch == "#"}
    for (x, y) in mask:
        up = (x, y - 1) not in mask
        left = (x - 1, y) not in mask
        right = (x + 1, y) not in mask
        down = (x, y + 1) not in mask
        k = 3
        if up or left: k = 4
        elif right or down: k = 2
        px[x, y] = rgb(GOLD[k])
    for (x, y) in mask:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            q = (x + dx, y + dy)
            if q not in mask and 0 <= q[0] < w and px[q][3]:
                px[q] = rgb(GOLD[0])
    # two small crowns of dots above and a star below
    for x in (9, 22):
        px[x, 9] = rgb(GOLD[3]); px[x, 10] = rgb(GOLD[2])
    return im


def rod():
    im = Image.new("RGBA", (32, 32), rgb(BEAM[2]))
    px = im.load()
    for y in range(32):
        for x in range(32):
            k = 3 if y % 4 == 0 else 2 if y % 4 in (1, 2) else 1
            col = BEAM[k]
            if x < 4 or x > 27:
                col = GOLD[[2, 4, 3, 1][y % 4]]
            px[x, y] = rgb(col)
    return im


def race_flag():
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    for y in range(32):
        for x in range(32):
            wave = int(round(math.sin(x / 32 * math.pi * 2) * 1.2))
            yy = y - wave
            check = ((x // 4) + (yy // 4)) % 2
            shade = math.cos(x / 32 * math.pi * 2)       # troughs of the wave are darker
            if check:
                col = "#f2f2ee" if shade > 0.3 else "#d6d6d0" if shade > -0.5 else "#b8b8b2"
            else:
                col = "#2a2a30" if shade > 0.3 else "#1d1d22" if shade > -0.5 else "#141418"
            px[x, y] = rgb(col)
    for y in range(32):
        px[0, y] = rgb("#8a8a84")
    return im


save(tiles(ROYAL, 3), "royal_tiles")
save(tiles(SLATE, 4), "slate_tiles")
save(plaster(), "plaster")
save(timber("cross"), "timber_cross")
save(timber("left"), "timber_brace_left")
save(timber("right"), "timber_brace_right")
save(awning(BLUE_CLOTH), "blue_awning")
save(awning(GOLD_CLOTH), "gold_awning")
save(tapestry(), "royal_tapestry")
save(rod(), "royal_tapestry_rod")
save(race_flag(), "race_flag")
print("spn textures written")
