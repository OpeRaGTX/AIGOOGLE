package io.github.operagtx.hearthholm.skills;

import net.minecraft.world.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.HitResult;

public final class FishingNetItem extends BlockItem {
    public FishingNetItem(Block block, Properties settings) { super(block,settings); }
    @Override public InteractionResult use(Level level, Player player, InteractionHand hand) {
        var hit = getPlayerPOVHitResult(level,player,ClipContext.Fluid.SOURCE_ONLY);
        if (hit.getType() != HitResult.Type.BLOCK || !FishingNetBlock.site(level,hit.getBlockPos())) return InteractionResult.PASS;
        return place(new BlockPlaceContext(player,hand,player.getItemInHand(hand),hit));
    }
}
