package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.registry.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.*;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.shapes.*;

public final class FishingNetBlock extends BaseEntityBlock implements SimpleWaterloggedBlock {
    public static final BooleanProperty FULL = BooleanProperty.create("full"), WATER = BlockStateProperties.WATERLOGGED;
    private static final VoxelShape SHAPE = box(0,13,0,16,16,16);
    public FishingNetBlock(Properties p) {
        super(p);
        registerDefaultState(stateDefinition.any().setValue(FULL,false).setValue(WATER,true));
    }
    public static boolean site(LevelReader level, BlockPos pos) {
        return level.getBlockState(pos).is(Blocks.WATER) && level.getFluidState(pos).isSource() && level.getBlockState(pos.above()).isAir();
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext c) {
        return site(c.getLevel(),c.getClickedPos()) ? defaultBlockState() : null;
    }
    @Override protected BlockState updateShape(BlockState state,LevelReader level,ScheduledTickAccess ticks,BlockPos pos,
            net.minecraft.core.Direction side,BlockPos neighbor,BlockState next,net.minecraft.util.RandomSource random) {
        if (!state.getValue(WATER)) return Blocks.AIR.defaultBlockState();
        if (!level.getBlockState(pos.above()).isAir()) return Blocks.WATER.defaultBlockState();
        ticks.scheduleTick(pos,Fluids.WATER,Fluids.WATER.getTickDelay(level));
        return super.updateShape(state,level,ticks,pos,side,neighbor,next,random);
    }
    @Override public net.minecraft.world.item.ItemStack pickupBlock(net.minecraft.world.entity.LivingEntity picker, LevelAccessor level,BlockPos pos,BlockState state) {
        var bucket = SimpleWaterloggedBlock.super.pickupBlock(picker,level,pos,state);
        if (!bucket.isEmpty()) level.removeBlock(pos,false);
        return bucket;
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FULL,WATER); }
    @Override protected FluidState getFluidState(BlockState s) { return s.getValue(WATER) ? Fluids.WATER.getSource(false) : super.getFluidState(s); }
    @Override protected VoxelShape getShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return SHAPE; }
    @Override protected VoxelShape getCollisionShape(BlockState s, BlockGetter l, BlockPos p, CollisionContext c) { return Shapes.empty(); }
    @Override protected boolean isPathfindable(BlockState s, PathComputationType type) { return type == PathComputationType.WATER; }
    @Override protected RenderShape getRenderShape(BlockState s) { return RenderShape.MODEL; }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState s) { return new FishingNet(p,s); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level l, BlockState s, BlockEntityType<T> t) {
        return l.isClientSide() ? null : createTickerHelper(t,ModBlockEntities.FISHING_NET,FishingNet::tick);
    }
}
