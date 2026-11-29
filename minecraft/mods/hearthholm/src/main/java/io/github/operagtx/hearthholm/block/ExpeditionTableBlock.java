package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.expedition.Expeditions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Wave N9: Cartographer's / Expedition Table placed in a settlement to dispatch parties
 * on off-map expeditions, inspect progress, and read expedition journals.
 */
public final class ExpeditionTableBlock extends HorizontalBlock {
    public ExpeditionTableBlock(Properties properties) {
        super(properties, Block.box(0, 0, 0, 16, 15, 16));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            Expeditions.openTable(sp, pos);
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @org.jetbrains.annotations.Nullable net.minecraft.world.entity.LivingEntity placer, net.minecraft.world.item.ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) {   // wave N6: the story chapter III needs a table
            var s = io.github.operagtx.hearthholm.settlement.SettlementService.manager(sl).at(sl.dimension(), pos);
            if (s != null) io.github.operagtx.hearthholm.quest.StoryChain.onTableSeen(sl, s, pos);
        }
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
