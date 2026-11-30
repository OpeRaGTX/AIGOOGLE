package io.github.operagtx.hearthholm.item.shard;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Shard Shovel: right-clicking grass or dirt creates a 3x1 dirt path across the player's view direction
 * using the vanilla path rule for each block; sneaking 3x3 digging is handled by {@link ShardToolAbilities}.
 */
public class ShardShovelItem extends ShardGearItem {
    public ShardShovelItem(Properties properties) {
        super(properties, "item.hearthholm.shard_shovel.desc");
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos center = context.getClickedPos();
        InteractionResult base = super.useOn(context);
        if (!level.isClientSide() && context.getPlayer() != null && base.consumesAction()
                && level.getBlockState(center).is(Blocks.DIRT_PATH)) {
            Direction across = context.getHorizontalDirection().getClockWise();
            for (int delta : new int[]{-1, 1}) {
                if (context.getItemInHand().isEmpty()) break;
                BlockPos sidePos = center.relative(across, delta);
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(sidePos), context.getClickedFace(), sidePos, false);
                UseOnContext sideCtx = new UseOnContext(level, context.getPlayer(), context.getHand(), context.getItemInHand(), hit);
                super.useOn(sideCtx);
            }
        }
        return base;
    }
}
