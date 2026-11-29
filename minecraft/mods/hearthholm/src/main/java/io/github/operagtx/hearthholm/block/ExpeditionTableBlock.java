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
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
