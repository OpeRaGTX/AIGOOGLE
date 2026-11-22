from PIL import Image

# 16x16 pixel art of a medieval metal-framed storage plaque / tag
img = Image.new('RGBA', (16, 16), (0, 0, 0, 0))

# Colors
IRON_RING = (180, 185, 195, 255)
IRON_DARK = (90, 95, 105, 255)
IRON_LIGHT = (220, 225, 235, 255)
BRONZE_FRAME = (140, 95, 45, 255)
BRONZE_DARK = (90, 55, 25, 255)
PARCHMENT_LIGHT = (235, 215, 175, 255)
PARCHMENT_MID = (205, 180, 135, 255)
PARCHMENT_DARK = (165, 135, 95, 255)
SYMBOL_COLOR = (70, 50, 30, 255)
RIVET = (230, 200, 120, 255)

pixels = img.load()

# Iron chain/ring loop at top
pixels[7, 0] = IRON_RING
pixels[8, 0] = IRON_LIGHT
pixels[6, 1] = IRON_DARK
pixels[9, 1] = IRON_RING
pixels[6, 2] = IRON_DARK
pixels[9, 2] = IRON_LIGHT
pixels[7, 2] = IRON_RING
pixels[8, 2] = IRON_LIGHT

# Tag hanger bracket
for x in range(5, 11):
    pixels[x, 3] = BRONZE_DARK
pixels[7, 3] = RIVET
pixels[8, 3] = RIVET

# Plaque Body (rows 4 to 14, cols 3 to 12)
for y in range(4, 15):
    for x in range(3, 13):
        # Frame borders
        if x == 3 or x == 12 or y == 4 or y == 14:
            pixels[x, y] = BRONZE_FRAME
        elif x == 4 or x == 11 or y == 5 or y == 13:
            pixels[x, y] = BRONZE_DARK
        else:
            pixels[x, y] = PARCHMENT_MID

# Tag shading & highlights
pixels[4, 4] = BRONZE_DARK
pixels[11, 4] = BRONZE_DARK
pixels[4, 14] = BRONZE_DARK
pixels[11, 14] = BRONZE_DARK

# Parchment texture
for y in range(6, 13):
    for x in range(5, 11):
        if (x + y) % 3 == 0:
            pixels[x, y] = PARCHMENT_LIGHT
        elif (x + y) % 4 == 0:
            pixels[x, y] = PARCHMENT_DARK

# Embossed mini chest / category icon in center
# Lid line
for x in range(6, 10):
    pixels[x, 7] = SYMBOL_COLOR
# Chest body
pixels[6, 8] = SYMBOL_COLOR
pixels[9, 8] = SYMBOL_COLOR
pixels[7, 8] = RIVET # lock/latch
pixels[8, 8] = RIVET
for x in range(6, 10):
    pixels[x, 9] = SYMBOL_COLOR
    pixels[x, 11] = SYMBOL_COLOR
pixels[6, 10] = SYMBOL_COLOR
pixels[9, 10] = SYMBOL_COLOR

# Bottom decorative corner cuts
pixels[3, 4] = (0, 0, 0, 0)
pixels[12, 4] = (0, 0, 0, 0)
pixels[3, 14] = (0, 0, 0, 0)
pixels[12, 14] = (0, 0, 0, 0)

out_path = r"D:\local mode\minecraft\mods\hearthholm\src\main\resources\assets\hearthholm\textures\item\storage_tag.png"
img.save(out_path)
print("Saved storage_tag.png to", out_path)
