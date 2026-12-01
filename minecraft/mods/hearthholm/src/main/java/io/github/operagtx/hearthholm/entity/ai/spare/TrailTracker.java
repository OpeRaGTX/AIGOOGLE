package io.github.operagtx.hearthholm.entity.ai.spare;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.Iterator;
import java.util.Map;

/**
 * Wave P1: cheap settlement foot-traffic heat map.
 * Samples awake grounded residents inside the settlement every 40 ticks (capped at 4096 entries)
 * and halves values once per in-game day, pruning zeroed cells.
 */
public final class TrailTracker {
    public static final int MAX_CELLS = 4096;

    private TrailTracker() {}

    public static void tick(ServerLevel level, Settlement s) {
        long day = SettlementService.day(level);
        if (s.lastTrailDecayDay < 0) {
            s.lastTrailDecayDay = day;
        } else if (day > s.lastTrailDecayDay) {
            s.lastTrailDecayDay = day;
            decay(s);
        }

        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive() || e.isSleeping()) continue;
            if (!e.onGround() || !s.contains(level.dimension(), e.blockPosition())) continue;
            // only feet on the move tread a trail: a guard on his post or a fisher on the shore must not wear a bald patch
            if (!e.getNavigation().isInProgress() || e.getDeltaMovement().horizontalDistanceSqr() < 0.0025) continue;
            heat(s, e.blockPosition().below(), 1);
        }
    }

    public static void heat(Settlement s, BlockPos groundPos, int delta) {
        if (delta <= 0) return;
        BlockPos key = groundPos.immutable();
        if (!s.trailHeat.containsKey(key) && s.trailHeat.size() >= MAX_CELLS) return;
        s.trailHeat.merge(key, delta, (a, b) -> Math.min(1000, a + b));
    }

    private static void decay(Settlement s) {
        Iterator<Map.Entry<BlockPos, Integer>> it = s.trailHeat.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, Integer> e = it.next();
            int next = e.getValue() / 2;
            if (next <= 0) {
                it.remove();
            } else {
                e.setValue(next);
            }
        }
    }
}
