import os
from PIL import Image

def generate_foreman_hardhat():
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    
    Y0 = (255, 248, 160, 255) # bright top highlight
    Y1 = (255, 225, 65, 255)  # primary yellow light
    Y2 = (245, 195, 25, 255)  # primary yellow base
    Y3 = (220, 165, 15, 255)  # yellow shade
    Y4 = (185, 130, 5, 255)   # dark yellow shade
    Y5 = (140, 90, 0, 255)    # deep contour shade
    Y6 = (95, 60, 0, 255)     # dark bottom contour
    
    # Headlamp & band
    B1 = (45, 45, 50, 255)    # band dark contour
    B2 = (70, 70, 78, 255)    # band mid grey
    B3 = (95, 95, 105, 255)   # band light grey
    
    # Headlamp lens
    L0 = (255, 255, 255, 255) # lamp bright center
    L1 = (220, 240, 255, 255) # lamp glass rim
    L2 = (255, 240, 150, 255) # lamp warm reflection
    
    pixels = [
        # 0
        "................",
        # 1
        "................",
        # 2
        "......YY........",
        # 3
        ".....YYYY.......",
        # 4
        "....YYYYYY......",
        # 5
        "...YYYYYYYY.....",
        # 6
        "..YYYYYYYYYY....",
        # 7
        "..YYYYYYYYYY....",
        # 8
        "..YYYYYYYYYY....",
        # 9
        "..BBBBLLBBBB....",
        # 10
        "..BBBBLLBBBB....",
        # 11
        ".YYYYYYYYYYYY...",
        # 12
        "..YYYYYYYYYY....",
        # 13
        "...YYYYYYYY.....",
        # 14
        "................",
        # 15
        "................"
    ]
    
    # Color map with detailed 3D shading
    color_grid = [
        [None]*16 for _ in range(16)
    ]
    
    # Row 2
    color_grid[2][6] = Y0; color_grid[2][7] = Y1
    
    # Row 3
    color_grid[3][5] = Y1; color_grid[3][6] = Y0; color_grid[3][7] = Y1; color_grid[3][8] = Y2
    
    # Row 4
    color_grid[4][4] = Y1; color_grid[4][5] = Y1; color_grid[4][6] = Y0; color_grid[4][7] = Y1; color_grid[4][8] = Y2; color_grid[4][9] = Y3
    
    # Row 5
    color_grid[5][3] = Y1; color_grid[5][4] = Y1; color_grid[5][5] = Y1; color_grid[5][6] = Y0; color_grid[5][7] = Y2; color_grid[5][8] = Y2; color_grid[5][9] = Y3; color_grid[5][10] = Y4
    
    # Row 6
    color_grid[6][2] = Y1; color_grid[6][3] = Y1; color_grid[6][4] = Y2; color_grid[6][5] = Y2; color_grid[6][6] = Y1; color_grid[6][7] = Y2; color_grid[6][8] = Y3; color_grid[6][9] = Y3; color_grid[6][10] = Y4; color_grid[6][11] = Y5
    
    # Row 7
    color_grid[7][2] = Y2; color_grid[7][3] = Y2; color_grid[7][4] = Y2; color_grid[7][5] = Y2; color_grid[7][6] = Y2; color_grid[7][7] = Y3; color_grid[7][8] = Y3; color_grid[7][9] = Y4; color_grid[7][10] = Y4; color_grid[7][11] = Y5
    
    # Row 8
    color_grid[8][2] = Y3; color_grid[8][3] = Y3; color_grid[8][4] = Y3; color_grid[8][5] = Y3; color_grid[8][6] = Y3; color_grid[8][7] = Y3; color_grid[8][8] = Y4; color_grid[8][9] = Y4; color_grid[8][10] = Y5; color_grid[8][11] = Y6
    
    # Row 9 (Band & Headlamp upper)
    color_grid[9][2] = B1; color_grid[9][3] = B2; color_grid[9][4] = B3; color_grid[9][5] = B2; color_grid[9][6] = B1; 
    color_grid[9][7] = L1; color_grid[9][8] = L0; 
    color_grid[9][9] = B1; color_grid[9][10] = B2; color_grid[9][11] = B1
    
    # Row 10 (Band & Headlamp lower)
    color_grid[10][2] = B1; color_grid[10][3] = B1; color_grid[10][4] = B2; color_grid[10][5] = B2; color_grid[10][6] = B1; 
    color_grid[10][7] = L1; color_grid[10][8] = L2; 
    color_grid[10][9] = B1; color_grid[10][10] = B1; color_grid[10][11] = B1
    
    # Row 11 (Brim / Visor)
    color_grid[11][1] = Y1; color_grid[11][2] = Y2; color_grid[11][3] = Y2; color_grid[11][4] = Y2; color_grid[11][5] = Y1; 
    color_grid[11][6] = Y0; color_grid[11][7] = Y1; color_grid[11][8] = Y2; color_grid[11][9] = Y2; color_grid[11][10] = Y3; color_grid[11][11] = Y4; color_grid[11][12] = Y5
    
    # Row 12 (Brim rim)
    color_grid[12][2] = Y3; color_grid[12][3] = Y3; color_grid[12][4] = Y3; color_grid[12][5] = Y3; color_grid[12][6] = Y2; 
    color_grid[12][7] = Y3; color_grid[12][8] = Y3; color_grid[12][9] = Y4; color_grid[12][10] = Y4; color_grid[12][11] = Y5
    
    # Row 13 (Underside shadow)
    color_grid[13][3] = Y5; color_grid[13][4] = Y5; color_grid[13][5] = Y5; color_grid[13][6] = Y6; 
    color_grid[13][7] = Y6; color_grid[13][8] = Y6; color_grid[13][9] = Y6; color_grid[13][10] = Y6
    
    for y in range(16):
        for x in range(16):
            c = color_grid[y][x]
            if c is not None:
                img.putpixel((x, y), c)
                
    out_path = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "assets", "hearthholm", "textures", "item", "foreman_hardhat.png")
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    img.save(out_path)
    print("Saved foreman_hardhat.png to", out_path)

if __name__ == "__main__":
    generate_foreman_hardhat()
