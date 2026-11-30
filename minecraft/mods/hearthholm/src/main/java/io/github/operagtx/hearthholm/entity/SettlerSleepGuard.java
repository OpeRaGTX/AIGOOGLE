package io.github.operagtx.hearthholm.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave N2 / S1 (pure move out of {@link SettlerEntity}): the sleep-pose safety net. Whenever a settler is "sleeping" (sleeping position or SLEEPING pose)
 * without a bed under it, away from the bed, moving, or outside the sleep activity (the brain starts fresh after a chunk reload while vanilla restores the
 * saved sleeping position), it is woken and stood up. One instance per settler holds the little state the check needs.
 */
final class SettlerSleepGuard {
    private @Nullable Vec3 pos;
    private int strikes;
    private long fixes;

    /** How many times the safety net had to stand a settler up (tests, diagnostics). */
    long fixes() { return fixes; }

    /** Runs every 10 ticks from {@link SettlerEntity#sleepSafetyNet()}. */
    void tick(SettlerEntity s) {
        if (s.level().isClientSide() || !s.isAlive()) return;
        boolean sleeping = s.isSleeping();
        if (!sleeping) {
            strikes = 0;
            pos = null;
            if (s.getPose() == Pose.SLEEPING) {   // stale pose without a sleeping position
                s.setPose(Pose.STANDING);
                fixes++;
            }
            return;
        }
        BlockPos bed = s.getSleepingPos().orElse(null);
        boolean validBed = bed != null && s.level().getBlockState(bed).getBlock() instanceof BedBlock
                && Math.abs(s.getX() - (bed.getX() + 0.5)) < 1.9 && Math.abs(s.getZ() - (bed.getZ() + 0.5)) < 1.9 && Math.abs(s.getY() - bed.getY()) < 1.6;
        boolean moved = pos != null && s.position().distanceToSqr(pos) > 0.0625;   // more than 0.25 block in 10 ticks
        pos = s.position();
        boolean orphan = !s.brain().currentActivity().equals("SleepActivity");
        if (orphan) strikes++; else strikes = 0;
        if (!validBed || moved || strikes >= 3) {
            s.stopSleeping();
            s.setPose(Pose.STANDING);
            strikes = 0;
            pos = null;
            fixes++;
        }
    }
}
