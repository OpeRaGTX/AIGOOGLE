package io.github.operagtx.hearthholm.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Wave B2: velvet stage curtain - a hanging cloth (no collision: actors and audience brush through it). Stacked curtains form a
 * drape; only the lowest block of a column ({@link #BOTTOM}) shows the gold fringe. Pathfinding: no collision, so A* walks through
 * it (HorizontalBlock.isPathfindable), exactly like a person through a curtain.
 */
public class TheatreCurtainBlock extends FacingShapeBlock {
    public static final BooleanProperty BOTTOM = BooleanProperty.create("bottom");

    public TheatreCurtainBlock(Properties properties) {
        super(properties, new double[]{0, 0, 6.5, 16, 16, 9.5});
        registerDefaultState(defaultBlockState().setValue(BOTTOM, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(BOTTOM);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState below = context.getLevel().getBlockState(context.getClickedPos().below());
        return super.getStateForPlacement(context).setValue(BOTTOM, !below.is(this));
    }

    @Override
    protected BlockState updateShape(BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction dir, BlockPos nPos,
                                     BlockState nState, RandomSource random) {
        if (dir == Direction.DOWN) return state.setValue(BOTTOM, !nState.is(this));
        return state;
    }
}
