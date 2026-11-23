package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/** Walks into reach, mines the block over time (crack animation, swings) and keeps the drops. */
public final class BreakBlock implements Task {
    private final BlockPos pos;
    private final @Nullable Consumer<List<ItemStack>> onBroken;
    private MoveTo approach;
    private int approachTicks;
    private int ticks;
    private int needed = -1;

    public BreakBlock(BlockPos pos, @Nullable Consumer<List<ItemStack>> onBroken) {
        this.pos = pos.immutable();
        this.onBroken = onBroken;
    }

    @Override
    public Status tick(SettlerEntity s) {
        ServerLevel level = (ServerLevel) s.level();
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) {
            if (onBroken != null) onBroken.accept(List.of());
            return Status.DONE;
        }
        if (state.getCollisionShape(level, pos).isEmpty() && !state.getFluidState().isEmpty()) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            if (onBroken != null) onBroken.accept(List.of());
            return Status.DONE;
        }
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0) {
            if (onBroken != null) onBroken.accept(List.of());
            return Status.FAILED;
        }

        // Universal smart tool switching: equip best matching tool from pockets, or switch to bare hand!
        io.github.operagtx.hearthholm.entity.ai.jobs.ToolKit.equipForBlockOrHand(s, state);

        if (!ConstructionReach.canReach(s, pos)) {
            if (approach == null) {
                approach = ConstructionReach.createApproach(s, pos);
                approachTicks = 0;
            }
            Status st = approach.tick(s);
            approachTicks++;
            if (ConstructionReach.canReach(s, pos)) {
                approach.stop(s);
                approach = null;
            } else if (st == Status.RUNNING) {
                if (ConstructionReach.isBuilder(s) && approachTicks >= ConstructionReach.BUILDER_APPROACH_TIMEOUT) {
                    approach.stop(s);
                    approach = null;
                    if (!ConstructionReach.hopToWork(s, pos)) return Status.FAILED;
                } else {
                    return Status.RUNNING;
                }
            } else {
                approach = null;
                if (!ConstructionReach.canReach(s, pos) && !ConstructionReach.hopToWork(s, pos)) return Status.FAILED;
            }
        }
        s.getNavigation().stop();
        s.getLookControl().setLookAt(Vec3.atCenterOf(pos));
        if (needed < 0) needed = s.breakTicks(state, pos);
        ticks++;
        if (ticks % 5 == 1) {
            s.swingArm(InteractionHand.MAIN_HAND);
            io.github.operagtx.hearthholm.town.Fx.mine(level, pos, state, hardness >= 1.5f);
        }
        level.destroyBlockProgress(s.getId(), pos, Math.min(9, ticks * 10 / Math.max(1, needed)));
        if (ticks < needed) return Status.RUNNING;

        ItemStack tool = s.getMainHandItem();
        io.github.operagtx.hearthholm.entity.ai.jobs.ToolKit.Kind neededTool =
                io.github.operagtx.hearthholm.entity.ai.jobs.ToolKit.requiredFor(state);
        boolean matchedTool = neededTool != null && neededTool.matches(tool);
        List<ItemStack> drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos), s, matchedTool ? tool : ItemStack.EMPTY);
        level.destroyBlock(pos, false, s);
        level.destroyBlockProgress(s.getId(), pos, -1);
        if (matchedTool && tool.isDamageableItem()) tool.hurtAndBreak(1, s, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
        s.store(drops);
        if (onBroken != null) onBroken.accept(drops);
        return Status.DONE;
    }

    @Override
    public void stop(SettlerEntity s) {
        s.level().destroyBlockProgress(s.getId(), pos, -1);
        if (approach != null) approach.stop(s);
    }
}
