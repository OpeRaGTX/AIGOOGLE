package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.town.war.Assault;
import io.github.operagtx.hearthholm.town.war.WarState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.phys.AABB;

import java.util.EnumSet;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Wave WAR3: during an assault only the military fight. Raiders go for the defending fighters (the town's guards,
 * warriors, archers... or the village guards); defenders go for the raiders. Civilians are never chosen; players
 * only in answer to a hit (that is {@link SettlerDefendGoal}). Nobody fights once the defenders have given up.
 */
public final class WarTargetGoal extends TargetGoal {
    private static final double RANGE = 24;
    private final SettlerEntity settler;
    private SettlerEntity found;
    private UUID campaign;
    private int cooldown;

    public WarTargetGoal(SettlerEntity settler) {
        super(settler, false, false);
        this.settler = settler;
        setFlags(EnumSet.of(Flag.TARGET));
    }

    private WarState.Campaign war(ServerLevel sl) {
        if (settler.campaignId() != null) return WarState.get(sl.getServer()).campaign(settler.campaignId());
        if (Assault.isVillageGuard(settler)) {
            for (String t : settler.entityTags())
                if (t.startsWith(Assault.GUARD_TAG)) { UUID u = WarState.uuid(t.substring(Assault.GUARD_TAG.length())); return u == null ? null : WarState.get(sl.getServer()).campaign(u); }
            return null;
        }
        return Assault.against(sl.getServer(), settler.settlementId());
    }

    @Override
    public boolean canUse() {
        if (--cooldown > 0) return false;
        cooldown = 10;
        if (!(settler.level() instanceof ServerLevel sl) || settler.isChild() || settler.isWoundedRecovering()) return false;
        if (!settler.isCombatant()) return false;
        if (settler.getTarget() != null && settler.getTarget().isAlive()) return false;
        WarState.Campaign c = war(sl);
        if (c == null || c.state != WarState.Campaign.ASSAULT || Assault.defendersRetreated(c)) return false;
        Predicate<SettlerEntity> enemy;
        if (c.id.equals(settler.campaignId())) enemy = e -> c.village ? Assault.isVillageGuard(e) && e.entityTags().contains(Assault.GUARD_TAG + c.id) : isDefender(e, c);
        else enemy = e -> c.id.equals(e.campaignId());
        found = null;
        double best = RANGE * RANGE;
        for (SettlerEntity e : sl.getEntitiesOfClass(SettlerEntity.class, new AABB(settler.blockPosition()).inflate(RANGE, 8, RANGE))) {
            if (e == settler || !e.isAlive() || !enemy.test(e)) continue;
            double d = e.distanceToSqr(settler);
            if (d < best) { best = d; found = e; }
        }
        campaign = c.id;
        return found != null;
    }

    private static boolean isDefender(SettlerEntity e, WarState.Campaign c) {
        return !c.village && c.target.equals(e.settlementId()) && e.isCombatant() && !e.onCampaign() && !e.isChild();
    }

    @Override
    public void start() {
        settler.setTarget(found);
        super.start();
    }

    @Override
    public boolean canContinueToUse() {
        if (!(settler.level() instanceof ServerLevel sl) || campaign == null) return false;
        WarState.Campaign c = WarState.get(sl.getServer()).campaign(campaign);
        if (c == null || c.state != WarState.Campaign.ASSAULT || Assault.defendersRetreated(c)) return false;
        return super.canContinueToUse();
    }

    @Override
    public void stop() {
        super.stop();
        found = null;
    }
}
