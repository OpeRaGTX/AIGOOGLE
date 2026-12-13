package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.orders.KingdomOrders;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/** ORD1: the kingdom's order board. Placed by operators (any number of copies of the one board), opens the contract list. */
public final class ContractBoardBlock extends HorizontalBlock {
    public ContractBoardBlock(Properties props) {
        super(props, box(2, 0, 2, 14, 16, 14));
    }

    @Override protected boolean isPathfindable(BlockState state, PathComputationType type) { return false; }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getLevel() instanceof ServerLevel
                && (!(context.getPlayer() instanceof ServerPlayer p) || !Commands.LEVEL_GAMEMASTERS.check(p.permissions()))) return null;
        return super.getStateForPlacement(context);
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p) KingdomOrders.open(p, GlobalPos.of(level.dimension(), pos.immutable()));
        return InteractionResult.SUCCESS;
    }
}
