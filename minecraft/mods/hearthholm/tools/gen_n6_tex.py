"""Wave N6: item icons of the story chain (ash sigil, shard compass, lair map, chieftain's trophy). Original pixel art, drawn here row by row."""
import os
from PIL import Image


def _draw(im, rows, pal, ox=0, oy=0):
    for j, row in enumerate(rows):
        for i, ch in enumerate(row):
            if ch != ".":
                im.putpixel((ox + i, oy + j), pal[ch] + (255,))


def ash_sigil():
    """A hot iron brand: soot-black disc with a glowing ember rune."""
    im = Image.new("RGBA", (16, 16))
    pal = {"K": (28, 24, 26), "G": (66, 60, 64), "g": (96, 88, 92), "E": (232, 96, 36), "Y": (255, 190, 80), "R": (150, 42, 26)}
    _draw(im, ["....KKKKKKKK....", "..KKGGggggGGKK..", ".KGggGGGGGGggGK.", ".KgGGGERREGGGgK.", "KGgGGEYRREYGGgGK", "KGgGGEYEEEYGGgGK",
               "KGgGGERYYREGGgGK", "KGgGGGEYYEGGGgGK", "KGgGGEERREEGGgGK", "KGgGGERGGREGGgGK", ".KgGGGEGGEGGGgK.", ".KGggGGEEGGggGK.", "..KKGGggggGGKK..", "....KKKKKKKK...."], pal, 0, 1)
    return im


def shard_compass():
    """A brass compass ring with a violet rift shard needle."""
    im = Image.new("RGBA", (16, 16))
    pal = {"B": (110, 76, 28), "b": (176, 132, 52), "Y": (232, 196, 96), "D": (34, 22, 44), "d": (54, 36, 72), "P": (176, 92, 240), "W": (250, 220, 255), "V": (110, 50, 170)}
    _draw(im, ["......BBBB......", "....BBbbbbBB....", "...BbYYYYYYbB...", "..BbYddddddYbB..", ".BbYdddDPddddYbB", ".BbYddDPWDdddYbB", "BbYdddDPPDdddYbB",
               "BbYdddDPVDdddYbB", "BbYdddVPDdddddYB", ".BbYddVVdddddYbB", ".BbYddddddddYbB.", "..BbYddddddYbB..", "...BbYYYYYYbB...", "....BBbbbbBB....", "......BBBB......"], pal, 0, 0)
    return im


def lair_map():
    """A rolled parchment with a red skull-mark and a dotted trail."""
    im = Image.new("RGBA", (16, 16))
    pal = {"O": (96, 66, 34), "P": (222, 200, 150), "p": (196, 170, 118), "D": (150, 120, 76), "R": (176, 36, 28), "r": (110, 22, 18), "K": (50, 40, 34), "S": (240, 226, 188)}
    _draw(im, ["..OOOOOOOOOOOO..", ".OPPPPPPPPPPPPO.", ".OPSSSSSSSSSSpO.", ".OPSDSSSSSSSSpO.", ".OPSSDSSSSRRSpO.", ".OPSSSSDSRrRRpO.",
               ".OPSSSSSSRKRRpO.", ".OPSSDSDSSRRSpO.", ".OPSSSSSSDSSSpO.", ".OPSDSSSSSSSSpO.", ".OPpSSSSSSSSppO.", "..OOOOOOOOOOOO.."], pal, 0, 2)
    return im


def chieftain_trophy():
    """A small golden shield plaque with the chieftain's ember crown on a dark wooden mount."""
    im = Image.new("RGBA", (16, 16))
    pal = {"W": (70, 46, 26), "w": (104, 70, 40), "G": (214, 168, 58), "g": (250, 214, 110), "d": (150, 108, 34), "R": (170, 40, 28), "E": (240, 110, 40), "K": (36, 28, 24)}
    _draw(im, ["...WWWWWWWWWW...", "..WwwwwwwwwwwW..", "..WwGGGGGGGGwW..", "..WwGgggggGdwW..", "..WwGgEEEEGdwW..", "..WwGgEREEGdwW..", "..WwGgEEEEGdwW..",
               "..WwGgEREEGdwW..", "..WwGgEEEEGdwW..", "...WwGgEEGdwW...", "...WwGGGGGdwW...", "....WwGGGdwW....", ".....WwGdwW.....", "......WwdW......", ".......WWW......."], pal, 0, 0)
    return im


def run(m):
    for name, fn in (("ash_sigil", ash_sigil), ("ash_shard_compass", shard_compass), ("lair_map", lair_map), ("chieftain_trophy", chieftain_trophy)):
        m.save(fn(), f"item/{name}.png")
