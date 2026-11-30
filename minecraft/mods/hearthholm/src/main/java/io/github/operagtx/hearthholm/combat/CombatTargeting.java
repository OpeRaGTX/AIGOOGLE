package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Hostile target-selection rules for Hearthholm defenders:
 * - Level 3+ archers and crossbowmen gain stealth and are completely ignored by hostile mobs.
 * - While any awake frontline combat defender (guard, warrior, knight, cavalryman) stands within
 *   {@link #DEFENDER_PRIORITY_RADIUS} blocks, enemies prioritize them over shooters.
 */
public final class CombatTargeting {
    public static final double DEFENDER_PRIORITY_RADIUS = 24.0;

    private CombatTargeting() {}

    /** True when the entity is an archer/crossbowman who has unlocked stealth (>= Lv3). */
    public static boolean isStealthed(@Nullable LivingEntity entity) {
        return entity instanceof SettlerEntity s && s.isArcherStealthed();
    }

    /** Used by nearest-target goals when scanning {@link SettlerEntity} candidates. */
    public static boolean canTargetSettler(Mob attacker, @Nullable LivingEntity candidate) {
        if (!(candidate instanceof SettlerEntity s)) return false;
        if (io.github.operagtx.hearthholm.world.fort.FortPrisoners.isPrisoner(s)) return false;
        if (io.github.operagtx.hearthholm.world.village.VillageResidents.isMessenger(s)) return false;
        if (io.github.operagtx.hearthholm.world.village.VillageResidents.isVillageNpc(s)) {
            var vid = io.github.operagtx.hearthholm.world.village.VillageResidents.villageIdOf(s);
            return vid != null && attacker instanceof AshbornEntity
                    && attacker.entityTags().contains(io.github.operagtx.hearthholm.world.village.VillageResidents.TAG_RAID_PREFIX + vid);
        }
        if (s.isArcherStealthed()) return false;
        if (Professions.isShooter(s.professionId()) && findPriorityDefender(attacker, s) != null) return false;
        return true;
    }

    /**
     * If {@code candidate} is a shooter and another non-shooter combat settler is nearby to hold the
     * frontline, returns the closest such defender to {@code attacker}; otherwise {@code null}.
     */
    public static @Nullable SettlerEntity findPriorityDefender(Mob attacker, @Nullable LivingEntity candidate) {
        if (!(candidate instanceof SettlerEntity shooter) || !Professions.isShooter(shooter.professionId())) return null;
        List<SettlerEntity> nearby = attacker.level().getEntitiesOfClass(
                SettlerEntity.class,
                shooter.getBoundingBox().inflate(DEFENDER_PRIORITY_RADIUS),
                s -> isFrontlineDefender(attacker, s));
        SettlerEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (SettlerEntity s : nearby) {
            double d = attacker.distanceToSqr(s);
            if (d < bestDist) {
                bestDist = d;
                best = s;
            }
        }
        return best;
    }

    private static boolean isFrontlineDefender(Mob attacker, SettlerEntity s) {
        if (!s.isAlive() || s.isDeadOrDying() || s.isArcherStealthed()) return false;
        if (Professions.isShooter(s.professionId())) return false;
        if (!Professions.get(s.professionId()).isCombat()) return false;
        if (s.isSleeping() && attacker.distanceToSqr(s) > 64.0) return false;
        if (attacker instanceof AshbornEntity ash && ash.ignores(s)) return false;
        return attacker.canAttack(s);
    }
}
