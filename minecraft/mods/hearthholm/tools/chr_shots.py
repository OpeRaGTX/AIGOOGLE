"""CHR (Claude): turns the CHRSHOT wave's screenshots into the chronicle's pictures.

usage: python3 chr_shots.py <screenshot dir> <test log>
World scenes chr_<name>.png -> textures/gui/chronicle/<name>.png; UI shots chr_<name>_<lang>.png are cropped round the
panel rectangle logged as "CHRSHOT rect <shot> x y w h" (GUI scale 2) -> <name>_<lang>.png. All 480x270, 128 colours.
"""
import os, re, sys
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "..", "src", "main", "resources", "assets", "hearthholm", "textures", "gui", "chronicle")
W, H, SCALE = 480, 270, 2


def main(shots, logf):
    rects = {}
    for line in open(logf, encoding="utf-8", errors="replace"):
        m = re.search(r"CHRSHOT rect (\S+) (-?\d+) (-?\d+) (\d+) (\d+)", line)
        if m:
            rects[m.group(1)] = tuple(int(v) for v in m.groups()[1:])
    os.makedirs(OUT, exist_ok=True)
    done = []
    for f in sorted(os.listdir(shots)):
        m = re.match(r"(?:\d+_)?(chr_[a-z_]+?)\.png$", f)
        if not m or m.group(1).startswith(("chr_book", "chr_tour")):
            continue
        name = m.group(1)
        im = Image.open(os.path.join(shots, f)).convert("RGB")
        if name in rects:
            x, y, w, h = (v * SCALE for v in rects[name])
            cw = max(w + 48, (h + 36) * 16 // 9)
            cw = min(cw, im.width)
            ch = cw * 9 // 16
            cx, cy = x + w // 2, y + h // 2
            x0 = max(0, min(im.width - cw, cx - cw // 2))
            y0 = max(0, min(im.height - ch, cy - ch // 2))
            im = im.crop((x0, y0, x0 + cw, y0 + ch))
        else:
            ch = im.width * 9 // 16
            y0 = (im.height - ch) // 2
            im = im.crop((0, y0, im.width, y0 + ch))
        im = im.resize((W, H), Image.LANCZOS).quantize(128, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE)
        out = os.path.join(OUT, name[4:] + ".png")
        im.save(out, optimize=True)
        done.append((name[4:], os.path.getsize(out) // 1024))
    for n, kb in done:
        print(f"{n}: {kb} KB")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
