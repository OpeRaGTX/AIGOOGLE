"""W4 art (Claude): the boundary stake (a pointed peg with a red rag) and the hunting marker (a post with a board
bearing antlers). Original pixel art. Run: python tools/gen_w4_tex.py"""
import os
from PIL import Image

ROOT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures", "block")
WOOD = [(58, 38, 22), (84, 56, 32), (112, 78, 46), (140, 102, 62), (166, 126, 80)]
DARK = [(40, 28, 18), (60, 42, 26), (82, 58, 36), (104, 76, 48)]
RAG = [(96, 20, 18), (140, 30, 24), (182, 46, 34), (214, 78, 56)]
BONE = [(150, 136, 110), (196, 182, 150), (232, 222, 194)]


def put(im, x, y, c):
    if 0 <= x < im.width and 0 <= y < im.height:
        im.putpixel((x, y), tuple(c[:3]) + (255,))


def stake():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    # columns 0..3: the peg's bark-less side (vertical grain), rows 0..15
    for y in range(16):
        for x in range(4):
            c = WOOD[[1, 3, 4, 2][x]]
            if (y * 3 + x * 5) % 7 == 0:
                c = WOOD[max(0, [1, 3, 4, 2][x] - 1)]
            put(im, x, y, c)
    # columns 4..7 rows 0..3: the cut top of the peg
    for y in range(4):
        for x in range(4, 8):
            put(im, x, y, WOOD[4] if (x + y) % 3 else WOOD[3])
    put(im, 5, 1, WOOD[2]); put(im, 6, 2, WOOD[2])
    # columns 8..15 rows 0..5: the red rag, frayed on its free end
    for y in range(6):
        for x in range(8, 16):
            k = 2 if (x + y) % 4 else 1
            if y == 0:
                k = 3
            if y == 5:
                k = 0
            put(im, x, y, RAG[k])
    for x, y in ((15, 0), (14, 5), (15, 4), (15, 5)):
        im.putpixel((x, y), (0, 0, 0, 0))
    # rows 8..9 of columns 8..15: the twine wound round the peg
    for x in range(8, 16):
        put(im, x, 8, BONE[1] if x % 2 else BONE[0])
        put(im, x, 9, BONE[0])
    return im


def hunt():
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    # rows 0..7, columns 0..11: the board (dark planks) with a pair of antlers burnt in light bone
    for y in range(8):
        for x in range(12):
            c = DARK[2] if y % 4 else DARK[1]
            if (x * 7 + y * 3) % 11 == 0:
                c = DARK[3]
            put(im, x, y, c)
    for x in range(12):
        put(im, x, 0, DARK[0]); put(im, x, 7, DARK[0])
    for y in range(8):
        put(im, 0, y, DARK[0]); put(im, 11, y, DARK[0])
    antlers = [(5, 6), (6, 6), (5, 5), (6, 5), (4, 4), (7, 4), (3, 3), (8, 3), (3, 2), (8, 2), (2, 1), (9, 1),
               (4, 2), (7, 2), (4, 1), (7, 1), (2, 3), (9, 3)]
    for i, (x, y) in enumerate(antlers):
        put(im, x, y, BONE[2] if i % 3 else BONE[1])
    put(im, 5, 6, BONE[0]); put(im, 6, 6, BONE[0])
    # columns 12..15: the post (rough bark), all rows
    for y in range(16):
        for x in range(12, 16):
            c = DARK[[1, 2, 3, 1][x - 12]]
            if (y + x) % 5 == 0:
                c = DARK[0]
            put(im, x, y, c)
    # rows 9..15, columns 0..11: a rope band and a strip of hide
    for x in range(12):
        put(im, x, 9, BONE[0] if x % 2 else BONE[1])
        for y in range(10, 16):
            put(im, x, y, WOOD[2] if (x + y) % 3 else WOOD[3])
    return im


def main():
    os.makedirs(ROOT, exist_ok=True)
    stake().save(os.path.join(ROOT, "boundary_stake.png"))
    hunt().save(os.path.join(ROOT, "hunt_marker.png"))
    print("W4 textures written")


if __name__ == "__main__":
    main()
