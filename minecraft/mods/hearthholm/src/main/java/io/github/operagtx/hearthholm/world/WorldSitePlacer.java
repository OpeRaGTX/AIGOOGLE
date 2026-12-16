package io.github.operagtx.hearthholm.world;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.quest.AshLair;
import io.github.operagtx.hearthholm.world.capital.CapitalState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;

/**
 * Shared world-structure placement utilities reused by both Ashborn forts (G2)
 * and neighbour villages (G3): region grid coords, chunk readiness, terrain flatness,
 * non-natural block safety checks, dirt foundation fill, and instant blueprint stamping.
 */
public final class WorldSitePlacer {
    public static final Direction[] FACINGS = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    private WorldSitePlacer() {}

    public static int regionCoord(int chunkCoord, int regionChunks) {
        return Math.floorDiv(chunkCoord, Math.max(8, regionChunks));
    }

    public static long packRegion(int rx, int rz) {
        return ((long) rx << 32) | (rz & 0xffffffffL);
    }

    public static int regionX(long key) {
        return (int) (key >> 32);
    }

    public static int regionZ(long key) {
        return (int) key;
    }

    /** True when every chunk covered by a rotated blueprint around {@code stake} + 8-block margin is already loaded. */
    public static boolean footprintChunksLoaded(ServerLevel level, Blueprint bp, BlockPos stake) {
        int span = Math.max(bp.width(), bp.depth()) + 8;
        int minChunkX = (stake.getX() - span) >> 4;
        int maxChunkX = (stake.getX() + span) >> 4;
        int minChunkZ = (stake.getZ() - span) >> 4;
        int maxChunkZ = (stake.getZ() + span) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) return false;
            }
        }
        return true;
    }

    /** Synchronously ensures chunks for an explicit placement (tests / API calls). */
    public static void ensureChunks(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing) {
        BlockPos a = bp.toWorld(stake, facing, 0, 1, 0);
        BlockPos b = bp.toWorld(stake, facing, bp.width() - 1, 1, bp.depth() - 1);
        int minCx = (Math.min(a.getX(), b.getX()) - 4) >> 4;
        int maxCx = (Math.max(a.getX(), b.getX()) + 4) >> 4;
        int minCz = (Math.min(a.getZ(), b.getZ()) - 4) >> 4;
        int maxCz = (Math.max(a.getZ(), b.getZ()) + 4) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    public static BlockPos footprintCenter(Blueprint bp, BlockPos stake, Direction facing) {
        return bp.toWorld(stake, facing, bp.width() / 2, 1, bp.depth() / 2);
    }

    public static boolean isNonNatural(BlockState state) {
        if (state.isAir()) return false;
        Block b = state.getBlock();
        if (Hearthholm.MOD_ID.equals(BuiltInRegistries.BLOCK.getKey(b).getNamespace())) return true;
        return state.is(BlockTags.PLANKS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.BEDS)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.WOODEN_FENCES)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.IMPERMEABLE)
                || state.is(BlockTags.STONE_BRICKS)
                || b instanceof IronBarsBlock
                || b == Blocks.COBBLESTONE
                || b == Blocks.BRICKS
                || b == Blocks.CRAFTING_TABLE
                || b == Blocks.FURNACE
                || b == Blocks.TORCH
                || b == Blocks.WALL_TORCH
                || b == Blocks.LANTERN
                || b == Blocks.CHEST
                || b == Blocks.BARREL;
    }

    /**
     * Validates dry terrain, ocean/river exclusion, height spread {@code <= maxHeightSpread},
     * and optionally absence of block entities or player-placed blocks inside the box.
     *
     * @return median surface Y on success, or {@code Integer.MIN_VALUE} if unsafe.
     */
    public static int validateTerrainAndSafety(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing,
                                               int maxHeightSpread, boolean checkSafety) {
        BlockPos a = bp.toWorld(stake, facing, 0, 1, 0);
        BlockPos b = bp.toWorld(stake, facing, bp.width() - 1, 1, bp.depth() - 1);
        int minX = Math.min(a.getX(), b.getX());
        int maxX = Math.max(a.getX(), b.getX());
        int minZ = Math.min(a.getZ(), b.getZ());
        int maxZ = Math.max(a.getZ(), b.getZ());

        // Loading chunks for a build can itself enqueue new forts/villages. Reserve the entire site,
        // not just the current world spawn (which changes only after successful construction).
        if (level.dimension() == Level.OVERWORLD && CapitalState.get(level.getServer()).overlaps(minX, minZ, maxX, maxZ))
            return Integer.MIN_VALUE;

        if (!level.hasChunksAt(new BlockPos(minX - 2, level.getMinY(), minZ - 2),
                new BlockPos(maxX + 2, level.getMaxY() - 1, maxZ + 2))) {
            return Integer.MIN_VALUE;
        }

        int count = (maxX - minX + 1) * (maxZ - minZ + 1);
        int[] ys = new int[count];
        int idx = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int y = AshLair.groundY(level, x, z);
                BlockPos col = new BlockPos(x, y, z);
                if (!level.getFluidState(col).isEmpty() || !level.getFluidState(col.below()).isEmpty()
                        || !level.getFluidState(col.below(2)).isEmpty()) {
                    return Integer.MIN_VALUE;
                }
                if (level.getBiome(col).is(BiomeTags.IS_OCEAN) || level.getBiome(col).is(BiomeTags.IS_RIVER)) {
                    return Integer.MIN_VALUE;
                }
                ys[idx++] = y;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
            }
        }
        if (maxY - minY > maxHeightSpread) return Integer.MIN_VALUE;

        if (checkSafety) {
            int scanMinY = Math.max(level.getMinY(), minY - 2);
            int scanMaxY = Math.min(level.getMaxY() - 1, maxY + bp.height() + 2);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = scanMinY; y <= scanMaxY; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (level.getBlockEntity(p) != null || isNonNatural(level.getBlockState(p))) {
                            return Integer.MIN_VALUE;
                        }
                    }
                }
            }
        }

        Arrays.sort(ys);
        return ys[ys.length / 2];
    }

    /** Builds dirt foundation under layer 0, clears tree canopy above, then stamps the blueprint ops. */
    public static void placeBlueprintWithFoundation(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing) {
        for (int x = 0; x < bp.width(); x++) {
            for (int z = 0; z < bp.depth(); z++) {
                BlockPos baseCell = bp.toWorld(stake, facing, x, 0, z);
                for (int k = 1; k <= 16; k++) {
                    BlockPos q = baseCell.below(k);
                    if (level.getBlockEntity(q) != null) break;
                    BlockState cur = level.getBlockState(q);
                    if (cur.isAir() || !cur.getFluidState().isEmpty() || cur.canBeReplaced()
                            || cur.is(BlockTags.LEAVES) || cur.is(BlockTags.LOGS)) {
                        level.setBlock(q, Blocks.DIRT.defaultBlockState(), 2);
                    } else {
                        break;
                    }
                }
                for (int dy = bp.height(); dy <= bp.height() + 6; dy++) {
                    BlockPos top = baseCell.above(dy);
                    BlockState cur = level.getBlockState(top);
                    if (cur.is(BlockTags.LOGS) || cur.is(BlockTags.LEAVES)) {
                        level.setBlock(top, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        var ops = bp.ops(stake, facing);
        for (var op : ops) {
            if (!op.clear()) continue;
            if (level.getBlockEntity(op.pos()) != null) continue;
            level.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2);
        }
        for (var op : ops) {
            if (op.clear()) continue;
            if (level.getBlockEntity(op.pos()) != null) continue;
            level.setBlock(op.pos(), op.state(), 2);
            if (op.companionPos() != null && level.getBlockEntity(op.companionPos()) == null) {
                level.setBlock(op.companionPos(), op.companionState(), 2);
            }
        }
    }
}
