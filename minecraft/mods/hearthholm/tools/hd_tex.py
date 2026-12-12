#!/usr/bin/env python3
"""Wave VIS4: HD (32x32) textures for Hearthholm items and blocks.

The gen_*_tex.py scripts still draw every texture at 16x16 (vanilla style). This pass turns them into 32x32:
  1. Scale2x (EPX) doubles the pixel art and rounds its diagonals without blurring it;
  2. items get light from the top left: a lit rim on edges facing the light, a shaded rim on the far side, a soft
     top-left -> bottom-right gradient and a crisp one-pixel dark outline;
  3. a fine deterministic grain (per texture) gives the doubled pixels material instead of flat 2x2 squares;
  blocks tile, so they get the grain (wrapping) and a gentle per-texel bevel only.
Hand-drawn 32x32 masters in tools/tex32/ (gen_vis_tex.py) are copied as they are.
The 16x16 originals are kept in tools/tex16/ (same relative paths): a texture that is still 16 wide in assets is a fresh
gen_* output and becomes the new source; one that is already HD is rebuilt from tools/tex16. Run after any gen_*_tex.py:
    python3 tools/hd_tex.py            (all item/ and block/ textures)
    python3 tools/hd_tex.py item/lute.png block/loom_station.png
"""
import hashlib
import os
import shutil
import sys

from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures")
SRC = os.path.join(HERE, "tex16")
FOLDERS = ("item", "block")


def scale2x(img, wrap):
    w, h = img.size
    p = img.load()
    out = Image.new("RGBA", (w * 2, h * 2))
    o = out.load()

    def px(x, y):
        if wrap:
            return p[x % w, y % h]
        if 0 <= x < w and 0 <= y < h:
            return p[x, y]
        return p[min(max(x, 0), w - 1), min(max(y, 0), h - 1)]

    for y in range(h):
        for x in range(w):
            e = p[x, y]
            b, d, f, hh = px(x, y - 1), px(x - 1, y), px(x + 1, y), px(x, y + 1)
            e0 = d if (d == b and b != f and d != hh) else e
            e1 = f if (b == f and b != d and f != hh) else e
            e2 = d if (d == hh and d != b and hh != f) else e
            e3 = f if (hh == f and d != hh and b != f) else e
            o[2 * x, 2 * y], o[2 * x + 1, 2 * y], o[2 * x, 2 * y + 1], o[2 * x + 1, 2 * y + 1] = e0, e1, e2, e3
    return out


def clamp(v):
    return 0 if v < 0 else 255 if v > 255 else int(v)


def shade(c, k):
    """k > 0 lightens towards a warm white, k < 0 darkens towards a cool shadow (hue-shifted ramp)."""
    r, g, b, a = c
    if k >= 0:
        return (clamp(r + (255 - r) * k), clamp(g + (248 - g) * k), clamp(b + (225 - b) * k), a)
    k = -k
    return (clamp(r * (1 - k) + 18 * k), clamp(g * (1 - k) + 16 * k), clamp(b * (1 - k) + 34 * k), a)


def grain(name):
    seed = int(hashlib.md5(name.encode()).hexdigest()[:8], 16)

    def n(x, y):
        v = (x * 374761393 + y * 668265263 + seed * 2246822519) & 0xFFFFFFFF
        v = ((v ^ (v >> 13)) * 1274126177) & 0xFFFFFFFF
        return ((v >> 8) & 0xFF) / 255.0 - 0.5
    return n


def hd_item(src, name):
    img = scale2x(src, wrap=False)
    w, h = img.size
    p = img.load()
    n = grain(name)
    opaque = [[p[x, y][3] > 24 for x in range(w)] for y in range(h)]

    def op(x, y):
        return 0 <= x < w and 0 <= y < h and opaque[y][x]

    xs = [x for y in range(h) for x in range(w) if opaque[y][x]]
    ys = [y for y in range(h) for x in range(w) if opaque[y][x]]
    if not xs:
        return img
    x0, x1, y0, y1 = min(xs), max(xs), min(ys), max(ys)
    span = max(1, (x1 - x0) + (y1 - y0))
    out = img.copy()
    o = out.load()
    for y in range(h):
        for x in range(w):
            if not opaque[y][x]:
                continue
            c = p[x, y]
            lum = (c[0] * 3 + c[1] * 6 + c[2]) / 10
            if lum < 40:   # the drawn outline stays as it is
                continue
            k = 0.10 - 0.20 * ((x - x0) + (y - y0)) / span   # soft light from the top left
            k += n(x, y) * 0.07                              # material grain
            if not op(x - 1, y) or not op(x, y - 1):
                k += 0.20                                    # lit rim facing the light
            elif not op(x - 2, y) or not op(x, y - 2):
                k += 0.08                                    # its softer inner line
            elif not op(x + 1, y) or not op(x, y + 1):
                k -= 0.22                                    # shaded rim
            if any(op(a, b) and sum(p[a, b][:3]) < 120 for a, b in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1))):
                k -= 0.08                                    # ambient occlusion next to drawn lines
            o[x, y] = shade(c, k)
    # a crisp one-pixel outline where the shape meets air and the drawn outline is missing
    for y in range(h):
        for x in range(w):
            if opaque[y][x]:
                continue
            nb = [(x + dx, y + dy) for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1))]
            ins = [p[a, b] for a, b in nb if op(a, b)]
            if not ins:
                continue
            darkest = min(ins, key=lambda c: c[0] + c[1] + c[2])
            if darkest[0] + darkest[1] + darkest[2] < 150:
                continue   # already outlined by the 16x16 art
            o[x, y] = shade((darkest[0], darkest[1], darkest[2], 255), -0.72)
    return out


def hd_block(src, name):
    img = scale2x(src, wrap=True)
    w, h = img.size
    p = img.load()
    n = grain(name)
    out = img.copy()
    o = out.load()
    for y in range(h):
        for x in range(w):
            c = p[x, y]
            if c[3] == 0:
                continue
            k = n(x, y) * 0.05
            # a gentle bevel per original texel: lit top-left sub-pixel, shaded bottom-right one
            if x % 2 == 0 and y % 2 == 0:
                k += 0.035
            elif x % 2 == 1 and y % 2 == 1:
                k -= 0.035
            o[x, y] = shade(c, k)
    return out


MASTERS = os.path.join(HERE, "tex32")


def process(rel):
    path = os.path.join(ASSETS, rel)
    keep = os.path.join(SRC, rel)
    master = os.path.join(MASTERS, rel)
    if os.path.exists(master):   # a hand-drawn 32x32 master (gen_vis_tex.py) wins over the upscale
        if Image.open(path).size[0] == 16:
            os.makedirs(os.path.dirname(keep), exist_ok=True)
            shutil.copyfile(path, keep)
        shutil.copyfile(master, path)
        return True
    img = Image.open(path).convert("RGBA")
    if img.size[0] == 16:
        os.makedirs(os.path.dirname(keep), exist_ok=True)
        shutil.copyfile(path, keep)
    elif os.path.exists(keep):
        img = Image.open(keep).convert("RGBA")
    else:
        return False   # already HD with no 16x16 source: leave it
    if img.size[0] != 16:
        return False
    hd = hd_item(img, rel) if rel.startswith("item/") else hd_block(img, rel)
    hd.save(path)
    meta = path + ".mcmeta"
    if os.path.exists(meta) and not os.path.exists(keep + ".mcmeta"):
        shutil.copyfile(meta, keep + ".mcmeta")   # animation metadata is size-independent (frames follow the width)
    return True


def main(args):
    rels = args or [os.path.relpath(os.path.join(d, f), ASSETS)
                    for folder in FOLDERS for d, _, fs in os.walk(os.path.join(ASSETS, folder)) for f in sorted(fs) if f.endswith(".png")]
    done = sum(1 for r in rels if process(r))
    print(f"hd_tex: {done} of {len(rels)} textures now 32x32")


if __name__ == "__main__":
    main(sys.argv[1:])
