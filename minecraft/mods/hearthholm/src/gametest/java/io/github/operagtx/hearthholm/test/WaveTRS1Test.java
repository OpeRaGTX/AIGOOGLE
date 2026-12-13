package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.StateTreasuryScreen;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.*;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.NbtOps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

final class WaveTRS1Test {
    private static void check(boolean pass, String name) {
        if (!pass) throw new AssertionError("TRS1 FAIL " + name);
        log("TRS1 ok " + name);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(s -> {
            var level = s.overworld();
            var op = player(s);
            boolean alreadyOp = s.getPlayerList().isOp(op.nameAndId());
            if (!alreadyOp) s.getPlayerList().op(op.nameAndId());
            check(net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(op.permissions()), "operator permissions");
            var user = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Trader"));
            var seller = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Merchant"));
            var market = new Auction(s);
            var t = StateTreasury.get(s);
            var a = AuctionState.get(s);
            user.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
            check(market.deposit(user, 64) && market.list(seller, new ItemStack(Items.DIAMOND), 60)
                    && market.buy(user, 1, 1), "trade");
            check(t.balance() == 3 && t.incomeToday() == 3 && t.incomeSeason() == 3 && t.tax() == 3
                    && t.turnover() == 60 && a.taxPool() == 0 && StateTreasury.get(s).balance() == 3, "tax exactly once");
            check(!StateTreasury.transfer(user, false, 1) && !StateTreasury.transfer(user, true, 1)
                    && t.balance() == 3, "ordinary player denied");
            check(StateTreasury.transfer(op, false, 1) && a.balance(op.getUUID()) == 1, "operator payment");
            t.appoint(user.getUUID(), true);
            check(StateTreasury.transfer(user, false, 2) && a.balance(user.getUUID()) == 6
                    && t.balance() == 0 && !StateTreasury.transfer(user, false, 1), "treasurer and overdraft");
            check(StateTreasury.transfer(user, true, 4) && t.balance() == 4 && t.incomeToday() == 7, "deposit");
            var pos = O.offset(8,0,-5);
            op.teleportTo(pos.getX()+.5, pos.getY(), pos.getZ()+2.5);
            for (int i = 0; i < 2; i++) {
                var at = pos.offset(i,0,0);
                level.setBlock(at.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
                level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
                op.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.STATE_TREASURY));
                op.gameMode.useItemOn(op,level,op.getMainHandItem(),InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(at.below()).add(0,.5,0),Direction.UP,at.below(),false));
            }
            check(level.getBlockState(pos).is(ModBlocks.STATE_TREASURY)
                    && !level.getBlockState(pos.offset(1,0,0)).is(ModBlocks.STATE_TREASURY)
                    && GlobalPos.of(level.dimension(), pos).equals(t.block()), "unique block");
            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var copy = StateTreasury.CODEC.parse(ops, StateTreasury.CODEC.encodeStart(ops,t).getOrThrow()).getOrThrow();
            check(copy.block().equals(t.block()) && copy.balance() == 4 && copy.authorized(user)
                    && copy.incomeSeason() == 7 && copy.tax() == 3 && copy.turnover() == 60, "codec round trip");
            t.appoint(user.getUUID(), false);
            check(!StateTreasury.transfer(user,false,1), "revocation");
            op.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            op.gameMode.useItemOn(op,level,ItemStack.EMPTY,InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos),Direction.UP,pos,false));
            if (!alreadyOp) s.getPlayerList().deop(op.nameAndId());
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof StateTreasuryScreen, "treasury screen");
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_trs1_treasury");
        log("TRS1 RESULT: fails=0");
    }
}
