package io.github.operagtx.hearthholm.town.tournament;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;

import java.util.EnumSet;

/** TRN1: in a tournament fight a fighter goes for the nearest standing fighter of the other team - nobody else. */
public final class TournamentTargetGoal extends TargetGoal {
    private final SettlerEntity settler;
    private SettlerEntity found;
    private int cooldown;

    public TournamentTargetGoal(SettlerEntity settler) {
        super(settler, false, false);
        this.settler = settler;
        setFlags(EnumSet.of(Flag.TARGET));
    }

    private boolean fighting() {
        return Tournament.active(settler) && settler.level() instanceof ServerLevel sl
                && Tournament.get(sl.getServer()).phase == Tournament.FIGHT;
    }

    static boolean foe(SettlerEntity me, LivingEntity o) {
        return o instanceof SettlerEntity e && e != me && e.isAlive() && Tournament.active(e) && Tournament.side(e) != Tournament.side(me);
    }

    @Override public boolean canUse() {
        if (!Tournament.fighter(settler)) return false;
        if (--cooldown > 0 && settler.getTarget() != null && foe(settler, settler.getTarget())) return false;
        cooldown = 10;
        if (!fighting() || !settler.isCombatant()) { if (settler.getTarget() != null) settler.setTarget(null); return false; }
        found = null;
        double best = Double.MAX_VALUE;
        for (SettlerEntity e : settler.level().getEntitiesOfClass(SettlerEntity.class, settler.getBoundingBox().inflate(64, 12, 64))) {
            if (!foe(settler, e)) continue;
            double d = e.distanceToSqr(settler);
            if (d < best) { best = d; found = e; }
        }
        return found != null;
    }

    @Override public void start() {
        settler.setTarget(found);
        super.start();
    }

    @Override public boolean canContinueToUse() {
        LivingEntity t = settler.getTarget();
        return fighting() && t != null && foe(settler, t);
    }

    @Override public void stop() {
        super.stop();
        if (settler.getTarget() != null && !foe(settler, settler.getTarget())) settler.setTarget(null);
    }
}
