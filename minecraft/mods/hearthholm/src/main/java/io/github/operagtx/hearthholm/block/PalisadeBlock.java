package io.github.operagtx.hearthholm.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Sharpened log wall: fence-high collision (nothing jumps over it), sturdy against blasts, does not burn. */
public class PalisadeBlock extends Block {
    private static final VoxelShape COLLISION = Block.box(0, 0, 0, 16, 24, 16);

    public PalisadeBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return COLLISION;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        // Explicit override required because a 24px tall collision shape is not a 16px full cube,
        // which would otherwise make BlockBehaviour.isPathfindable() return true (PathType.OPEN)!
        return false;
    }
}
