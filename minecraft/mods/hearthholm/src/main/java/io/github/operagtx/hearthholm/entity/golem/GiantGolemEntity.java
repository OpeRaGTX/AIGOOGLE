package io.github.operagtx.hearthholm.entity.golem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * G1: the giant golem of iron and copper. A small golem rides on its back and shoots a bow at monsters (its arrows are
 * its own, never taken from the warehouse, and cannot be picked up). The giant itself stomps foes and knocks the crowd
 * around them back. Lots of health; when it runs low the giant walks back to a house to mend, the archer still shooting.
 */
public class GiantGolemEntity extends TownGolemEntity {
    public static final int ARCHER_RANGE = 26;
    private int shootCooldown = 40;
    /** Client and server: ticks left of the archer's draw (entity event 5). */
    private int drawAnim;
    private int arrowsShot;

    public GiantGolemEntity(EntityType<? extends GiantGolemEntity> type, Level level) {
        super(type, level);
    }

    @Override public GolemKind kind() { return GolemKind.GIANT; }
    @Override protected boolean retreatsWhenHurt() { return true; }

    @Override
    protected void registerKindGoals() {
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.15, true) {
            @Override public boolean canUse() { return !isDormant() && !isRetreating() && super.canUse(); }
            @Override public boolean canContinueToUse() { return !isDormant() && !isRetreating() && super.canContinueToUse(); }
        });
    }

    public int drawAnim() { return drawAnim; }
    public int arrowsShot() { return arrowsShot; }

    /** The little archer's eye: on the giant's back, above its head. */
    private Vec3 archerEye() {
        Vec3 back = Vec3.directionFromRotation(0, yBodyRot).scale(-0.45);
        return position().add(back).add(0, getBbHeight() + 0.55, 0);
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (drawAnim > 0) drawAnim--;
        if (level().isClientSide() || isDormant()) return;
        if (shootCooldown > 0) shootCooldown--;
        if (shootCooldown == 0 && tickCount % 5 == 0) {
            LivingEntity t = archerTarget((ServerLevel) level());
            if (t != null) {
                shoot((ServerLevel) level(), t);
                shootCooldown = Math.max(16, 36 - golemLevel() * 4);
            }
        }
    }

    /** The giant's own target if the archer sees it, otherwise the nearest foe in bow range the archer can see. */
    private @Nullable LivingEntity archerTarget(ServerLevel level) {
        LivingEntity t = getTarget();
        Vec3 eye = archerEye();
        if (t != null && t.isAlive() && t.distanceToSqr(this) <= ARCHER_RANGE * ARCHER_RANGE && sees(level, eye, t)) return t;
        List<Mob> foes = level.getEntitiesOfClass(Mob.class, new AABB(blockPosition()).inflate(ARCHER_RANGE, 10, ARCHER_RANGE), TownGolemEntity::isFoe);
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        for (Mob m : foes) {
            double d = m.distanceToSqr(this);
            if (d < bd && sees(level, eye, m)) { bd = d; best = m; }
        }
        return best;
    }

    private boolean sees(ServerLevel level, Vec3 eye, LivingEntity t) {
        HitResult r = level.clip(new ClipContext(eye, t.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
        return r.getType() == HitResult.Type.MISS;
    }

    /** One arrow from the little archer: hits only foes, vanishes where it lands, nothing to pick up. */
    public void shoot(ServerLevel level, LivingEntity target) {
        Vec3 eye = archerEye();
        Arrow arrow = new Arrow(level, eye.x, eye.y, eye.z, new ItemStack(Items.ARROW), new ItemStack(Items.BOW)) {
            @Override
            protected boolean canHitEntity(Entity e) {
                return e instanceof LivingEntity le && TownGolemEntity.isFoe(le) && super.canHitEntity(e);
            }

            @Override
            protected void onHitBlock(BlockHitResult hit) {
                super.onHitBlock(hit);
                discard();
            }
        };
        arrow.setOwner(this);
        arrow.pickup = AbstractArrow.Pickup.CREATIVE_ONLY;
        arrow.setBaseDamage(3.0 + golemLevel() * 0.8);
        if (golemLevel() >= 4) arrow.setCritArrow(true);
        double dx = target.getX() - eye.x, dz = target.getZ() - eye.z;
        double dy = target.getY(0.4) - eye.y;
        double flat = Math.sqrt(dx * dx + dz * dz);
        arrow.shoot(dx, dy + flat * 0.12, dz, 2.4f, Math.max(1f, 6f - golemLevel()));
        level.addFreshEntity(arrow);
        level.playSound(null, blockPosition(), SoundEvents.SKELETON_SHOOT, SoundSource.NEUTRAL, 1f, 1.3f);
        drawAnim = 12;
        level.broadcastEntityEvent(this, (byte) 5);
        arrowsShot++;
        if (random.nextInt(6) == 0) say("kind.shoot", false);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 5) drawAnim = 12;
        else super.handleEntityEvent(id);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        boolean hit = super.doHurtTarget(level, target);
        if (hit) {   // the stomp: everything hostile close around the target is thrown back
            playSound(SoundEvents.IRON_GOLEM_ATTACK, 1.4f, 0.55f);
            level.sendParticles(ParticleTypes.EXPLOSION, target.getX(), target.getY() + 0.3, target.getZ(), 1, 0, 0, 0, 0);
            target.setDeltaMovement(target.getDeltaMovement().add(0, 0.45, 0));
            for (Mob m : level.getEntitiesOfClass(Mob.class, target.getBoundingBox().inflate(2.5), TownGolemEntity::isFoe)) {
                if (m == target) continue;
                Vec3 push = m.position().subtract(position()).multiply(1, 0, 1).normalize().scale(1.1);
                m.push(push.x, 0.35, push.z);
                m.hurtServer(level, damageSources().mobAttack(this), (float) (getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 0.4));
            }
        }
        return hit;
    }

    @Override protected @Nullable SoundEvent getAmbientSound() { return null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.IRON_GOLEM_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.IRON_GOLEM_DEATH; }
    @Override protected SoundEvent crumbleSound() { return SoundEvents.ANVIL_LAND; }
    @Override public float getVoicePitch() { return 0.55f; }
    @Override protected void playStepSound(BlockPos pos, BlockState state) { playSound(SoundEvents.IRON_GOLEM_STEP, 1.2f, 0.6f); }
}
