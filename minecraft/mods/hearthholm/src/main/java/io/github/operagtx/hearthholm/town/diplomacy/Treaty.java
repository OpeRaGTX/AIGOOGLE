package io.github.operagtx.hearthholm.town.diplomacy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Roads;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave V1: paid inter-owner trade treaties along roads and player-to-player parcels from {@code parcel} chests.
 */
public final class Treaty {
    private static Map<Item, CaravanCatalog.SellRate> SELL_BY_ITEM;

    private Treaty() {}

    public static void reset() {
        SELL_BY_ITEM = null;
    }

    public static @Nullable CaravanCatalog.SellRate sellRate(Item item) {
        if (SELL_BY_ITEM == null) {
            Map<Item, CaravanCatalog.SellRate> map = new HashMap<>();
            for (CaravanCatalog.SellRate r : CaravanCatalog.sellRates()) {
                map.putIfAbsent(r.item(), r);
            }
            SELL_BY_ITEM = map;
        }
        return SELL_BY_ITEM.get(item);
    }

    /** Exact price for {@code count} items of {@code rate} with percentage discount applied. */
    public static int priceForCount(int count, CaravanCatalog.SellRate rate, int discountPct) {
        double base = (count * (double) rate.marksPerBatch()) / Math.max(1, rate.batchSize());
        double markup = base * (Balance.V1_TREATY_PRICE_PCT / 100.0);
        double factor = Math.max(0.1, (100 - Math.max(0, Math.min(90, discountPct))) / 100.0);
        return Math.max(1, (int) Math.round(markup * factor));
    }

    /** Daily paid trade convoy between different-owner friend towns linked by a road. */
    public static boolean tryDaily(ServerLevel aLevel, Settlement a, Settlement b,
                                   RoadLink link, long day, long now) {
        MinecraftServer server = aLevel.getServer();
        if (a.owner.equals(b.owner) || a.raid.phase != RaidState.NONE || b.raid.phase != RaidState.NONE) return false;
        if (Diplomacy.level(server, a.id, b.id) < Diplomacy.FRIENDS) return false;

        DiplomacyState state = DiplomacyState.get(server);
        DiplomacyState.Pact pact = state.pact(a.id, b.id);
        if (pact == null || day - pact.lastTradeDay() < Balance.V1_TRADE_GAP_DAYS) return false;

        int flagsA = pact.flagsOf(a.id);
        boolean wantFood = (flagsA & Diplomacy.EXPORT_FOOD) != 0 && link.hasFlag(RoadLink.CONVOY_FOOD);
        boolean wantGoods = (flagsA & Diplomacy.EXPORT_GOODS) != 0 && link.hasFlag(RoadLink.CONVOY_GOODS);
        if (!wantFood && !wantGoods) return false;

        ServerLevel bLevel = server.getLevel(b.dimension);
        if (bLevel == null || !bLevel.isLoaded(b.center)) return false;

        List<Container> aStorage = Storage.resolve(aLevel, a.storagePositions());
        List<Container> bStorage = Storage.resolve(bLevel, b.storagePositions());
        if (aStorage.isEmpty()) return false;

        Convoys.TownSnapshot snapB = Convoys.refreshSnapshot(bLevel, b);
        int sellerDisc = pact.discountOf(a.id) + (UnionStone.activeBonus(server, a.id, b.id) ? Balance.V1_UNION_DISCOUNT : 0);

        List<Convoys.TreatyPick> picks = Convoys.planTreatyPicks(aStorage, a, b, snapB, wantFood, wantGoods, Treaty::sellRate);
        if (picks.isEmpty()) return false;

        int bMarksHave = Storage.count(bStorage, st -> st.is(ModItems.HEARTH_MARK));
        if (bMarksHave <= 0) {
            warnNoMarksOnce(bLevel, b, a, day);
            return false;
        }

        int marksBudget = bMarksHave;
        int totalPaid = 0;
        List<ItemStack> cargo = new ArrayList<>();
        for (Convoys.TreatyPick pick : picks) {
            if (cargo.size() >= Balance.ROAD_CONVOY_STACKS || marksBudget <= 0) break;
            ItemStack slotStack = pick.container().getItem(pick.slot());
            if (slotStack.isEmpty() || !slotStack.is(pick.stack().getItem())) continue;
            int maxCnt = Math.min(pick.stack().getCount(), slotStack.getCount());
            int chosenCnt = 0;
            int chosenPrice = 0;
            for (int cnt = maxCnt; cnt >= 1; cnt--) {
                int pr = priceForCount(cnt, pick.rate(), sellerDisc);
                if (pr <= marksBudget) {
                    chosenCnt = cnt;
                    chosenPrice = pr;
                    break;
                }
            }
            if (chosenCnt <= 0) continue;
            ItemStack taken = slotStack.split(chosenCnt);
            pick.container().setChanged();
            cargo.add(taken);
            marksBudget -= chosenPrice;
            totalPaid += chosenPrice;
        }

        if (cargo.isEmpty() || totalPaid <= 0) {
            warnNoMarksOnce(bLevel, b, a, day);
            return false;
        }

        // Deduct buyer's marks at dispatch and return any rounding diff safely if chests change concurrently
        int takenMarks = takeMarks(bStorage, totalPaid);
        if (takenMarks <= 0) {
            for (ItemStack back : cargo) Storage.insert(aStorage, back);
            warnNoMarksOnce(bLevel, b, a, day);
            return false;
        }
        totalPaid = takenMarks;

        int dist = Roads.horizontalDistance(a.center, b.center);
        int days = UnionStone.transitDays(server, a, b, dist, true);
        long arriveTick = now + days * 24000L;
        UUID cargoId = UUID.randomUUID();
        UUID payId = UUID.randomUUID();

        b.convoys.add(new ConvoyRecord(cargoId, a.id, a.displayName().getString(), now, arriveTick, List.copyOf(cargo),
                null, new net.minecraft.nbt.CompoundTag(), null, new net.minecraft.nbt.CompoundTag(),
                null, false, "", false, 0, "treaty"));
        a.convoys.add(new ConvoyRecord(payId, b.id, b.displayName().getString(), now, arriveTick, List.of(),
                null, new net.minecraft.nbt.CompoundTag(), null, new net.minecraft.nbt.CompoundTag(),
                null, false, "", false, totalPaid, "marks"));

        Component sum = Convoys.cargoSummary(cargo, false);
        long dispDay = day + 1L;
        a.recordConvoyLog(new ConvoyRecord.ConvoyLog(cargoId, b.id, b.displayName().getString(), true, dispDay, arriveTick, sum, false));
        b.recordConvoyLog(new ConvoyRecord.ConvoyLog(cargoId, a.id, a.displayName().getString(), false, dispDay, arriveTick, sum, false));
        a.replaceRoad(link.withLastConvoyDay(day));
        state.replacePact(pact.withLastTradeDay(day));
        Diplomacy.addPoints(server, a.id, b.id, Balance.V1_POINTS_TRADE, "trade", day);
        SettlementManager.get(server).setDirty();

        int tradeCnt = a.stats.getOrDefault("v1.trades", 0) + 1;
        a.stats.put("v1.trades", tradeCnt);
        if (tradeCnt == 1 || tradeCnt % Balance.ROAD_CONVOY_CHRONICLE_EVERY == 0) {
            Memorials.recordEvent(aLevel, a, ChronicleEntry.KIND_TRADE,
                    Component.translatable("chronicle.hearthholm.trade", b.displayName(), sum), null);
            Memorials.recordEvent(bLevel, b, ChronicleEntry.KIND_TRADE,
                    Component.translatable("chronicle.hearthholm.trade", a.displayName(), sum), null);
        }

        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.treaty_sent",
                b.displayName(), sum, totalPaid).withStyle(ChatFormatting.AQUA));
        SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.treaty_bought",
                a.displayName(), sum, totalPaid).withStyle(ChatFormatting.AQUA));   // V1 review: was "<own town> pays" to the buyer
        Convoys.refreshSnapshot(aLevel, a);
        Convoys.refreshSnapshot(bLevel, b);
        return true;
    }

    private static void warnNoMarksOnce(ServerLevel bLevel, Settlement b, Settlement a, long day) {
        String key = "v1.nomarks." + a.id.toString().substring(0, 8);
        if (b.stats.getOrDefault(key, -1) != (int) day) {
            b.stats.put(key, (int) day);
            SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.treaty_no_marks",
                    a.displayName()).withStyle(ChatFormatting.YELLOW));
        }
    }

    /** Sends items from {@code parcel}-role chests plus {@code marks} from warehouse A to town B. */
    public static boolean sendParcel(@Nullable ServerPlayer player, ServerLevel aLevel, Settlement a, Settlement b, int requestedMarks) {
        MinecraftServer server = aLevel.getServer();
        if (a.id.equals(b.id) || a.owner.equals(b.owner) || !a.dimension.equals(b.dimension)) return false;
        if (Diplomacy.level(server, a.id, b.id) < Diplomacy.ACQUAINTED) return false;

        int marksWant = Math.max(0, Math.min(Balance.V1_PARCEL_MAX_MARKS, requestedMarks));
        List<BlockPos> parcelChests = parcelChestPositions(a);
        List<ItemStack> cargo = new ArrayList<>();
        for (BlockPos pos : parcelChests) {
            if (cargo.size() >= Balance.V1_PARCEL_STACKS) break;
            if (!aLevel.isLoaded(pos) || !(aLevel.getBlockEntity(pos) instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize() && cargo.size() < Balance.V1_PARCEL_STACKS; i++) {
                ItemStack st = c.getItem(i);
                if (st.isEmpty()) continue;   // spec §3.2: Masterpieces ARE allowed in player parcels!
                ItemStack taken = st.copy();
                c.setItem(i, ItemStack.EMPTY);
                c.setChanged();
                cargo.add(taken);
            }
        }

        int marksTaken = 0;
        if (marksWant > 0) {
            List<Container> aStorage = Storage.resolve(aLevel, a.storagePositions());
            int have = Storage.count(aStorage, st -> st.is(ModItems.HEARTH_MARK));
            if (have < marksWant) {
                for (ItemStack ret : cargo) returnToParcelOrDrop(aLevel, parcelChests, a, ret);
                if (player != null) {
                    player.sendSystemMessage(Component.translatable("message.hearthholm.lot_no_marks").withStyle(ChatFormatting.RED));
                }
                return false;
            }
            marksTaken = takeMarks(aStorage, marksWant);
        }

        if (cargo.isEmpty() && marksTaken <= 0) {
            if (player != null) {
                player.sendSystemMessage(Component.translatable("gui.hearthholm.embassy_parcel_empty").withStyle(ChatFormatting.YELLOW));
            }
            return false;
        }

        long now = aLevel.getGameTime();
        long day = SettlementService.day(aLevel);
        int dist = Roads.horizontalDistance(a.center, b.center);
        boolean hasRoad = a.roadTo(b.id) != null;
        int days = UnionStone.transitDays(server, a, b, dist, hasRoad);
        long arriveTick = now + days * 24000L;
        UUID cid = UUID.randomUUID();

        b.convoys.add(new ConvoyRecord(cid, a.id, a.displayName().getString(), now, arriveTick, List.copyOf(cargo),
                null, new net.minecraft.nbt.CompoundTag(), null, new net.minecraft.nbt.CompoundTag(),
                null, false, "", false, marksTaken, "parcel:" + marksTaken));

        Component sum = cargo.isEmpty() ? Component.literal("-") : Convoys.cargoSummary(cargo, false);
        long dispDay = day + 1L;
        a.recordConvoyLog(new ConvoyRecord.ConvoyLog(cid, b.id, b.displayName().getString(), true, dispDay, arriveTick, sum, false));
        b.recordConvoyLog(new ConvoyRecord.ConvoyLog(cid, a.id, a.displayName().getString(), false, dispDay, arriveTick, sum, false));
        Diplomacy.addPoints(server, a.id, b.id, Balance.V1_POINTS_PARCEL, "parcel", day);
        SettlementManager.get(server).setDirty();

        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.parcel_sent",
                b.displayName(), sum, marksTaken).withStyle(ChatFormatting.AQUA));
        Fx.sparks(aLevel, a.center.getX() + 0.5, a.center.getY() + 1.0, a.center.getZ() + 0.5, 8, 0.3);
        return true;
    }

    public static List<BlockPos> parcelChestPositions(Settlement s) {
        List<BlockPos> out = new ArrayList<>();
        for (Map.Entry<BlockPos, String> e : s.chestRoles.entrySet()) {
            if (ChestRole.PARCEL.id().equals(e.getValue()) && !TerritoryMask.closed(s, e.getKey())) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    public static int countParcelItems(ServerLevel level, Settlement s) {
        int count = 0;
        for (BlockPos p : parcelChestPositions(s)) {
            if (!level.isLoaded(p) || !(level.getBlockEntity(p) instanceof Container c)) continue;
            for (int i = 0; i < c.getContainerSize(); i++) {
                if (!c.getItem(i).isEmpty()) count += c.getItem(i).getCount();
            }
        }
        return count;
    }

    private static void returnToParcelOrDrop(ServerLevel level, List<BlockPos> chests, Settlement s, ItemStack st) {
        for (BlockPos p : chests) {
            if (level.isLoaded(p) && level.getBlockEntity(p) instanceof Container c) {
                st = Storage.insert(c, st);
                if (st.isEmpty()) return;
            }
        }
        if (!st.isEmpty()) {
            level.addFreshEntity(new ItemEntity(level, s.center.getX() + 0.5, s.center.getY() + 1.0, s.center.getZ() + 0.5, st));
        }
    }

    public static int takeMarks(List<Container> storage, int want) {
        int left = want;
        while (left > 0) {
            ItemStack part = Storage.take(storage, st -> st.is(ModItems.HEARTH_MARK), left);
            if (part.isEmpty()) break;
            left -= part.getCount();
        }
        return want - left;
    }

    /** Delivers items + marks immediately when destination is loaded and has space, or queues a zero-loss convoy. */
    public static void deliverOrQueue(MinecraftServer server, Settlement target, @Nullable Settlement from,
                                      List<ItemStack> items, int marks, String kind) {
        long now = server.overworld() != null ? server.overworld().getGameTime() : 0L;
        ServerLevel lvl = server.getLevel(target.dimension);
        List<ItemStack> remItems = new ArrayList<>();
        int remMarks = Math.max(0, marks);

        if (lvl != null && lvl.isLoaded(target.center)) {
            List<Container> storage = Storage.resolve(lvl, target.storagePositions());
            if (!storage.isEmpty()) {
                for (ItemStack st : items) {
                    if (st.isEmpty()) continue;
                    ItemStack rem = Storage.insert(storage, st.copy());
                    if (!rem.isEmpty()) remItems.add(rem);
                }
                while (remMarks > 0) {
                    ItemStack part = new ItemStack(ModItems.HEARTH_MARK, Math.min(64, remMarks));
                    ItemStack rem = Storage.insert(storage, part);
                    int inserted = part.getCount() - rem.getCount();
                    remMarks -= inserted;
                    if (inserted <= 0) break;
                }
            } else {
                for (ItemStack st : items) if (!st.isEmpty()) remItems.add(st.copy());
            }
        } else {
            for (ItemStack st : items) if (!st.isEmpty()) remItems.add(st.copy());
        }

        if (!remItems.isEmpty() || remMarks > 0) {
            UUID fromId = from != null ? from.id : target.id;
            String fromName = from != null ? from.displayName().getString() : target.displayName().getString();
            target.convoys.add(new ConvoyRecord(UUID.randomUUID(), fromId, fromName, now, now,
                    List.copyOf(remItems), null, new net.minecraft.nbt.CompoundTag(), null,
                    new net.minecraft.nbt.CompoundTag(), null, false, "", true, remMarks, kind));
            SettlementManager.get(server).setDirty();
        }
    }
}
