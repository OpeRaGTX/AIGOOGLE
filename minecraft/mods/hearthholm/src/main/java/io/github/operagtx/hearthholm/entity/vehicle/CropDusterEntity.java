package io.github.operagtx.hearthholm.entity.vehicle;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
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
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave W1: the crop duster - a coal-fired biplane the engineer assembles. Right-click with coal, charcoal or a coal block
 * to fill the tank, right-click to board (pilot in front, one passenger behind), sneak + right-click for the 27-slot cargo
 * hold, right-click with an iron ingot to patch it up.
 * <p>
 * Flight (simulated by the pilot's client like any ridden mount) - "mouse aim" as in arcade flight games: the plane
 * steers towards where the pilot looks. A yaw error makes it bank, and the bank is what turns it (a coordinated turn);
 * the nose follows the look up and down at a limited rate. A/D bank by hand and turn the pilot's view with the plane.
 * W/S move the throttle lever, which stays where it is set. Climbing trades speed for height, diving gains speed; below
 * take-off speed the wings lose lift, the plane sinks and drops its nose. With an empty tank the engine stops and it
 * glides. Fuel burns on the server while a pilot sits in it.
 */
public class CropDusterEntity extends Mob {
    public static final float MAX_SPEED = 1.0f, DIVE_SPEED = 1.6f, TAKEOFF_SPEED = 0.45f, MAX_PITCH = 45f;
    /** Bank (degrees) at which the plane turns at its full rate; turn rate in degrees per tick at cruise speed. */
    static final float FULL_BANK = 60f, TURN_RATE = 4.2f, ROLL_RATE = 5f, PITCH_RATE = 3f;
    public static final int CARGO_SLOTS = 27;
    private static final EntityDataAccessor<Integer> FUEL = SynchedEntityData.defineId(CropDusterEntity.class, EntityDataSerializers.INT);

    private final SimpleContainer cargo = new SimpleContainer(CARGO_SLOTS);
    /** Client-side flight state (the pilot's client simulates the plane). */
    public float speed, throttle, roll, rollO, propeller, propellerO;
    /** Yaw the plane turned this tick (passengers turn with it) and the part of it the pilot's view follows (A/D). */
    private float deltaRotation, pilotDelta;
    /** Observers' clients only: last yaw, to bank the plane from how fast it turns. */
    private float seenYaw = Float.NaN;

    public CropDusterEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, Balance.PLANE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ARMOR, 6)
                .add(Attributes.CAMERA_DISTANCE, 9.0);   // F5 view from behind the whole biplane, not from inside a wing
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(FUEL, 0);
    }

    public int fuel() { return entityData.get(FUEL); }
    public void setFuel(int ticks) { entityData.set(FUEL, Mth.clamp(ticks, 0, maxFuel())); }
    public static int maxFuel() { return Balance.PLANE_TANK_SECONDS * 20; }
    public static int fuelPerCoal() { return Balance.PLANE_SECONDS_PER_COAL * 20; }

    public SimpleContainer cargo() { return cargo; }

    public boolean flying() { return !onGround() && speed >= TAKEOFF_SPEED; }

    // ---- interaction ----

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        ItemStack held = player.getItemInHand(hand);
        int perItem = held.is(Items.COAL_BLOCK) ? fuelPerCoal() * 9 : held.is(ItemTags.COALS) ? fuelPerCoal() : 0;
        if (perItem > 0 && !player.isSecondaryUseActive()) {
            if (level().isClientSide()) return InteractionResult.SUCCESS;
            int room = (maxFuel() - fuel()) / perItem;
            if (room <= 0) {
                player.sendOverlayMessage(Component.translatable("message.hearthholm.plane_tank_full"));
                return InteractionResult.SUCCESS;
            }
            int n = Math.min(room, held.getCount());
            setFuel(fuel() + n * perItem);
            if (!player.getAbilities().instabuild) held.shrink(n);
            playSound(SoundEvents.BUNDLE_INSERT, 1f, 0.8f);
            player.sendOverlayMessage(Component.translatable("message.hearthholm.plane_fuel", fuel() * 100 / maxFuel()));
            return InteractionResult.SUCCESS;
        }
        if (held.is(Items.IRON_INGOT) && getHealth() < getMaxHealth() && !player.isSecondaryUseActive()) {
            if (level().isClientSide()) return InteractionResult.SUCCESS;
            heal(10);
            if (!player.getAbilities().instabuild) held.shrink(1);
            playSound(SoundEvents.ANVIL_USE, 0.6f, 1.3f);
            player.sendOverlayMessage(Component.translatable("message.hearthholm.plane_repaired", (int) getHealth(), (int) getMaxHealth()));
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive()) {
            if (!level().isClientSide()) {
                player.openMenu(new SimpleMenuProvider((id, inv, p) -> new ChestMenu(MenuType.GENERIC_9x3, id, inv, cargo, 3),
                        Component.translatable("gui.hearthholm.plane_cargo")));
            }
            return InteractionResult.SUCCESS;
        }
        if (getPassengers().size() < 2) {
            if (!level().isClientSide()) {
                player.startRiding(this);
                if (fuel() <= 0) player.sendOverlayMessage(Component.translatable("message.hearthholm.plane_no_fuel"));
                else if (getFirstPassenger() == player) player.sendOverlayMessage(Component.translatable("message.hearthholm.plane_controls"));
            }
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().size() < 2;
    }

    @Override
    public @Nullable LivingEntity getControllingPassenger() {
        return getFirstPassenger() instanceof Player p ? p : null;
    }

    @Override
    public boolean isFlyingVehicle() {
        return true;
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dims, float scale) {
        int index = getPassengers().indexOf(passenger);
        // the model is drawn 1.5x (hull 0.28-1.22 high, upper wing from 1.88 up and 0.38-1.5 ahead of the centre).
        // Pilot in the rear cockpit behind the wing, passenger in the front cockpit under it. A seated rider's hips sit
        // 0.15 above the seat height below; feet are normalised by the rider's own vehicle attachment (player 0.6,
        // settler 0.7) so both sit alike: shoulders at the rim, arms inside, only the heads show.
        boolean pilot = index <= 0;
        double back = pilot ? -0.42 : 0.66;
        double seat = pilot ? 0.36 : 0.32;
        double y = seat - 0.6 + passenger.getVehicleAttachmentPoint(this).y;
        return new Vec3(0, y, back).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        float turn = passenger == getControllingPassenger() ? pilotDelta : deltaRotation;
        if (passenger.isLocalInstanceAuthoritative() && turn != 0) {
            passenger.setYRot(passenger.getYRot() + turn);
            passenger.setYHeadRot(passenger.getYHeadRot() + turn);
        }
        if (passenger instanceof Player) clampRotation(passenger);
        else if (passenger instanceof LivingEntity rider) {   // settlers face the way the plane flies
            rider.setYRot(getYRot());
            rider.yRotO = yRotO;
            rider.setYBodyRot(getYRot());
            rider.setYHeadRot(getYRot());
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        clampRotation(passenger);
    }

    /** Like a boat: the body sits facing forward (legs inside the hull), the head turns at most 105 degrees. */
    private void clampRotation(Entity passenger) {
        passenger.setYBodyRot(getYRot());
        float delta = Mth.wrapDegrees(passenger.getYRot() - getYRot());
        float clamped = Mth.clamp(delta, -105f, 105f);
        passenger.yRotO += clamped - delta;
        passenger.setYRot(passenger.getYRot() + clamped - delta);
        passenger.setYHeadRot(passenger.getYRot());
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 side = new Vec3(2.6, 0, 0).yRot(-getYRot() * Mth.DEG_TO_RAD);
        return position().add(side).add(0, 0.2, 0);
    }

    // ---- flight ----

    @Override
    protected void tickRidden(Player pilot, Vec3 input) {
        super.tickRidden(pilot, input);
        float manual = (float) input.x;   // A = +1 (left), D = -1
        float lift = Mth.clamp(speed / TAKEOFF_SPEED, 0f, 1f);
        boolean ground = onGround();
        float yawRate;
        rollO = roll;
        if (ground) {
            // taxiing: steer with A/D, or towards the look at a walking pace; wings level
            float aim = Mth.clamp(Mth.wrapDegrees(pilot.getYRot() - getYRot()) * 0.08f, -1.6f, 1.6f);
            yawRate = manual != 0 ? -manual * 2.2f : aim;
            roll = approach(roll, 0f, ROLL_RATE);
        } else {
            float wantRoll;
            if (manual != 0) {
                wantRoll = -manual * 50f;   // bank by hand; the view turns with the plane
            } else {
                float err = Mth.wrapDegrees(pilot.getYRot() - getYRot());
                wantRoll = Mth.clamp(err * 1.5f, -FULL_BANK, FULL_BANK);
            }
            roll = approach(roll, wantRoll, ROLL_RATE);
            float rate = TURN_RATE * Mth.clamp(speed / 0.6f, 0.35f, 1.2f);
            yawRate = roll / FULL_BANK * rate;
            if (manual == 0)   // a touch of rudder so small corrections settle instead of hunting
                yawRate += Mth.clamp(Mth.wrapDegrees(pilot.getYRot() - getYRot()) * 0.04f, -0.5f, 0.5f);
        }
        deltaRotation = yawRate;
        pilotDelta = manual != 0 ? yawRate : 0f;
        setYRot(getYRot() + yawRate);
        // the nose follows the look; on the ground it stays level until there is speed to rotate, in a stall it drops
        float want = Mth.clamp(pilot.getXRot(), -MAX_PITCH, MAX_PITCH);
        if (ground) want = speed >= TAKEOFF_SPEED ? Math.min(0f, want) : 0f;
        else if (lift < 1f) want = Math.max(want, 25f * (1f - lift));
        if (fuel() <= 0 && !ground) want = Math.max(want, 4f);
        setXRot(approach(getXRot(), want, PITCH_RATE * (0.5f + 0.5f * lift)));
        yBodyRot = yHeadRot = getYRot();
    }

    private static float approach(float from, float to, float step) {
        return from < to ? Math.min(to, from + step) : Math.max(to, from - step);
    }

    @Override
    protected Vec3 getRiddenInput(Player pilot, Vec3 input) {
        return new Vec3(pilot.xxa, 0, pilot.zza);
    }

    @Override
    public void travel(Vec3 input) {
        if (getControllingPassenger() instanceof Player) {
            fly(input);
            return;
        }
        deltaRotation = pilotDelta = 0;
        speed = Math.max(0, speed - 0.02f);
        Vec3 v = getDeltaMovement();
        double drag = onGround() ? 0.5 : 0.96;
        double vy = onGround() ? -0.04 : Math.max(-0.5, v.y - 0.04);
        setDeltaMovement(v.x * drag, vy, v.z * drag);
        move(MoverType.SELF, getDeltaMovement());
    }

    private void fly(Vec3 input) {
        boolean engine = fuel() > 0;
        boolean ground = onGround();
        float fwd = (float) input.z;
        // the throttle lever stays where it is set; S at idle on the ground is the wheel brake
        if (fwd > 0) throttle = Math.min(1f, throttle + 0.025f);
        else if (fwd < 0) throttle = Math.max(0f, throttle - 0.035f);
        if (!engine) throttle = 0f;
        float thrust = engine ? throttle * 0.022f : 0f;
        float drag = 0.012f * speed + 0.008f * speed * speed + (ground ? 0.004f : 0f);
        float pitchRad = getXRot() * Mth.DEG_TO_RAD;   // positive = nose down
        speed += thrust - drag + (ground ? 0f : Mth.sin(pitchRad) * 0.03f);   // climbing costs speed, diving gives it
        if (ground && fwd < 0 && throttle <= 0f) speed -= 0.03f;
        speed = Mth.clamp(speed, 0f, DIVE_SPEED);
        float lift = Mth.clamp(speed / TAKEOFF_SPEED, 0f, 1f);
        Vec3 dir = Vec3.directionFromRotation(getXRot(), getYRot());
        Vec3 want;
        if (ground && speed < TAKEOFF_SPEED) {
            Vec3 flat = Vec3.directionFromRotation(0, getYRot()).scale(speed);
            want = new Vec3(flat.x, -0.04, flat.z);
        } else {
            want = dir.scale(speed);
            if (lift < 1f) want = want.add(0, -0.45 * (1f - lift), 0);   // not enough air over the wings: sink
        }
        // a little inertia: the plane carries its momentum through a turn instead of snapping to the new heading
        Vec3 motion = getDeltaMovement().lerp(want, ground ? 0.6 : 0.3);
        setDeltaMovement(motion);
        move(MoverType.SELF, motion);
        if (horizontalCollision) speed *= 0.3f;
    }

    @Override
    public void tick() {
        super.tick();
        yBodyRot = yHeadRot = getYRot();
        propellerO = propeller;
        boolean piloted = getControllingPassenger() instanceof Player;
        if (piloted && fuel() > 0) propeller += 0.6f + Math.max(throttle, speed) * 1.4f;
        if (level() instanceof ServerLevel sl) {
            if (piloted && fuel() > 0) {
                setFuel(fuel() - 1);
                if (fuel() == 0 && getControllingPassenger() instanceof Player p)
                    p.sendOverlayMessage(Component.translatable("message.hearthholm.plane_out_of_fuel"));
                if (tickCount % 4 == 0) {
                    Vec3 ex = position().add(new Vec3(0.65, 1.1, 1.7).yRot(-getYRot() * Mth.DEG_TO_RAD));
                    sl.sendParticles(ParticleTypes.SMOKE, ex.x, ex.y, ex.z, 1, 0.02, 0.02, 0.02, 0.01);
                }
                if (tickCount % 10 == 0) level().playSound(null, getX(), getY(), getZ(), SoundEvents.MINECART_RIDING,
                        SoundSource.NEUTRAL, 0.35f, 0.5f + Math.min(1f, (float) getDeltaMovement().length()) * 0.6f);
            }
        } else if (!piloted) {
            speed = 0;
        }
        if (!piloted) { roll = rollO = 0; deltaRotation = pilotDelta = 0; throttle = 0; }
        else if (level().isClientSide() && !isLocalInstanceAuthoritative()) {   // someone else flies it: bank by turn rate
            float yaw = getYRot();
            float rate = Float.isNaN(seenYaw) ? 0f : Mth.wrapDegrees(yaw - seenYaw);
            seenYaw = yaw;
            rollO = roll;
            roll = Mth.lerp(0.3f, roll, Mth.clamp(rate / TURN_RATE * FULL_BANK, -FULL_BANK, FULL_BANK));
        }
    }

    @Override
    public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource source) {
        return false;
    }

    /** No horse-heart rows over the food bar: the plane's own gauges sit above the hotbar. */
    @Override public boolean showVehicleHealth() { return false; }
    @Override public boolean isPushable() { return false; }
    @Override public boolean canBeCollidedWith(@Nullable Entity other) { return true; }
    @Override public boolean removeWhenFarAway(double distSqr) { return false; }
    @Override public boolean requiresCustomPersistence() { return true; }
    @Override public boolean canBeLeashed() { return false; }
    @Override protected boolean shouldDropLoot(ServerLevel level) { return false; }
    @Override public boolean isAffectedByPotions() { return false; }
    @Override public boolean fireImmune() { return true; }

    /** Breaking it (health at zero) drops the plane as an item, its cargo and nothing of the fuel. */
    @Override
    public void die(DamageSource source) {
        if (level() instanceof ServerLevel sl && !isRemoved()) {
            ejectPassengers();
            spawnAtLocation(sl, new ItemStack(ModItems.CROP_DUSTER));
            for (int i = 0; i < cargo.getContainerSize(); i++) {
                ItemStack st = cargo.removeItemNoUpdate(i);
                if (!st.isEmpty()) spawnAtLocation(sl, st);
            }
            sl.sendParticles(ParticleTypes.POOF, getX(), getY() + 0.8, getZ(), 12, 1, 0.4, 1, 0.02);
            discard();
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putInt("Fuel", fuel());
        cargo.storeAsItemList(out.list("Cargo", ItemStack.CODEC));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        setFuel(in.getIntOr("Fuel", 0));
        cargo.fromItemList(in.listOrEmpty("Cargo", ItemStack.CODEC));
    }
}
