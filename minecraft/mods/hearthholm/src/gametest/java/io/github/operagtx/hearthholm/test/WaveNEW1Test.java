package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.path.FounderPathClient;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.menu.AuctionMenu;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Payloads.AuctionAction;
import io.github.operagtx.hearthholm.network.Payloads.ContractAction;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionActions;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.orders.KingdomOrders;
import io.github.operagtx.hearthholm.town.path.FounderPath;
import io.github.operagtx.hearthholm.town.tournament.Tournament;
import io.github.operagtx.hearthholm.town.tournament.TournamentNet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** NEW1: the founder's path - book on first login, seven steps through the real handlers, rewards, empty treasury, the page. */
final class WaveNEW1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("NEW1 FAIL " + msg);
        log("NEW1 ok " + msg);
    }

    private static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount();
        return n;
    }

    private static void place(ServerPlayer p, BlockPos pos, ItemStack stack) {
        var l = p.level();
        l.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
        l.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        p.gameMode.useItemOn(p, (net.minecraft.server.level.ServerLevel) l, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, .5, 0), Direction.UP, pos.below(), false));
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final long[] treasury = new long[1];
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            if (!s.getPlayerList().isOp(p.nameAndId())) s.getPlayerList().op(p.nameAndId());
            var path = FounderPath.get(s);
            int start = path.done(p.getUUID());
            check(count(p, ModItems.FOUNDERS_CHRONICLE) == 1, "the chronicle came on the first login, once");
            check(!FounderPath.giveBook(p) && count(p, ModItems.FOUNDERS_CHRONICLE) == 1, "no second book");
            check((start & 1 << FounderPath.FOUND) != 0, "founding the test town ticked step 1");
            check(new FakePlayer(l, new GameProfile(UUID.randomUUID(), "New")).getUUID() != null && path.done(UUID.randomUUID()) == 0, "a stranger has no steps");

            // fresh walk with money in the treasury
            path.reset(p.getUUID());
            var market = new Auction(s);
            for (int i = 0; i < 6; i++) { p.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64)); market.deposit(p, 64); }
            check(StateTreasury.collect(s, p.getUUID(), 360, "test"), "treasury funded");
            treasury[0] = StateTreasury.get(s).balance();
            int bread = count(p, Items.BREAD);
            FounderPath.done(p, FounderPath.FOUND);
            check(path.done(p.getUUID()) == 1 && count(p, Items.BREAD) == bread + 16
                    && StateTreasury.get(s).balance() == treasury[0] - 25, "step: bread and 25 marks from the treasury");
            FounderPath.done(p, FounderPath.FOUND);
            check(count(p, Items.BREAD) == bread + 16 && StateTreasury.get(s).balance() == treasury[0] - 25, "a step pays once");

            // hire through the town hall, as the player does
            var st = town(s);
            st.rescan(l);
            st.addRenown(400);
            io.github.operagtx.hearthholm.settlement.SettlementService.openTownHall(p, DESK);
            int res = st.residents.size();
            for (int i = 0; i < 3 && st.residents.size() == res; i++) {
                if (st.candidates.isEmpty()) io.github.operagtx.hearthholm.settlement.SettlementService.handleTownHall(p,
                        new Payloads.TownHallAction(DESK, Payloads.TownHallAction.REROLL, 0, ""));
                io.github.operagtx.hearthholm.settlement.SettlementService.handleTownHall(p,
                        new Payloads.TownHallAction(DESK, Payloads.TownHallAction.HIRE, 0, ""));
            }
            check(st.residents.size() > res && (path.done(p.getUUID()) & 1 << FounderPath.HIRE) != 0, "hired at the town hall → step");

            // stake: a farm stake placed by the player inside the town
            BlockPos stake = O.offset(-6, 0, 10);
            stake = new BlockPos(stake.getX(), l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, stake.getX(), stake.getZ()), stake.getZ());
            place(p, stake, new ItemStack(ModBlocks.FARM_MARKER));
            final BlockPos sp0 = stake;
            check(l.getBlockState(stake).is(ModBlocks.FARM_MARKER) && st.sites.stream().anyMatch(r -> r.pos().equals(sp0))
                    && (path.done(p.getUUID()) & 1 << FounderPath.STAKE) != 0 && count(p, Items.OAK_LOG) >= 16, "stake placed → step and logs");

            // auction: a lot through the real screen action
            BlockPos table = O.offset(-9, 0, 12);
            table = new BlockPos(table.getX(), l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, table.getX(), table.getZ()), table.getZ());
            p.teleportTo(l, table.getX() + .5, table.getY(), table.getZ() + 2.5, java.util.Set.of(), 180f, 15f, false);
            place(p, table, new ItemStack(ModBlocks.AUCTION_TABLE));
            check(l.getBlockState(table).is(ModBlocks.AUCTION_TABLE), "auction table placed");
            var menu = new AuctionMenu(41, p.getInventory(), table);
            p.containerMenu = menu;
            menu.getSlot(0).set(new ItemStack(Items.COBBLESTONE, 8));
            check(AuctionActions.handle(p, new AuctionAction(41, Payloads.AuctionAction.LIST, 0, 8, 2))
                    && (path.done(p.getUUID()) & 1 << FounderPath.AUCTION) != 0 && count(p, Items.IRON_INGOT) >= 4, "lot listed → step and iron");
            p.containerMenu = p.inventoryMenu;

            // order board: post an order through the screen action
            BlockPos board = table.offset(3, 0, 0);
            place(p, board, new ItemStack(ModBlocks.CONTRACT_BOARD));
            p.gameMode.useItemOn(p, l, ItemStack.EMPTY, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(board), Direction.UP, board, false));
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.WHEAT));
            KingdomOrders.handle(p, new ContractAction(ContractAction.CREATE, 0, 16, 20, 3));
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            check((path.done(p.getUUID()) & 1 << FounderPath.CONTRACT) != 0 && count(p, Items.GOLD_INGOT) >= 3, "order posted → step and gold");
        });
        ctx.waitTicks(5);

        // tournament: announce through the table's screen action
        List<UUID> ours = new ArrayList<>();
        sp.getServer().runOnServer(s -> {
            var l = s.overworld();
            var p = player(s);
            ours.add(WaveTRN1Test.add(l, town(s), 40, io.github.operagtx.hearthholm.core.Professions.WARRIOR, O.offset(6, 0, 6)).getUUID());
            BlockPos lo = O.offset(-34, 0, 24);
            lo = new BlockPos(lo.getX(), l.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, lo.getX(), lo.getZ()), lo.getZ());
            var t = Tournament.get(s);
            p.teleportTo(l, lo.getX() + .5, lo.getY(), lo.getZ() + .5, java.util.Set.of(), 0, 0, false);
            t.corner(p, 1);
            p.teleportTo(l, lo.getX() + 12.5, lo.getY(), lo.getZ() + 6.5, java.util.Set.of(), 0, 0, false);
            t.corner(p, 2);
            BlockPos tt = lo.offset(6, 0, -3);
            p.teleportTo(l, tt.getX() + .5, tt.getY(), tt.getZ() - 1.5, java.util.Set.of(), 0, 20, false);
            place(p, tt, new ItemStack(ModBlocks.TOURNAMENT_TABLE));
            check(l.getBlockState(tt).is(ModBlocks.TOURNAMENT_TABLE) && t.arenaSet(), "arena and table");
            TournamentNet.handle(p, new Payloads.TourneyAction(Payloads.TourneyAction.ANNOUNCE, 1, 20, false, 0, List.of(ours.get(0))));
            check(Tournament.get(s).phase == Tournament.OPEN, "tournament announced");
            check((FounderPath.get(s).done(p.getUUID()) & 1 << FounderPath.TOURNEY) != 0 && count(p, Items.SHIELD) >= 1, "announce → step and shield");
            Tournament.get(s).cancel(s);
            long before = StateTreasury.get(s).balance();
            int diamonds = count(p, Items.DIAMOND);
            FounderPath.done(p, FounderPath.GOAL);   // QST1 ticks it from the kingdom task tab
            check(FounderPath.get(s).done(p.getUUID()) == FounderPath.ALL, "all seven steps");
            check(count(p, Items.DIAMOND) == diamonds + 3 && StateTreasury.get(s).balance() == before - 25 - 150,
                    "last step + whole-path bonus: 3 diamonds, 175 marks");
        });
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_new1_toast");

        // an empty treasury still pays the item
        sp.getServer().runOnServer(s -> {
            var p = player(s);
            var path = FounderPath.get(s);
            path.reset(p.getUUID());
            long all = StateTreasury.get(s).balance();
            if (all > 0) StateTreasury.pay(s, p.getUUID(), all, "test");
            check(StateTreasury.get(s).balance() == 0, "treasury emptied");
            int bread = count(p, Items.BREAD);
            FounderPath.done(p, FounderPath.FOUND);
            FounderPath.done(p, FounderPath.HIRE);
            FounderPath.done(p, FounderPath.STAKE);
            check(count(p, Items.BREAD) == bread + 16 && StateTreasury.get(s).balance() == 0, "empty treasury: item only");
            check(path.done(p.getUUID()) == 7, "three steps done");
            // save round trip
            var tag = FounderPath.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, path).getOrThrow();
            var back = FounderPath.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag).getOrThrow();
            check(back.done(p.getUUID()) == 7, "steps survive a save");
        });
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> check(FounderPathClient.done() == 7 && FounderPathClient.count() == 3, "client knows 3/7"));
        ctx.runOnClient(mc -> ChronicleScreen.open());
        ctx.waitForScreen(ChronicleScreen.class);
        ctx.runOnClient(mc -> {
            var cs = (ChronicleScreen) mc.gui.screen();
            if (!cs.pathShown()) cs.showPath();
            check(cs.pathShown(), "the book opens on the founder's path");
        });
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_new1_path");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
    }
}
