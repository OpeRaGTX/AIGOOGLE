package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Modular, non-oscillating navigation &amp; obstacle-recovery helpers for settlers.
 *
 * <p>Provides three targeted recovery tools used by {@link io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo}
 * ONLY when direct A* pathfinding cannot make progress:
 * <ol>
 *   <li>{@link #findReachableApproach}: finds a clean, reachable stand tile beside a solid target
 *       block (chair, chest, bed, barrel, workbench);</li>
 *   <li>{@link #findBuildingDoorway}: finds a reachable door, palisade gate, or fence gate between
 *       the settler and a target behind a wall so settlers walk cleanly around buildings instead of
 *       staring at exterior walls;</li>
 *   <li>{@link #findWallFollowWaypoint}: computes a committed one-sided wall-following waypoint
 *       that avoids previously visited tiles and never traps settlers under roof eaves.</li>
 * </ol>
 */
public final class SmartRouting {
    private SmartRouting() {}

    /** True if a settler can safely stand at {@code pos} (solid floor, 2 clear feet/head blocks, no hazards). */
    public static boolean isSafeStandPos(Level level, BlockPos pos) {
        return isSafeStandPos(level, pos, false);
    }

    /** True if a settler can safely stand at {@code pos}; optionally requires a roof overhead. */
    public static boolean isSafeStandPos(Level level, BlockPos pos, boolean requireIndoors) {
        if (!level.isLoaded(pos)) return false;
        if (requireIndoors && level.canSeeSky(pos)) return false;

        BlockState feet = level.getBlockState(pos);
        BlockState head = level.getBlockState(pos.above());
        BlockState floor = level.getBlockState(pos.below());

        if (!isPassableForFeet(level, pos, feet)) return false;
        if (!isPassableForHead(level, pos.above(), head)) return false;
        if (!level.getFluidState(pos).isEmpty() || !level.getFluidState(pos.above()).isEmpty()) return false;
        if (isHazard(feet) || isHazard(floor)) return false;

        return floor.isFaceSturdy(level, pos.below(), Direction.UP);
    }

    private static boolean isPassableForFeet(Level level, BlockPos pos, BlockState state) {
        if (state.getCollisionShape(level, pos).isEmpty()) return true;
        return isPassableDoorOrGate(state);
    }

    private static boolean isPassableForHead(Level level, BlockPos pos, BlockState state) {
        if (state.getCollisionShape(level, pos).isEmpty()) return true;
        return state.getBlock() instanceof DoorBlock;
    }

    public static boolean isPassableDoorOrGate(BlockState state) {
        if (state.getBlock() instanceof PalisadeGateBlock) return true;
        return DoorBlock.isWoodenDoor(state);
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
     * Finds a reachable path to an unobstructed stand tile around {@code target} within
     * {@code maxOffset} blocks — used when the exact target block is solid (chest, chair, bed, keg)
     * or inside a fenced livestock pen / apiary (where settlers stand up to 5-6 blocks away outside the fence).
     */
    public static @Nullable Path findReachableApproach(SettlerEntity s, Vec3 target, int maxOffset) {
        Level level = s.level();
        BlockPos center = BlockPos.containing(target);
        int clamped = Math.max(1, Math.min(maxOffset, 5));

        List<BlockPos> candidates = new ArrayList<>();
        for (int dx = -clamped; dx <= clamped; dx++) {
            for (int dz = -clamped; dz <= clamped; dz++) {
                if (dx == 0 && dz == 0) continue;
                if (dx * dx + dz * dz > clamped * clamped) continue;
                BlockPos snapped = snapToSafeGround(level, center.offset(dx, 0, dz), false);
                if (snapped != null && Math.abs(snapped.getY() - center.getY()) <= 2) {
                    candidates.add(snapped);
                }
            }
        }
        // Prefer approach tiles closest to target (same Y first), then closest to settler
        candidates.sort(Comparator
                .comparingInt((BlockPos p) -> Math.abs(p.getY() - center.getY()))
                .thenComparingDouble(p -> p.distToCenterSqr(target))
                .thenComparingDouble(p -> p.distSqr(s.blockPosition())));

        // One multi-target A* per tier instead of one search per tile: a failed search walks the
        // whole node budget, so 20 single searches could stall a tick for ~100 ms (W4 perf probe).
        // Tier 1 = tiles touching the target at its own height; tier 2 = the rest of the best 20.
        Set<BlockPos> near = new HashSet<>();
        Set<BlockPos> rest = new HashSet<>();
        for (int i = 0; i < candidates.size() && i < 20; i++) {
            BlockPos cand = candidates.get(i);
            boolean touching = cand.getY() == center.getY()
                    && Math.abs(cand.getX() - center.getX()) <= 1 && Math.abs(cand.getZ() - center.getZ()) <= 1;
            (touching ? near : rest).add(cand);
        }
        for (Set<BlockPos> tier : List.of(near, rest)) {
            if (tier.isEmpty()) continue;
            Path path = s.getNavigation().createPath(tier, 0);
            if (path != null && path.canReach()) {
                return path;
            }
        }
        return null;
    }

    /**
     * When a settler is blocked by a building wall or palisade fence, searches for the nearest
     * reachable wooden door, palisade gate, or fence gate near the target so the settler walks
     * cleanly around the wall to the actual entrance instead of staring at the wall.
     */
    public static @Nullable BlockPos findBuildingDoorway(
            SettlerEntity s,
            Vec3 target,
            Collection<BlockPos> excluded
    ) {
        Level level = s.level();
        BlockPos targetPos = BlockPos.containing(target);
        BlockPos settlerPos = s.blockPosition();

        // Search around the target (and if far, around the settler too) at roughly matching elevation
        int radius = 12;
        List<BlockPos> doors = new ArrayList<>();
        collectDoorwaysAround(level, targetPos, radius, settlerPos.getY(), doors);
        if (doors.isEmpty() && settlerPos.distSqr(targetPos) > 100) {
            collectDoorwaysAround(level, settlerPos, 10, settlerPos.getY(), doors);
        }
        if (doors.isEmpty()) return null;

        // Sort by total detour cost (distance from settler + distance from doorway to target)
        doors.sort(Comparator.comparingDouble(
                d -> Math.sqrt(d.distSqr(settlerPos)) + Math.sqrt(d.distToCenterSqr(target))));

        int checked = 0;
        for (BlockPos door : doors) {
            if (isNearAny(door, excluded, 4.0)) continue;
            if (door.distSqr(settlerPos) < 2.25) continue;
            if (++checked > 8) break;

            // Check that the settler can actually path to the doorway itself
            Path toDoor = s.getNavigation().createPath(door, 1);
            if (toDoor != null && toDoor.canReach()) {
                return door;
            }
        }
        return null;
    }

    private static void collectDoorwaysAround(
            Level level,
            BlockPos center,
            int radius,
            int refY,
            List<BlockPos> out
    ) {
        for (int dy = -2; dy <= 2; dy++) {
            int y = center.getY() + dy;
            if (Math.abs(y - refY) > 4) continue;
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    BlockPos p = new BlockPos(center.getX() + dx, y, center.getZ() + dz);
                    if (!level.isLoaded(p)) continue;
                    BlockState st = level.getBlockState(p);
                    if (!isPassableDoorOrGate(st)) continue;
                    if (st.getBlock() instanceof DoorBlock
                            && st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                            && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
                        continue;
                    }
                    out.add(p.immutable());
                }
            }
        }
    }

    /**
     * Legacy overload retained for compatibility; delegates to one-sided wall-following without
     * the indoor/overhang trap.
     */
    public static @Nullable BlockPos findDetourWaypoint(SettlerEntity s, Vec3 target, int attempt) {
        int side = (attempt % 2 == 0) ? 1 : -1;
        return findWallFollowWaypoint(s, target, side, attempt / 2, List.of());
    }

    /**
     * Computes a committed one-sided wall-following waypoint (LEFT {@code side=+1} or RIGHT {@code side=-1})
     * to get around a corner, flower box, fence, or U-shaped obstacle. Never enforces {@code requireIndoors}
     * (so roof overhangs never trap settlers) and skips positions near {@code visited} to prevent oscillation.
     */
    public static @Nullable BlockPos findWallFollowWaypoint(
            SettlerEntity s,
            Vec3 target,
            int preferredSide,
            int stage,
            Collection<BlockPos> visited
    ) {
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

        double side = preferredSide >= 0 ? 1.0 : -1.0;
        double px = -fz * side;
        double pz = fx * side;

        // Stage 0: modest flank around an obstacle; Stage 1+: wider flank or step back out of a U-corner
        double[][] patterns = (stage == 0)
                ? new double[][]{
                        {2.0, 3.5}, {0.0, 4.0}, {4.0, 5.0}, {-2.0, 3.5}
                }
                : new double[][]{
                        {0.0, 6.5}, {-2.5, 5.0}, {3.5, 7.5}, {-4.0, 2.5}, {-4.5, 0.0}
                };

        BlockPos startBlock = s.blockPosition();
        BlockPos bestWp = null;
        double bestScore = Double.MAX_VALUE;

        for (double[] pat : patterns) {
            int cx = (int) Math.round(pos.x + fx * pat[0] + px * pat[1]);
            int cz = (int) Math.round(pos.z + fz * pat[0] + pz * pat[1]);
            // Never requireIndoors: settlers under roof eaves must be free to step out into the yard!
            BlockPos snapped = snapToSafeGround(level, new BlockPos(cx, startBlock.getY(), cz), false);
            if (snapped == null || snapped.distSqr(startBlock) < 4.0) continue;
            if (isNearAny(snapped, visited, 6.25)) continue;

            Path path = s.getNavigation().createPath(snapped, 0);
            if (path == null || !path.canReach()) continue;

            double distToTarget = snapped.distToCenterSqr(target);
            double score = (stage > 0) ? distToTarget * 0.6 - snapped.distSqr(startBlock) * 0.5 : distToTarget;
            if (score < bestScore) {
                bestScore = score;
                bestWp = snapped;
            }
        }
        return bestWp;
    }

    private static boolean isNearAny(BlockPos p, Collection<BlockPos> list, double distSqrThreshold) {
        for (BlockPos o : list) {
            if (p.distSqr(o) <= distSqrThreshold) return true;
        }
        return false;
    }
}
