"""Wave W3: the ballista tower. Run from the mod folder: python tools/gen_w3_blueprint.py [--dump]
A low 5x5 stone tower (frame as in gen_h2_blueprints.py: row 0 next to the stake, layer 0 = foundation). Inside, a
straight flight of two stair steps along the west wall climbs to an open deck 3 blocks above the ground; the ballista mount stands in the deck's
centre on a log pillar. The stairwell is open above the whole flight and the cell before it: settlers climb
without ever jumping under the deck. The deck has no parapet (only corner posts), so the ballista on its mount can aim steeply down
past the edge and sees the foes at the tower's foot."""
import json, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen_h2_blueprints import Grid, st, log, door, hh, LANTERN_UP, PANE, OUT, D, done, dump

def ballista_tower():
    g = Grid(5, 7, 6)
    g.fill(0, 0, 0, 4, 0, 5, st("cobblestone"))          # foundation and the path row in front
    for z in range(1, 6):
        for x in range(5):
            if not (x in (0, 4) or z in (1, 5)):
                continue
            corner = x in (0, 4) and z in (1, 5)
            for y in (1, 2):
                g.set(x, y, z, log("spruce") if corner else (st("cobblestone") if y == 1 else st("stone_bricks")))
    g.set(2, 1, 1, door("lower"))
    g.set(2, 2, 1, door("upper"))
    g.set(0, 2, 3, PANE)
    g.set(4, 2, 3, PANE)
    for y in (1, 2):
        g.set(2, y, 3, log("spruce"))                     # the pillar under the mount
    # a straight flight along the west wall, climbed from its low end: ground (1,2) -> step (1,3) -> step (1,4) -> deck (1,5)
    g.set(1, 1, 3, st("stone_brick_stairs", facing="south", half="bottom", shape="straight"))
    g.set(1, 1, 4, st("stone_bricks"))
    g.set(1, 2, 4, st("stone_brick_stairs", facing="south", half="bottom", shape="straight"))
    g.set(3, 1, 4, LANTERN_UP)
    # the deck (layer 3); the stairwell above the whole flight and its foot stays open, so a settler never bumps its head
    for z in range(1, 6):
        for x in range(5):
            if (x, z) in ((1, 2), (1, 3), (1, 4)):
                continue
            g.set(x, 3, z, log("spruce") if (x, z) == (2, 3) else st("spruce_planks"))
    g.set(2, 4, 3, hh("ballista_mount"))
    for (x, z) in ((0, 1), (4, 1), (0, 5), (4, 5)):
        g.set(x, 4, z, log("spruce"))
        g.set(x, 5, z, LANTERN_UP)
    done("ballista_tower", g)


def main():
    ballista_tower()
    if "--dump" in sys.argv:
        dump("ballista_tower", OUT["ballista_tower"])
        return
    OUT["ballista_tower"].save("ballista_tower")
    idx = os.path.join(D, "index.json")
    data = json.load(open(idx))
    if "ballista_tower" not in data["blueprints"]:
        data["blueprints"].append("ballista_tower")
    with open(idx, "w", encoding="utf-8") as f:
        json.dump(data, f, indent=1)
        f.write("\n")
    print("ok")


if __name__ == "__main__":
    main()
