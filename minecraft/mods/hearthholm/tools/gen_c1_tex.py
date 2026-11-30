"""Wave C1: item icons (cloth, warm_coat, wool_hat), workstation textures (loom_station, tailor_table),
and profession overlay accents for weaver & tailor. Original pixel art."""
from PIL import Image


def _draw(im, rows, pal, ox=0, oy=0):
    for j, row in enumerate(rows):
        for i, ch in enumerate(row):
            if ch != ".":
                im.putpixel((ox + i, oy + j), pal[ch] + (255,))


def cloth_icon():
    """Rolled woven cream/linen cloth bolt with a warm terracotta binding ribbon."""
    im = Image.new("RGBA", (16, 16))
    pal = {
        "O": (102, 86, 66),
        "C": (228, 214, 184),
        "c": (200, 184, 152),
        "L": (246, 236, 212),
        "R": (168, 68, 52),
        "r": (128, 44, 34),
        "S": (152, 134, 106),
    }
    _draw(im, [
        ".....OOOOOO.....",
        "...OOLLLLLLOO...",
        "..OLCCCCCCcSSO..",
        ".OLCCCCRRCCCcSO.",
        ".OCCCrrRRrrCCSO.",
        "OLCCCCRRRRCCCCSO",
        "OLCCCCcCCcCCCCSO",
        "OLCCCCcCCcCCCCSO",
        "OLCCCcRRCCcCCcSO",
        ".OCCCrRRrCCCCSO.",
        ".OCCCCCCCCCCcSO.",
        "..OCCCCCCCCcSO..",
        "...OOcSSSScOO...",
        ".....OOOOOO.....",
    ], pal, 0, 1)
    return im


def warm_coat_icon():
    """Warm brown winter kaftan/coat with fluffy wool collar, cuffs and brass clasps."""
    im = Image.new("RGBA", (16, 16))
    pal = {
        "O": (58, 36, 22),
        "B": (128, 78, 44),
        "b": (102, 58, 32),
        "L": (154, 98, 58),
        "F": (236, 224, 198),
        "f": (204, 188, 158),
        "G": (218, 178, 72),
    }
    _draw(im, [
        "...OOO....OOO...",
        "..OFFFOOOOFFFO..",
        ".OBBFFFBBFFFbBO.",
        "OBBBLBBBBBbBbBBO",
        "OBBBLBBGBBBbBBBO",
        "OBBBBBBGBBBBbBBO",
        "OFFBBBBBBBBbFFFO",
        ".OOOBBBGBBBOOOO.",
        "...OBBBGBBBO....",
        "...OBBBBBbBO....",
        "...OBBBBBbBO....",
        "...OBBFFFbBO....",
        "...OFFFFFFFO....",
        "....OOOOOOO.....",
    ], pal, 0, 1)
    return im


def wool_hat_icon():
    """Cozy knitted wool winter cap with warm ochre stripe and ribbed brim."""
    im = Image.new("RGBA", (16, 16))
    pal = {
        "O": (76, 56, 40),
        "W": (228, 212, 182),
        "w": (196, 178, 148),
        "L": (246, 236, 214),
        "A": (176, 82, 48),
        "a": (138, 60, 34),
        "P": (248, 240, 224),
    }
    _draw(im, [
        "......OOOO......",
        ".....OPLLPO.....",
        ".....OLLLLOO....",
        "...OOLLLLLLLOO..",
        "..OWWLLLLLLWWWO.",
        ".OWWWWWWWWWWwwO.",
        ".OAAaaAAAaaAAAaO",
        ".OWWWWWWWWWWwwO.",
        "OOLwWLwWLwWLwLOO",
        "OLwWLwWLwWLwWLwO",
        "OOLwWLwWLwWLwLOO",
        ".OOOOOOOOOOOOOO.",
    ], pal, 0, 2)
    return im


def _wood_base(seed_offset):
    im = Image.new("RGBA", (16, 16))
    for y in range(16):
        for x in range(16):
            grain = ((x * 7 + y * 3 + seed_offset) % 5) * 4 - 8
            seam = -22 if y in (0, 7, 15) else 0
            r = max(30, min(255, 134 + grain + seam))
            g = max(20, min(255, 96 + grain + seam))
            b = max(15, min(255, 62 + grain + seam))
            im.putpixel((x, y), (r, g, b, 255))
    return im


def loom_textures():
    top = _wood_base(1)
    # Stretched cloth & warp threads across top of loom
    for y in range(3, 13):
        for x in range(3, 13):
            stripe = (210, 88, 68, 255) if y in (5, 10) else ((232, 220, 194, 255) if (x + y) % 2 == 0 else (216, 202, 172, 255))
            top.putpixel((x, y), stripe)
    for x in range(3, 13):
        top.putpixel((x, 2), (242, 236, 222, 255))
        top.putpixel((x, 13), (242, 236, 222, 255))

    front = _wood_base(4)
    # Loom frame posts and woven tapestry hanging down front
    for y in range(2, 14):
        for x in range(4, 12):
            c = (232, 220, 194, 255) if y % 3 != 0 else (178, 76, 56, 255)
            front.putpixel((x, y), c)
    # Shuttle bar across middle
    for x in range(2, 14):
        front.putpixel((x, 8), (88, 58, 34, 255))

    side = _wood_base(7)
    for y in range(4, 12):
        side.putpixel((3, y), (226, 212, 184, 255))
        side.putpixel((12, y), (226, 212, 184, 255))
    return {"loom_station_top": top, "loom_station_front": front, "loom_station_side": side}


def tailor_textures():
    top = _wood_base(2)
    # Green/ochre cutting mat inset + white chalk grid marks + metal shears accent
    for y in range(2, 14):
        for x in range(2, 14):
            c = (72, 108, 78, 255) if (x + y) % 4 else (82, 122, 88, 255)
            top.putpixel((x, y), c)
    # Folded red cloth corner & steel shears
    for y in range(9, 13):
        for x in range(3, 8):
            top.putpixel((x, y), (174, 72, 56, 255))
    for x in range(9, 13):
        top.putpixel((x, 5), (204, 210, 218, 255))
        top.putpixel((x, 6), (168, 174, 184, 255))

    front = _wood_base(5)
    # Drawer front with brass handle & hanging measuring tape
    for x in range(3, 13):
        front.putpixel((x, 5), (96, 66, 38, 255))
        front.putpixel((x, 10), (96, 66, 38, 255))
    front.putpixel((7, 7), (222, 182, 72, 255))
    front.putpixel((8, 7), (222, 182, 72, 255))
    for y in range(2, 12):
        front.putpixel((2, y), (232, 206, 98, 255) if y % 2 == 0 else (208, 178, 74, 255))

    side = _wood_base(8)
    for x in range(4, 12):
        side.putpixel((x, 5), (96, 66, 38, 255))
    return {"tailor_table_top": top, "tailor_table_front": front, "tailor_table_side": side}


def _prof_accents(m):
    img, parts, fill_face, save = m.img, m.parts, m.fill_face, m.save
    for slim in (False, True):
        Op = parts(slim, True)
        OB = Op["body"]
        # Weaver: cream linen apron with woven lilac/terracotta border on jacket front
        w_im = img()
        fill_face(w_im, OB["front"], lambda x, y, w, h: (
            (172, 86, 118, 255) if y == 10 and 2 <= x <= 5
            else ((236, 224, 198, 255) if (2 <= x <= 5 and y >= 4) or (x in (2, 5) and 1 <= y <= 3) else None)
        ))
        save(w_im, f"entity/settler/profession/weaver_{'slim' if slim else 'wide'}.png")

        # Tailor: warm brown apron, yellow measuring tape over neck, red pin-cushion cuff
        t_im = img()
        fill_face(t_im, OB["front"], lambda x, y, w, h: (
            (234, 204, 88, 255) if (x in (1, 6) and y <= 6)
            else ((126, 76, 48, 255) if (2 <= x <= 5 and y >= 5) else None)
        ))
        save(t_im, f"entity/settler/profession/tailor_{'slim' if slim else 'wide'}.png")


def run(m):
    for name, fn in (("cloth", cloth_icon), ("warm_coat", warm_coat_icon), ("wool_hat", wool_hat_icon)):
        m.save(fn(), f"item/{name}.png")
    for name, im in loom_textures().items():
        m.save(im, f"block/{name}.png")
    for name, im in tailor_textures().items():
        m.save(im, f"block/{name}.png")
    _prof_accents(m)
