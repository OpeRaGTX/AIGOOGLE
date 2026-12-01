"""Depth + effect masks for the «living picture» shader (copied from lore-kayn-vs-viego, masks redone for 15/16).

Depth Anything V2 Small (ONNX, work/models/depth-anything-v2-small.onnx) on each inbox PNG, then on the graded
public/<img>.png (1242x2208):
  public/depth/<img>.png  8-bit depth, near = white, smoothed (for checking)
  public/maps/<img>.png   R = depth, G = flow mask (15: golden stream + violet swirls, 16: the sea), B = drift mask
                          (16: dark mist top left that drifts out of frame), all smoothed
  public/glow/<img>.png   blurred copy of the very bright saturated pixels for additive glow
  public/clean/<img>.png  the picture with the drift mask filled in from its surroundings (what is left once the mist is gone)
Run from the project dir: python3 pipeline/depth.py [img ...]
"""
import sys
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
W, H = 1242, 2208
sess = ort.InferenceSession(str(ROOT / 'work/models/depth-anything-v2-small.onnx'), providers=['CPUExecutionProvider'])
MEAN = np.array([0.485, 0.456, 0.406], np.float32)
STD = np.array([0.229, 0.224, 0.225], np.float32)


def blur(a: np.ndarray, r: int) -> np.ndarray:
    """~Gaussian blur: three box passes per axis (edge-padded)."""
    a = a.astype(np.float32)
    for axis in (0, 1):
        for _ in range(3):
            pad = [(0, 0)] * a.ndim
            pad[axis] = (r + 1, r)
            c = np.cumsum(np.pad(a, pad, mode='edge'), axis=axis)
            a = (np.take(c, range(2 * r + 1, c.shape[axis]), axis=axis) - np.take(c, range(0, c.shape[axis] - 2 * r - 1), axis=axis)) / (2 * r + 1)
    return a


def ramp(x, a, b):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def depth_of(src: Path) -> np.ndarray:
    img = Image.open(src).convert('RGB').resize((518, 924), Image.BICUBIC)  # multiples of 14, ~9:16
    x = ((np.asarray(img, np.float32) / 255 - MEAN) / STD).transpose(2, 0, 1)[None]
    d = sess.run(None, {'pixel_values': x})[0][0]
    lo, hi = np.percentile(d, [2, 98])
    d = np.clip((d - lo) / (hi - lo), 0, 1)
    d = np.asarray(Image.fromarray(d.astype(np.float32), 'F').resize((W, H), Image.BICUBIC))
    return np.clip(blur(d, 6), 0, 1)


def fill(rgb: np.ndarray, m: np.ndarray, r: int) -> np.ndarray:
    """Fill masked pixels from the unmasked neighbourhood (normalized blur), coarse to fine."""
    out = rgb.copy()
    w = (1 - m)[..., None]
    base = (rgb * w).sum((0, 1)) / w.sum()  # far from any clean pixel: fall back to the mean colour
    for rr in (r * 3, r, r // 2):
        k = blur(1 - m, rr)[..., None]
        c = (np.stack([blur(out[..., ch] * (1 - m), rr) for ch in range(3)], -1) + 0.03 * base) / (k + 0.03)
        out = out * (1 - m[..., None]) + c * m[..., None]
    return out


names = sys.argv[1:] or sorted(p.stem for p in (ROOT / 'inbox').glob('*.png'))
yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
yy, xx = yy / H, xx / W
for d in ('depth', 'maps', 'glow', 'clean'):
    (ROOT / 'public' / d).mkdir(parents=True, exist_ok=True)
for n in names:
    dep = depth_of(ROOT / f'inbox/{n}.png')
    im = Image.open(ROOT / f'public/{n}.png').convert('RGB')
    rgb = np.asarray(im, np.float32) / 255
    hsv = np.asarray(im.convert('HSV'), np.float32) / 255
    h, s, v = hsv[..., 0] * 360, hsv[..., 1], hsv[..., 2]
    drift = np.zeros_like(v)
    if n == '15':
        gold = ramp(h, 22, 32) * (1 - ramp(h, 58, 70)) * ramp(s, 0.35, 0.6) * ramp(v, 0.45, 0.7)
        swirl = ramp(h, 255, 270) * (1 - ramp(h, 305, 320)) * ramp(s, 0.3, 0.5) * (1 - ramp(dep, 0.2, 0.35))
        face = ramp(xx, 0.42, 0.5) * (1 - ramp(yy, 0.36, 0.46))  # Bel'Veth's face and hood stay still
        flow = np.maximum(gold, 0.6 * swirl) * (1 - face)
    else:
        sea = ramp(yy, 0.5, 0.56) * (1 - ramp(yy, 0.8, 0.88)) * (1 - ramp(xx, 0.55, 0.66))
        flow = sea * (1 - ramp(dep, 0.45, 0.65)) * ramp(s, 0.15, 0.3)
        drift = (1 - ramp(xx, 0.5, 0.68)) * (1 - ramp(yy, 0.26, 0.36)) * (1 - ramp(v, 0.3, 0.5))
    flow, drift = blur(flow, 10), np.clip(blur(drift, 8) * 1.8, 0, 1)
    clean = fill(rgb, drift, 48) if drift.max() > 0 else rgb
    lum = rgb @ np.array([0.2126, 0.7152, 0.0722], np.float32)
    lit = np.maximum(ramp(s, 0.4, 0.7) * ramp(v, 0.6, 0.85), ramp(lum, 0.75, 0.95))
    glow = np.stack([blur(rgb[..., c] * lit, 14) for c in range(3)], -1)
    glow = np.clip(glow / max(1e-3, np.percentile(glow.max(-1), 99.7)) * 0.9, 0, 1)
    u8 = lambda a: (np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8)
    Image.fromarray(u8(dep), 'L').save(ROOT / f'public/depth/{n}.png')
    Image.fromarray(u8(np.stack([dep, flow, drift], -1)), 'RGB').save(ROOT / f'public/maps/{n}.png')
    Image.fromarray(u8(glow), 'RGB').save(ROOT / f'public/glow/{n}.png')
    Image.fromarray(u8(clean), 'RGB').save(ROOT / f'public/clean/{n}.png')
    print(n, f'flow {flow.mean():.3f} drift {drift.mean():.3f} lit {lit.mean():.3f}')
