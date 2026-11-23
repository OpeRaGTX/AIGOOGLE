package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.ai.goal.Goal;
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

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Unified proactive door &amp; palisade-gate opener for settlers.
 *
 * <p>Handles Hearthholm {@link PalisadeGateBlock} and all hand-openable wooden {@link DoorBlock}s
 * — including paired double doors and double palisade gates.
 *
 * <p><strong>Vanilla {@code FenceGateBlock} is intentionally NOT supported:</strong> settlers must
 * never open classic Minecraft fence gates so livestock pens remain 100% sealed (herders and
 * beekeepers instead work over fences up to 6 blocks away).
 */
public class OpenFenceGateGoal extends Goal {
    private final SettlerEntity mob;
    private final boolean shouldClose;
    private final List<BlockPos> openedPositions = new ArrayList<>(2);
    private @Nullable BlockPos anchorPos;
    private boolean reachedBarrier;
    private int timer;

    public OpenFenceGateGoal(SettlerEntity mob, boolean shouldClose) {
        this.mob = mob;
        this.shouldClose = shouldClose;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean canUse() {
        if (!mob.isAlive() || mob.isSleeping()) return false;
        BlockPos pos = findClosedBarrier();
        if (pos != null) {
            this.anchorPos = pos;
            return true;
        }
        return false;
    }

    private net.minecraft.world.entity.Entity mover() {
        return mob.isCavalryMounted() && mob.getVehicle() != null ? mob.getVehicle() : mob;
    }

    private boolean isActivelyMoving() {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) return true;
        var m = mover();
        return m.getDeltaMovement().horizontalDistanceSqr() > 0.0015 || m.horizontalCollision;
    }

    /** Finds a closed wooden door or palisade gate immediately along the settler's path or ahead. */
    private @Nullable BlockPos findClosedBarrier() {
        Level level = mob.level();
        Path path = mob.getNavigation().getPath();
        double pathReach = mob.isCavalryMounted() ? 9.0 : 6.25;
        if (path != null && !path.isDone()) {
            int nextIdx = path.getNextNodeIndex();
            int end = Math.min(path.getNodeCount(), nextIdx + 3);
            for (int i = Math.max(0, nextIdx - 1); i < end; i++) {
                BlockPos nodePos = path.getNode(i).asBlockPos();
                BlockPos found = checkBarrierAt(level, nodePos, pathReach);
                if (found != null) return found;
                BlockPos foundAbove = checkBarrierAt(level, nodePos.above(), pathReach);
                if (foundAbove != null) return foundAbove;
            }
        }

        // Only probe around facing/body if the settler is actually trying to move (prevents idle clacking spam)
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
        double probeReach = mob.isCavalryMounted() ? 6.25 : 4.5;
        for (BlockPos p : checks) {
            BlockPos found = checkBarrierAt(level, p, probeReach);
            if (found != null) return found;
        }
        return null;
    }

    private @Nullable BlockPos checkBarrierAt(Level level, BlockPos pos, double maxDistSqr) {
        BlockState st = level.getBlockState(pos);
        if (!isSupportedBarrier(st) || isBarrierOpen(st)) return null;
        BlockPos normalized = normalizeBarrierPos(pos, st);
        if (mover().position().distanceToSqr(Vec3.atBottomCenterOf(normalized)) <= maxDistSqr) {
            return normalized;
        }
        return null;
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
        // Check BOTH perpendicular sides so double doors & double palisade gates always open both leaves cleanly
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
    public boolean canContinueToUse() {
        if (anchorPos == null || timer >= 70) return false;
        if (reachedBarrier) {
            double distSq = mover().position().distanceToSqr(Vec3.atBottomCenterOf(anchorPos));
            if (distSq > (mob.isCavalryMounted() ? 6.25 : 4.0)) return false;
        }
        return true;
    }

    @Override
    public void start() {
        timer = 0;
        reachedBarrier = false;
        openedPositions.clear();
        if (anchorPos != null) {
            openWithPair(anchorPos);
        }
    }

    private void openWithPair(BlockPos pos) {
        Level level = mob.level();
        BlockState st = level.getBlockState(pos);
        if (setBarrier(pos, true)) {
            openedPositions.add(pos);
        }
        BlockPos pair = findPairedDoorLeaf(level, pos, st);
        if (pair != null && !isBarrierOpen(level.getBlockState(pair))) {
            if (setBarrier(pair, true)) {
                openedPositions.add(pair);
            }
        }
    }

    @Override
    public void tick() {
        timer++;
        if (anchorPos != null) {
            double distSq = mover().position().distanceToSqr(Vec3.atBottomCenterOf(anchorPos));
            if (distSq <= (mob.isCavalryMounted() ? 3.24 : 2.25)) {
                reachedBarrier = true;
            }
        }
    }

    @Override
    public void stop() {
        if (shouldClose && !openedPositions.isEmpty()) {
            for (BlockPos pos : openedPositions) {
                if (!anotherSettlerInBarrier(pos)) {
                    setBarrier(pos, false);
                }
            }
        }
        openedPositions.clear();
        anchorPos = null;
        reachedBarrier = false;
        timer = 0;
    }

    private boolean anotherSettlerInBarrier(BlockPos pos) {
        AABB box = new AABB(pos).inflate(1.3, 1.0, 1.3);
        List<SettlerEntity> nearby = mob.level().getEntitiesOfClass(SettlerEntity.class, box,
                other -> other != mob && other.isAlive());
        return !nearby.isEmpty();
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
