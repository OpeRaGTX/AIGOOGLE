package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.threat.RaidState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave U1: walks a resident through the {@link Errands.Errand} a cosy system gave it - guests to a housewarming,
 * the lamplighter from lamp to lamp, a family member to its wounded pet. Never during an alarm or a raid; never during
 * working hours unless the errand allows it (the night guard's round).
 */
public final class CosyActivity implements Activity {
    private static final int STOP_TIMEOUT = 400;

    private final SettlerEntity s;
    private @Nullable Errands.Errand errand;
    private int index, walkTicks, lingerLeft;
    private boolean arrived;
    private @Nullable MoveTo walk;

    public CosyActivity(SettlerEntity s) { this.s = s; }

    @Override
    public boolean wants() {
        Errands.Errand e = Errands.get(s.getUUID());
        if (e == null) return false;
        if (s.level().getGameTime() > e.deadline()) { Errands.finish(s.getUUID(), e); return false; }
        return allowed(e);
    }

    private boolean allowed(Errands.Errand e) {
        Settlement st = s.settlement();
        if (st == null || st.alarm || st.raid.phase == RaidState.ACTIVE) return false;
        if (s.isSleeping() || s.isLeaving() || !s.hasArrived() || s.inParty() || s.getTarget() != null) return false;
        return e.duringWork() || !s.isWorkTime();
    }

    @Override
    public void start() {
        errand = Errands.get(s.getUUID());
        index = 0;
        walkTicks = 0;
        lingerLeft = 0;
        arrived = false;
        walk = null;
    }

    @Override
    public boolean tick() {
        Errands.Errand e = errand;
        if (e == null || Errands.get(s.getUUID()) != e || s.level().getGameTime() > e.deadline() || !allowed(e)) return false;
        if (index >= e.stops().size()) { Errands.finish(s.getUUID(), e); return false; }
        BlockPos stop = e.stops().get(index);
        s.setStatus(e.status());
        if (!arrived) {
            if (!near(stop, 6.25)) {
                if (walk == null || walkTicks % 40 == 0) walk = MoveTo.block(stop, 2.0).noHop();
                Task.Status st = walk.tick(s);
                if (++walkTicks > STOP_TIMEOUT || (st != Task.Status.RUNNING && !near(stop, 9.0))) {
                    next();   // unreachable: skip this stop
                    return true;
                }
                if (st == Task.Status.RUNNING) return true;
            }
            if (walk != null) { walk.stop(s); walk = null; }
            s.getNavigation().stop();
            arrived = true;
            lingerLeft = e.linger();
            if (e.bubble() != null) Social.say(s, e.bubble(), 4);
            if (e.action() != null && !e.action().at(s, stop)) lingerLeft = 0;
        }
        s.getLookControl().setLookAt(Vec3.atCenterOf(stop));
        if (lingerLeft > 0) {
            lingerLeft--;
            if (e.bubble() != null && lingerLeft > 0 && lingerLeft % 200 == 0 && s.getRandom().nextInt(3) == 0) Social.say(s, e.bubble(), 4);
            return true;
        }
        next();
        return true;
    }

    /** Close enough to act: horizontally within reach, the stop at most 4 blocks above or below (a lantern under the ceiling). */
    private boolean near(BlockPos stop, double horizSqr) {
        double dx = s.getX() - (stop.getX() + 0.5), dz = s.getZ() - (stop.getZ() + 0.5);
        double dy = stop.getY() - s.getY();
        return dx * dx + dz * dz <= horizSqr && dy > -3 && dy < 4.5;
    }

    private void next() {
        index++;
        arrived = false;
        walkTicks = 0;
        if (walk != null) { walk.stop(s); walk = null; }
    }

    @Override
    public void stop() {
        if (walk != null) { walk.stop(s); walk = null; }
        errand = null;
    }
}
