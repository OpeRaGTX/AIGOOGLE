package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.settlement.SettlementService;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

/**
 * Construction Hammer (Молот стройки):
 * - Shift + Right-Click: opens the Construction Menu (Blueprints picker + Build Queue of up to 3 buildings).
 * - Right-Click (after selecting a blueprint):
 *     1st click locks the 3D ghost preview in place so it can be nudged +/- 1 block with Arrow keys (and rotated with R).
 *     2nd click confirms placement and adds the building to the settlement's Build Queue!
 */
public class ConstructionHammerItem extends Item {
    /** Client hook wired by HearthholmClient -> HammerPlacement.onRightClick(). */
    public static Runnable CLIENT_RIGHT_CLICK = () -> {};

    public ConstructionHammerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        return handleUse(ctx.getLevel(), player);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        return handleUse(level, player);
    }

    private InteractionResult handleUse(Level level, Player player) {
        if (player.isShiftKeyDown()) {
            if (!level.isClientSide() && player instanceof ServerPlayer sp) {
                SettlementService.openConstructionMenu(sp, false, null);
            }
            return InteractionResult.SUCCESS;
        }
        if (level.isClientSide()) {
            CLIENT_RIGHT_CLICK.run();
        }
        return InteractionResult.SUCCESS;
    }
}
