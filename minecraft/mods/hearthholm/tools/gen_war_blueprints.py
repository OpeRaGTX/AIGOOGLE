"""Wave WAR1: the bigger barracks. Run from the mod folder: python3 tools/gen_war_blueprints.py [--dump name]
barracks (I, 11x7, 4 beds) stays as gen_h2_blueprints draws it; barracks_2 (II, 15x9, 8 beds) and barracks_3
(III, 19x11, 12 beds, two weapon racks per row, a drill yard with straw targets) are appended to index.json.
Each bed is a place in the army (town/war/War.BARRACKS). Same authoring frame and validation as gen_h2_blueprints."""
import json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_h2_blueprints as h2
from gen_h2_blueprints import st, hh, Style, build_house, done, LANTERN_DOWN, OUT, D


def barracks_2():
    s = Style(wall="stone_bricks", corner="spruce", beam="spruce", post=None, roof="cobblestone", roof_block="cobblestone", floor="spruce_planks")
    g, *_ = build_house([(1, 1, 13, 7, "x")], 15, 9, s, 7,
                        windows=[(3, 1), (11, 1), (1, 3), (1, 5), (13, 3), (13, 5), (4, 7), (7, 7), (10, 7)], chimney=(14, 4))
    for x in (2, 4, 10, 12):       # front row of beds (foot towards the door side)
        g.bed(x, 2, "blue")
    for x in (2, 4, 10, 12):       # back row
        g.bed(x, 5, "blue")
    for x in (6, 8):
        g.furn(x, 1, 2, hh("weapon_rack", facing="south"))
        g.furn(x, 1, 6, st("chest", facing="north"))
    g.furn(7, 1, 4, hh("rug_blue", facing="north"))
    g.furn(7, 1, 5, hh("rug_blue", facing="north"))
    g.furn(3, 1, 4, hh("stool", facing="east"))
    g.furn(11, 1, 4, hh("stool", facing="west"))
    for x in (4, 10):
        g.furn(x, 3, 4, LANTERN_DOWN)
    done("barracks_2", g, (7, 1, 4))


def barracks_3():
    s = Style(wall="stone_bricks", corner="dark_oak", beam="dark_oak", post=None, roof="deepslate_brick", roof_block="deepslate_bricks", floor="spruce_planks")
    g, *_ = build_house([(1, 1, 17, 9, "x")], 19, 11, s, 9,
                        windows=[(3, 1), (6, 1), (12, 1), (15, 1), (1, 3), (1, 7), (17, 3), (17, 7), (4, 9), (9, 9), (14, 9)], chimney=(18, 5))
    for x in (2, 4, 6, 12, 14, 16):
        g.bed(x, 2, "red")
        g.bed(x, 7, "red")
    for x in (8, 10):
        g.furn(x, 1, 2, hh("weapon_rack", facing="south"))
        g.furn(x, 1, 8, hh("weapon_rack", facing="north"))
    g.furn(2, 1, 5, st("chest", facing="east"))
    g.furn(16, 1, 5, st("chest", facing="west"))
    for z in (4, 5, 6):
        g.furn(9, 1, z, hh("rug_red", facing="north"))
    g.furn(5, 1, 5, hh("stool", facing="east"))
    g.furn(13, 1, 5, hh("stool", facing="west"))
    for x in (5, 9, 13):
        g.furn(x, 3, 5, LANTERN_DOWN)
    done("barracks_3", g, (9, 1, 5))


def main():
    for fn in (barracks_2, barracks_3):
        fn()
    if len(sys.argv) > 2 and sys.argv[1] == "--dump":
        h2.dump(sys.argv[2], OUT[sys.argv[2]])
        return
    for n, g in OUT.items():
        g.save(n)
    idx = os.path.join(D, "index.json")
    data = json.load(open(idx))
    for n in ("barracks_2", "barracks_3"):
        if n not in data["blueprints"]:
            data["blueprints"].append(n)
    with open(idx, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)
        f.write("\n")
    print("blueprints:", len(data["blueprints"]))


if __name__ == "__main__":
    main()
