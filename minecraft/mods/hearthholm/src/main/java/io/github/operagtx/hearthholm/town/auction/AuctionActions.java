package io.github.operagtx.hearthholm.town.auction;

import io.github.operagtx.hearthholm.menu.AuctionMenu;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.*;

import static io.github.operagtx.hearthholm.network.Payloads.AuctionAction.*;

public final class AuctionActions {
    private AuctionActions() {}

    public static boolean handle(ServerPlayer p, AuctionAction a) {
        if (!(p.containerMenu instanceof AuctionMenu m) || m.containerId != a.menu() || !m.stillValid(p)) return false;
        var server = p.level().getServer();
        var state = AuctionState.get(server);
        Auction market = new Auction(server);
        market.expire(server.overworld().getGameTime());
        var slot = m.getSlot(0);
        boolean accepted = switch (a.action()) {
            case MARKET, MINE, DETAIL -> {
                if (a.action() == DETAIL && a.id() != 0) {
                    var lot = state.lots.get(a.id());
                    var order = state.orders.get(-a.id());
                    if (lot == null && order == null) yield false;
                    m.selected = new AuctionKey(lot == null ? order.proto() : lot.stack());
                }
                if (a.action() == DETAIL && m.selected == null) yield false;
                m.mode = a.action();
                m.page = a.count();
                yield true;
            }
            case LIST -> market.list(p, slot.getItem(), a.price());
            case SELL -> {
                var o = state.orders.get(a.id());
                yield o != null && !o.buyer().equals(p.getUUID()) && o.wanted() >= slot.getItem().getCount()
                        && ItemStack.isSameItemSameComponents(o.proto(), slot.getItem())
                        && market.list(p, slot.getItem(), o.pricePerUnit());
            }
            case BUY -> market.buy(p, a.id(), a.count());
            case ORDER -> {
                if (a.id() < 0 || a.id() > Integer.MAX_VALUE) yield false;
                var item = BuiltInRegistries.ITEM.byId((int) a.id());
                yield item != null && item.isEnabled(p.level().enabledFeatures())
                        && market.order(p, item.getDefaultInstance(), a.count(), a.price());
            }
            case CANCEL_LOT -> market.cancelLot(p, a.id());
            case CANCEL_ORDER -> market.cancelOrder(p, a.id());
            case DEPOSIT -> market.deposit(p, a.count());
            case WITHDRAW -> market.withdraw(p, a.count());
            case CLAIM -> { market.claim(p); yield true; }
            default -> false;
        };
        if (accepted && a.action() == BUY) io.github.operagtx.hearthholm.town.path.FounderPath.did(p, io.github.operagtx.hearthholm.town.path.FounderPath.BUY);
        if (accepted && (a.action() == LIST || a.action() == SELL)) {
            slot.set(ItemStack.EMPTY);
            io.github.operagtx.hearthholm.town.path.FounderPath.did(p, io.github.operagtx.hearthholm.town.path.FounderPath.AUCTION);
        }
        m.broadcastChanges();
        Net.send(p, view(p, m, market, state, accepted));
        return accepted;
    }

    // Positive ids are asks, negative ids are bids. Zero is reserved for completed sales.
    private static AuctionView view(ServerPlayer p, AuctionMenu m, Auction market, AuctionState s, boolean accepted) {
        UUID id = p.getUUID();
        List<AuctionRow> rows = new ArrayList<>();
        Set<AuctionKey> seen = new HashSet<>();
        s.lots.values().stream().sorted(Auction.ASKS).forEach(l -> {
            if (include(m, seen, l.stack(), id.equals(l.seller())))
                rows.add(new AuctionRow(l.id(), l.stack().copy(), l.stack().getCount(), l.pricePerUnit(), l.sellerName()));
        });
        s.orders.values().stream().sorted(Auction.BIDS).forEach(o -> {
            if (include(m, seen, o.proto(), id.equals(o.buyer())))
                rows.add(new AuctionRow(-o.id(), o.proto().copy(), o.wanted(), o.pricePerUnit(), o.buyerName()));
        });
        int size = m.mode == MARKET ? 32 : 5;
        int pages = Math.max(1, (rows.size() + size - 1) / size);
        m.page = Math.clamp(m.page, 0, pages - 1);
        int start = m.page * size;
        var page = new ArrayList<>(rows.subList(start, Math.min(rows.size(), start + size)));
        double average = 0;
        if (m.mode == DETAIL) {
            var stats = market.stats(m.selected);
            average = stats.average();
            for (var t : stats.recent()) page.add(new AuctionRow(0, t.proto().copy(), t.count(), t.pricePerUnit(), ""));
        }
        return new AuctionView(m.containerId, m.mode, m.page, pages, s.balance(id), s.frozen(id),
                s.mailbox.getOrDefault(id, List.of()).size(), accepted, average, page);
    }

    private static boolean include(AuctionMenu m, Set<AuctionKey> seen, ItemStack stack, boolean mine) {
        return switch (m.mode) {
            case MINE -> mine;
            case DETAIL -> m.selected.matches(stack);
            default -> seen.add(new AuctionKey(stack));
        };
    }
}
