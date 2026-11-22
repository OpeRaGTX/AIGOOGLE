package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Reusable detour and alternative-approach routing helpers for settlers.
 *
 * <p>When a direct A* path fails, stops short, or gets wedged against a corner / U-shaped wall /
 * furniture piece, {@code SmartRouting} finds either:
 * <ol>
 *   <li>An unobstructed adjacent approach tile around the target ({@link #findReachableApproach}); or</li>
 *   <li>A reachable flanking / step-back detour waypoint ({@link #findDetourWaypoint}) that escapes the
 *       dead-end or obstacle before resuming toward the true destination.</li>
 * </ol>
 */
public final class SmartRouting {
    private SmartRouting() {}

    /** True if a settler can safely stand at {@code pos} (solid floor, 2 clear head/feet blocks, no hazards). */
    public static boolean isSafeStandPos(Level level, BlockPos pos, boolean requireIndoors) {
        if (!level.isLoaded(pos)) return false;
        if (requireIndoors && level.canSeeSky(pos)) return false;

        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState floor = level.getBlockState(pos.below());

        if (!isPassableForFeet(level, pos, feet)) return false;
        if (!head.getCollisionShape(level, pos.above()).isEmpty()) return false;
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) return false;
        if (isHazard(feet) || isHazard(floor)) return false;

        return floor.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    private static boolean isPassableForFeet(Level level, BlockPos pos, BlockState state) {
        if (state.getCollisionShape(level, pos).isEmpty()) return true;
        return state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock;
    }

    private static boolean isHazard(BlockState state) {
        return state.is(Blocks.LAVA)
                || state.is(Blocks.CACTUS)
                || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(BlockTags.FIRE)
                || state.is(BlockTags.CAMPFIRES);
    }

    /** Snaps {@code approx} vertically within [-2, +2] to the nearest safe stand position, or null. */
    public static @Nullable BlockPos snapToSafeGround(Level level, BlockPos approx, boolean requireIndoors) {
        int[] dys = {0, -1, 1, -2, 2};
        for (int dy : dys) {
            BlockPos cand = approx.above(dy);
            if (isSafeStandPos(level, cand, requireIndoors)) return cand;
        }
        return null;
    }

    /**
     * Tries to find a reachable path to an unobstructed stand tile around {@code target} within
     * {@code maxOffset} blocks — useful when the exact target block is occupied (e.g. chest in a corner,
     * chair against a wall, or crowded work block).
     */
    public static @Nullable Path findReachableApproach(SettlerEntity s, Vec3 target, int maxOffset) {
        Level level = s.level();
        BlockPos center = BlockPos.containing(target);
        boolean targetIndoors = !level.canSeeSky(center.above());

        List<BlockPos> candidates = new ArrayList<>();
        for (int dx = -maxOffset; dx <= maxOffset; dx++) {
            for (int dz = -maxOffset; dz <= maxOffset; dz++) {
                if (dx == 0 && dz == 0) continue;
                BlockPos snapped = snapToSafeGround(level, center.offset(dx, 0, dz), targetIndoors);
                if (snapped != null) candidates.add(snapped);
            }
        }
        // Prefer approach tiles closest to target, then closest to the settler
        candidates.sort(Comparator
                .comparingDouble((BlockPos p) -> p.distToCenterSqr(target))
                .thenComparingDouble(p -> p.distSqr(s.blockPosition())));

        int checked = 0;
        for (BlockPos cand : candidates) {
            if (++checked > 10) break;
            Path path = s.getNavigation().createPath(cand, 1);
            if (path != null && path.canReach()) {
                return path;
            }
        }
        return null;
    }

    /**
     * Computes a reachable flanking / step-back detour waypoint to get around a wall, corner, or U-shaped trap.
     * Alternates left/right preference on each {@code attempt} so settlers systematically explore both sides.
     */
    public static @Nullable BlockPos findDetourWaypoint(SettlerEntity s, Vec3 target, int attempt) {
        Level level = s.level();
        Vec3 pos = s.position();
        double dx = target.x - pos.x;
        double dz = target.z - pos.z;
        double len = Math.hypot(dx, dz);
        double fx, fz;
        if (len > 0.01) {
            fx = dx / len;
            fz = dz / len;
        } else {
            double yaw = Math.toRadians(s.getYRot());
            fx = -Math.sin(yaw);
            fz = Math.cos(yaw);
        }
        // Perpendicular vector (flanking left/right)
        double side = (attempt % 2 == 0) ? 1.0 : -1.0;
        double px = -fz * side;
        double pz = fx * side;

        boolean indoors = !level.canSeeSky(s.blockPosition().above());

        // Candidate offsets in (forward, side) coordinates:
        // early attempts try forward-flanking & side-steps; later attempts try wider flanks & stepping back out of U-traps
        double[][] patterns = (attempt < 2)
                ? new double[][]{
                        {2.0, 3.0}, {0.0, 3.0}, {3.0, 5.0}, {0.0, 5.0},
                        {-2.0, 3.0}, {2.0, -3.0}, {0.0, -3.0}, {-2.0, -3.0}
                }
                : new double[][]{
                        {-2.5, 4.0}, {0.0, 6.0}, {3.0, 7.0}, {-3.0, 6.0},
                        {-2.5, -4.0}, {0.0, -6.0}, {3.0, -7.0}, {-4.0, 0.0}
                };

        BlockPos bestWp = null;
        double bestScore = Double.MAX_VALUE;
        BlockPos startBlock = s.blockPosition();

        for (double[] pat : patterns) {
            int cx = (int) Math.round(pos.x + fx * pat[0] + px * pat[1]);
            int cz = (int) Math.round(pos.z + fz * pat[0] + pz * pat[1]);
            BlockPos snapped = snapToSafeGround(level, new BlockPos(cx, startBlock.getY(), cz), indoors);
            if (snapped == null || snapped.distSqr(startBlock) < 2.25) continue;

            Path path = s.getNavigation().createPath(snapped, 1);
            if (path == null || !path.canReach()) continue;

            // Score: lower is better (prefer points closer to target, while escaping dead-ends on later attempts)
            double distToTarget = snapped.distToCenterSqr(target);
            double score = (attempt >= 2) ? distToTarget * 0.5 - snapped.distSqr(startBlock) : distToTarget;
            if (score < bestScore) {
                bestScore = score;
                bestWp = snapped;
            }
        }
        return bestWp;
    }
}
