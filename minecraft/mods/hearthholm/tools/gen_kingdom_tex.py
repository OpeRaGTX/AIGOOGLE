"""32px auction table. Inlaid scales on green felt, walnut legs and brass caps."""
from pathlib import Path
from PIL import Image, ImageDraw
import random

root = Path(__file__).resolve().parent
assets = root.parent / "src/main/resources/assets/hearthholm/textures/block"
rng = random.Random(36)
wood = ["#291829", "#452535", "#673729", "#874c2b", "#b46c38", "#dc9450"]
gold = ["#603222", "#aa6022", "#db9630", "#f6c85a", "#ffed9b"]
felt = ["#0c3030", "#125049", "#16594c", "#1b6656", "#28846a"]

def save(im, name):
    for out in [assets, root / "tex32/block"]:
        out.mkdir(parents=True, exist_ok=True)
        im.save(out / (name + ".png"))

def frame(box, ramp):
    x,y,r,b = box
    d.rectangle(box, ramp[2], ramp[0])
    d.line([(x+1,b-1),(x+1,y+1),(r-1,y+1)], ramp[-1])
    d.line([(x+2,b-1),(r-1,b-1),(r-1,y+2)], ramp[1])

im = Image.new("RGBA", (32,32))
d = ImageDraw.Draw(im)
for i in range(4):
    x = i*8
    frame((x,0,x+7,31),wood)
    for y in range(2,30):
        d.line((x+2,y,x+5,y),rng.choice(wood[2:4]))
    for y in [3,24]:
        frame((x,y,x+7,y+4),gold)
        d.point((x+3,y+2),gold[0])
save(im,"auction_walnut")
frame((0,0,31,31),wood)
frame((2,2,29,29),gold)
frame((4,4,27,27),felt)
for i in range(90):
    d.point((rng.randrange(6,26),rng.randrange(6,26)),rng.choice(felt[1:4]))
for x in (1,26):
    for y in (1,26):
        frame((x,y,x+4,y+4),gold)
        d.point((x+2,y+2),wood[1])
d.rectangle((15,9,17,22),gold[1])
d.line((15,9,15,22),gold[4])
d.line((8,11,23,11),gold[1],2)
d.line((8,10,23,10),gold[3])
d.polygon([(16,6),(19,9),(16,12),(13,9)],gold[3],gold[0])
d.point((16,8),gold[4])
for x in (10,21):
    d.line([(x-3,17),(x,11),(x+3,17)],gold[3])
    d.polygon([(x-4,17),(x+4,17),(x+2,20),(x-2,20)],gold[2],gold[1])
    d.line((x-4,17,x+4,17),gold[4])
frame((11,21,21,24),gold)
save(im,"auction_table")

# Treasury vault: iron door, gilded corners, central lock.
iron = ["#111626", "#242c40", "#394459", "#56687c", "#8a9fb3"]
frame((0,0,31,31), iron)
frame((3,3,28,28), gold)
frame((5,5,26,26), iron)
for x in (2,25):
    for y in (2,25):
        frame((x,y,x+4,y+4),gold)
        d.point((x+2,y+2),iron[1])
save(im, "treasury_side")
for y in (8,20):
    frame((1,y,8,y+4),iron)
d.polygon([(16,6),(25,15),(16,25),(7,15)], gold[2],gold[0])
d.line([(8,15),(16,7),(23,14)],gold[4])
d.ellipse((13,11,19,17),iron[0])
d.polygon([(16,14),(14,20),(18,20)],iron[0])
save(im, "treasury_lock")
