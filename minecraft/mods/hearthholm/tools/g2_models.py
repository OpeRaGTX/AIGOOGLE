"""Wave G2 block models (orchestrator): ash brazier, Ashborn war banner, hearth banner. Front = north. Opaque elements
only. Used by gen_assets.py; charred log/planks are plain cube models there."""
from c1_models import el

NS = "hearthholm"


def ash_brazier():
    tex = {"particle": f"{NS}:block/ash_brazier_iron", "iron": f"{NS}:block/ash_brazier_iron",
           "coals": f"{NS}:block/ash_brazier_coals", "flame": f"{NS}:block/ash_brazier_flame"}
    E = [el([x, 0, z], [x + 1.5, 6, z + 1.5], "#iron") for x, z in ((3, 3), (11.5, 3), (3, 11.5), (11.5, 11.5))]   # legs
    E += [el([2.5, 5, 2.5], [13.5, 6, 13.5], "#iron"),                                   # bowl floor
          el([2, 6, 2], [14, 9, 3], "#iron"), el([2, 6, 13], [14, 9, 14], "#iron"),      # bowl walls
          el([2, 6, 3], [3, 9, 13], "#iron"), el([13, 6, 3], [14, 9, 13], "#iron")]
    E += [el([1.5, 9, 1.5], [14.5, 9.5, 3], "#iron"), el([1.5, 9, 13], [14.5, 9.5, 14.5], "#iron"),   # rim
          el([1.5, 9, 3], [3, 9.5, 13], "#iron"), el([13, 9, 3], [14.5, 9.5, 13], "#iron")]
    E += [el([3, 6, 3], [13, 8.5, 13], "#coals"), el([5, 8.5, 5], [11, 9.5, 11], "#coals")]   # glowing coals
    E += [el([6, 9.5, 6.5], [8, 13, 8.5], "#flame"), el([8.5, 9.5, 7.5], [10, 12, 9], "#flame"),   # tongues of flame
          el([7, 9.5, 9], [8.5, 11.5, 10.5], "#flame"), el([5, 9.5, 8.5], [6.5, 11, 10], "#flame")]
    return tex, E


def banner(cloth, pole):
    tex = {"particle": cloth, "cloth": cloth, "pole": pole}
    face = lambda t, uv: {"texture": t, "uv": uv}
    # the cloth hangs in front of (north of) the pole, so the emblem is never crossed by it
    return tex, [el([7, 0, 7], [9, 16, 9], "#pole"), el([2, 15, 5.75], [14, 16, 8], "#pole"),
                 {"from": [3, 2, 6], "to": [13, 15, 6.75], "faces": {
                     "north": face("#cloth", [2, 0, 14, 13]), "south": face("#cloth", [2, 0, 14, 13]),
                     "east": face("#cloth", [0, 0, 1, 13]), "west": face("#cloth", [0, 0, 1, 13]),
                     "up": face("#cloth", [0, 0, 16, 1]), "down": face("#cloth", [0, 0, 16, 1])}},
                 el([5, 0, 5], [11, 1, 11], "#pole"),
                 el([2, 15.5, 6], [2.5, 16.5, 7], "#pole"), el([13.5, 15.5, 6], [14, 16.5, 7], "#pole")]


def ash_war_banner():
    return banner(f"{NS}:block/ash_war_banner", f"{NS}:block/charred_log")


def hearth_banner():
    return banner(f"{NS}:block/hearth_banner", "minecraft:block/stripped_spruce_log")
