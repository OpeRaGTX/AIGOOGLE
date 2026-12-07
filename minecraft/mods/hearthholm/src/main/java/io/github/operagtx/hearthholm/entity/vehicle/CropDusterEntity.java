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
 * Flight (simulated by the pilot's client like any ridden mount): W - throttle up, S - throttle down / brake, A/D - turn,
 * the mouse tilts the nose. Below take-off speed the plane rolls on the ground or sinks; with an empty tank the engine
 * stops and it glides down. Fuel burns on the server while a pilot sits in it.
 */
public class CropDusterEntity extends Mob {
    public static final float MAX_SPEED = 1.0f, TAKEOFF_SPEED = 0.45f, MAX_PITCH = 32f;
    public static final int CARGO_SLOTS = 27;
    private static final EntityDataAccessor<Integer> FUEL = SynchedEntityData.defineId(CropDusterEntity.class, EntityDataSerializers.INT);

    private final SimpleContainer cargo = new SimpleContainer(CARGO_SLOTS);
    /** Client-side flight state (the pilot's client simulates the plane). */
    public float speed, roll, rollO, propeller, propellerO;
    private float deltaRotation;

    public CropDusterEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, Balance.PLANE_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0)
                .add(Attributes.ARMOR, 6);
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
        // pilot just behind the upper wing's trailing edge, passenger in the rear of the fuselage. A seated rider's hips
        // are 0.15 above this point (vehicle attachment 0.6, legs 0.75), so 0.05 puts the hips on the cockpit floor and
        // only shoulders and head show above the hull (hull 0.19-0.81, upper wing 1.25-1.38 ends in front of the pilot)
        // settlers have no vehicle attachment of their own: lower them by the player's 0.6 so both sit alike
        double back = index <= 0 ? -0.1 : -0.62;
        double y = 0.05 - 0.6 + passenger.getVehicleAttachmentPoint(this).y;
        return new Vec3(0, y, back).yRot(-getYRot() * Mth.DEG_TO_RAD);
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction moveFunction) {
        super.positionRider(passenger, moveFunction);
        if (passenger.isLocalInstanceAuthoritative() && deltaRotation != 0) {
            passenger.setYRot(passenger.getYRot() + deltaRotation);
            passenger.setYHeadRot(passenger.getYHeadRot() + deltaRotation);
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 side = new Vec3(1.8, 0, 0).yRot(-getYRot() * Mth.DEG_TO_RAD);
        return position().add(side).add(0, 0.2, 0);
    }

    // ---- flight ----

    @Override
    protected void tickRidden(Player pilot, Vec3 input) {
        super.tickRidden(pilot, input);
        float turn = (float) input.x * (flying() ? 3.2f : 2.2f);
        deltaRotation = -turn;
        setYRot(getYRot() - turn);
        float target = flying() || speed >= TAKEOFF_SPEED ? Mth.clamp(pilot.getXRot(), -MAX_PITCH, MAX_PITCH)
                : onGround() ? 0f : 12f;
        if (fuel() <= 0 && !onGround()) target = Math.max(target, 6f);
        setXRot(Mth.lerp(0.15f, getXRot(), target));
        yRotO = getYRot();
        yBodyRot = yHeadRot = getYRot();
        rollO = roll;
        roll = Mth.lerp(0.2f, roll, flying() ? (float) input.x * -25f : 0f);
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
        deltaRotation = 0;
        speed = Math.max(0, speed - 0.02f);
        Vec3 v = getDeltaMovement();
        double drag = onGround() ? 0.5 : 0.96;
        double vy = onGround() ? -0.04 : Math.max(-0.5, v.y - 0.04);
        setDeltaMovement(v.x * drag, vy, v.z * drag);
        move(MoverType.SELF, getDeltaMovement());
    }

    private void fly(Vec3 input) {
        boolean engine = fuel() > 0;
        float fwd = (float) input.z;
        if (engine && fwd > 0) speed = Math.min(MAX_SPEED, speed + (onGround() ? 0.012f : 0.02f));
        else if (fwd < 0) speed = Math.max(0, speed - (onGround() ? 0.04f : 0.015f));
        else speed *= engine ? 0.999f : 0.99f;
        if (!engine) speed = Math.max(0, speed - 0.002f);
        Vec3 motion;
        if (speed >= TAKEOFF_SPEED) {
            motion = Vec3.directionFromRotation(getXRot(), getYRot()).scale(speed);
            if (!engine) motion = motion.add(0, -0.08, 0);
        } else {
            Vec3 flat = Vec3.directionFromRotation(0, getYRot()).scale(speed);
            double vy = onGround() ? -0.04 : Math.max(-0.6, getDeltaMovement().y - 0.04);
            motion = new Vec3(flat.x, vy, flat.z);
        }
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
        if (piloted && fuel() > 0) propeller += 0.6f + speed * 1.4f;
        if (level() instanceof ServerLevel sl) {
            if (piloted && fuel() > 0) {
                setFuel(fuel() - 1);
                if (fuel() == 0 && getControllingPassenger() instanceof Player p)
                    p.sendOverlayMessage(Component.translatable("message.hearthholm.plane_out_of_fuel"));
                if (tickCount % 4 == 0) {
                    Vec3 ex = position().add(new Vec3(0.45, 0.9, 1.1).yRot(-getYRot() * Mth.DEG_TO_RAD));
                    sl.sendParticles(ParticleTypes.SMOKE, ex.x, ex.y, ex.z, 1, 0.02, 0.02, 0.02, 0.01);
                }
                if (tickCount % 10 == 0) level().playSound(null, getX(), getY(), getZ(), SoundEvents.MINECART_RIDING,
                        SoundSource.NEUTRAL, 0.35f, 0.5f + Math.min(1f, (float) getDeltaMovement().length()) * 0.6f);
            }
        } else if (!piloted) {
            speed = 0;
        }
        if (!piloted) { roll = rollO = 0; deltaRotation = 0; }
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
