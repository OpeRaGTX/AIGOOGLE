package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.combat.MinerDefence;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.jobs.MinerJob;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * Wave N3: a miner who decided to flee (see {@link MinerDefence}) runs out of the mine: up the ladder shaft and to the mine marker, the entrance.
 * Without a marker, or once he stands there with a mob still close, he simply runs away from the nearest hostile mob.
 */
public final class MinerEscapeGoal extends Goal {
    private final SettlerEntity settler;
    private Task task;
    private int repath;

    public MinerEscapeGoal(SettlerEntity settler) {
        this.settler = settler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() { return settler.isAlive() && settler.minerFleeing(); }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void start() {
        if (settler.isSleeping()) settler.stopSleeping();
        settler.setStatus("miner_flee");
        task = settler.brain().job() instanceof MinerJob mj ? mj.escapeTask(settler) : null;
        repath = 0;
    }

    @Override
    public void stop() {
        if (task != null) task.stop(settler);
        task = null;
        settler.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (task != null) {
            Task.Status st = task.tick(settler);
            if (st != Task.Status.RUNNING) {
                task.stop(settler);
                task = null;
                repath = 0;
            }
            return;
        }
        if (--repath > 0) return;
        repath = 10;
        Mob threat = nearestThreat();
        if (threat == null || settler.distanceToSqr(threat) > 8 * 8) {
            settler.getNavigation().stop();
            return;
        }
        Vec3 away = DefaultRandomPos.getPosAway(settler, 16, 7, threat.position());
        if (away != null) settler.getNavigation().moveTo(away.x, away.y, away.z, 1.3 * settler.moveFactor());
    }

    private Mob nearestThreat() {
        List<Mob> mobs = settler.level().getEntitiesOfClass(Mob.class, settler.getBoundingBox().inflate(12, 6, 12),
                m -> SettlerFleeGoal.isThreatTo(settler, m));
        Mob best = null;
        double bd = Double.MAX_VALUE;
        for (Mob m : mobs) {
            double d = settler.distanceToSqr(m);
            if (d < bd) { bd = d; best = m; }
        }
        return best;
    }
}
