package io.github.operagtx.hearthholm.town.kingdom;

import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.MarketStallBlock;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Fair;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.time.LocalTime;
import java.util.*;

import static io.github.operagtx.hearthholm.town.kingdom.KingdomNews.text;

/**
 * EVT1: the Royal Fair - once per ranking season (or on an operator's command) the caravan and the market fair of
 * N4 come to a host town for {@link ServerConfig#royalFairMinutes} real minutes. The host is the town that bid the
 * most marks into the state treasury, else the ranking leader, else the best ranked town that can hold a fair
 * ({@link Fair#eligible}). During the fair the auction takes no tax, the street vendors also sell rare goods, and
 * three contests run (harvest, catch, dish: sneak and use a market stall of the host with the entry in hand, or
 * {@code /hearthholm fair enter}). The top three of each contest get season "events" points and marks from the state
 * treasury; the host gets renown, event points and a share of the auction turnover of the fair.
 */
public final class RoyalFair extends SavedData {
    public static final Codec<RoyalFair> CODEC = CompoundTag.CODEC.xmap(RoyalFair::new, f -> f.data.copy());
    private static final SavedDataType<RoyalFair> TYPE = new SavedDataType<>(Hearthholm.id("royal_fair"),
            () -> new RoyalFair(new CompoundTag()), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
    public static final int IDLE = 0, ANNOUNCED = 1, ACTIVE = 2;
    public static final String[] CONTESTS = {"harvest", "catch", "dish"};
    private static final int[] PLACE_POINTS = {30, 20, 10};
    private static final int[] PLACE_SHARE = {100, 60, 30};   // percent of royalFairPrize
    private static final Set<Item> CROPS = Set.of(Items.WHEAT, Items.CARROT, Items.POTATO, Items.BEETROOT, Items.MELON_SLICE,
            Items.PUMPKIN, Items.SUGAR_CANE, Items.COCOA_BEANS, Items.SWEET_BERRIES, Items.GLOW_BERRIES, Items.NETHER_WART,
            Items.MELON, Items.BAMBOO, Items.CACTUS);
    /** Rare goods of the royal street vendors (the upper third of {@code LootValue}); price in marks. */
    private static final Object[][] RARE = {{Items.DIAMOND, 6, 4}, {Items.EMERALD, 3, 8}, {Items.NETHERITE_SCRAP, 14, 2},
            {Items.GOLDEN_APPLE, 2, 4}, {Items.TOTEM_OF_UNDYING, 24, 1}, {Items.ENCHANTED_GOLDEN_APPLE, 40, 1},
            {Items.NETHERITE_INGOT, 48, 1}, {Items.HEART_OF_THE_SEA, 20, 1}};

    private final CompoundTag data;

    private RoyalFair(CompoundTag data) { this.data = data; }

    public static RoyalFair get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public int state() { return data.getIntOr("state", IDLE); }
    public @Nullable UUID host() {
        String h = data.getStringOr("host", "");
        return h.isEmpty() ? null : UUID.fromString(h);
    }

    /** Whether the royal fair runs in this town right now. */
    public static boolean activeIn(@Nullable MinecraftServer server, Settlement s) {
        if (server == null) return false;
        RoyalFair f = get(server);
        return f.state() == ACTIVE && s.id.equals(f.host());
    }

    /** The auction tax: none while the royal fair runs. */
    public static int taxPercent(MinecraftServer server) {
        return get(server).state() == ACTIVE ? 0 : ServerConfig.auctionTaxPercent;
    }

    /** Royal rare goods for a street vendor of the host town (empty for others). */
    public static List<CaravanCatalog.Offer> rareOffers(@Nullable ServerLevel level, Settlement s, int vendorIndex) {
        if (level == null || vendorIndex < 0 || !activeIn(level.getServer(), s)) return List.of();
        List<CaravanCatalog.Offer> out = new ArrayList<>();
        for (int i = 0; i < 2; i++) {
            Object[] r = RARE[Math.floorMod(vendorIndex * 2 + i, RARE.length)];
            ItemStack st = new ItemStack((Item) r[0]);
            out.add(new CaravanCatalog.Offer("item", st, (int) r[1], (int) r[2], "royal_" + vendorIndex + "_" + i, (int) r[1]));
        }
        return out;
    }

    // ---------------------------------------------------------------------------------------------------------------

    public static void init() {
        HhEvents.SERVER_TICK_END.register(s -> { if (s.getTickCount() % 20 == 0) get(s).tick(s); });
        HhEvents.USE_BLOCK.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp) || !player.isShiftKeyDown()) return InteractionResult.PASS;
            if (!(level.getBlockState(hit.getBlockPos()).getBlock() instanceof MarketStallBlock)) return InteractionResult.PASS;
            RoyalFair f = get(sp.level().getServer());
            if (f.state() != ACTIVE) return InteractionResult.PASS;
            Settlement host = f.hostTown(sp.level().getServer());
            if (host == null || !host.civic.markets.contains(hit.getBlockPos())) return InteractionResult.PASS;
            if (sp.getItemInHand(hand).isEmpty()) return InteractionResult.PASS;
            f.enter(sp, sp.getItemInHand(hand));
            return InteractionResult.SUCCESS;
        });
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm").then(Commands.literal("fair")
                .executes(c -> { info(c.getSource()); return 1; })
                .then(Commands.literal("enter").executes(c -> {
                    ServerPlayer p = c.getSource().getPlayerOrException();
                    RoyalFair f = get(c.getSource().getServer());
                    if (f.state() != ACTIVE) { c.getSource().sendFailure(text("fair_none")); return 0; }
                    return f.enter(p, p.getMainHandItem()) ? 1 : 0;
                }))
                .then(Commands.literal("bid").then(Commands.argument("marks", LongArgumentType.longArg(1)).executes(c ->
                        get(c.getSource().getServer()).bid(c.getSource().getPlayerOrException(), LongArgumentType.getLong(c, "marks")) ? 1 : 0)))
                .then(Commands.literal("start").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> get(c.getSource().getServer()).start(c.getSource().getServer(), null) ? 1 : 0)
                        .then(Commands.argument("town", StringArgumentType.greedyString())
                                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                                        SettlementManager.get(c.getSource().getServer()).all().stream().map(t -> t.displayName().getString()), b))
                                .executes(c -> {
                                    String name = StringArgumentType.getString(c, "town");
                                    Settlement t = SettlementManager.get(c.getSource().getServer()).all().stream()
                                            .filter(x -> x.displayName().getString().equalsIgnoreCase(name)).findFirst().orElse(null);
                                    if (t == null) { c.getSource().sendFailure(text("fair_no_town", name)); return 0; }
                                    return get(c.getSource().getServer()).start(c.getSource().getServer(), t) ? 1 : 0;
                                })))
                .then(Commands.literal("stop").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .executes(c -> { get(c.getSource().getServer()).end(c.getSource().getServer()); return 1; })))));
    }

    private static void info(CommandSourceStack src) {
        MinecraftServer server = src.getServer();
        RoyalFair f = get(server);
        Settlement host = f.hostTown(server);
        switch (f.state()) {
            case ACTIVE -> src.sendSystemMessage(text("fair_info_active", host == null ? "-" : host.displayName(),
                    Math.max(0, (f.data.getLongOr("end", 0) - System.currentTimeMillis()) / 60000)));
            case ANNOUNCED -> src.sendSystemMessage(text("fair_info_announced", host == null ? "-" : host.displayName(),
                    Math.max(0, (f.data.getLongOr("startTick", 0) - server.overworld().getGameTime()) / 1200)));
            default -> src.sendSystemMessage(text("fair_info_idle", ServerConfig.royalFairBid));
        }
        CompoundTag bids = f.data.getCompoundOrEmpty("bids");
        for (String k : bids.keySet()) {
            Settlement t = SettlementManager.get(server).byId(UUID.fromString(k));
            if (t != null) src.sendSystemMessage(text("fair_bid_line", t.displayName(), bids.getCompoundOrEmpty(k).getLongOr("marks", 0)));
        }
        if (f.state() == ACTIVE) for (String c : CONTESTS) {
            List<CompoundTag> top = f.top(c);
            for (int i = 0; i < top.size(); i++)
                src.sendSystemMessage(text("fair_entry_line", text("contest_" + c), i + 1, top.get(i).getStringOr("name", "?"), top.get(i).getLongOr("v", 0)));
        }
    }

    private @Nullable Settlement hostTown(MinecraftServer server) {
        UUID h = host();
        return h == null ? null : SettlementManager.get(server).byId(h);
    }

    static boolean inWindow() {
        int h = LocalTime.now().getHour();
        int from = ServerConfig.eventHourFrom, to = ServerConfig.eventHourTo;
        return from == to || (from < to ? h >= from && h < to : h >= from || h < to);
    }

    private void tick(MinecraftServer server) {
        long gt = server.overworld().getGameTime();
        switch (state()) {
            case IDLE -> {
                KingdomSeason season = KingdomSeason.get(server);
                if (data.getIntOr("season", 0) == season.number()) return;
                if (System.currentTimeMillis() - season.start() < season.length() / 2 || !inWindow()) return;
                Settlement host = chooseHost(server);
                data.putInt("season", season.number());
                if (host == null) { refundBids(server, null); setDirty(); return; }
                data.putString("host", host.id.toString());
                data.putInt("state", ANNOUNCED);
                data.putLong("startTick", gt + 24000);
                refundBids(server, host.id);
                setDirty();
                KingdomNews.announce(server, "fair_announce", host.displayName(), host.center.getX(), host.center.getZ());
            }
            case ANNOUNCED -> {
                if (gt >= data.getLongOr("startTick", 0)) {
                    Settlement host = hostTown(server);
                    if (host == null || !begin(server, host)) { data.putInt("state", IDLE); data.remove("host"); setDirty(); }
                }
            }
            case ACTIVE -> {
                Settlement host = hostTown(server);
                if (host == null || System.currentTimeMillis() >= data.getLongOr("end", 0)) { end(server); return; }
                ServerLevel level = server.getLevel(host.dimension);
                if (level == null) return;
                // the caravan and its fair stay as long as the royal fair runs
                if (host.civic.caravanEnd < gt + 400) host.civic.caravanEnd = gt + 400;
                if (host.fair.active && host.fair.endTick < gt + 400) host.fair.endTick = gt + 400;
            }
            default -> {}
        }
    }

    /** The highest bid of an eligible town, else the best ranked eligible town. */
    @Nullable Settlement chooseHost(MinecraftServer server) {
        SettlementManager m = SettlementManager.get(server);
        Settlement best = null;
        long top = 0;
        CompoundTag bids = data.getCompoundOrEmpty("bids");
        for (String k : bids.keySet()) {
            Settlement t = m.byId(UUID.fromString(k));
            long v = bids.getCompoundOrEmpty(k).getLongOr("marks", 0);
            if (t != null && Fair.eligible(t) && v > top) { top = v; best = t; }
        }
        if (best != null) return best;
        for (KingdomSeason.Score sc : KingdomSeason.get(server).ranking(server)) if (Fair.eligible(sc.town())) return sc.town();
        return null;
    }

    /** A town owner bids marks from the auction account into the state treasury to host the next royal fair. */
    public boolean bid(ServerPlayer p, long marks) {
        MinecraftServer server = p.level().getServer();
        Settlement t = KingdomSeason.home(server, p.getUUID());
        if (state() != IDLE) { p.sendSystemMessage(text("fair_bid_closed").copy().withStyle(ChatFormatting.RED)); return false; }
        if (t == null || !Fair.eligible(t)) { p.sendSystemMessage(text("fair_bid_town").copy().withStyle(ChatFormatting.RED)); return false; }
        CompoundTag bids = data.getCompoundOrEmpty("bids");
        CompoundTag row = bids.getCompoundOrEmpty(t.id.toString());
        long total = row.getLongOr("marks", 0) + marks;
        if (total < ServerConfig.royalFairBid) {
            p.sendSystemMessage(text("fair_bid_low", ServerConfig.royalFairBid).copy().withStyle(ChatFormatting.RED));
            return false;
        }
        if (!StateTreasury.collect(server, p.getUUID(), marks, "fair_bid")) {
            p.sendSystemMessage(text("fair_bid_money", marks).copy().withStyle(ChatFormatting.RED));
            return false;
        }
        row.putLong("marks", total);
        row.putString("payer", p.getUUID().toString());
        bids.put(t.id.toString(), row);
        data.put("bids", bids);
        setDirty();
        p.sendSystemMessage(text("fair_bid_ok", t.displayName(), total).copy().withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** Every bid but the winner's goes back to its payer's auction account. */
    private void refundBids(MinecraftServer server, @Nullable UUID winner) {
        CompoundTag bids = data.getCompoundOrEmpty("bids");
        for (String k : bids.keySet()) {
            if (winner != null && winner.toString().equals(k)) continue;
            CompoundTag row = bids.getCompoundOrEmpty(k);
            String payer = row.getStringOr("payer", "");
            long v = row.getLongOr("marks", 0);
            if (!payer.isEmpty() && v > 0) StateTreasury.pay(server, UUID.fromString(payer), v, "fair_refund");
        }
        data.remove("bids");
        setDirty();
    }

    /** Starts the royal fair now (operator command, or announced fair due). {@code host == null}: choose one. */
    public boolean start(MinecraftServer server, @Nullable Settlement host) {
        if (state() == ACTIVE) return false;
        if (host == null) host = chooseHost(server);
        if (host == null || !Fair.eligible(host)) return false;
        refundBids(server, host.id);
        data.putString("host", host.id.toString());
        data.putInt("season", KingdomSeason.get(server).number());
        return begin(server, host);
    }

    private boolean begin(MinecraftServer server, Settlement host) {
        ServerLevel level = server.getLevel(host.dimension);
        if (level == null || !Fair.eligible(host)) return false;
        if (host.civic.caravanHere(level.getGameTime())) Caravan.depart(level, host);
        data.putInt("state", ACTIVE);   // before the caravan: its vendors already sell the rare goods
        data.putLong("end", System.currentTimeMillis() + ServerConfig.royalFairMinutes * 60000L);
        data.putLong("turnover", StateTreasury.get(server).turnover());
        data.remove("entries");
        setDirty();
        Caravan.arrive(level, host);
        if (!host.fair.active) {   // no stall could take a vendor
            data.putInt("state", IDLE);
            data.remove("host");
            Caravan.depart(level, host);
            setDirty();
            return false;
        }
        long ticks = ServerConfig.royalFairMinutes * 1200L;
        host.civic.caravanEnd = level.getGameTime() + ticks;
        host.fair.endTick = level.getGameTime() + ticks;
        SettlementService.manager(level).setDirty();
        KingdomNews.announce(server, "fair_start", host.displayName(), host.center.getX(), host.center.getZ(), ServerConfig.royalFairMinutes);
        return true;
    }

    // ---- contests -------------------------------------------------------------------------------------------------

    /** Contest and value of an entry (count of one crop / fish; nutrition plus saturation ×10 of a dish), or null. */
    static @Nullable Map.Entry<String, Long> judge(ItemStack st) {
        if (st.isEmpty()) return null;
        if (CROPS.contains(st.getItem())) return Map.entry("harvest", (long) st.getCount());
        if (st.is(ItemTags.FISHES)) return Map.entry("catch", (long) st.getCount());
        FoodProperties food = st.get(DataComponents.FOOD);
        if (food != null) return Map.entry("dish", (long) Math.round((food.nutrition() + food.saturation()) * 10));
        return null;
    }

    /** Hands an entry in: kept only when better than the player's own earlier entry in that contest. */
    public boolean enter(ServerPlayer p, ItemStack hand) {
        var j = judge(hand);
        if (j == null) { p.sendSystemMessage(text("fair_enter_bad").copy().withStyle(ChatFormatting.RED)); return false; }
        CompoundTag entries = data.getCompoundOrEmpty("entries");
        CompoundTag contest = entries.getCompoundOrEmpty(j.getKey());
        CompoundTag mine = contest.getCompoundOrEmpty(p.getUUID().toString());
        if (mine.getLongOr("v", 0) >= j.getValue()) {
            p.sendSystemMessage(text("fair_enter_worse", text("contest_" + j.getKey()), mine.getLongOr("v", 0)).copy().withStyle(ChatFormatting.YELLOW));
            return false;
        }
        mine.putLong("v", j.getValue());
        mine.putString("name", p.getScoreboardName());
        mine.putLong("at", p.level().getGameTime());
        contest.put(p.getUUID().toString(), mine);
        entries.put(j.getKey(), contest);
        data.put("entries", entries);
        setDirty();
        hand.shrink("dish".equals(j.getKey()) ? 1 : hand.getCount());
        p.sendSystemMessage(text("fair_enter_ok", text("contest_" + j.getKey()), j.getValue()).copy().withStyle(ChatFormatting.GOLD));
        return true;
    }

    /** The best three entries of a contest (earlier entry wins a tie). */
    List<CompoundTag> top(String contest) {
        CompoundTag c = data.getCompoundOrEmpty("entries").getCompoundOrEmpty(contest);
        List<CompoundTag> rows = new ArrayList<>();
        for (String k : c.keySet()) {
            CompoundTag r = c.getCompoundOrEmpty(k).copy();
            r.putString("id", k);
            rows.add(r);
        }
        rows.sort(Comparator.comparingLong((CompoundTag r) -> -r.getLongOr("v", 0)).thenComparingLong(r -> r.getLongOr("at", 0)));
        return rows.subList(0, Math.min(3, rows.size()));
    }

    /** Ends the fair: contest prizes, the host's renown and share, the caravan leaves. */
    public void end(MinecraftServer server) {
        if (state() != ACTIVE) {
            data.putInt("state", IDLE);
            data.remove("host");
            setDirty();
            return;
        }
        Settlement host = hostTown(server);
        KingdomSeason season = KingdomSeason.get(server);
        for (String c : CONTESTS) {
            List<CompoundTag> top = top(c);
            for (int i = 0; i < top.size(); i++) {
                UUID id = UUID.fromString(top.get(i).getStringOr("id", ""));
                season.add(server, KingdomSeason.home(server, id), "events", PLACE_POINTS[i]);
                long prize = (long) ServerConfig.royalFairPrize * PLACE_SHARE[i] / 100;
                boolean paid = prize > 0 && StateTreasury.pay(server, id, prize, "fair_prize");
                KingdomNews.add(server, "fair_winner", text("contest_" + c), i + 1, top.get(i).getStringOr("name", "?"), paid ? prize : 0);
            }
        }
        if (host != null) {
            long turnover = StateTreasury.get(server).turnover() - data.getLongOr("turnover", 0);
            long share = turnover * ServerConfig.royalFairShare / 100;
            if (share > 0) StateTreasury.pay(server, host.owner, share, "fair_share");
            host.addRenown(ServerConfig.royalFairRenown);
            season.add(server, host, "events", PLACE_POINTS[0]);
            ServerLevel level = server.getLevel(host.dimension);
            if (level != null) Caravan.depart(level, host);
            KingdomNews.announce(server, "fair_end", host.displayName(), turnover, Math.max(0, share));
        }
        data.putInt("state", IDLE);
        data.remove("host");
        data.remove("entries");
        setDirty();
    }
}
