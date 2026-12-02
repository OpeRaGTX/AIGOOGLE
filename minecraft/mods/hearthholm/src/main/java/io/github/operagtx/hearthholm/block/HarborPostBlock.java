package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.port.Harbor;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Wave T4: the mooring post - the heart of a pier. Placed by a player or a builder, it registers with the settlement it
 * stands in; the harbour counts once enough of the pier stands around it and there is open water ({@link Harbor}).
 * Using it prints the harbour summary.
 */
public final class HarborPostBlock extends HorizontalBlock {
    public HarborPostBlock(Properties properties) {
        super(properties, Block.box(4, 0, 4, 12, 14, 12));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel sl && !oldState.is(this)) Harbor.onPostPlaced(sl, pos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) Harbor.describe(sp, pos);
        return InteractionResult.SUCCESS;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
