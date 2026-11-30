"""Wave G4 block models (orchestrator): the hearts of the great buildings. Front = north (z = 0). Textures from
gen_g4_tex.py plus a few vanilla ones. Used by gen_assets.py."""
from c1_models import el

NS = "hearthholm"
T = lambda n: f"{NS}:block/{n}"


def elf(fr, to, tex, **faces):
    e = el(fr, to, tex)
    for d, t in faces.items():
        e["faces"][d]["texture"] = t
    return e


def cathedral_altar():
    tex = {"particle": T("great_marble"), "marble": T("great_marble"), "gold": T("great_gold"), "cloth": T("great_altar_cloth"),
           "wax": T("great_candle")}
    E = [el([1, 0, 2.5], [15, 1.5, 13.5], "#marble"),                     # plinth step
         el([2, 1.5, 3.5], [14, 9, 12.5], "#marble"),                     # altar body
         el([1.5, 9, 3], [14.5, 10, 13], "#gold"),                        # gold band
         el([0.5, 10, 2], [15.5, 11.5, 14], "#marble"),                   # altar table
         {"from": [3, 2, 2.75], "to": [13, 11, 3.5], "faces": {            # hanging altar cloth with the hearth emblem
             "north": {"texture": "#cloth", "uv": [3, 0, 13, 9]}, "south": {"texture": "#cloth", "uv": [3, 0, 13, 9]},
             "east": {"texture": "#cloth", "uv": [0, 0, 1, 9]}, "west": {"texture": "#cloth", "uv": [0, 0, 1, 9]},
             "up": {"texture": "#cloth", "uv": [3, 0, 13, 1]}, "down": {"texture": "#cloth", "uv": [3, 8, 13, 9]}}},
         el([7.25, 11.5, 7.5], [8.75, 13, 9], "#gold"),                   # the sun disc on its stand
         el([5.5, 13, 7.75], [10.5, 18, 8.75], "#gold"),
         el([6.5, 18, 7.75], [9.5, 19, 8.75], "#gold"),
         el([5.5, 12, 7.75], [10.5, 13, 8.75], "#gold")]
    for x in (1.5, 12.5):                                                 # two tall candles in gold holders
        E += [el([x, 11.5, 6.5], [x + 2, 12.5, 8.5], "#gold"),
              el([x + 0.5, 12.5, 7], [x + 1.5, 17, 8], "#wax")]
    return tex, E


def lighthouse_fire():
    tex = {"particle": T("great_brass"), "brass": T("great_brass"), "lens": T("great_lens"), "flame": T("great_flame")}
    E = [el([1, 0, 1], [15, 2, 15], "#brass"),                            # base
         el([3, 2, 3], [13, 3, 13], "#brass"),
         el([3.5, 3, 3.5], [12.5, 12, 12.5], "#lens"),                    # the great lens
         el([2.5, 12, 2.5], [13.5, 13, 13.5], "#brass"),                  # top rim
         el([5, 13, 5], [11, 15.5, 11], "#flame"),                        # the flame above the lens
         el([6.5, 15.5, 6.5], [9.5, 17, 9.5], "#flame")]
    for x, z in ((1.5, 1.5), (12.5, 1.5), (1.5, 12.5), (12.5, 12.5)):     # cage posts
        E.append(el([x, 2, z], [x + 2, 13, z + 2], "#brass"))
    for y in (5, 9):                                                      # cage hoops
        E += [el([2.5, y, 1.75], [13.5, y + 0.75, 2.5], "#brass"), el([2.5, y, 13.5], [13.5, y + 0.75, 14.25], "#brass"),
              el([1.75, y, 2.5], [2.5, y + 0.75, 13.5], "#brass"), el([13.5, y, 2.5], [14.25, y + 0.75, 13.5], "#brass")]
    return tex, E


def great_anvil():
    tex = {"particle": T("great_steel"), "steel": T("great_steel"), "top": T("great_steel_top"), "rune": T("great_rune"),
           "handle": "minecraft:block/stripped_dark_oak_log"}
    E = [el([1, 0, 3], [15, 2, 13], "#steel"),                            # feet
         el([3, 2, 4.5], [13, 4, 11.5], "#steel"),
         elf([5, 4, 5.5], [11, 8, 10.5], "#steel", north="#rune", south="#rune"),   # the waist with the forge rune
         elf([0, 8, 3.5], [16, 12, 12.5], "#steel", up="#top"),           # face and horn
         elf([2, 12, 4], [14, 12.5, 12], "#top", up="#top"),              # hardened working face
         el([3, 12.5, 9.25], [11, 13.5, 10.25], "#handle"),               # the master's hammer lying on the face
         el([10, 12.5, 8], [13.5, 15, 11.5], "#steel")]
    return tex, E


def founder_plinth():
    tex = {"particle": T("great_plinth"), "stone": T("great_plinth"), "plaque": T("great_plaque"), "bronze": T("great_bronze")}
    E = [el([0.5, 0, 0.5], [15.5, 2, 15.5], "#stone"),
         elf([2, 2, 2], [14, 11, 14], "#stone", north="#plaque"),         # the engraved bronze plaque in front
         el([1, 11, 1], [15, 13, 15], "#stone"),
         el([4.5, 13, 4.5], [11.5, 14, 11.5], "#bronze"),                 # statuette: the founder with a raised lantern
         el([6, 14, 6.5], [7.5, 18, 9], "#bronze"), el([8.5, 14, 6.5], [10, 18, 9], "#bronze"),
         el([5.5, 18, 6], [10.5, 23, 9.5], "#bronze"),
         el([5, 17, 8.5], [11, 22.5, 10], "#bronze"),                     # cloak
         el([6.75, 23, 6.75], [9.25, 25.5, 9.25], "#bronze"),             # head
         el([10.5, 20, 7], [12, 25, 8.5], "#bronze"),                     # raised arm
         el([10.25, 25, 6.75], [12.25, 27, 8.75], "#bronze"),             # lantern
         el([4, 18.5, 7], [5.5, 21.5, 8.5], "#bronze")]
    return tex, E
