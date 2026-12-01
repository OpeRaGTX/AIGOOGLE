package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.gazette.GazetteService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Wave B1: Town notice board where the weekly "Herald" gazette is posted.
 * Not a full cube (posts + board + ledge): always blocks NPC pathing via {@link #isPathfindable}.
 */
public class NoticeBoardBlock extends FacingShapeBlock {
    public NoticeBoardBlock(Properties properties) {
        super(properties,
                new double[]{1, 0, 6.5, 3, 16, 9.5},
                new double[]{13, 0, 6.5, 15, 16, 9.5},
                new double[]{1.5, 4, 7, 14.5, 15, 9},
                new double[]{3, 3, 6.25, 13, 4, 9.75});
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level instanceof ServerLevel sl && !oldState.is(this)) {
            GazetteService.registerBoard(sl, pos);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            GazetteService.open(sp, pos);
        }
        return InteractionResult.SUCCESS;
    }
}
