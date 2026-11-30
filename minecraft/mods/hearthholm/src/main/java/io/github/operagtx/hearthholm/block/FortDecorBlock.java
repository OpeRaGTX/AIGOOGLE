package io.github.operagtx.hearthholm.block;

import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Wave G2: plain facing decor for the Ashborn forts (brazier, war banner) and the captured outpost (hearth banner).
 * Unlike {@link DecorBlock} it does not register with a settlement. Pathfinding is blocked by {@link HorizontalBlock}.
 * Gameplay (claiming a fort through its banner) is added by the G2 code on top of these blocks.
 */
public class FortDecorBlock extends HorizontalBlock {
    public FortDecorBlock(BlockBehaviour.Properties properties, VoxelShape shape) {
        super(properties, shape);
    }
}
