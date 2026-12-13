package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.StateTreasuryScreen;
import io.github.operagtx.hearthholm.network.Payloads.TreasuryAction;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.*;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.UUID;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** TRS2: the operator / a treasurer takes treasury marks straight into the inventory. */
final class WaveTRS2Test {
    private static void check(boolean pass, String name) {
        if (!pass) throw new AssertionError("TRS2 FAIL " + name);
        log("TRS2 ok " + name);
    }

    private static int marks(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++)
            if (p.getInventory().getItem(i).is(ModItems.HEARTH_MARK)) n += p.getInventory().getItem(i).getCount();
        return n;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(s -> {
            var level = s.overworld();
            var op = player(s);
            if (!s.getPlayerList().isOp(op.nameAndId())) s.getPlayerList().op(op.nameAndId());
            var banker = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Banker"));
            var market = new Auction(s);
            for (int i = 0; i < 50; i++) {
                banker.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
                check(market.deposit(banker, 64), "deposit " + i);
            }
            check(StateTreasury.collect(s, banker.getUUID(), 3000, "deposit"), "fund");
            var t = StateTreasury.get(s);
            var a = AuctionState.get(s);
            op.getInventory().clearContent();
            long acc0 = a.balance(op.getUUID());
            check(StateTreasury.take(op, 100) && marks(op) == 100 && t.balance() == 2900 && a.balance(op.getUUID()) == acc0,
                    "operator takes 100 into the inventory, account untouched");
            check(t.entries().getFirst().reason().equals("take") && t.entries().getFirst().amount() == -100, "journal row");
            var user = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Thief"));
            check(!StateTreasury.take(user, 10) && t.balance() == 2900, "ordinary player denied");
            t.appoint(user.getUUID(), true);
            check(StateTreasury.take(user, 10) && marks(user) == 10 && t.balance() == 2890, "treasurer takes");
            t.appoint(user.getUUID(), false);
            check(!StateTreasury.take(op, StateTreasury.MAX_TAKE + 1) && !StateTreasury.take(op, 0) && t.balance() == 2890, "limits");

            // full inventory: the rest drops at the feet, nothing is lost
            for (int i = 0; i < op.getInventory().getContainerSize(); i++) op.getInventory().setItem(i, new ItemStack(Items.DIRT, 64));
            op.getInventory().setItem(0, ItemStack.EMPTY);
            check(StateTreasury.take(op, 100) && t.balance() == 2790, "take with a nearly full inventory");
            int dropped = level.getEntitiesOfClass(ItemEntity.class, op.getBoundingBox().inflate(4),
                    e -> e.getItem().is(ModItems.HEARTH_MARK)).stream().mapToInt(e -> e.getItem().getCount()).sum();
            check(marks(op) + dropped == 100, "overflow dropped " + dropped);
            op.getInventory().clearContent();

            // the screen path: place the block, take 7 through the payload
            var pos = O.offset(8, 0, -5);
            op.teleportTo(pos.getX() + .5, pos.getY(), pos.getZ() + 2.5);
            level.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            op.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.STATE_TREASURY));
            op.gameMode.useItemOn(op, level, op.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, .5, 0), Direction.UP, pos.below(), false));
            check(level.getBlockState(pos).is(ModBlocks.STATE_TREASURY), "treasury block");
            op.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            StateTreasury.handle(op, new TreasuryAction(TreasuryAction.TAKE, 7));
            check(marks(op) == 7 && t.balance() == 2783, "take through the screen");
            StateTreasury.handle(op, new TreasuryAction(TreasuryAction.WITHDRAW, 3));
            check(a.balance(op.getUUID()) == acc0 + 3 && t.balance() == 2780, "old transfer to the account still works");
            op.gameMode.useItemOn(op, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof StateTreasuryScreen, "treasury screen");
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_trs2_treasury");
        log("TRS2 RESULT: fails=0");
    }
}
