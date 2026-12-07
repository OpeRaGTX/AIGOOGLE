package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;

public final class SettlerMeleeGoal extends MeleeAttackGoal {
    private final SettlerEntity settler;

    public SettlerMeleeGoal(SettlerEntity settler) {
        super(settler, 1.0, true);
        this.settler = settler;
    }

    private long nextBlow;
    /** Wave W2: the off hand's own cooldown when the settler dual-wields. */
    private long nextOff;
    /** W3: whirlwinds spun (for the tests). */
    public int whirls;

    /** Vanilla-like cooldown of the held weapon: 20 ticks / attack speed (sword 1.6 -> 13 ticks, bare hand 4 -> 5), never below the balance floor. */
    private int interval() {
        double speed = Math.max(0.5, settler.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED));
        return interval(20.0 / speed);
    }

    /** W2: "Fencing" makes the blows 10% faster; the balance floor still holds. */
    private int interval(double ticks) {
        if (io.github.operagtx.hearthholm.town.lab.Lab.has(settler.settlement(), io.github.operagtx.hearthholm.town.lab.LabTech.Tech.FENCING)) ticks *= 0.9;
        return Math.max(io.github.operagtx.hearthholm.core.Balance.ATTACK_INTERVAL_MIN_TICKS, (int) Math.ceil(ticks));
    }

    private boolean dual() {
        return io.github.operagtx.hearthholm.combat.DualWield.armed(settler) && io.github.operagtx.hearthholm.combat.DualWield.allowed(settler);
    }

    private boolean offReady(long now) { return now >= nextOff && dual(); }

    @Override protected boolean isTimeToAttack() {
        long now = settler.level().getGameTime();
        return now >= nextBlow || offReady(now);
    }
    @Override protected void resetAttackCooldown() { nextBlow = settler.level().getGameTime() + interval(); }

    /** W2: the main hand strikes when ready; otherwise a ready off-hand weapon strikes with its own cooldown. */
    @Override protected void checkAndPerformAttack(net.minecraft.world.entity.LivingEntity target) {
        if (!canPerformAttack(target)) return;
        net.minecraft.server.level.ServerLevel level = getServerLevel(settler);
        long now = level.getGameTime();
        if (dual() && io.github.operagtx.hearthholm.combat.BladeArts.whirlwindResearched(settler)
                && io.github.operagtx.hearthholm.combat.BladeArts.around(settler).size() >= 3) {   // W3: surrounded - gather both charges, then spin
            if (now < nextBlow || now < nextOff) return;
            resetAttackCooldown();
            nextOff = now + interval(io.github.operagtx.hearthholm.combat.DualWield.attackDelay(settler, settler.getOffhandItem()));
            io.github.operagtx.hearthholm.combat.BladeArts.whirlwind(settler, level);
            whirls++;
            return;
        }
        if (now >= nextBlow) {
            resetAttackCooldown();
            settler.swingForAttack(net.minecraft.world.InteractionHand.MAIN_HAND);
            boolean dual = dual();
            if (dual) io.github.operagtx.hearthholm.combat.DualWield.openGuard(target);
            settler.doHurtTarget(level, target);
            if (dual) nextOff = Math.max(nextOff, now + interval() / 2);   // the blades alternate
        } else if (offReady(now)) {
            nextOff = now + interval(io.github.operagtx.hearthholm.combat.DualWield.attackDelay(settler, settler.getOffhandItem()));
            settler.swingForAttack(net.minecraft.world.InteractionHand.OFF_HAND);
            io.github.operagtx.hearthholm.combat.DualWield.openGuard(target);
            io.github.operagtx.hearthholm.combat.DualWield.asMainHand(settler, () -> settler.doHurtTarget(level, target));
        }
    }

    @Override public boolean canUse() { return !io.github.operagtx.hearthholm.combat.NamedMobs.clearIfPeaceful(settler) && settler.fightsInMelee() && !settler.isSleeping() && !settler.isRetreating() && !settler.isRanged() && !settler.isCavalryMounted() && super.canUse(); }
    @Override public boolean canContinueToUse() { return !io.github.operagtx.hearthholm.combat.NamedMobs.clearIfPeaceful(settler) && settler.fightsInMelee() && !settler.isRetreating() && !settler.isRanged() && !settler.isCavalryMounted() && super.canContinueToUse(); }
}
