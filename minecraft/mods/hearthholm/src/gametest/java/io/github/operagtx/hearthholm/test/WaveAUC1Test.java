package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.auction.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.neoforge.common.util.FakePlayer;

import java.util.List;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

final class WaveAUC1Test {
    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("AUC1 FAIL " + what);
        log("AUC1 ok " + what);
    }

    private static long total(AuctionState s, List<ServerPlayer> players, StateTreasury treasury) {
        long marks = s.taxPool() + treasury.balance();
        for (var p : players) {
            marks += s.balance(p.getUUID()) + s.frozen(p.getUUID());
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                ItemStack stack = p.getInventory().getItem(i);
                if (stack.getItem() == ModItems.HEARTH_MARK) marks += stack.getCount();
            }
        }
        return marks;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(server -> {
            var seller = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "Merchant"));
            var buyer = new FakePlayer(server.overworld(), new GameProfile(UUID.randomUUID(), "Bidder"));
            var real = player(server);
            List<ServerPlayer> players = List.of(seller, buyer, real);
            UUID a = seller.getUUID(), b = buyer.getUUID();
            Auction auction = new Auction(server);
            AuctionState s = AuctionState.get(server);
            ItemStack named = new ItemStack(ModItems.HEARTH_MARK);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Test"));
            buyer.getInventory().setItem(0, named);
            for (int i = 1; i <= 5; i++) buyer.getInventory().setItem(i, new ItemStack(ModItems.HEARTH_MARK, 64));
            real.getInventory().setItem(0, new ItemStack(ModItems.HEARTH_MARK, 64));
            var treasury = StateTreasury.get(server);
            long initial = total(s, players, treasury);
            check(!auction.deposit(buyer, 321) && auction.deposit(buyer, 320) && !named.isEmpty()
                    && auction.deposit(real, 64), "only clean marks");
            check(total(s, players, treasury) == initial && !auction.withdraw(buyer, -1), "deposit conservation");
            var diamonds = new ItemStack(Items.DIAMOND, 5);
            var key = new AuctionKey(diamonds);
            check(auction.list(seller, diamonds, 10) && diamonds.isEmpty(), "server takes stack");
            check(!auction.buy(buyer, 1, 6) && !auction.buy(seller, 1, 1) && !auction.cancelLot(buyer, 1),
                    "oversize, self trade and foreign cancellation rejected");
            check(auction.buy(buyer, 1, 2) && s.balance(b) == 300 && s.balance(a) == 19
                    && treasury.tax() == 1 && s.taxPool() == 0 && s.mail(b).getFirst().getCount() == 2, "partial purchase, tax, mailbox");
            check(total(s, players, treasury) == initial, "purchase conservation");
            check(auction.order(buyer, new ItemStack(Items.DIAMOND), 5, 12)
                    && s.balance(b) == 246 && s.frozen(b) == 24 && s.lotCount() == 0,
                    "crossing order returns price improvement");
            check(auction.list(seller, new ItemStack(Items.DIAMOND), 9) && s.frozen(b) == 12
                    && treasury.tax() == 4 && s.taxPool() == 0 && s.balance(a) == 58, "partial bid execution rounds up tax");
            check(!auction.cancelOrder(seller, 2) && auction.cancelOrder(buyer, 2)
                    && !auction.cancelOrder(buyer, 2) && s.frozen(b) == 0 && s.balance(b) == 258, "release once");
            check(auction.stats(key).recent().size() == 3 && Math.abs(auction.stats(key).average() - 62.0/6) < 1e-8,
                    "weighted trade history");
            check(auction.order(real, new ItemStack(Items.DIAMOND), 2, 15)
                    && auction.order(buyer, new ItemStack(Items.DIAMOND), 2, 17)
                    && auction.list(seller, new ItemStack(Items.DIAMOND, 3), 14)
                    && s.frozen(b) == 0 && s.frozen(real.getUUID()) == 15 && auction.stats(key).bid() == 15,
                    "highest bid first");
            check(auction.cancelOrder(real, 3) && auction.withdraw(seller, 20) && Auction.marks(seller.getInventory()) == 20
                    && total(s, players, treasury) == initial, "withdrawal conservation");
            for (int i = 1; i < Inventory.INVENTORY_SIZE; i++)
                buyer.getInventory().setItem(i, new ItemStack(Items.EMERALD, 64));
            auction.claim(buyer);
            check(s.mail(b).stream().mapToInt(ItemStack::getCount).sum() == 8, "full inventory retains goods");
            buyer.getInventory().setItem(1, ItemStack.EMPTY);
            auction.claim(buyer);
            auction.claim(buyer);
            check(s.mail(b).isEmpty() && buyer.getInventory().getItem(1).getCount() == 8, "claim once");
            ItemStack box = new ItemStack(Items.SHULKER_BOX);
            box.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(List.of(new ItemStack(Items.EMERALD))));
            check(!auction.list(seller, box, 5) && !box.isEmpty() && !auction.list(seller, named, 5)
                    && !auction.list(seller, new ItemStack(Items.COMMAND_BLOCK), 5), "forbidden goods");
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            ItemStack magic = sword.copy();
            magic.enchant(server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SHARPNESS), 1);
            var plainKey = new AuctionKey(sword);
            var enchantedKey = new AuctionKey(magic);
            check(auction.list(seller, magic, 6) && auction.list(seller, sword, 7)
                    && auction.stats(plainKey).ask() == 7 && auction.stats(enchantedKey).ask() == 6,
                    "enchanted and plain swords separate");
            check(auction.cancelLot(seller, 5) && !auction.cancelLot(seller, 5)
                    && enchantedKey.matches(s.mail(a).getFirst()), "cancel returns exact stack once");
            for (int i = 1; i < ServerConfig.auctionMaxLots; i++)
                if (!auction.list(seller, new ItemStack(Items.EMERALD), 1)) throw new AssertionError("lot " + i);
            ItemStack extra = new ItemStack(Items.EMERALD);
            check(!auction.list(seller, extra, 1) && !extra.isEmpty(), "lot cap");
            check(auction.order(buyer, new ItemStack(Items.DIAMOND), 2, 18), "open order for save");
            var ops = server.registryAccess().createSerializationContext(NbtOps.INSTANCE);
            var saved = AuctionState.CODEC.encodeStart(ops, s).getOrThrow();
            AuctionState copy = AuctionState.CODEC.parse(ops, saved).getOrThrow();
            check(copy.lotCount() == ServerConfig.auctionMaxLots && copy.orderCount() == 1 && copy.frozen(b) == 36
                    && enchantedKey.matches(copy.mail(a).getFirst()) && copy.taxPool() == s.taxPool()
                    && total(copy, players, treasury) == initial, "codec round trip including frozen funds and components");
            auction.expire(server.overworld().getGameTime() + ServerConfig.auctionLotDays * 24000L);
            check(s.lotCount() == 0 && s.mail(a).size() == ServerConfig.auctionMaxLots + 1
                    && s.orderCount() == 1, "expiry returns lots only");
            check(!auction.list(seller, extra, 0) && !auction.list(seller, extra, 1L + ServerConfig.auctionMaxPrice)
                    && !auction.order(buyer, extra, Integer.MAX_VALUE, ServerConfig.auctionMaxPrice)
                    && !auction.order(buyer, extra, -1, 1), "invalid prices, quantities and unaffordable order");
            check(auction.order(real, extra, 1, 5) && auction.order(buyer, extra, 1, 5)
                    && auction.list(seller, new ItemStack(Items.EMERALD), 5)
                    && s.frozen(real.getUUID()) == 0 && s.frozen(b) == 41, "earliest of equal bids wins");
            check(auction.list(seller, new ItemStack(Items.EMERALD), 8)
                    && auction.list(real, new ItemStack(Items.EMERALD), 7)
                    && auction.order(buyer, extra, 1, 9) && s.balance(real.getUUID()) == 50
                    && auction.stats(new AuctionKey(extra)).ask() == 8, "cheapest ask wins");
            for (int i = 2; i < ServerConfig.auctionMaxOrders; i++)
                if (!auction.order(buyer, extra, 1, 1)) throw new AssertionError("order " + i);
            long reserved = s.frozen(b);
            check(!auction.order(buyer, extra, 1, 1) && s.frozen(b) == reserved, "order cap preserves reserve");
            check(total(s, players, treasury) == initial, "all inventory, available, frozen and tax marks conserved");
        });
        log("AUC1 RESULT: fails=0");
    }
}
