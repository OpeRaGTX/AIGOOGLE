package io.github.operagtx.hearthholm.entity.golem;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.settlement.StoragePlanner;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

/**
 * R6: the miner's stone golem. Short and sturdy, it follows its miner, takes the dug-up load off him, carries it to the
 * warehouse on its own when full, and fights anything hostile near the miner. At zero health it does not die: it
 * crumbles into a dormant heap until iron and stone bring it back (the smith or the player).
 */
public class StoneGolemEntity extends PathfinderMob {
    private static final EntityDataAccessor<Boolean> DATA_DORMANT = SynchedEntityData.defineId(StoneGolemEntity.class, EntityDataSerializers.BOOLEAN);
    /** 0 empty .. 3 full: the basket on the back. */
    private static final EntityDataAccessor<Integer> DATA_LOAD = SynchedEntityData.defineId(StoneGolemEntity.class, EntityDataSerializers.INT);

    private final SimpleContainer cargo = new SimpleContainer(Balance.GOLEM_CARGO_SLOTS) {
        @Override
        public void setChanged() {
            super.setChanged();
            refreshLoad();
        }
    };
    private @Nullable UUID owner;
    private @Nullable UUID settlementId;
    private boolean hauling;
    private @Nullable BlockPos haulTarget;
    private long nextHaul, haulSince;
    /** Client and server: ticks left of the arm swing (entity event 4, like the iron golem). */
    private int attackAnim;

    public StoneGolemEntity(EntityType<? extends StoneGolemEntity> type, Level level) {
        super(type, level);
        getNavigation().setCanOpenDoors(true);
        setPersistenceRequired();
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, Balance.GOLEM_HEALTH)
                .add(Attributes.MOVEMENT_SPEED, 0.27)
                .add(Attributes.ATTACK_DAMAGE, Balance.GOLEM_DAMAGE)
                .add(Attributes.ATTACK_KNOCKBACK, 1.0)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.9)
                .add(Attributes.ARMOR, 6)
                .add(Attributes.FOLLOW_RANGE, 64)
                .add(Attributes.STEP_HEIGHT, 1.0);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_DORMANT, false);
        builder.define(DATA_LOAD, 0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal(this, true));
        goalSelector.addGoal(1, new MeleeAttackGoal(this, 1.2, true) {
            @Override public boolean canUse() { return !isDormant() && super.canUse(); }
            @Override public boolean canContinueToUse() { return !isDormant() && super.canContinueToUse(); }
        });
        goalSelector.addGoal(3, new WorkGoal());
        goalSelector.addGoal(8, new RandomLookAroundGoal(this) {
            @Override public boolean canUse() { return !isDormant() && super.canUse(); }
        });
        targetSelector.addGoal(1, new DefendGoal());
    }

    // ---- owner -------------------------------------------------------------------------------

    public void bind(SettlerEntity miner) {
        owner = miner.getUUID();
        settlementId = miner.settlementId();
    }

    public @Nullable UUID owner() { return owner; }
    /** The miner's town (sleeping towns). */
    public @Nullable UUID townId() { return settlementId; }

    public boolean isDormant() { return entityData.get(DATA_DORMANT); }

    public boolean isHauling() { return hauling; }

    public Container cargo() { return cargo; }

    /** The bound miner when loaded and still a miner. */
    public @Nullable SettlerEntity miner() {
        if (owner == null || !(level() instanceof ServerLevel sl)) return null;
        return sl.getEntity(owner) instanceof SettlerEntity s && s.isAlive() && s.professionId().equals(Professions.MINER.id()) ? s : null;
    }

    /** The miner's record while he is out of reach (deep in a far mine, unloaded) but still the town's miner. */
    private @Nullable io.github.operagtx.hearthholm.settlement.ResidentRecord minerRecord() {
        Settlement st = settlement();
        if (st == null || owner == null) return null;
        var r = st.resident(owner);
        return r != null && r.profession.equals(Professions.MINER.id()) ? r : null;
    }

    /** Its miner died, retired or took another craft: the nearest loaded miner of the town without a golem takes it. */
    private boolean rebind(ServerLevel level) {
        Settlement st = settlement();
        if (st == null) return false;
        SettlerEntity best = null;
        double bd = Double.MAX_VALUE;
        for (var r : st.residents) {
            if (!r.profession.equals(Professions.MINER.id()) || !(level.getEntity(r.uuid) instanceof SettlerEntity s) || !s.isAlive()
                    || !s.professionId().equals(Professions.MINER.id()) || StoneGolems.of(s) != null) continue;
            double d = distanceToSqr(s);
            if (d < bd) { bd = d; best = s; }
        }
        if (best == null) return false;
        bind(best);
        return true;
    }

    private @Nullable Settlement settlement() {
        if (!(level() instanceof ServerLevel sl)) return null;
        SettlerEntity m = miner();
        if (m != null && m.settlement() != null) return m.settlement();
        return settlementId == null ? null : SettlementService.manager(sl).byId(settlementId);
    }

    // ---- cargo -------------------------------------------------------------------------------

    public int freeSlots() {
        int n = 0;
        for (int i = 0; i < cargo.getContainerSize(); i++) if (cargo.getItem(i).isEmpty()) n++;
        return n;
    }

    /** Takes as much of {@code stack} as fits; returns what is left. */
    public ItemStack accept(ItemStack stack) {
        ItemStack left = Storage.insert(cargo, stack);
        refreshLoad();
        return left;
    }

    /** The golem takes loads now: awake, not on the way to the warehouse, with room. */
    public boolean canTakeLoad() {
        return !isDormant() && !hauling && freeSlots() > Balance.GOLEM_HAUL_FREE_SLOTS;
    }

    private void refreshLoad() {
        if (level().isClientSide()) return;
        int used = cargo.getContainerSize() - freeSlots();
        entityData.set(DATA_LOAD, used == 0 ? 0 : Math.min(3, 1 + used * 3 / cargo.getContainerSize()));
    }

    public int load() { return entityData.get(DATA_LOAD); }

    // ---- crumbling and repair ----------------------------------------------------------------

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurtServer(level, source, amount);
        if (isDormant()) return false;
        Entity by = source.getEntity();
        if (by instanceof SettlerEntity || by instanceof StoneGolemEntity) return false;   // no friendly blows
        if (amount >= getHealth() - 0.5f) {
            super.hurtServer(level, source, Math.max(0, getHealth() - 1f));
            setHealth(1f);
            crumble(level);
            return true;
        }
        return super.hurtServer(level, source, amount);
    }

    private void crumble(ServerLevel level) {
        entityData.set(DATA_DORMANT, true);
        setTarget(null);
        getNavigation().stop();
        hauling = false;
        haulTarget = null;
        level.playSound(null, blockPosition(), SoundEvents.DEEPSLATE_BREAK, SoundSource.NEUTRAL, 1.2f, 0.6f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.COBBLESTONE.defaultBlockState()), getX(), getY() + 0.6, getZ(), 40, 0.4, 0.4, 0.4, 0.1);
        Settlement st = settlement();
        if (st != null) SettlementService.notify(level, st, Component.translatable("message.hearthholm.golem_crumbled",
                minerName()).withStyle(ChatFormatting.GOLD));
    }

    private Component minerName() {
        SettlerEntity m = miner();
        if (m != null) return m.getName();
        var r = minerRecord();
        return r != null ? r.profile.name() : Component.translatable("entity.hearthholm.stone_golem");
    }

    /** Adds health; a dormant golem gets up again from half health. True when anything was mended. */
    public boolean repair(int hp) {
        if (getHealth() >= getMaxHealth() && !isDormant()) return false;
        setHealth(Math.min(getMaxHealth(), getHealth() + hp));
        if (level() instanceof ServerLevel sl) {
            sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.NEUTRAL, 1f, 0.8f);
            sl.sendParticles(ParticleTypes.CRIT, getX(), getY() + 0.8, getZ(), 6, 0.3, 0.3, 0.3, 0.05);
            if (isDormant() && getHealth() >= getMaxHealth() / 2) {
                entityData.set(DATA_DORMANT, false);
                sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_STEP, SoundSource.NEUTRAL, 1.2f, 0.7f);
            }
        }
        return true;
    }

    public boolean needsRepair() { return isDormant() || getHealth() < getMaxHealth() * 0.5f; }

    @Override
    public boolean isImmobile() {
        return isDormant() || super.isImmobile() || !level().isClientSide() && io.github.operagtx.hearthholm.settlement.Dormancy.asleep(settlementId);   // its town sleeps
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp) || !(level() instanceof ServerLevel sl)) return InteractionResult.SUCCESS;
        ItemStack held = player.getItemInHand(hand);
        int hp = held.is(Items.IRON_INGOT) ? Balance.GOLEM_REPAIR_HP_IRON : held.is(ItemTags.STONE_CRAFTING_MATERIALS) ? Balance.GOLEM_REPAIR_HP_STONE : 0;
        if (hp > 0) {
            if (repair(hp) && !player.getAbilities().instabuild) held.shrink(1);
            return InteractionResult.SUCCESS;
        }
        Settlement st = settlement();
        if (st != null && !SettlementService.canManage(sp, st)) return InteractionResult.SUCCESS;
        if (player.isShiftKeyDown()) {
            sp.openMenu(new SimpleMenuProvider((id, inv, p) -> new ChestMenu(MenuType.GENERIC_9x2, id, inv, cargo, 2), getName()));
            return InteractionResult.SUCCESS;
        }
        int used = cargo.getContainerSize() - freeSlots();
        sp.sendSystemMessage(Component.translatable(isDormant() ? "message.hearthholm.golem_info_dormant" : "message.hearthholm.golem_info",
                minerName(), used, cargo.getContainerSize(), (int) Math.ceil(getHealth()), (int) getMaxHealth()));
        return InteractionResult.SUCCESS;
    }

    // ---- fight -------------------------------------------------------------------------------

    /** Like settlers: a name-tagged mob that never hurt a settler is not a foe, nor the herder's dog. */
    @Override
    public boolean canAttack(LivingEntity target) {
        if (target instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity || io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(target)) return false;
        return super.canAttack(target);
    }

    @Override
    public void setTarget(@Nullable LivingEntity target) {
        super.setTarget(target != null && !canAttack(target) ? null : target);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        attackAnim = 10;
        level.broadcastEntityEvent(this, (byte) 4);
        boolean hit = super.doHurtTarget(level, target);
        if (hit) {
            target.setDeltaMovement(target.getDeltaMovement().add(0, 0.3, 0));
            playSound(SoundEvents.IRON_GOLEM_ATTACK, 1f, 0.8f);
        }
        return hit;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 4) {
            attackAnim = 10;
            playSound(SoundEvents.IRON_GOLEM_ATTACK, 1f, 0.8f);
        } else super.handleEntityEvent(id);
    }

    public int attackAnim() { return attackAnim; }

    @Override
    public void aiStep() {
        super.aiStep();
        if (attackAnim > 0) attackAnim--;
        if (isDormant() && getTarget() != null) setTarget(null);
    }

    /** Hostiles near the miner (or the golem) become the target; the golem never picks a fight far from its miner. */
    private final class DefendGoal extends TargetGoal {
        private int cooldown;

        DefendGoal() {
            super(StoneGolemEntity.this, false);
        }

        @Override
        public boolean canUse() {
            if (isDormant() || --cooldown > 0) return false;
            cooldown = 10;
            LivingEntity t = pick();
            if (t == null) return false;
            targetMob = t;
            return true;
        }

        @Override
        public void start() {
            setTarget(targetMob);
            super.start();
        }

        private @Nullable LivingEntity pick() {
            SettlerEntity m = miner();
            Entity anchor = m != null ? m : StoneGolemEntity.this;
            if (anchor.distanceToSqr(StoneGolemEntity.this) > 24 * 24) anchor = StoneGolemEntity.this;
            int r = Balance.GOLEM_DEFEND_RADIUS;
            List<Mob> foes = level().getEntitiesOfClass(Mob.class, new AABB(anchor.blockPosition()).inflate(r, 4, r),
                    e -> e instanceof Enemy && e.isAlive() && !(e instanceof StoneGolemEntity)
                            && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(e));   // name-tagged pets stay safe
            LivingEntity best = null;
            double bd = Double.MAX_VALUE;
            for (Mob e : foes) {
                double d = e.distanceToSqr(StoneGolemEntity.this);
                if (e.getTarget() == m && m != null) d -= 1000;   // whoever goes for the miner comes first
                if (d < bd) { bd = d; best = e; }
            }
            return best;
        }
    }

    // ---- work: follow the miner, haul the load ------------------------------------------------

    private final class WorkGoal extends Goal {
        private int think;

        WorkGoal() {
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }

        @Override public boolean canUse() { return !isDormant() && getTarget() == null; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override
        public void stop() {
            getNavigation().stop();
        }

        @Override
        public void tick() {
            if (!(level() instanceof ServerLevel level)) return;
            if (--think > 0) return;
            think = 10;
            SettlerEntity m = miner();
            boolean working = m != null && m.isWorkTime() && !m.isSleeping();
            int used = cargo.getContainerSize() - freeSlots();
            if (!hauling && used > 0 && level.getGameTime() >= nextHaul
                    && (freeSlots() <= Balance.GOLEM_HAUL_FREE_SLOTS || m == null || !working)) {
                hauling = true;
                haulSince = level.getGameTime();
            }
            if (hauling) { haul(level); return; }
            if (m == null) { seekMiner(level); return; }
            double d = distanceToSqr(m);
            double keep = working ? 3 : 6;
            if (d > Balance.GOLEM_TELEPORT * Balance.GOLEM_TELEPORT) {
                hopNear(level, m.blockPosition());
            } else if (d > keep * keep) {
                getNavigation().moveTo(m, 1.0);
            } else {
                getNavigation().stop();
                getLookControl().setLookAt(m);
            }
        }

        /**
         * The miner is not loaded (gone deep into a far mine) or the bond went stale: a stale bond passes to a free miner
         * of the town; otherwise the golem goes after the miner's last known spot (a hop only into loaded land).
         */
        private void seekMiner(ServerLevel level) {
            var r = minerRecord();
            if (r == null) {
                if (!rebind(level)) getNavigation().stop();
                return;
            }
            BlockPos at = r.lastPos;
            if (at.equals(BlockPos.ZERO)) { getNavigation().stop(); return; }
            double d = distanceToSqr(Vec3.atBottomCenterOf(at));
            if (d <= 4 * 4) { getNavigation().stop(); return; }
            if (d > Balance.GOLEM_TELEPORT * Balance.GOLEM_TELEPORT && level.isLoaded(at)) hopNear(level, at);
            else getNavigation().moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 1.0);
        }

        private void haul(ServerLevel level) {
            Settlement st = settlement();
            ItemStack sample = ItemStack.EMPTY;
            for (int i = 0; i < cargo.getContainerSize() && sample.isEmpty(); i++) sample = cargo.getItem(i);
            if (sample.isEmpty() || st == null) { hauling = false; haulTarget = null; return; }
            if (haulTarget == null || !(level.getBlockEntity(haulTarget) instanceof Container)) {
                haulTarget = StoragePlanner.findBestDepositTarget(level, st, sample);
                if (haulTarget == null) {
                    for (BlockPos p : st.storagePositions()) {
                        if (level.getBlockEntity(p) instanceof Container c && Storage.hasSpaceFor(c, sample)) { haulTarget = p; break; }
                    }
                }
                if (haulTarget == null) {   // the warehouse is full: try again later, keep following meanwhile
                    hauling = false;
                    nextHaul = level.getGameTime() + 600;
                    return;
                }
            }
            Vec3 at = Vec3.atCenterOf(haulTarget);
            if (position().distanceToSqr(at) <= 2.6 * 2.6) {
                getNavigation().stop();
                getLookControl().setLookAt(at);
                if (level.getBlockEntity(haulTarget) instanceof Container c) {
                    boolean moved = false;
                    for (int i = 0; i < cargo.getContainerSize(); i++) {
                        ItemStack it = cargo.getItem(i);
                        if (it.isEmpty()) continue;
                        ItemStack left = Storage.insert(c, it);
                        if (left.getCount() != it.getCount()) moved = true;
                        cargo.setItem(i, left);
                    }
                    if (moved) {
                        swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT);
                        level.playSound(null, haulTarget, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.6f, 0.8f);
                        Settlement s2 = settlement();
                        if (s2 != null) s2.count("golem_hauls", 1);
                    }
                }
                refreshLoad();
                haulTarget = null;
                if (freeSlots() == cargo.getContainerSize()) hauling = false;
                return;
            }
            getNavigation().moveTo(at.x, at.y, at.z, 1.0);
            if (level.getGameTime() - haulSince > 1200) {   // stuck on the way for a minute: step through
                hopNear(level, haulTarget);
                haulSince = level.getGameTime();
            }
        }
    }

    /** Teleports next to {@code target} onto a free spot with a floor (like a tamed wolf catching up). */
    private void hopNear(ServerLevel level, BlockPos target) {
        for (int i = 0; i < 16; i++) {
            BlockPos p = target.offset(random.nextInt(5) - 2, random.nextInt(3) - 1, random.nextInt(5) - 2);
            BlockState floor = level.getBlockState(p.below());
            if (!floor.isFaceSturdy(level, p.below(), net.minecraft.core.Direction.UP)) continue;
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty() || !level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) continue;
            if (!level.getFluidState(p).isEmpty()) continue;
            getNavigation().stop();
            teleportTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            return;
        }
    }

    // ---- body --------------------------------------------------------------------------------

    @Override public boolean isPushable() { return false; }
    @Override protected void doPush(Entity entity) {}
    @Override public boolean canBreatheUnderwater() { return true; }
    @Override public boolean causeFallDamage(double fallDistance, float damageModifier, DamageSource damageSource) { return false; }
    @Override public boolean removeWhenFarAway(double distSqr) { return false; }
    @Override public boolean requiresCustomPersistence() { return true; }
    @Override protected @Nullable SoundEvent getAmbientSound() { return null; }
    @Override protected SoundEvent getHurtSound(DamageSource source) { return SoundEvents.IRON_GOLEM_HURT; }
    @Override protected SoundEvent getDeathSound() { return SoundEvents.IRON_GOLEM_DEATH; }
    @Override public float getVoicePitch() { return 0.7f; }

    @Override
    protected void playStepSound(BlockPos pos, BlockState state) {
        playSound(SoundEvents.IRON_GOLEM_STEP, 0.6f, 1.3f);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
        super.dropCustomDeathLoot(level, source, killedByPlayer);
        for (int i = 0; i < cargo.getContainerSize(); i++) {
            ItemStack it = cargo.removeItemNoUpdate(i);
            if (!it.isEmpty()) spawnAtLocation(level, it);
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.storeNullable("Owner", UUIDUtil.CODEC, owner);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
        out.putBoolean("Dormant", isDormant());
        cargo.storeAsItemList(out.list("Cargo", ItemStack.CODEC));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        owner = in.read("Owner", UUIDUtil.CODEC).orElse(null);
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
        entityData.set(DATA_DORMANT, in.getBooleanOr("Dormant", false));
        cargo.fromItemList(in.listOrEmpty("Cargo", ItemStack.CODEC));
        refreshLoad();
    }
}
