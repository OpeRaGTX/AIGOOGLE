#!/usr/bin/env python3
"""Waves WAR1-WAR3: hand-drawn 32x32 masters for the player raids (pixel-art-studio library).
war_table_top (campaign map on parchment in a brass frame), war_table_side (walnut with brass bands),
war_tokens (army pawns and the flag, UV atlas for the table model), town_ledger (the Chronicle of Towns), campaign_banner (WAR2).
Writes tools/tex32/<rel> (masters, hd_tex.py copies them) and the asset. Look at tools/tex32/_war_sheet.png.
    python3 tools/gen_war_tex.py"""
import os, sys
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "..", "..", ".claude", "skills", "pixel-art-studio", "scripts"))
from pixelstudio import Sprite
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT32 = os.path.join(HERE, "tex32")
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures")

PARCH = ["#6b4f2e", "#9c7a4a", "#c9a76c", "#e3c98f", "#f4e3b5"]
GRASS = ["#3e5a2a", "#5a7a36", "#7d9a48"]
WATER = ["#23466e", "#346aa0", "#5b96c8", "#9cc6e6"]
WALNUT = ["#1e120b", "#33200f", "#4d3018", "#6b4424", "#8a5c33"]
BRASS = ["#4a3010", "#7a5418", "#b8862c", "#e8bc4a", "#fff0a0"]
CRIMSON = ["#3a0d14", "#6e1622", "#a8242e", "#d8444a", "#f08a7a"]
TEAL = ["#0f2e36", "#1d5560", "#2f8a94", "#5cc0c4", "#a8ecea"]
LEATHER = ["#20140e", "#3a2316", "#5a3622", "#7c4d30", "#9c6a44"]
INK = "#2b1d14"


def save(s, rel):
    for root in (OUT32, ASSETS):
        p = os.path.join(root, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        s.save_png(p)


def war_table_top():
    s = Sprite(32, 32)
    s.rect(0, 0, 31, 31, PARCH[3])
    s.noise(0, 0, 31, 31, PARCH[4], density=0.10, seed=5)
    s.noise(2, 2, 29, 29, PARCH[2], density=0.05, seed=7)
    for x, y in [(4, 20), (5, 21), (26, 6), (27, 7), (25, 12)]:   # old stains
        s.px(x, y, PARCH[2])
    # land masses: two green regions with darker coasts
    s.polygon([(3, 4), (12, 3), (15, 8), (13, 14), (6, 15), (3, 11)], GRASS[1])
    s.polygon([(18, 17), (27, 16), (29, 23), (25, 28), (17, 27), (16, 21)], GRASS[1])
    s.dither(3, 3, 15, 15, GRASS[1], GRASS[2], mix=0.3, only=GRASS[1])
    s.dither(16, 16, 29, 28, GRASS[1], GRASS[2], mix=0.3, only=GRASS[1])
    for x, y in [(5, 6), (8, 5), (10, 9), (21, 19), (24, 22), (20, 24)]:   # little forests
        s.px(x, y, GRASS[0]); s.px(x + 1, y, GRASS[0]); s.px(x, y - 1, GRASS[2])
    # the river from top right to bottom left
    pts = [(29, 3), (25, 6), (22, 10), (19, 12), (15, 17), (11, 21), (7, 26), (3, 29)]
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        s.line(x0, y0, x1, y1, WATER[1])
        s.line(x0 + 1, y0, x1 + 1, y1, WATER[2])
    for x, y in pts[1:-1:2]:
        s.px(x + 1, y - 1, WATER[3])
    # dotted road between the towns
    for i, (x, y) in enumerate([(10, 12), (12, 13), (14, 14), (16, 15), (18, 16), (20, 18)]):
        s.px(x, y, INK if i % 2 == 0 else PARCH[1])
    # home town (gold keep) and the target (crimson keep)
    def keep(x, y, c):
        s.rect(x, y, x + 3, y + 3, c[2]); s.rect(x, y - 1, x, y - 1, c[2]); s.rect(x + 3, y - 1, x + 3, y - 1, c[2])
        s.px(x + 1, y + 2, c[0]); s.px(x + 2, y + 2, c[0]); s.px(x + 1, y + 3, c[0]); s.px(x + 2, y + 3, c[0])
        s.line(x, y, x + 3, y, c[3]); s.px(x, y - 1, c[4])
        s.line(x - 1, y + 4, x + 4, y + 4, c[0])
    keep(6, 9, BRASS)
    keep(22, 21, CRIMSON)
    # red campaign arrow
    for x, y in [(12, 10), (13, 10), (14, 11), (15, 11), (16, 12), (17, 13), (18, 14)]:
        s.px(x, y, CRIMSON[2]); s.px(x, y + 1, CRIMSON[1])
    s.px(19, 15, CRIMSON[3]); s.px(18, 15, CRIMSON[2]); s.px(19, 14, CRIMSON[2]); s.px(17, 15, CRIMSON[1]); s.px(19, 13, CRIMSON[1])
    # compass rose bottom left
    cx, cy = 7, 24
    s.line(cx, cy - 3, cx, cy + 3, INK); s.line(cx - 3, cy, cx + 3, cy, INK)
    s.px(cx, cy - 3, CRIMSON[3]); s.px(cx, cy, BRASS[3])
    # brass frame with corner studs
    s.rect(0, 0, 31, 31, BRASS[2], fill=False)
    s.line(1, 1, 30, 1, BRASS[3]); s.line(1, 1, 1, 30, BRASS[3])
    s.line(1, 30, 30, 30, BRASS[1]); s.line(30, 1, 30, 30, BRASS[1])
    s.rect(2, 2, 29, 29, PARCH[1], fill=False)
    for x, y in [(1, 1), (29, 1), (1, 29), (29, 29)]:
        s.rect(x, y, x + 1, y + 1, BRASS[4]); s.px(x + 1, y + 1, BRASS[1])
    return s


def war_table_side():
    s = Sprite(32, 32)
    s.rect(0, 0, 31, 31, WALNUT[2])
    for y in range(0, 32, 8):   # planks
        s.line(0, y, 31, y, WALNUT[0])
        s.line(0, y + 1, 31, y + 1, WALNUT[3])
    s.noise(0, 0, 31, 31, WALNUT[1], density=0.12, seed=3)
    s.noise(0, 0, 31, 31, WALNUT[3], density=0.06, seed=11)
    for y0 in (3, 11, 19, 27):   # grain streaks
        s.line(3, y0 + 1, 12, y0 + 1, WALNUT[1]); s.line(17, y0 + 2, 28, y0 + 2, WALNUT[1])
        s.px(13, y0 + 1, WALNUT[4]); s.px(29, y0 + 2, WALNUT[4])
    # brass edge band on the top quarter (the table rim) with rivets
    s.rect(0, 0, 31, 3, BRASS[2]); s.line(0, 0, 31, 0, BRASS[3]); s.line(0, 3, 31, 3, BRASS[0])
    for x in range(2, 32, 6):
        s.px(x, 1, BRASS[4]); s.px(x, 2, BRASS[1])
    # crimson apron cloth hanging in the middle with a gold trim
    s.rect(9, 4, 22, 12, CRIMSON[2]); s.line(9, 4, 22, 4, CRIMSON[3])
    s.line(9, 4, 9, 12, CRIMSON[1]); s.line(22, 4, 22, 12, CRIMSON[1])
    s.polygon([(9, 12), (22, 12), (15, 16), (16, 16)], CRIMSON[2])
    s.line(9, 12, 15, 15, BRASS[3]); s.line(22, 12, 16, 15, BRASS[3])
    s.rect(14, 6, 17, 9, BRASS[3]); s.px(15, 7, CRIMSON[0]); s.px(16, 7, CRIMSON[0]); s.px(15, 8, BRASS[1])
    # corner bands
    for x in (0, 30):
        s.rect(x, 4, x + 1, 31, BRASS[1]); s.line(x, 4, x, 31, BRASS[2])
    return s


def war_tokens():
    """UV atlas: (0..7,0..7) red pawn, (8..15,0..7) teal pawn, (16..23,0..7) gold pawn,
    (0..15,8..15) red flag cloth, (16..17,8..23) flag pole, (0..15,16..31) parchment scroll."""
    s = Sprite(32, 32)
    for x0, c in ((0, CRIMSON), (8, TEAL), (16, BRASS)):
        s.rect(x0, 0, x0 + 7, 7, c[2])
        s.line(x0, 0, x0 + 7, 0, c[4]); s.line(x0, 0, x0, 7, c[3])
        s.line(x0, 7, x0 + 7, 7, c[0]); s.line(x0 + 7, 0, x0 + 7, 7, c[1])
        s.px(x0 + 2, 2, c[4]); s.px(x0 + 3, 3, c[3])
    # red banner with a gold sword
    s.rect(0, 8, 15, 15, CRIMSON[2])
    s.line(0, 8, 15, 8, CRIMSON[3]); s.line(0, 15, 15, 15, CRIMSON[1])
    for x in range(0, 16, 3): s.px(x, 15, CRIMSON[0])
    s.line(5, 13, 10, 10, BRASS[3]); s.px(10, 10, BRASS[4]); s.px(6, 11, BRASS[2]); s.px(4, 12, BRASS[2]); s.px(7, 13, BRASS[1])
    s.rect(16, 8, 17, 23, WALNUT[3]); s.line(16, 8, 16, 23, WALNUT[4]); s.rect(16, 8, 17, 9, BRASS[3])
    s.rect(0, 16, 15, 31, PARCH[3]); s.noise(0, 16, 15, 31, PARCH[4], density=0.12, seed=9)
    for y in range(19, 30, 3): s.line(2, y, 12, y, PARCH[1])
    s.rect(18, 24, 31, 31, WALNUT[2])
    return s


def town_ledger():
    s = Sprite(32, 32)
    # book seen at a slight angle: pages block on the right, thick leather cover, gold corners
    s.polygon([(7, 4), (25, 3), (27, 27), (9, 29)], LEATHER[2])
    s.polygon([(25, 3), (28, 5), (29, 27), (27, 27)], PARCH[3])          # page edges
    for y in range(6, 27, 2): s.px(28, y, PARCH[1])
    s.line(7, 4, 9, 29, LEATHER[0]); s.line(8, 4, 10, 29, LEATHER[1])    # spine
    s.line(11, 4, 12, 28, LEATHER[1])
    s.dither(12, 5, 24, 27, LEATHER[2], LEATHER[3], mix=0.18, only=LEATHER[2])
    s.line(9, 4, 25, 3, LEATHER[4])                                      # lit top edge
    s.line(9, 29, 27, 27, LEATHER[0])
    # gold frame on the cover
    s.line(14, 7, 23, 6, BRASS[3]); s.line(14, 25, 24, 24, BRASS[2]); s.line(14, 7, 14, 25, BRASS[2]); s.line(23, 6, 24, 24, BRASS[1])
    # emblem: a keep with a crimson banner over a laurel
    s.rect(16, 13, 21, 19, BRASS[2]); s.line(16, 13, 21, 13, BRASS[4])
    for x in (16, 18, 20): s.px(x, 12, BRASS[3])
    s.rect(18, 17, 19, 19, LEATHER[0]); s.px(17, 15, LEATHER[1]); s.px(20, 15, LEATHER[1])
    s.line(19, 8, 19, 12, BRASS[3]); s.rect(20, 8, 22, 10, CRIMSON[3]); s.px(22, 10, CRIMSON[1])
    s.line(15, 21, 18, 22, "#5f8a3a"); s.line(22, 21, 19, 22, "#5f8a3a"); s.px(15, 20, "#8fbf5a"); s.px(22, 20, "#8fbf5a")
    # corners and a red ribbon bookmark
    for x, y in [(9, 4), (24, 3), (10, 28), (26, 26)]:
        s.rect(x, y, x + 1, y + 1, BRASS[3]); s.px(x, y, BRASS[4])
    s.line(21, 28, 21, 31, CRIMSON[2]); s.line(22, 28, 22, 30, CRIMSON[3]); s.px(21, 31, CRIMSON[1])
    s.outline(LEATHER[0], where="outside")
    return s


def campaign_banner():
    s = Sprite(32, 32)
    # a crimson war banner on a walnut pole: crossbar, swallowtail, gold keep emblem, brass finial and butt cap
    s.line(8, 30, 8, 3, WALNUT[2]); s.line(9, 30, 9, 3, WALNUT[3]); s.line(10, 29, 10, 4, WALNUT[1])
    for y in range(6, 30, 5): s.px(9, y, WALNUT[4])                    # grain glints
    s.rect(8, 1, 10, 2, BRASS[2]); s.px(9, 0, BRASS[3]); s.px(8, 1, BRASS[3]); s.px(9, 1, BRASS[4])   # finial
    s.rect(8, 29, 10, 31, BRASS[1]); s.px(8, 29, BRASS[3])            # butt cap
    s.line(10, 4, 27, 4, WALNUT[2]); s.line(10, 5, 27, 5, WALNUT[1])  # crossbar
    s.px(27, 3, BRASS[3]); s.px(28, 4, BRASS[2]); s.px(27, 6, BRASS[1])
    # cloth: hangs from the crossbar, gently rippled, with a swallowtail notch
    cloth = [(11, 6), (26, 6), (26, 25), (22, 22), (18, 26), (15, 23), (11, 25)]
    s.polygon(cloth, CRIMSON[2])
    for x in range(11, 27):                                           # vertical folds: light, base, shadow
        k = (x - 11) % 5
        col = CRIMSON[3] if k == 1 else CRIMSON[1] if k == 4 else None
        if col: s.line(x, 7, x, 25, col, only=CRIMSON[2])
    s.line(11, 6, 26, 6, CRIMSON[4])                                  # sun on the top hem
    s.line(11, 7, 11, 24, CRIMSON[1])
    # gold border just inside the hem
    s.line(12, 8, 25, 8, BRASS[3]); s.line(12, 8, 12, 22, BRASS[2]); s.line(25, 8, 25, 22, BRASS[1])
    # emblem: a gold keep with three merlons and a dark gate, a white star above
    s.rect(15, 13, 22, 19, BRASS[2]); s.line(15, 13, 22, 13, BRASS[4]); s.line(22, 14, 22, 19, BRASS[1])
    for x in (15, 18, 21): s.rect(x, 11, x + 1, 12, BRASS[3])
    s.rect(18, 16, 19, 19, CRIMSON[0]); s.px(17, 17, CRIMSON[1]); s.px(20, 17, CRIMSON[1]); s.line(15, 16, 16, 16, BRASS[1]); s.line(21, 16, 22, 16, BRASS[1])
    s.px(18, 9, "#fff8e0"); s.px(17, 10, BRASS[4]); s.px(19, 10, BRASS[4]); s.px(18, 10, "#fff8e0")
    # tassels on the tips
    s.px(11, 26, BRASS[3]); s.px(18, 27, BRASS[3]); s.px(26, 26, BRASS[3])
    s.outline(CRIMSON[0], where="outside")
    return s


if __name__ == "__main__":
    out = []
    for rel, fn in (("block/war_table_top.png", war_table_top), ("block/war_table_side.png", war_table_side),
                    ("block/war_tokens.png", war_tokens), ("item/town_ledger.png", town_ledger),
                    ("item/campaign_banner.png", campaign_banner)):
        s = fn()
        save(s, rel)
        out.append(Image.open(os.path.join(OUT32, rel)).convert("RGBA").resize((256, 256), Image.NEAREST))
    sheet = Image.new("RGBA", (256 * len(out) + 8 * (len(out) - 1), 256), (40, 44, 52, 255))
    for i, im in enumerate(out):
        sheet.alpha_composite(im, (i * 264, 0))
    sheet.save(os.path.join(OUT32, "_war_sheet.png"))
    print("ok", len(out))
