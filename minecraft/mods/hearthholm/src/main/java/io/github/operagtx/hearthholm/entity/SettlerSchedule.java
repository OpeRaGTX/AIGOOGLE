package io.github.operagtx.hearthholm.entity;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/**
 * Wave I2 / K2 / S1 (pure move out of {@link SettlerEntity}): the working hours of one settler. Holds the duty shift (a saved setting of fighters: post default,
 * day, night, always), the shift of the post it follows (looked up at most every 5 seconds) and the end-of-shift unload bookkeeping, and answers
 * "is it sleep time / work time at tick t of the day". {@code SettlerEntity} owns one instance and keeps the public methods.
 */
final class SettlerSchedule {
    /** The own shift setting ({@code SettlerEntity.SHIFT_*}), saved. */
    int shift;
    private int postShift;
    private long postShiftAt = -1000;
    /** Wave K2: not saved: after a reload the next workday starts the cycle again. */
    long lastWorkTick = -1, lastUnloadTick = -1;

    /** The shift in force: the own setting, else the shift of the nearest post of the profession (the post screen), else always. */
    int effectiveShift(SettlerEntity s) {
        if (!s.isCombatant() || shift == SettlerEntity.SHIFT_ALWAYS) return SettlerEntity.SHIFT_POST;   // 0 = no restriction: the profession's own hours
        if (shift != SettlerEntity.SHIFT_POST) return shift;
        long now = s.level().getGameTime();
        if (now - postShiftAt > 100 || now < postShiftAt) {
            postShiftAt = now;
            postShift = SettlerEntity.SHIFT_POST;
            Settlement st = s.settlement();
            Identifier site = s.profession().siteType();
            if (st != null && site != null) {
                BlockPos from = s.bed() != null ? s.bed() : s.blockPosition();
                double best = Double.MAX_VALUE;
                for (Settlement.SiteRecord r : st.sitesOf(site)) {
                    double d = r.pos().distSqr(from);
                    if (d < best && s.level().isLoaded(r.pos()) && s.level().getBlockEntity(r.pos()) instanceof WorkSiteBlockEntity w) {
                        best = d;
                        postShift = w.option("shift");
                    }
                }
            }
        }
        return postShift;
    }

    private boolean nightWindow(SettlerEntity s) {
        int m = effectiveShift(s);
        return m == SettlerEntity.SHIFT_NIGHT || (m == SettlerEntity.SHIFT_POST && s.profession().nightShift());
    }

    boolean sleepAt(SettlerEntity s, long t) {
        if (nightWindow(s)) return t >= 3000 && t < 9000;
        long start = s.hasTrait("night_owl") ? 14500 : 12600;
        if (!s.isSleeping() && (s.profession() == Professions.BARD
                || io.github.operagtx.hearthholm.town.bard.BardPerformance.isActiveFor(s.settlement()))) {
            start = 14500;
        }
        if (!s.isSleeping() && io.github.operagtx.hearthholm.town.theatre.TheatreShow.active(s.settlement()) != null) {
            start = Math.max(start, io.github.operagtx.hearthholm.town.theatre.TheatreShow.END);   // wave B2: the town stays up for the play
        }
        return t >= start && t < 23400;
    }

    boolean workAt(SettlerEntity s, long t) {
        if (sleepAt(s, t)) return false;
        if (shift == SettlerEntity.SHIFT_ALWAYS && s.isCombatant()) return true;   // J1: explicit "always" - every waking hour, whatever the post says
        int early = io.github.operagtx.hearthholm.settlement.Clothing.earlyHomeTicks(s);   // C1: undressed outdoor workers go home earlier in winter
        return switch (effectiveShift(s)) {
            case SettlerEntity.SHIFT_NIGHT -> t >= 11800 || t < Math.max(600, 3000 - early);
            case SettlerEntity.SHIFT_DAY -> t < (11800 - early) || t >= 23400;
            // K2: civilians work from sunrise until ~15:00, then leisure; the military (guards, archers, warriors, knights) keep their own hours
            default -> {
                if (s.profession().nightShift()) yield t >= 11800 || t < Math.max(600, 3000 - early);
                if (s.isCombatant()) yield t < (11800 - early) || t >= 23400;
                yield Math.floorMod(t - Balance.WORKDAY_START_TICK, 24000L) < Math.max(1200, Balance.workdayTicks() - early);
            }
        };
    }
}
