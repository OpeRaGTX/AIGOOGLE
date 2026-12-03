"""Wave U1: the barn blueprint (pen_farm.json) - 8 stalls either side of an open walkway under a gable roof.
Animals stand on plain dirt (nothing to climb on), hay bales sit inside the walls as mangers, the herder works
from the walkway over the stall fences and never opens a gate (CLAUDE.md rule 4). Run: python tools/gen_barn.py"""
import json, os

W, D = 21, 15                  # x (west->east), z (front->back)
WALL_TOP = 3                   # walls y1..y3
ROOF = {z: 4 + min(z, D - 1 - z) for z in range(D)}   # 1:1 gable, ridge along x at z=7 (y10)
H = ROOF[7] + 2                # + ridge slab
AISLE = range(6, 9)            # open walkway z6..z8, doorways at both ends
STALL_Z = list(range(1, 5)) + list(range(10, 14))
PILLARS_X = (0, 5, 10, 15, 20)

pal = {
    "C": "minecraft:cobblestone", "D": "minecraft:dirt", "A": "minecraft:coarse_dirt",
    "L": "minecraft:oak_log[axis=y]", "P": "minecraft:spruce_planks", "B": "minecraft:oak_log[axis=x]",
    "F": "minecraft:oak_fence", "g": "minecraft:oak_fence_gate[facing=south,open=false]",
    "G": "minecraft:oak_fence_gate[facing=north,open=false]", "H": "minecraft:hay_block[axis=y]",
    "w": "minecraft:glass_pane", "M": "hearthholm:herd_marker[facing=south]", "S": "minecraft:chest[facing=south]",
    "s": "minecraft:spruce_stairs[facing=south,half=bottom,shape=straight]",
    "n": "minecraft:spruce_stairs[facing=north,half=bottom,shape=straight]",
    "r": "minecraft:spruce_slab[type=bottom]", "I": "minecraft:lantern[hanging=true,waterlogged=false]",
}
grid = [[["." for _ in range(W)] for _ in range(D)] for _ in range(H)]

def put(x, y, z, c): grid[y][z][x] = c

for z in range(D):
    for x in range(W):
        edge = x in (0, W - 1) or z in (0, D - 1)
        put(x, 0, z, "A" if z in AISLE else ("C" if edge or x in PILLARS_X and z in (5, 9) else "D"))
        if z in (5, 9) and x not in PILLARS_X: put(x, 0, z, "D")
        if z in (5, 9) and x in PILLARS_X: put(x, 0, z, "C")

# walls y1..y3: front/back walls, the stall ends of the side walls; the walkway stays open at both ends
for y in range(1, WALL_TOP + 1):
    for x in range(W):
        for z in (0, D - 1):
            c = "L" if x in PILLARS_X else "P"
            if y == 2 and x not in PILLARS_X and x % 5 in (2, 3): c = "w"              # windows
            if y == 1 and x not in PILLARS_X and x % 5 in (2, 3): c = "H"              # mangers in the wall
            put(x, y, z, c)
    for z in range(1, D - 1):
        if z in AISLE: continue
        for x in (0, W - 1):
            put(x, y, z, "L" if z in (5, 9) else ("w" if y == 2 and z in (2, 3, 11, 12) else "P"))

# stall fronts (fence + one gate each, for the player only) and the fences between the stalls
for x in range(1, W - 1):
    if x in PILLARS_X:
        put(x, 1, 5, "F"); put(x, 1, 9, "F")
    else:
        put(x, 1, 5, "g" if x % 5 == 2 else "F")
        put(x, 1, 9, "G" if x % 5 == 2 else "F")
for x in (5, 10, 15):
    for z in STALL_Z: put(x, 1, z, "F")
# corner posts of the stall fronts reach the beam level for looks
for x in (5, 10, 15):
    for z in (5, 9):
        put(x, 2, z, "F"); put(x, 3, z, "L")

# walkway: the pasture marker and its chest, the beam with lanterns
put(10, 1, 7, "M"); put(11, 1, 7, "S")
for x in range(W): put(x, 4, 7, "B")
for x in (3, 8, 13, 17): put(x, 3, 7, "I")

# roof: stairs rising to the ridge, gable ends filled with planks (a window in each), ridge slab
for z in range(D):
    y = ROOF[z]
    for x in range(W):
        put(x, y, z, "s" if z < 7 else ("n" if z > 7 else "P"))
    if z == 7:
        for x in range(W): put(x, y + 1, z, "r")
    for x in (0, W - 1):
        for yy in range(4, y):
            put(x, yy, z, "w" if (yy == 6 and z in (6, 8)) else ("B" if (yy == 4 and z == 7) else "P"))

layers = [["".join(row) for row in grid[y]] for y in range(H)]
used = {c for L in layers for r in L for c in r} - {"."}
bp = {"palette": {k: v for k, v in pal.items() if k in used}, "layers": layers}
out = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "data", "hearthholm", "blueprints", "pen_farm.json")
with open(out, "w", newline="\n") as f: f.write(json.dumps(bp, indent=1) + "\n")
for y in (0, 1, 2, 3, 4):
    print("y%d" % y); print("\n".join(layers[y]))
