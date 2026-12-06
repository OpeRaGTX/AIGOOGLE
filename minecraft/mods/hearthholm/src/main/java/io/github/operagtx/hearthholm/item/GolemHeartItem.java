package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.entity.golem.GolemKind;
import io.github.operagtx.hearthholm.entity.golem.Golems;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * Q1: a golem heart. Used on the ground it raises its golem on the clicked spot: the stone heart gives the player's own
 * pet golem (used on a miner it still gives the miner's golem, see SettlementService); the other hearts raise a town
 * golem and work only inside a town the player may manage.
 */
public class GolemHeartItem extends Item {
    private final GolemKind kind;

    public GolemHeartItem(GolemKind kind, Properties props) {
        super(props);
        this.kind = kind;
    }

    public GolemKind kind() { return kind; }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getLevel().isClientSide()) return InteractionResult.SUCCESS;
        if (!(ctx.getPlayer() instanceof ServerPlayer p)) return InteractionResult.PASS;
        BlockPos at = ctx.getLevel().getBlockState(ctx.getClickedPos()).canBeReplaced() ? ctx.getClickedPos() : ctx.getClickedPos().relative(ctx.getClickedFace());
        Golems.raise(p, kind, at, ctx.getItemInHand());
        return InteractionResult.SUCCESS;
    }
}
