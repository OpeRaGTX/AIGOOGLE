package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;
import java.util.List;

/**
 * Mounted cavalry charge &amp; combat loop:
 * <ol>
 *   <li><b>CHARGE</b>: gallops straight at the target; on impact, rams the enemy with the horse
 *       (knocking it back ~2 blocks with impact particles &amp; sound) while simultaneously striking
 *       with the cavalryman's held mainhand weapon + charge bonus (in a single atomic hit with no
 *       invulnerability-frame loss).</li>
 *   <li><b>RUN_PAST</b>: gallops to a reachable pass point beyond the enemy so he builds run-up room,
 *       turns cleanly around (recovering immediately if blocked by a wall), and charges again.</li>
 *   <li><b>Continuous mainhand combat</b>: whenever an enemy is within weapon melee reach on weapon
 *       cooldown (even while banking/turning), the cavalryman continues attacking with his held weapon.</li>
 * </ol>
 */
public final class CavalryChargeGoal extends Goal {
    private enum Phase { CHARGE, RUN_PAST }

    private static final Identifier CHARGE_BONUS_MOD = Hearthholm.id("cavalry_charge_bonus");
    private static final double WEAPON_MELEE_REACH = 3.2;
    private static final double[] PASS_ANGLES_DEG = {0.0, 35.0, -35.0, 70.0, -70.0, 125.0, -125.0, 180.0};

    private final SettlerEntity settler;
    private Phase phase = Phase.CHARGE;
    private Vec3 pastPoint = Vec3.ZERO;
    private Vec3 lastPassPos = Vec3.ZERO;
    private long passUntil;
    private long nextRam;
    private long nextWeaponBlow;
    private int repath;
    private int passStallTicks;

    /** Telemetry for GameTests and diagnostics. */
    public int strikes;
    public int turns;
    public int weaponHits;

    public CavalryChargeGoal(SettlerEntity settler) {
        this.settler = settler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (NamedMobs.clearIfPeaceful(settler)) return false;
        LivingEntity t = settler.getTarget();
        return t != null && t.isAlive() && !NamedMobs.isPeaceful(t) && settler.isCombatant() && !settler.isRetreating() && Cavalry.mountOf(settler) != null;
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        phase = Phase.CHARGE;
        repath = 0;
        passStallTicks = 0;
        settler.setAggressive(true);
    }

    @Override
    public void stop() {
        settler.setAggressive(false);
        Horse h = Cavalry.mountOf(settler);
        if (h != null) h.getNavigation().stop();
    }

    private int weaponInterval() {
        double speed = Math.max(0.5, settler.getAttributeValue(Attributes.ATTACK_SPEED));
        return Math.max(Balance.ATTACK_INTERVAL_MIN_TICKS, (int) Math.ceil(20.0 / speed));
    }

    @Override
    public void tick() {
        Horse horse = Cavalry.mountOf(settler);
        LivingEntity target = settler.getTarget();
        if (horse == null || target == null || !(settler.level() instanceof ServerLevel level)) return;
        if (NamedMobs.isPeaceful(target)) { settler.setTarget(null); return; }

        // Ensure horse stays responsive (never grazing or rearing mid-combat)
        if (horse.isEating()) horse.setEating(false);
        if (horse.isStanding()) horse.clearStanding();

        long now = level.getGameTime();
        double dx = target.getX() - horse.getX();
        double dz = target.getZ() - horse.getZ();
        double dy = Math.abs(target.getY() - horse.getY());
        double flat = Math.hypot(dx, dz);
        double gallop = Cavalry.chargeSpeed(horse);

        settler.getLookControl().setLookAt(target, 30f, 30f);

        if (phase == Phase.CHARGE) {
            if (--repath <= 0 || horse.getNavigation().isDone()) {
                repath = 3;
                horse.getNavigation().moveTo(target, gallop);
            }
            horse.getLookControl().setLookAt(target, 35f, 20f);

            double ramReach = Balance.CAVALRY_REACH_X10 / 10.0;
            if (flat <= ramReach && dy <= 2.8 && now >= nextRam) {
                Vec3 dir = flat < 0.05
                        ? horizontalForward(horse)
                        : new Vec3(dx / flat, 0.0, dz / flat);
                ramWithWeapon(level, target, horse, dir, now);
                pastPoint = chooseSafePassPoint(level, horse, target, dir);
                lastPassPos = horse.position();
                passStallTicks = 0;
                passUntil = now + Balance.CAVALRY_PASS_TICKS;
                phase = Phase.RUN_PAST;
                repath = 0;
                return;
            }

            // Even while closing in or waiting on ram cooldown, slash with mainhand weapon if in melee reach
            if (flat <= WEAPON_MELEE_REACH && dy <= 3.0 && now >= nextWeaponBlow) {
                swingMainhandWeapon(level, target, now, false);
            }
        } else {
            if (--repath <= 0 || horse.getNavigation().isDone()) {
                repath = 5;
                horse.getNavigation().moveTo(pastPoint.x, pastPoint.y, pastPoint.z, gallop);
            }
            horse.getLookControl().setLookAt(pastPoint.x, horse.getEyeY(), pastPoint.z, 35f, 20f);

            // Continue attacking with the mainhand weapon if the target (or an adjacent foe) stays in melee reach while riding past
            if (flat <= WEAPON_MELEE_REACH && dy <= 3.0 && now >= nextWeaponBlow) {
                swingMainhandWeapon(level, target, now, false);
            }

            // Detect obstacle stalls so the horse never presses against a wall for 4 seconds during RUN_PAST
            if ((now & 3L) == 0L) {
                double movedSqr = horse.position().distanceToSqr(lastPassPos);
                lastPassPos = horse.position();
                if (movedSqr < 0.16) {
                    passStallTicks += 4;
                } else {
                    passStallTicks = 0;
                }
            }

            boolean reachedPast = horse.position().distanceToSqr(pastPoint) <= 6.25;
            if (flat >= Balance.CAVALRY_TURN_DISTANCE || reachedPast || passStallTicks >= 16 || now >= passUntil) {
                phase = Phase.CHARGE;
                turns++;
                repath = 0;
            }
        }
    }

    /**
     * Full mounted horse ram + simultaneous mainhand weapon strike:
     * 1) Deals mainhand weapon damage + charge bonus atomically (no vanilla i-frame swallowing);
     * 2) Launches the enemy ~2 blocks backward along the charge vector;
     * 3) Shoves any other hostile mob standing directly in the horse's path;
     * 4) Emits knockback sound &amp; hoof-dust/crit impact particles.
     */
    private void ramWithWeapon(ServerLevel level, LivingEntity target, Horse horse, Vec3 dir, long now) {
        strikes++;
        nextRam = now + Balance.CAVALRY_BLOW_PAUSE_TICKS;

        // 1. Mainhand weapon strike with charge bonus combined atomically
        swingMainhandWeapon(level, target, now, true);

        // 2. Calibrated ~2-block horse ram knockback (applied AFTER doHurtTarget so vanilla hit knockback does not overwrite it)
        applyRamKnockback(target, dir, 1.0);

        // 3. Light collateral trample shove on any other hostile mob caught directly in front of the horse
        List<LivingEntity> bystanders = level.getEntitiesOfClass(LivingEntity.class,
                target.getBoundingBox().inflate(1.8, 1.0, 1.8),
                e -> e != target && e != settler && e != horse && e.isAlive()
                        && e instanceof Enemy && !settler.isProtectedOwner(e) && !NamedMobs.isPeaceful(e));
        for (LivingEntity foe : bystanders) {
            Vec3 away = foe.position().subtract(horse.position()).multiply(1, 0, 1);
            Vec3 shoveDir = away.lengthSqr() > 0.01 ? away.normalize() : dir;
            applyRamKnockback(foe, shoveDir, 0.75);
        }

        // 4. Visceral impact audio & visual effects
        level.playSound(null, target.blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, 0.9f, 0.95f);
        level.playSound(null, horse.blockPosition(), SoundEvents.HORSE_GALLOP, SoundSource.NEUTRAL, 0.8f, 1.1f);
        level.sendParticles(ParticleTypes.CLOUD, target.getX(), target.getY() + 0.5, target.getZ(), 8, 0.35, 0.2, 0.35, 0.08);
        level.sendParticles(ParticleTypes.CRIT, target.getX(), target.getY() + 1.1, target.getZ(), 6, 0.3, 0.25, 0.3, 0.12);
    }

    /** Swings and deals damage with the cavalryman's currently held mainhand weapon (optionally boosted by charge momentum). */
    private void swingMainhandWeapon(ServerLevel level, LivingEntity target, long now, boolean withChargeBonus) {
        nextWeaponBlow = now + weaponInterval();
        settler.swingArm(InteractionHand.MAIN_HAND);

        AttributeInstance atk = settler.getAttribute(Attributes.ATTACK_DAMAGE);
        boolean addedBonus = false;
        if (withChargeBonus && atk != null && Balance.CAVALRY_CHARGE_BONUS_X10 > 0) {
            atk.addOrUpdateTransientModifier(new AttributeModifier(
                    CHARGE_BONUS_MOD,
                    Balance.CAVALRY_CHARGE_BONUS_X10 / 10.0,
                    AttributeModifier.Operation.ADD_VALUE));
            addedBonus = true;
        }
        try {
            if (settler.doHurtTarget(level, target)) {
                weaponHits++;
            }
        } finally {
            if (addedBonus && atk != null) {
                atk.removeModifier(CHARGE_BONUS_MOD);
            }
        }
    }

    /** Launches {@code target} roughly 2 blocks along {@code dir}, respecting knockback resistance with a guaranteed impact floor. */
    private static void applyRamKnockback(LivingEntity target, Vec3 dir, double scale) {
        double resist = Mth.clamp(target.getAttributeValue(Attributes.KNOCKBACK_RESISTANCE), 0.0, 1.0);
        double factor = Math.max(0.35, 1.0 - resist * 0.65) * scale;
        double horiz = (Balance.CAVALRY_RAM_KNOCKBACK_X100 / 100.0) * factor;
        double lift = (Balance.CAVALRY_RAM_LIFT_X100 / 100.0) * factor;
        Vec3 cur = target.getDeltaMovement();
        target.setDeltaMovement(dir.x * horiz, Math.max(cur.y, lift), dir.z * horiz);
        target.needsSync = true;
    }

    /** Picks a reachable open point past {@code target} so the horse smoothly rides past and turns around cleanly. */
    private static Vec3 chooseSafePassPoint(ServerLevel level, Horse horse, LivingEntity target, Vec3 dir) {
        double dist = Balance.CAVALRY_TURN_DISTANCE + 2.0;
        for (double angleDeg : PASS_ANGLES_DEG) {
            double rad = Math.toRadians(angleDeg);
            double cos = Math.cos(rad), sin = Math.sin(rad);
            double rx = dir.x * cos - dir.z * sin;
            double rz = dir.x * sin + dir.z * cos;
            BlockPos raw = BlockPos.containing(target.getX() + rx * dist, target.getY(), target.getZ() + rz * dist);
            BlockPos safe = SmartRouting.snapToSafeGround(level, raw, false);
            if (safe == null) continue;
            Path path = horse.getNavigation().createPath(safe, 2);
            if (path != null && path.canReach()) {
                return Vec3.atBottomCenterOf(safe);
            }
        }
        return new Vec3(target.getX() + dir.x * dist, target.getY(), target.getZ() + dir.z * dist);
    }

    private static Vec3 horizontalForward(Horse horse) {
        Vec3 look = horse.getLookAngle().multiply(1, 0, 1);
        return look.lengthSqr() > 0.001 ? look.normalize() : new Vec3(1, 0, 0);
    }
}
