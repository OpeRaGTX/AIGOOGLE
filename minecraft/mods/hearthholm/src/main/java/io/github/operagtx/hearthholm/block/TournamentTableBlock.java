package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.town.tournament.TournamentNet;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/** TRN1: the tournament table - one per server, placed by an operator; players sign up for matches and bet here. */
public final class TournamentTableBlock extends HorizontalBlock {
    public TournamentTableBlock(Properties props) {
        super(props, Block.box(0, 0, 0, 16, 16, 16));
    }

    @Override protected boolean isPathfindable(BlockState state, PathComputationType type) { return false; }

    @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
        if (context.getLevel() instanceof ServerLevel level
                && (!(context.getPlayer() instanceof ServerPlayer p) || !Commands.LEVEL_GAMEMASTERS.check(p.permissions())
                    || Tournament.get(level.getServer()).table != null)) return null;
        return super.getStateForPlacement(context);
    }

    @Override protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        if (level instanceof ServerLevel sl && !Tournament.get(sl.getServer()).placeTable(GlobalPos.of(sl.dimension(), pos.immutable())))
            sl.removeBlock(pos, false);
    }

    @Override protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moving) {
        if (!level.getBlockState(pos).is(this)) Tournament.get(level.getServer()).removeTable(GlobalPos.of(level.dimension(), pos));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p) TournamentNet.send(p, "");
        return InteractionResult.SUCCESS;
    }
}
