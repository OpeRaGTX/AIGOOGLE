package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.Fetch;
import io.github.operagtx.hearthholm.town.Loot;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Shared mob-loot collection and end-of-shift warehouse deposit logic for ALL military professions
 * (Guard, Archer, Crossbowman, Warrior, Knight, Cavalryman).
 */
final class CombatLoot {
    private static final double PERSONAL_LOOT_RADIUS = 14.0;
    private static final int WIDE_MARGIN = 16;

    private CombatLoot() {}

    /** True if the fighter holds at least one collected mob drop / non-gear item to hand into the warehouse. */
    static boolean hasLootToDeposit(SettlerEntity s) {
        return s.inventory().getItems().stream().anyMatch(x -> !x.isEmpty() && !CombatGear.keep(s, x));
    }

    /**
     * True when a fighter carrying loot should walk to the warehouse right now:
     * <ul>
     *   <li>Pockets are nearly full; OR</li>
     *   <li>Their work shift is ending within 900 ticks (45s); OR</li>
     *   <li>For 24/7 round-the-clock guards (whose shift never formally pauses): at dawn or dusk while idle.</li>
     * </ul>
     */
    static boolean shouldDepositNow(BaseJob job, SettlerEntity s) {
        if (!hasLootToDeposit(s)) return false;
        if (job.pocketsFull() || s.shiftEndsWithin(900)) return true;
        // 24/7 guards (nightShift / SHIFT_ALWAYS) hand in night/day haul at dawn (0..1200) or dusk (11800..13000)
        if (s.getTarget() == null && s.isWorkTime() && !s.shiftEndsWithin(12000)) {
            long t = s.dayTime();
            return t < 1200 || (t >= 11800 && t < 13000);
        }
        return false;
    }

    /**
     * Checks whether the fighter should deposit collected loot to the warehouse, or walk over to pick up
     * a nearby tagged mob drop (or loose arrow for shooters).
     */
    static @Nullable Task nextTask(BaseJob job, SettlerEntity s, List<SearchZone> zones) {
        if (shouldDepositNow(job, s)) {
            Task deposit = job.depositTrip(x -> CombatGear.keep(s, x));
            if (deposit != null) return deposit;
        }
        if (job.pocketsFull() || s.getTarget() != null) return null;

        Entity best = Loot.nearest(s, s.position(), PERSONAL_LOOT_RADIUS);
        double bestDist = best != null ? s.distanceToSqr(best) : Double.MAX_VALUE;
        // wave N2: raid drops lie at the palisade, far from every post: the whole settlement (and a margin outside the wall) is a loot zone
        var home = s.settlement();
        if (home != null) {
            Entity cand = Loot.nearest(s, Vec3.atBottomCenterOf(home.center), home.radius() + WIDE_MARGIN);
            if (cand != null && s.distanceToSqr(cand) < bestDist) {
                best = cand;
                bestDist = s.distanceToSqr(cand);
            }
        }

        for (SearchZone z : zones) {
            Entity cand = Loot.nearest(s, z.center(), z.radius() + Balance.LOOT_EXTRA_RADIUS);
            if (cand != null) {
                double d = s.distanceToSqr(cand);
                if (d < bestDist) {
                    best = cand;
                    bestDist = d;
                }
            }
        }
        if (best == null) return null;
        s.setStatus("collecting_loot");
        return new Fetch(best);
    }

    record SearchZone(Vec3 center, double radius) {}
}
