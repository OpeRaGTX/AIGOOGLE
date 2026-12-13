package io.github.operagtx.hearthholm.town.orders;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Net;
import io.github.operagtx.hearthholm.network.Payloads.ContractAction;
import io.github.operagtx.hearthholm.network.Payloads.ContractRow;
import io.github.operagtx.hearthholm.network.Payloads.ContractView;
import io.github.operagtx.hearthholm.platform.HhEvents;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.auction.AuctionState;
import io.github.operagtx.hearthholm.town.kingdom.KingdomNews;
import io.github.operagtx.hearthholm.town.kingdom.KingdomSeason;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.world.village.VillageTrade;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * ORD1: the kingdom's order board. A player posts a contract (goods, amount, payment in marks, days to deliver); the payment
 * is frozen on their auction account. One town takes it and delivers in parts, from a member's inventory or the town
 * warehouse; the goods go to the customer's auction mailbox and each part is paid at once. If the deadline passes the
 * executor keeps what was paid, the rest goes back to the customer and the town loses honour.
 */
public final class KingdomOrders extends SavedData {
    public static final int OPEN = 0, TAKEN = 1, DONE = 2, FAILED = 3, CANCELLED = 4, EXPIRED = 5;
    public static final int MAX_CUSTOMER = 5, MAX_EXECUTOR = 3, MAX_DAYS = 14, OPEN_DAYS = 14, KEEP_DAYS = 3;
    public static final int MAX_COUNT = 27 * 64, HONOR_FAIL = -5;
    public static final long MAX_PAY = 1_000_000L;

    public record Contract(long id, UUID customer, String customerName, ItemStack proto, int wanted, int delivered,
                           long pay, long paid, int days, long created, long due, Optional<UUID> executor,
                           String executorName, int state, long closed) {
        static final Codec<Contract> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.LONG.fieldOf("id").forGetter(Contract::id),
                UUIDUtil.CODEC.fieldOf("customer").forGetter(Contract::customer),
                Codec.STRING.fieldOf("customerName").forGetter(Contract::customerName),
                ItemStack.CODEC.fieldOf("proto").forGetter(Contract::proto),
                Codec.INT.fieldOf("wanted").forGetter(Contract::wanted),
                Codec.INT.fieldOf("delivered").forGetter(Contract::delivered),
                Codec.LONG.fieldOf("pay").forGetter(Contract::pay),
                Codec.LONG.fieldOf("paid").forGetter(Contract::paid),
                Codec.INT.fieldOf("days").forGetter(Contract::days),
                Codec.LONG.fieldOf("created").forGetter(Contract::created),
                Codec.LONG.fieldOf("due").forGetter(Contract::due),
                UUIDUtil.CODEC.optionalFieldOf("executor").forGetter(Contract::executor),
                Codec.STRING.fieldOf("executorName").forGetter(Contract::executorName),
                Codec.INT.fieldOf("state").forGetter(Contract::state),
                Codec.LONG.fieldOf("closed").forGetter(Contract::closed)
        ).apply(i, Contract::new));

        public boolean active() { return state == OPEN || state == TAKEN; }

        /** Marks owed for {@code n} delivered items: proportional, the last part rounds up to the full payment. */
        long owed(int n) { return n >= wanted ? pay : pay * n / wanted; }

        Contract with(int delivered, long paid, Optional<UUID> executor, String executorName, long due, int state, long closed) {
            return new Contract(id, customer, customerName, proto, wanted, delivered, pay, paid, days, created, due,
                    executor, executorName, state, closed);
        }
    }

    public static final Codec<KingdomOrders> CODEC = RecordCodecBuilder.create(i -> i.group(
            Contract.CODEC.listOf().fieldOf("contracts").forGetter(o -> List.copyOf(o.contracts.values())),
            Codec.LONG.fieldOf("nextId").forGetter(o -> o.nextId)
    ).apply(i, KingdomOrders::new));
    private static final SavedDataType<KingdomOrders> TYPE = new SavedDataType<>(Hearthholm.id("kingdom_orders"),
            () -> new KingdomOrders(List.of(), 1), CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final Map<Long, Contract> contracts = new LinkedHashMap<>();
    private long nextId;
    /** The board each player opened last: actions from the screen must come from near it. */
    private static final Map<UUID, GlobalPos> OPENED = new HashMap<>();

    private KingdomOrders(List<Contract> list, long nextId) {
        for (Contract c : list) contracts.put(c.id, c);
        this.nextId = nextId;
    }

    public static KingdomOrders get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public static long day(MinecraftServer server) { return SettlementService.day(server.overworld()); }

    public List<Contract> all() { return List.copyOf(contracts.values()); }
    public @Nullable Contract byId(long id) { return contracts.get(id); }

    private void put(Contract c) { contracts.put(c.id, c); setDirty(); }

    private static Component text(String key, Object... args) {
        return Component.translatable("gui.hearthholm.contracts." + key, args);
    }

    // ---- rules --------------------------------------------------------------------------------------------------

    /** Posts a contract for the goods in {@code proto}; null = done, otherwise the reason (a lang key suffix). */
    public static @Nullable String create(ServerPlayer p, ItemStack proto, int count, long pay, int days) {
        var server = p.level().getServer();
        var o = get(server);
        if (proto.isEmpty() || proto.is(ModItems.HEARTH_MARK)) return "err_item";
        if (count < 1 || count > MAX_COUNT) return "err_count";
        if (pay < 1 || pay > MAX_PAY) return "err_pay";
        if (days < 1 || days > MAX_DAYS) return "err_days";
        if (o.contracts.values().stream().filter(c -> c.active() && c.customer.equals(p.getUUID())).count() >= MAX_CUSTOMER)
            return "err_limit";
        if (!AuctionState.get(server).hold(p.getUUID(), pay)) return "err_money";
        var c = new Contract(o.nextId++, p.getUUID(), p.getGameProfile().name(), proto.copyWithCount(1), count, 0, pay, 0,
                days, day(server), 0, Optional.empty(), "", OPEN, 0);
        o.put(c);
        KingdomNews.add(server, "contract_new", c.customerName, count, c.proto.getHoverName(), pay);
        return null;
    }

    public static @Nullable String take(ServerPlayer p, long id) {
        var server = p.level().getServer();
        var o = get(server);
        Contract c = o.contracts.get(id);
        if (c == null || c.state != OPEN) return "err_gone";
        Settlement town = KingdomSeason.home(server, p.getUUID());
        if (town == null) return "err_town";
        if (c.customer.equals(p.getUUID()) || SettlementService.isOwnerOrCoOwner(town, c.customer)) return "err_own";
        if (o.contracts.values().stream().filter(x -> x.state == TAKEN && x.executor.equals(Optional.of(town.id))).count() >= MAX_EXECUTOR)
            return "err_busy";
        o.put(c.with(0, 0, Optional.of(town.id), town.displayName().getString(), day(server) + c.days, TAKEN, 0));
        notify(server, c.customer, text("taken_note", c.proto.getHoverName(), town.displayName()));
        return null;
    }

    /** Delivers what is still owed, from the player's inventory or (warehouse) the town's storage. */
    public static @Nullable String deliver(ServerPlayer p, long id, boolean warehouse) {
        var server = p.level().getServer();
        var o = get(server);
        Contract c = o.contracts.get(id);
        if (c == null || c.state != TAKEN) return "err_gone";
        Settlement town = SettlementManager.get(server).byId(c.executor.orElse(null));
        if (town == null || !SettlementService.isOwnerOrCoOwner(town, p.getUUID())) return "err_not_yours";
        if (day(server) > c.due) return "err_late";
        int need = c.wanted - c.delivered;
        ItemStack got = warehouse ? fromWarehouse(server, town, c.proto, need) : fromInventory(p.getInventory(), c.proto, need);
        if (got.isEmpty()) return warehouse ? "err_no_goods_store" : "err_no_goods";
        var auction = AuctionState.get(server);
        int n = got.getCount();
        long owed = c.owed(c.delivered + n) - c.paid;
        if (owed > 0 && !auction.payHeld(c.customer, p.getUUID(), owed)) {   // should never happen: put the goods back
            if (warehouse) giveBack(server, town, got); else VillageTrade.giveStack(p, p.level(), got);
            return "err_money";
        }
        int max = got.getMaxStackSize();
        while (!got.isEmpty()) auction.deliver(c.customer, got.split(max));
        boolean done = c.delivered + n >= c.wanted;
        o.put(c.with(c.delivered + n, c.paid + Math.max(0, owed), c.executor, c.executorName, c.due,
                done ? DONE : TAKEN, done ? day(server) : 0));
        if (owed > 0) KingdomSeason.trade(server, c.customer, p.getUUID(), owed);
        notify(server, c.customer, text("delivered_note", n, c.proto.getHoverName(), c.executorName, c.delivered + n, c.wanted));
        if (done) KingdomNews.add(server, "contract_done", c.executorName, c.wanted, c.proto.getHoverName(), c.customerName, c.pay);
        p.sendSystemMessage(text("delivered", n, c.proto.getHoverName(), Math.max(0, owed)).copy().withStyle(ChatFormatting.GOLD));
        return null;
    }

    /** The customer (or an operator) withdraws a contract nobody has taken yet; the payment is unfrozen. */
    public static @Nullable String cancel(ServerPlayer p, long id) {
        var server = p.level().getServer();
        var o = get(server);
        Contract c = o.contracts.get(id);
        if (c == null || c.state != OPEN) return "err_gone";
        if (!c.customer.equals(p.getUUID()) && !Commands.LEVEL_GAMEMASTERS.check(p.permissions())) return "err_not_yours";
        AuctionState.get(server).unhold(c.customer, c.pay);
        o.put(c.with(0, 0, Optional.empty(), "", 0, CANCELLED, day(server)));
        return null;
    }

    static ItemStack fromInventory(Inventory inv, ItemStack proto, int need) {
        ItemStack out = ItemStack.EMPTY;
        for (int i = 0; i < Inventory.INVENTORY_SIZE && need > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || !ItemStack.isSameItemSameComponents(s, proto)) continue;
            ItemStack part = s.split(Math.min(need, s.getCount()));
            need -= part.getCount();
            if (out.isEmpty()) out = part; else out.grow(part.getCount());
        }
        inv.setChanged();
        return out;
    }

    static ItemStack fromWarehouse(MinecraftServer server, Settlement town, ItemStack proto, int need) {
        var level = server.getLevel(town.dimension);
        if (level == null) return ItemStack.EMPTY;
        var boxes = Storage.resolve(level, town.storagePositions());
        ItemStack out = ItemStack.EMPTY;
        while (need > 0) {
            ItemStack part = Storage.take(boxes, s -> ItemStack.isSameItemSameComponents(s, proto), need);
            if (part.isEmpty()) break;
            need -= part.getCount();
            if (out.isEmpty()) out = part; else out.grow(part.getCount());
        }
        return out;
    }

    private static void giveBack(MinecraftServer server, Settlement town, ItemStack goods) {
        var level = server.getLevel(town.dimension);
        if (level != null) Storage.insert(Storage.resolve(level, town.storagePositions()), goods);
    }

    private static void notify(MinecraftServer server, UUID player, Component msg) {
        ServerPlayer online = server.getPlayerList().getPlayer(player);
        if (online != null) online.sendSystemMessage(msg.copy().withStyle(ChatFormatting.GOLD));
    }

    /** Deadlines: a taken contract past its day fails, an untaken one expires; finished ones are kept a few days. */
    public static void tick(MinecraftServer server) {
        var o = get(server);
        long today = day(server);
        var auction = AuctionState.get(server);
        for (Contract c : List.copyOf(o.contracts.values())) {
            if (c.state == TAKEN && today > c.due) {
                auction.unhold(c.customer, c.pay - c.paid);
                o.put(c.with(c.delivered, c.paid, c.executor, c.executorName, c.due, FAILED, today));
                c.executor.ifPresent(t -> War.addHonor(server, t, HONOR_FAIL));
                KingdomNews.add(server, "contract_failed", c.executorName, c.proto.getHoverName(), c.customerName);
                notify(server, c.customer, text("failed_note", c.proto.getHoverName(), c.executorName, c.pay - c.paid));
            } else if (c.state == OPEN && today > c.created + OPEN_DAYS) {
                auction.unhold(c.customer, c.pay);
                o.put(c.with(0, 0, Optional.empty(), "", 0, EXPIRED, today));
            } else if (!c.active() && today > c.closed + KEEP_DAYS) {
                o.contracts.remove(c.id);
                o.setDirty();
            }
        }
    }

    // ---- board and screen ---------------------------------------------------------------------------------------

    public static void open(ServerPlayer p, GlobalPos board) {
        OPENED.put(p.getUUID(), board);
        send(p, "");
    }

    public static void send(ServerPlayer p, String msg) {
        var server = p.level().getServer();
        var o = get(server);
        Settlement home = KingdomSeason.home(server, p.getUUID());
        boolean op = Commands.LEVEL_GAMEMASTERS.check(p.permissions());
        long today = day(server);
        List<ContractRow> rows = new ArrayList<>();
        for (Contract c : o.contracts.values()) {
            boolean mine = c.customer.equals(p.getUUID());
            boolean ours = home != null && c.executor.equals(Optional.of(home.id));
            if (!c.active() && !mine && !ours) continue;
            int flags = (mine ? 1 : 0)
                    | (c.state == OPEN && home != null && !mine && !SettlementService.isOwnerOrCoOwner(home, c.customer) ? 2 : 0)
                    | (c.state == TAKEN && ours ? 4 : 0)
                    | (c.state == OPEN && (mine || op) ? 8 : 0);
            long left = c.state == TAKEN ? c.due - today : c.state == OPEN ? c.created + OPEN_DAYS - today : 0;
            rows.add(new ContractRow(c.id, c.proto, c.wanted, c.delivered, c.pay, c.paid, c.customerName, c.executorName,
                    c.state, (int) Math.max(0, left), c.days, flags));
        }
        rows.sort(Comparator.comparingInt((ContractRow r) -> r.state() > TAKEN ? 1 : 0).thenComparingLong(ContractRow::id));
        if (rows.size() > 64) rows = rows.subList(0, 64);
        var auction = AuctionState.get(server);
        Net.send(p, new ContractView(auction.balance(p.getUUID()), auction.frozen(p.getUUID()),
                home == null ? "" : home.displayName().getString(), msg, rows, KingdomGoal.info(server, p.getUUID())));
    }

    public static void handle(ServerPlayer p, ContractAction a) {
        GlobalPos board = OPENED.get(p.getUUID());
        if (board == null || !board.dimension().equals(p.level().dimension())
                || p.distanceToSqr(Vec3.atCenterOf(board.pos())) > 64
                || !p.level().getBlockState(board.pos()).is(ModBlocks.CONTRACT_BOARD)) return;
        String err = switch (a.mode()) {
            case ContractAction.CREATE -> create(p, p.getMainHandItem(), a.count(), a.pay(), a.days());
            case ContractAction.TAKE -> take(p, a.id());
            case ContractAction.DELIVER -> deliver(p, a.id(), false);
            case ContractAction.DELIVER_STORE -> deliver(p, a.id(), true);
            case ContractAction.CANCEL -> cancel(p, a.id());
            case ContractAction.GOAL_GIVE -> KingdomGoal.contribute(p, false);
            case ContractAction.GOAL_GIVE_STORE -> KingdomGoal.contribute(p, true);
            default -> null;
        };
        if (err == null && (a.mode() == ContractAction.CREATE || a.mode() == ContractAction.DELIVER || a.mode() == ContractAction.DELIVER_STORE))
            io.github.operagtx.hearthholm.town.path.FounderPath.did(p, io.github.operagtx.hearthholm.town.path.FounderPath.CONTRACT);
        send(p, a.mode() == ContractAction.VIEW ? "" : err == null ? "ok" : err);
    }

    public static void init() {
        HhEvents.SERVER_TICK_END.register(s -> { if (s.getTickCount() % 200 == 0) { tick(s); KingdomGoal.tick(s); } });
        KingdomGoal.init();
        HhEvents.COMMANDS.register((dispatcher, ctx, env) -> dispatcher.register(Commands.literal("hearthholm")
                .then(Commands.literal("contracts").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("give").executes(c -> {
                            var p = c.getSource().getPlayerOrException();
                            VillageTrade.giveStack(p, p.level(), new ItemStack(ModBlocks.CONTRACT_BOARD));
                            return 1;
                        }))
                        .then(Commands.literal("list").executes(c -> {
                            var o = get(c.getSource().getServer());
                            for (Contract k : o.contracts.values())
                                c.getSource().sendSuccess(() -> text("line", k.id, k.customerName, k.wanted, k.proto.getHoverName(),
                                        k.delivered, k.pay, text("state_" + k.state), k.executorName), false);
                            return o.contracts.size();
                        })))));
    }
}
