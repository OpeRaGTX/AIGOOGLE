package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.client.screen.ContractBoardScreen;
import io.github.operagtx.hearthholm.network.Payloads.ContractAction;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.Auction;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.orders.KingdomOrders;
import io.github.operagtx.hearthholm.town.war.War;
import net.minecraft.core.Direction;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import java.util.UUID;
import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** ORD1: the kingdom's order board - escrow, take, partial delivery, deadline, cancel, limits, save, the screen. */
final class WaveORD1Test {
    private static void check(boolean ok, String msg) {
        if (!ok) throw new AssertionError("ORD1 FAIL " + msg);
        log("ORD1 ok " + msg);
    }

    private static int mailed(AuctionState a, UUID who, net.minecraft.world.item.Item item) {
        return a.mail(who).stream().filter(x -> x.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    private static boolean news(MinecraftServer s, String key) {
        return KingdomNews.get(s).recent().stream().anyMatch(r -> r.text().getContents() instanceof TranslatableContents t
                && t.getKey().equals("kingdom.hearthholm." + key));
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        final UUID[] buyerId = new UUID[1];
        final long[] late = new long[3];   // contract id, honour before, customer balance before
        sp.getServer().runOnServer(s -> {
            var level = s.overworld();
            var p = player(s);
            if (!s.getPlayerList().isOp(p.nameAndId())) s.getPlayerList().op(p.nameAndId());
            var st = town(s);
            var buyer = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Merchant"));
            buyerId[0] = buyer.getUUID();
            var market = new Auction(s);
            for (int i = 0; i < 5; i++) {
                buyer.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
                check(market.deposit(buyer, 64), "fund " + i);
            }
            var a = AuctionState.get(s);
            long b0 = a.balance(buyer.getUUID());

            // validation
            check("err_item".equals(KingdomOrders.create(buyer, new ItemStack(ModItems.HEARTH_MARK), 5, 10, 2)), "marks are not goods");
            check("err_item".equals(KingdomOrders.create(buyer, ItemStack.EMPTY, 5, 10, 2)), "empty hand");
            check("err_count".equals(KingdomOrders.create(buyer, new ItemStack(Items.OAK_LOG), 0, 10, 2)), "amount 0");
            check("err_days".equals(KingdomOrders.create(buyer, new ItemStack(Items.OAK_LOG), 5, 10, 15)), "15 days");
            check("err_money".equals(KingdomOrders.create(buyer, new ItemStack(Items.OAK_LOG), 5, b0 + 1, 2)), "not enough marks");

            // post: the payment is frozen
            check(KingdomOrders.create(buyer, new ItemStack(Items.OAK_LOG, 3), 20, 100, 2) == null, "contract posted");
            var o = KingdomOrders.get(s);
            var c = o.all().getLast();
            check(c.state() == KingdomOrders.OPEN && c.wanted() == 20 && c.proto().getCount() == 1, "open contract");
            check(a.balance(buyer.getUUID()) == b0 - 100 && a.frozen(buyer.getUUID()) == 100, "escrow frozen");
            check(news(s, "contract_new"), "news: new contract");
            check("err_town".equals(KingdomOrders.take(buyer, c.id())), "a player without a town cannot take");
            check("err_not_yours".equals(KingdomOrders.deliver(p, c.id(), false)) || "err_gone".equals(KingdomOrders.deliver(p, c.id(), false)),
                    "no delivery before taking");

            // take and deliver in parts
            check(KingdomOrders.take(p, c.id()) == null, "town takes it");
            c = o.byId(c.id());
            check(c.state() == KingdomOrders.TAKEN && c.executor().orElseThrow().equals(st.id)
                    && c.due() == KingdomOrders.day(s) + 2, "taken by the town, due in 2 days");
            check("err_gone".equals(KingdomOrders.take(p, c.id())), "cannot take twice");
            p.getInventory().clearContent();
            check("err_no_goods".equals(KingdomOrders.deliver(p, c.id(), false)), "nothing to deliver");
            p.getInventory().setItem(3, new ItemStack(Items.OAK_LOG, 8));
            p.getInventory().setItem(4, new ItemStack(Items.BIRCH_LOG, 8));
            long p0 = a.balance(p.getUUID());
            check(KingdomOrders.deliver(p, c.id(), false) == null, "deliver from inventory");
            c = o.byId(c.id());
            check(c.delivered() == 8 && c.paid() == 40 && a.balance(p.getUUID()) == p0 + 40, "8 delivered, 40 paid");
            check(p.getInventory().getItem(3).isEmpty() && p.getInventory().getItem(4).getCount() == 8, "only the right goods taken");
            check(mailed(a, buyer.getUUID(), Items.OAK_LOG) == 8 && a.frozen(buyer.getUUID()) == 60, "goods in the mailbox, escrow 60");

            var boxes = Storage.resolve(level, st.storagePositions());
            check(!boxes.isEmpty(), "warehouse");
            Storage.take(boxes, x -> x.is(Items.OAK_LOG), 100000);
            Storage.insert(boxes, new ItemStack(Items.OAK_LOG, 30));
            check(KingdomOrders.deliver(p, c.id(), true) == null, "deliver from warehouse");
            c = o.byId(c.id());
            check(c.state() == KingdomOrders.DONE && c.delivered() == 20 && c.paid() == 100, "contract done");
            check(Storage.count(boxes, x -> x.is(Items.OAK_LOG)) == 18, "12 taken from the warehouse");
            check(mailed(a, buyer.getUUID(), Items.OAK_LOG) == 20 && a.frozen(buyer.getUUID()) == 0
                    && a.balance(p.getUUID()) == p0 + 100, "all paid, all delivered");
            check("err_gone".equals(KingdomOrders.deliver(p, c.id(), true)), "no delivery after done");
            check(news(s, "contract_done"), "news: done");

            // a second one goes late
            check(KingdomOrders.create(buyer, new ItemStack(Items.COBBLESTONE), 10, 50, 1) == null, "late contract posted");
            var d = o.all().getLast();
            check(KingdomOrders.take(p, d.id()) == null, "late contract taken");
            p.getInventory().setItem(5, new ItemStack(Items.COBBLESTONE, 5));
            check(KingdomOrders.deliver(p, d.id(), false) == null && o.byId(d.id()).paid() == 25, "half delivered");
            late[0] = d.id();
            late[1] = War.honor(s, st.id);
            late[2] = a.balance(buyer.getUUID());

            // cancel and the limit
            check(KingdomOrders.create(buyer, new ItemStack(Items.WHEAT), 4, 10, 3) == null, "third posted");
            var e = o.all().getLast();
            check("err_not_yours".equals(KingdomOrders.cancel(new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Other")), e.id())),
                    "stranger cannot cancel");
            check(KingdomOrders.cancel(buyer, e.id()) == null && o.byId(e.id()).state() == KingdomOrders.CANCELLED
                    && a.frozen(buyer.getUUID()) == 25, "cancelled, escrow back");
            for (int i = 0; i < 4; i++) check(KingdomOrders.create(buyer, new ItemStack(Items.WHEAT), 1, 1, 3) == null, "fill " + i);
            check("err_limit".equals(KingdomOrders.create(buyer, new ItemStack(Items.WHEAT), 1, 1, 3)), "5 open per customer");

            // save
            var ops = s.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var tag = KingdomOrders.CODEC.encodeStart(ops, o).getOrThrow();
            var back = KingdomOrders.CODEC.parse(ops, tag).getOrThrow();
            check(back.all().size() == o.all().size() && back.byId(d.id()).delivered() == 5
                    && back.byId(d.id()).executor().equals(o.byId(d.id()).executor()) && back.byId(d.id()).executor().isPresent() && back.byId(c.id()).proto().is(Items.OAK_LOG), "saved");

            // the board block and the screen path
            var pos = O.offset(8, 0, -5);
            p.teleportTo(level, pos.getX() + .5, pos.getY(), pos.getZ() + 2.5, java.util.Set.of(), 180f, 15f, false);
            level.setBlock(pos.below(), Blocks.OAK_PLANKS.defaultBlockState(), 3);
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.CONTRACT_BOARD));
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos.below()).add(0, .5, 0), Direction.UP, pos.below(), false));
            check(level.getBlockState(pos).is(ModBlocks.CONTRACT_BOARD), "operator places the board");
            var plain = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "Plain"));
            check(ModBlocks.CONTRACT_BOARD.getStateForPlacement(new net.minecraft.world.item.context.BlockPlaceContext(plain,
                    InteractionHand.MAIN_HAND, new ItemStack(ModBlocks.CONTRACT_BOARD),
                    new BlockHitResult(Vec3.atCenterOf(pos.east(3)), Direction.UP, pos.east(3).below(), false))) == null,
                    "a player cannot place it");
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 1));
            int before = o.all().size();
            KingdomOrders.handle(p, new ContractAction(ContractAction.CREATE, 0, 32, 64, 3));
            check(o.all().size() == before, "no action without opening the board");
            p.gameMode.useItemOn(p, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
            p.getInventory().setItem(8, new ItemStack(ModItems.HEARTH_MARK, 64));
            market.deposit(p, 64);
            KingdomOrders.handle(p, new ContractAction(ContractAction.CREATE, 0, 32, 64, 3));
            check(o.all().size() == before + 1 && o.all().getLast().proto().is(Items.IRON_INGOT), "contract through the screen");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            KingdomOrders.handle(p, new ContractAction(ContractAction.VIEW, 0, 0, 0, 0));
        });
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            check(mc.gui.screen() instanceof ContractBoardScreen, "board screen");
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_ord1_board");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));

        // the deadline passes
        sp.getServer().runCommand("time add 48000");
        ctx.waitTicks(220);
        sp.getServer().runOnServer(s -> {
            var o = KingdomOrders.get(s);
            KingdomOrders.tick(s);
            var d = o.byId(late[0]);
            var a = AuctionState.get(s);
            check(d.state() == KingdomOrders.FAILED, "late contract failed");
            check(War.honor(s, town(s).id) == Math.max(0, late[1] + KingdomOrders.HONOR_FAIL), "town loses honour");
            check(news(s, "contract_failed"), "news: failed");
            check("err_gone".equals(KingdomOrders.deliver(player(s), d.id(), false)), "no delivery after failure");
            for (var c : o.all()) if (c.state() == KingdomOrders.OPEN) KingdomOrders.cancel(player(s), c.id());   // operator clears
            check(a.frozen(buyerId[0]) == 0, "nothing left frozen");
            check(a.balance(buyerId[0]) == late[2] + 25, "unpaid part back to the customer");
        });
        log("ORD1 RESULT: fails=0");
    }
}
