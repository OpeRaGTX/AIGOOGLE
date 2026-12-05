package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.registry.ModEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.util.LandRandomPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * G1: the rift golem - a summoner of rift shards. It never closes in: it keeps its distance from hostiles and calls two
 * shard spirits at a time, which strike monsters a few times and then fade. Patrols the town, follows on "With me!".
 */
public class RiftGolemEntity extends TownGolemEntity {
    public static final int SUMMON_RANGE = 20, KEEP_AWAY = 8;
    private int summonCooldown = 20;
    private int summoned;
    /** Client and server: ticks left of the summoning gesture (entity event 6). */
    private int castAnim;

    public RiftGolemEntity(EntityType<? extends RiftGolemEntity> type, Level level) {
        super(type, level);
    }

    @Override public GolemKind kind() { return GolemKind.RIFT; }

    @Override
    protected void registerKindGoals() {
        goalSelector.addGoal(2, new KeepAwayGoal());
    }

    public int castAnim() { return castAnim; }
    public int summonedTotal() { return summoned; }

    /** Strikes each of its spirits makes before fading: 3 at level 1, 5 at level 5. */
    public int spiritStrikes() { return 3 + (golemLevel() - 1) / 2; }

    public float spiritDamage() { return 3.5f + golemLevel() * 0.7f; }

    public List<ShardSpiritEntity> spirits(ServerLevel level) {
        return level.getEntitiesOfClass(ShardSpiritEntity.class, getBoundingBox().inflate(48), s -> s.isAlive() && getUUID().equals(s.summoner()));
    }

    private @Nullable LivingEntity nearestFoe(ServerLevel level, double r) {
        LivingEntity t = getTarget();
        if (t != null && t.isAlive() && t.distanceToSqr(this) <= r * r) return t;
        List<Mob> foes = level.getEntitiesOfClass(Mob.class, new AABB(blockPosition()).inflate(r, 6, r), TownGolemEntity::isFoe);
        LivingEntity best = null;
        double bd = r * r;
        for (Mob m : foes) {
            double d = m.distanceToSqr(this);
            if (d < bd) { bd = d; best = m; }
        }
        return best;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (castAnim > 0) castAnim--;
        if (level().isClientSide() || isDormant()) return;
        ServerLevel level = (ServerLevel) level();
        if (summonCooldown > 0) summonCooldown--;
        if (tickCount % 3 == 0) level.sendParticles(ParticleTypes.PORTAL, getX(), getY() + 1.6, getZ(), 1, 0.3, 0.3, 0.3, 0.2);
        if (summonCooldown == 0 && tickCount % 5 == 0) {
            LivingEntity foe = nearestFoe(level, SUMMON_RANGE);
            if (foe != null && spirits(level).isEmpty()) {   // a new pair only when the last one has faded
                summon(level, foe);
                summonCooldown = Math.max(60, 180 - golemLevel() * 20);
            }
        }
    }

    /** Two shard spirits rise around the golem and go for {@code foe}. */
    public void summon(ServerLevel level, LivingEntity foe) {
        castAnim = 20;
        level.broadcastEntityEvent(this, (byte) 6);
        int alive = spirits(level).size();
        for (int i = alive; i < 2; i++) {   // never more than two at a time
            ShardSpiritEntity s = ModEntities.SHARD_SPIRIT.create(level, EntitySpawnReason.MOB_SUMMONED);
            if (s == null) continue;
            double a = (i == 0 ? 1 : -1) * Math.PI / 2 + Math.toRadians(getYRot());
            s.snapTo(getX() + Math.cos(a) * 1.2, getY() + 1.8, getZ() + Math.sin(a) * 1.2, getYRot(), 0f);
            s.bind(this, spiritStrikes(), spiritDamage());
            s.setTarget(foe);
            level.addFreshEntity(s);
            level.sendParticles(ParticleTypes.REVERSE_PORTAL, s.getX(), s.getY(), s.getZ(), 20, 0.2, 0.3, 0.2, 0.1);
            summoned++;
        }
        level.playSound(null, blockPosition(), SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.NEUTRAL, 1.5f, 0.8f);
        level.playSound(null, blockPosition(), SoundEvents.EVOKER_PREPARE_SUMMON, SoundSource.NEUTRAL, 0.6f, 1.4f);
        if (random.nextInt(3) == 0) say("kind.summon", false);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 6) castAnim = 20;
        else super.handleEntityEvent(id);
    }

    /** A hostile closer than KEEP_AWAY: walk away from it (the spirits do the fighting). */
    private final class KeepAwayGoal extends Goal {
        private @Nullable LivingEntity threat;
        private int repath;

        KeepAwayGoal() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override
        public boolean canUse() {
            if (isDormant() || tickCount % 4 != 0) return false;
            threat = nearestFoe((ServerLevel) level(), KEEP_AWAY);
            return threat != null;
        }

        @Override
        public boolean canContinueToUse() {
            return !isDormant() && threat != null && threat.isAlive() && threat.distanceToSqr(RiftGolemEntity.this) < (KEEP_AWAY + 4) * (KEEP_AWAY + 4);
        }

        @Override
        public void start() {
            repath = 0;
            if (random.nextInt(3) == 0) say("kind.keepaway", false);
        }

        @Override
        public void tick() {
            if (threat == null) return;
            getLookControl().setLookAt(threat);
            if (--repath > 0 && !getNavigation().isDone()) return;
            repath = 15;
            Vec3 away = LandRandomPos.getPosAway(RiftGolemEntity.this, 14, 5, threat.position());
            if (away != null) getNavigation().moveTo(away.x, away.y, away.z, 1.3);
        }

        @Override
        public void stop() {
            threat = null;
            getNavigation().stop();
        }
    }

    @Override protected @Nullable SoundEvent getAmbientSound() { return random.nextInt(4) == 0 ? SoundEvents.AMETHYST_BLOCK_CHIME : null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.AMETHYST_BLOCK_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.AMETHYST_BLOCK_BREAK; }
    @Override protected SoundEvent crumbleSound() { return SoundEvents.AMETHYST_CLUSTER_BREAK; }
    @Override public float getVoicePitch() { return 0.9f; }
    @Override protected void playStepSound(BlockPos pos, BlockState state) { playSound(SoundEvents.AMETHYST_BLOCK_STEP, 0.6f, 0.8f); }
}
