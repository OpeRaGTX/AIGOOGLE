package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Storage Tag (Ярлык склада):
 * Used to assign a sorting role to chests, barrels, and storage containers in the settlement.
 * Right-clicking a container opens the Chest Role selection screen.
 */
public class StorageTagItem extends Item {
    public StorageTagItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;

        if (level.getBlockEntity(pos) instanceof Container) {
            Settlement s = SettlementService.manager((ServerLevel) level).at(level.dimension(), pos);
            if (s != null) {
                String role = s.chestRole(pos);
                ServerPlayNetworking.send(sp, new Payloads.OpenChestRole(pos, role));
                return InteractionResult.SUCCESS;
            }
        }
        return InteractionResult.PASS;
    }
}
