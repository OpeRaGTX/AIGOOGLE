package io.github.operagtx.hearthholm.town.auction;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Integer accounting for the auction. All mutations are confined to the server thread. */
final class AuctionLedger {
    final Map<UUID, Long> accounts = new HashMap<>();
    final Map<UUID, Long> frozen = new HashMap<>();
    long taxPool;

    long balance(UUID player) {
        return accounts.getOrDefault(player, 0L);
    }

    long reserved(UUID player) {
        return frozen.getOrDefault(player, 0L);
    }

    boolean deposit(UUID player, long amount) {
        if (amount <= 0 || Long.MAX_VALUE - balance(player) - reserved(player) < amount) return false;
        accounts.put(player, balance(player) + amount);
        return true;
    }

    boolean withdraw(UUID player, long amount) {
        if (amount <= 0 || balance(player) < amount) return false;
        accounts.put(player, balance(player) - amount);
        return true;
    }

    boolean reserve(UUID player, long amount) {
        if (!withdraw(player, amount)) return false;
        frozen.put(player, reserved(player) + amount);
        return true;
    }

    void release(UUID player, long amount) {
        if (amount <= 0 || amount > reserved(player)) throw new IllegalStateException("Invalid reserve");
        accounts.put(player, Math.addExact(balance(player), amount));
        frozen.put(player, reserved(player) - amount);
    }

    /** Pay the resting order's price. Return the difference to the bidder for a cheaper ask. */
    long settle(UUID buyer, UUID seller, long held, long gross, int percent) {
        if (buyer.equals(seller) || gross <= 0 || held < gross || held > reserved(buyer)
                || percent < 0 || percent > 100) throw new IllegalArgumentException("Invalid settlement");
        long tax = gross / 100 * percent + Math.ceilDiv(gross % 100 * percent, 100L);
        long newPool = Math.addExact(taxPool, tax);
        long proceeds = Math.addExact(balance(seller), gross - tax);
        Math.addExact(proceeds, reserved(seller));
        long refund = held - gross;
        long available = Math.addExact(balance(buyer), refund);
        long changed = (available - balance(buyer)) + (proceeds - balance(seller)) + (newPool - taxPool);
        if (changed != held) throw new IllegalStateException("Auction marks out of balance");
        frozen.put(buyer, reserved(buyer) - held);
        accounts.put(buyer, available);
        accounts.put(seller, proceeds);
        taxPool = newPool;
        return tax;
    }
}
