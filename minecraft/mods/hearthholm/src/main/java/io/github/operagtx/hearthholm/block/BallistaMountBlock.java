package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.entity.vehicle.Ballistas;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;

/**
 * Wave W3: the ballista mount on top of a ballista tower - a heavy wooden turntable. The builder pays one ballista for it
 * (see {@code Blueprint.cost}); when the mount is set, the ballista appears on it. A ballista standing on a mount may aim
 * steeply down ({@link BallistaEntity#MOUNT_MAX_PITCH}), so the tower sees the foes at its foot. If the ballista is
 * destroyed the mount stays: an archer brings a new one from the warehouse, or the player sets one by hand.
 */
public class BallistaMountBlock extends Block {
    public BallistaMountBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide() && !oldState.is(this)) level.scheduleTick(pos, this, 2);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (ballistaOn(level, pos) == null && level.getBlockState(pos.above()).isAir()) Ballistas.install(level, pos.above(), 180f);
    }

    /** The ballista standing on the mount at {@code pos}, or null. */
    public static @Nullable BallistaEntity ballistaOn(Level level, BlockPos pos) {
        for (BallistaEntity b : level.getEntitiesOfClass(BallistaEntity.class, new AABB(pos.above()).inflate(0.4, 0.5, 0.4), BallistaEntity::isAlive))
            return b;
        return null;
    }
}
