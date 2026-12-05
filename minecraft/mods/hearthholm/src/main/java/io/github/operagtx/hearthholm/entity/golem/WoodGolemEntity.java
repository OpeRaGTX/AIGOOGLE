package io.github.operagtx.hearthholm.entity.golem;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PlayerRideableJumping;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * G1: the wooden golem. Patrols the town and fights, weaker than the others and quick to retreat when hurt, but it
 * grabs monsters and hurls them far away or high up. It can be ridden at a walking pace; holding and releasing the
 * jump key (like on a horse) makes it hurl its rider where he looks - up to 60-80 blocks at the top level, with a soft
 * landing. Left unridden for a minute, it walks back to its town and patrols again.
 */
public class WoodGolemEntity extends TownGolemEntity implements PlayerRideableJumping {
    public static final int RETURN_AFTER = 1200;
    private @Nullable Mob held;
    private int holdTicks, grabCooldown = 40, throwAnim, thrownTotal;
    private long riderLeftAt;
    private boolean riderHome;

    public WoodGolemEntity(EntityType<? extends WoodGolemEntity> type, Level level) {
        super(type, level);
    }

    @Override public GolemKind kind() { return GolemKind.WOOD; }
    @Override protected boolean retreatsWhenHurt() { return true; }

    @Override
    protected void registerKindGoals() {
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.2, true) {
            @Override public boolean canUse() { return !isDormant() && !isVehicle() && !isRetreating() && held == null && super.canUse(); }
            @Override public boolean canContinueToUse() { return !isDormant() && !isVehicle() && !isRetreating() && held == null && super.canContinueToUse(); }
        });
    }

    public int throwAnim() { return throwAnim; }
    public boolean isHolding() { return held != null; }
    public int thrownTotal() { return thrownTotal; }

    /** The farthest hurl of a rider at full jump: 30 blocks at level 1 .. 74 at level 5. */
    public double maxHurlDistance() { return 30 + 11 * (golemLevel() - 1); }

    // ---- grab and throw monsters ------------------------------------------------------------------------------------

    private boolean grabbable(Entity e) {
        return e instanceof Mob m && TownGolemEntity.isFoe(m) && m.getBbWidth() <= 1.6f && m.getBbHeight() <= 2.6f && m.getMaxHealth() <= 120 && !m.isPassenger();
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        if (grabCooldown <= 0 && held == null && grabbable(target)) {
            grab(level, (Mob) target);
            return true;
        }
        boolean hit = super.doHurtTarget(level, target);
        if (hit) playSound(SoundEvents.WOOD_HIT, 1f, 0.7f);
        return hit;
    }

    /** Picks the monster up over its head; it is hurled a moment later. */
    public void grab(ServerLevel level, Mob m) {
        held = m;
        holdTicks = 14;
        m.hurtServer(level, damageSources().mobAttack(this), (float) getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) * 0.5f);
        playSound(SoundEvents.WOOD_BREAK, 1f, 0.6f);
        attackAnim = 14;
        level.broadcastEntityEvent(this, (byte) 4);
    }

    private void holdTick(ServerLevel level) {
        if (held == null) return;
        if (!held.isAlive() || held.distanceToSqr(this) > 36 || isDormant()) {
            held = null;
            return;
        }
        Vec3 top = position().add(0, getBbHeight() + 0.2, 0);
        held.setPos(top.x, top.y, top.z);
        held.setDeltaMovement(Vec3.ZERO);
        held.resetFallDistance();
        if (--holdTicks <= 0) hurl(level, held);
    }

    /** The throw: high up (one in three) or far out, harder with the level. */
    private void hurl(ServerLevel level, Mob m) {
        held = null;
        grabCooldown = Math.max(40, 120 - golemLevel() * 15);
        boolean up = random.nextInt(3) == 0;
        Vec3 dir = m.position().subtract(position()).multiply(1, 0, 1);
        if (dir.lengthSqr() < 0.01) dir = Vec3.directionFromRotation(0, getYRot());
        dir = dir.normalize();
        int l = golemLevel();
        Vec3 v = up ? new Vec3(dir.x * 0.2, 1.7 + 0.2 * l, dir.z * 0.2) : new Vec3(dir.x * (1.6 + 0.45 * l), 0.75 + 0.05 * l, dir.z * (1.6 + 0.45 * l));
        m.setDeltaMovement(v);
        m.needsSync = true;
        m.setLastHurtByMob(this);
        throwAnim = 12;
        level.broadcastEntityEvent(this, (byte) 7);
        level.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, 1.2f, 0.6f);
        level.sendParticles(ParticleTypes.CLOUD, m.getX(), m.getY() + 0.5, m.getZ(), 8, 0.3, 0.3, 0.3, 0.05);
        thrownTotal++;
        addXp(3);
        if (random.nextInt(2) == 0) say("kind.throw", false);
        setTarget(null);
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 7) throwAnim = 12;
        else super.handleEntityEvent(id);
    }

    // ---- riding ------------------------------------------------------------------------------------------------------

    @Override
    protected @Nullable InteractionResult interactSpecial(ServerPlayer player, InteractionHand hand, ItemStack held) {
        if (player.isShiftKeyDown() || isDormant()) return null;
        mount(player);
        return InteractionResult.SUCCESS;
    }

    public void mount(ServerPlayer player) {
        if (isDormant() || isVehicle() || !mayCommand(player)) {
            if (!mayCommand(player)) io.github.operagtx.hearthholm.settlement.SettlementService.say(player, "tgolem_not_yours");
            return;
        }
        getNavigation().stop();
        setTarget(null);
        if (player.startRiding(this)) {
            riderLeftAt = 0;
            say("kind.ride", true);
        }
    }

    @Override
    public @Nullable LivingEntity getControllingPassenger() {
        return !isDormant() && getFirstPassenger() instanceof Player p ? p : super.getControllingPassenger();
    }

    @Override
    protected void tickRidden(Player player, Vec3 input) {
        super.tickRidden(player, input);
        setRot(player.getYRot(), player.getXRot() * 0.5f);
        yRotO = yBodyRot = yHeadRot = getYRot();
    }

    @Override
    protected Vec3 getRiddenInput(Player player, Vec3 input) {
        float side = player.xxa * 0.5f, fwd = player.zza;
        if (fwd <= 0) fwd *= 0.25f;
        return new Vec3(side, 0, fwd);
    }

    /** A walking player's pace (no sprint). */
    @Override
    protected float getRiddenSpeed(Player player) {
        return 0.1f;
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dims, float scale) {
        return new Vec3(0, dims.height() * 0.82, -0.15);
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (passenger instanceof Player && !level().isClientSide()) {
            riderLeftAt = level().getGameTime();
            riderHome = false;
            entityData_stayHere();
        }
    }

    private void entityData_stayHere() {
        if (mode() != STAY) order(STAY, null);
    }

    @Override public boolean canJump() { return !isDormant(); }
    @Override public void onPlayerJump(int power) {}
    @Override public void handleStopJump() {}

    @Override
    public void handleStartJump(int power) {
        if (level() instanceof ServerLevel sl && getControllingPassenger() instanceof ServerPlayer p) hurlRider(sl, p, power);
    }

    /**
     * Hurls the rider where he looks: {@code power} 1..100 is the jump bar (90+ = full). The launch speed is found by
     * simulating a player's flight (gravity 0.08, drag 0.98 vertical / 0.91 horizontal) to land the wanted distance.
     */
    public void hurlRider(ServerLevel level, ServerPlayer p, int power) {
        double scale = power >= 90 ? 1.0 : 0.35 + 0.65 * Math.max(0, power) / 90.0;
        double dist = Math.max(8, maxHurlDistance() * scale);
        float pitch = Math.max(18f, Math.min(55f, -p.getXRot()));   // looking down still throws a little upward
        if (-p.getXRot() < 0) pitch = 25f;
        double speed = launchSpeed(dist, Math.toRadians(pitch));
        Vec3 flat = Vec3.directionFromRotation(0, p.getYRot());
        double a = Math.toRadians(pitch);
        Vec3 v = new Vec3(flat.x * Math.cos(a) * speed, Math.sin(a) * speed, flat.z * Math.cos(a) * speed);
        p.stopRiding();
        p.teleportTo(getX(), getY() + getBbHeight() + 0.2, getZ());
        p.setDeltaMovement(v);
        p.needsSync = true;
        p.connection.send(new ClientboundSetEntityMotionPacket(p));
        p.resetFallDistance();
        Golems.markHurled(p);
        riderLeftAt = level.getGameTime();
        throwAnim = 12;
        level.broadcastEntityEvent(this, (byte) 7);
        level.playSound(null, blockPosition(), SoundEvents.PLAYER_ATTACK_KNOCKBACK, SoundSource.NEUTRAL, 1.4f, 0.5f);
        level.sendParticles(ParticleTypes.CLOUD, getX(), getY() + getBbHeight(), getZ(), 20, 0.5, 0.3, 0.5, 0.08);
        say("kind.launch", true);
        addXp(1);
        Golems.lastHurl = new Golems.Hurl(p.getUUID(), p.position(), dist, v.length());
    }

    /** Launch speed that carries a player {@code dist} blocks at {@code angle} (landing at the take-off height). */
    static double launchSpeed(double dist, double angle) {
        double lo = 0.3, hi = 12;
        for (int it = 0; it < 30; it++) {
            double mid = (lo + hi) / 2;
            if (flight(mid, angle) < dist) lo = mid; else hi = mid;
        }
        return (lo + hi) / 2;
    }

    private static double flight(double v, double angle) {
        double vx = v * Math.cos(angle), vy = v * Math.sin(angle), x = 0, y = 0;
        for (int t = 0; t < 600; t++) {
            x += vx;
            y += vy;
            vy = (vy - 0.08) * 0.98;
            vx *= 0.91;
            if (y < 0 && t > 1) return x;
        }
        return x;
    }

    // ---- tick --------------------------------------------------------------------------------------------------------

    @Override
    public void aiStep() {
        super.aiStep();
        if (throwAnim > 0) throwAnim--;
        if (level().isClientSide()) return;
        ServerLevel level = (ServerLevel) level();
        if (grabCooldown > 0) grabCooldown--;
        holdTick(level);
        if (!isVehicle() && riderLeftAt > 0 && level.getGameTime() - riderLeftAt > RETURN_AFTER && !riderHome) {
            riderHome = true;
            riderLeftAt = 0;
            if (settlementId != null) {
                order(PATROL, null);
                say("kind.home", true);
            }
        }
    }

    @Override protected @Nullable SoundEvent getAmbientSound() { return null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.WOOD_HIT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.WOOD_BREAK; }
    @Override protected SoundEvent crumbleSound() { return SoundEvents.WOOD_BREAK; }
    @Override public float getVoicePitch() { return 0.7f; }
    @Override protected void playStepSound(BlockPos pos, BlockState state) { playSound(SoundEvents.WOOD_STEP, 0.8f, 0.7f); }
}
