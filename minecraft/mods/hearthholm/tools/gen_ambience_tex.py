"""Wave VIS8: 8x8 greyscale particle sprites for butterflies and falling leaves (the particle tints them).

Run: python3 tools/gen_ambience_tex.py  -> assets/hearthholm/textures/particle/{butterfly,leaf}_N.png
"""
from pathlib import Path
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / "src/main/resources/assets/hearthholm/textures/particle"

# '.' clear, '#' body (dark, barely tinted), '1' wing light, '2' wing mid, '3' wing edge/spot
BUTTERFLY = [
    [  # wings open (body in column 3)
        "..#.#...",
        "313.313.",
        "311#113.",
        "312#213.",
        ".31#13..",
        "..2#2...",
        ".322223.",
        "..3.3...",
    ],
    [  # wings raised (seen edge-on)
        "........",
        "...3....",
        "..313...",
        "..212...",
        "..2#2...",
        "..3#3...",
        "...#....",
        "........",
    ],
]

LEAVES = [
    [
        "......3.",
        "....322.",
        "...3112.",
        "..31123.",
        ".31123..",
        ".3123...",
        ".#33....",
        "#.......",
    ],
    [
        "...33...",
        "..3113..",
        ".311113.",
        ".312213.",
        "..3223..",
        "...33...",
        "...#....",
        "...#....",
    ],
    [
        "..3..3..",
        ".313313.",
        "311#113.",
        ".311113.",
        "..3113..",
        "...33...",
        "...#....",
        "........",
    ],
]

SHADES = {"#": (60, 52, 48, 255), "1": (255, 255, 255, 255), "2": (214, 214, 214, 255), "3": (150, 150, 150, 255)}


def draw(rows, path):
    im = Image.new("RGBA", (8, 8), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        for x, ch in enumerate(row.ljust(8, ".")[:8]):
            if ch in SHADES:
                im.putpixel((x, y), SHADES[ch])
    im.save(path)


if __name__ == "__main__":
    for i, f in enumerate(BUTTERFLY):
        draw(f, OUT / f"butterfly_{i}.png")
    for i, f in enumerate(LEAVES):
        draw(f, OUT / f"leaf_{i}.png")
    print("ok")
