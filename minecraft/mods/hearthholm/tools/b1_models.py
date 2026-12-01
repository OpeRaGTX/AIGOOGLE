"""Wave B1 block models (orchestrator): the notice board where the town gazette hangs. Front = north (z = 0): the side with
the papers. Textures from gen_b1_tex.py plus vanilla spruce planks for the little roof. Used by gen_assets.py."""
from c1_models import el

NS = "hearthholm"
T = lambda n: f"{NS}:block/{n}"


def elf(fr, to, tex, **faces):
    e = el(fr, to, tex)
    for d, t in faces.items():
        e["faces"][d]["texture"] = t
    return e


def board(fr, to):
    e = elf(fr, to, "#back", north="#front")
    e["faces"]["north"]["uv"] = [0, 0, 16, 16]
    e["faces"]["south"]["uv"] = [0, 0, 16, 16]
    return e


def notice_board():
    """Two posts, a planked board with the gazette and notes pinned to its front, a small spruce roof over it."""
    tex = {"particle": T("notice_board_front"), "front": T("notice_board_front"), "back": T("notice_board_back"),
           "post": T("notice_board_post"), "roof": "minecraft:block/spruce_planks"}
    E = [el([1, 0, 6.5], [3, 16, 9.5], "#post"),                          # posts
         el([13, 0, 6.5], [15, 16, 9.5], "#post"),
         board([1.5, 4, 7], [14.5, 15, 9]),                                # the board, the whole paper texture on its front
         el([0, 15.5, 5], [16, 16.5, 11], "#roof"),                       # the roof plank
         el([0.5, 16.5, 6], [15.5, 17.5, 10], "#roof"),                   # its ridge
         el([3, 3, 6.25], [13, 4, 9.75], "#post")]                        # the ledge under the board
    return tex, E
