#!/usr/bin/env python3
"""Wave B2: the theatre blueprint. Run from the mod folder: python tools/gen_b2_blueprints.py [--no-save]
Appends "theatre" to blueprints/index.json (append only: construction stakes store an index). Same authoring frame and helpers
as gen_n5_blueprints.py (x west->east, z from the front row backwards, layer 0 = floor, layer 1 = stake level).

13 x 16: the door in the north wall, three rows of chairs facing the stage (south), a red aisle carpet, a raised stage at the
back (full spruce planks one block up, slab steps at both ends), velvet curtains: side drapes and a valance with a gold fringe,
the costume trunk backstage in the middle (its front to the audience), crates and barrels, footlight lanterns, hanging lamps."""
import json
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_n5_blueprints as N5
from gen_h2_blueprints import st, slab, hh, Style, build_house, LANTERN_UP, LANTERN_DOWN, D


def curtain(bottom):
    return hh("theatre_curtain", facing="north", bottom="true" if bottom else "false")


def theatre():
    s = Style(plinth="stone_bricks", floor="dark_oak_planks", wall="red_terracotta", corner="dark_oak", beam="dark_oak", post="dark_oak",
              roof="dark_oak", roof_block="dark_oak_planks")
    g, F, perim, inner = build_house([(1, 1, 11, 14, "z")], 13, 16, s, 6, yw=5,
                                     windows=[(1, 4, (2, 3)), (1, 7, (2, 3)), (11, 4, (2, 3)), (11, 7, (2, 3))], chimney=None, ceiling=False)
    # the stage: rows z 10..13, one block up, slab steps at both front corners
    for x in range(2, 11):
        for z in range(10, 14):
            g.set(x, 1, z, st("spruce_planks"))
    for x in (2, 10):
        g.set(x, 1, 9, slab("spruce"))
    # curtains: side drapes (2 high) and a valance over the stage front, its fringe at the bottom of every column
    for x in (2, 3, 9, 10):
        g.set(x, 2, 10, curtain(True))
        g.set(x, 3, 10, curtain(False))
        g.set(x, 4, 10, curtain(False))
    for x in range(4, 9):
        g.set(x, 4, 10, curtain(True))
    # backstage: the costume trunk facing the audience, props, footlights
    g.set(6, 2, 13, hh("costume_trunk", facing="north"))
    g.set(4, 2, 13, hh("crate"))
    g.set(8, 2, 13, st("barrel", facing="up"))
    g.set(3, 2, 13, LANTERN_UP)
    g.set(9, 2, 13, LANTERN_UP)
    # the hall: an aisle carpet, three rows of chairs either side, all facing the stage
    for z in range(2, 9):
        g.furn(6, 1, z, st("red_carpet"))
    for z in (3, 5, 7):
        for x in (2, 3, 4, 8, 9, 10):
            g.furn(x, 1, z, hh("chair", facing="south"))
    N5.ties(g, (4, 8), 5, 2, 9)
    for (x, z) in ((4, 3), (8, 3), (4, 7), (8, 7)):
        g.set(x, 4, z, LANTERN_DOWN)
    g.set(6, 6, 1, st("dark_oak_fence"))
    return N5.finish("theatre", g, (6, 1, 4), {"costume_trunk": 1, "chair": 18, "theatre_curtain": 10})


def main():
    theatre()
    if "--no-save" in sys.argv[1:]:
        return
    N5.OUT["theatre"].save("theatre")
    idx = os.path.join(D, "index.json")
    data = json.load(open(idx, encoding="utf-8"))
    if "theatre" not in data["blueprints"]:
        data["blueprints"].append("theatre")
    with open(idx, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)
        f.write("\n")
    print("index:", len(data["blueprints"]), "blueprints")


if __name__ == "__main__":
    main()
