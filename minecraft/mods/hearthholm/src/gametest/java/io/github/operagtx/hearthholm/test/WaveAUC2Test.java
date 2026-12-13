package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.client.screen.AuctionScreen;
import io.github.operagtx.hearthholm.menu.AuctionMenu;
import io.github.operagtx.hearthholm.network.Payloads.AuctionAction;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.*;
import io.github.operagtx.hearthholm.town.protect.Protection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;
import static io.github.operagtx.hearthholm.network.Payloads.AuctionAction.*;

final class WaveAUC2Test {
    private static BlockHitResult hit(BlockPos pos) {
        return new BlockHitResult(Vec3.atCenterOf(pos).add(0, .5, 0), Direction.UP, pos, false);
    }

    private static void check(boolean pass, String name) {
        if (!pass) throw new AssertionError("AUC2 FAIL " + name);
        log("AUC2 ok " + name);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        BlockPos table = O.offset(-110, 0, 0);
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var level = s.overworld();
            level.setChunkForced(table.getX() >> 4, table.getZ() >> 4, true);
            level.setBlock(table.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(table, Blocks.AIR.defaultBlockState(), 3);
            p.teleportTo(table.getX()+.5, table.getY(), table.getZ()+2.5);
            p.setGameMode(GameType.SURVIVAL);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.AUCTION_TABLE));
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND, hit(table.below()));
            check(level.getBlockState(table).is(ModBlocks.AUCTION_TABLE) && p.getMainHandItem().isEmpty(), "placement");
            var seller = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Seller"));
            seller.setPos(Vec3.atCenterOf(table).add(2,0,0));
            SettlementManager.get(s).create(seller.getUUID(), "Rival", level.dimension(), table.offset(3,0,0));
            check(Protection.land(level, p, table).role() == Protection.Role.STRANGER
                    && Protection.mayUse(level, p, table, level.getBlockState(table)), "public on foreign land");
            var sale = new AuctionMenu(7, seller.getInventory(), table);
            seller.containerMenu = sale;
            sale.getSlot(0).set(new ItemStack(Items.DIAMOND, 4));
            var action = new AuctionAction(7, LIST, 0, 99, 10);
            check(AuctionActions.handle(seller, action) && !sale.getSlot(0).hasItem()
                    && !AuctionActions.handle(seller, action), "take server slot exactly once");
            sale.getSlot(0).set(new ItemStack(Items.EMERALD, 2));
            seller.setPos(Vec3.atCenterOf(table).add(9,0,0));
            check(!AuctionActions.handle(seller, action) && sale.getSlot(0).hasItem(), "outside reach");
            seller.setPos(Vec3.atCenterOf(table).add(2,0,0));
            check(AuctionActions.handle(seller, action), "second lot");
            p.getInventory().setItem(1, new ItemStack(ModItems.HEARTH_MARK, 64));
            p.gameMode.useItemOn(p, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND, hit(table));
            check(p.containerMenu instanceof AuctionMenu, "open menu as stranger");
        });
        ctx.waitTicks(14);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof AuctionScreen, "market screen");
            var screen = (AuctionScreen) mc.gui.screen();
            ClientNet.send(new AuctionAction(screen.getMenu().containerId, DEPOSIT, 0, 64, 0));
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_auc2_market");
        ctx.runOnClient(mc -> {
            var screen = (AuctionScreen) mc.gui.screen();
            ClientNet.send(new AuctionAction(screen.getMenu().containerId, BUY, 1, 2, 1));
            screen.selectTab(3);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_auc2_account");
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var state = AuctionState.get(s);
            check(state.mail(p.getUUID()).getFirst().getCount() == 2 && state.balance(p.getUUID()) == 44,
                    "server price and quantity through packet");
            s.overworld().setBlock(table, Blocks.AIR.defaultBlockState(), 3);
            check(!AuctionActions.handle(p, new AuctionAction(p.containerMenu.containerId, BUY, 1, 1, 1))
                    && state.balance(p.getUUID()) == 44, "destroyed table");
            p.closeContainer();
        });
        log("AUC2 RESULT: fails=0");
    }
}
