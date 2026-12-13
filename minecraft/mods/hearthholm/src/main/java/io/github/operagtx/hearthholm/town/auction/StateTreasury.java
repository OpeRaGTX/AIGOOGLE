package io.github.operagtx.hearthholm.town.auction;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads.*;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import net.minecraft.commands.Commands;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public final class StateTreasury extends SavedData {
    /** TRS2: at most one full inventory of marks per take. */
    public static final int MAX_TAKE = 36 * 64;
    public record Entry(long day, long amount, String reason) {
        static final Codec<Entry> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("day").forGetter(Entry::day),
                Codec.LONG.fieldOf("amount").forGetter(Entry::amount),
                Codec.STRING.fieldOf("reason").forGetter(Entry::reason)
        ).apply(i, Entry::new));
    }

    public static final Codec<StateTreasury> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.LONG.fieldOf("balance").forGetter(s -> s.balance),
            Codec.LONG.fieldOf("day").forGetter(s -> s.day),
            Codec.LONG.fieldOf("today").forGetter(s -> s.today),
            Codec.LONG.fieldOf("season").forGetter(s -> s.season),
            Codec.LONG.fieldOf("turnover").forGetter(s -> s.turnover),
            Codec.LONG.fieldOf("tax").forGetter(s -> s.tax),
            UUIDUtil.CODEC.listOf().fieldOf("treasurers").forGetter(s -> List.copyOf(s.treasurers)),
            GlobalPos.CODEC.optionalFieldOf("block").forGetter(s -> Optional.ofNullable(s.block)),
            Entry.CODEC.listOf().fieldOf("entries").forGetter(s -> List.copyOf(s.entries))
    ).apply(i, StateTreasury::new));

    private static final SavedDataType<StateTreasury> TYPE = new SavedDataType<>(Hearthholm.id("state_treasury"),
            StateTreasury::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    private long balance, day, today, season, turnover, tax;
    private GlobalPos block;
    private final Set<UUID> treasurers = new HashSet<>();
    private final Deque<Entry> entries = new ArrayDeque<>();

    private StateTreasury() {}

    private StateTreasury(long balance, long day, long today, long season, long turnover, long tax,
                          List<UUID> treasurers, Optional<GlobalPos> block, List<Entry> entries) {
        this.balance = balance;
        this.day = day;
        this.today = today;
        this.season = season;
        this.turnover = turnover;
        this.tax = tax;
        this.block = block.orElse(null);
        this.treasurers.addAll(treasurers);
        this.entries.addAll(entries);
    }

    public static StateTreasury get(MinecraftServer server) {
        AuctionState auction = AuctionState.get(server);
        var state = server.overworld().getDataStorage().computeIfAbsent(TYPE);
        long day = server.overworld().getGameTime() / 24000;
        if (state.day != day) {
            state.day = day;
            state.today = 0;
            state.setDirty();
        }
        if (auction.ledger.taxPool > 0) {
            state.record(auction.ledger.taxPool, "tax");
            state.tax += auction.ledger.taxPool;
            auction.ledger.taxPool = 0;
            auction.setDirty();
        }
        return state;
    }

    void sale(long gross) {
        turnover = Math.addExact(turnover, gross);
        setDirty();
    }

    public long balance() { return balance; }
    public List<Entry> entries() { return List.copyOf(entries); }
    public long incomeToday() { return today; }
    public long incomeSeason() { return season; }
    public long turnover() { return turnover; }
    public long tax() { return tax; }
    public void newSeason() { season = 0; setDirty(); }
    public boolean canPay(long amount) { return amount > 0 && balance >= amount; }
    public GlobalPos block() { return block; }

    public boolean place(GlobalPos pos) {
        if (block != null) return block.equals(pos);
        block = pos;
        setDirty();
        return true;
    }

    public void remove(GlobalPos pos) {
        if (pos.equals(block)) { block = null; setDirty(); }
    }

    public void appoint(UUID player, boolean add) {
        if (add ? treasurers.add(player) : treasurers.remove(player)) setDirty();
    }

    public boolean authorized(ServerPlayer player) {
        return Commands.LEVEL_GAMEMASTERS.check(player.permissions()) || treasurers.contains(player.getUUID());
    }

    private void record(long delta, String reason) {
        balance = Math.addExact(balance, delta);
        if (delta > 0) {
            today = Math.addExact(today, delta);
            season = Math.addExact(season, delta);
        }
        entries.addFirst(new Entry(day, delta, reason));
        if (entries.size() > 100) entries.removeLast();
        setDirty();
    }

    public static boolean pay(MinecraftServer server, UUID to, long amount, String reason) {
        StateTreasury treasury = get(server);
        var auction = AuctionState.get(server);
        if (!treasury.canPay(amount) || !auction.ledger.deposit(to, amount)) return false;
        auction.setDirty();
        treasury.record(-amount, reason);
        return true;
    }

    public static boolean collect(MinecraftServer server, UUID from, long amount, String reason) {
        var treasury = get(server);
        var auction = AuctionState.get(server);
        if (amount <= 0 || amount > Long.MAX_VALUE - treasury.balance
                || !auction.ledger.withdraw(from, amount)) return false;
        auction.setDirty();
        treasury.record(amount, reason);
        return true;
    }

    public static boolean transfer(ServerPlayer p, boolean deposit, long amount) {
        var server = p.level().getServer();
        if (!get(server).authorized(p)) return false;
        return deposit ? collect(server, p.getUUID(), amount, "deposit") : pay(server, p.getUUID(), amount, "withdraw");
    }

    /** TRS2: marks straight from the treasury into the inventory (what does not fit drops at the feet). */
    public static boolean take(ServerPlayer p, long amount) {
        var server = p.level().getServer();
        if (!get(server).authorized(p) || amount <= 0 || amount > MAX_TAKE || !get(server).canPay(amount)) return false;
        var market = new Auction(server);
        if (!pay(server, p.getUUID(), amount, "take")) return false;
        if (market.withdraw(p, (int) amount)) return true;
        collect(server, p.getUUID(), amount, "take");   // could not hand out: undo
        return false;
    }

    public static void handle(ServerPlayer p, TreasuryAction a) {
        var server = p.level().getServer();
        var t = get(server);
        if (t.block == null || !t.block.dimension().equals(p.level().dimension())
                || p.distanceToSqr(Vec3.atCenterOf(t.block.pos())) > 64
                || !p.level().getBlockState(t.block.pos()).is(ModBlocks.STATE_TREASURY)) return;
        boolean ok = a.amount() == 0 || (a.mode() == TreasuryAction.TAKE ? take(p, a.amount()) : transfer(p, a.mode() == TreasuryAction.DEPOSIT, a.amount()));
        Net.send(p, new TreasuryView(t.balance, t.today, t.season, t.turnover, t.tax,
                AuctionState.get(server).balance(p.getUUID()), t.authorized(p), ok, List.copyOf(t.entries)));
    }
}
