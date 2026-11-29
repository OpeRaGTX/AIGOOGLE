package io.github.operagtx.hearthholm.block;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Wave N8: Wooden cradle for child settlers (stage 0).
 * 16x8x16 collision/shape and explicitly non-pathfindable so settlers walk around it rather than through it.
 */
public final class CradleBlock extends HorizontalBlock {
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 8, 16);

    public CradleBlock(Properties properties) {
        super(properties, SHAPE);
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }
}
