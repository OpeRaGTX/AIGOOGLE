"""W5/W6 art (Claude): the healing broth (W5); the hearty stew and the field bread (W6).
Run: python tools/gen_w5_tex.py"""
import os
from PIL import Image

OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures", "item")

PAL = {
    ".": None,
    "s": (236, 236, 240, 150),   # steam
    "S": (250, 250, 252, 200),
    "o": (58, 36, 20, 255),      # bowl outline
    "d": (104, 66, 34, 255),     # bowl dark
    "m": (140, 92, 48, 255),     # bowl mid
    "l": (176, 124, 70, 255),    # bowl light
    "r": (200, 150, 90, 255),    # rim highlight
    "b": (210, 150, 46, 255),    # broth
    "B": (232, 184, 74, 255),    # broth light
    "h": (248, 220, 130, 255),   # broth shine
    "c": (240, 132, 36, 255),    # carrot
    "g": (84, 156, 58, 255),     # herb
    "k": (236, 214, 172, 255),   # chicken
    # W6 hearty stew: dark rich stew, meat chunks, mushroom, potato
    "x": (92, 46, 22, 255),      # stew dark
    "X": (128, 64, 30, 255),     # stew
    "y": (160, 88, 40, 255),     # stew light
    "q": (110, 58, 40, 255),     # meat dark
    "Q": (150, 84, 60, 255),     # meat
    "u": (226, 204, 150, 255),   # potato
    "n": (196, 150, 110, 255),   # mushroom cap
    "N": (236, 222, 196, 255),   # mushroom stem
    "w": (150, 150, 158, 255),   # spoon
    "W": (196, 196, 204, 255),   # spoon light
    # W6 field bread: round loaf, crust, cheese, cloth tie
    "a": (96, 52, 20, 255),      # crust outline
    "A": (150, 86, 34, 255),     # crust
    "e": (192, 120, 50, 255),    # crust light
    "E": (222, 160, 80, 255),    # crust top shine
    "f": (240, 210, 150, 255),   # crumb (cut)
    "z": (246, 204, 70, 255),    # cheese
    "Z": (214, 166, 40, 255),    # cheese dark
    "t": (176, 40, 40, 255),     # cloth tie
    "T": (214, 74, 62, 255),     # cloth tie light
}

BROTH = [
    "................",
    "......s...s.....",
    ".....S...S......",
    "......s...s.....",
    ".......S...S....",
    "................",
    "...oooooooooo...",
    "..orbBhBBkBbro..",
    ".omBcBBgBBhBcmo.",
    ".odbBkBBcBgBbdo.",
    ".ommmllllllmmmo.",
    "..odmmlllllmdo..",
    "...oddmmmmddo...",
    "....oddddddo....",
    ".....oooooo.....",
    "................",
]


HEARTY = [
    "..........Ww....",
    "....s....Ww.s...",
    "...S....Ww.S....",
    "....s..Ww...s...",
    "......Ww........",
    ".....Ww.........",
    "...oooooooooo...",
    "..orxQyXnNXuro..",
    ".omXqQXuXyQqXmo.",
    ".odxXyQXXqXuxdo.",
    ".ommmllllllmmmo.",
    "..odmmlllllmdo..",
    "...oddmmmmddo...",
    "....oddddddo....",
    ".....oooooo.....",
    "................",
]

FIELD = [
    "................",
    "................",
    ".....aaaaaa.....",
    "...aaEEeEEeaa...",
    "..aeEeffeEEeAa..",
    ".aeEEfafEEeeAAa.",
    ".aeEeeafeEeAAAa.",
    "aeeEeeeaeeAAAAAa",
    "atTtTtTtTtTtTAAa",
    "aAtTtTtTtTtTtAAa",
    ".aAAAAAAAAAzzZa.",
    ".aaAAAAAAAzzzZZ.",
    "...aaaaaaazzZZZ.",
    ".........ZZZZ...",
    "................",
    "................",
]


def draw(rows, name):
    im = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(rows):
        assert len(row) == 16, (name, y, len(row))
        for x, ch in enumerate(row):
            c = PAL[ch]
            if c:
                im.putpixel((x, y), c)
    im.save(os.path.join(OUT, name + ".png"))


if __name__ == "__main__":
    draw(BROTH, "broth")
    draw(HEARTY, "hearty_stew")
    draw(FIELD, "field_bread")
    print("broth.png hearty_stew.png field_bread.png")
