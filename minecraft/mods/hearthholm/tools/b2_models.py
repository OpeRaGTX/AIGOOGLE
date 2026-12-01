"""Wave B2 block models: the costume trunk (the theatre's station, like the tavern keg) and the velvet stage curtain.
Front = north (z = 0), as for the other blocks of the mod. Textures from gen_b2_tex.py. Used by gen_assets.py."""
from c1_models import el

NS = "hearthholm"
T = lambda n: f"{NS}:block/{n}"


def faces_set(e, **faces):
    for d, t in faces.items():
        e["faces"][d]["texture"] = t
    return e


def costume_trunk():
    """An iron-banded travelling trunk with a domed lid and two painted masks on the front; a red sleeve pokes out of the lid."""
    tex = {"particle": T("costume_trunk_side"), "front": T("costume_trunk_front"), "side": T("costume_trunk_side"),
           "top": T("costume_trunk_top"), "iron": "minecraft:block/iron_block", "sleeve": "minecraft:block/red_wool"}
    body = faces_set(el([1, 0, 3], [15, 9, 13], "#side"), north="#front", up="#top", down="#side")
    body["faces"]["north"]["uv"] = [1, 6, 15, 15]
    lid = faces_set(el([0.5, 9, 2.5], [15.5, 12, 13.5], "#side"), up="#top", north="#front")
    lid["faces"]["north"]["uv"] = [0.5, 0, 15.5, 4]
    dome = faces_set(el([1.5, 12, 3.5], [14.5, 13, 12.5], "#top"), north="#side", south="#side")
    E = [body, lid, dome,
         el([7, 7.5, 2], [9, 10.5, 2.5], "#iron"),            # the lock hasp
         el([5, 9, 2.25], [7.5, 10, 2.75], "#sleeve"),        # a costume sleeve caught under the lid
         el([1, 0, 3], [2.5, 1, 4.5], "#iron"), el([13.5, 0, 3], [15, 1, 4.5], "#iron"),   # corner feet
         el([1, 0, 11.5], [2.5, 1, 13], "#iron"), el([13.5, 0, 11.5], [15, 1, 13], "#iron")]
    return tex, E


def theatre_curtain(bottom):
    """Velvet hanging in four deep folds across the block, its depth alternating front/back; the lowest block of a column
    shows the gold fringe (texture variant)."""
    t = T("theatre_curtain_bottom" if bottom else "theatre_curtain")
    tex = {"particle": t, "cloth": t}
    E = []
    for i in range(4):
        z0 = 6.5 if i % 2 == 0 else 8
        e = el([i * 4, 0, z0], [i * 4 + 4, 16, z0 + 1.5], "#cloth")
        E.append(e)
    for i in range(3):   # the hidden webs between folds, so no gap shows from the side
        E.append(el([i * 4 + 3.5, 0, 7], [i * 4 + 4.5, 16, 9], "#cloth"))
    return tex, E
