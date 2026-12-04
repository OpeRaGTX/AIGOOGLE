package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * Bow attack for settlers (vanilla's {@code RangedBowAttackGoal} needs a Monster): keeps 6 to 14 blocks from the
 * target, kites immediately to {@link Balance#ARCHER_KITE_DISTANCE} blocks away if any enemy closes inside ~2 blocks,
 * draws the bow for a second, and shoots.
 */
public final class SettlerRangedGoal extends Goal {
    private static final double[] KITE_ANGLES_DEG = {0, 35, -35, 70, -70, 110, -110, 150};

    private final SettlerEntity settler;
    private int cooldown, seeTime, repath;
    private @Nullable LivingEntity kiteThreat;
    private int kiteTicks, kiteRepath;
    private final io.github.operagtx.hearthholm.combat.Strafe strafe = new io.github.operagtx.hearthholm.combat.Strafe();   // wave L1: sidestep while aiming

    public SettlerRangedGoal(SettlerEntity settler) {
        this.settler = settler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override
    public boolean canUse() {
        if (io.github.operagtx.hearthholm.combat.NamedMobs.clearIfPeaceful(settler)) return false;
        LivingEntity t = settler.getTarget();
        return t != null && t.isAlive() && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(t)
                && settler.isCombatant() && !settler.isSleeping() && !settler.isRetreating() && settler.isRanged();
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override
    public void start() {
        settler.setAggressive(true);
        cooldown = 15;
        seeTime = 0;
        kiteThreat = null;
        kiteTicks = 0;
        kiteRepath = 0;
    }

    @Override
    public void stop() {
        settler.setAggressive(false);
        settler.stopUsingItem();
        seeTime = 0;
        kiteThreat = null;
        kiteTicks = 0;
        kiteRepath = 0;
        strafe.reset();
        settler.getNavigation().stop();
    }

    @Override
    public void tick() {
        LivingEntity t = settler.getTarget();
        if (t == null) return;
        double dist = Math.sqrt(settler.distanceToSqr(t));
        boolean sees = settler.getSensing().hasLineOfSight(t);
        seeTime = sees ? Math.max(1, seeTime + 1) : Math.min(-1, seeTime - 1);

        // Wave 8: if any enemy closes inside ~2 blocks, break off draw and sprint 6 blocks away before resuming fire
        LivingEntity closeThreat = findCloseThreat(t);
        if (closeThreat != null) {
            kiteThreat = closeThreat;
            kiteTicks = 50;
        }
        if (kiteThreat != null) {
            double safeDist = Balance.ARCHER_KITE_DISTANCE;
            if (!kiteThreat.isAlive() || settler.distanceToSqr(kiteThreat) >= safeDist * safeDist || --kiteTicks <= 0) {
                kiteThreat = null;
                kiteTicks = 0;
                cooldown = Math.min(cooldown, 4);
                settler.getNavigation().stop();
            } else {
                if (settler.isUsingItem()) settler.stopUsingItem();
                strafe.reset();
                settler.getLookControl().setLookAt(kiteThreat, 30f, 30f);
                if (--kiteRepath <= 0) {
                    kiteRepath = 6;
                    BlockPos awayPos = findKiteSpot(kiteThreat, safeDist + 0.5);
                    if (awayPos != null) {
                        settler.getNavigation().moveTo(awayPos.getX() + 0.5, awayPos.getY(), awayPos.getZ() + 0.5, 1.35 * settler.moveFactor());
                    }
                }
                return;
            }
        }

        settler.getLookControl().setLookAt(t, 30f, 30f);
        double minRange = Balance.ARCHER_KITE_DISTANCE;
        if ((sees && dist < minRange) || !sees || dist > 14) {
            strafe.reset();
            if (--repath <= 0) {
                repath = 10;
                if (sees && dist < minRange) {
                    BlockPos awayPos = findKiteSpot(t, minRange + 1.5);
                    if (awayPos != null) {
                        settler.getNavigation().moveTo(awayPos.getX() + 0.5, awayPos.getY(), awayPos.getZ() + 0.5, 1.2 * settler.moveFactor());
                    }
                } else {
                    settler.getNavigation().moveTo(t, 1.0 * settler.moveFactor());
                }
            }
        } else {   // wave L1: in range (6..14 blocks): sidestep instead of standing still
            if (!strafe.active()) settler.getNavigation().stop();
            strafe.tick(settler, t, dist, 14);
        }
        if (settler.isUsingItem()) {
            if (!sees && seeTime < -60) {
                settler.stopUsingItem();
            } else if (sees && settler.getTicksUsingItem() >= drawTicks()) {
                int drawn = settler.getTicksUsingItem();
                settler.stopUsingItem();
                shoot(t, dist, drawn);
                cooldown = 22;
            }
        } else if (--cooldown <= 0 && seeTime >= -60 && sees && dist < 22) {
            settler.startUsingItem(InteractionHand.MAIN_HAND);
        }
    }

    private @Nullable LivingEntity findCloseThreat(LivingEntity primaryTarget) {
        double trigger = Balance.ARCHER_KITE_TRIGGER_X10 / 10.0;
        double triggerSq = trigger * trigger;
        LivingEntity best = primaryTarget.isAlive() && settler.distanceToSqr(primaryTarget) <= triggerSq ? primaryTarget : null;
        double bestSq = best != null ? settler.distanceToSqr(best) : triggerSq;
        List<Mob> nearby = settler.level().getEntitiesOfClass(Mob.class, settler.getBoundingBox().inflate(trigger),
                m -> m instanceof Enemy && m.isAlive() && !(m instanceof SettlerEntity)
                        && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(m));
        for (Mob m : nearby) {
            double d = settler.distanceToSqr(m);
            if (d <= bestSq) {
                bestSq = d;
                best = m;
            }
        }
        return best;
    }

    private @Nullable BlockPos findKiteSpot(LivingEntity threat, double radius) {
        if (!(settler.level() instanceof ServerLevel sl)) return null;
        Vec3 away = settler.position().subtract(threat.position()).multiply(1, 0, 1);
        if (away.lengthSqr() < 1.0e-4) {
            away = Vec3.directionFromRotation(0f, settler.getYRot() + 180f);
        } else {
            away = away.normalize();
        }
        double baseRad = Math.atan2(away.z, away.x);
        int baseY = settler.blockPosition().getY();
        for (double dist : new double[]{radius, radius - 1.0, radius + 1.5}) {
            if (dist < 2.0) continue;
            for (double deg : KITE_ANGLES_DEG) {
                double ang = baseRad + Math.toRadians(deg);
                int x = (int) Math.floor(settler.getX() + Math.cos(ang) * dist);
                int z = (int) Math.floor(settler.getZ() + Math.sin(ang) * dist);
                for (int dy : new int[]{0, 1, -1, 2, -2}) {
                    BlockPos p = new BlockPos(x, baseY + dy, z);
                    if (SmartRouting.isSafeStandPos(sl, p, false)) return p;
                }
            }
        }
        return BlockPos.containing(settler.getX() + away.x * radius, settler.getY(), settler.getZ() + away.z * radius);
    }

    /** Wave L1: a crossbow takes longer to draw than a bow. */
    private int drawTicks() {
        return settler.getMainHandItem().is(Items.CROSSBOW) ? Balance.CROSSBOW_DRAW_TICKS : Balance.ARCHER_DRAW_TICKS;
    }

    private void shoot(LivingEntity target, double dist, int drawn) {
        if (!(settler.level() instanceof ServerLevel sl) || !io.github.operagtx.hearthholm.skills.PerkHooks.spendArrow(settler)) return;
        ItemStack bow = settler.getMainHandItem();
        ItemStack ammo = new ItemStack(Items.ARROW);
        boolean crossbow = bow.is(Items.CROSSBOW);
        float power = crossbow ? 1f : BowItem.getPowerForTime(drawn);   // vanilla: 0..1 from the draw time, full at one second; a loaded crossbow always shoots at full power
        AbstractArrow arrow = ProjectileUtil.getMobArrow(settler, ammo, power, bow);
        // vanilla bow: damage = ceil(speed x base damage) = 3 x 2 = 6 at full charge; a small bonus per level
        double baseDmg = 2.0 + Balance.ARCHER_DMG_PER_LEVEL_PCT / 100.0 * (settler.effectiveLevel(settler.professionId()) - 1) + (crossbow ? Balance.CROSSBOW_EXTRA_DAMAGE_X10 / 10.0 : 0);
        if (settler.hasFallenComradesMorale()) {
            baseDmg *= (1.0 + Balance.FALLEN_COMRADES_DMG_PERCENT / 100.0);
        }
        settler.skillState.markArrow(settler, arrow, crossbow);
        arrow.setBaseDamage(settler.hasEffect(io.github.operagtx.hearthholm.registry.ModEffects.RALLIED) ? baseDmg * (1 + Balance.BANNER_PERCENT / 100d) : baseDmg);
        arrow.setCritArrow(false);
        arrow.pickup = AbstractArrow.Pickup.ALLOWED;
        double dx = target.getX() - settler.getX(), dy = target.getY(0.3333) - arrow.getY(), dz = target.getZ() - settler.getZ();
        double d = Math.sqrt(dx * dx + dz * dz);
        Projectile.spawnProjectileUsingShoot(arrow, sl, ammo, dx, dy + d * 0.2, dz, power * (crossbow ? 3.15f : 3.0f), crossbow ? 0.5f : 1.5f);   // a crossbow is steadier than a bow: less scatter
        if (bow.isDamageableItem()) bow.hurtAndBreak(1, settler, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        settler.playSound(crossbow ? SoundEvents.CROSSBOW_SHOOT : SoundEvents.SKELETON_SHOOT, 1f, 1f / (settler.getRandom().nextFloat() * 0.4f + 0.8f));
        settler.gainXp(1);
        var st = settler.settlement();
        if (st != null) st.stats.merge("arrows_used", 1, Integer::sum);
    }
}
