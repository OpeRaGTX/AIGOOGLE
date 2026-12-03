package io.github.operagtx.hearthholm.block;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Wave U1: the street lamp post with a {@code lit} state (default on: old saves and placed lamps keep shining).
 * The town's residents light it in the evening and put it out in the morning; the player toggles it with an empty hand.
 */
public class LampPostBlock extends DecorBlock {
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public LampPostBlock(Properties properties, VoxelShape shape) {
        super(properties, shape);
        registerDefaultState(defaultBlockState().setValue(LIT, true));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        return LitLanternBlock.toggle(state, level, pos, LIT);
    }

    /** Shared by both lamps: flips {@code lit}, with the lantern click. */
    static InteractionResult toggleImpl(BlockState state, Level level, BlockPos pos, BooleanProperty lit) {
        if (!level.isClientSide()) {
            level.setBlock(pos, state.cycle(lit), 3);
            level.playSound(null, pos, SoundEvents.LANTERN_PLACE, SoundSource.BLOCKS, 0.7f, state.getValue(lit) ? 0.8f : 1.2f);
        }
        return InteractionResult.SUCCESS;
    }
}
