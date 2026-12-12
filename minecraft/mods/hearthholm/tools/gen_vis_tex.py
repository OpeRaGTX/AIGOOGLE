#!/usr/bin/env python3
"""Wave VIS4: hand-drawn 32x32 masters of the most visible Hearthholm items (pixel-art-studio library).
Writes tools/tex32/<rel> (masters: hd_tex.py copies them instead of upscaling the 16x16 art) and the asset itself.
    python3 tools/gen_vis_tex.py [name ...]      then look at tools/tex32/_sheet.png"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", ".claude", "skills", "pixel-art-studio", "scripts"))
from pixelstudio import Sprite, ramp, mix
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT32 = os.path.join(HERE, "tex32")
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures")

OUTLINE = "#14121c"
STEEL = ["#2a3044", "#4a5570", "#7d8aa6", "#b9c4d8", "#eef3fb"]
GOLD = ["#5a3410", "#8f5a17", "#c88f2a", "#f0c24f", "#fff0a8"]
WOOD = ["#2e1a10", "#4f2e18", "#7a4a26", "#a26a3a", "#c99560"]
CRIMSON = ["#3a0d14", "#6e1622", "#a8242e", "#d8444a", "#f08a7a"]
NAVY = ["#141a33", "#22305a", "#344a86"]
VIOLET = ["#2a1240", "#4c1f74", "#7a34b0", "#a961e0", "#dcb2ff"]
BONE = ["#5b5246", "#8c8070", "#bfb4a0", "#e6dcc6", "#fffaf0"]
STONE = ["#2b2b33", "#46464f", "#6b6b74", "#9a9aa2", "#c9c9cf"]
SHARD = ["#2a2238", "#5a5272", "#9890b4", "#cfc8e6", "#f6f2ff"]
GRIP = ["#1c1a24", "#3a3846", "#5c5a6a", "#868494"]
EMBER = ["#5a1a08", "#a83a10", "#e86a1a", "#ffb03a", "#fff1a0"]


def thick_line(s, x0, y0, x1, y1, c, w=1):
    """A diagonal band: the line and its neighbours below-right (for width)."""
    for i in range(w):
        s.line(x0 + i, y0, x1 + i, y1, c)


def band(s, x0, y0, n, cols, step=(1, -1)):
    """A diagonal band of len(cols) pixels across, n long, rising to the right: cols[0] is the upper-left side."""
    for i in range(n):
        x, y = x0 + i * step[0], y0 + i * step[1]
        for j, c in enumerate(cols):
            if c is not None:
                s.px(x + j // 2 + j % 2, y + j // 2, c)


def samurai_blade():
    s = Sprite(32, 32)
    # blade (5 px across): dark spine, steel body, lit bevel, bright edge with a wavy hamon; a slight curve near the tip
    for i in range(19):
        x, y = 11 + i, 19 - i
        s.px(x - 1, y - 1, STEEL[1]); s.px(x, y - 1, STEEL[2]); s.px(x, y, STEEL[2]); s.px(x + 1, y, STEEL[3])
        s.px(x + 1, y + 1, STEEL[4] if (i // 2) % 3 else STEEL[3])
    for x, y, c in ((30, 0, STEEL[4]), (29, 0, STEEL[3]), (30, 1, STEEL[3]), (28, 1, STEEL[2])):
        s.px(x, y, c)
    for i in (3, 9, 15):
        s.px(11 + i, 18 - i, STEEL[3])   # glints on the spine side
    # habaki, gold collar
    s.polygon([(9, 19), (11, 17), (13, 19), (11, 21)], GOLD[3])
    s.px(10, 18, GOLD[4]); s.px(12, 20, GOLD[1])
    # tsuba: dark iron disc with a gold rim, lit top-left
    s.circle(9, 22, 4, GOLD[2], fill=True)
    s.circle(9, 22, 3, "#2c2c3a", fill=True)
    s.px(7, 20, GOLD[4]); s.px(6, 21, GOLD[3]); s.px(8, 20, GOLD[3])
    s.px(11, 24, "#151520"); s.px(9, 22, "#44445a")
    # tsuka: 3-px grip, crimson wrap crossing over pale ray skin in diamonds
    for i in range(7):
        x, y = 6 - i, 25 + i
        s.px(x, y, BONE[3]); s.px(x + 1, y, BONE[2]); s.px(x, y - 1, BONE[4])
        if i % 2 == 0:
            s.px(x, y, CRIMSON[2]); s.px(x + 1, y, CRIMSON[1]); s.px(x, y - 1, CRIMSON[3])
    # kashira (pommel cap)
    s.rect(0, 30, 1, 31, GOLD[2]); s.px(0, 30, GOLD[4]); s.px(1, 31, GOLD[0])
    s.outline(OUTLINE, where="outside")
    return s


def handle(s, x0, y0, n, wraps=(2,)):
    """A 3-px wooden haft rising to the right from (x0, y0), n long, lit on its upper side, with leather wraps."""
    for i in range(n):
        x, y = x0 + i, y0 - i
        s.px(x, y - 1, GRIP[3]); s.px(x, y, GRIP[2]); s.px(x + 1, y, GRIP[1])
        if i % 9 in wraps and i < n - 3:
            s.px(x, y - 1, VIOLET[3]); s.px(x, y, VIOLET[2]); s.px(x + 1, y, VIOLET[1])
    s.px(x0, y0 + 1, GRIP[1]); s.px(x0 - 1, y0, GRIP[2])


def crystal(s, pts, light_bias=0.0):
    """A violet shard shape: base fill, a lit top-left half, a dark lower-right rim and a few bright facet glints."""
    s.polygon(pts, SHARD[2])
    xs = [p[0] for p in pts]; ys = [p[1] for p in pts]
    cx, cy = sum(xs) / len(xs), sum(ys) / len(ys)
    for y in range(min(ys), max(ys) + 1):
        for x in range(min(xs), max(xs) + 1):
            c = s.get(x, y)
            if not c or c[3] == 0:
                continue
            d = (x - cx) + (y - cy) + light_bias
            if d < -3: s.px(x, y, SHARD[3])
            elif d > 3: s.px(x, y, SHARD[1])
            up, lf = s.get(x, y - 1), s.get(x - 1, y)
            if not up or up[3] == 0 or not lf or lf[3] == 0:
                s.px(x, y, VIOLET[3])          # the shard's violet glow along the lit edges
            nb = s.get(x + 1, y + 1)
            if not nb or nb[3] == 0:
                s.px(x, y, VIOLET[1])
    for x, y in pts[:2]:
        s.px(x, y, SHARD[4])


def shard_sword():
    s = Sprite(32, 32)
    for i in range(18):   # lilac-steel blade, 6 px across: violet lit edge, bright ridge, shaded far side
        x, y = 12 + i, 19 - i
        s.px(x - 1, y - 2, VIOLET[3]); s.px(x - 1, y - 1, SHARD[3]); s.px(x, y - 1, SHARD[4] if i % 5 == 2 else SHARD[3])
        s.px(x, y, SHARD[2]); s.px(x + 1, y, SHARD[2]); s.px(x + 1, y + 1, SHARD[1])
    s.px(30, 0, SHARD[4]); s.px(29, 0, VIOLET[3]); s.px(30, 1, SHARD[2])
    for i in range(8):   # crossguard: violet crystal bar with steel ends
        s.px(7 + i, 14 + i, VIOLET[3] if i < 4 else VIOLET[2]); s.px(8 + i, 14 + i, VIOLET[1])
    for x, y in ((7, 14), (14, 21)):
        s.px(x, y, SHARD[4])
    handle(s, 4, 25, 7, wraps=(1, 4))
    s.circle(2, 28, 2, VIOLET[2], fill=True); s.px(1, 27, VIOLET[4]); s.px(3, 29, VIOLET[0])
    s.outline(OUTLINE, where="outside")
    return s


def shard_pickaxe():
    s = Sprite(32, 32)
    handle(s, 3, 28, 19)
    head = [(4, 9), (8, 5), (13, 3), (18, 3), (22, 5), (26, 9), (28, 13), (29, 18), (27, 18), (25, 13), (22, 10), (18, 8), (13, 8), (9, 9), (6, 11)]
    crystal(s, head)
    s.rect(19, 9, 22, 12, STEEL[2]); s.px(19, 9, STEEL[4]); s.px(22, 12, STEEL[0])   # steel socket over the haft top
    s.outline(OUTLINE, where="outside")
    return s


def shard_axe():
    s = Sprite(32, 32)
    handle(s, 3, 28, 22)
    # a bearded axe head: wide crescent edge on the left of the haft top, a short spike behind it
    crystal(s, [(8, 6), (12, 2), (17, 3), (20, 7), (19, 11), (22, 14), (18, 18), (13, 18), (8, 14), (6, 10)])
    s.polygon([(23, 6), (27, 4), (26, 8)], SHARD[2]); s.px(24, 6, SHARD[3])
    s.rect(19, 8, 23, 11, GRIP[2]); s.px(19, 8, GRIP[3]); s.px(23, 11, GRIP[0])
    s.outline(OUTLINE, where="outside")
    return s


def shard_shovel():
    s = Sprite(32, 32)
    handle(s, 3, 28, 17)
    crystal(s, [(19, 9), (24, 3), (28, 2), (30, 4), (29, 8), (23, 13)])
    s.rect(17, 11, 20, 14, STEEL[2]); s.px(17, 11, STEEL[4]); s.px(20, 14, STEEL[0])
    s.outline(OUTLINE, where="outside")
    return s


def shard_hoe():
    s = Sprite(32, 32)
    handle(s, 3, 28, 21)
    crystal(s, [(12, 6), (16, 3), (24, 3), (25, 6), (21, 8), (14, 10)])
    s.rect(21, 4, 24, 8, STEEL[2]); s.px(21, 4, STEEL[4]); s.px(24, 8, STEEL[0])
    s.outline(OUTLINE, where="outside")
    return s


ITEMS = {"item/samurai_blade.png": samurai_blade}
# shard_* drafts are kept as functions but not used: the HD pass of the bold 16x16 art reads better in the inventory


def main(names):
    os.makedirs(os.path.join(OUT32, "item"), exist_ok=True)
    todo = {k: v for k, v in ITEMS.items() if not names or any(n in k for n in names)}
    tiles = []
    for rel, fn in todo.items():
        s = fn()
        path32 = os.path.join(OUT32, rel)
        os.makedirs(os.path.dirname(path32), exist_ok=True)
        s.save_png(path32)
        Image.open(path32).save(os.path.join(ASSETS, rel))
        tiles.append(path32)
    # contact sheet: each master at 6x next to its old 16x16 art at 12x
    Z = 6
    sheet = Image.new("RGBA", (len(tiles) * (32 * Z + 12) + 12, 2 * 32 * Z + 36), (34, 38, 46, 255))
    for i, p in enumerate(tiles):
        rel = os.path.relpath(p, OUT32)
        old = os.path.join(HERE, "tex16", rel)
        if os.path.exists(old):
            o = Image.open(old).convert("RGBA").resize((32 * Z, 32 * Z), Image.NEAREST)
            sheet.paste(o, (12 + i * (32 * Z + 12), 12), o)
        n = Image.open(p).convert("RGBA").resize((32 * Z, 32 * Z), Image.NEAREST)
        sheet.paste(n, (12 + i * (32 * Z + 12), 24 + 32 * Z), n)
    sheet.save(os.path.join(OUT32, "_sheet.png"))
    print("drew", len(tiles))


if __name__ == "__main__":
    main(sys.argv[1:])
