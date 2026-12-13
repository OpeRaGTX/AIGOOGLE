package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.path.FounderPathClient;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.client.screen.ContractBoardScreen;
import io.github.operagtx.hearthholm.network.Payloads.ContractAction;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.orders.KingdomGoal;
import io.github.operagtx.hearthholm.town.orders.KingdomOrders;
import io.github.operagtx.hearthholm.town.path.FounderPath;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** QST1: the kingdom task (shares, deadline, board tab) and the task of the day. */
final class WaveQST1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("QST1 FAIL " + msg);
        log("QST1 ok " + msg);
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount();
        return n;
    }

    private static boolean news(MinecraftServer s, String key) {
        return KingdomNews.get(s).recent().stream().anyMatch(r -> r.text().getContents() instanceof TranslatableContents t
                && t.getKey().equals("kingdom.hearthholm." + key));
    }

    private static int mailed(MinecraftServer s, UUID who, Item item) {
        return AuctionState.get(s).mail(who).stream().filter(x -> x.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final BlockPos[] board = new BlockPos[1];
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            if (!s.getPlayerList().isOp(p.nameAndId())) s.getPlayerList().op(p.nameAndId());
            var king = new FakePlayer(l, new GameProfile(UUID.randomUUID(), "King"));
            var helper = new FakePlayer(l, new GameProfile(UUID.randomUUID(), "Helper"));
            var market = new Auction(s);
            for (int i = 0; i < 20; i++) { p.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(p, 64); }
            check(StateTreasury.collect(s, p.getUUID(), 1000, "test"), "treasury funded");
            long t0 = StateTreasury.get(s).balance();

            check("err_item".equals(KingdomGoal.set(king, ItemStack.EMPTY, 100, 3, 600)), "empty hand");
            check("err_count".equals(KingdomGoal.set(king, new ItemStack(Items.OAK_PLANKS), 0, 3, 600)), "count 0");
            check("err_goal_treasury".equals(KingdomGoal.set(king, new ItemStack(Items.OAK_PLANKS), 100, 3, t0 + 1)), "pool over the treasury");
            check(KingdomGoal.set(king, new ItemStack(Items.OAK_PLANKS, 5), 100, 3, 600) == null, "task set");
            check("err_goal_busy".equals(KingdomGoal.set(king, new ItemStack(Items.STONE), 10, 3, 0)), "one task at a time");
            check(news(s, "goal.news_new"), "news: new task");
            var g = KingdomGoal.get(s);
            check(g.active() && g.target() == 100 && g.delivered() == 0, "active 0/100");

            p.getInventory().clearContent();
            check("err_no_goods".equals(KingdomGoal.contribute(p, false)), "nothing to hand in");
            p.getInventory().setItem(3, new ItemStack(Items.OAK_PLANKS, 40));
            p.getInventory().setItem(4, new ItemStack(Items.SPRUCE_PLANKS, 40));
            check(KingdomGoal.contribute(p, false) == null && g.delivered() == 40 && g.given(p.getUUID()) == 40, "40 from the inventory");
            check(count(p, Items.SPRUCE_PLANKS) == 40 && count(p, Items.OAK_PLANKS) == 0, "only the asked goods");
            check(mailed(s, king.getUUID(), Items.OAK_PLANKS) == 40, "goods go to the operator's mailbox");
            check((FounderPath.get(s).done(p.getUUID()) & 1 << FounderPath.GOAL) != 0, "path step 7 ticked");
            helper.getInventory().setItem(0, new ItemStack(Items.OAK_PLANKS, 20));
            check(KingdomGoal.contribute(helper, false) == null && g.delivered() == 60, "a helper adds 20");

            var st = town(s);
            var boxes = Storage.resolve(l, st.storagePositions());
            Storage.take(boxes, x -> x.is(Items.OAK_PLANKS), 100000);
            Storage.insert(boxes, new ItemStack(Items.OAK_PLANKS, 50));
            long pb = AuctionState.get(s).balance(p.getUUID()), hb = AuctionState.get(s).balance(helper.getUUID()), t1 = StateTreasury.get(s).balance(); // the path step already paid from the treasury
            check(KingdomGoal.contribute(p, true) == null, "from the warehouse");
            check(Storage.count(boxes, x -> x.is(Items.OAK_PLANKS)) == 10, "only the 40 still needed taken");
            check(!g.active() && news(s, "goal.news_done"), "target reached → closed, news");
            check(AuctionState.get(s).balance(p.getUUID()) == pb + 480 && AuctionState.get(s).balance(helper.getUUID()) == hb + 120
                    && StateTreasury.get(s).balance() == t1 - 600, "pool 600 shared 80/20: 480 and 120 (got " + (AuctionState.get(s).balance(p.getUUID()) - pb) + ", " + (AuctionState.get(s).balance(helper.getUUID()) - hb) + ", treasury " + (StateTreasury.get(s).balance() - t1) + ")");

            // the deadline pays the earned part
            check(KingdomGoal.set(king, new ItemStack(Items.COBBLESTONE), 100, 1, 300) == null, "second task");
            p.getInventory().setItem(5, new ItemStack(Items.COBBLESTONE, 30));
            check(KingdomGoal.contribute(p, false) == null, "30 handed in");
            var tag = KingdomGoal.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, KingdomGoal.get(s)).getOrThrow();
            var back = KingdomGoal.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
            check(back.active() && back.delivered() == 30 && back.given(p.getUUID()) == 30, "task survives a save");
            long pb2 = AuctionState.get(s).balance(p.getUUID());
            KingdomGoal.get(s).dueForTest(io.github.operagtx.hearthholm.town.orders.KingdomOrders.day(s) - 1);
            KingdomGoal.tick(s);
            check(!KingdomGoal.get(s).active() && news(s, "goal.news_over")
                    && AuctionState.get(s).balance(p.getUUID()) == pb2 + 90, "deadline: 30% of 300 = 90");

            // the board: a third task, handed in through the screen action, tab shown
            check(KingdomGoal.set(king, new ItemStack(Items.WHEAT), 500, 5, 250) == null, "third task");
            helper.getInventory().setItem(0, new ItemStack(Items.WHEAT, 64));
            KingdomGoal.contribute(helper, false);
            BlockPos pos = O.offset(8, 0, -5);
            pos = new BlockPos(pos.getX(), l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()), pos.getZ());
            board[0] = pos;
            p.teleportTo(l, pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, java.util.Set.of(), 180f, 15f, false);
            l.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            l.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.CONTRACT_BOARD));
            p.gameMode.useItemOn(p, l, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, .5, 0), Direction.UP, pos.below(), false));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            p.gameMode.useItemOn(p, l, ItemStack.EMPTY, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            p.getInventory().setItem(6, new ItemStack(Items.WHEAT, 48));
            KingdomOrders.handle(p, new ContractAction(ContractAction.GOAL_GIVE, 0, 0, 0, 0));
            check(KingdomGoal.get(s).delivered() == 112 && KingdomGoal.get(s).given(p.getUUID()) == 48, "hand in through the board");
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> ContractBoardScreen.tab(1));
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> check(mc.gui.screen() instanceof ContractBoardScreen && ContractBoardScreen.tab() == 1, "board shows the task tab"));
        ctx.takeScreenshot("hh_qst1_goal");
        ctx.runOnClient(mc -> { ContractBoardScreen.tab(0); mc.setScreenAndShow(null); });

        // the task of the day
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            var path = FounderPath.get(s);
            int kind = -1;
            for (int d = 0; d < 60 && kind != FounderPath.CONTRACT; d++) {
                FounderPath.dayOffset = d;
                kind = path.daily(s, p.getUUID());
            }
            check(kind == FounderPath.CONTRACT, "a day whose task is an order (offset " + FounderPath.dayOffset + ")");
            check(!path.dailyDone(p.getUUID()), "not done yet");
            FounderPath.done(p, FounderPath.CONTRACT);   // the path step "first order" pays from the treasury too: settle it before measuring the daily
            long t = StateTreasury.get(s).balance();
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
            p.gameMode.useItemOn(p, l, ItemStack.EMPTY, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(board[0]), Direction.UP, board[0], false));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT));
            KingdomOrders.handle(p, new ContractAction(ContractAction.CREATE, 0, 4, 8, 3));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            check(path.dailyDone(p.getUUID()) && StateTreasury.get(s).balance() == t - 20, "task of the day paid 20 marks");
            KingdomOrders.handle(p, new ContractAction(ContractAction.CREATE, 0, 4, 8, 3));
            check(StateTreasury.get(s).balance() == t - 20, "paid once a day");
            int other = -1;
            long base = FounderPath.dayOffset;
            for (long d = base + 1; d < base + 60; d++) {
                FounderPath.dayOffset = d;
                other = path.daily(s, p.getUUID());
                if (other == FounderPath.BUY) break;
            }
            check(other == FounderPath.BUY && !path.dailyDone(p.getUUID()), "a new day, a new task (buy)");
            long all = StateTreasury.get(s).balance();
            if (all > 0) StateTreasury.pay(s, p.getUUID(), all, "test");
            int iron = count(p, Items.IRON_INGOT);
            FounderPath.did(p, FounderPath.BUY);
            check(path.dailyDone(p.getUUID()) && count(p, Items.IRON_INGOT) == iron + 3, "empty treasury: 3 iron instead");
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> check(FounderPathClient.daily() == FounderPath.BUY && FounderPathClient.dailyDone(), "client knows today's task"));
        ctx.runOnClient(mc -> ChronicleScreen.open());
        ctx.waitForScreen(ChronicleScreen.class);
        ctx.runOnClient(mc -> { if (!((ChronicleScreen) mc.gui.screen()).pathShown()) ((ChronicleScreen) mc.gui.screen()).showPath(); });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_qst1_daily");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        FounderPath.dayOffset = 0;
    }
}
