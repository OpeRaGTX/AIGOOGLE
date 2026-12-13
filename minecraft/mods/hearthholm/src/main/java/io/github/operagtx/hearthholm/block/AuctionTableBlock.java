package io.github.operagtx.hearthholm.block;

import io.github.operagtx.hearthholm.menu.AuctionMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.network.chat.Component;

public final class AuctionTableBlock extends HorizontalBlock {
    public AuctionTableBlock(Properties properties) {
        super(properties, Block.box(0, 0, 0, 16, 14, 16));
    }

    @Override protected boolean isPathfindable(BlockState state, PathComputationType type) { return false; }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer p) {
            p.openMenu(new SimpleMenuProvider((id, inv, user) -> new AuctionMenu(id, inv, pos),
                    Component.translatable("block.hearthholm.auction_table")), buf -> buf.writeBlockPos(pos));
        }
        return InteractionResult.SUCCESS;
    }
}
