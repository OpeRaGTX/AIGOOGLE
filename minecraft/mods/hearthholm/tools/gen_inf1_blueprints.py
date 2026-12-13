"""Wave INF1: the infirmary. Run from the mod folder: python3 tools/gen_inf1_blueprints.py [--dump name]
infirmary (I, 11x7, 4 cots) and infirmary_2 (II, 15x9, 8 cots), appended to index.json. Every bed inside is a cot for a
wounded defender (town/infirmary/Infirmary.PLACES); the herbalist table lets the healer work there (shorter recovery).
Same authoring frame and validation as gen_h2_blueprints."""
import json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import gen_h2_blueprints as h2
from gen_h2_blueprints import st, hh, Style, build_house, done, LANTERN_DOWN, OUT, D


def infirmary():
    s = Style(wall="white_terracotta", corner="birch", beam="birch", post=None, roof="spruce", roof_block="spruce_planks", floor="birch_planks")
    g, *_ = build_house([(1, 1, 9, 5, "x")], 11, 7, s, 5, windows=[(2, 1), (8, 1), (1, 3), (9, 3), (3, 5), (7, 5)], chimney=(10, 3))
    for x in (2, 4, 6, 8):
        g.bed(x, 3, "white")
    g.furn(3, 1, 2, hh("herbalist_table", facing="south"))
    g.furn(7, 1, 2, st("chest", facing="south"))
    g.furn(2, 1, 2, hh("stool", facing="east"))
    g.furn(8, 1, 2, st("cauldron"))
    g.furn(3, 3, 3, LANTERN_DOWN)
    g.furn(7, 3, 3, LANTERN_DOWN)
    done("infirmary", g, (5, 1, 2))


def infirmary_2():
    s = Style(wall="white_terracotta", corner="birch", beam="spruce", post=None, roof="spruce", roof_block="spruce_planks", floor="birch_planks")
    g, *_ = build_house([(1, 1, 13, 7, "x")], 15, 9, s, 7,
                        windows=[(3, 1), (11, 1), (1, 3), (1, 5), (13, 3), (13, 5), (4, 7), (7, 7), (10, 7)], chimney=(14, 4))
    for x in (2, 4, 10, 12):
        g.bed(x, 2, "white")
        g.bed(x, 5, "white")
    g.furn(6, 1, 2, hh("herbalist_table", facing="south"))
    g.furn(8, 1, 2, st("chest", facing="south"))
    g.furn(6, 1, 6, st("cauldron"))
    g.furn(8, 1, 6, hh("stool", facing="north"))
    for z in (4, 5):
        g.furn(7, 1, z, hh("rug_blue", facing="north"))
    for x in (4, 10):
        g.furn(x, 3, 4, LANTERN_DOWN)
    done("infirmary_2", g, (7, 1, 4))


def main():
    for fn in (infirmary, infirmary_2):
        fn()
    if len(sys.argv) > 2 and sys.argv[1] == "--dump":
        h2.dump(sys.argv[2], OUT[sys.argv[2]])
        return
    for n, g in OUT.items():
        g.save(n)
    idx = os.path.join(D, "index.json")
    data = json.load(open(idx))
    for n in ("infirmary", "infirmary_2"):
        if n not in data["blueprints"]:
            data["blueprints"].append(n)
    with open(idx, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)
        f.write("\n")
    print("blueprints:", len(data["blueprints"]))


if __name__ == "__main__":
    main()
