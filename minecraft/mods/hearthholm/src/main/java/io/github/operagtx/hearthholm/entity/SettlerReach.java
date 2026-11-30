package io.github.operagtx.hearthholm.entity;

import io.github.operagtx.hearthholm.core.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Wave S1 (pure move out of {@link SettlerEntity}): how far a settler reaches a block, and the "unstuck" hops (a short teleport to a free standing spot) used
 * by the builder on roofs and by every task that finds itself walled off. {@code SettlerEntity} keeps the public methods and delegates here.
 */
final class SettlerReach {
    private SettlerReach() {}

    /** Wave L0: reach with explicit limits (eye distance, vertical offset of the block's centre from the feet), e.g. the lumberjack's longer chopping reach. */
    static boolean canReach(SettlerEntity s, BlockPos pos, double eyeDistance, double maxDy) {
        return s.getEyePosition().distanceToSqr(Vec3.atCenterOf(pos)) <= eyeDistance * eyeDistance
                && Math.abs(pos.getY() + 0.5 - s.getY()) <= maxDy;
    }

    /**
     * Extended construction reach for builders placing/clearing high roofs, gables, chimneys and upper stories
     * from beside the structure without circling the building. Other professions keep standard {@link #canReach(BlockPos)}.
     */
    static boolean canReachForBuild(SettlerEntity s, BlockPos pos) {
        if (!s.professionId().equals(Professions.BUILDER.id())) return s.canReach(pos);
        double dx = pos.getX() + 0.5 - s.getX();
        double dz = pos.getZ() + 0.5 - s.getZ();
        double dy = Math.abs(pos.getY() + 0.5 - s.getY());
        double maxH = io.github.operagtx.hearthholm.core.Balance.BUILDER_REACH_HORIZONTAL_X10 / 10.0;
        double maxV = io.github.operagtx.hearthholm.core.Balance.BUILDER_REACH_VERTICAL_X10 / 10.0;
        return (dx * dx + dz * dz) <= maxH * maxH && dy <= maxV;
    }

    /**
     * Builder-only scaffold/roof hop fallback used when an elevated target block (e.g. a tall tower peak or
     * enclosed ridge) is still outside {@link #canReachForBuild(BlockPos)} after walking toward its footprint.
     */
    static boolean hopNearBuild(SettlerEntity s, BlockPos target) {
        Level level = s.level();
        double maxH = io.github.operagtx.hearthholm.core.Balance.BUILDER_REACH_HORIZONTAL_X10 / 10.0;
        double maxV = io.github.operagtx.hearthholm.core.Balance.BUILDER_REACH_VERTICAL_X10 / 10.0;
        BlockPos best = null;
        double bestScore = Double.MAX_VALUE;

        for (int dy = 2; dy >= -9; dy--) {
            int y = target.getY() + dy;
            if (y <= level.getMinY() + 1) continue;
            if (Math.abs(target.getY() + 0.5 - y) > maxV) continue;
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    if (dx * dx + dz * dz > maxH * maxH) continue;
                    BlockPos p = new BlockPos(target.getX() + dx, y, target.getZ() + dz);
                    if (!level.isLoaded(p)) continue;
                    if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
                    if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
                    if (!level.getFluidState(p).isEmpty() || !level.getFluidState(p.above()).isEmpty()) continue;

                    BlockPos below = p.below();
                    BlockState belowState = level.getBlockState(below);
                    if (belowState.getCollisionShape(level, below).isEmpty()) continue;

                    if (!level.noCollision(s, s.getBoundingBox().move(p.getX() + 0.5 - s.getX(), p.getY() - s.getY(), p.getZ() + 0.5 - s.getZ()))) continue;

                    // Prefer sturdy full blocks close to the target horizontally and near ground/upper floors
                    double sturdyPenalty = belowState.isFaceSturdy(level, below, net.minecraft.core.Direction.UP) ? 0.0 : 8.0;
                    double score = (dx * dx + dz * dz) + Math.abs(dy) * 0.8 + sturdyPenalty;
                    if (score < bestScore) {
                        bestScore = score;
                        best = p.immutable();
                    }
                }
            }
        }
        if (best == null) return hopNear(s, target);
        if (level instanceof ServerLevel sl) sl.sendParticles(ParticleTypes.POOF, s.getX(), s.getY() + 0.5, s.getZ(), 6, 0.2, 0.3, 0.2, 0.02);
        s.getNavigation().stop();
        s.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        return true;
    }

    /** Short "unstuck" hop to a free standing spot near the target. */
    static boolean hopNear(SettlerEntity s, BlockPos target) {
        Level level = s.level();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        boolean targetIndoors = !level.canSeeSky(target.above());

        // Stay strictly on the same vertical level (-1 to +1).
        // Never hop onto roofs (+2 or +3) or below sub-floors!
        for (BlockPos p : BlockPos.betweenClosed(target.offset(-2, -1, -2), target.offset(2, 1, 2))) {
            // If target is indoors, candidate must NOT be on an outdoor roof!
            if (targetIndoors && level.canSeeSky(p)) continue;

            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) continue;
            if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
            if (!level.getFluidState(p).isEmpty()) continue;

            BlockPos below = p.below();
            if (!level.getBlockState(below).isFaceSturdy(level, below, net.minecraft.core.Direction.UP)) continue;

            // Ensure bounding box fits without colliding
            if (!level.noCollision(s, s.getBoundingBox().move(p.getX() + 0.5 - s.getX(), p.getY() - s.getY(), p.getZ() + 0.5 - s.getZ()))) continue;

            double d = p.distSqr(target);
            if (d < bestDist) {
                bestDist = d;
                best = p.immutable();
            }
        }
        if (best == null) return false;
        if (level instanceof ServerLevel sl) sl.sendParticles(ParticleTypes.POOF, s.getX(), s.getY() + 0.5, s.getZ(), 6, 0.2, 0.3, 0.2, 0.02);
        s.getNavigation().stop();
        s.teleportTo(best.getX() + 0.5, best.getY(), best.getZ() + 0.5);
        return true;
    }
}
