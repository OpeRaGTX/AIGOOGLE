package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Wave W1: a ballista on a turntable. An archer or crossbowman of the town sits behind it (see {@code ArcherJob}) and it
 * turns with them toward the nearest foe in {@link Balance#BALLISTA_RANGE}, firing a heavy bolt (one of the shooter's
 * arrows) every {@link Balance#BALLISTA_RELOAD_TICKS}. A player can take the seat too: the ballista follows their look and
 * fires on the jump key.
 */
public class BallistaEntity extends Mob {
    public static final float MIN_PITCH = -25f, MAX_PITCH = 40f, TURN_SPEED = 7f;
    /** W3: on a tower's mount the ballista may aim this far down, so it sees the foes at the tower's foot. */
    public static final float MOUNT_MAX_PITCH = 62f;
    private int reload;
    /** Game time the seated settler last confirmed it is manning the ballista (see {@code Ballistas.Man}). */
    private long lastManned;
    /** The settlement this ballista was placed in (shooters of other towns leave it alone). */
    private @Nullable UUID settlement;
    /** Client: how far the bow arms are drawn (1 = loaded). */
    public float drawn = 1f, drawnO = 1f;

    public BallistaEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
        // W3: the vanilla look control levels a mob's head every tick; the ballista keeps its bow's pitch
        this.lookControl = new net.minecraft.world.entity.ai.control.LookControl(this) {
            @Override protected boolean resetXRotOnTick() { return false; }
        };
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes().add(Attributes.MAX_HEALTH, 60).add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0).add(Attributes.ARMOR, 8);
    }

    public @Nullable UUID settlementId() { return settlement; }
    public void setSettlementId(@Nullable UUID id) { settlement = id; }

    public boolean free() { return getPassengers().isEmpty(); }

    /** W3: standing on a ballista tower's mount. */
    public boolean onMount() {
        return level().getBlockState(blockPosition().below()).getBlock() instanceof io.github.operagtx.hearthholm.block.BallistaMountBlock
                || level().getBlockState(net.minecraft.core.BlockPos.containing(getX(), getY() - 0.2, getZ())).getBlock() instanceof io.github.operagtx.hearthholm.block.BallistaMountBlock;
    }

    public float maxPitch() { return onMount() ? MOUNT_MAX_PITCH : MAX_PITCH; }

    private io.github.operagtx.hearthholm.settlement.@Nullable Settlement settlement(ServerLevel level) {
        return settlement == null ? null : io.github.operagtx.hearthholm.settlement.SettlementService.manager(level).byId(settlement);
    }

    public void manned(long gameTime) { lastManned = gameTime; }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!free()) return InteractionResult.PASS;
        if (!level().isClientSide()) {
            player.startRiding(this);
            player.sendOverlayMessage(Component.translatable("message.hearthholm.ballista_seated"));
        }
        return InteractionResult.SUCCESS;
    }

    @Override protected boolean canAddPassenger(Entity passenger) { return getPassengers().isEmpty(); }
    @Override public @Nullable LivingEntity getControllingPassenger() { return null; }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dims, float scale) {
        return new Vec3(0, 0.35, -1.05).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        if (passenger instanceof SettlerEntity s) {
            s.setYRot(getYRot());
            s.setYBodyRot(getYRot());
            s.setYHeadRot(getYRot());
            s.setXRot(getXRot());
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        return position().add(new Vec3(0, 0, -1.6).yRot(-getYRot() * Mth.DEG_TO_RAD)).add(0, 0.1, 0);
    }

    @Override
    public void travel(Vec3 input) {
        Vec3 v = getDeltaMovement();
        setDeltaMovement(0, onGround() ? -0.04 : Math.max(-0.8, v.y - 0.08), 0);
        move(MoverType.SELF, getDeltaMovement());
    }

    @Override
    public void tick() {
        super.tick();
        drawnO = drawn;
        yBodyRot = yHeadRot = getYRot();
        if (!(level() instanceof ServerLevel sl)) {
            drawn = Math.min(1f, drawn + 1f / Math.max(1, Balance.BALLISTA_RELOAD_TICKS));
            return;
        }
        if (reload > 0) reload--;
        Entity rider = getFirstPassenger();
        if (rider instanceof ServerPlayer p) {
            turnTo(p.getYRot(), Mth.clamp(p.getXRot(), MIN_PITCH, maxPitch()), 30f);
            if (p.getLastClientInput().jump() && reload <= 0) {
                boolean allowed = Bolts.researched(settlement(sl));
                if (!allowed && Bolts.isSpecial(p.getMainHandItem()))
                    p.sendOverlayMessage(Component.translatable("message.hearthholm.bolts_need_research"));
                Bolts.Kind kind = Bolts.takeFor(p, allowed);
                if (kind == null) {
                    p.sendOverlayMessage(Component.translatable("message.hearthholm.ballista_no_arrows"));
                    reload = 20;
                } else fire(sl, p, null, kind);
            }
        } else if (rider instanceof SettlerEntity s && (s.isSleeping() || sl.getGameTime() - lastManned > 60)) {
            s.stopRiding();   // the settler went off duty (sleep, meal, another task): nobody stays stuck on the seat
        } else if (rider instanceof SettlerEntity s) {
            LivingEntity target = target(sl);
            if (target != null) {
                Vec3 eye = muzzleToward(target);
                double dx = target.getX() - eye.x, dz = target.getZ() - eye.z;
                double dy = aimY(target, eye) - eye.y;
                double flat = Math.sqrt(dx * dx + dz * dz);
                float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90f;
                float pitch = (float) -(Mth.atan2(dy + flat * 0.02, flat) * Mth.RAD_TO_DEG);
                turnTo(yaw, Mth.clamp(pitch, MIN_PITCH, maxPitch()), TURN_SPEED);
                if (reload <= 0 && Math.abs(Mth.wrapDegrees(yaw - getYRot())) < 6f
                        && Math.abs(Mth.clamp(pitch, MIN_PITCH, maxPitch()) - getXRot()) < 6f) {   // W3: the bow is lowered to the target first
                    Bolts.Kind kind = Bolts.choose(s, sl, target, Bolts.researched(settlement(sl)));
                    if (s.takeItem(kind.item(), 1)) {
                        fire(sl, s, target, kind);
                        s.gainXp(1);
                    } else s.stopRiding();
                }
            }
        }
        yBodyRot = yHeadRot = getYRot();
    }

    private void turnTo(float yaw, float pitch, float maxStep) {
        float dy = Mth.clamp(Mth.wrapDegrees(yaw - getYRot()), -maxStep, maxStep);
        setYRot(getYRot() + dy);
        setXRot(getXRot() + Mth.clamp(pitch - getXRot(), -maxStep, maxStep));
    }

    /** W3: the muzzle as it will be once the ballista has turned to face {@code e}. */
    private Vec3 muzzleToward(Entity e) {
        Vec3 flat = new Vec3(e.getX() - getX(), 0, e.getZ() - getZ());
        if (flat.lengthSqr() < 1e-4) return muzzle();
        return position().add(0, 1.05, 0).add(flat.normalize().scale(0.9));
    }

    /**
     * W3: the height to aim at - the body's middle, or higher when a steep shot from a tower would graze the deck's
     * edge on the way down.
     */
    private double aimY(LivingEntity t, Vec3 from) {
        for (double f : new double[]{0.5, 0.75, 0.9}) {
            Vec3 to = new Vec3(t.getX(), t.getY(f), t.getZ());
            if (level().clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS)
                return to.y;
        }
        return t.getY(0.5);
    }

    private Vec3 muzzle() {
        return position().add(new Vec3(0, 1.05, 0.9).yRot(-getYRot() * Mth.DEG_TO_RAD));
    }

    private @Nullable LivingEntity target(ServerLevel level) {
        int r = Balance.BALLISTA_RANGE;
        List<Mob> foes = level.getEntitiesOfClass(Mob.class, new AABB(blockPosition()).inflate(r, 16, r), TownGolemEntity::isFoe);
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        for (Mob m : foes) {
            double d = m.distanceToSqr(this);
            if (d > r * r || d >= bd || d < 4) continue;
            HitResult hit = level.clip(new ClipContext(muzzleToward(m), m.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this));
            if (hit.getType() == HitResult.Type.MISS) { bd = d; best = m; }
        }
        return best;
    }

    /** One heavy bolt along the ballista's aim; settlers' bolts only hit foes. W3: special bolts add their effect. */
    public void fire(ServerLevel level, LivingEntity shooter, @Nullable LivingEntity target, Bolts.Kind kind) {
        Vec3 from = muzzle();
        boolean settlerShot = shooter instanceof SettlerEntity;
        Arrow bolt = new Arrow(level, from.x, from.y, from.z, new ItemStack(Items.ARROW), new ItemStack(Items.CROSSBOW)) {
            private boolean spent;

            @Override
            protected boolean canHitEntity(Entity e) {
                if (e == BallistaEntity.this || e == shooter) return false;
                if (settlerShot && !(e instanceof LivingEntity le && TownGolemEntity.isFoe(le))) return false;
                return super.canHitEntity(e);
            }

            @Override
            protected void onHitEntity(net.minecraft.world.phys.EntityHitResult hit) {
                super.onHitEntity(hit);
                if (spent || !(level() instanceof ServerLevel sl)) return;
                LivingEntity le = hit.getEntity() instanceof LivingEntity l ? l : null;
                if (kind == Bolts.Kind.INCENDIARY) { spent = true; Bolts.ignite(sl, hit.getLocation(), shooter, le); }
                else if (kind == Bolts.Kind.EXPLOSIVE) { spent = true; Bolts.blast(sl, hit.getLocation(), shooter, this); discard(); }
            }

            @Override
            protected void onHitBlock(net.minecraft.world.phys.BlockHitResult hit) {
                super.onHitBlock(hit);
                if (spent || !(level() instanceof ServerLevel sl)) return;
                if (kind == Bolts.Kind.INCENDIARY) { spent = true; Bolts.ignite(sl, hit.getLocation(), shooter, null); discard(); }
                else if (kind == Bolts.Kind.EXPLOSIVE) { spent = true; Bolts.blast(sl, hit.getLocation(), shooter, this); discard(); }
            }
        };
        bolt.setOwner(shooter);
        bolt.pickup = settlerShot || kind.special() ? AbstractArrow.Pickup.CREATIVE_ONLY : AbstractArrow.Pickup.ALLOWED;
        if (kind == Bolts.Kind.CHAIN) ((io.github.operagtx.hearthholm.mixin.AbstractArrowInvoker) bolt).hearthholm$setPierceLevel((byte) Balance.BOLT_CHAIN_PIERCE);
        if (kind == Bolts.Kind.INCENDIARY) bolt.igniteForSeconds(100);
        float power = 3.6f;
        bolt.setBaseDamage(Balance.BALLISTA_DAMAGE / power);
        bolt.setCritArrow(true);
        Vec3 dir = Vec3.directionFromRotation(getXRot(), getYRot());
        if (target != null) {
            double dx = target.getX() - from.x, dz = target.getZ() - from.z, dy = aimY(target, from) - from.y;
            double flat = Math.sqrt(dx * dx + dz * dz);
            dir = new Vec3(dx, dy + flat * 0.02, dz);
        }
        bolt.shoot(dir.x, dir.y, dir.z, power, settlerShot ? 1.0f : 0.4f);
        level.addFreshEntity(bolt);
        level.playSound(null, blockPosition(), SoundEvents.CROSSBOW_SHOOT, SoundSource.NEUTRAL, 1.2f, 0.55f);
        level.sendParticles(kind == Bolts.Kind.INCENDIARY ? ParticleTypes.FLAME : ParticleTypes.CRIT, from.x, from.y, from.z, 6, 0.1, 0.1, 0.1, 0.1);
        level.broadcastEntityEvent(this, (byte) 70);
        reload = Balance.BALLISTA_RELOAD_TICKS;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 70) { drawn = drawnO = 0f; return; }
        super.handleEntityEvent(id);
    }

    @Override public boolean isPushable() { return false; }
    @Override public boolean removeWhenFarAway(double distSqr) { return false; }
    @Override public boolean requiresCustomPersistence() { return true; }
    @Override public boolean canBeLeashed() { return false; }
    @Override protected boolean shouldDropLoot(ServerLevel level) { return false; }
    @Override public boolean isAffectedByPotions() { return false; }
    @Override public boolean causeFallDamage(double d, float m, DamageSource s) { return false; }

    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel sl && !isRemoved()) {
            ejectPassengers();
            spawnAtLocation(sl, new ItemStack(ModItems.BALLISTA));
            sl.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.6, getZ(), 8, 0.6, 0.3, 0.6, 0.02);
            discard();
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        if (settlement != null) out.putString("Settlement", settlement.toString());
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        settlement = in.getString("Settlement").map(s -> { try { return UUID.fromString(s); } catch (IllegalArgumentException e) { return null; } }).orElse(null);
    }
}
