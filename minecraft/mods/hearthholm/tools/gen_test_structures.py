#!/usr/bin/env python3
"""Writes the NeoForge GameTest structures of hearthholm_test (gzip NBT, no dependencies).

arena_<w>x<d>: a w x d plate of dirt (off-road ground) one block thick, air above (8 high). Tests build their walls,
roads and doors on it at runtime, so one plate serves every navigation scenario.
"""
import gzip, os, struct, sys

DATA_VERSION = 5023   # Minecraft 26.3 world version
OUT = os.path.join(os.path.dirname(__file__), '..', 'src', 'gametest', 'resources', 'data', 'hearthholm_test', 'structure')

def s(v): b = v.encode('utf-8'); return struct.pack('>H', len(b)) + b
def tag(t, name, payload): return bytes([t]) + s(name) + payload
def int_(v): return struct.pack('>i', v)
def compound(items): return b''.join(items) + b'\x00'
def list_(elem_type, elems): return bytes([elem_type]) + struct.pack('>i', len(elems)) + b''.join(elems)

def structure(w, h, d, floor='minecraft:dirt'):
    palette = [compound([tag(8, 'Name', s(floor))])]
    blocks = []
    for x in range(w):
        for z in range(d):
            blocks.append(compound([tag(9, 'pos', list_(3, [int_(x), int_(0), int_(z)])), tag(3, 'state', int_(0))]))
    root = compound([
        tag(3, 'DataVersion', int_(DATA_VERSION)),
        tag(9, 'size', list_(3, [int_(w), int_(h), int_(d)])),
        tag(9, 'palette', list_(10, palette)),
        tag(9, 'blocks', list_(10, blocks)),
        tag(9, 'entities', list_(10, [])),
    ])
    return bytes([10]) + s('') + root

def main():
    os.makedirs(OUT, exist_ok=True)
    for w, d in [(32, 32), (64, 24)]:
        path = os.path.join(OUT, f'arena_{w}x{d}.nbt')
        with gzip.open(path, 'wb') as f:
            f.write(structure(w, 8, d))
        print('wrote', os.path.normpath(path))

if __name__ == '__main__':
    sys.exit(main())
