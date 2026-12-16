#!/usr/bin/env python3
"""Inspect the shipped HHCAP1 bytes independently of the generator (requires numpy).
Run python3 tools/check_capital.py [--jar build/libs/hearthholm-<version>.jar].
The route check is conservative block geometry, not a replacement for HH_FAST_SPN.
"""
import argparse
import gzip
import io
import json
import struct
import zipfile
from collections import Counter, deque
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources"
CAP = Path("data/hearthholm/capital")
ASSETS = Path("assets/hearthholm")


def require(condition, message):
    if not condition:
        raise ValueError(message)


def read_plan(binary):
    stream = io.BytesIO(gzip.decompress(binary))

    def number(field):
        return struct.unpack(field, stream.read(struct.calcsize(field)))[0]

    def varint():
        value = 0
        for offset in range(0, 32, 7):
            b = number("B")
            value |= (b & 127) << offset
            if b < 128:
                return value
        raise ValueError("bad varint")

    require(stream.read(6) == b"HHCAP1", "bad header")
    w, h, d, bottom, n, margin = struct.unpack(">6i", stream.read(24))
    require((w, h, d, bottom) == (224, 72, 224, 12), "wrong footprint or vertical span")
    require(0 < n <= 32767 and 0 <= margin <= 15, "bad palette size or blending margin")
    palette = [stream.read(number(">H")).decode("utf-8") for _ in range(n)]
    require(palette[0] == "minecraft:air" and len(set(palette)) == n, "ambiguous palette")
    count = number(">i")
    require(0 < count <= w * h * d, "bad voxel run count")
    vox = np.empty(w * h * d, dtype=np.uint16)
    p = 0
    for _ in range(count):
        size, index = varint(), varint()
        require(0 < size <= len(vox) - p and index < n, "malformed voxel run")
        vox[p:p + size] = index
        p += size
    require(p == len(vox), "voxel count mismatch")
    height = np.frombuffer(stream.read(), dtype=">i2")
    require(len(height) == w * d and height.min() >= -bottom and height.max() < h - bottom, "bad surface table")
    return palette, vox.reshape(w, d, h), bottom, margin


def route_cells(vox, names, start, bottom):
    """Flood walkable cells with 2 blocks of headroom and steps of at most one; closed public doors may be opened."""
    passable = np.array([n in ("air", "short_grass", "fern", "dandelion", "poppy", "cornflower", "azure_bluet")
                         or n.endswith(("_door", "_fence_gate", "_carpet")) for n in names])[vox]
    floor = np.array([not n.endswith(("_fence", "_wall", "_leaves")) and n not in ("water", "lava", "iron_bars")
                      for n in names])[vox] & ~passable
    walk = np.zeros_like(passable)
    walk[:, :, 1:-1] = floor[:, :, :-2] & passable[:, :, 1:-1] & passable[:, :, 2:]
    w, d, _ = vox.shape
    def valid(x, y, z):
        return -w//2 <= x < w//2 and -d//2 <= z < d//2 and -bottom < y < vox.shape[2] - bottom - 1 and walk[x+w//2, z+d//2, y+bottom]
    require(valid(*start), f"spawn has no floor or is obstructed: {start}")
    seen = {tuple(start)}
    q = deque(seen)
    while q:
        x, y, z = q.popleft()
        for u, v in ((x-1, z), (x+1, z), (x, z-1), (x, z+1)):
            for t in (y, y-1, y+1):
                nxt = (u, t, v)
                if nxt not in seen and valid(*nxt):
                    seen.add(nxt)
                    q.append(nxt)
    return seen


def mounted_route(vox, names, start, bottom):
    """A mounted rider must be able to leave the stable and ride to every gate with a clear 3×4 corridor."""
    x, y, z = start
    floor = np.array([n not in ("air", "water", "lava") for n in names])[vox[:, :, bottom + y - 1]]
    clear = floor & (vox[:, :, bottom + y:bottom + y + 4] == 0).all(axis=2)
    path = np.logical_and.reduce([np.roll(clear, (dx, dz), (0, 1)) for dx in (-1, 0, 1) for dz in (-1, 0, 1)])
    w, d, _ = vox.shape
    path[[0, -1], :] = path[:, [0, -1]] = False
    require(path[x + w//2, z + d//2], f"stable exit is obstructed: {start}")
    seen = {(x, y, z)}
    q = deque(seen)
    while q:
        x, y, z = q.popleft()
        for u, v in ((x-1, z), (x+1, z), (x, z-1), (x, z+1)):
            pos = (u, y, v)
            if pos not in seen and path[u + w//2, v + d//2]:
                seen.add(pos)
                q.append(pos)
    return seen


def validate(binary, marks, jar=None):
    palette, vox, bottom, margin = read_plan(binary)
    names = [v.split("[")[0].split(":")[1] for v in palette]
    counts = Counter()
    for name, count in zip(names, np.bincount(vox.ravel(), minlength=len(names))):
        counts[name] += int(count)
    w, d, h = vox.shape
    issues = []

    def check(ok, why):
        if not ok:
            issues.append(why)

    def block(p):
        x, y, z = p
        require(-w//2 <= x < w//2 and -d//2 <= z < d//2 and -bottom <= y < h - bottom, f"outside: {p}")
        return names[vox[x+w//2, z+d//2, y+bottom]]

    def clear(label, pos, head=2):
        x, y, z = pos
        stack = [block((x, y+j, z)) for j in range(-1, head)]
        check(stack[0] not in ("air", "water") and all(n == "air" or n.endswith("_carpet") for n in stack[1:]),
              f"{label} {pos}: floor, clearance = {stack}")
        check(min(x+w//2, z+d//2, w//2-x-1, d//2-z-1) >= margin, f"{label} in terrain blending ring: {pos}")

    def expect(pos, name):
        check(block(pos) == name, f"{pos}: expected {name}, found {block(pos)}")

    for prefix in ("royal_tile", "timber_", "slate_tile", "gold_awning", "blue_awning", "royal_tapestry",
                   "leaded_window", "royal_flower_box", "water", "farmland", "race_gate"):
        check(sum(v for n, v in counts.items() if n.startswith(prefix)) > 0, f"no {prefix} blocks")
    for state in palette:
        if state.startswith("hearthholm:"):
            resource = ASSETS / "blockstates" / (state.split(":")[1].split("[")[0] + ".json")
            check((ROOT / resource).is_file() and (jar is None or resource.as_posix() in jar.namelist()), f"missing {resource}")

    spawn = marks["spawn"]["pos"]
    clear("spawn", spawn)
    groups = Counter(n["kind"] for n in marks["npc"])
    check(groups["townsfolk"] >= 4 and groups["gate_guard"] >= 4 and len(marks["guard_path"]) >= 4, "missing population")
    check(len(marks["plinths"]) >= 3, "no hall podium")
    for key in ("npc", "animals", "plinths"):
        for item in marks[key]:
            clear(key, item["pos"])
    for p in marks["guard_path"]:
        clear("wall patrol", p)
    for b in marks["banners"]:
        clear("banner", b["pos"], 1)
    gates = marks["race_gates"]
    check([g["kind"] for g in gates] == ["start", "cp1", "cp2", "cp3"], "wrong race gate order")
    for gate in gates:
        clear("race gate", gate["pos"], 4)
    sx, sy, sz = marks["stable"]
    for dx in (0, 3):
        for dz in (-2, 1):
            clear("stable", (sx+dx, sy, sz+dz), 4)
    mounted = mounted_route(vox, names, marks["stable"], bottom)
    for gate in gates:
        check(tuple(gate["pos"]) in mounted, f"no mounted approach to {gate['kind']}")
    arena, archery = marks["arena"], marks["archery"]
    expect(arena["table"], "tournament_table")
    expect(marks["signpost"], "signpost")
    for p in marks.get("signposts", []):
        expect(p["pos"] if isinstance(p, dict) else p, "signpost")
    expect(archery["lectern"], "lectern")
    clear("archery", archery["line"])
    check(len(archery["targets"]) >= 3, "too few targets")
    for p in archery["targets"]:
        expect(p, "target")
    x0, y0, z0 = arena["lo"]
    x1, y1, z1 = arena["hi"]
    check(x1-x0 >= 8 and z1-z0 >= 5 and y1-y0 >= 2, "arena size")
    for p in (spawn, arena["table"], archery["line"], marks["signpost"], marks["hall"]):
        check(not (x0 <= p[0] <= x1 and z0 <= p[2] <= z1), f"public area in PvP footprint: {p}")
    for x in range(x0, x1+1):
        for z in range(z0, z1+1):
            clear("arena", (x, y0, z))
    reachable = route_cells(vox, names, spawn, bottom)
    places = {"arena": ((x0+x1)//2, y0, (z0+z1)//2), "table": arena["table"],
              "signpost": marks["signpost"], "archery": archery["line"], "race": gates[0]["pos"],
              "hall": marks["hall"], "stable": marks["stable"], "tavern": marks["tavern"],
              "plaza": marks["plaza"], "stage": marks["stage"], "exchange": marks["exchange"], "castle": marks["castle"]}
    for i, p in enumerate(marks["signposts"]):
        places[f"signpost {i}"] = p["pos"] if isinstance(p, dict) else p
    for i, npc in enumerate(marks["npc"]):
        places[f"NPC {i}"] = npc["pos"]
    for key, (x, y, z) in places.items():
        check(any((x+dx, y+dy, z+dz) in reachable for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1)),
              f"no walking approach to {key} at {(x,y,z)}")
    print(f"{w}x{d}x{h}, {len(palette)} states, {len(counts)} materials; {len(reachable)} accessible cells (geometry estimate)")
    print(f"Population: {dict(groups)} + 4 wall guards. New windows: {counts['leaded_window']}; flower boxes: {counts['royal_flower_box']}")
    require(not issues, f"{len(issues)} problems:\n" + "\n".join(issues[:28]))
    print("Capital checks passed.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--jar", type=Path)
    args = parser.parse_args()
    binary = (ROOT / CAP / "capital.bin").read_bytes()
    marks = json.loads((ROOT / CAP / "capital_marks.json").read_bytes())
    if args.jar:
        with zipfile.ZipFile(args.jar) as jar:
            require(jar.testzip() is None, "JAR CRC mismatch")
            for name in ("capital.bin", "capital_marks.json", "capital_marks_v1.json"):
                require(jar.read((CAP / name).as_posix()) == (ROOT / CAP / name).read_bytes(), f"stale packaged {name}")
            legacy = json.loads(jar.read((CAP / "capital_marks_v1.json").as_posix()))
            require(legacy["spawn"]["pos"] == [0, 1, 52] and legacy["arena"] != marks["arena"], "legacy marks overwritten")
            require(not any("/hearthholm/test/" in s for s in jar.namelist()), "test classes in release")
            require("META-INF/neoforge.mods.toml" in jar.namelist(), "no mod descriptor")
            validate(binary, marks, jar)
    else:
        validate(binary, marks)


if __name__ == "__main__":
    main()
