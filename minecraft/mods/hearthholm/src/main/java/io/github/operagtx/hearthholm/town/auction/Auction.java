package io.github.operagtx.hearthholm.town.auction;

import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.town.auction.AuctionState.*;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.*;

public final class Auction {
    private final MinecraftServer server;
    private final AuctionState state;
    private final AuctionLedger ledger;

    public Auction(MinecraftServer server) {
        this.server = server;
        state = AuctionState.get(server);
        ledger = state.ledger;
    }

    private long now() {
        if (!server.isSameThread()) throw new IllegalStateException("Auction accessed outside server thread");
        return server.overworld().getGameTime();
    }

    public static void init() {
        HhEvents.SERVER_TICK_END.register(s -> {
            if (s.getTickCount() % 1200 == 0) new Auction(s).expire(s.overworld().getGameTime());
        });
        HhEvents.PLAYER_JOIN.register(p -> {
            AuctionState state = AuctionState.get(p.level().getServer());
            Long net = state.offline.remove(p.getUUID());
            if (net != null) {
                state.setDirty();
                p.sendSystemMessage(Component.translatable("message.hearthholm.auction.offline", net));
            }
        });
        HhEvents.COMMANDS.register((dispatcher, ctx, env) -> dispatcher.register(Commands.literal("hearthholm")
                .then(Commands.literal("auction").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("stats").executes(c -> {
                            var s = AuctionState.get(c.getSource().getServer());
                            c.getSource().sendSuccess(() -> Component.translatable("command.hearthholm.auction.stats",
                                    s.lotCount(), s.orderCount(), s.ledger.accounts.values().stream().mapToLong(Long::longValue).sum(),
                                    s.ledger.frozen.values().stream().mapToLong(Long::longValue).sum(), StateTreasury.get(c.getSource().getServer()).tax()), false);
                            return 1;
                        }))
                        .then(Commands.literal("clear").executes(c -> {
                            var auction = new Auction(c.getSource().getServer());
                            auction.clear();
                            c.getSource().sendSuccess(() -> Component.translatable("command.hearthholm.auction.clear"), true);
                            return 1;
                        })))));
    }

    public static int marks(Inventory inv) {
        int total = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.getItem() == ModItems.HEARTH_MARK && AuctionKey.simple(stack)) total += stack.getCount();
        }
        return total;
    }

    public boolean deposit(ServerPlayer player, int count) {
        now();
        Inventory inv = player.getInventory();
        if (count <= 0 || marks(inv) < count || !ledger.deposit(player.getUUID(), count)) return false;
        for (int i = 0; i < inv.getContainerSize() && count > 0; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack.getItem() != ModItems.HEARTH_MARK || !AuctionKey.simple(stack)) continue;
            int take = Math.min(stack.getCount(), count);
            stack.shrink(take);
            count -= take;
        }
        inv.setChanged();
        state.setDirty();
        return true;
    }

    // Inventory.add silently discards overflow for creative players. Keep the remainder explicitly.
    private static void insert(Inventory inv, ItemStack goods) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < Inventory.INVENTORY_SIZE && !goods.isEmpty(); i++) {
                ItemStack slot = inv.getItem(i);
                if (pass == 0 && !slot.isEmpty() && ItemStack.isSameItemSameComponents(slot, goods)) {
                    int n = Math.min(goods.getCount(), Math.max(0, slot.getMaxStackSize() - slot.getCount()));
                    slot.grow(n);
                    goods.shrink(n);
                } else if (pass == 1 && slot.isEmpty()) {
                    inv.setItem(i, goods.copy());
                    goods.setCount(0);
                }
            }
        }
        inv.setChanged();
    }

    public boolean withdraw(ServerPlayer player, int count) {
        now();
        int size = new ItemStack(ModItems.HEARTH_MARK).getMaxStackSize();
        if (count > Inventory.INVENTORY_SIZE * size || !ledger.withdraw(player.getUUID(), count)) return false;
        while (count > 0) {
            int n = Math.min(count, size);
            ItemStack stack = new ItemStack(ModItems.HEARTH_MARK, n);
            insert(player.getInventory(), stack);
            if (!stack.isEmpty() && player.spawnAtLocation(player.level(), stack) == null)
                ledger.deposit(player.getUUID(), stack.getCount());
            count -= n;
        }
        state.setDirty();
        return true;
    }

    private void mail(UUID player, ItemStack stack) {
        state.mailbox.computeIfAbsent(player, k -> new ArrayList<>()).add(stack);
        state.setDirty();
    }

    public void claim(ServerPlayer player) {
        now();
        var items = state.mailbox.get(player.getUUID());
        if (items == null) return;
        for (ItemStack stack : items) insert(player.getInventory(), stack);
        items.removeIf(ItemStack::isEmpty);
        if (items.isEmpty()) state.mailbox.remove(player.getUUID());
        state.setDirty();
    }

    private void sale(UUID buyer, UUID seller, ItemStack goods, long bid, long price) {
        long gross = price * goods.getCount();
        long tax = ledger.settle(buyer, seller, bid * goods.getCount(), gross, io.github.operagtx.hearthholm.town.kingdom.RoyalFair.taxPercent(server));   // EVT1: no tax during the royal fair
        StateTreasury.get(server).sale(gross);
        mail(buyer, goods);
        io.github.operagtx.hearthholm.town.kingdom.KingdomSeason.trade(server,buyer,seller,gross);
        long day = now()/24000;
        double average = stats(new AuctionKey(goods)).average();
        if (average > 0 && price > 3*average || state.history.stream().filter(t -> t.day() > day-7
                && t.pricePerUnit()*t.count() >= gross).limit(3).count() < 3)
            io.github.operagtx.hearthholm.town.kingdom.KingdomNews.add(server,"trade",goods.getHoverName(),goods.getCount(),gross);
        state.history.addFirst(new Trade(goods.copyWithCount(1), price, goods.getCount(), now() / 24000));
        while (state.history.size() > 500) state.history.removeLast();
        ServerPlayer online = server.getPlayerList().getPlayer(seller);
        if (online == null) state.offline.merge(seller, gross - tax, Long::sum);
        else online.sendSystemMessage(Component.translatable("message.hearthholm.auction.sold",
                goods.getCount(), goods.getHoverName(), gross, tax));
    }

    static final Comparator<Lot> ASKS = Comparator.comparingLong(Lot::pricePerUnit).thenComparingLong(Lot::id);
    static final Comparator<Order> BIDS = Comparator.comparingLong(Order::pricePerUnit).reversed().thenComparingLong(Order::id);

    /** The caller supplies the actual server slot stack, never a client description or a copy. */
    public boolean list(ServerPlayer p, ItemStack fromSlot, long price) {
        long time = now();
        UUID seller = p.getUUID();
        if (price < 1 || price > ServerConfig.auctionMaxPrice || !AuctionKey.allowed(fromSlot)) return false;
        expire(time);
        if (state.lots.values().stream().filter(l -> l.seller().equals(seller)).count() >= ServerConfig.auctionMaxLots)
            return false;
        var bids = state.orders.values().stream().filter(o -> !o.buyer().equals(seller) && o.pricePerUnit() >= price
                && ItemStack.isSameItemSameComponents(o.proto(), fromSlot)).sorted(BIDS).toList();
        for (Order o : bids) {
            int n = Math.min(fromSlot.getCount(), o.wanted());
            sale(o.buyer(), seller, fromSlot.copyWithCount(n), o.pricePerUnit(), o.pricePerUnit());
            fromSlot.shrink(n);
            if (n == o.wanted()) state.orders.remove(o.id());
            else state.orders.put(o.id(), new Order(o.id(), o.buyer(), o.buyerName(), o.proto(), o.wanted() - n, o.pricePerUnit()));
            if (fromSlot.isEmpty()) return true;
        }
        long id = state.nextId++;
        state.lots.put(id, new Lot(id, seller, p.getGameProfile().name(), fromSlot.copy(), price,
                time / 24000, time + 24000L * ServerConfig.auctionLotDays));
        fromSlot.setCount(0);
        state.setDirty();
        return true;
    }

    private void fill(UUID buyer, Lot lot, int count, long bid) {
        sale(buyer, lot.seller(), lot.stack().copyWithCount(count), bid, lot.pricePerUnit());
        lot.stack().shrink(count);
        if (lot.stack().isEmpty()) state.lots.remove(lot.id());
    }

    public boolean buy(ServerPlayer player, long id, int count) {
        long time = now();
        Lot lot = state.lots.get(id);
        UUID buyer = player.getUUID();
        if (lot == null || lot.seller().equals(buyer) || count <= 0 || count > lot.stack().getCount()
                || time >= lot.expiresGameTime() || !ledger.reserve(buyer, lot.pricePerUnit() * count)) return false;
        fill(buyer, lot, count, lot.pricePerUnit());
        return true;
    }

    public boolean order(ServerPlayer p, ItemStack proto, int count, long price) {
        long time = now();
        UUID buyer = p.getUUID();
        if (count <= 0 || price < 1 || price > ServerConfig.auctionMaxPrice || !AuctionKey.allowed(proto)
                || state.orders.values().stream().filter(o -> o.buyer().equals(buyer)).count() >= ServerConfig.auctionMaxOrders
                || !ledger.reserve(buyer, price * count)) return false;
        expire(time);
        var asks = state.lots.values().stream().filter(l -> !l.seller().equals(buyer) && l.pricePerUnit() <= price
                && ItemStack.isSameItemSameComponents(l.stack(), proto)).sorted(ASKS).toList();
        for (Lot lot : asks) {
            int take = Math.min(count, lot.stack().getCount());
            fill(buyer, lot, take, price);
            count -= take;
            if (count == 0) return true;
        }
        long id = state.nextId++;
        state.orders.put(id, new Order(id, buyer, p.getGameProfile().name(), proto.copyWithCount(1), count, price));
        state.setDirty();
        return true;
    }

    public boolean cancelLot(ServerPlayer p, long id) {
        now();
        Lot lot = state.lots.get(id);
        if (lot == null || !p.getUUID().equals(lot.seller())) return false;
        mail(lot.seller(), state.lots.remove(id).stack());
        return true;
    }

    public boolean cancelOrder(ServerPlayer p, long id) {
        now();
        Order order = state.orders.get(id);
        if (order == null || !p.getUUID().equals(order.buyer())) return false;
        release(order);
        return true;
    }

    private void release(Order o) {
        ledger.release(o.buyer(), o.pricePerUnit() * o.wanted());
        state.orders.remove(o.id());
        state.setDirty();
    }

    private void clear() {
        expire(Long.MAX_VALUE);
        for (Order o : List.copyOf(state.orders.values())) release(o);
    }

    public void expire(long time) {
        now();
        state.lots.values().removeIf(lot -> {
            if (lot.expiresGameTime() > time) return false;
            mail(lot.seller(), lot.stack());
            return true;
        });
    }

    public record Stats(long ask, long bid, double average, List<Trade> recent) {}

    public Stats stats(AuctionKey key) {
        long time = now();
        long ask = state.lots.values().stream().filter(l -> l.expiresGameTime() > time && key.matches(l.stack()))
                .mapToLong(Lot::pricePerUnit).min().orElse(0);
        long bid = state.orders.values().stream().filter(o -> key.matches(o.proto()))
                .mapToLong(Order::pricePerUnit).max().orElse(0);
        double sum = 0;
        long units = 0;
        List<Trade> recent = new ArrayList<>();
        for (Trade t : state.history) {
            if (!key.matches(t.proto())) continue;
            if (recent.size() < 5) recent.add(t);
            if (t.day() > time / 24000 - 7) {
                units += t.count();
                sum += (double) t.pricePerUnit() * t.count();
            }
        }
        return new Stats(ask, bid, units == 0 ? 0 : sum / units, List.copyOf(recent));
    }
}
