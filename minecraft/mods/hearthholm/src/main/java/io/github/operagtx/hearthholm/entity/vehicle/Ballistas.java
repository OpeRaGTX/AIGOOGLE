package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Sequence;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W1: town shooters (archers and crossbowmen) take the seat of a free ballista of their own town within
 * {@link Balance#BALLISTA_SEEK} blocks while they have arrows, and stay there for their shift. A ballista whose settler
 * stops "manning" it (sleep, meal, a different task) throws the settler off after a few seconds, so nobody gets stuck on it.
 */
public final class Ballistas {
    /** Ballista -> the settler walking to it, and until when (game time). */
    private static final Map<UUID, UUID> RESERVED = new HashMap<>();
    private static final Map<UUID, Long> RESERVED_UNTIL = new HashMap<>();
    public static final int MIN_ARROWS = 2;

    private Ballistas() {}

    /** The task that seats {@code s} on a free ballista nearby, or null. */
    public static @Nullable Task man(SettlerEntity s) {
        if (s.getVehicle() instanceof BallistaEntity b && b.isAlive()) return new Man(b);
        if (s.count(st -> st.is(Items.ARROW)) < MIN_ARROWS) return null;
        BallistaEntity b = freeNear(s);
        if (b == null) return null;
        RESERVED.put(b.getUUID(), s.getUUID());
        RESERVED_UNTIL.put(b.getUUID(), s.level().getGameTime() + 400);
        s.setStatus("to_ballista");
        return new Sequence(MoveTo.block(b.blockPosition(), 2.2), new Man(b));
    }

    public static @Nullable BallistaEntity freeNear(SettlerEntity s) {
        Settlement st = s.settlement();
        if (st == null) return null;
        double r = Balance.BALLISTA_SEEK;
        long now = s.level().getGameTime();
        BallistaEntity best = null;
        double bd = Double.MAX_VALUE;
        for (BallistaEntity b : s.level().getEntitiesOfClass(BallistaEntity.class, s.getBoundingBox().inflate(r, 16, r),
                b -> b.isAlive() && b.free() && st.id.equals(b.settlementId()))) {
            UUID who = RESERVED.get(b.getUUID());
            if (who != null && !who.equals(s.getUUID()) && RESERVED_UNTIL.getOrDefault(b.getUUID(), 0L) > now) continue;
            double d = b.distanceToSqr(s);
            if (d < bd) { bd = d; best = b; }
        }
        return best;
    }

    /** Sits on the ballista (the ballista aims and fires) for a time slice; ends with the shift or without arrows. */
    static final class Man implements Task {
        private final BallistaEntity b;
        private int ticks;
        private boolean slice;

        Man(BallistaEntity b) { this.b = b; }

        @Override
        public Status tick(SettlerEntity s) {
            if (!b.isAlive() || b.isRemoved()) return Status.FAILED;
            if (s.getVehicle() != b) {
                if (!b.free() || s.distanceToSqr(b) > 3.5 * 3.5) return Status.FAILED;
                if (!s.startRiding(b, true, true)) return Status.FAILED;
                RESERVED.remove(b.getUUID());
            }
            b.manned(s.level().getGameTime());
            s.setStatus("manning_ballista");
            if (s.count(st -> st.is(Items.ARROW)) <= 0) {
                s.stopRiding();
                return Status.DONE;
            }
            if (++ticks >= 600) {
                slice = true;
                return Status.DONE;
            }
            return Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) {
            if (!slice && s.getVehicle() == b) s.stopRiding();
        }
    }
}
