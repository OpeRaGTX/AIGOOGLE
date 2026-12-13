package io.github.operagtx.hearthholm.network;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** All Hearthholm packets. Server → client open/refresh screens; client → server actions. */
public final class Payloads {
    private Payloads() {}

    /** mode: {@link #DEPOSIT} account -> treasury, {@link #WITHDRAW} treasury -> account, {@link #TAKE} treasury -> marks in the inventory (TRS2). */
    public record TreasuryAction(int mode, int amount) implements CustomPacketPayload {
        public static final int DEPOSIT = 0, WITHDRAW = 1, TAKE = 2;
        public static final Type<TreasuryAction> TYPE = new Type<>(Hearthholm.id("state_treasury_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TreasuryAction> CODEC = StreamCodec.of(
                (b,a) -> b.writeVarInt(a.mode).writeVarInt(a.amount), b -> new TreasuryAction(b.readVarInt(), b.readVarInt()));
        @Override public Type<TreasuryAction> type() { return TYPE; }
    }

    // ---- TRN1/TRN2: tournaments ----------------------------------------------------------------------------
    public record TourneyAction(int mode, int format, long marks, boolean items, int side, List<java.util.UUID> picks) implements CustomPacketPayload {
        public static final int VIEW = 0, ANNOUNCE = 1, JOIN = 2, WITHDRAW = 3, BET = 4;
        public static final Type<TourneyAction> TYPE = new Type<>(Hearthholm.id("tourney_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TourneyAction> CODEC = StreamCodec.of((b, a) -> {
            b.writeVarInt(a.mode).writeVarInt(a.format).writeVarLong(a.marks).writeBoolean(a.items).writeVarInt(a.side);
            b.writeVarInt(a.picks.size());
            for (var u : a.picks) b.writeUUID(u);
        }, b -> {
            int mode = b.readVarInt(), format = b.readVarInt();
            long marks = b.readVarLong();
            boolean items = b.readBoolean();
            int side = b.readVarInt(), n = b.readVarInt();
            if (n < 0 || n > 3) throw new IllegalArgumentException("tourney picks");
            var picks = new java.util.ArrayList<java.util.UUID>();
            for (int i = 0; i < n; i++) picks.add(b.readUUID());
            return new TourneyAction(mode, format, marks, items, side, picks);
        });
        @Override public Type<TourneyAction> type() { return TYPE; }
    }

    /** NEW1: the founder's path - done steps (bit mask), the step just done (-1 none, 7 = whole path) and the marks it paid. */
    public record PathView(int done, int fresh, long marks, int daily, boolean dailyDone) implements CustomPacketPayload {
        public static final Type<PathView> TYPE = new Type<>(Hearthholm.id("path_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PathView> CODEC = StreamCodec.of(
                (b, v) -> b.writeVarInt(v.done).writeVarInt(v.fresh).writeVarLong(v.marks).writeVarInt(v.daily).writeBoolean(v.dailyDone),
                b -> new PathView(b.readVarInt(), b.readVarInt(), b.readVarLong(), b.readVarInt(), b.readBoolean()));
        @Override public Type<PathView> type() { return TYPE; }
    }

    public record TourneyFighter(java.util.UUID id, String name, String profession, int level, float hp, float max, boolean out) {}

    public record TourneySide(String player, String town, long marks, ItemStack items, long pool, List<TourneyFighter> fighters) {}

    /** flags: 1 can announce, 2 can join, 4 can withdraw, 8 bets open. */
    public record TourneyView(int phase, int format, int seconds, boolean arena, int flags, long myBetA, long myBetB, long balance,
                              String msg, String last, TourneySide a, TourneySide b, List<TourneyFighter> mine) implements CustomPacketPayload {
        public static final Type<TourneyView> TYPE = new Type<>(Hearthholm.id("tourney_view"));
        private static void fighters(RegistryFriendlyByteBuf b, List<TourneyFighter> list) {
            b.writeVarInt(list.size());
            for (var f : list) {
                b.writeUUID(f.id()); b.writeUtf(f.name()); b.writeUtf(f.profession()); b.writeVarInt(f.level());
                b.writeFloat(f.hp()); b.writeFloat(f.max()); b.writeBoolean(f.out());
            }
        }
        private static List<TourneyFighter> fighters(RegistryFriendlyByteBuf b) {
            int n = b.readVarInt();
            if (n < 0 || n > 64) throw new IllegalArgumentException("tourney fighters");
            var out = new java.util.ArrayList<TourneyFighter>();
            for (int i = 0; i < n; i++) out.add(new TourneyFighter(b.readUUID(), b.readUtf(), b.readUtf(), b.readVarInt(),
                    b.readFloat(), b.readFloat(), b.readBoolean()));
            return out;
        }
        private static void side(RegistryFriendlyByteBuf b, TourneySide s) {
            b.writeUtf(s.player()); b.writeUtf(s.town()); b.writeVarLong(s.marks());
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, s.items());
            b.writeVarLong(s.pool());
            fighters(b, s.fighters());
        }
        private static TourneySide side(RegistryFriendlyByteBuf b) {
            return new TourneySide(b.readUtf(), b.readUtf(), b.readVarLong(), ItemStack.OPTIONAL_STREAM_CODEC.decode(b), b.readVarLong(), fighters(b));
        }
        public static final StreamCodec<RegistryFriendlyByteBuf, TourneyView> CODEC = StreamCodec.of((b, v) -> {
            b.writeVarInt(v.phase).writeVarInt(v.format).writeVarInt(v.seconds).writeBoolean(v.arena).writeVarInt(v.flags);
            b.writeVarLong(v.myBetA).writeVarLong(v.myBetB).writeVarLong(v.balance);
            b.writeUtf(v.msg); b.writeUtf(v.last);
            side(b, v.a); side(b, v.b); fighters(b, v.mine);
        }, b -> new TourneyView(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readVarInt(),
                b.readVarLong(), b.readVarLong(), b.readVarLong(), b.readUtf(), b.readUtf(), side(b), side(b), fighters(b)));
        @Override public Type<TourneyView> type() { return TYPE; }
    }

    // ---- ORD1: the kingdom's order board -------------------------------------------------------------------
    public record ContractAction(int mode, long id, int count, long pay, int days) implements CustomPacketPayload {
        public static final int VIEW = 0, CREATE = 1, TAKE = 2, DELIVER = 3, DELIVER_STORE = 4, CANCEL = 5, GOAL_GIVE = 6, GOAL_GIVE_STORE = 7;
        public static final Type<ContractAction> TYPE = new Type<>(Hearthholm.id("contract_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ContractAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, ContractAction::mode, ByteBufCodecs.VAR_LONG, ContractAction::id,
                ByteBufCodecs.VAR_INT, ContractAction::count, ByteBufCodecs.VAR_LONG, ContractAction::pay,
                ByteBufCodecs.VAR_INT, ContractAction::days, ContractAction::new);
        @Override public Type<ContractAction> type() { return TYPE; }
    }

    /** flags: 1 = my contract, 2 = my town can take it, 4 = my town delivers it, 8 = I can cancel it. */
    public record ContractRow(long id, ItemStack proto, int wanted, int delivered, long pay, long paid, String customer,
                              String executor, int state, int daysLeft, int days, int flags) {}

    /** QST1: the kingdom task as the order board shows it. */
    public record GoalInfo(boolean active, ItemStack proto, int target, int delivered, int daysLeft, long reward, int mine,
                           List<String> topNames, List<Integer> topCounts) {
        public static final GoalInfo NONE = new GoalInfo(false, ItemStack.EMPTY, 0, 0, 0, 0, 0, List.of(), List.of());
        static void write(RegistryFriendlyByteBuf b, GoalInfo g) {
            b.writeBoolean(g.active);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(b, g.proto);
            b.writeVarInt(g.target).writeVarInt(g.delivered).writeVarInt(g.daysLeft).writeVarLong(g.reward).writeVarInt(g.mine);
            b.writeVarInt(g.topNames.size());
            for (int i = 0; i < g.topNames.size(); i++) { b.writeUtf(g.topNames.get(i)); b.writeVarInt(g.topCounts.get(i)); }
        }
        static GoalInfo read(RegistryFriendlyByteBuf b) {
            boolean active = b.readBoolean();
            ItemStack proto = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
            int target = b.readVarInt(), delivered = b.readVarInt(), left = b.readVarInt();
            long reward = b.readVarLong();
            int mine = b.readVarInt(), n = b.readVarInt();
            if (n < 0 || n > 16) throw new IllegalArgumentException("goal top size");
            var names = new java.util.ArrayList<String>(n);
            var counts = new java.util.ArrayList<Integer>(n);
            for (int i = 0; i < n; i++) { names.add(b.readUtf()); counts.add(b.readVarInt()); }
            return new GoalInfo(active, proto, target, delivered, left, reward, mine, names, counts);
        }
    }

    public record ContractView(long balance, long frozen, String town, String msg, List<ContractRow> rows, GoalInfo goal) implements CustomPacketPayload {
        public static final Type<ContractView> TYPE = new Type<>(Hearthholm.id("contract_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ContractView> CODEC = StreamCodec.of((b, v) -> {
            b.writeVarLong(v.balance).writeVarLong(v.frozen);
            b.writeUtf(v.town).writeUtf(v.msg).writeVarInt(v.rows.size());
            for (var r : v.rows) {
                b.writeVarLong(r.id);
                ItemStack.STREAM_CODEC.encode(b, r.proto);
                b.writeVarInt(r.wanted).writeVarInt(r.delivered).writeVarLong(r.pay).writeVarLong(r.paid);
                b.writeUtf(r.customer).writeUtf(r.executor);
                b.writeVarInt(r.state).writeVarInt(r.daysLeft).writeVarInt(r.days).writeVarInt(r.flags);
            }
            GoalInfo.write(b, v.goal);
        }, b -> {
            long balance = b.readVarLong(), frozen = b.readVarLong();
            String town = b.readUtf(), msg = b.readUtf();
            int n = b.readVarInt();
            if (n < 0 || n > 64) throw new IllegalArgumentException("contract page size");
            var rows = new java.util.ArrayList<ContractRow>(n);
            for (int i = 0; i < n; i++) rows.add(new ContractRow(b.readVarLong(), ItemStack.STREAM_CODEC.decode(b),
                    b.readVarInt(), b.readVarInt(), b.readVarLong(), b.readVarLong(), b.readUtf(), b.readUtf(),
                    b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
            return new ContractView(balance, frozen, town, msg, rows, GoalInfo.read(b));
        });
        @Override public Type<ContractView> type() { return TYPE; }
    }

    public record TreasuryView(long balance, long today, long season, long turnover, long tax, long account,
                               boolean authorized, boolean accepted, List<io.github.operagtx.hearthholm.town.auction.StateTreasury.Entry> entries)
            implements CustomPacketPayload {
        public static final Type<TreasuryView> TYPE = new Type<>(Hearthholm.id("state_treasury_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TreasuryView> CODEC = StreamCodec.of((b,v) -> {
            b.writeVarLong(v.balance).writeVarLong(v.today).writeVarLong(v.season).writeVarLong(v.turnover)
                    .writeVarLong(v.tax).writeVarLong(v.account).writeBoolean(v.authorized).writeBoolean(v.accepted);
            b.writeVarInt(v.entries.size());
            for (var e : v.entries) b.writeVarLong(e.day()).writeVarLong(e.amount()).writeUtf(e.reason());
        }, b -> {
            long balance = b.readVarLong(), today = b.readVarLong(), season = b.readVarLong();
            long turnover = b.readVarLong(), tax = b.readVarLong(), account = b.readVarLong();
            boolean authorized = b.readBoolean(), accepted = b.readBoolean();
            var entries = new java.util.ArrayList<io.github.operagtx.hearthholm.town.auction.StateTreasury.Entry>();
            for (int i = b.readVarInt(); i > 0; i--) entries.add(new io.github.operagtx.hearthholm.town.auction.StateTreasury.Entry(
                    b.readVarLong(), b.readVarLong(), b.readUtf()));
            return new TreasuryView(balance,today,season,turnover,tax,account,authorized,accepted,entries);
        });
        @Override public Type<TreasuryView> type() { return TYPE; }
    }

    public record AuctionAction(int menu, int action, long id, int count, long price) implements CustomPacketPayload {
        public static final int MARKET = 0, MINE = 1, DETAIL = 2, LIST = 3, BUY = 4, ORDER = 5,
                CANCEL_LOT = 6, CANCEL_ORDER = 7, DEPOSIT = 8, WITHDRAW = 9, CLAIM = 10, SELL = 11;
        public static final Type<AuctionAction> TYPE = new Type<>(Hearthholm.id("auction_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AuctionAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, AuctionAction::menu, ByteBufCodecs.VAR_INT, AuctionAction::action,
                ByteBufCodecs.VAR_LONG, AuctionAction::id, ByteBufCodecs.VAR_INT, AuctionAction::count,
                ByteBufCodecs.VAR_LONG, AuctionAction::price, AuctionAction::new);
        @Override public Type<AuctionAction> type() { return TYPE; }
    }

    public record AuctionRow(long id, ItemStack stack, int count, long price, String owner) {}

    public record AuctionView(int menu, int mode, int page, int pages, long balance, long frozen, int mail,
                              boolean accepted, double average, List<AuctionRow> rows) implements CustomPacketPayload {
        public static final Type<AuctionView> TYPE = new Type<>(Hearthholm.id("auction_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AuctionView> CODEC =
                StreamCodec.of(AuctionView::write, AuctionView::read);

        private static void write(RegistryFriendlyByteBuf b, AuctionView v) {
            b.writeVarInt(v.menu).writeVarInt(v.mode).writeVarInt(v.page).writeVarInt(v.pages);
            b.writeVarLong(v.balance).writeVarLong(v.frozen).writeVarInt(v.mail);
            b.writeBoolean(v.accepted).writeDouble(v.average).writeVarInt(v.rows.size());
            for (var r : v.rows) {
                b.writeVarLong(r.id);
                ItemStack.STREAM_CODEC.encode(b, r.stack);
                b.writeVarInt(r.count).writeVarLong(r.price).writeUtf(r.owner);
            }
        }

        private static AuctionView read(RegistryFriendlyByteBuf b) {
            int menu = b.readVarInt(), mode = b.readVarInt(), page = b.readVarInt(), pages = b.readVarInt();
            long balance = b.readVarLong(), frozen = b.readVarLong();
            int mail = b.readVarInt();
            boolean accepted = b.readBoolean();
            double average = b.readDouble();
            int n = b.readVarInt();
            if (n < 0 || n > 64) throw new IllegalArgumentException("auction page size");
            var rows = new java.util.ArrayList<AuctionRow>(n);
            for (int i = 0; i < n; i++) rows.add(new AuctionRow(b.readVarLong(), ItemStack.STREAM_CODEC.decode(b),
                    b.readVarInt(), b.readVarLong(), b.readUtf()));
            return new AuctionView(menu, mode, page, pages, balance, frozen, mail, accepted, average, rows);
        }
        @Override public Type<AuctionView> type() { return TYPE; }
    }

    public record OpenTownHall(Views.Settlement view) implements CustomPacketPayload {
        public static final Type<OpenTownHall> TYPE = new Type<>(Hearthholm.id("open_town_hall"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenTownHall> CODEC =
                Views.Settlement.CODEC.map(OpenTownHall::new, OpenTownHall::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenSettler(Views.Settler view) implements CustomPacketPayload {
        public static final Type<OpenSettler> TYPE = new Type<>(Hearthholm.id("open_settler"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenSettler> CODEC =
                Views.Settler.CODEC.map(OpenSettler::new, OpenSettler::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenWorkSite(Views.WorkSite view) implements CustomPacketPayload {
        public static final Type<OpenWorkSite> TYPE = new Type<>(Hearthholm.id("open_work_site"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenWorkSite> CODEC =
                Views.WorkSite.CODEC.map(OpenWorkSite::new, OpenWorkSite::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Town hall actions; see constants. */
    public record TownHallAction(BlockPos desk, int action, int arg, String text) implements CustomPacketPayload {
        public static final int REFRESH = 0, HIRE = 1, REROLL = 2, RESCAN = 3, RENAME = 4, OPEN_RESIDENT = 5, MINT = 6, FESTIVAL = 7, ALARM = 8,
                OWNERS = 9, ADD_OWNER = 10, REMOVE_OWNER = 11, START_QUEST = 12,   // wave K1: co-owners (text = player uuid)
                STORY = 13,   // wave N6: story button (arg = StoryUi.A_*)
                FEST_HANDIN = 14,   // wave F1: hand the crops in for the Harvest fair contest (no management rights needed, desk within 8 blocks)
                TOGGLE_TRAILS = 15,   // wave P1: toggle whether the mason paves trodden dirt into dirt_path
                TAKE_BALLAD = 16,   // wave B1: take a written-book copy of a ballad from the Town Hall Songbook
                FOUND_DISTRICT = 17,   // wave B2: found the next city district (Goals tab, top tier)
                COUNCIL_TOGGLE = 18,   // wave S1: switch a council area (arg = its bit) between the council and the player
                COUNCIL_BUILD = 19,    // wave S2: waiting council plan (0 = start now, 1 = cancel & reject plot)
                COUNCIL_BUDGET = 20,   // wave S4: caravan spending budget index in Balance.COUNCIL_TRADE_BUDGETS
                DOUBLE_SHIFT = 21,     // wave W5: toggle the double shift of a profession (text = profession id path)
                ADD_GUEST = 22, REMOVE_GUEST = 23;   // PROT1: guests may build on the town's land (text = player uuid)
        public static final Type<TownHallAction> TYPE = new Type<>(Hearthholm.id("town_hall_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TownHallAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TownHallAction::desk,
                ByteBufCodecs.VAR_INT, TownHallAction::action,
                ByteBufCodecs.VAR_INT, TownHallAction::arg,
                ByteBufCodecs.stringUtf8(256), TownHallAction::text,
                TownHallAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave K1: the "Owners" tab of the town hall: the founder, co-owners and the online players that can be added. */
    public record OwnerEntry(java.util.UUID id, String name) {
        public static final StreamCodec<RegistryFriendlyByteBuf, OwnerEntry> CODEC = StreamCodec.composite(
                net.minecraft.core.UUIDUtil.STREAM_CODEC, OwnerEntry::id,
                ByteBufCodecs.stringUtf8(64), OwnerEntry::name,
                OwnerEntry::new);
    }

    public record OwnersView(BlockPos desk, boolean founder, String founderName, List<OwnerEntry> coOwners, List<OwnerEntry> online,
                             List<OwnerEntry> guests) implements CustomPacketPayload {
        public static final Type<OwnersView> TYPE = new Type<>(Hearthholm.id("owners_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OwnersView> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OwnersView::desk,
                ByteBufCodecs.BOOL, OwnersView::founder,
                ByteBufCodecs.stringUtf8(64), OwnersView::founderName,
                OwnerEntry.CODEC.apply(ByteBufCodecs.list(64)), OwnersView::coOwners,
                OwnerEntry.CODEC.apply(ByteBufCodecs.list(64)), OwnersView::online,
                OwnerEntry.CODEC.apply(ByteBufCodecs.list(64)), OwnersView::guests,
                OwnersView::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record SettlerAction(int entityId, int action, String arg) implements CustomPacketPayload {
        public static final int REFRESH = 0, SET_PROFESSION = 1, DISMISS = 2, PROMOTE = 3, SET_SHIFT = 4, INVENTORY = 5, OPEN_REQUEST = 6, RETIRE = 7, COMPANION = 8, BUY_PERK = 9;
        public static final Type<SettlerAction> TYPE = new Type<>(Hearthholm.id("settler_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SettlerAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SettlerAction::entityId,
                ByteBufCodecs.VAR_INT, SettlerAction::action,
                ByteBufCodecs.stringUtf8(256), SettlerAction::arg,
                SettlerAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record WorkSiteAction(BlockPos pos, String key, int value) implements CustomPacketPayload {
        public static final String RESET = "__reset";
        /** Wave M2: the construction stake's "add the missing materials to the workshop orders" button. */
        public static final String ORDER_MISSING = "__order_missing";
        public static final Type<WorkSiteAction> TYPE = new Type<>(Hearthholm.id("work_site_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WorkSiteAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WorkSiteAction::pos,
                ByteBufCodecs.stringUtf8(64), WorkSiteAction::key,
                ByteBufCodecs.VAR_INT, WorkSiteAction::value,
                WorkSiteAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenOrders(Views.Orders view) implements CustomPacketPayload {
        public static final Type<OpenOrders> TYPE = new Type<>(Hearthholm.id("open_orders"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenOrders> CODEC =
                Views.Orders.CODEC.map(OpenOrders::new, OpenOrders::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Sets an order ("keep {@code amount} of {@code item}"); amount 0 removes it, -1 only refreshes. */
    public record OrderAction(BlockPos board, String item, int amount) implements CustomPacketPayload {
        public static final Type<OrderAction> TYPE = new Type<>(Hearthholm.id("order_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OrderAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OrderAction::board,
                ByteBufCodecs.stringUtf8(128), OrderAction::item,
                ByteBufCodecs.VAR_INT, OrderAction::amount,
                OrderAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenTrade(Views.Trade view) implements CustomPacketPayload {
        public static final Type<OpenTrade> TYPE = new Type<>(Hearthholm.id("open_trade"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenTrade> CODEC =
                Views.Trade.CODEC.map(OpenTrade::new, OpenTrade::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Trade with the caravan or fair vendor at {@code pos} (market stall or trader): buy offer {@code index}, or sell spare item {@code index}. */
    public record TradeAction(BlockPos pos, int action, int index, int vendorIndex) implements CustomPacketPayload {
        public static final int REFRESH = 0, BUY = 1, SELL = 2;
        public static final Type<TradeAction> TYPE = new Type<>(Hearthholm.id("trade_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TradeAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TradeAction::pos,
                ByteBufCodecs.VAR_INT, TradeAction::action,
                ByteBufCodecs.VAR_INT, TradeAction::index,
                ByteBufCodecs.VAR_INT, TradeAction::vendorIndex,
                TradeAction::new);

        public TradeAction(BlockPos pos, int action, int index) {
            this(pos, action, index, -1);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenBoard(Views.Board view) implements CustomPacketPayload {
        public static final Type<OpenBoard> TYPE = new Type<>(Hearthholm.id("open_board"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenBoard> CODEC =
                Views.Board.CODEC.map(OpenBoard::new, OpenBoard::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Bulletin board: hand in the items of quest {@code quest} or claim its reward. */
    public record BoardAction(BlockPos pos, int action, int quest) implements CustomPacketPayload {
        public static final int REFRESH = 0, DELIVER = 1, CLAIM = 2;
        public static final Type<BoardAction> TYPE = new Type<>(Hearthholm.id("board_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BoardAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, BoardAction::pos,
                ByteBufCodecs.VAR_INT, BoardAction::action,
                ByteBufCodecs.VAR_INT, BoardAction::quest,
                BoardAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- wave J2: map zones (generic; the miner of J3 reuses them with a layer Y) ----------------------------

    /** A rectangle of zone cells, inclusive corners. */
    public record Rect(int x0, int z0, int x1, int z1) {}

    /** Client asks for a fresh map snapshot of the zone of the work site at {@code pos} (throttled per player). */
    public record ZoneMapRequest(BlockPos pos, int layerY) implements CustomPacketPayload {
        public static final Type<ZoneMapRequest> TYPE = new Type<>(Hearthholm.id("zone_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneMapRequest> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ZoneMapRequest::pos,
                ByteBufCodecs.INT, ZoneMapRequest::layerY,
                ZoneMapRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** One marker on the map: kind {@link #SITE}, {@link #CHEST}, {@link #WAREHOUSE}, {@link #HALL}, {@link #BED_OPEN} or {@link #BED_CLOSED}. */
    public record MapMarker(int kind, int x, int z) {
        public static final int SITE = 0, CHEST = 1, WAREHOUSE = 2, HALL = 3, BED_OPEN = 4, BED_CLOSED = 5;
    }

    /**
     * The map of a zone: one byte per cell (vanilla map colour id * 4 + brightness, 0 = unknown), two flag bits per cell
     * ({@link #LOG}, {@link #LEAF}, packed four to a byte), the layer's zone bits, markers and the work-site view (options).
     */
    public record ZoneMapData(Views.WorkSite view, int layerY, int size, int cell, int originX, int originZ,
                              byte[] colors, byte[] flags, long[] zoneBits, List<MapMarker> markers,
                              long[] ghostUp, long[] ghostDown, MineInfo info, byte[] detail) implements CustomPacketPayload {
        public static final int LOG = 1, LEAF = 2;
        /** Layer-mode flags (wave J3), same two bits: an ore block at the layer; a painted cell the miner may not dig (red). */
        public static final int ORE = 1, BLOCKED = 2;
        public static final Type<ZoneMapData> TYPE = new Type<>(Hearthholm.id("zone_map_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneMapData> CODEC = StreamCodec.of(ZoneMapData::write, ZoneMapData::read);

        static void write(RegistryFriendlyByteBuf b, ZoneMapData d) {
            Views.WorkSite.CODEC.encode(b, d.view);
            b.writeInt(d.layerY);
            b.writeVarInt(d.size);
            b.writeVarInt(d.cell);
            b.writeInt(d.originX);
            b.writeInt(d.originZ);
            b.writeByteArray(d.colors);
            b.writeByteArray(d.flags);
            b.writeLongArray(d.zoneBits);
            b.writeVarInt(d.markers.size());
            for (MapMarker m : d.markers) { b.writeVarInt(m.kind); b.writeInt(m.x); b.writeInt(m.z); }
            b.writeLongArray(d.ghostUp);
            b.writeLongArray(d.ghostDown);
            b.writeInt(d.info.markerY); b.writeInt(d.info.minY); b.writeInt(d.info.maxY);
            b.writeVarInt(d.info.cells); b.writeVarInt(d.info.blocks); b.writeVarInt(d.info.seconds);
            b.writeByteArray(d.detail);
        }

        static ZoneMapData read(RegistryFriendlyByteBuf b) {
            Views.WorkSite view = Views.WorkSite.CODEC.decode(b);
            int layer = b.readInt(), size = b.readVarInt(), cell = b.readVarInt(), ox = b.readInt(), oz = b.readInt();
            byte[] colors = b.readByteArray(), flags = b.readByteArray();
            long[] bits = b.readLongArray();
            List<MapMarker> markers = new java.util.ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) markers.add(new MapMarker(b.readVarInt(), b.readInt(), b.readInt()));
            long[] up = b.readLongArray(), down = b.readLongArray();
            MineInfo info = new MineInfo(b.readInt(), b.readInt(), b.readInt(), b.readVarInt(), b.readVarInt(), b.readVarInt());
            byte[] detail = b.readByteArray();
            return new ZoneMapData(view, layer, size, cell, ox, oz, colors, flags, bits, markers, up, down, info, detail);
        }

        /** Wave VIS6: the block-resolution surface is there (side = size * cell, one pixel per block). */
        public boolean hasDetail() { return detail.length > 0 && detail.length == size * cell * size * cell; }

        /** The flag bits of cell {@code i}. */
        public int flag(int i) { return (flags[i >> 2] >> ((i & 3) * 2)) & 3; }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave J3: what the miner's map shows besides the layer: marker Y, world Y range and the plan summary (cells, blocks to dig, estimated seconds). */
    public record MineInfo(int markerY, int minY, int maxY, int cells, int blocks, int seconds) {
        public static final MineInfo NONE = new MineInfo(0, 0, 0, 0, 0, 0);
    }

    /**
     * A zone edit as a diff: {@link #SET} / {@link #CLEAR} the cell rectangles, {@link #CLEAR_ALL} cells of the layer or
     * {@link #CLEAR_EVERYTHING} (every layer, wave J3). {@code height} (1..4, 0 = default) is the dig height of painted cells.
     */
    public record ZoneEdit(BlockPos pos, int layerY, int op, List<Rect> rects, int height) implements CustomPacketPayload {
        public static final int SET = 0, CLEAR = 1, CLEAR_ALL = 2, CLEAR_EVERYTHING = 3;
        public static final int MAX_RECTS = 512;
        public static final Type<ZoneEdit> TYPE = new Type<>(Hearthholm.id("zone_edit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ZoneEdit> CODEC = StreamCodec.of(ZoneEdit::write, ZoneEdit::read);

        public ZoneEdit(BlockPos pos, int layerY, int op, List<Rect> rects) { this(pos, layerY, op, rects, 0); }

        static void write(RegistryFriendlyByteBuf b, ZoneEdit e) {
            b.writeBlockPos(e.pos);
            b.writeInt(e.layerY);
            b.writeVarInt(e.op);
            b.writeVarInt(e.rects.size());
            for (Rect r : e.rects) { b.writeVarInt(r.x0); b.writeVarInt(r.z0); b.writeVarInt(r.x1); b.writeVarInt(r.z1); }
            b.writeVarInt(e.height);
        }

        static ZoneEdit read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            int layer = b.readInt(), op = b.readVarInt();
            int n = Math.min(b.readVarInt(), MAX_RECTS + 1);
            List<Rect> rects = new java.util.ArrayList<>();
            for (int i = 0; i < n; i++) rects.add(new Rect(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
            return new ZoneEdit(pos, layer, op, rects, b.readVarInt());
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Syncs foreman hardhat state and active clearing tasks to client. */
    public record ForemanSync(int mode, @org.jetbrains.annotations.Nullable BlockPos firstCorner, List<BlockPos> tasks) implements CustomPacketPayload {
        public static final Type<ForemanSync> TYPE = new Type<>(Hearthholm.id("foreman_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ForemanSync> CODEC = StreamCodec.of(ForemanSync::write, ForemanSync::read);

        static void write(RegistryFriendlyByteBuf b, ForemanSync p) {
            b.writeVarInt(p.mode);
            b.writeBoolean(p.firstCorner != null);
            if (p.firstCorner != null) b.writeBlockPos(p.firstCorner);
            b.writeVarInt(p.tasks.size());
            for (BlockPos pos : p.tasks) b.writeBlockPos(pos);
        }

        static ForemanSync read(RegistryFriendlyByteBuf b) {
            int mode = b.readVarInt();
            BlockPos corner = b.readBoolean() ? b.readBlockPos() : null;
            int n = b.readVarInt();
            List<BlockPos> tasks = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) tasks.add(b.readBlockPos());
            return new ForemanSync(mode, corner, tasks);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Quest dialogue window: opens RPG dialogue with NPC. */
    public record OpenQuestDialog(int entityId, String questId, int stage, Component title, Component speakerName, int look, Identifier profession) implements CustomPacketPayload {
        public static final Type<OpenQuestDialog> TYPE = new Type<>(Hearthholm.id("open_quest_dialog"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenQuestDialog> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OpenQuestDialog::entityId,
                ByteBufCodecs.stringUtf8(64), OpenQuestDialog::questId,
                ByteBufCodecs.VAR_INT, OpenQuestDialog::stage,
                net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC, OpenQuestDialog::title,
                net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC, OpenQuestDialog::speakerName,
                ByteBufCodecs.VAR_INT, OpenQuestDialog::look,
                Identifier.STREAM_CODEC, OpenQuestDialog::profession,
                OpenQuestDialog::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Action taken by player in the quest dialogue. */
    public record QuestAction(int entityId, String questId, int action) implements CustomPacketPayload {
        public static final int ACCEPT = 0, DETAILS = 1, CANCEL = 2;
        public static final Type<QuestAction> TYPE = new Type<>(Hearthholm.id("quest_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, QuestAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, QuestAction::entityId,
                ByteBufCodecs.stringUtf8(64), QuestAction::questId,
                ByteBufCodecs.VAR_INT, QuestAction::action,
                QuestAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Opens chest role configuration screen for a specific container pos. */
    public record OpenChestRole(BlockPos pos, String role) implements CustomPacketPayload {
        public static final Type<OpenChestRole> TYPE = new Type<>(Hearthholm.id("open_chest_role"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenChestRole> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenChestRole::pos,
                ByteBufCodecs.stringUtf8(32), OpenChestRole::role,
                OpenChestRole::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client requests to set role for a chest. */
    public record SetChestRole(BlockPos pos, String role) implements CustomPacketPayload {
        public static final Type<SetChestRole> TYPE = new Type<>(Hearthholm.id("set_chest_role"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SetChestRole> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SetChestRole::pos,
                ByteBufCodecs.stringUtf8(32), SetChestRole::role,
                SetChestRole::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Broadcasts all active chest roles in the settlement to client. */
    public record ChestRolesSync(Map<BlockPos, String> roles) implements CustomPacketPayload {
        public static final Type<ChestRolesSync> TYPE = new Type<>(Hearthholm.id("chest_roles_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ChestRolesSync> CODEC = StreamCodec.of(ChestRolesSync::write, ChestRolesSync::read);

        static void write(RegistryFriendlyByteBuf b, ChestRolesSync p) {
            b.writeVarInt(p.roles.size());
            for (var entry : p.roles.entrySet()) {
                b.writeBlockPos(entry.getKey());
                b.writeUtf(entry.getValue(), 32);
            }
        }

        static ChestRolesSync read(RegistryFriendlyByteBuf b) {
            int n = b.readVarInt();
            Map<BlockPos, String> map = new java.util.HashMap<>(n);
            for (int i = 0; i < n; i++) {
                map.put(b.readBlockPos(), b.readUtf(32));
            }
            return new ChestRolesSync(map);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Broadcasts quest waypoint marker location to client. */
    public record QuestWaypointSync(String questId, @org.jetbrains.annotations.Nullable BlockPos pos, Component label) implements CustomPacketPayload {
        public static final Type<QuestWaypointSync> TYPE = new Type<>(Hearthholm.id("quest_waypoint_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, QuestWaypointSync> CODEC = StreamCodec.of(QuestWaypointSync::write, QuestWaypointSync::read);

        static void write(RegistryFriendlyByteBuf b, QuestWaypointSync p) {
            b.writeUtf(p.questId, 64);
            b.writeBoolean(p.pos != null);
            if (p.pos != null) b.writeBlockPos(p.pos);
            net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, p.label);
        }

        static QuestWaypointSync read(RegistryFriendlyByteBuf b) {
            String qId = b.readUtf(64);
            BlockPos pos = b.readBoolean() ? b.readBlockPos() : null;
            Component label = net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            return new QuestWaypointSync(qId, pos, label);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Opens the Tavern Keg stock-target menu (reuses {@link Views.Orders} with tavern catalog lines). */
    public record OpenTavern(Views.Orders view) implements CustomPacketPayload {
        public static final Type<OpenTavern> TYPE = new Type<>(Hearthholm.id("open_tavern"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenTavern> CODEC =
                Views.Orders.CODEC.map(OpenTavern::new, OpenTavern::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Sets a Tavern Keg stock order ("keep {@code amount} of {@code item}" in warehouse); 0 removes it. */
    public record TavernOrderAction(BlockPos keg, String item, int amount) implements CustomPacketPayload {
        public static final Type<TavernOrderAction> TYPE = new Type<>(Hearthholm.id("tavern_order_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TavernOrderAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TavernOrderAction::keg,
                ByteBufCodecs.stringUtf8(128), TavernOrderAction::item,
                ByteBufCodecs.VAR_INT, TavernOrderAction::amount,
                TavernOrderAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Construction Hammer & Build Queue -----------------------------------------------------

    public record OpenConstructionMenu(Views.ConstructionMenu view) implements CustomPacketPayload {
        public static final Type<OpenConstructionMenu> TYPE = new Type<>(Hearthholm.id("open_construction_menu"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenConstructionMenu> CODEC =
                Views.ConstructionMenu.CODEC.map(OpenConstructionMenu::new, OpenConstructionMenu::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Lightweight ghost descriptor synced to nearby players so queued buildings render in 3D. */
    public record QueuedGhost(Identifier blueprintId, BlockPos origin, int facing, boolean active, boolean council) {
        public QueuedGhost(Identifier blueprintId, BlockPos origin, int facing, boolean active) {
            this(blueprintId, origin, facing, active, false);
        }
    }

    public record BuildQueueSync(List<QueuedGhost> ghosts) implements CustomPacketPayload {
        public static final Type<BuildQueueSync> TYPE = new Type<>(Hearthholm.id("build_queue_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BuildQueueSync> CODEC = StreamCodec.of(BuildQueueSync::write, BuildQueueSync::read);

        static void write(RegistryFriendlyByteBuf b, BuildQueueSync p) {
            b.writeVarInt(p.ghosts.size());
            for (QueuedGhost g : p.ghosts) {
                Identifier.STREAM_CODEC.encode(b, g.blueprintId);
                b.writeBlockPos(g.origin);
                b.writeVarInt(g.facing);
                b.writeBoolean(g.active);
                b.writeBoolean(g.council);
            }
        }

        static BuildQueueSync read(RegistryFriendlyByteBuf b) {
            int n = b.readVarInt();
            List<QueuedGhost> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                Identifier bpId = Identifier.STREAM_CODEC.decode(b);
                BlockPos orig = b.readBlockPos();
                int dir = b.readVarInt();
                boolean act = b.readBoolean();
                boolean c = b.isReadable() && b.readBoolean();
                list.add(new QueuedGhost(bpId, orig, dir, act, c));
            }
            return new BuildQueueSync(list);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client confirms a Construction Hammer placement to enqueue a new building (max 3). */
    public record EnqueueBuild(Identifier blueprintId, BlockPos origin, int facing) implements CustomPacketPayload {
        public static final Type<EnqueueBuild> TYPE = new Type<>(Hearthholm.id("enqueue_build"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EnqueueBuild> CODEC = StreamCodec.composite(
                Identifier.STREAM_CODEC, EnqueueBuild::blueprintId,
                BlockPos.STREAM_CODEC, EnqueueBuild::origin,
                ByteBufCodecs.VAR_INT, EnqueueBuild::facing,
                EnqueueBuild::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client modifies an existing queued building (toggle active, move up/down, cancel, order missing, refresh). */
    public record BuildQueueAction(java.util.UUID projectId, int action, @org.jetbrains.annotations.Nullable BlockPos stakePos) implements CustomPacketPayload {
        public static final int TOGGLE_ACTIVE = 0, MOVE_UP = 1, MOVE_DOWN = 2, CANCEL = 3, ORDER_MISSING = 4, REFRESH = 5;
        public static final Type<BuildQueueAction> TYPE = new Type<>(Hearthholm.id("build_queue_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BuildQueueAction> CODEC = StreamCodec.of(BuildQueueAction::write, BuildQueueAction::read);

        static void write(RegistryFriendlyByteBuf b, BuildQueueAction a) {
            b.writeUUID(a.projectId);
            b.writeVarInt(a.action);
            b.writeBoolean(a.stakePos != null);
            if (a.stakePos != null) b.writeBlockPos(a.stakePos);
        }

        static BuildQueueAction read(RegistryFriendlyByteBuf b) {
            java.util.UUID id = b.readUUID();
            int act = b.readVarInt();
            BlockPos stake = b.readBoolean() ? b.readBlockPos() : null;
            return new BuildQueueAction(id, act, stake);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Client asks server to open the Construction Menu (e.g. clicking Queue button on stake or empty hammer click). */
    public record OpenConstructionRequest(boolean queueTab, @org.jetbrains.annotations.Nullable BlockPos stakePos) implements CustomPacketPayload {
        public static final Type<OpenConstructionRequest> TYPE = new Type<>(Hearthholm.id("open_construction_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenConstructionRequest> CODEC = StreamCodec.of(OpenConstructionRequest::write, OpenConstructionRequest::read);

        static void write(RegistryFriendlyByteBuf b, OpenConstructionRequest r) {
            b.writeBoolean(r.queueTab);
            b.writeBoolean(r.stakePos != null);
            if (r.stakePos != null) b.writeBlockPos(r.stakePos);
        }

        static OpenConstructionRequest read(RegistryFriendlyByteBuf b) {
            boolean q = b.readBoolean();
            BlockPos stake = b.readBoolean() ? b.readBlockPos() : null;
            return new OpenConstructionRequest(q, stake);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Traveling Master in Tavern ------------------------------------------------------------

    public record OpenMasterDialog(Views.MasterDialog view) implements CustomPacketPayload {
        public static final Type<OpenMasterDialog> TYPE = new Type<>(Hearthholm.id("open_master_dialog"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenMasterDialog> CODEC =
                Views.MasterDialog.CODEC.map(OpenMasterDialog::new, OpenMasterDialog::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Player action in the Traveling Master dialog: treat food, deliver errand, claim gift, or train settler. */
    public record MasterAction(int entityId, int action, @org.jetbrains.annotations.Nullable java.util.UUID settlerId) implements CustomPacketPayload {
        public static final int TREAT = 0, DELIVER = 1, CLAIM_GIFT = 2, TRAIN_SETTLER = 3;
        public static final Type<MasterAction> TYPE = new Type<>(Hearthholm.id("master_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MasterAction> CODEC = StreamCodec.of(MasterAction::write, MasterAction::read);

        static void write(RegistryFriendlyByteBuf b, MasterAction a) {
            b.writeVarInt(a.entityId);
            b.writeVarInt(a.action);
            b.writeBoolean(a.settlerId != null);
            if (a.settlerId != null) b.writeUUID(a.settlerId);
        }

        static MasterAction read(RegistryFriendlyByteBuf b) {
            int eid = b.readVarInt();
            int act = b.readVarInt();
            java.util.UUID sid = b.readBoolean() ? b.readUUID() : null;
            return new MasterAction(eid, act, sid);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Personal Settler Requests ("!") -------------------------------------------------------

    public record OpenPersonalRequest(Views.PersonalRequest view) implements CustomPacketPayload {
        public static final Type<OpenPersonalRequest> TYPE = new Type<>(Hearthholm.id("open_personal_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenPersonalRequest> CODEC =
                Views.PersonalRequest.CODEC.map(OpenPersonalRequest::new, OpenPersonalRequest::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Player action in a settler's personal request dialog: accept, complete, decline, or switch to settler profile. */
    public record PersonalRequestAction(int entityId, int action) implements CustomPacketPayload {
        public static final int ACCEPT = 0, COMPLETE = 1, DECLINE = 2, OPEN_PROFILE = 3;
        public static final Type<PersonalRequestAction> TYPE = new Type<>(Hearthholm.id("personal_request_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, PersonalRequestAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, PersonalRequestAction::entityId,
                ByteBufCodecs.VAR_INT, PersonalRequestAction::action,
                PersonalRequestAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave 7: Memorial Stone & Chronicle ----------------------------------------------------

    public record OpenMemorial(Views.Memorial view) implements CustomPacketPayload {
        public static final Type<OpenMemorial> TYPE = new Type<>(Hearthholm.id("open_memorial"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenMemorial> CODEC =
                Views.Memorial.CODEC.map(OpenMemorial::new, OpenMemorial::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record DedicateMemorial(BlockPos pos, java.util.UUID heroId) implements CustomPacketPayload {
        public static final Type<DedicateMemorial> TYPE = new Type<>(Hearthholm.id("dedicate_memorial"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DedicateMemorial> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, DedicateMemorial::pos,
                net.minecraft.core.UUIDUtil.STREAM_CODEC, DedicateMemorial::heroId,
                DedicateMemorial::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MemorialMarker(BlockPos pos, boolean dedicated, boolean defender, int heroKind,
                                 Component heroName, Identifier profession, int level, long day) {}

    public record MemorialsSync(List<MemorialMarker> markers) implements CustomPacketPayload {
        public static final Type<MemorialsSync> TYPE = new Type<>(Hearthholm.id("memorials_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MemorialsSync> CODEC = StreamCodec.of(MemorialsSync::write, MemorialsSync::read);

        static void write(RegistryFriendlyByteBuf b, MemorialsSync p) {
            b.writeVarInt(p.markers.size());
            for (MemorialMarker m : p.markers) {
                b.writeBlockPos(m.pos);
                b.writeBoolean(m.dedicated);
                b.writeBoolean(m.defender);
                b.writeVarInt(m.heroKind);
                net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, m.heroName);
                Identifier.STREAM_CODEC.encode(b, m.profession);
                b.writeVarInt(m.level);
                b.writeVarLong(m.day);
            }
        }

        static MemorialsSync read(RegistryFriendlyByteBuf b) {
            int n = b.readVarInt();
            List<MemorialMarker> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                list.add(new MemorialMarker(
                        b.readBlockPos(), b.readBoolean(), b.readBoolean(), b.readVarInt(),
                        net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        Identifier.STREAM_CODEC.decode(b), b.readVarInt(), b.readVarLong()));
            }
            return new MemorialsSync(list);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave N7: Season synchronization -------------------------------------------------------

    public record SeasonSync(int season, int dayOfSeason, int year, int lengthDays, boolean enabled) implements CustomPacketPayload {
        public static final Type<SeasonSync> TYPE = new Type<>(Hearthholm.id("season_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SeasonSync> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, SeasonSync::season,
                ByteBufCodecs.VAR_INT, SeasonSync::dayOfSeason,
                ByteBufCodecs.VAR_INT, SeasonSync::year,
                ByteBufCodecs.VAR_INT, SeasonSync::lengthDays,
                ByteBufCodecs.BOOL, SeasonSync::enabled,
                SeasonSync::new);

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave N9: World expeditions -----------------------------------------------------------

    public record OpenExpedition(Views.ExpeditionBoard view) implements CustomPacketPayload {
        public static final Type<OpenExpedition> TYPE = new Type<>(Hearthholm.id("open_expedition"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenExpedition> CODEC =
                Views.ExpeditionBoard.CODEC.map(OpenExpedition::new, OpenExpedition::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record DispatchExpedition(BlockPos tablePos, String destination, List<java.util.UUID> memberIds) implements CustomPacketPayload {
        public static final Type<DispatchExpedition> TYPE = new Type<>(Hearthholm.id("dispatch_expedition"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DispatchExpedition> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, DispatchExpedition::tablePos,
                ByteBufCodecs.stringUtf8(64), DispatchExpedition::destination,
                net.minecraft.core.UUIDUtil.STREAM_CODEC.apply(ByteBufCodecs.list(16)), DispatchExpedition::memberIds,
                DispatchExpedition::new);

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave G3: Neighbour Villages -----------------------------------------------------------

    public record OpenVillageElder(Views.VillageElder view) implements CustomPacketPayload {
        public static final Type<OpenVillageElder> TYPE = new Type<>(Hearthholm.id("open_village_elder"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenVillageElder> CODEC =
                Views.VillageElder.CODEC.map(OpenVillageElder::new, OpenVillageElder::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record VillageElderAction(int entityId, int action, int arg, @org.jetbrains.annotations.Nullable java.util.UUID residentId)
            implements CustomPacketPayload {
        public static final int TRADE = 0, FULFILL_REQUEST = 1, HIRE_SPECIALIST = 2,
                SWAP_RESIDENT = 3, SEND_RESIDENT = 4, FORM_ALLIANCE = 5;
        public static final Type<VillageElderAction> TYPE = new Type<>(Hearthholm.id("village_elder_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, VillageElderAction> CODEC =
                StreamCodec.of(VillageElderAction::write, VillageElderAction::read);

        static void write(RegistryFriendlyByteBuf b, VillageElderAction a) {
            b.writeVarInt(a.entityId);
            b.writeVarInt(a.action);
            b.writeVarInt(a.arg);
            b.writeBoolean(a.residentId != null);
            if (a.residentId != null) b.writeUUID(a.residentId);
        }

        static VillageElderAction read(RegistryFriendlyByteBuf b) {
            int eid = b.readVarInt();
            int act = b.readVarInt();
            int arg = b.readVarInt();
            java.util.UUID rid = b.readBoolean() ? b.readUUID() : null;
            return new VillageElderAction(eid, act, arg, rid);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OpenVillageMessenger(Views.VillageMessenger view) implements CustomPacketPayload {
        public static final Type<OpenVillageMessenger> TYPE = new Type<>(Hearthholm.id("open_village_messenger"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenVillageMessenger> CODEC =
                Views.VillageMessenger.CODEC.map(OpenVillageMessenger::new, OpenVillageMessenger::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record VillageMessengerAction(int entityId, int action) implements CustomPacketPayload {
        public static final int ACCEPT = 0, REFUSE = 1;
        public static final Type<VillageMessengerAction> TYPE = new Type<>(Hearthholm.id("village_messenger_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, VillageMessengerAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, VillageMessengerAction::entityId,
                ByteBufCodecs.VAR_INT, VillageMessengerAction::action,
                VillageMessengerAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave B1: Town Gazette -----------------------------------------------------------------

    public record OpenGazette(BlockPos boardPos, Component townName,
                              List<io.github.operagtx.hearthholm.town.gazette.GazetteIssue> issues)
            implements CustomPacketPayload {
        public static final Type<OpenGazette> TYPE = new Type<>(Hearthholm.id("open_gazette"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenGazette> CODEC = StreamCodec.of(
                OpenGazette::write, OpenGazette::read);

        static void write(RegistryFriendlyByteBuf b, OpenGazette p) {
            b.writeBlockPos(p.boardPos);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, p.townName);
            b.writeVarInt(p.issues.size());
            for (var issue : p.issues) io.github.operagtx.hearthholm.town.gazette.GazetteIssue.STREAM_CODEC.encode(b, issue);
        }

        static OpenGazette read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int n = b.readVarInt();
            List<io.github.operagtx.hearthholm.town.gazette.GazetteIssue> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) list.add(io.github.operagtx.hearthholm.town.gazette.GazetteIssue.STREAM_CODEC.decode(b));
            return new OpenGazette(pos, name, list);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave T1: Territory Map (closed places) ------------------------------------------------

    public record TerritoryMapRequest(BlockPos desk) implements CustomPacketPayload {
        public static final Type<TerritoryMapRequest> TYPE = new Type<>(Hearthholm.id("territory_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TerritoryMapRequest> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TerritoryMapRequest::desk,
                TerritoryMapRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TerritoryMapData(BlockPos desk, Component name, int size, int cell, int originX, int originZ,
                                   int centerX, int centerZ, int radius, byte[] colors, byte[] flags,
                                   long[] closedBits, List<MapMarker> markers, int bedsOpen, int bedsClosed,
                                   long[] landBits, long[] quarterBits, long[] foreignBits, int landCells, int landBudget, int quarters,
                                   byte[] detail, List<TownLabel> towns)
            implements CustomPacketPayload {
        /** Wave VIS6: a town's name written on the map at its hall ({@code own}: the town whose map it is). */
        public record TownLabel(Component name, int x, int z, boolean own) {}

        public static final Type<TerritoryMapData> TYPE = new Type<>(Hearthholm.id("territory_map_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TerritoryMapData> CODEC =
                StreamCodec.of(TerritoryMapData::write, TerritoryMapData::read);

        static void write(RegistryFriendlyByteBuf b, TerritoryMapData d) {
            b.writeBlockPos(d.desk);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.name);
            b.writeVarInt(d.size);
            b.writeVarInt(d.cell);
            b.writeInt(d.originX);
            b.writeInt(d.originZ);
            b.writeInt(d.centerX);
            b.writeInt(d.centerZ);
            b.writeVarInt(d.radius);
            b.writeByteArray(d.colors);
            b.writeByteArray(d.flags);
            b.writeLongArray(d.closedBits);
            b.writeVarInt(d.markers.size());
            for (MapMarker m : d.markers) {
                b.writeVarInt(m.kind());
                b.writeInt(m.x());
                b.writeInt(m.z());
            }
            b.writeVarInt(d.bedsOpen);
            b.writeVarInt(d.bedsClosed);
            b.writeLongArray(d.landBits);
            b.writeLongArray(d.quarterBits);
            b.writeLongArray(d.foreignBits);
            b.writeVarInt(d.landCells);
            b.writeVarInt(d.landBudget);
            b.writeVarInt(d.quarters);
            b.writeByteArray(d.detail);
            b.writeVarInt(d.towns.size());
            for (TownLabel t : d.towns) {
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, t.name());
                b.writeInt(t.x());
                b.writeInt(t.z());
                b.writeBoolean(t.own());
            }
        }

        static TerritoryMapData read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int size = b.readVarInt(), cell = b.readVarInt();
            int ox = b.readInt(), oz = b.readInt();
            int cx = b.readInt(), cz = b.readInt(), radius = b.readVarInt();
            byte[] colors = b.readByteArray(), flags = b.readByteArray();
            long[] closed = b.readLongArray();
            int mc = b.readVarInt();
            List<MapMarker> markers = new java.util.ArrayList<>(mc);
            for (int i = 0; i < mc; i++) markers.add(new MapMarker(b.readVarInt(), b.readInt(), b.readInt()));
            int open = b.readVarInt(), cl = b.readVarInt();
            long[] land = b.readLongArray(), quarter = b.readLongArray(), foreign = b.readLongArray();
            int landCells = b.readVarInt(), landBudget = b.readVarInt(), quarters = b.readVarInt();
            byte[] detail = b.readByteArray();
            List<TownLabel> towns = new java.util.ArrayList<>();
            for (int i = b.readVarInt(); i > 0; i--) {
                towns.add(new TownLabel(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), b.readInt(), b.readInt(), b.readBoolean()));
            }
            return new TerritoryMapData(desk, name, size, cell, ox, oz, cx, cz, radius, colors, flags, closed, markers, open, cl,
                    land, quarter, foreign, landCells, landBudget, quarters, detail, towns);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TerritoryEdit(BlockPos desk, int op, List<Rect> rects, int layer) implements CustomPacketPayload {
        public static final int SET = 0, CLEAR = 1, CLEAR_ALL = 2;
        /** Wave W4: which map layer the edit paints - the closed cells or the town's land. */
        public static final int LAYER_CLOSED = 0, LAYER_LAND = 1;
        public static final int MAX_RECTS = ZoneEdit.MAX_RECTS;
        public static final Type<TerritoryEdit> TYPE = new Type<>(Hearthholm.id("territory_edit"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TerritoryEdit> CODEC =
                StreamCodec.of(TerritoryEdit::write, TerritoryEdit::read);

        static void write(RegistryFriendlyByteBuf b, TerritoryEdit e) {
            b.writeBlockPos(e.desk);
            b.writeVarInt(e.op);
            b.writeVarInt(e.layer);
            b.writeVarInt(e.rects.size());
            for (Rect r : e.rects) {
                b.writeVarInt(r.x0());
                b.writeVarInt(r.z0());
                b.writeVarInt(r.x1());
                b.writeVarInt(r.z1());
            }
        }

        static TerritoryEdit read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            int op = b.readVarInt();
            int layer = b.readVarInt();
            int n = Math.min(b.readVarInt(), MAX_RECTS + 1);
            List<Rect> rects = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) rects.add(new Rect(b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
            return new TerritoryEdit(desk, op, rects, layer);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave T2: Masterpieces & Town Hall Treasury -------------------------------------------

    public record MasterpiecesRequest(BlockPos desk) implements CustomPacketPayload {
        public static final Type<MasterpiecesRequest> TYPE = new Type<>(Hearthholm.id("masterpieces_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MasterpiecesRequest> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, MasterpiecesRequest::desk,
                MasterpiecesRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MasterpiecesData(BlockPos desk, Component settlementName, boolean canSell, List<Entry> items)
            implements CustomPacketPayload {
        public record GiftTarget(UUID id, String name, Identifier profession, int level) {}
        public record Entry(ItemStack stack, boolean exhibited, int sellPrice, List<GiftTarget> gifts) {}

        public static final Type<MasterpiecesData> TYPE = new Type<>(Hearthholm.id("masterpieces_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MasterpiecesData> CODEC =
                StreamCodec.of(MasterpiecesData::write, MasterpiecesData::read);

        static void write(RegistryFriendlyByteBuf b, MasterpiecesData d) {
            b.writeBlockPos(d.desk);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.settlementName);
            b.writeBoolean(d.canSell);
            b.writeVarInt(d.items.size());
            for (Entry e : d.items) {
                ItemStack.OPTIONAL_STREAM_CODEC.encode(b, e.stack);
                b.writeBoolean(e.exhibited);
                b.writeVarInt(e.sellPrice);
                b.writeVarInt(e.gifts.size());
                for (GiftTarget g : e.gifts) {
                    UUIDUtil.STREAM_CODEC.encode(b, g.id);
                    b.writeUtf(g.name, 64);
                    Identifier.STREAM_CODEC.encode(b, g.profession);
                    b.writeVarInt(g.level);
                }
            }
        }

        static MasterpiecesData read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            boolean sell = b.readBoolean();
            int n = b.readVarInt();
            List<Entry> list = new java.util.ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                ItemStack st = ItemStack.OPTIONAL_STREAM_CODEC.decode(b);
                boolean ex = b.readBoolean();
                int price = b.readVarInt();
                int gc = b.readVarInt();
                List<GiftTarget> gifts = new java.util.ArrayList<>(gc);
                for (int j = 0; j < gc; j++) {
                    gifts.add(new GiftTarget(UUIDUtil.STREAM_CODEC.decode(b), b.readUtf(64),
                            Identifier.STREAM_CODEC.decode(b), b.readVarInt()));
                }
                list.add(new Entry(st, ex, price, gifts));
            }
            return new MasterpiecesData(desk, name, sell, list);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MasterpiecesAction(BlockPos desk, int action, int index, @Nullable UUID residentId)
            implements CustomPacketPayload {
        public static final int EXHIBIT = 0, UNEXHIBIT = 1, GIFT = 2, TAKE = 3, SELL = 4;
        public static final Type<MasterpiecesAction> TYPE = new Type<>(Hearthholm.id("masterpieces_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MasterpiecesAction> CODEC =
                StreamCodec.of(MasterpiecesAction::write, MasterpiecesAction::read);

        static void write(RegistryFriendlyByteBuf b, MasterpiecesAction a) {
            b.writeBlockPos(a.desk);
            b.writeVarInt(a.action);
            b.writeVarInt(a.index);
            b.writeBoolean(a.residentId != null);
            if (a.residentId != null) UUIDUtil.STREAM_CODEC.encode(b, a.residentId);
        }

        static MasterpiecesAction read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            int act = b.readVarInt(), idx = b.readVarInt();
            UUID rid = b.readBoolean() ? UUIDUtil.STREAM_CODEC.decode(b) : null;
            return new MasterpiecesAction(desk, act, idx, rid);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave T3: Inter-town Roads & Allied Villages ------------------------------------------

    public record RoadsRequest(BlockPos desk) implements CustomPacketPayload {
        public static final Type<RoadsRequest> TYPE = new Type<>(Hearthholm.id("roads_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RoadsRequest> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RoadsRequest::desk,
                RoadsRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RoadsData(BlockPos desk, Component townName, int roadCount, int maxRoads,
                            List<TownEntry> towns, List<VillageEntry> villages, List<ConvoyLine> convoys)
            implements CustomPacketPayload {
        public record TownEntry(UUID id, Component name, int distance, boolean linked, boolean relocating,
                                boolean atLimit, boolean otherAtLimit, int flags,
                                int stoneHave, int stoneNeed, int marksHave, int marksNeed) {}
        public record VillageEntry(UUID id, Component name, Component kindLabel, int distance,
                                   int relation, boolean allied, int nextFeastDays, boolean feastToday) {}
        public record ConvoyLine(UUID other, boolean outgoing, String fromName, String toName,
                                 Component summary, boolean arrived, long day, int daysLeft) {}

        public static final Type<RoadsData> TYPE = new Type<>(Hearthholm.id("roads_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RoadsData> CODEC =
                StreamCodec.of(RoadsData::write, RoadsData::read);

        static void write(RegistryFriendlyByteBuf b, RoadsData d) {
            b.writeBlockPos(d.desk);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.townName);
            b.writeVarInt(d.roadCount);
            b.writeVarInt(d.maxRoads);
            b.writeVarInt(d.towns.size());
            for (TownEntry t : d.towns) {
                UUIDUtil.STREAM_CODEC.encode(b, t.id);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, t.name);
                b.writeVarInt(t.distance);
                b.writeBoolean(t.linked);
                b.writeBoolean(t.relocating);
                b.writeBoolean(t.atLimit);
                b.writeBoolean(t.otherAtLimit);
                b.writeVarInt(t.flags);
                b.writeVarInt(t.stoneHave);
                b.writeVarInt(t.stoneNeed);
                b.writeVarInt(t.marksHave);
                b.writeVarInt(t.marksNeed);
            }
            b.writeVarInt(d.villages.size());
            for (VillageEntry v : d.villages) {
                UUIDUtil.STREAM_CODEC.encode(b, v.id);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, v.name);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, v.kindLabel);
                b.writeVarInt(v.distance);
                b.writeVarInt(v.relation);
                b.writeBoolean(v.allied);
                b.writeVarInt(v.nextFeastDays);
                b.writeBoolean(v.feastToday);
            }
            b.writeVarInt(d.convoys.size());
            for (ConvoyLine c : d.convoys) {
                UUIDUtil.STREAM_CODEC.encode(b, c.other);
                b.writeBoolean(c.outgoing);
                b.writeUtf(c.fromName, 64);
                b.writeUtf(c.toName, 64);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, c.summary);
                b.writeBoolean(c.arrived);
                b.writeVarLong(c.day);
                b.writeVarInt(c.daysLeft);
            }
        }

        static RoadsData read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            Component tName = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int rCnt = b.readVarInt(), maxR = b.readVarInt();
            int tn = b.readVarInt();
            List<TownEntry> towns = new java.util.ArrayList<>(tn);
            for (int i = 0; i < tn; i++) {
                towns.add(new TownEntry(UUIDUtil.STREAM_CODEC.decode(b),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        b.readVarInt(), b.readBoolean(), b.readBoolean(), b.readBoolean(), b.readBoolean(),
                        b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(), b.readVarInt()));
            }
            int vn = b.readVarInt();
            List<VillageEntry> villages = new java.util.ArrayList<>(vn);
            for (int i = 0; i < vn; i++) {
                villages.add(new VillageEntry(UUIDUtil.STREAM_CODEC.decode(b),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        b.readVarInt(), b.readVarInt(), b.readBoolean(), b.readVarInt(), b.readBoolean()));
            }
            int cn = b.readVarInt();
            List<ConvoyLine> convoys = new java.util.ArrayList<>(cn);
            for (int i = 0; i < cn; i++) {
                convoys.add(new ConvoyLine(UUIDUtil.STREAM_CODEC.decode(b), b.readBoolean(),
                        b.readUtf(64), b.readUtf(64), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                        b.readBoolean(), b.readVarLong(), b.readVarInt()));
            }
            return new RoadsData(desk, tName, rCnt, maxR, towns, villages, convoys);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RoadsAction(BlockPos desk, UUID other, int action, int arg) implements CustomPacketPayload {
        public static final int BUILD = 0, CLOSE = 1, TOGGLE_FLAG = 2;
        public static final Type<RoadsAction> TYPE = new Type<>(Hearthholm.id("roads_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RoadsAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RoadsAction::desk,
                UUIDUtil.STREAM_CODEC, RoadsAction::other,
                ByteBufCodecs.VAR_INT, RoadsAction::action,
                ByteBufCodecs.VAR_INT, RoadsAction::arg,
                RoadsAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave V1: Peaceful Multiplayer Embassy & Trading Post ----

    public record EmbassyRequest(BlockPos desk) implements CustomPacketPayload {
        public static final Type<EmbassyRequest> TYPE = new Type<>(Hearthholm.id("embassy_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmbassyRequest> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, EmbassyRequest::desk, EmbassyRequest::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record EmbassyData(
            BlockPos desk,
            Component townName,
            int tierIndex,
            int parcelItems,
            int warehouseMarks,
            boolean atRoadLimit,
            boolean relocating,
            List<NeighbourEntry> neighbours,
            List<ProposalView> inbox,
            boolean contestActive,
            Component contestCategory,
            int contestDaysLeft,
            List<ContestRow> contestRows,
            List<PastContest> pastContests,
            int rightsFriends,
            int rightsOthers
    ) implements CustomPacketPayload {
        public record LotView(int slot, net.minecraft.world.item.ItemStack stack, int price) {}
        public record StudentCandidate(UUID id, Component name, Component profession) {}
        public record NeighbourEntry(
                UUID id,
                Component name,
                String ownerName,
                String tierKey,
                int distance,
                int relation,
                int points,
                int cooldownDays,
                int flags,
                int discount,
                boolean roadLinked,
                int roadStoneHalf,
                int roadMarksHalf,
                boolean pendingRelation,
                boolean pendingRoad,
                boolean pendingStudent,
                boolean pendingUnion,
                boolean unionAgreed,
                boolean unionStands,
                boolean unionEligibleTier,
                List<LotView> lots,
                List<StudentCandidate> students
        ) {}
        public record ProposalView(UUID id, boolean incoming, String kind, Component line, int expiresDays) {}
        public record ContestRow(int place, Component townName, int score) {}
        public record PastContest(Component category, String winners) {}

        public static final Type<EmbassyData> TYPE = new Type<>(Hearthholm.id("embassy_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmbassyData> CODEC =
                StreamCodec.of(EmbassyData::write, EmbassyData::read);

        static void write(RegistryFriendlyByteBuf b, EmbassyData d) {
            b.writeBlockPos(d.desk);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.townName);
            b.writeVarInt(d.tierIndex);
            b.writeVarInt(d.parcelItems);
            b.writeVarInt(d.warehouseMarks);
            b.writeBoolean(d.atRoadLimit);
            b.writeBoolean(d.relocating);
            b.writeVarInt(d.neighbours.size());
            for (NeighbourEntry n : d.neighbours) {
                UUIDUtil.STREAM_CODEC.encode(b, n.id);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, n.name);
                b.writeUtf(n.ownerName == null ? "" : n.ownerName, 64);
                b.writeUtf(n.tierKey == null ? "camp" : n.tierKey, 32);
                b.writeVarInt(n.distance);
                b.writeVarInt(n.relation);
                b.writeVarInt(n.points);
                b.writeVarInt(n.cooldownDays);
                b.writeVarInt(n.flags);
                b.writeVarInt(n.discount);
                b.writeBoolean(n.roadLinked);
                b.writeVarInt(n.roadStoneHalf);
                b.writeVarInt(n.roadMarksHalf);
                b.writeBoolean(n.pendingRelation);
                b.writeBoolean(n.pendingRoad);
                b.writeBoolean(n.pendingStudent);
                b.writeBoolean(n.pendingUnion);
                b.writeBoolean(n.unionAgreed);
                b.writeBoolean(n.unionStands);
                b.writeBoolean(n.unionEligibleTier);
                b.writeVarInt(n.lots.size());
                for (LotView lv : n.lots) {
                    b.writeVarInt(lv.slot);
                    net.minecraft.world.item.ItemStack.STREAM_CODEC.encode(b, lv.stack);
                    b.writeVarInt(lv.price);
                }
                b.writeVarInt(n.students.size());
                for (StudentCandidate sc : n.students) {
                    UUIDUtil.STREAM_CODEC.encode(b, sc.id);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, sc.name);
                    ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, sc.profession);
                }
            }
            b.writeVarInt(d.inbox.size());
            for (ProposalView pv : d.inbox) {
                UUIDUtil.STREAM_CODEC.encode(b, pv.id);
                b.writeBoolean(pv.incoming);
                b.writeUtf(pv.kind, 32);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, pv.line);
                b.writeVarInt(pv.expiresDays);
            }
            b.writeBoolean(d.contestActive);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.contestCategory);
            b.writeVarInt(d.contestDaysLeft);
            b.writeVarInt(d.contestRows.size());
            for (ContestRow cr : d.contestRows) {
                b.writeVarInt(cr.place);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, cr.townName);
                b.writeVarInt(cr.score);
            }
            b.writeVarInt(d.pastContests.size());
            for (PastContest pc : d.pastContests) {
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, pc.category);
                b.writeUtf(pc.winners == null ? "" : pc.winners, 128);
            }
            b.writeVarInt(d.rightsFriends);
            b.writeVarInt(d.rightsOthers);
        }

        static EmbassyData read(RegistryFriendlyByteBuf b) {
            BlockPos desk = b.readBlockPos();
            Component townName = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int tierIdx = b.readVarInt(), parcelItems = b.readVarInt(), whMarks = b.readVarInt();
            boolean atLimit = b.readBoolean(), reloc = b.readBoolean();
            int nn = b.readVarInt();
            List<NeighbourEntry> neighbours = new java.util.ArrayList<>(nn);
            for (int i = 0; i < nn; i++) {
                UUID id = UUIDUtil.STREAM_CODEC.decode(b);
                Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
                String owner = b.readUtf(64), tierKey = b.readUtf(32);
                int dist = b.readVarInt(), rel = b.readVarInt(), pts = b.readVarInt(), cd = b.readVarInt();
                int flags = b.readVarInt(), disc = b.readVarInt();
                boolean linked = b.readBoolean();
                int stHalf = b.readVarInt(), mkHalf = b.readVarInt();
                boolean pRel = b.readBoolean(), pRoad = b.readBoolean(), pStud = b.readBoolean(), pUni = b.readBoolean();
                boolean uAg = b.readBoolean(), uSt = b.readBoolean(), uElig = b.readBoolean();
                int ln = b.readVarInt();
                List<LotView> lots = new java.util.ArrayList<>(ln);
                for (int j = 0; j < ln; j++) {
                    lots.add(new LotView(b.readVarInt(), net.minecraft.world.item.ItemStack.STREAM_CODEC.decode(b), b.readVarInt()));
                }
                int sn = b.readVarInt();
                List<StudentCandidate> students = new java.util.ArrayList<>(sn);
                for (int j = 0; j < sn; j++) {
                    students.add(new StudentCandidate(UUIDUtil.STREAM_CODEC.decode(b),
                            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b),
                            ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b)));
                }
                neighbours.add(new NeighbourEntry(id, name, owner, tierKey, dist, rel, pts, cd, flags, disc, linked,
                        stHalf, mkHalf, pRel, pRoad, pStud, pUni, uAg, uSt, uElig, lots, students));
            }
            int inN = b.readVarInt();
            List<ProposalView> inbox = new java.util.ArrayList<>(inN);
            for (int i = 0; i < inN; i++) {
                inbox.add(new ProposalView(UUIDUtil.STREAM_CODEC.decode(b), b.readBoolean(), b.readUtf(32),
                        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), b.readVarInt()));
            }
            boolean cAct = b.readBoolean();
            Component cCat = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int cLeft = b.readVarInt();
            int crN = b.readVarInt();
            List<ContestRow> cRows = new java.util.ArrayList<>(crN);
            for (int i = 0; i < crN; i++) {
                cRows.add(new ContestRow(b.readVarInt(), ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), b.readVarInt()));
            }
            int pcN = b.readVarInt();
            List<PastContest> pCont = new java.util.ArrayList<>(pcN);
            for (int i = 0; i < pcN; i++) {
                pCont.add(new PastContest(ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b), b.readUtf(128)));
            }
            return new EmbassyData(desk, townName, tierIdx, parcelItems, whMarks, atLimit, reloc,
                    neighbours, inbox, cAct, cCat, cLeft, cRows, pCont, b.readVarInt(), b.readVarInt());
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record EmbassyAction(BlockPos desk, int kind, UUID target, int arg, int arg2) implements CustomPacketPayload {
        public static final int PROPOSE_RELATION = 0, STEP_DOWN = 1, TOGGLE_FLAG = 2, CYCLE_DISCOUNT = 3,
                PROPOSE_ROAD = 4, CLOSE_ROAD = 5, SEND_PARCEL = 6, BUY_LOT = 7, SEND_STUDENT = 8,
                PROPOSE_UNION = 9, ACCEPT = 10, DECLINE = 11, WITHDRAW = 12, TOGGLE_RIGHT = 13;
        public static final Type<EmbassyAction> TYPE = new Type<>(Hearthholm.id("embassy_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EmbassyAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, EmbassyAction::desk,
                ByteBufCodecs.VAR_INT, EmbassyAction::kind,
                UUIDUtil.STREAM_CODEC, EmbassyAction::target,
                ByteBufCodecs.VAR_INT, EmbassyAction::arg,
                ByteBufCodecs.VAR_INT, EmbassyAction::arg2,
                EmbassyAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TradingPostData(
            BlockPos pos,
            Component townName,
            List<net.minecraft.world.item.ItemStack> slots,
            int[] prices,
            List<net.minecraft.world.item.ItemStack> hotbar
    ) implements CustomPacketPayload {
        public static final Type<TradingPostData> TYPE = new Type<>(Hearthholm.id("trading_post_data"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TradingPostData> CODEC =
                StreamCodec.of(TradingPostData::write, TradingPostData::read);

        static void write(RegistryFriendlyByteBuf b, TradingPostData d) {
            b.writeBlockPos(d.pos);
            ComponentSerialization.TRUSTED_STREAM_CODEC.encode(b, d.townName);
            b.writeVarInt(d.slots.size());
            for (var st : d.slots) net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.encode(b, st);
            b.writeVarInt(d.prices.length);
            for (int p : d.prices) b.writeVarInt(p);
            b.writeVarInt(d.hotbar.size());
            for (var st : d.hotbar) net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.encode(b, st);
        }

        static TradingPostData read(RegistryFriendlyByteBuf b) {
            BlockPos pos = b.readBlockPos();
            Component name = ComponentSerialization.TRUSTED_STREAM_CODEC.decode(b);
            int sn = b.readVarInt();
            List<net.minecraft.world.item.ItemStack> slots = new java.util.ArrayList<>(sn);
            for (int i = 0; i < sn; i++) slots.add(net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
            int pn = b.readVarInt();
            int[] prices = new int[pn];
            for (int i = 0; i < pn; i++) prices[i] = b.readVarInt();
            int hn = b.readVarInt();
            List<net.minecraft.world.item.ItemStack> hotbar = new java.util.ArrayList<>(hn);
            for (int i = 0; i < hn; i++) hotbar.add(net.minecraft.world.item.ItemStack.OPTIONAL_STREAM_CODEC.decode(b));
            return new TradingPostData(pos, name, slots, prices, hotbar);
        }

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record TradingPostAction(BlockPos pos, int slot, int action, int arg) implements CustomPacketPayload {
        public static final int DEPOSIT = 0, WITHDRAW = 1, SET_PRICE = 2, DELTA_PRICE = 3;
        public static final Type<TradingPostAction> TYPE = new Type<>(Hearthholm.id("trading_post_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, TradingPostAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TradingPostAction::pos,
                ByteBufCodecs.VAR_INT, TradingPostAction::slot,
                ByteBufCodecs.VAR_INT, TradingPostAction::action,
                ByteBufCodecs.VAR_INT, TradingPostAction::arg,
                TradingPostAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Q1: open the golem screen for entity {@code entityId} (the screen reads the golem's synced data). */
    public record OpenGolem(int entityId) implements CustomPacketPayload {
        public static final Type<OpenGolem> TYPE = new Type<>(Hearthholm.id("open_golem"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenGolem> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OpenGolem::entityId, OpenGolem::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Q1: an order from the golem screen. */
    public record GolemAction(int entityId, int action) implements CustomPacketPayload {
        public static final int FOLLOW = 0, PATROL = 1, STAY = 2, INVENTORY = 3, RIDE = 4;
        public static final Type<GolemAction> TYPE = new Type<>(Hearthholm.id("golem_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GolemAction> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, GolemAction::entityId, ByteBufCodecs.VAR_INT, GolemAction::action, GolemAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave W1: opens the research table screen. */
    public record OpenLab(Views.LabView view) implements CustomPacketPayload {
        public static final Type<OpenLab> TYPE = new Type<>(Hearthholm.id("open_lab"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenLab> CODEC = Views.LabView.CODEC.map(OpenLab::new, OpenLab::view);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave W1: queue a research ({@code arg} = tech id), queue an assembly ({@code arg} = craft id) or cancel queue entry {@code index}. */
    public record LabAction(BlockPos table, int action, String arg, int index) implements CustomPacketPayload {
        public static final int RESEARCH = 0, ASSEMBLE = 1, CANCEL = 2;
        public static final Type<LabAction> TYPE = new Type<>(Hearthholm.id("lab_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LabAction> CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, LabAction::table, ByteBufCodecs.VAR_INT, LabAction::action,
                ByteBufCodecs.STRING_UTF8, LabAction::arg, ByteBufCodecs.VAR_INT, LabAction::index, LabAction::new);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave W2: the player strikes {@code entityId} with the off-hand weapon (the main hand is still recharging). */
    public record OffhandAttack(int entityId) implements CustomPacketPayload {
        public static final Type<OffhandAttack> TYPE = new Type<>(Hearthholm.id("offhand_attack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OffhandAttack> CODEC =
                ByteBufCodecs.VAR_INT.<RegistryFriendlyByteBuf>cast().map(OffhandAttack::new, OffhandAttack::entityId);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /**
     * Wave W2: what the player may do with two blades (a settlement they manage has the research). W3: a bit set -
     * {@link #DUAL} dual wielding, {@link #PARRY} parrying, {@link #WHIRLWIND} the whirlwind.
     */
    public record DualWieldSync(int flags) implements CustomPacketPayload {
        public static final int DUAL = 1, PARRY = 2, WHIRLWIND = 4;
        public static final Type<DualWieldSync> TYPE = new Type<>(Hearthholm.id("dual_wield_sync"));
        public static final StreamCodec<RegistryFriendlyByteBuf, DualWieldSync> CODEC =
                ByteBufCodecs.VAR_INT.<RegistryFriendlyByteBuf>cast().map(DualWieldSync::new, DualWieldSync::flags);
        public boolean allowed() { return (flags & DUAL) != 0; }
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave W3: a blade art asked by the client - {@link #PARRY} (use key) or {@link #WHIRLWIND} (sneak + attack). */
    public record BladeArt(int kind) implements CustomPacketPayload {
        public static final int PARRY = 0, WHIRLWIND = 1;
        public static final Type<BladeArt> TYPE = new Type<>(Hearthholm.id("blade_art"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BladeArt> CODEC =
                ByteBufCodecs.VAR_INT.<RegistryFriendlyByteBuf>cast().map(BladeArt::new, BladeArt::kind);
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    // ---- Wave VIS5: which music fits where the player stands ----------------------------------

    /** mood 0 = none, 1 = inside a settlement, 2 = its festival, 3 = a raid on it; plus the settlement for the entry banner ("" id = none). */
    public record MusicMood(int mood, String townId, Component town, int residents, String founder) implements CustomPacketPayload {
        public static final Type<MusicMood> TYPE = new Type<>(Hearthholm.id("music_mood"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MusicMood> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, MusicMood::mood,
                ByteBufCodecs.STRING_UTF8, MusicMood::townId,
                net.minecraft.network.chat.ComponentSerialization.TRUSTED_STREAM_CODEC, MusicMood::town,
                ByteBufCodecs.VAR_INT, MusicMood::residents,
                ByteBufCodecs.STRING_UTF8, MusicMood::founder,
                MusicMood::new);

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave WAR1: the war table / town ledger view (a compound tag: the shape grows with WAR2/WAR3). */
    public record WarView(net.minecraft.nbt.CompoundTag tag) implements CustomPacketPayload {
        public static final Type<WarView> TYPE = new Type<>(Hearthholm.id("war_view"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, WarView> CODEC = ByteBufCodecs.TRUSTED_COMPOUND_TAG.map(WarView::new, WarView::tag);

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    /** Wave WAR1: a war table action (dispatch, pay tribute, refresh). */
    public record WarAction(net.minecraft.nbt.CompoundTag tag) implements CustomPacketPayload {
        public static final Type<WarAction> TYPE = new Type<>(Hearthholm.id("war_action"));
        public static final StreamCodec<io.netty.buffer.ByteBuf, WarAction> CODEC = ByteBufCodecs.COMPOUND_TAG.map(WarAction::new, WarAction::tag);

        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
