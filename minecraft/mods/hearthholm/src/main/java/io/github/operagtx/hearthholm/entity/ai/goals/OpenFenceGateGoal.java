package io.github.operagtx.hearthholm.entity.ai.goals;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.EnumSet;
import java.util.List;

/**
 * Lets settlers open closed fence gates when actively walking through them, and close them behind
 * once clear (without slamming them on another settler passing through).
 */
public class OpenFenceGateGoal extends Goal {
    private final SettlerEntity mob;
    private final boolean shouldClose;
    private @Nullable BlockPos gatePos;
    private boolean reachedGate;
    private int timer;

    public OpenFenceGateGoal(SettlerEntity mob, boolean shouldClose) {
        this.mob = mob;
        this.shouldClose = shouldClose;
        setFlags(EnumSet.noneOf(Flag.class));
    }

    @Override
    public boolean canUse() {
        if (!mob.isAlive() || mob.isSleeping()) return false;
        BlockPos pos = findGate();
        if (pos != null) {
            this.gatePos = pos;
            return true;
        }
        return false;
    }

    private boolean isActivelyMoving() {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) return true;
        return mob.getDeltaMovement().horizontalDistanceSqr() > 0.002 || mob.horizontalCollision;
    }

    private @Nullable BlockPos findGate() {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone()) {
            int nextIdx = path.getNextNodeIndex();
            for (int i = Math.max(0, nextIdx - 1); i < Math.min(path.getNodeCount(), nextIdx + 3); i++) {
                BlockPos p = path.getNode(i).asBlockPos();
                BlockState st = mob.level().getBlockState(p);
                if (isFenceGate(st) && !isOpen(st)) {
                    if (mob.position().distanceToSqr(Vec3.atCenterOf(p)) <= 5.5) return p;
                }
            }
        }
        // Only check facing block if the settler is actually moving (prevents idle gate-clacking spam!)
        if (!isActivelyMoving()) return null;

        BlockPos mobPos = mob.blockPosition();
        Direction dir = mob.getDirection();
        BlockPos[] checks = {
                mobPos.relative(dir), mobPos.relative(dir).above(),
                mobPos, mobPos.above()
        };
        for (BlockPos p : checks) {
            BlockState st = mob.level().getBlockState(p);
            if (isFenceGate(st) && !isOpen(st)) {
                if (mob.position().distanceToSqr(Vec3.atCenterOf(p)) <= 4.0) return p;
            }
        }
        return null;
    }

    private static boolean isFenceGate(BlockState st) {
        return st.getBlock() instanceof FenceGateBlock || st.is(BlockTags.FENCE_GATES);
    }

    private static boolean isOpen(BlockState st) {
        return st.hasProperty(FenceGateBlock.OPEN) && st.getValue(FenceGateBlock.OPEN);
    }

    @Override
    public boolean canContinueToUse() {
        if (gatePos == null || timer >= 60) return false;
        if (reachedGate) {
            double distSq = mob.position().distanceToSqr(Vec3.atCenterOf(gatePos));
            if (distSq > 3.5) return false;
        }
        return true;
    }

    @Override
    public void start() {
        timer = 0;
        reachedGate = false;
        if (gatePos == null) {
            BlockPos mobPos = mob.blockPosition();
            for (BlockPos p : BlockPos.betweenClosed(mobPos.offset(-2, 0, -2), mobPos.offset(2, 1, 2))) {
                BlockState st = mob.level().getBlockState(p);
                if (isFenceGate(st) && !isOpen(st)) {
                    gatePos = p.immutable();
                    break;
                }
            }
        }
        if (gatePos != null) {
            setGate(gatePos, true);
        }
    }

    @Override
    public void tick() {
        timer++;
        if (gatePos != null) {
            double distSq = mob.position().distanceToSqr(Vec3.atCenterOf(gatePos));
            if (distSq <= 1.8) {
                reachedGate = true;
            }
        }
    }

    @Override
    public void stop() {
        if (shouldClose && gatePos != null && !anotherSettlerInGate(gatePos)) {
            setGate(gatePos, false);
        }
        gatePos = null;
        reachedGate = false;
        timer = 0;
    }

    private boolean anotherSettlerInGate(BlockPos pos) {
        AABB box = new AABB(pos).inflate(1.2, 0.5, 1.2);
        List<SettlerEntity> nearby = mob.level().getEntitiesOfClass(SettlerEntity.class, box,
                other -> other != mob && other.isAlive());
        return !nearby.isEmpty();
    }

    private void setGate(BlockPos pos, boolean open) {
        BlockState st = mob.level().getBlockState(pos);
        if (isFenceGate(st) && isOpen(st) != open) {
            if (open && st.hasProperty(FenceGateBlock.FACING)) {
                st = st.setValue(FenceGateBlock.FACING, mob.getDirection());
            }
            mob.level().setBlock(pos, st.setValue(FenceGateBlock.OPEN, open), 10);
            mob.level().playSound(null, pos, open ? SoundEvents.FENCE_GATE_OPEN : SoundEvents.FENCE_GATE_CLOSE,
                    SoundSource.BLOCKS, 1.0f, mob.level().getRandom().nextFloat() * 0.1f + 0.9f);
            mob.level().gameEvent(mob, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        }
    }
}
