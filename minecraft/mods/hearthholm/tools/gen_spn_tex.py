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


def leaded_window():
    """Candlelit diamond lights between mortised oak rails, with a central mullion."""
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    amber = ["#793922", "#b15c25", "#df872c", "#f6b741", "#ffdb70", "#fff0a1", "#fff8cb"]
    # The rhombi are drawn on one sheet, then the frame casts a narrow shadow over their edges.
    for y in range(32):
        for x in range(32):
            u = x if x < 16 else 31 - x
            v = min(y, 31 - y)
            if u < 3 or v < 3 or u > 13:
                k = (0, 4, 2)[v] if v < 3 else (0, 4, 2)[u] if u < 3 else (3, 1)[u - 14]
                if (x > 15 or y > 28) and k:
                    k -= 1
                if (x, y) in ((1, 1), (1, 30), (30, 1), (30, 30)):
                    px[x, y] = rgb(GOLD[3])
                else:
                    px[x, y] = rgb(BEAM[k])
                continue
            a, b = (u + y - 2) % 10, (u - y - 4) % 10
            if not a or not b:
                # A patinated metal dot at every junction.
                col = "#ddaa5b" if not a and not b else "#58372c"
            else:
                edge = min(u - 3, 13 - u, v - 3)
                k = 3 + (y > 8) + (y > 14) - (y > 23)
                k -= (edge == 0) + (y == 3) + (a == 1 or b == 1)
                k += (a == 9 or b == 9)
                col = amber[min(6, max(0, k))]
            px[x, y] = rgb(col)
    return im


def window_box():
    """Warm oak staves with a brass-banded rim, rivets and blue enamel centre."""
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    oak = ["#321d16", "#4d2d19", "#663d22", "#8a542c", "#a36b36", "#cc8d48"]
    for y in range(32):
        for x in range(32):
            row = y % 8
            k = [1, 4, 3, 3, 2, 3, 2, 1][row]
            if (x * 7 + y * 11) % 19 < 3:
                k += 1
            if 18 <= y <= 21:
                k = [5, 3, 3, 0][y - 18]
            if y in (22, 26, 31):
                k = 0
            col = oak[k]
            if x in (3, 4, 5, 26, 27, 28) and y >= 18:
                col = GOLD[(0, 2, 1)[(x - 3) % 23]]
                if x in (4, 27) and y in (19, 24, 29):
                    col = GOLD[4]
            if y >= 22 and abs(x - 15) + abs(y - 26) <= 4:
                col = GOLD[3] if abs(x - 15) + abs(y - 26) in (0, 3) else ROYAL[1]
            px[x, y] = rgb(col)
    return im


def foliage():
    """Dappled leaf clusters, tiled so adjacent faces meet without a straight seam."""
    im = Image.new("RGBA", (32, 32))
    px = im.load()
    greens = ["#142d1b", "#23451c", "#376221", "#568526", "#7ca933", "#b3ce56"]
    rnd = random.Random(211)
    for y in range(32):
        for x in range(32):
            px[x, y] = rgb(greens[rnd.randrange(2)])
    for _ in range(98):
        u, v = rnd.randrange(32), rnd.randrange(32)
        direction, tone = rnd.choice((-1, 1)), rnd.randrange(1, 4)
        for j, row in enumerate(("  2", " 211", "110", "00")):
            for i, c in enumerate(row):
                if c != " ":
                    px[(u + direction * i) % 32, (v + j) % 32] = rgb(greens[tone + int(c)])
    return im


def blooms():
    """Golden centres and overlapping petal whorls on a leaf backing; four 16px motifs."""
    im = foliage()
    px = im.load()
    petals = [
        ["#6b1624", "#9f1928", "#da2535", "#f44847", "#ff9280"],
        ["#995236", "#d28d53", "#f1c789", "#ffe8bd", "#fffae0"],
        ["#7b1232", "#b81736", "#e72d45", "#fc5864", "#ffaaa2"],
        ["#98391c", "#c94d21", "#ef8629", "#ffbc39", "#ffe994"],
    ]
    pattern = [
        "     01110     ",
        "   013343310   ",
        "  13422213431  ",
        " 132134310231  ",
        " 3213200321230 ",
        "02213233113120 ",
        "031230**312210 ",
        "032121**202130 ",
        " 1320211121310 ",
        " 012312223120  ",
        "  01233312120  ",
        "   011122210   ",
        "     00000     ",
    ]
    for n, ramp in enumerate(petals):
        for y, row in enumerate(pattern):
            for x, c in enumerate(row):
                if c != " ":
                    u = (n % 2) * 16 + (15 - x if n == 2 else x)
                    v = (n // 2) * 16 + y + 1
                    px[u, v] = rgb(GOLD[4 if y == 6 else 2] if c == "*" else ramp[int(c)])
    return im


save(leaded_window(), "leaded_window")
save(window_box(), "royal_flower_box")
save(foliage(), "royal_foliage")
save(blooms(), "royal_blooms")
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
