package io.github.operagtx.hearthholm.town.tournament;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;

/**
 * TRN1: a fighter on the arena does nothing else - no work, no meals, no going home. Before the start and when knocked out
 * they stand still; in the fight the warriors are driven by their combat goals, a healer tends the most hurt teammate.
 */
public final class TournamentActivity implements Activity {
    private final SettlerEntity s;
    private int repath;

    public TournamentActivity(SettlerEntity s) { this.s = s; }

    @Override public boolean wants() { return Tournament.fighter(s); }

    @Override public boolean tick() {
        if (!Tournament.fighter(s) || !(s.level() instanceof ServerLevel sl)) return false;
        var t = Tournament.get(sl.getServer());
        if (t.phase != Tournament.FIGHT || Tournament.out(s)) { s.getNavigation().stop(); return true; }
        if (s.isCombatant()) return true;
        SettlerEntity patient = null;
        float worst = 0.95f;
        for (SettlerEntity e : sl.getEntitiesOfClass(SettlerEntity.class, s.getBoundingBox().inflate(48, 8, 48))) {
            if (e == s || !Tournament.active(e) || Tournament.side(e) != Tournament.side(s)) continue;
            float r = e.getHealth() / e.getMaxHealth();
            if (r < worst) { worst = r; patient = e; }
        }
        if (patient == null) { s.getNavigation().stop(); return true; }
        if (s.distanceToSqr(patient) > 6.25) {
            if (--repath <= 0) { repath = 10; s.getNavigation().moveTo(patient, 1.1 * s.moveFactor()); }
            return true;
        }
        s.getNavigation().stop();
        s.getLookControl().setLookAt(patient, 30f, 30f);
        if (s.tickCount % 10 == 0) {
            s.swingArm(InteractionHand.MAIN_HAND);
            patient.heal(Math.max(0.5f, s.workSpeed()));
            sl.sendParticles(ParticleTypes.HEART, patient.getX(), patient.getY() + patient.getBbHeight() + .2, patient.getZ(), 2, .25, .1, .25, .02);
        }
        return true;
    }
}
