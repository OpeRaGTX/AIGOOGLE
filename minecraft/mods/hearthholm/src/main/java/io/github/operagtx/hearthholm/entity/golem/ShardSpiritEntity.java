package io.github.operagtx.hearthholm.entity.golem;

import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * G1: a shard spirit called by a rift golem. It flies straight through the air at monsters, strikes a few times and
 * fades (also after 30 s, or when its golem is gone). Friends cannot hurt it and it hurts only foes.
 */
public class ShardSpiritEntity extends PathfinderMob {
    public static final int LIFETIME = 600;
    private @Nullable UUID summoner;
    private int strikesLeft = 3;
    private float damage = 4;
    private int attackCooldown, life;

    public ShardSpiritEntity(EntityType<? extends ShardSpiritEntity> type, Level level) {
        super(type, level);
        setNoGravity(true);
        noPhysics = true;
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 10)
                .add(Attributes.MOVEMENT_SPEED, 0.4)
                .add(Attributes.FLYING_SPEED, 0.6)
                .add(Attributes.ATTACK_DAMAGE, 4)
                .add(Attributes.FOLLOW_RANGE, 32);
    }

    public void bind(RiftGolemEntity golem, int strikes, float damage) {
        summoner = golem.getUUID();
        strikesLeft = strikes;
        this.damage = damage;
    }

    public @Nullable UUID summoner() { return summoner; }
    public int strikesLeft() { return strikesLeft; }

    private @Nullable RiftGolemEntity golem(ServerLevel level) {
        return summoner != null && level.getEntity(summoner) instanceof RiftGolemEntity g && g.isAlive() && !g.isDormant() ? g : null;
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        RiftGolemEntity g = golem(level);
        if (g == null || ++life > LIFETIME || strikesLeft <= 0) {
            fade(level);
            return;
        }
        LivingEntity t = getTarget();
        if (t == null || !t.isAlive() || !TownGolemEntity.isFoe(t)) {
            t = null;
            List<Mob> foes = level.getEntitiesOfClass(Mob.class, new AABB(g.blockPosition()).inflate(RiftGolemEntity.SUMMON_RANGE, 8, RiftGolemEntity.SUMMON_RANGE), TownGolemEntity::isFoe);
            double bd = Double.MAX_VALUE;
            for (Mob m : foes) {
                double d = m.distanceToSqr(this);
                if (d < bd) { bd = d; t = m; }
            }
            setTarget(t);
        }
        Vec3 goal;
        if (t != null) goal = t.position().add(0, t.getBbHeight() * 0.6, 0);
        else {
            double a = (tickCount + getId() * 37) * 0.08;
            goal = g.position().add(Math.cos(a) * 1.6, 2.4 + Math.sin(a * 1.7) * 0.3, Math.sin(a) * 1.6);
        }
        Vec3 d = goal.subtract(position());
        double len = d.length();
        Vec3 v = getDeltaMovement().scale(0.8);
        if (len > 0.01) v = v.add(d.scale(0.12 / len));
        if (v.length() > 0.6) v = v.normalize().scale(0.6);
        setDeltaMovement(v);
        if (v.horizontalDistanceSqr() > 1e-4) {
            float yaw = (float) (Math.atan2(v.z, v.x) * 180 / Math.PI) - 90f;
            setYRot(yaw);
            yBodyRot = yaw;
        }
        if (attackCooldown > 0) attackCooldown--;
        if (t != null && attackCooldown == 0 && getBoundingBox().inflate(0.5).intersects(t.getBoundingBox())) {
            if (t.hurtServer(level, damageSources().mobAttack(g), damage)) {
                level.sendParticles(ParticleTypes.ELECTRIC_SPARK, t.getX(), t.getY() + t.getBbHeight() * 0.6, t.getZ(), 10, 0.3, 0.3, 0.3, 0.2);
                playSound(SoundEvents.AMETHYST_CLUSTER_HIT, 1f, 1.4f);
            }
            strikesLeft--;
            attackCooldown = 14;
            setDeltaMovement(getDeltaMovement().scale(-0.6).add(0, 0.25, 0));
        }
        if (tickCount % 2 == 0) level.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.25, getZ(), 1, 0.05, 0.05, 0.05, 0);
    }

    private void fade(ServerLevel level) {
        level.sendParticles(ParticleTypes.REVERSE_PORTAL, getX(), getY() + 0.3, getZ(), 16, 0.2, 0.2, 0.2, 0.05);
        playSound(SoundEvents.AMETHYST_BLOCK_BREAK, 0.7f, 1.6f);
        discard();
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        Entity by = source.getEntity();
        if (by instanceof TownGolemEntity || by instanceof ShardSpiritEntity || by instanceof io.github.operagtx.hearthholm.entity.SettlerEntity
                || by instanceof net.minecraft.world.entity.player.Player) return false;
        return super.hurtServer(level, source, amount);
    }

    @Override public boolean causeFallDamage(double distance, float multiplier, DamageSource source) { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distSqr) { return false; }
    @Override protected boolean shouldDropLoot(ServerLevel level) { return false; }
    @Override protected @Nullable SoundEvent getAmbientSound() { return SoundEvents.AMETHYST_BLOCK_CHIME; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.AMETHYST_BLOCK_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.AMETHYST_BLOCK_BREAK; }
    @Override public float getVoicePitch() { return 1.7f; }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.storeNullable("Summoner", UUIDUtil.CODEC, summoner);
        out.putInt("Strikes", strikesLeft);
        out.putFloat("Damage", damage);
        out.putInt("Life", life);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        summoner = in.read("Summoner", UUIDUtil.CODEC).orElse(null);
        strikesLeft = in.getIntOr("Strikes", 3);
        damage = in.getFloatOr("Damage", 4f);
        life = in.getIntOr("Life", 0);
    }
}
