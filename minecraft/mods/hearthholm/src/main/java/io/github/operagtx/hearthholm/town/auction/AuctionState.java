package io.github.operagtx.hearthholm.town.auction;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

import java.util.*;

public final class AuctionState extends SavedData {
    public record Account(UUID player, long balance, long frozen, long proceeds, List<ItemStack> mail) {
        static final Codec<Account> CODEC = RecordCodecBuilder.create(i -> i.group(
                UUIDUtil.CODEC.fieldOf("player").forGetter(Account::player),
                Codec.LONG.fieldOf("balance").forGetter(Account::balance),
                Codec.LONG.fieldOf("frozen").forGetter(Account::frozen),
                Codec.LONG.fieldOf("proceeds").forGetter(Account::proceeds),
                ItemStack.CODEC.listOf().fieldOf("mail").forGetter(Account::mail)
        ).apply(i, Account::new));
    }

    public record Lot(long id, UUID seller, String sellerName, ItemStack stack, long pricePerUnit, long createdDay, long expiresGameTime) {
        static final Codec<Lot> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("id").forGetter(Lot::id),
                UUIDUtil.CODEC.fieldOf("seller").forGetter(Lot::seller),
                Codec.STRING.fieldOf("sellerName").forGetter(Lot::sellerName),
                ItemStack.CODEC.fieldOf("stack").forGetter(Lot::stack),
                Codec.LONG.fieldOf("pricePerUnit").forGetter(Lot::pricePerUnit),
                Codec.LONG.fieldOf("createdDay").forGetter(Lot::createdDay),
                Codec.LONG.fieldOf("expiresGameTime").forGetter(Lot::expiresGameTime)
        ).apply(i, Lot::new));
    }

    public record Order(long id, UUID buyer, String buyerName, ItemStack proto, int wanted, long pricePerUnit) {
        static final Codec<Order> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("id").forGetter(Order::id),
                UUIDUtil.CODEC.fieldOf("buyer").forGetter(Order::buyer),
                Codec.STRING.fieldOf("buyerName").forGetter(Order::buyerName),
                ItemStack.CODEC.fieldOf("proto").forGetter(Order::proto),
                Codec.INT.fieldOf("wanted").forGetter(Order::wanted),
                Codec.LONG.fieldOf("pricePerUnit").forGetter(Order::pricePerUnit)
        ).apply(i, Order::new));
    }

    public record Trade(ItemStack proto, long pricePerUnit, int count, long day) {
        static final Codec<Trade> CODEC = RecordCodecBuilder.create(i -> i.group(
                ItemStack.CODEC.fieldOf("proto").forGetter(Trade::proto),
                Codec.LONG.fieldOf("pricePerUnit").forGetter(Trade::pricePerUnit),
                Codec.INT.fieldOf("count").forGetter(Trade::count),
                Codec.LONG.fieldOf("day").forGetter(Trade::day)
        ).apply(i, Trade::new));
    }

    public static final Codec<AuctionState> CODEC = RecordCodecBuilder.create(i -> i.group(
            Account.CODEC.listOf().fieldOf("accounts").forGetter(AuctionState::accounts),
            Lot.CODEC.listOf().fieldOf("lots").forGetter(s -> List.copyOf(s.lots.values())),
            Order.CODEC.listOf().fieldOf("orders").forGetter(s -> List.copyOf(s.orders.values())),
            Trade.CODEC.listOf().fieldOf("history").forGetter(s -> List.copyOf(s.history)),
            Codec.LONG.fieldOf("nextId").forGetter(s -> s.nextId),
            Codec.LONG.fieldOf("taxPool").forGetter(s -> s.ledger.taxPool)
    ).apply(i, AuctionState::new));

    private static final SavedDataType<AuctionState> TYPE = new SavedDataType<>(
            Hearthholm.id("auction"), AuctionState::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    final AuctionLedger ledger = new AuctionLedger();
    final Map<Long, Lot> lots = new LinkedHashMap<>();
    final Map<Long, Order> orders = new LinkedHashMap<>();
    final Map<UUID, List<ItemStack>> mailbox = new HashMap<>();
    final Map<UUID, Long> offline = new HashMap<>();
    final Deque<Trade> history = new ArrayDeque<>();
    long nextId = 1;

    private AuctionState() {}

    private AuctionState(List<Account> accounts, List<Lot> lots, List<Order> orders, List<Trade> history,
                         long nextId, long taxPool) {
        for (Account a : accounts) {
            ledger.accounts.put(a.player, a.balance);
            ledger.frozen.put(a.player, a.frozen);
            if (a.proceeds > 0) offline.put(a.player, a.proceeds);
            if (!a.mail.isEmpty()) mailbox.put(a.player, new ArrayList<>(a.mail));
        }
        for (Lot lot : lots) this.lots.put(lot.id, lot);
        for (Order order : orders) this.orders.put(order.id, order);
        this.history.addAll(history);
        this.nextId = nextId;
        ledger.taxPool = taxPool;
    }

    private List<Account> accounts() {
        Set<UUID> ids = new HashSet<>(ledger.accounts.keySet());
        ids.addAll(mailbox.keySet());
        ids.addAll(offline.keySet());
        ids.addAll(ledger.frozen.keySet());
        return ids.stream().map(id -> new Account(id, balance(id), frozen(id), offline.getOrDefault(id, 0L),
                mailbox.getOrDefault(id, List.of()))).toList();
    }

    public static AuctionState get(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Auction accessed outside server thread");
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public void deliver(UUID player, ItemStack stack) {
        if (stack.isEmpty()) throw new IllegalArgumentException("Empty delivery");
        mailbox.computeIfAbsent(player, id -> new ArrayList<>()).add(stack.copy());
        setDirty();
    }

    /** ORD1 escrow: freeze marks on the player's account (shown as "frozen" in the auction). */
    public boolean hold(UUID player, long amount) {
        if (!ledger.reserve(player, amount)) return false;
        setDirty();
        return true;
    }

    /** ORD1: give frozen marks back to the player's free balance. */
    public void unhold(UUID player, long amount) {
        if (amount <= 0) return;
        ledger.release(player, amount);
        setDirty();
    }

    /** ORD1: pay frozen marks of {@code from} to the free balance of {@code to}; balanced or nothing changes. */
    public boolean payHeld(UUID from, UUID to, long amount) {
        if (amount <= 0 || amount > ledger.reserved(from)
                || Long.MAX_VALUE - ledger.balance(to) - ledger.reserved(to) < amount) return false;
        ledger.release(from, amount);
        ledger.withdraw(from, amount);
        ledger.deposit(to, amount);
        setDirty();
        return true;
    }

    public long balance(UUID player) { return ledger.balance(player); }
    public long frozen(UUID player) { return ledger.reserved(player); }
    public long taxPool() { return ledger.taxPool; }
    public int lotCount() { return lots.size(); }
    public int orderCount() { return orders.size(); }
    public List<ItemStack> mail(UUID player) {
        return mailbox.getOrDefault(player, List.of()).stream().map(ItemStack::copy).toList();
    }
}
