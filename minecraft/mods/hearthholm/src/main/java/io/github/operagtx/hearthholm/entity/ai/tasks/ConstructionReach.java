package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Construction reach &amp; elevated-block approach helpers used exclusively by {@link PlaceBlock}
 * and {@link BreakBlock}.
 *
 * <p>Keeps normal settler navigation ({@link MoveTo} / {@link SmartRouting}) completely untouched
 * while allowing {@link Professions#BUILDER} settlers to place and clear high roof ridges,
 * gables, chimneys, and upper walls cleanly from the nearest ground spot beside the building
 * (or via a fast scaffold-hop fallback for ultra-tall towers) instead of circling the house.
 */
final class ConstructionReach {
    /** Max ticks a builder walks toward an elevated block before using a scaffold-hop fallback. */
    static final int BUILDER_APPROACH_TIMEOUT = 100;

    private ConstructionReach() {}

    static boolean isBuilder(SettlerEntity s) {
        return s.professionId().equals(Professions.BUILDER.id());
    }

    /** True if {@code s} can reach {@code pos} for block placement/clearing. */
    static boolean canReach(SettlerEntity s, BlockPos pos) {
        return isBuilder(s) ? s.canReachForBuild(pos) : s.canReach(pos);
    }

    /**
     * Builds the approach {@link MoveTo} task for {@code pos}.
     * For non-builders, returns the exact standard {@code MoveTo.block(pos, 2.0)}.
     * For builders working on elevated roof/chimney blocks ({@code pos.y > settler.y + 2}),
     * picks the closest safe standing spot to the builder that is ALREADY within construction
     * reach of {@code pos}, preventing the builder from circling around walls or ping-ponging
     * inside/outside doorways between roof blocks.
     */
    static MoveTo createApproach(SettlerEntity s, BlockPos pos) {
        if (!isBuilder(s)) {
            return MoveTo.block(pos, 2.0);
        }
        BlockPos walkTarget = chooseClosestStandSpotInReach(s, pos);
        double stopRange = walkTarget.equals(pos) ? 3.5 : 2.5;
        return MoveTo.block(walkTarget, stopRange);
    }

    /**
     * Last-resort hop when walking could not bring {@code s} into reach of {@code pos}.
     * Builders use {@link SettlerEntity#hopNearBuild(BlockPos)} which supports elevated roofs/scaffolds;
     * non-builders keep the strict ground-level {@link SettlerEntity#hopNear(BlockPos)}.
     */
    static boolean hopToWork(SettlerEntity s, BlockPos pos) {
        return isBuilder(s) ? s.hopNearBuild(pos) : s.hopNear(pos);
    }

    private static BlockPos chooseClosestStandSpotInReach(SettlerEntity s, BlockPos target) {
        int settlerY = s.getBlockY();
        if (target.getY() <= settlerY + 2) {
            return target;
        }
        Level level = s.level();
        int maxH = Math.max(2, (int) Math.floor(Balance.BUILDER_REACH_HORIZONTAL_X10 / 10.0) - 1);
        double maxV = Balance.BUILDER_REACH_VERTICAL_X10 / 10.0;
        BlockPos settlerPos = s.blockPosition();

        // Pick the nearest outdoor/ground walkable tile to the builder that sits inside horizontal & vertical build reach.
        // Prefer tiles on the builder's current side (open sky if builder is outdoors) so he never loops around walls!
        boolean builderOutdoors = level.canSeeSky(settlerPos.above());
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dx = -maxH; dx <= maxH; dx++) {
            for (int dz = -maxH; dz <= maxH; dz++) {
                if (dx * dx + dz * dz > maxH * maxH) continue;
                BlockPos probe = new BlockPos(target.getX() + dx, settlerY, target.getZ() + dz);
                BlockPos snapped = SmartRouting.snapToSafeGround(level, probe, false);
                if (snapped == null) continue;
                if (Math.abs(target.getY() + 0.5 - snapped.getY()) > maxV) continue;

                // Small preference for staying outdoors when already outdoors so builder doesn't detour through doors
                double indoorPenalty = (builderOutdoors && !level.canSeeSky(snapped.above())) ? 36.0 : 0.0;
                double score = snapped.distSqr(settlerPos) + indoorPenalty;
                if (score < bestScore) {
                    bestScore = score;
                    best = snapped.immutable();
                }
            }
        }
        if (best != null) {
            return best;
        }

        // Fallback: any solid ledge directly underneath target
        int minY = Math.max(level.getMinY() + 1, Math.min(settlerY - 2, target.getY() - 12));
        for (int y = target.getY() - 1; y >= minY; y--) {
            BlockPos cand = new BlockPos(target.getX(), y, target.getZ());
            BlockState below = level.getBlockState(cand.below());
            if (!below.getCollisionShape(level, cand.below()).isEmpty()
                    && level.getBlockState(cand).getCollisionShape(level, cand).isEmpty()) {
                return cand;
            }
        }
        return new BlockPos(target.getX(), settlerY, target.getZ());
    }
}
