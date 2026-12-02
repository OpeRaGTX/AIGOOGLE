package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.BuiltStructure;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave S2: finds a flat, clear, natural-only plot inside the settlement territory for an autonomous council build.
 * Runs incrementally up to {@link Balance#COUNCIL_PLOT_CHECKS} candidate checks per council session and never touches
 * existing structures, player blocks, farmland, dirt paths, work zones, queued builds, trees or unloaded chunks.
 */
public final class PlotFinder {
    public enum Status { FOUND, PENDING, EXHAUSTED }

    public record Result(Status status, @Nullable BlockPos origin, Direction facing) {}

    private static final class Cursor {
        final Identifier bpId;
        final int radius;
        final List<long[]> offsets;
        int index;

        Cursor(Identifier bpId, int radius, List<long[]> offsets) {
            this.bpId = bpId;
            this.radius = radius;
            this.offsets = offsets;
        }
    }

    private static final int GRID_STEP = 3, MIN_DIST = 10, EDGE_MARGIN = 8, PAD = 2, REJECT_DIST_SQ = 64;
    private static final Map<UUID, Cursor> CURSORS = new HashMap<>();

    private PlotFinder() {}

    public static void reset() {
        CURSORS.clear();
    }

    public static void clear(UUID settlementId) {
        CURSORS.remove(settlementId);
    }

    /**
     * Strict whitelist of natural terrain/flora blocks allowed on and immediately around a council build plot.
     * Forbids logs, leaves, saplings, farmland, dirt paths, crops, liquids, block entities and all player/mod blocks.
     */
    public static boolean isNatural(BlockState s) {
        if (s.isAir()) return true;
        if (s.hasBlockEntity() || !s.getFluidState().isEmpty()) return false;
        Block b = s.getBlock();
        if (b == Blocks.FARMLAND || b == Blocks.DIRT_PATH) return false;
        if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.SAPLINGS) || s.is(BlockTags.CROPS)) return false;
        return b == Blocks.GRASS_BLOCK || b == Blocks.DIRT || b == Blocks.COARSE_DIRT
                || b == Blocks.PODZOL || b == Blocks.ROOTED_DIRT
                || b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.ANDESITE
                || b == Blocks.DIORITE || b == Blocks.GRANITE || b == Blocks.TUFF || b == Blocks.CALCITE
                || b == Blocks.SAND || b == Blocks.RED_SAND || b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE
                || b == Blocks.GRAVEL || b == Blocks.CLAY || b == Blocks.SNOW || b == Blocks.SNOW_BLOCK
                || b == Blocks.SHORT_GRASS || b == Blocks.TALL_GRASS || b == Blocks.FERN || b == Blocks.LARGE_FERN
                || b == Blocks.DEAD_BUSH || b == Blocks.BUSH
                || b == Blocks.BROWN_MUSHROOM || b == Blocks.RED_MUSHROOM
                || b == Blocks.PINK_PETALS || b == Blocks.WILDFLOWERS || b == Blocks.LEAF_LITTER
                || s.is(BlockTags.SMALL_FLOWERS) || s.is(BlockTags.FLOWERS);
    }

    public static boolean isSolidNaturalGround(BlockState s) {
        return isNatural(s) && !s.isAir() && s.isSolidRender();
    }

    /**
     * In {@link Blueprint#toWorld}, row z = 0 (front/door) faces {@code facing.getOpposite()}.
     * Picking {@code facing} away from {@code center} guarantees the door faces toward the settlement center.
     */
    public static Direction facingTowardCenter(BlockPos center, int x, int z) {
        int dx = x - center.getX(), dz = z - center.getZ();
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0 ? Direction.SOUTH : Direction.NORTH;
    }

    public static Result step(ServerLevel level, Settlement st, Blueprint bp) {
        int r = st.radius();
        Cursor cur = CURSORS.get(st.id);
        if (cur == null || !cur.bpId.equals(bp.id()) || cur.radius != r) {
            cur = new Cursor(bp.id(), r, buildOffsets(r));
            CURSORS.put(st.id, cur);
        }
        if (cur.offsets.isEmpty()) {
            CURSORS.remove(st.id);
            return new Result(Status.EXHAUSTED, null, Direction.SOUTH);
        }

        List<AABB> forbidden = collectForbidden(level, st);
        int limit = Math.max(1, Balance.COUNCIL_PLOT_CHECKS);
        int checks = 0;

        BlockPos bestOrigin = null;
        Direction bestFacing = Direction.SOUTH;
        double bestScore = Double.NEGATIVE_INFINITY;

        while (cur.index < cur.offsets.size() && checks < limit) {
            long[] off = cur.offsets.get(cur.index++);
            checks++;
            int cx = st.center.getX() + (int) off[0];
            int cz = st.center.getZ() + (int) off[1];
            Direction facing = facingTowardCenter(st.center, cx, cz);

            AABB rawBox = bp.worldBox(new BlockPos(cx, st.center.getY(), cz), facing);
            int minX = (int) Math.floor(rawBox.minX);
            int maxX = (int) Math.floor(rawBox.maxX);
            int minZ = (int) Math.floor(rawBox.minZ);
            int maxZ = (int) Math.floor(rawBox.maxZ);

            // Reject proximity to cancelled plots
            if (nearRejected(st, cx, cz, minX, maxX, minZ, maxZ)) continue;

            // Entire inflated box (2-block margin) must fit inside settlement claim and avoid T1 closed cells
            if (!cornersInside(level, st, cx, cz, minX - PAD, maxX + PAD - 1, minZ - PAD, maxZ + PAD - 1)) continue;
            if (io.github.operagtx.hearthholm.settlement.TerritoryMask.intersectsClosed(st, minX - PAD, maxX + PAD - 1, minZ - PAD, maxZ + PAD - 1)) continue;

            // Must not overlap any building, queue project, construction stake, work site preview or POI
            if (intersectsXZ(forbidden, minX - PAD, minZ - PAD, maxX + PAD, maxZ + PAD)) continue;

            // Skip if any needed chunk (with margin) is unloaded — never force-load chunks
            if (!chunksLoaded(level, minX - PAD, maxX + PAD - 1, minZ - PAD, maxZ + PAD - 1)) continue;

            // Footprint height stability and no trees/leaves overhead
            int minH = Integer.MAX_VALUE, maxH = Integer.MIN_VALUE;
            boolean flatOk = true;
            for (int x = minX; x < maxX && flatOk; x++) {
                for (int z = minZ; z < maxZ; z++) {
                    int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                    int leafH = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                    if (leafH > h) {
                        flatOk = false;
                        break;
                    }
                    if (h < minH) minH = h;
                    if (h > maxH) maxH = h;
                    if (maxH - minH > Balance.COUNCIL_PLOT_MAX_STEP) {
                        flatOk = false;
                        break;
                    }
                }
            }
            if (!flatOk || minH == Integer.MAX_VALUE) continue;

            int stakeH = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
            if (Math.abs(stakeH - minH) > Balance.COUNCIL_PLOT_MAX_STEP) continue;

            BlockPos origin = new BlockPos(cx, minH, cz);
            int floorY = minH - 1;

            // Sub-floor (below blueprint y=0) must be >= 90% solid natural ground
            int area = (maxX - minX) * (maxZ - minZ);
            int solid = 0;
            for (int x = minX; x < maxX; x++) {
                for (int z = minZ; z < maxZ; z++) {
                    if (isSolidNaturalGround(level.getBlockState(new BlockPos(x, floorY - 1, z)))) solid++;
                }
            }
            if (solid * 100 < area * 90) continue;

            // Strict natural blocks across footprint + 2-block margin (catches flush farmland/paths/floors & above)
            if (!volumeNatural(level, minX - PAD, maxX + PAD - 1, minZ - PAD, maxZ + PAD - 1, floorY, floorY + bp.height())) {
                continue;
            }

            double dist = Math.sqrt((double) off[0] * off[0] + (double) off[1] * off[1]);
            double score = -dist * 2.0 - (maxH - minH) * 15.0 + (nearDirtPath(level, minX, maxX, minZ, maxZ) ? 20.0 : 0.0);
            if (score > bestScore) {
                bestScore = score;
                bestOrigin = origin;
                bestFacing = facing;
            }
        }

        if (bestOrigin != null) {
            CURSORS.remove(st.id);
            return new Result(Status.FOUND, bestOrigin, bestFacing);
        }
        if (cur.index >= cur.offsets.size()) {
            CURSORS.remove(st.id);
            return new Result(Status.EXHAUSTED, null, Direction.SOUTH);
        }
        return new Result(Status.PENDING, null, Direction.SOUTH);
    }

    private static List<long[]> buildOffsets(int radius) {
        int maxR = Math.max(MIN_DIST, radius - EDGE_MARGIN);
        List<long[]> list = new ArrayList<>();
        for (int dx = -maxR; dx <= maxR; dx += GRID_STEP) {
            for (int dz = -maxR; dz <= maxR; dz += GRID_STEP) {
                int d2 = dx * dx + dz * dz;
                if (d2 < MIN_DIST * MIN_DIST || d2 > maxR * maxR) continue;
                list.add(new long[]{dx, dz, d2});
            }
        }
        list.sort(Comparator.comparingLong(a -> a[2]));
        return list;
    }

    private static List<AABB> collectForbidden(ServerLevel level, Settlement st) {
        List<AABB> out = new ArrayList<>();
        for (BuiltStructure bs : st.builtStructures) {
            AABB box = bs.worldBox();
            if (box != null) out.add(box);
        }
        for (BuildingRecord b : st.buildings) {
            int minX = b.anchor().getX(), minZ = b.anchor().getZ(), maxX = minX, maxZ = minZ;
            for (BlockPos p : b.beds()) {
                minX = Math.min(minX, p.getX()); minZ = Math.min(minZ, p.getZ());
                maxX = Math.max(maxX, p.getX()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.containers()) {
                minX = Math.min(minX, p.getX()); minZ = Math.min(minZ, p.getZ());
                maxX = Math.max(maxX, p.getX()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.stations()) {
                minX = Math.min(minX, p.getX()); minZ = Math.min(minZ, p.getZ());
                maxX = Math.max(maxX, p.getX()); maxZ = Math.max(maxZ, p.getZ());
            }
            for (BlockPos p : b.cradles()) {
                minX = Math.min(minX, p.getX()); minZ = Math.min(minZ, p.getZ());
                maxX = Math.max(maxX, p.getX()); maxZ = Math.max(maxZ, p.getZ());
            }
            int span = Math.max(4, (int) Math.ceil(Math.sqrt(Math.max(1, b.size()) / 2.0)));
            out.add(new AABB(minX - span, 0, minZ - span, maxX + span + 1, 1, maxZ + span + 1));
        }
        for (BuildProject p : st.buildQueue) {
            Blueprint bp = p.blueprint();
            if (bp != null) out.add(bp.worldBox(p.origin, p.facing));
        }
        for (Settlement.SiteRecord sr : st.sites) {
            out.add(new AABB(sr.pos().getX() - 1, 0, sr.pos().getZ() - 1, sr.pos().getX() + 2, 1, sr.pos().getZ() + 2));
            if (level.isLoaded(sr.pos()) && level.getBlockEntity(sr.pos()) instanceof WorkSiteBlockEntity w) {
                AABB prev = w.type().preview().apply(w);
                if (prev != null) out.add(prev);
                if (sr.type().equals(WorkSiteTypes.CONSTRUCTION_ID)) {
                    Blueprint sbp = io.github.operagtx.hearthholm.blueprint.BlueprintLibrary.byIndex(w.option("blueprint"));
                    if (sbp != null) out.add(sbp.worldBox(w.getBlockPos(), w.facing()));
                }
            }
        }
        addPoi(out, st.center);
        for (BlockPos p : st.ledgers) addPoi(out, p);
        for (BlockPos p : st.bells) addPoi(out, p);
        for (BlockPos p : st.gates) addPoi(out, p);
        for (BlockPos p : st.noticeBoards) addPoi(out, p);
        for (BlockPos p : st.civic.markets) addPoi(out, p);
        for (BlockPos p : st.civic.decor) addPoi(out, p);
        return out;
    }

    private static void addPoi(List<AABB> out, @Nullable BlockPos p) {
        if (p != null) out.add(new AABB(p.getX() - 1, 0, p.getZ() - 1, p.getX() + 2, 1, p.getZ() + 2));
    }

    private static boolean nearRejected(Settlement st, int cx, int cz, int minX, int maxX, int minZ, int maxZ) {
        if (st.rejectedPlots.isEmpty()) return false;
        int midX = (minX + maxX) / 2, midZ = (minZ + maxZ) / 2;
        for (RejectedPlot rp : st.rejectedPlots) {
            int rx = rp.pos().getX(), rz = rp.pos().getZ();
            int dx1 = rx - cx, dz1 = rz - cz;
            int dx2 = rx - midX, dz2 = rz - midZ;
            if (dx1 * dx1 + dz1 * dz1 < REJECT_DIST_SQ || dx2 * dx2 + dz2 * dz2 < REJECT_DIST_SQ) return true;
        }
        return false;
    }

    private static boolean cornersInside(ServerLevel level, Settlement st, int cx, int cz,
                                         int x0, int x1, int z0, int z1) {
        int y = st.center.getY();
        return st.contains(level.dimension(), new BlockPos(cx, y, cz))
                && st.contains(level.dimension(), new BlockPos(x0, y, z0))
                && st.contains(level.dimension(), new BlockPos(x0, y, z1))
                && st.contains(level.dimension(), new BlockPos(x1, y, z0))
                && st.contains(level.dimension(), new BlockPos(x1, y, z1));
    }

    private static boolean intersectsXZ(List<AABB> forbidden, double x0, double z0, double x1, double z1) {
        for (AABB b : forbidden) {
            if (b.maxX > x0 && b.minX < x1 && b.maxZ > z0 && b.minZ < z1) return true;
        }
        return false;
    }

    private static boolean chunksLoaded(ServerLevel level, int x0, int x1, int z0, int z1) {
        int minCx = x0 >> 4, maxCx = x1 >> 4;
        int minCz = z0 >> 4, maxCz = z1 >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (level.getChunkSource().getChunkNow(cx, cz) == null) return false;
            }
        }
        return true;
    }

    private static boolean volumeNatural(ServerLevel level, int x0, int x1, int z0, int z1, int floorY, int topY) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                int surfH = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                int leafH = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
                if (leafH > surfH) return false;
                pos.set(x, surfH - 1, z);
                if (!isNatural(level.getBlockState(pos))) return false;
                int yStart = Math.min(floorY, surfH - 1);
                int yEnd = Math.max(topY, surfH + 3);
                for (int y = yStart; y <= yEnd; y++) {
                    pos.set(x, y, z);
                    if (!isNatural(level.getBlockState(pos))) return false;
                }
            }
        }
        return true;
    }

    private static boolean nearDirtPath(ServerLevel level, int minX, int maxX, int minZ, int maxZ) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = minX - 6; x <= maxX + 5; x += 2) {
            for (int z = minZ - 6; z <= maxZ + 5; z += 2) {
                if (x >= minX && x < maxX && z >= minZ && z < maxZ) continue;
                int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
                pos.set(x, h - 1, z);
                if (level.getBlockState(pos).is(Blocks.DIRT_PATH)) return true;
            }
        }
        return false;
    }
}
