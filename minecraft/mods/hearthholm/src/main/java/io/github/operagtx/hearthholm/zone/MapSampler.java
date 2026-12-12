package io.github.operagtx.hearthholm.zone;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;

/**
 * Wave VIS6: the surface of a map at one pixel per block (the cell grid samples one column per cell, which turns
 * houses into blobs). Each pixel is a vanilla packed map colour (colour id * 4 + brightness, 0 = unknown); the
 * brightness comes from the height step to the block north of it (relief and building shadows, as on a vanilla
 * map) and from the water depth.
 */
public final class MapSampler {
    /** Maps wider than this many blocks keep only the cell colours (no detail). */
    public static final int MAX_DETAIL = 384;

    private MapSampler() {}

    /** Detail pixels for a {@code blocks}x{@code blocks} area from (originX, originZ), or an empty array when it is too wide. */
    public static byte[] surface(ServerLevel level, int originX, int originZ, int blocks) {
        if (blocks <= 0 || blocks > MAX_DETAIL) return new byte[0];
        byte[] out = new byte[blocks * blocks];
        int[] northY = new int[blocks];
        java.util.Arrays.fill(northY, Integer.MIN_VALUE);
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int minY = level.getMinY();
        for (int dz = 0; dz < blocks; dz++) {
            int z = originZ + dz;
            for (int dx = 0; dx < blocks; dx++) {
                int x = originX + dx;
                if (!level.hasChunkAt(mp.set(x, minY, z))) { northY[dx] = Integer.MIN_VALUE; continue; }
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                BlockState st = level.getBlockState(mp.set(x, y, z));
                while (y > minY && (st.isAir() || st.getMapColor(level, mp) == MapColor.NONE)) st = level.getBlockState(mp.set(x, --y, z));
                MapColor color = st.getMapColor(level, mp.set(x, y, z));
                if (color == MapColor.NONE) { northY[dx] = y; continue; }
                MapColor.Brightness b;
                if (color == MapColor.WATER || st.getFluidState().is(Fluids.WATER)) {
                    int depth = 0;
                    while (depth < 10 && y - depth - 1 > minY && !level.getFluidState(mp.set(x, y - depth - 1, z)).isEmpty()) depth++;
                    double d = depth * 0.1 + ((dx + dz) & 1) * 0.2;
                    b = d < 0.5 ? MapColor.Brightness.HIGH : d > 0.9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                    color = MapColor.WATER;
                } else {
                    int north = northY[dx] == Integer.MIN_VALUE ? y : northY[dx];
                    int step = y - north;
                    double d = step * 0.8 + (((dx + dz) & 1) - 0.5) * 0.4;
                    b = step <= -3 ? MapColor.Brightness.LOWEST : d > 0.6 ? MapColor.Brightness.HIGH : d < -0.6 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                northY[dx] = y;
                out[dz * blocks + dx] = (byte) color.getPackedId(b);
            }
        }
        return out;
    }
}
