"""Wave C1 3D block models (redrawn by the orchestrator): a small floor loom and a tailor's table.
Front = north (z = 0). Vanilla wood/wool textures + a few detail textures from gen_c1_tex.py. Opaque elements only
(the blocks render solid), thin boxes stand in for threads and wires. Used by gen_assets.py."""

NS = "hearthholm"


def side_uv(fr, to, d):
    x0, y0, z0 = fr
    x1, y1, z1 = to
    v0, v1 = (16 - y1, 16 - y0) if y1 <= 16 else (0, y1 - y0)
    if d in ("north", "south"):
        return [x0, v0, x1, v1]
    if d in ("east", "west"):
        return [z0, v0, z1, v1]
    return [x0, z0, x1, z1]


def el(fr, to, tex, rot=None):
    e = {"from": fr, "to": to, "faces": {d: {"texture": tex, "uv": side_uv(fr, to, d)}
                                          for d in ("north", "south", "east", "west", "up", "down")}}
    if rot:
        e["rotation"] = rot
    return e


def loom_station():
    tex = {"particle": "minecraft:block/spruce_planks", "frame": "minecraft:block/stripped_spruce_log",
           "beam": "minecraft:block/spruce_planks", "dark": "minecraft:block/dark_oak_planks",
           "cloth": f"{NS}:block/loom_cloth", "warp": f"{NS}:block/loom_warp", "metal": "minecraft:block/iron_block"}
    E = []
    for x0, x1 in ((0, 2), (14, 16)):
        E += [el([x0, 0, 12], [x1, 15, 14], "#frame"),          # back posts
              el([x0, 0, 1], [x1, 11, 3], "#frame"),            # front posts
              el([x0, 1.5, 3], [x1, 3, 12], "#frame"),          # bottom side rails
              el([x0, 9, 3], [x1, 10.5, 12], "#frame"),         # upper side rails
              el([x0, 10.5, 7.5], [x1, 15, 9], "#frame")]       # castle uprights
    E += [el([0, 15, 7.5], [16, 16, 9], "#beam"),               # castle top bar
          el([2, 10, 1], [14, 11.5, 3], "#beam"),               # breast beam
          el([2, 6.5, 1.5], [14, 8.5, 3.5], "#cloth"),          # cloth beam with the finished linen
          el([2, 11.5, 1.75], [14, 11.75, 6.5], "#cloth"),      # cloth being woven
          el([2, 10, 11.75], [14, 12.5, 14.25], "#warp"),       # warp roll on the back beam
          el([2, 1.5, 12], [14, 3, 13.5], "#beam")]             # back stretcher
    xs = [2.5, 4, 5.5, 7, 8.5, 10, 11.5, 13]
    E += [el([x, 11.5, 6.5], [x + 0.5, 11.8, 11.75], "#warp") for x in xs]                       # warp threads
    E += [el([1.5, 13, 8], [14.5, 13.6, 8.5], "#dark"), el([1.5, 10, 8], [14.5, 10.6, 8.5], "#dark")]  # shafts
    E += [el([x + 0.1, 10.6, 8.1], [x + 0.4, 13, 8.4], "#metal") for x in xs]                    # heddles
    E += [el([x, 13.6, 8.1], [x + 0.3, 15, 8.4], "#warp") for x in (4, 11.7)]                    # shaft cords
    E += [el([5, 0.5, 3], [7, 1.25, 12], "#dark"), el([9, 0.5, 3], [11, 1.25, 12], "#dark"),     # treadles
          el([6, 1.25, 8.1], [6.3, 10, 8.4], "#warp"), el([10, 1.25, 8.1], [10.3, 10, 8.4], "#warp")]
    E += [el([8, 11.75, 4], [12.5, 12.4, 5], "#dark"), el([9.25, 12.4, 4.2], [11.25, 12.7, 4.8], "#warp")]  # shuttle
    return tex, E


def tailor_table():
    tex = {"particle": "minecraft:block/spruce_planks", "top": "minecraft:block/spruce_planks",
           "leg": "minecraft:block/stripped_spruce_log", "dark": "minecraft:block/dark_oak_planks",
           "gold": "minecraft:block/gold_block", "metal": "minecraft:block/iron_block", "red": "minecraft:block/red_wool",
           "white": "minecraft:block/white_wool", "cloth": f"{NS}:block/loom_cloth", "indigo": f"{NS}:block/tailor_cloth",
           "felt": f"{NS}:block/tailor_felt", "tape": f"{NS}:block/tailor_tape"}
    E = [el([0, 12, 0], [16, 14, 16], "#top")]
    E += [el([x, 0, z], [x + 2, 12, z + 2], "#leg") for x in (1, 13) for z in (1, 13)]
    E += [el([3, 10.5, 1.5], [13, 12, 2.5], "#top"), el([3, 10.5, 13.5], [13, 12, 14.5], "#top"),
          el([1.5, 10.5, 3], [2.5, 12, 13], "#top"), el([13.5, 10.5, 3], [14.5, 12, 13], "#top"),
          el([5, 10.6, 1], [11, 11.9, 1.5], "#dark"), el([7.5, 11, 0.5], [8.5, 11.5, 1], "#gold")]   # apron, drawer
    E += [el([1.5, 2.5, 1.5], [14.5, 3.5, 14.5], "#top"),                                           # lower shelf
          el([3, 3.5, 2.5], [13, 5.5, 4.5], "#red"), el([3.5, 3.5, 5], [12.5, 5.25, 6.75], "#cloth"),  # bolts
          el([8, 3.5, 9], [13, 5, 13], "#indigo"), el([3, 3.5, 9], [7, 6, 13], "#white")]           # wool stack
    E += [el([1.5, 14, 1.5], [10.5, 14.2, 10.5], "#felt"),                                          # cutting mat
          el([3, 14.2, 3], [8.5, 14.4, 7.5], "#cloth")]                                             # cloth cut-out
    for ang in (22.5, -22.5):                                                                         # scissors
        E.append(el([4.5, 14.4, 8.9], [9, 14.6, 9.4], "#metal", {"origin": [8.5, 14.5, 9.15], "axis": "y", "angle": ang}))
    E += [el([8.75, 14.4, 7.6], [10, 14.7, 8.6], "#red"), el([8.75, 14.4, 9.7], [10, 14.7, 10.7], "#red")]
    E += [el([11.5, 14, 2.5], [14.5, 14.5, 5.5], "#top"), el([11.9, 14.5, 2.9], [14.1, 16, 5.1], "#red"),  # spool
          el([11.5, 16, 2.5], [14.5, 16.5, 5.5], "#top")]
    E += [el([12, 14, 7.5], [14.5, 15.25, 10], "#red"),                                             # pincushion
          el([12.6, 15.25, 8.1], [12.85, 15.9, 8.35], "#metal"), el([13.6, 15.25, 9.1], [13.85, 15.8, 9.35], "#metal"),
          el([13.1, 15.25, 8.3], [13.35, 16, 8.55], "#gold")]
    E += [el([2.5, 14, 11.5], [9.5, 14.8, 15], "#indigo"), el([3, 14.8, 11.75], [9, 15.5, 14.75], "#cloth")]  # folded cloth
    E += [el([11, 14, 11.5], [14, 14.75, 14.5], "#tape"),                                           # tape coil
          el([15.75, 11, 12.25], [16.05, 14.05, 13.25], "#tape"), el([14, 14, 12.25], [16.05, 14.05, 13.25], "#tape")]
    return tex, E
