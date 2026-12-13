package io.github.operagtx.hearthholm.town.orders;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Payloads.GoalInfo;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.auction.StateTreasury;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import io.github.operagtx.hearthholm.town.path.FounderPath;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * QST1: the kingdom task - an operator asks the whole server for N of one item by a day, with a reward pool from the
 * state treasury. Anyone hands goods in at the order board (from the inventory or the town warehouse); the goods go to the
 * operator's auction mailbox. Reaching the target pays the whole pool to the contributors by their share; the deadline
 * pays the share of the pool the kingdom earned (delivered / target).
 */
public final class KingdomGoal extends SavedData {
    public static final Codec<KingdomGoal> CODEC = CompoundTag.CODEC.xmap(KingdomGoal::new, KingdomGoal::save);
    private static final SavedDataType<KingdomGoal> TYPE = new SavedDataType<>(Hearthholm.id("kingdom_goal"),
            () -> new KingdomGoal(new CompoundTag()), CODEC, DataFixTypes.LEVEL);
    public static final int MAX_TARGET = 1_000_000, MAX_DAYS = 60, TOP = 5;

    boolean active;
    ItemStack proto = ItemStack.EMPTY;
    int target, delivered;
    long due, reward;
    @Nullable UUID owner;
    final LinkedHashMap<UUID, Integer> given = new LinkedHashMap<>();
    final Map<UUID, String> names = new HashMap<>();

    private KingdomGoal(CompoundTag t) {
        active = t.getBooleanOr("active", false);
        proto = t.getCompound("proto").flatMap(c -> ItemStack.CODEC.parse(NbtOps.INSTANCE, c).result()).orElse(ItemStack.EMPTY);
        target = t.getIntOr("target", 0);
        delivered = t.getIntOr("delivered", 0);
        due = t.getLongOr("due", 0);
        reward = t.getLongOr("reward", 0);
        owner = t.getString("owner").map(UUID::fromString).orElse(null);
        for (var e : t.getListOrEmpty("given")) if (e instanceof CompoundTag c) {
            UUID id = UUID.fromString(c.getStringOr("id", new UUID(0, 0).toString()));
            given.put(id, c.getIntOr("n", 0));
            names.put(id, c.getStringOr("name", "?"));
        }
        if (proto.isEmpty()) active = false;
    }

    private CompoundTag save() {
        var t = new CompoundTag();
        t.putBoolean("active", active);
        if (!proto.isEmpty()) ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, proto).result().ifPresent(c -> t.put("proto", c));
        t.putInt("target", target);
        t.putInt("delivered", delivered);
        t.putLong("due", due);
        t.putLong("reward", reward);
        if (owner != null) t.putString("owner", owner.toString());
        var list = new ListTag();
        given.forEach((id, n) -> {
            var c = new CompoundTag();
            c.putString("id", id.toString());
            c.putInt("n", n);
            c.putString("name", names.getOrDefault(id, "?"));
            list.add(c);
        });
        t.put("given", list);
        return t;
    }

    public static KingdomGoal get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean active() { return active; }
    public int delivered() { return delivered; }
    public int target() { return target; }
    /** Tests: move the deadline. */
    public void dueForTest(long day) { due = day; setDirty(); }

    public int given(UUID id) { return given.getOrDefault(id, 0); }

    static Component text(String key, Object... args) { return Component.translatable("kingdom.hearthholm.goal." + key, args); }

    /** Operator: a new task from the held item. Null on success, else an error key. */
    public static @Nullable String set(ServerPlayer op, ItemStack held, int count, int days, long reward) {
        var server = op.level().getServer();
        var g = get(server);
        if (g.active) return "err_goal_busy";
        if (held.isEmpty() || held.is(io.github.operagtx.hearthholm.registry.ModItems.HEARTH_MARK)) return "err_item";
        if (count < 1 || count > MAX_TARGET) return "err_count";
        if (days < 1 || days > MAX_DAYS) return "err_days";
        if (reward < 0 || reward > 0 && !StateTreasury.get(server).canPay(reward)) return "err_goal_treasury";
        g.active = true;
        g.proto = held.copyWithCount(1);
        g.target = count;
        g.delivered = 0;
        g.due = KingdomOrders.day(server) + days;
        g.reward = reward;
        g.owner = op.getUUID();
        g.given.clear();
        g.names.clear();
        g.setDirty();
        KingdomNews.announce(server, "goal.news_new", count, g.proto.getHoverName(), days, reward);
        return null;
    }

    /** A player hands goods in; null on success, else an error key. */
    public static @Nullable String contribute(ServerPlayer p, boolean warehouse) {
        var server = p.level().getServer();
        var g = get(server);
        if (!g.active) return "err_goal_none";
        int need = g.target - g.delivered;
        ItemStack got;
        if (warehouse) {
            Settlement home = KingdomSeason.home(server, p.getUUID());
            if (home == null || !SettlementService.isOwnerOrCoOwner(home, p.getUUID())) return "err_town";
            got = KingdomOrders.fromWarehouse(server, home, g.proto, need);
        } else got = KingdomOrders.fromInventory(p.getInventory(), g.proto, need);
        if (got.isEmpty()) return warehouse ? "err_no_goods_store" : "err_no_goods";
        int n = got.getCount();
        if (g.owner != null) {
            var auction = AuctionState.get(server);
            int max = got.getMaxStackSize();
            while (!got.isEmpty()) auction.deliver(g.owner, got.split(max));
        }
        g.delivered += n;
        g.given.merge(p.getUUID(), n, Integer::sum);
        g.names.put(p.getUUID(), p.getGameProfile().name());
        g.setDirty();
        p.sendSystemMessage(text("given", n, g.proto.getHoverName(), g.delivered, g.target).copy().withStyle(ChatFormatting.GOLD));
        FounderPath.did(p, FounderPath.GOAL);
        if (g.delivered >= g.target) g.finish(server, true);
        return null;
    }

    /** Pays the earned part of the pool by share and closes the task. */
    void finish(MinecraftServer server, boolean reached) {
        long pool = reached ? reward : delivered <= 0 ? 0 : reward * Math.min(delivered, target) / target;
        long total = given.values().stream().mapToLong(Integer::longValue).sum();
        long paid = 0;
        if (pool > 0 && total > 0) for (var e : given.entrySet()) {
            long share = pool * e.getValue() / total;
            if (share > 0 && StateTreasury.pay(server, e.getKey(), share, "kingdom_goal")) {
                paid += share;
                ServerPlayer online = server.getPlayerList().getPlayer(e.getKey());
                if (online != null) online.sendSystemMessage(text("paid", share).copy().withStyle(ChatFormatting.GOLD));
            }
        }
        KingdomNews.announce(server, reached ? "goal.news_done" : "goal.news_over",
                delivered, target, proto.getHoverName(), given.size(), paid);
        active = false;
        given.clear();
        names.clear();
        setDirty();
    }

    public static void tick(MinecraftServer server) {
        var g = get(server);
        if (g.active && KingdomOrders.day(server) > g.due) g.finish(server, false);
    }

    public static GoalInfo info(MinecraftServer server, UUID viewer) {
        var g = get(server);
        if (!g.active) return GoalInfo.NONE;
        List<Map.Entry<UUID, Integer>> top = new ArrayList<>(g.given.entrySet());
        top.sort(Map.Entry.<UUID, Integer>comparingByValue().reversed());
        List<String> names = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        for (int i = 0; i < Math.min(TOP, top.size()); i++) {
            names.add(g.names.getOrDefault(top.get(i).getKey(), "?"));
            counts.add(top.get(i).getValue());
        }
        long left = Math.max(0, g.due - KingdomOrders.day(server));
        return new GoalInfo(true, g.proto, g.target, g.delivered, (int) left, g.reward, g.given(viewer), names, counts);
    }

    public static void init() {
        HhEvents.COMMANDS.register((d, ctx, env) -> d.register(Commands.literal("hearthholm").then(Commands.literal("goal")
                .then(Commands.literal("set").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("count", IntegerArgumentType.integer(1, MAX_TARGET))
                                .then(Commands.argument("days", IntegerArgumentType.integer(1, MAX_DAYS))
                                        .then(Commands.argument("reward", IntegerArgumentType.integer(0))
                                                .executes(c -> {
                                                    var p = c.getSource().getPlayerOrException();
                                                    String err = set(p, p.getMainHandItem(), IntegerArgumentType.getInteger(c, "count"),
                                                            IntegerArgumentType.getInteger(c, "days"), IntegerArgumentType.getInteger(c, "reward"));
                                                    if (err == null) return 1;
                                                    c.getSource().sendFailure(Component.translatable("gui.hearthholm.contracts." + err));
                                                    return 0;
                                                })))))
                .then(Commands.literal("cancel").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)).executes(c -> {
                    var g = get(c.getSource().getServer());
                    if (!g.active) return 0;
                    g.finish(c.getSource().getServer(), false);
                    return 1;
                }))
                .then(Commands.literal("info").executes(c -> {
                    var server = c.getSource().getServer();
                    var g = get(server);
                    c.getSource().sendSystemMessage(g.active
                            ? text("info", g.delivered, g.target, g.proto.getHoverName(), Math.max(0, g.due - KingdomOrders.day(server)), g.reward)
                            : text("info_none"));
                    return 1;
                })))));
    }
}
