package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.town.Memorials;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Carved stone monument that players can place and dedicate to one of the 3 most recently deceased
 * residents. When dedicated to a fallen defender, nearby living defenders gain "For Fallen Comrades" morale.
 */
public class MemorialStoneBlock extends FacingEntityBlock {
    public static final BooleanProperty DEDICATED = BooleanProperty.create("dedicated");
    /** Visual monument crest: 0 = blank, 1 = defender (sword & shield), 2 = crafter (anvil), 3 = civilian (laurel/flowers). */
    public static final IntegerProperty HERO_KIND = IntegerProperty.create("hero_kind", 0, 3);
    private static final VoxelShape SHAPE = box(2, 0, 2, 14, 16, 14);

    public MemorialStoneBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(DEDICATED, false).setValue(HERO_KIND, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(DEDICATED, HERO_KIND);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite())
                .setValue(DEDICATED, false)
                .setValue(HERO_KIND, 0);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new MemorialStoneBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer sp) {
            Memorials.onStonePlaced(sl, pos, sp);
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp) {
            Memorials.onStoneInteract(sp, pos);
        }
        return InteractionResult.SUCCESS;
    }
}
