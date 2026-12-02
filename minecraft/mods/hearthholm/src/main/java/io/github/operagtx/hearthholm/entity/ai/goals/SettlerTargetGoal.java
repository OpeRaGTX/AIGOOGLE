package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;

/**
 * Guards and warriors hunt hostile mobs inside the area they protect (never creepers in melee).
 * Allows spotting nearby surface threats right outside palisade walls/gates while ignoring
 * mobs buried underground in caves.
 */
public final class SettlerTargetGoal extends NearestAttackableTargetGoal<Mob> {
    private static final double WALL_SENSE_DIST_SQR = 24.0 * 24.0;
    private final SettlerEntity settler;

    public SettlerTargetGoal(SettlerEntity settler) {
        super(settler, Mob.class, 10, false, false,
                (target, level) -> target instanceof Enemy
                        && !(target instanceof Creeper)
                        && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)
                        && settler.canDefend(target)
                        && canSenseTarget(settler, target));
        this.settler = settler;
        // Delegate line-of-sight to canSenseTarget() so guards sense surface threats right outside palisade walls/gates
        this.targetConditions.ignoreLineOfSight();
    }

    private static boolean canSenseTarget(SettlerEntity settler, LivingEntity target) {
        if (settler.getSensing().hasLineOfSight(target)) return true;
        // Detect surface threats hovering just outside palisade walls/gates without chasing cave mobs below ground
        if (settler.distanceToSqr(target) > WALL_SENSE_DIST_SQR) return false;
        if (Math.abs(target.getY() - settler.getY()) > 5.0) return false;
        return settler.level().canSeeSky(target.blockPosition().above());
    }

    @Override
    public boolean canUse() {
        return !settler.isChild() && settler.isCombatant() && !settler.isSleeping() && !settler.isRetreating()
                && !settler.isWoundedRecovering() && super.canUse();
    }
}
