package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.master.TavernMasterEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Unified proactive door &amp; palisade-gate opener/closer for settlers.
 *
 * <p>Handles Hearthholm {@link PalisadeGateBlock} and all hand-openable wooden {@link DoorBlock}s
 * — including paired double doors and double palisade gates — and reliably closes every leaf
 * behind settlers (including adopting already-open barriers when walking in groups).
 *
 * <p><strong>Vanilla {@code FenceGateBlock} is intentionally NOT supported:</strong> settlers must
 * never open classic Minecraft fence gates so livestock pens remain 100% sealed (herders and
 * beekeepers instead work over fences up to 6 blocks away).
 */
public class OpenFenceGateGoal extends Goal {
    private static final class TrackedDoor {
        final BlockPos lower;
        @Nullable BlockPos pair;
        int ticks;
        boolean passed;
        int closeWait;

        TrackedDoor(BlockPos lower, @Nullable BlockPos pair, boolean passed) {
            this.lower = lower;
            this.pair = pair;
            this.passed = passed;
        }
    }

    private final net.minecraft.world.entity.PathfinderMob mob;   // R6: settlers and the stone golem
    private final boolean shouldClose;
    private final Map<BlockPos, TrackedDoor> tracked = new LinkedHashMap<>();

    private boolean mounted() { return mob instanceof SettlerEntity se && se.isCavalryMounted(); }

    public OpenFenceGateGoal(net.minecraft.world.entity.PathfinderMob mob, boolean shouldClose) {
        this.mob = mob;
        this.shouldClose = shouldClose;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean canUse() {
        if (!mob.isAlive()) return false;
        if (mob instanceof SettlerEntity se && io.github.operagtx.hearthholm.world.fort.FortPrisoners.isPrisoner(se)) return false;
        if (mob instanceof SettlerEntity se && io.github.operagtx.hearthholm.town.war.Assault.storming(se)) return false;   // WAR3: raiders break doors, never open them
        if (!tracked.isEmpty()) return true;
        if (mob.isSleeping()) return false;
        return findClosedBarrier() != null || findPassingOpenBarrier() != null;
    }

    @Override
    public boolean canContinueToUse() {
        return mob.isAlive() && !tracked.isEmpty();
    }

    private Entity mover() {
        return mounted() && mob.getVehicle() != null ? mob.getVehicle() : mob;
    }

    private boolean isActivelyMoving() {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) return true;
        var m = mover();
        return m.getDeltaMovement().horizontalDistanceSqr() > 0.0015 || m.horizontalCollision;
    }

    /** Finds a closed wooden door or palisade gate immediately along the settler's path or ahead. */
    private @Nullable BlockPos findClosedBarrier() {
        return findBarrierMatching(false);
    }

    /** Adopts an already-open wooden door / palisade gate currently being walked through so the tail settler closes it. */
    private @Nullable BlockPos findPassingOpenBarrier() {
        if (!shouldClose || !isActivelyMoving()) return null;
        Level level = mob.level();
        var m = mover();
        BlockPos mobPos = m.blockPosition();
        Direction facing = m.getDirection();
        double reach = mounted() ? 3.24 : 1.82;
        BlockPos[] checks = {mobPos, mobPos.above(), mobPos.relative(facing), mobPos.relative(facing).above()};
        for (BlockPos p : checks) {
            BlockState st = level.getBlockState(p);
            if (!isSupportedBarrier(st) || !isBarrierOpen(st)) continue;
            BlockPos norm = normalizeBarrierPos(p, st);
            if (isTracked(level, norm, st)) continue;
            if (m.position().distanceToSqr(Vec3.atBottomCenterOf(norm)) <= reach) {
                return norm;
            }
        }
        return null;
    }

    private @Nullable BlockPos findBarrierMatching(boolean wantOpen) {
        Level level = mob.level();
        Path path = mob.getNavigation().getPath();
        double pathReach = mounted() ? 9.0 : 6.25;
        if (path != null && !path.isDone()) {
            int nextIdx = path.getNextNodeIndex();
            int end = Math.min(path.getNodeCount(), nextIdx + 3);
            for (int i = Math.max(0, nextIdx - 1); i < end; i++) {
                BlockPos nodePos = path.getNode(i).asBlockPos();
                BlockPos found = checkBarrierAt(level, nodePos, pathReach, wantOpen);
                if (found != null) return found;
                BlockPos foundAbove = checkBarrierAt(level, nodePos.above(), pathReach, wantOpen);
                if (foundAbove != null) return foundAbove;
            }
        }

        if (!isActivelyMoving()) return null;

        var m = mover();
        BlockPos mobPos = m.blockPosition();
        Direction facing = m.getDirection();
        Direction left = facing.getCounterClockWise();
        Direction right = facing.getClockWise();
        BlockPos[] checks = {
                mobPos.relative(facing),
                mobPos.relative(facing).above(),
                mobPos,
                mobPos.above(),
                mobPos.relative(facing).relative(left),
                mobPos.relative(facing).relative(right)
        };
        double probeReach = mounted() ? 6.25 : 4.5;
        for (BlockPos p : checks) {
            BlockPos found = checkBarrierAt(level, p, probeReach, wantOpen);
            if (found != null) return found;
        }
        return null;
    }

    private @Nullable BlockPos checkBarrierAt(Level level, BlockPos pos, double maxDistSqr, boolean wantOpen) {
        BlockState st = level.getBlockState(pos);
        if (!isSupportedBarrier(st) || isBarrierOpen(st) != wantOpen) return null;
        BlockPos normalized = normalizeBarrierPos(pos, st);
        if (isTracked(level, normalized, st)) return null;
        if (mover().position().distanceToSqr(Vec3.atBottomCenterOf(normalized)) <= maxDistSqr) {
            return normalized;
        }
        return null;
    }

    private boolean isTracked(Level level, BlockPos normalized, BlockState st) {
        if (tracked.containsKey(normalized)) return true;
        BlockPos pair = findPairedDoorLeaf(level, normalized, level.getBlockState(normalized));
        return pair != null && tracked.containsKey(pair);
    }

    /** True ONLY for Hearthholm palisade gates and hand-openable wooden doors — never vanilla fence gates. */
    public static boolean isSupportedBarrier(BlockState st) {
        if (st.getBlock() instanceof PalisadeGateBlock) return true;
        return DoorBlock.isWoodenDoor(st);
    }

    private static boolean isBarrierOpen(BlockState st) {
        return st.getBlock() instanceof DoorBlock
                && st.hasProperty(DoorBlock.OPEN)
                && st.getValue(DoorBlock.OPEN);
    }

    private static BlockPos normalizeBarrierPos(BlockPos pos, BlockState st) {
        if (st.getBlock() instanceof DoorBlock
                && st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) {
            return pos.below().immutable();
        }
        return pos.immutable();
    }

    /** If {@code pos} is one leaf of a double door or double palisade gate, returns the paired leaf's lower position. */
    private static @Nullable BlockPos findPairedDoorLeaf(Level level, BlockPos lowerPos, BlockState lowerState) {
        if (!(lowerState.getBlock() instanceof DoorBlock)
                || !lowerState.hasProperty(DoorBlock.FACING)
                || !lowerState.hasProperty(DoorBlock.HINGE)) {
            return null;
        }
        Direction facing = lowerState.getValue(DoorBlock.FACING);
        DoorHingeSide hinge = lowerState.getValue(DoorBlock.HINGE);
        for (Direction side : new Direction[]{facing.getClockWise(), facing.getCounterClockWise()}) {
            BlockPos neighbor = lowerPos.relative(side);
            BlockState ns = level.getBlockState(neighbor);
            if (ns.getBlock() == lowerState.getBlock()
                    && ns.hasProperty(DoorBlock.FACING) && ns.getValue(DoorBlock.FACING) == facing
                    && ns.hasProperty(DoorBlock.HINGE) && ns.getValue(DoorBlock.HINGE) != hinge
                    && (!ns.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                            || ns.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.LOWER)) {
                return neighbor.immutable();
            }
        }
        return null;
    }

    @Override
    public void start() {
        probeBarriers();
    }

    private void probeBarriers() {
        if (mob.isSleeping()) return;
        Level level = mob.level();
        BlockPos closed = findClosedBarrier();
        if (closed != null) {
            BlockState st = level.getBlockState(closed);
            BlockPos pair = findPairedDoorLeaf(level, closed, st);
            setBarrier(closed, true);
            if (pair != null && !isBarrierOpen(level.getBlockState(pair))) {
                setBarrier(pair, true);
            }
            if (!isTracked(level, closed, st)) {
                tracked.put(closed, new TrackedDoor(closed, pair, false));
            }
        }
        BlockPos openPass = findPassingOpenBarrier();
        if (openPass != null) {
            BlockState st = level.getBlockState(openPass);
            BlockPos pair = findPairedDoorLeaf(level, openPass, st);
            tracked.put(openPass, new TrackedDoor(openPass, pair, true));
        }
    }

    @Override
    public void tick() {
        probeBarriers();
        if (!shouldClose) {
            tracked.clear();
            return;
        }
        Level level = mob.level();
        boolean mounted = mounted();
        double enterDistSq = mounted ? 3.24 : 2.25;
        double exitDistSq = mounted ? 4.84 : 2.56;
        Vec3 pos = mover().position();

        Iterator<TrackedDoor> it = tracked.values().iterator();
        while (it.hasNext()) {
            TrackedDoor d = it.next();
            d.ticks++;
            double distSq = pos.distanceToSqr(Vec3.atBottomCenterOf(d.lower));
            if (d.pair != null) {
                distSq = Math.min(distSq, pos.distanceToSqr(Vec3.atBottomCenterOf(d.pair)));
            }
            if (distSq <= enterDistSq) d.passed = true;

            boolean readyToClose = (d.passed && distSq > exitDistSq)
                    || (mob.isSleeping() && distSq > 1.21)
                    || (d.ticks >= 45 && distSq > 1.96)
                    || d.ticks >= 90;
            if (!readyToClose) continue;

            if (isThresholdOccupied(d.lower) || (d.pair != null && isThresholdOccupied(d.pair))) {
                if (++d.closeWait >= 60) it.remove();
                continue;
            }
            closeEntry(level, d);
            it.remove();
        }
    }

    @Override
    public void stop() {
        if (shouldClose && !tracked.isEmpty()) {
            Level level = mob.level();
            for (TrackedDoor d : tracked.values()) {
                if (!isThresholdOccupied(d.lower) && (d.pair == null || !isThresholdOccupied(d.pair))) {
                    closeEntry(level, d);
                }
            }
        }
        tracked.clear();
    }

    private void closeEntry(Level level, TrackedDoor d) {
        BlockPos pair = d.pair != null ? d.pair : findPairedDoorLeaf(level, d.lower, level.getBlockState(d.lower));
        setBarrier(d.lower, false);
        if (pair != null) {
            setBarrier(pair, false);
        }
    }

    private boolean isThresholdOccupied(BlockPos pos) {
        AABB box = new AABB(pos).inflate(0.55, 0.2, 0.55);
        return !mob.level().getEntitiesOfClass(Entity.class, box,
                e -> e != mob && e.isAlive()
                        && ((e instanceof SettlerEntity se && !se.isSleeping())
                            || e instanceof TavernMasterEntity
                            || e instanceof Player)).isEmpty();
    }

    private boolean setBarrier(BlockPos pos, boolean open) {
        Level level = mob.level();
        BlockState st = level.getBlockState(pos);
        if (!isSupportedBarrier(st) || isBarrierOpen(st) == open) return false;

        if (st.getBlock() instanceof DoorBlock door) {
            BlockPos lower = normalizeBarrierPos(pos, st);
            BlockState lowerState = level.getBlockState(lower);
            if (lowerState.getBlock() instanceof DoorBlock) {
                door.setOpen(mob, level, lowerState, lower, open);
                return true;
            }
        }
        return false;
    }
}
