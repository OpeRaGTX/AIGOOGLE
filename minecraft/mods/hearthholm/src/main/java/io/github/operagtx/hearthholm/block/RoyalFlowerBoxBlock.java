package io.github.operagtx.hearthholm.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Outward-facing window box. WallDecorBlock rotates the hitbox and blocks furniture pathing. */
public final class RoyalFlowerBoxBlock extends WallDecorBlock {
    public RoyalFlowerBoxBlock(Properties properties) {
        // One cached shape per facing, including the flowers a player can aim at above the rim.
        super(properties, new double[]{0, 0, 7, 16, 7, 16}, new double[]{0.5, 7, 7.5, 15.5, 10, 15.5},
                new double[]{1, 10, 8, 15, 14.5, 15.5});
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        Direction facing = state.getValue(FACING);
        BlockPos wall = pos.relative(facing.getOpposite());
        return level.getBlockState(wall).isFaceSturdy(level, wall, facing);
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos,
                                     Direction dir, BlockPos neighborPos, BlockState neighbor, RandomSource random) {
        if (dir == state.getValue(FACING).getOpposite() && !canSurvive(state, level, pos)) {
            return Blocks.AIR.defaultBlockState();
        }
        return state;
    }
}
