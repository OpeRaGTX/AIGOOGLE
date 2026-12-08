"""W5 art (Claude): the healing broth item (a wooden bowl of golden chicken broth with carrot and herbs, steaming).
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
    print("broth.png")
