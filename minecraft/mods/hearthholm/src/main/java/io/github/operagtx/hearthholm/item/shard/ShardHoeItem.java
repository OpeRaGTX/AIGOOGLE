package io.github.operagtx.hearthholm.item.shard;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Shard Hoe: right-click tills a 3x3 area using the vanilla till rule for each block;
 * left-clicking mature crops harvests and replants via {@link ShardToolAbilities}.
 */
public class ShardHoeItem extends ShardGearItem {
    public ShardHoeItem(Properties properties) {
        super(properties, "item.hearthholm.shard_hoe.desc");
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Level level = context.getLevel();
        BlockPos center = context.getClickedPos();
        InteractionResult base = super.useOn(context);
        if (!level.isClientSide() && context.getPlayer() != null && base.consumesAction()
                && context.getClickedFace() != Direction.DOWN) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (context.getItemInHand().isEmpty()) return base;
                    BlockPos target = center.offset(dx, 0, dz);
                    BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(target), Direction.UP, target, false);
                    UseOnContext next = new UseOnContext(level, context.getPlayer(), context.getHand(), context.getItemInHand(), hit);
                    super.useOn(next);
                }
            }
        }
        return base;
    }
}
