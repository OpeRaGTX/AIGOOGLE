package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEffects;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.*;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import java.util.Comparator;

public final class PerkHooks {
    private long oathDay = Long.MIN_VALUE, rescueDay = Long.MIN_VALUE;
    private long dashReady, dashUntil, lastCombat;
    net.minecraft.core.BlockPos net;
    long replaceNet;
    java.util.UUID dog;
    private int bolts;

    public void save(ValueOutput out) {
        if (net != null) out.store("Net", BlockPos.CODEC,net);
        out.putLong("ReplaceNet",replaceNet);
        out.putLong("OathDay", oathDay);
        out.putLong("RescueDay", rescueDay);
        if (dog != null) out.store("Shepherd",UUIDUtil.CODEC,dog);
        out.putInt("BlastCount", bolts);
    }
    public void load(ValueInput in) {
        net = in.read("Net",BlockPos.CODEC).orElse(null);
        replaceNet = in.getLongOr("ReplaceNet",0L);
        oathDay = in.getLongOr("OathDay", Long.MIN_VALUE);
        rescueDay = in.getLongOr("RescueDay", Long.MIN_VALUE);
        dog = in.read("Shepherd",UUIDUtil.CODEC).orElse(null);
        bolts = in.getIntOr("BlastCount", 0);
    }

    public static float damage(SettlerEntity e, float amount) {
        int r = Balance.BODYGUARD_RADIUS;
        if (Perks.active(e, "guard_bodyguard") && !e.level().getEntitiesOfClass(SettlerEntity.class,
                e.getBoundingBox().inflate(r), o -> o != e && o.isAlive() && o.distanceToSqr(e) <= r*r).isEmpty())
            return amount * (1 - Balance.BODYGUARD_PERCENT / 100f);
        return amount;
    }

    public static boolean allowDeath(LivingEntity victim, DamageSource cause, float damage) {
        if (victim instanceof ShepherdDogEntity dog && dog.level() instanceof ServerLevel sl) return dog.recover(sl);
        if (!(victim instanceof SettlerEntity e) || !(e.level() instanceof ServerLevel level)) return true;
        long day = SettlementService.day(level);
        if (Perks.active(e, "knight_oath") && e.skillState.oathDay != day) {
            e.skillState.oathDay = day;
            e.setHealth(Balance.OATH_HEALTH);
            e.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, 60, 1));
            level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, e.getX(), e.getY()+1, e.getZ(), 24, .3, .5, .3, .1);
            e.playSound(SoundEvents.TOTEM_USE, 1, 1);
            SettlementService.notifyOwner(e, Component.translatable("message.hearthholm.oath_saved", e.getName()));
            return false;
        }
        int r = Balance.LAST_CHANCE_RADIUS;
        var healer = level.getEntitiesOfClass(SettlerEntity.class, e.getBoundingBox().inflate(r),
                h -> h != e && h.isAlive() && h.distanceToSqr(e) <= r*r && h.skillState.rescueDay != day
                        && e.settlementId() != null && e.settlementId().equals(h.settlementId()) && Perks.active(h,"healer_last_chance"))
                .stream().min(Comparator.comparingDouble(e::distanceToSqr)).orElse(null);
        if (healer == null) return true;
        healer.skillState.rescueDay = day;
        e.setHealth(Balance.LAST_CHANCE_HEALTH);
        e.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 100, 1));
        healer.skillState.patient = e;
        SettlementService.notifyOwner(e, Component.translatable("message.hearthholm.last_chance", healer.getName(), e.getName()));
        return false;
    }
    private SettlerEntity patient;
    private io.github.operagtx.hearthholm.entity.ai.Task treatment;
    public boolean treat(SettlerEntity healer, boolean find) {
        if (treatment == null && patient == null && find && healer.tickCount % 20 == 0 && Perks.active(healer, "healer_medic"))
            patient = io.github.operagtx.hearthholm.entity.ai.jobs.HealerJob.findPatient(healer, 48);
        if (patient != null) {
            treatment = io.github.operagtx.hearthholm.entity.ai.jobs.HealerJob.mend(patient);
            patient = null;
        }
        if (treatment == null) return false;
        if (Perks.active(healer, "healer_medic") && treatment.tick(healer) == io.github.operagtx.hearthholm.entity.ai.Task.Status.RUNNING) return true;
        treatment.stop(healer);
        treatment = null;
        return false;
    }

    public void tick(SettlerEntity e, ServerLevel level) {
        if (e.perks.isEmpty()) return;
        if (e.tickCount % 100 == 0) { FieldSkills.pulse(e,level); Hunting.adopt(e,level); }
        long now = level.getGameTime();
        var target = e.getTarget();
        if (target != null) lastCombat = now;
        if (target != null && now >= dashReady && e.onGround() && target.onGround() && Perks.active(e, "warrior_dash")) {
            double dist = e.distanceTo(target);
            if (dist >= Balance.DASH_MIN && dist <= Balance.DASH_MAX) {
                var impulse = target.position().subtract(e.position()).multiply(1,0,1).normalize().scale(1.2);
                e.setDeltaMovement(impulse.x, .3, impulse.z);
                dashReady = now + Balance.DASH_COOLDOWN_TICKS;
                dashUntil = now + 40;
            }
        }
        if (e.tickCount % 40 == 0 && Perks.active(e, "cavalryman_banner")) {
            int r = Balance.BANNER_RADIUS;
            for (var ally : level.getEntitiesOfClass(SettlerEntity.class, e.getBoundingBox().inflate(r),
                    a -> a.isAlive() && e.settlementId() != null && e.settlementId().equals(a.settlementId()) && a.distanceToSqr(e) <= r*r))
                ally.addEffect(new MobEffectInstance(ModEffects.RALLIED, 60, 0, false, false, false));
        }
        if (target == null && now-lastCombat >= 100 && e.tickCount % 10 == 0 && Perks.active(e,"archer_arrows")) {
            int r = Balance.ARROW_PICKUP_RADIUS;
            var arrow = level.getEntitiesOfClass(AbstractArrow.class, e.getBoundingBox().inflate(r),
                    a -> a.pickup == AbstractArrow.Pickup.ALLOWED && a.getDeltaMovement().lengthSqr() < .001
                            && a.entityTags().contains("hh_arrow_" + e.settlementId()) && a.distanceToSqr(e) <= r*r)
                    .stream().min(Comparator.comparingDouble(e::distanceToSqr)).orElse(null);
            if (arrow != null && e.freeSlots() > 0) {
                if (e.distanceToSqr(arrow) <= 4) {
                    e.store(arrow.getPickupItemStackOrigin().copy());
                    arrow.discard();
                } else if (e.getNavigation().isDone()) e.getNavigation().moveTo(arrow, 1);
            }
        }
    }

    public boolean dashHit(SettlerEntity e) {
        return dashUntil > 0 && e.level().getGameTime() <= dashUntil && Perks.active(e, "warrior_dash");
    }
    public boolean strike(SettlerEntity e, java.util.function.BooleanSupplier hit) {
        var atk = e.getAttribute(Attributes.ATTACK_DAMAGE);
        if (!dashHit(e) || atk == null) return hit.getAsBoolean();
        var id = Hearthholm.id("dash_hit");
        atk.addOrUpdateTransientModifier(new AttributeModifier(id, Balance.DASH_DAMAGE, AttributeModifier.Operation.ADD_VALUE));
        try { return hit.getAsBoolean(); }
        finally { atk.removeModifier(id); }
    }

    public static void blast(net.minecraft.world.entity.projectile.Projectile shot, net.minecraft.world.phys.HitResult hit) {
        if (!(shot.level() instanceof ServerLevel level) || !shot.removeTag("hh_blast")) return;
        var p = hit.getLocation();
        double radius = Balance.BLAST_RADIUS_X10 / 10d;
        level.sendParticles(ParticleTypes.EXPLOSION, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        for (var enemy : level.getEntitiesOfClass(LivingEntity.class, new net.minecraft.world.phys.AABB(p,p).inflate(radius),
                v -> v instanceof net.minecraft.world.entity.monster.Enemy && v.distanceToSqr(p) <= radius*radius))
            enemy.hurtServer(level, level.damageSources().explosion(shot, shot.getOwner()), Balance.BLAST_DAMAGE);
    }

    public void finishDash(SettlerEntity e, LivingEntity enemy) {
        if (dashHit(e)) {
            dashUntil = 0;
            var push = enemy.position().subtract(e.position()).multiply(1,0,1).normalize();
            enemy.push(push.x, .35, push.z);
        }
    }

    public static boolean spendArrow(SettlerEntity e) {
        return (Perks.active(e, "archer_arrows") && e.hasItem(Items.ARROW) && e.getRandom().nextInt(100) < Balance.ARROW_SAVE_PERCENT)
                || e.takeItem(Items.ARROW, 1);
    }
    public void markArrow(SettlerEntity e, AbstractArrow arrow, boolean crossbow) {
        arrow.addTag("hh_arrow_" + e.settlementId());
        if (crossbow && Perks.active(e,"crossbowman_blast") && ++bolts >= Balance.BLAST_EVERY) {
            bolts = 0;
            arrow.addTag("hh_blast");
        }
    }
}
