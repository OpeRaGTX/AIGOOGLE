package io.github.operagtx.hearthholm.entity.master;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.town.TavernMasters;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Rare Traveling Master guest who arrives at the settlement edge, walks through palisade gates
 * and tavern doors into the tavern, sits down to enjoy good food &amp; offer mentorship/gifts,
 * and gracefully walks back out of the village when his visit ends.
 *
 * <p>Strictly obeys Hearthholm barrier rules: opens Hearthholm {@link PalisadeGateBlock} and
 * wooden {@link DoorBlock}s (including double doors/gates), NEVER vanilla {@code FenceGateBlock}s.
 */
public class TavernMasterEntity extends PathfinderMob {
    public static final int PHASE_ARRIVING = 0;
    public static final int PHASE_IN_TAVERN = 1;
    public static final int PHASE_DEPARTING = 2;

    private static final EntityDataAccessor<String> DATA_ARCHETYPE = SynchedEntityData.defineId(TavernMasterEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_LOOK = SynchedEntityData.defineId(TavernMasterEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Component> DATA_BUBBLE = SynchedEntityData.defineId(TavernMasterEntity.class, EntityDataSerializers.COMPONENT);

    private @Nullable UUID settlementId;
    private @Nullable BlockPos tavernKeg;
    private @Nullable BlockPos exitPos;
    private int phase = PHASE_ARRIVING;
    private int bubbleTicks;
    private int ambientCooldown = 140;
    private int phaseTicks;
    private long departAfterTick = -1;

    public TavernMasterEntity(EntityType<? extends TavernMasterEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        if (getNavigation() instanceof GroundPathNavigation nav) {
            nav.setCanOpenDoors(true);
        }
        setPathfindingMalus(PathType.DOOR_WOOD_CLOSED, 0.0f);
        setPathfindingMalus(PathType.WALKABLE_DOOR, 0.0f);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40)
                .add(Attributes.MOVEMENT_SPEED, 0.34)
                .add(Attributes.STEP_HEIGHT, 1.0)
                .add(Attributes.FOLLOW_RANGE, 64);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ARCHETYPE, "weaponsmith");
        builder.define(DATA_LOOK, 0);
        builder.define(DATA_BUBBLE, Component.empty());
    }

    public void configureVisit(UUID settlementId, TavernMasters.Archetype arch, BlockPos tavernKeg, BlockPos exitPos) {
        this.settlementId = settlementId;
        this.tavernKeg = tavernKeg.immutable();
        this.exitPos = exitPos.immutable();
        this.phase = PHASE_ARRIVING;
        this.phaseTicks = 0;
        this.departAfterTick = -1;
        entityData.set(DATA_ARCHETYPE, arch.id());
        entityData.set(DATA_LOOK, arch.lookBits());
        setItemSlot(EquipmentSlot.MAINHAND, arch.heldProp().copy());
        setCustomName(Component.literal("★ ").append(arch.displayName()).withStyle(ChatFormatting.GOLD));
        setCustomNameVisible(false);
        showBubble(Component.translatable("master.hearthholm.bubble.arrive"), 140);
    }

    public String archetypeId() { return entityData.get(DATA_ARCHETYPE); }
    public int lookBits() { return entityData.get(DATA_LOOK); }
    public Component bubble() { return entityData.get(DATA_BUBBLE); }
    public boolean hasBubble() { return !bubble().getString().isEmpty(); }
    public int phase() { return phase; }
    public @Nullable UUID settlementId() { return settlementId; }
    public @Nullable BlockPos tavernKeg() { return tavernKeg; }
    public @Nullable BlockPos exitPos() { return exitPos; }

    public void showBubble(Component line, int ticks) {
        entityData.set(DATA_BUBBLE, line);
        bubbleTicks = ticks;
    }

    /** Schedules graceful departure after {@code delayTicks} so the player sees the master stand up and walk out. */
    public void scheduleDeparture(long gameTime, int delayTicks) {
        this.departAfterTick = gameTime + delayTicks;
    }

    /** Immediately begins walking out of the village to {@link #exitPos}. */
    public void beginDeparture() {
        if (phase == PHASE_DEPARTING) return;
        phase = PHASE_DEPARTING;
        phaseTicks = 0;
        departAfterTick = -1;
        if (isPassenger()) stopRiding();
        showBubble(Component.translatable("master.hearthholm.bubble.depart"), 160);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(1, new OpenTavernBarrierGoal());
        goalSelector.addGoal(2, new MasterVisitGoal());
        goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 8f));
        goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    @Override
    public boolean removeWhenFarAway(double distance) { return false; }

    @Override
    public boolean requiresCustomPersistence() { return true; }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (player instanceof ServerPlayer sp && hand == InteractionHand.MAIN_HAND) {
            TavernMasters.interact(sp, this);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void aiStep() {
        super.aiStep();
        if (level().isClientSide()) return;
        ServerLevel sl = (ServerLevel) level();

        if (bubbleTicks > 0 && --bubbleTicks == 0) {
            entityData.set(DATA_BUBBLE, Component.empty());
        }

        if (departAfterTick > 0 && sl.getGameTime() >= departAfterTick) {
            beginDeparture();
        }

        // Subtle golden VIP aura in the tavern so players immediately spot the rare guest
        if (phase == PHASE_IN_TAVERN && tickCount % 45 == 0) {
            sl.sendParticles(ParticleTypes.ENCHANT, getX(), getY() + 1.4, getZ(), 2, 0.35, 0.4, 0.35, 0.05);
        }

        // Periodic atmospheric tavern lines while seated/waiting
        if (phase == PHASE_IN_TAVERN && !hasBubble() && --ambientCooldown <= 0) {
            ambientCooldown = 260 + getRandom().nextInt(240);
            int idx = getRandom().nextInt(3);
            showBubble(Component.translatable("master.hearthholm.bubble." + archetypeId() + "." + idx), 110);
        }

        // Orphan check: if settlement vanished or entity no longer matches active visit, depart/clean up
        if (tickCount % 100 == 40) {
            Settlement st = settlementId == null ? null : SettlementService.manager(sl).byId(settlementId);
            if (st == null || !getUUID().equals(st.masterVisit.entityId)) {
                if (isPassenger()) stopRiding();
                discard();
            }
        }
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.storeNullable("Settlement", UUIDUtil.CODEC, settlementId);
        out.storeNullable("TavernKeg", BlockPos.CODEC, tavernKeg);
        out.storeNullable("ExitPos", BlockPos.CODEC, exitPos);
        out.putString("Archetype", archetypeId());
        out.putInt("Look", lookBits());
        out.putInt("Phase", phase);
        out.putLong("DepartAfter", departAfterTick);
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        settlementId = in.read("Settlement", UUIDUtil.CODEC).orElse(null);
        tavernKeg = in.read("TavernKeg", BlockPos.CODEC).orElse(null);
        exitPos = in.read("ExitPos", BlockPos.CODEC).orElse(null);
        String archId = in.getStringOr("Archetype", "weaponsmith");
        entityData.set(DATA_ARCHETYPE, archId);
        entityData.set(DATA_LOOK, in.getIntOr("Look", 0));
        phase = in.getIntOr("Phase", PHASE_IN_TAVERN);
        departAfterTick = in.getLongOr("DepartAfter", -1L);
        TavernMasters.Archetype arch = TavernMasters.byId(archId);
        setCustomName(Component.literal("★ ").append(arch.displayName()).withStyle(ChatFormatting.GOLD));
    }

    // ---- Movement & Tavern Stay Goal ------------------------------------------------------------

    private final class MasterVisitGoal extends Goal {
        private @Nullable BlockPos targetSeat;
        private int repath;
        private int seatAttempts;

        MasterVisitGoal() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override public boolean canUse() { return isAlive() && tavernKeg != null; }
        @Override public boolean canContinueToUse() { return canUse(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override
        public void tick() {
            if (!(level() instanceof ServerLevel sl) || tavernKeg == null) return;
            phaseTicks++;

            if (phase == PHASE_ARRIVING) {
                tickArriving(sl);
            } else if (phase == PHASE_IN_TAVERN) {
                tickInTavern(sl);
            } else if (phase == PHASE_DEPARTING) {
                tickDeparting(sl);
            }
        }

        private void tickArriving(ServerLevel sl) {
            double distSqr = position().distanceToSqr(Vec3.atCenterOf(tavernKeg));
            if (distSqr <= 4.5 * 4.5) {
                getNavigation().stop();
                phase = PHASE_IN_TAVERN;
                phaseTicks = 0;
                seatAttempts = 0;
                showBubble(Component.translatable("master.hearthholm.bubble.seated"), 120);
                return;
            }
            if (--repath <= 0 || getNavigation().isDone()) {
                repath = 18;
                getNavigation().moveTo(tavernKeg.getX() + 0.5, tavernKeg.getY(), tavernKeg.getZ() + 0.5, 0.82);
            }
            // Gentle fallback if rugged terrain slows entry down past 14 seconds
            if (phaseTicks > 280) {
                BlockPos spot = SmartRouting.snapToSafeGround(sl, tavernKeg.offset(1, 0, 1), false);
                if (spot != null) {
                    teleportTo(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
                }
                getNavigation().stop();
                phase = PHASE_IN_TAVERN;
                phaseTicks = 0;
            }
        }

        private void tickInTavern(ServerLevel sl) {
            if (getVehicle() instanceof SeatEntity) {
                return; // Relaxing comfortably in a tavern chair!
            }
            if (targetSeat == null && seatAttempts < 4 && phaseTicks % 20 == 1) {
                seatAttempts++;
                targetSeat = Tavern.findAvailableSeat(sl, tavernKeg, blockPosition(), Set.of());
            }
            if (targetSeat != null) {
                if (!Tavern.isSeat(sl, targetSeat) || SeatEntity.isOccupied(sl, targetSeat)) {
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                    return;
                }
                double dSqr = position().distanceToSqr(Vec3.atBottomCenterOf(targetSeat));
                if (dSqr <= 2.2 * 2.2) {
                    getNavigation().stop();
                    double surf = Tavern.seatSurface(sl.getBlockState(targetSeat));
                    SeatEntity.sit(sl, targetSeat, TavernMasterEntity.this, surf);
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                    return;
                }
                if (--repath <= 0 || getNavigation().isDone()) {
                    repath = 16;
                    getNavigation().moveTo(targetSeat.getX() + 0.5, targetSeat.getY(), targetSeat.getZ() + 0.5, 0.72);
                }
                if (phaseTicks > 180) {
                    // Seat was blocked — simply stand warmly beside the keg instead
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                }
            } else if (position().distanceToSqr(Vec3.atCenterOf(tavernKeg)) > 6.0 * 6.0 && --repath <= 0) {
                repath = 30;
                getNavigation().moveTo(tavernKeg.getX() + 0.5, tavernKeg.getY(), tavernKeg.getZ() + 0.5, 0.7);
            }
        }

        private void tickDeparting(ServerLevel sl) {
            if (isPassenger()) stopRiding();
            BlockPos dest = exitPos != null ? exitPos : tavernKeg.offset(24, 0, 0);
            double distSqr = position().distanceToSqr(Vec3.atBottomCenterOf(dest));
            if (distSqr <= 3.5 * 3.5 || phaseTicks >= 420) {
                TavernMasters.finishDeparture(sl, TavernMasterEntity.this);
                return;
            }
            if (--repath <= 0 || getNavigation().isDone()) {
                repath = 16;
                getNavigation().moveTo(dest.getX() + 0.5, dest.getY(), dest.getZ() + 0.5, 0.85);
            }
        }
    }

    // ---- Palisade Gate & Wooden Door Opener (NEVER opens vanilla FenceGateBlock!) ---------------

    private final class OpenTavernBarrierGoal extends Goal {
        private final java.util.Map<BlockPos, @Nullable BlockPos> trackedPairs = new java.util.LinkedHashMap<>();
        private final java.util.Map<BlockPos, Integer> trackedTicks = new java.util.HashMap<>();
        private final java.util.Set<BlockPos> passedSet = new java.util.HashSet<>();

        OpenTavernBarrierGoal() {
            setFlags(EnumSet.noneOf(Flag.class));
        }

        @Override
        public boolean canUse() {
            if (!isAlive() || isPassenger()) return false;
            return !trackedPairs.isEmpty() || findBarrier(false) != null || findPassingOpen() != null;
        }

        private @Nullable BlockPos findPassingOpen() {
            Path path = getNavigation().getPath();
            if ((path == null || path.isDone()) && getDeltaMovement().horizontalDistanceSqr() <= 0.0015) return null;
            Level level = level();
            BlockPos here = blockPosition();
            for (BlockPos p : new BlockPos[]{here, here.above(), here.relative(getDirection())}) {
                BlockState st = level.getBlockState(p);
                if (!(st.getBlock() instanceof PalisadeGateBlock || DoorBlock.isWoodenDoor(st))) continue;
                if (!st.hasProperty(DoorBlock.OPEN) || !st.getValue(DoorBlock.OPEN)) continue;
                BlockPos lower = (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                        && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) ? p.below().immutable() : p.immutable();
                if (!isTracked(lower) && position().distanceToSqr(Vec3.atBottomCenterOf(lower)) <= 2.25) return lower;
            }
            return null;
        }

        private @Nullable BlockPos findBarrier(boolean wantOpen) {
            Path path = getNavigation().getPath();
            if (path == null || path.isDone()) return null;
            Level level = level();
            int next = path.getNextNodeIndex();
            int end = Math.min(path.getNodeCount(), next + 3);
            for (int i = Math.max(0, next - 1); i < end; i++) {
                BlockPos np = path.getNode(i).asBlockPos();
                BlockPos found = checkBarrier(level, np, wantOpen);
                if (found != null) return found;
                found = checkBarrier(level, np.above(), wantOpen);
                if (found != null) return found;
            }
            return null;
        }

        private @Nullable BlockPos checkBarrier(Level level, BlockPos pos, boolean wantOpen) {
            BlockState st = level.getBlockState(pos);
            if (!(st.getBlock() instanceof PalisadeGateBlock || DoorBlock.isWoodenDoor(st))) return null;
            if (!st.hasProperty(DoorBlock.OPEN) || st.getValue(DoorBlock.OPEN) != wantOpen) return null;
            BlockPos lower = (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                    && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) ? pos.below().immutable() : pos.immutable();
            if (isTracked(lower)) return null;
            return position().distanceToSqr(Vec3.atBottomCenterOf(lower)) <= 6.25 ? lower : null;
        }

        private boolean isTracked(BlockPos lower) {
            return trackedPairs.containsKey(lower) || trackedPairs.containsValue(lower);
        }

        @Override
        public boolean canContinueToUse() {
            return isAlive() && !trackedPairs.isEmpty();
        }

        @Override
        public void start() {
            probe();
        }

        private void probe() {
            Level level = level();
            BlockPos closed = findBarrier(false);
            if (closed != null) {
                BlockPos pair = findPair(level, closed, level.getBlockState(closed));
                setOpen(closed, true);
                if (pair != null) setOpen(pair, true);
                trackedPairs.put(closed, pair);
                trackedTicks.put(closed, 0);
            }
            BlockPos pass = findPassingOpen();
            if (pass != null) {
                BlockPos pair = findPair(level, pass, level.getBlockState(pass));
                trackedPairs.put(pass, pair);
                trackedTicks.put(pass, 0);
                passedSet.add(pass);
            }
        }

        private @Nullable BlockPos findPair(Level level, BlockPos lower, BlockState st) {
            if (st.getBlock() instanceof DoorBlock && st.hasProperty(DoorBlock.FACING) && st.hasProperty(DoorBlock.HINGE)) {
                Direction f = st.getValue(DoorBlock.FACING);
                DoorHingeSide h = st.getValue(DoorBlock.HINGE);
                for (Direction side : new Direction[]{f.getClockWise(), f.getCounterClockWise()}) {
                    BlockPos n = lower.relative(side);
                    BlockState ns = level.getBlockState(n);
                    if (ns.getBlock() == st.getBlock() && ns.hasProperty(DoorBlock.FACING) && ns.getValue(DoorBlock.FACING) == f
                            && ns.hasProperty(DoorBlock.HINGE) && ns.getValue(DoorBlock.HINGE) != h
                            && (!ns.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) || ns.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER)) {
                        return n.immutable();
                    }
                }
            }
            return null;
        }

        @Override
        public void tick() {
            probe();
            var it = trackedPairs.entrySet().iterator();
            while (it.hasNext()) {
                var e = it.next();
                BlockPos lower = e.getKey();
                BlockPos pair = e.getValue();
                int t = trackedTicks.getOrDefault(lower, 0) + 1;
                trackedTicks.put(lower, t);
                double dSq = position().distanceToSqr(Vec3.atBottomCenterOf(lower));
                if (pair != null) {
                    dSq = Math.min(dSq, position().distanceToSqr(Vec3.atBottomCenterOf(pair)));
                }
                if (dSq <= 2.25) passedSet.add(lower);
                boolean ready = (passedSet.contains(lower) && dSq > 2.56) || (t >= 45 && dSq > 1.96) || t >= 80;
                if (!ready) continue;
                if (!thresholdOccupied(lower) && (pair == null || !thresholdOccupied(pair))) {
                    setOpen(lower, false);
                    if (pair != null) setOpen(pair, false);
                }
                it.remove();
                trackedTicks.remove(lower);
                passedSet.remove(lower);
            }
        }

        @Override
        public void stop() {
            for (var e : trackedPairs.entrySet()) {
                BlockPos lower = e.getKey(), pair = e.getValue();
                if (!thresholdOccupied(lower) && (pair == null || !thresholdOccupied(pair))) {
                    setOpen(lower, false);
                    if (pair != null) setOpen(pair, false);
                }
            }
            trackedPairs.clear();
            trackedTicks.clear();
            passedSet.clear();
        }

        private boolean thresholdOccupied(BlockPos pos) {
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(pos).inflate(0.55, 0.2, 0.55);
            return !level().getEntitiesOfClass(net.minecraft.world.entity.Entity.class, box,
                    e -> e != TavernMasterEntity.this && e.isAlive()
                            && ((e instanceof io.github.operagtx.hearthholm.entity.SettlerEntity se && !se.isSleeping())
                                || e instanceof TavernMasterEntity
                                || e instanceof Player)).isEmpty();
        }

        private boolean setOpen(BlockPos pos, boolean open) {
            BlockState st = level().getBlockState(pos);
            if (!(st.getBlock() instanceof PalisadeGateBlock || DoorBlock.isWoodenDoor(st))) return false;
            if (st.getBlock() instanceof DoorBlock door && st.getValue(DoorBlock.OPEN) != open) {
                door.setOpen(TavernMasterEntity.this, level(), st, pos, open);
                return true;
            }
            return false;
        }
    }
}
