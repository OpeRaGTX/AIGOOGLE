package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.town.BuildingBonuses;
import io.github.operagtx.hearthholm.town.Tavern;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * Wave P1: §4 idle fallback — sends idle craftsmen away from their workstation to a tavern seat,
 * community building, or town square stroll instead of standing frozen in {@code no_orders}.
 */
public final class SpareRest {
    private static final Map<UUID, Long> LAST_REST = new HashMap<>();

    private SpareRest() {}

    public static void reset() {
        LAST_REST.clear();
    }

    public static Task next(SettlerEntity s, BlockPos station) {
        s.setStatus("spare_resting");
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel level)) {
            return new Wait(60);
        }
        LAST_REST.put(s.getUUID(), level.getGameTime());

        BlockPos dest = null;
        BlockPos keg = Tavern.keg(st);
        if (keg != null) {
            BlockPos seat = Tavern.findAvailableSeat(level, keg, s.blockPosition(), Set.of());
            if (seat != null && seat.distSqr(station) > 25) dest = seat;
        }
        if (dest == null) {
            BlockPos bonus = BuildingBonuses.strollTarget(s, st, s.getRandom());
            if (bonus != null && bonus.distSqr(station) > 25) dest = bonus;
        }
        if (dest == null) {
            BlockPos base = st.center;
            for (int tries = 0; tries < 6; tries++) {
                int ox = s.getRandom().nextInt(15) - 7;
                int oz = s.getRandom().nextInt(15) - 7;
                BlockPos cand = base.offset(ox, 0, oz);
                if (cand.distSqr(station) > 36) {
                    dest = cand;
                    break;
                }
            }
            if (dest == null) {
                int dx = station.getX() >= st.center.getX() ? -7 : 7;
                int dz = station.getZ() >= st.center.getZ() ? -7 : 7;
                dest = station.offset(dx, 0, dz);
            }
        }
        MoveTo walk = new MoveTo(Vec3.atBottomCenterOf(dest), 2.5, 0.45).noHop();
        return new Rest(new Sequence(walk, new Wait(60 + s.getRandom().nextInt(41))));
    }

    /** The rest walk, recognisable to {@link SpareTime#whileLacking}. */
    public static final class Rest implements Task {
        private final Task inner;

        Rest(Task inner) { this.inner = inner; }

        @Override
        public Status tick(SettlerEntity s) { return inner.tick(s); }

        @Override
        public void stop(SettlerEntity s) { inner.stop(s); }
    }
}
