package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * Unified proactive door &amp; gate opener for settlers.
 *
 * <p>Handles vanilla {@link FenceGateBlock}, Hearthholm {@link PalisadeGateBlock}, and all
 * hand-openable wooden {@link DoorBlock}s — including double doors and double palisade gates.
 * Unlike vanilla {@code OpenDoorGoal}, this opens barriers proactively as soon as the settler
 * approaches them along its path or presses into them, opens the paired leaf on double doors/gates
 * so shoulders never snag, and cleanly closes every leaf behind the settler once clear (without
 * slamming it on another settler right behind).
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

    private boolean isActivelyMoving() {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) return true;
        return mob.getDeltaMovement().horizontalDistanceSqr() > 0.0015 || mob.horizontalCollision;
    }

    /** Finds a closed wooden door, palisade gate, or fence gate immediately along the settler's path or ahead. */
    private @Nullable BlockPos findClosedBarrier() {
        Level level = mob.level();
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) {
            int nextIdx = path.getNextNodeIndex();
            int end = Math.min(path.getNodeCount(), nextIdx + 3);
            for (int i = Math.max(0, nextIdx - 1); i < end; i++) {
                BlockPos nodePos = path.getNode(i).asBlockPos();
                BlockPos found = checkBarrierAt(level, nodePos, 6.25);
                if (found != null) return found;
                BlockPos foundAbove = checkBarrierAt(level, nodePos.above(), 6.25);
                if (foundAbove != null) return foundAbove;
            }
        }

        // Only probe around facing/body if the settler is actually trying to move (prevents idle clacking spam)
        if (!isActivelyMoving()) return null;

        BlockPos mobPos = mob.blockPosition();
        Direction facing = mob.getDirection();
        Direction left = facing.getCounterClockWise();
        Direction right = facing.getClockWise();
        BlockPos[] directChecks = {
                mobPos.relative(facing),
                mobPos.relative(facing).above(),
                mobPos,
                mobPos.above()
        };
        for (BlockPos p : directChecks) {
            BlockPos found = checkBarrierAt(level, p, 3.6);
            if (found != null) return found;
        }
        // Diagonal shoulder checks apply ONLY to DoorBlock / PalisadeGateBlock (double doors & double gates),
        // never to FenceGateBlock, so settlers walking past an animal pen don't pop open the pen gate!
        BlockPos[] doorShoulderChecks = {
                mobPos.relative(facing).relative(left),
                mobPos.relative(facing).relative(right)
        };
        for (BlockPos p : doorShoulderChecks) {
            BlockState st = level.getBlockState(p);
            if (st.getBlock() instanceof DoorBlock) {
                BlockPos found = checkBarrierAt(level, p, 4.5);
                if (found != null) return found;
            }
        }
        return null;
    }

    private @Nullable BlockPos checkBarrierAt(Level level, BlockPos pos, double maxDistSqr) {
        BlockState st = level.getBlockState(pos);
        if (!isSupportedBarrier(st) || isBarrierOpen(st)) return null;
        BlockPos normalized = normalizeBarrierPos(pos, st);
        if (mob.position().distanceToSqr(Vec3.atBottomCenterOf(normalized)) <= maxDistSqr) {
            return normalized;
        }
        return null;
    }

    public static boolean isSupportedBarrier(BlockState st) {
        if (st.getBlock() instanceof FenceGateBlock || st.is(BlockTags.FENCE_GATES)) return true;
        if (st.getBlock() instanceof PalisadeGateBlock) return true;
        return DoorBlock.isWoodenDoor(st);
    }

    private static boolean isBarrierOpen(BlockState st) {
        if (st.getBlock() instanceof FenceGateBlock || st.is(BlockTags.FENCE_GATES)) {
            return st.hasProperty(FenceGateBlock.OPEN) && st.getValue(FenceGateBlock.OPEN);
        }
        if (st.getBlock() instanceof DoorBlock) {
            return st.hasProperty(DoorBlock.OPEN) && st.getValue(DoorBlock.OPEN);
        }
        return false;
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
        if (anchorPos == null) return false;
        BlockState st = mob.level().getBlockState(anchorPos);
        boolean isFenceGate = st.getBlock() instanceof FenceGateBlock || st.is(BlockTags.FENCE_GATES);
        int maxTicks = isFenceGate ? 45 : 70;
        if (timer >= maxTicks) return false;
        if (reachedBarrier) {
            double distSq = mob.position().distanceToSqr(Vec3.atBottomCenterOf(anchorPos));
            double closeThreshold = isFenceGate ? 2.4 : 4.0;
            if (distSq > closeThreshold) return false;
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
            double distSq = mob.position().distanceToSqr(Vec3.atBottomCenterOf(anchorPos));
            if (distSq <= 2.25) {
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

        if (st.getBlock() instanceof FenceGateBlock || st.is(BlockTags.FENCE_GATES)) {
            if (open && st.hasProperty(FenceGateBlock.FACING)) {
                Direction current = st.getValue(FenceGateBlock.FACING);
                Direction mobDir = mob.getDirection();
                // ONLY flip 180 degrees along the SAME axis (swings gate outward away from settler).
                // NEVER rotate 90 degrees perpendicular to the fence line, or animals will escape!
                if (current == mobDir.getOpposite()) {
                    st = st.setValue(FenceGateBlock.FACING, mobDir);
                }
            }
            level.setBlock(pos, st.setValue(FenceGateBlock.OPEN, open), 10);
            level.playSound(null, pos, open ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE,
                    SoundSource.BLOCKS, 1.0f, level.getRandom().nextFloat() * 0.1f + 0.9f);
            level.gameEvent(mob, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
            return true;
        }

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
