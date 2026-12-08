"""W7 art (Claude): the samurai blade (a katana on the item diagonal: red-wrapped grip, gold tsuba, steel with a bright
edge and a long tip). Run: python tools/gen_w7_tex.py"""
import os
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures", "item")

C = {
    "o": (26, 24, 34, 255),     # outline
    "s": (98, 108, 124, 255),   # spine
    "S": (168, 178, 194, 255),  # blade
    "E": (226, 232, 242, 255),  # edge (hamon)
    "w": (252, 252, 255, 255),  # tip shine
    "g": (222, 178, 66, 255),   # gold
    "G": (146, 104, 34, 255),   # gold dark
    "r": (168, 34, 40, 255),    # grip wrap
    "R": (214, 74, 66, 255),    # grip wrap light
    "k": (236, 226, 204, 255),  # same (ray skin) diamonds
    "K": (40, 30, 44, 255),     # grip dark
}


def pixel(a, p):
    """a: position along the blade (handle -15 .. tip 15), p: offset across it (-1 spine side, +1 edge side)."""
    if p == 0 and 13 <= a <= 15:
        return "w"
    if -1 <= a <= 12 and p == -1:
        return "s"
    if -1 <= a <= 12 and p == 0:
        return "S" if a < 9 else "E"
    if -1 <= a <= 14 and p == 1:
        return "E"
    if -3 <= a <= -2 and abs(p) <= 1:
        return "g"                                    # habaki collar
    if -5 <= a <= -4 and abs(p) <= 3:
        return "g" if abs(p) >= 2 else "K"             # tsuba: dark iron disc, gold rim
    if -13 <= a <= -6 and abs(p) <= 1:
        if p == 0:
            return "k" if a % 4 == 0 else ("R" if a % 4 in (1, 3) else "r")
        return "r" if (a + p) % 4 else "K"
    if -15 <= a <= -14 and abs(p) <= 1:
        return "G" if p else "g"                      # pommel
    return None


img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
fill = {}
for y in range(16):
    for x in range(16):
        k = pixel(x - y, x + y - 15)
        if k:
            fill[(x, y)] = k
for (x, y), k in fill.items():
    img.putpixel((x, y), C[k])
for y in range(16):
    for x in range(16):
        if (x, y) in fill:
            continue
        if any((x + dx, y + dy) in fill for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            img.putpixel((x, y), C["o"])
img.save(os.path.join(OUT, "samurai_blade.png"))
print("samurai_blade.png")
