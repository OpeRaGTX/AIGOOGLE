package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

/**
 * G1: the player's own stone golem. Made from a golem heart set on the ground (not on a miner). It runs with its master,
 * fights hostiles around him and whatever he strikes, levels up, and carries what the master puts into its bag
 * (27 slots, Shift+click). It never takes anything to the warehouse.
 */
public class PetGolemEntity extends TownGolemEntity {
    public static final int BAG_SLOTS = 27;
    private static final EntityDataAccessor<Integer> DATA_LOAD = SynchedEntityData.defineId(PetGolemEntity.class, EntityDataSerializers.INT);

    private final SimpleContainer bag = new SimpleContainer(BAG_SLOTS) {
        @Override
        public void setChanged() {
            super.setChanged();
            refreshLoad();
        }
    };

    public PetGolemEntity(EntityType<? extends PetGolemEntity> type, Level level) {
        super(type, level);
    }

    @Override public GolemKind kind() { return GolemKind.PET; }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(DATA_LOAD, 0);
    }

    @Override
    protected void registerKindGoals() {
        goalSelector.addGoal(3, new MeleeAttackGoal(this, 1.25, true) {
            @Override public boolean canUse() { return !isDormant() && super.canUse(); }
            @Override public boolean canContinueToUse() { return !isDormant() && super.canContinueToUse(); }
        });
    }

    public Container bag() { return bag; }

    public void openBag(ServerPlayer p) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new ChestMenu(MenuType.GENERIC_9x3, id, inv, bag, 3), getName()));
        say("kind.carry", false);
    }

    /** Puts as much of {@code stack} into the bag as fits; returns the rest. */
    public ItemStack accept(ItemStack stack) {
        ItemStack left = Storage.insert(bag, stack);
        refreshLoad();
        return left;
    }

    public int usedSlots() {
        int n = 0;
        for (int i = 0; i < bag.getContainerSize(); i++) if (!bag.getItem(i).isEmpty()) n++;
        return n;
    }

    private void refreshLoad() {
        if (level().isClientSide()) return;
        int used = usedSlots();
        entityData.set(DATA_LOAD, used == 0 ? 0 : Math.min(3, 1 + used * 3 / BAG_SLOTS));
    }

    /** 0 empty .. 3 full: the basket on its back. */
    public int load() { return entityData.get(DATA_LOAD); }

    @Override
    protected @Nullable InteractionResult interactSpecial(ServerPlayer player, InteractionHand hand, ItemStack held) {
        if (!player.isShiftKeyDown()) return null;
        if (!mayCommand(player)) return InteractionResult.SUCCESS;
        openBag(player);
        return InteractionResult.SUCCESS;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide() || isDormant() || tickCount % 10 != 0 || getTarget() != null) return;
        ServerPlayer owner = mode() == FOLLOW ? leaderPlayer() : null;
        if (owner == null || owner.distanceToSqr(this) > 20 * 20) return;
        // like a loyal dog: whoever hurts the master, and whatever the master strikes (but never friends)
        LivingEntity by = owner.getLastHurtByMob();
        if (by instanceof Mob && by.isAlive() && canAttack(by) && owner.tickCount - owner.getLastHurtByMobTimestamp() < 100) {
            setTarget(by);
            return;
        }
        LivingEntity hit = owner.getLastHurtMob();
        if (hit instanceof Mob m && m.isAlive() && canAttack(m) && owner.tickCount - owner.getLastHurtMobTimestamp() < 100
                && !(m instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame()) && !(m instanceof net.minecraft.world.entity.npc.villager.AbstractVillager)) {
            setTarget(m);
        }
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, net.minecraft.world.entity.Entity target) {
        boolean hit = super.doHurtTarget(level, target);
        if (hit) {
            target.setDeltaMovement(target.getDeltaMovement().add(0, 0.3, 0));
            playSound(SoundEvents.IRON_GOLEM_ATTACK, 1f, 0.9f);
        }
        return hit;
    }

    @Override protected @Nullable SoundEvent getAmbientSound() { return null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.IRON_GOLEM_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.IRON_GOLEM_DEATH; }
    @Override public float getVoicePitch() { return 0.8f; }
    @Override protected void playStepSound(net.minecraft.core.BlockPos pos, BlockState state) { playSound(SoundEvents.IRON_GOLEM_STEP, 0.5f, 1.4f); }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack it = bag.removeItemNoUpdate(i);
            if (!it.isEmpty()) spawnAtLocation(level, it);
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        bag.storeAsItemList(out.list("Bag", ItemStack.CODEC));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        bag.fromItemList(in.listOrEmpty("Bag", ItemStack.CODEC));
        refreshLoad();
    }
}
