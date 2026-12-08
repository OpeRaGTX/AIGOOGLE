package io.github.operagtx.hearthholm.town.road;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.threat.RaidState;
import io.github.operagtx.hearthholm.town.Fx;
import io.github.operagtx.hearthholm.town.Memorials;
import io.github.operagtx.hearthholm.town.council.Council;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave T3: selects food and surplus goods for inter-town convoys, dispatches them across roads,
 * and delivers incoming {@link ConvoyRecord} cargo without loss (retrying if a warehouse is full or under raid).
 */
public final class Convoys {
    public record TownSnapshot(
            int foodNutrition,
            int mealTarget,
            Map<Item, Integer> stock,
            Map<Item, Integer> councilTargets,
            int openJobs
    ) {}

    private static final Map<UUID, TownSnapshot> SNAPSHOTS = new HashMap<>();

    private Convoys() {}

    public static void reset() {
        SNAPSHOTS.clear();
    }

    public static void removeSnapshot(UUID id) {
        SNAPSHOTS.remove(id);
    }

    public static boolean isForbiddenCargo(ItemStack s) {
        if (s.isEmpty() || Masterpieces.is(s) || s.is(ModItems.HEARTH_MARK)) return true;
        if (s.has(DataComponents.CUSTOM_NAME) || s.has(DataComponents.CUSTOM_DATA)) return true;
        if (s.has(DataComponents.EQUIPPABLE)) return true;
        return s.is(ItemTags.SWORDS) || s.is(ItemTags.SPEARS)
                || s.is(Items.BOW) || s.is(Items.CROSSBOW) || s.is(Items.SHIELD);
    }

    public static TownSnapshot snapshot(ServerLevel level, Settlement s) {
        if (level.isLoaded(s.center)) {
            return refreshSnapshot(level, s);
        }
        TownSnapshot cached = SNAPSHOTS.get(s.id);
        return cached != null ? cached : new TownSnapshot(0, Council.mealTarget(s), Map.of(), Map.copyOf(s.councilStock), 0);
    }

    public static TownSnapshot refreshSnapshot(ServerLevel level, Settlement s) {
        List<Container> storage = Storage.resolve(level, s.storagePositions());
        int food = Storage.totalNutrition(storage);
        Map<Item, Integer> counts = new LinkedHashMap<>();
        for (Container c : storage) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (isForbiddenCargo(st)) continue;
                counts.merge(st.getItem(), st.getCount(), Integer::sum);
            }
        }
        int openJobs = 0;
        for (int v : Council.openings(level, s).values()) openJobs += v;
        TownSnapshot snap = new TownSnapshot(food, Council.mealTarget(s), Map.copyOf(counts), Map.copyOf(s.councilStock), openJobs);
        SNAPSHOTS.put(s.id, snap);
        return snap;
    }

    /** Daily dispatch pass from loaded settlement A to settlement B along {@code link}. */
    public static boolean tryDailyDispatch(ServerLevel aLevel, Settlement a, Settlement b,
                                           RoadLink link, long day, long now) {
        if (!a.owner.equals(b.owner)) {
            return io.github.operagtx.hearthholm.town.diplomacy.Treaty.tryDaily(aLevel, a, b, link, day, now);
        }
        if (day - link.lastConvoyDay() < Balance.ROAD_CONVOY_GAP_DAYS) return false;
        if (a.raid.phase != RaidState.NONE) return false;
        boolean wantFood = link.hasFlag(RoadLink.CONVOY_FOOD);
        boolean wantGoods = link.hasFlag(RoadLink.CONVOY_GOODS);
        if (!wantFood && !wantGoods) return false;

        ServerLevel bLevel = aLevel.getServer().getLevel(b.dimension);
        TownSnapshot snapB = bLevel != null ? snapshot(bLevel, b) : SNAPSHOTS.getOrDefault(b.id,
                new TownSnapshot(0, Council.mealTarget(b), Map.of(), Map.copyOf(b.councilStock), 0));

        List<Container> aStorage = Storage.resolve(aLevel, a.storagePositions());
        if (aStorage.isEmpty()) return false;

        List<ItemStack> cargo = new ArrayList<>();
        if (wantFood) {
            collectFoodCargo(aStorage, a, b, snapB, cargo);
        }
        if (wantGoods && cargo.size() < Balance.ROAD_CONVOY_STACKS) {
            collectGoodsCargo(aStorage, a, b, snapB, cargo);
        }
        if (cargo.isEmpty()) return false;

        int dist = Roads.horizontalDistance(a.center, b.center);
        int days = transitDays(dist);
        days += io.github.operagtx.hearthholm.town.Provisions.convoyRation(aStorage, days);   // wave W5: the drivers' ration (short = one more day)
        long arriveTick = now + days * 24000L;
        UUID convoyId = UUID.randomUUID();
        String aName = a.displayName().getString();
        String bName = b.displayName().getString();
        b.convoys.add(new ConvoyRecord(convoyId, a.id, aName, now, arriveTick, List.copyOf(cargo),
                null, new net.minecraft.nbt.CompoundTag(), null, new net.minecraft.nbt.CompoundTag(),
                null, false, "", false));

        a.replaceRoad(link.withLastConvoyDay(day));
        Component summary = cargoSummary(cargo, false);
        long dispDay = day + 1L;
        a.recordConvoyLog(new ConvoyRecord.ConvoyLog(convoyId, b.id, bName, true, dispDay, arriveTick, summary, false));
        b.recordConvoyLog(new ConvoyRecord.ConvoyLog(convoyId, a.id, aName, false, dispDay, arriveTick, summary, false));
        SettlementManager.get(aLevel.getServer()).setDirty();

        BlockPos aChest = firstStoragePos(aLevel, a);
        if (aChest != null) Fx.sparks(aLevel, aChest.getX() + 0.5, aChest.getY() + 1.0, aChest.getZ() + 0.5, 10, 0.35);
        SettlementService.notify(aLevel, a, Component.translatable("message.hearthholm.convoy_sent",
                b.displayName(), summary, days).withStyle(ChatFormatting.AQUA));
        refreshSnapshot(aLevel, a);
        return true;
    }

    private static void collectFoodCargo(List<Container> aStorage, Settlement a, Settlement b,
                                         TownSnapshot snapB, List<ItemStack> out) {
        int aFood = Storage.totalNutrition(aStorage);
        int aReserve = (int) Math.ceil(Council.mealTarget(a) * (double) Balance.ROAD_CONVOY_FOOD_RESERVE_PCT / 100.0);
        int surplus = aFood - aReserve;
        int deficit = snapB.mealTarget() - snapB.foodNutrition();
        int budget = Math.min(surplus, deficit);
        if (budget <= 0) return;

        for (Container c : aStorage) {
            for (int i = 0; i < c.getContainerSize() && budget > 0 && out.size() < Balance.ROAD_CONVOY_STACKS; i++) {
                ItemStack st = c.getItem(i);
                if (isForbiddenCargo(st)) continue;
                int nut = Storage.nutrition(st);
                if (nut <= 0 || nut > budget) continue;
                int maxByBudget = budget / nut;
                int takeN = Math.min(st.getCount(), Math.min(st.getMaxStackSize(), maxByBudget));
                if (takeN <= 0) continue;
                ItemStack taken = st.split(takeN);
                c.setChanged();
                out.add(taken);
                budget -= nut * taken.getCount();
            }
        }
    }

    private static void collectGoodsCargo(List<Container> aStorage, Settlement a, Settlement b,
                                          TownSnapshot snapB, List<ItemStack> out) {
        // What B needs: council stock targets + build queue materials missing in B's storage.
        Map<Item, Integer> bDeficits = new LinkedHashMap<>();
        for (Map.Entry<Item, Integer> e : snapB.councilTargets().entrySet()) {
            Item it = e.getKey();
            if (isForbiddenCargo(new ItemStack(it))) continue;
            int have = snapB.stock().getOrDefault(it, 0);
            int miss = e.getValue() - have;
            if (miss > 0) bDeficits.merge(it, miss, Integer::sum);
        }
        Map<Item, Integer> bBuildNeed = buildMaterialNeeds(b);
        for (Map.Entry<Item, Integer> e : bBuildNeed.entrySet()) {
            Item need = e.getKey();
            if (isForbiddenCargo(new ItemStack(need))) continue;
            int have = countBlueprintCompatible(snapB.stock(), need);
            int miss = e.getValue() - have;
            if (miss > 0) bDeficits.merge(need, miss, Integer::sum);
        }
        if (bDeficits.isEmpty()) return;

        // What A must keep for itself: A's own council targets + A's build queue needs.
        Map<Item, Integer> aReserve = new LinkedHashMap<>(a.councilStock);
        for (Map.Entry<Item, Integer> e : buildMaterialNeeds(a).entrySet()) {
            aReserve.merge(e.getKey(), e.getValue(), Integer::sum);
        }

        // Current plain stock in A (respects closed zone via aStorage)
        Map<Item, Integer> aHave = new LinkedHashMap<>();
        for (Container c : aStorage) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (!isForbiddenCargo(st)) aHave.merge(st.getItem(), st.getCount(), Integer::sum);
            }
        }

        for (Map.Entry<Item, Integer> def : bDeficits.entrySet()) {
            if (out.size() >= Balance.ROAD_CONVOY_STACKS) break;
            Item need = def.getKey();
            int want = def.getValue();
            if (want <= 0) continue;

            // Check both exact item and blueprint-group-compatible items (e.g. oak/spruce planks)
            for (Container c : aStorage) {
                for (int i = 0; i < c.getContainerSize() && want > 0 && out.size() < Balance.ROAD_CONVOY_STACKS; i++) {
                    ItemStack st = c.getItem(i);
                    if (isForbiddenCargo(st)) continue;
                    boolean match = st.is(need) || (bBuildNeed.containsKey(need) && Blueprint.accepts(need, st));
                    if (!match) continue;
                    Item actualItem = st.getItem();
                    int reserve = reservedForItem(aReserve, actualItem);
                    int availTotal = aHave.getOrDefault(actualItem, 0) - reserve;
                    if (availTotal <= 0) continue;
                    int takeN = Math.min(st.getCount(), Math.min(want, Math.min(st.getMaxStackSize(), availTotal)));
                    if (takeN <= 0) continue;
                    ItemStack taken = st.split(takeN);
                    c.setChanged();
                    aHave.put(actualItem, aHave.getOrDefault(actualItem, 0) - taken.getCount());
                    out.add(taken);
                    want -= taken.getCount();
                }
            }
        }
    }

    private static Map<Item, Integer> buildMaterialNeeds(Settlement s) {
        Map<Item, Integer> out = new LinkedHashMap<>();
        for (BuildProject p : s.buildQueue) {
            Blueprint bp = p.blueprint();
            if (bp == null) continue;
            int totalOps = Math.max(1, bp.ops(p.origin, p.facing).size());
            int remainingPct = Math.max(10, 100 - (p.progress * 100) / totalOps);
            for (Blueprint.Material m : bp.materialList()) {
                int amt = Math.max(1, (m.count() * remainingPct + 99) / 100);
                out.merge(m.icon(), amt, Integer::sum);
            }
        }
        return out;
    }

    private static int countBlueprintCompatible(Map<Item, Integer> stock, Item need) {
        int sum = 0;
        for (Map.Entry<Item, Integer> e : stock.entrySet()) {
            if (e.getKey() == need || Blueprint.accepts(need, new ItemStack(e.getKey()))) {
                sum += e.getValue();
            }
        }
        return sum;
    }

    private static int reservedForItem(Map<Item, Integer> reserveMap, Item item) {
        int r = reserveMap.getOrDefault(item, 0);
        ItemStack probe = new ItemStack(item);
        for (Map.Entry<Item, Integer> e : reserveMap.entrySet()) {
            if (e.getKey() != item && Blueprint.accepts(e.getKey(), probe)) {
                r += e.getValue();
            }
        }
        return r;
    }

    /** Delivers due convoys in settlement {@code b}. Keeps undelivered items if warehouse is full or raid is active. */
    public static void tickArrivals(MinecraftServer server, Settlement b, long now) {
        if (b.convoys.isEmpty() || b.raid.phase != RaidState.NONE) return;
        ServerLevel bLevel = server.getLevel(b.dimension);
        if (bLevel == null || !bLevel.isLoaded(b.center)) return;

        List<Container> bStorage = Storage.resolve(bLevel, b.storagePositions());
        SettlementManager mgr = SettlementManager.get(server);
        boolean dirty = false;
        long arrivedDay = SettlementService.day(server.overworld()) + 1L;

        List<ConvoyRecord> updated = new ArrayList<>(b.convoys.size());
        for (ConvoyRecord c : b.convoys) {
            if (now < c.arriveTick()) {
                updated.add(c);
                continue;
            }
            boolean hadMover = c.mover() != null || c.fromVillage();
            if (hadMover) {
                Migration.deliverOnArrival(bLevel, b, c);
                dirty = true;
            }

            List<ItemStack> remaining = new ArrayList<>();
            boolean insertedAny = false;
            int remMarks = Math.max(0, c.marks());
            if (!c.cargo().isEmpty()) {
                if (bStorage.isEmpty()) {
                    for (ItemStack st : c.cargo()) if (!st.isEmpty()) remaining.add(st);
                } else {
                    for (ItemStack st : c.cargo()) {
                        if (st.isEmpty()) continue;
                        ItemStack rest = Storage.insert(bStorage, st);
                        if (rest.getCount() < st.getCount()) insertedAny = true;
                        if (!rest.isEmpty()) remaining.add(rest);
                    }
                }
            }
            if (remMarks > 0 && !bStorage.isEmpty()) {
                while (remMarks > 0) {
                    ItemStack part = new ItemStack(ModItems.HEARTH_MARK, Math.min(64, remMarks));
                    ItemStack rest = Storage.insert(bStorage, part);
                    int moved = part.getCount() - rest.getCount();
                    if (moved > 0) insertedAny = true;
                    remMarks -= moved;
                    if (moved <= 0) break;
                }
            }

            if (remaining.isEmpty() && remMarks <= 0) {
                dirty = true;
                markLogArrived(mgr, b, c.id(), arrivedDay);
                boolean hadDelivery = insertedAny && (!c.cargo().isEmpty() || c.marks() > 0);
                if (hadDelivery) {
                    BlockPos chestPos = firstStoragePos(bLevel, b);
                    if (chestPos != null) Fx.sparks(bLevel, chestPos.getX() + 0.5, chestPos.getY() + 1.0, chestPos.getZ() + 0.5, 10, 0.35);
                }
                if (c.kind().startsWith("parcel:")) {
                    int sentMarks = 0;
                    try { sentMarks = Integer.parseInt(c.kind().substring("parcel:".length())); } catch (NumberFormatException ignored) {}
                    Component sum = c.cargo().isEmpty() ? Component.literal("-") : cargoSummary(c.cargo(), false);
                    SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.parcel_arrived",
                            Component.literal(c.fromName()), sum, sentMarks).withStyle(ChatFormatting.GREEN));
                    Settlement from = mgr.byId(c.from());
                    if (from != null) {
                        SettlementService.notify(server.getLevel(from.dimension), from,
                                Component.translatable("message.hearthholm.parcel_delivered",
                                        b.displayName(), sum, sentMarks).withStyle(ChatFormatting.AQUA));   // V1 review: the sender read "a parcel from <own town>"
                    }
                    Memorials.recordEvent(bLevel, b, ChronicleEntry.KIND_TRADE,
                            Component.translatable("chronicle.hearthholm.parcel", Component.literal(c.fromName()), sum), null);
                } else if (c.kind().isEmpty() && !c.cargo().isEmpty() && insertedAny) {
                    Component sum = cargoSummary(c.cargo(), false);
                    SettlementService.notify(bLevel, b, Component.translatable("message.hearthholm.convoy_arrived",
                            Component.literal(c.fromName()), sum).withStyle(ChatFormatting.GREEN));
                    int total = b.stats.getOrDefault("t3.convoys_arrived", 0) + 1;
                    b.stats.put("t3.convoys_arrived", total);
                    if (!c.returning() && (total == 1 || total % Balance.ROAD_CONVOY_CHRONICLE_EVERY == 0)) {
                        Component chText = Component.translatable("chronicle.hearthholm.convoy",
                                Component.literal(c.fromName()), b.displayName(), sum);
                        Memorials.recordEvent(bLevel, b, ChronicleEntry.KIND_CONVOY, chText, null,
                                c.fromName(), b.displayName().getString());
                        Settlement from = mgr.byId(c.from());
                        if (from != null) {
                            Memorials.recordEvent(bLevel, from, ChronicleEntry.KIND_CONVOY, chText, null,
                                    from.displayName().getString(), b.displayName().getString());
                        }
                    }
                }
            } else {
                // Full warehouse or partial delivery: keep remaining cargo & marks in B's convoy queue and retry next minute.
                if (hadMover || insertedAny) dirty = true;
                updated.add(c.withRemaining(remaining, remMarks));
            }
        }
        if (dirty) {
            b.convoys.clear();
            b.convoys.addAll(updated);
            mgr.setDirty();
            refreshSnapshot(bLevel, b);
        }
    }

    private static void markLogArrived(SettlementManager mgr, Settlement dest, UUID convoyId, long day) {
        updateLogIn(dest, convoyId, day);
        for (Settlement other : mgr.all()) {
            if (other != dest) updateLogIn(other, convoyId, day);
        }
    }

    private static void updateLogIn(Settlement s, UUID convoyId, long day) {
        for (int i = 0; i < s.convoyLog.size(); i++) {
            ConvoyRecord.ConvoyLog l = s.convoyLog.get(i);
            if (l.convoyId().equals(convoyId)) {
                s.convoyLog.set(i, l.markArrived(day));
            }
        }
    }

    public static int transitDays(int distance) {
        return Math.max(1, (distance + Math.max(1, Balance.ROAD_CONVOY_BLOCKS_PER_DAY) - 1)
                / Math.max(1, Balance.ROAD_CONVOY_BLOCKS_PER_DAY));
    }

    public static Component cargoSummary(List<ItemStack> cargo, boolean hasMover) {
        MutableComponent out = Component.empty();
        boolean first = true;
        if (!cargo.isEmpty()) {
            Map<Component, Integer> grouped = new LinkedHashMap<>();
            for (ItemStack st : cargo) {
                if (st.isEmpty()) continue;
                grouped.merge(st.getHoverName(), st.getCount(), Integer::sum);
            }
            for (Map.Entry<Component, Integer> e : grouped.entrySet()) {
                if (!first) out.append(Component.literal(", "));
                out.append(Component.translatable("gui.hearthholm.cargo_item", e.getKey(), e.getValue()));
                first = false;
            }
        }
        if (hasMover) {
            if (!first) out.append(Component.literal(", "));
            out.append(Component.translatable("gui.hearthholm.cargo_resident"));
        }
        return out;
    }

    public static List<Payloads.RoadsData.ConvoyLine> clientConvoyLines(Settlement s, long now) {
        List<Payloads.RoadsData.ConvoyLine> out = new ArrayList<>();
        for (ConvoyRecord.ConvoyLog log : s.convoyLog) {
            String townName = s.displayName().getString();
            String fromName = log.outgoing() ? townName : log.otherName();
            String toName = log.outgoing() ? log.otherName() : townName;
            int daysLeft = log.arrived() ? 0 : (int) Math.max(1L, (log.arriveTick() - now + 23999L) / 24000L);
            out.add(new Payloads.RoadsData.ConvoyLine(log.other(), log.outgoing(), fromName, toName,
                    log.summary(), log.arrived(), log.day(), daysLeft));
        }
        return out;
    }

    public record TreatyPick(Container container, int slot, ItemStack stack,
                             io.github.operagtx.hearthholm.town.CaravanCatalog.SellRate rate) {}

    /** Selects surplus food & goods candidates from {@code aStorage} without mutating containers. */
    public static List<TreatyPick> planTreatyPicks(
            List<Container> aStorage, Settlement a, Settlement b, TownSnapshot snapB,
            boolean wantFood, boolean wantGoods,
            java.util.function.Function<Item, io.github.operagtx.hearthholm.town.CaravanCatalog.SellRate> rateLookup) {
        List<TreatyPick> picks = new ArrayList<>();
        if (wantFood) {
            int aFood = Storage.totalNutrition(aStorage);
            int aReserve = (int) Math.ceil(Council.mealTarget(a) * (double) Balance.ROAD_CONVOY_FOOD_RESERVE_PCT / 100.0);
            int budget = Math.min(aFood - aReserve, snapB.mealTarget() - snapB.foodNutrition());
            for (Container c : aStorage) {
                for (int i = 0; i < c.getContainerSize() && budget > 0 && picks.size() < Balance.ROAD_CONVOY_STACKS * 2; i++) {
                    ItemStack st = c.getItem(i);
                    if (isForbiddenCargo(st)) continue;
                    int nut = Storage.nutrition(st);
                    if (nut <= 0 || nut > budget) continue;
                    var rate = rateLookup.apply(st.getItem());
                    if (rate == null) continue;
                    int takeN = Math.min(st.getCount(), Math.min(st.getMaxStackSize(), budget / nut));
                    if (takeN <= 0) continue;
                    picks.add(new TreatyPick(c, i, st.copyWithCount(takeN), rate));
                    budget -= nut * takeN;
                }
            }
        }
        if (wantGoods) {
            Map<Item, Integer> bDeficits = new LinkedHashMap<>();
            for (Map.Entry<Item, Integer> e : snapB.councilTargets().entrySet()) {
                Item it = e.getKey();
                if (isForbiddenCargo(new ItemStack(it))) continue;
                int miss = e.getValue() - snapB.stock().getOrDefault(it, 0);
                if (miss > 0) bDeficits.merge(it, miss, Integer::sum);
            }
            Map<Item, Integer> bBuildNeed = buildMaterialNeeds(b);
            for (Map.Entry<Item, Integer> e : bBuildNeed.entrySet()) {
                Item need = e.getKey();
                if (isForbiddenCargo(new ItemStack(need))) continue;
                int miss = e.getValue() - countBlueprintCompatible(snapB.stock(), need);
                if (miss > 0) bDeficits.merge(need, miss, Integer::sum);
            }
            Map<Item, Integer> aReserve = new LinkedHashMap<>(a.councilStock);
            for (Map.Entry<Item, Integer> e : buildMaterialNeeds(a).entrySet()) {
                aReserve.merge(e.getKey(), e.getValue(), Integer::sum);
            }
            Map<Item, Integer> aHave = new LinkedHashMap<>();
            for (Container c : aStorage) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack st = c.getItem(i);
                    if (!isForbiddenCargo(st)) aHave.merge(st.getItem(), st.getCount(), Integer::sum);
                }
            }
            Set<Long> usedSlots = new HashSet<>();
            for (TreatyPick p : picks) usedSlots.add(((long) System.identityHashCode(p.container()) << 16) | p.slot());
            for (Map.Entry<Item, Integer> def : bDeficits.entrySet()) {
                if (picks.size() >= Balance.ROAD_CONVOY_STACKS * 2) break;
                Item need = def.getKey();
                int want = def.getValue();
                for (Container c : aStorage) {
                    for (int i = 0; i < c.getContainerSize() && want > 0 && picks.size() < Balance.ROAD_CONVOY_STACKS * 2; i++) {
                        long skey = ((long) System.identityHashCode(c) << 16) | i;
                        if (usedSlots.contains(skey)) continue;
                        ItemStack st = c.getItem(i);
                        if (isForbiddenCargo(st)) continue;
                        boolean match = st.is(need) || (bBuildNeed.containsKey(need) && Blueprint.accepts(need, st));
                        if (!match) continue;
                        var rate = rateLookup.apply(st.getItem());
                        if (rate == null) continue;
                        int avail = aHave.getOrDefault(st.getItem(), 0) - reservedForItem(aReserve, st.getItem());
                        if (avail <= 0) continue;
                        int takeN = Math.min(st.getCount(), Math.min(want, Math.min(st.getMaxStackSize(), avail)));
                        if (takeN <= 0) continue;
                        usedSlots.add(skey);
                        picks.add(new TreatyPick(c, i, st.copyWithCount(takeN), rate));
                        aHave.put(st.getItem(), aHave.getOrDefault(st.getItem(), 0) - takeN);
                        want -= takeN;
                    }
                }
            }
        }
        return picks;
    }

    /** Wave V1 Union Stone: sends up to half of {@code blueprintPath} missing materials from {@code partner}'s surplus. */
    public static List<ItemStack> collectBuildHalfForProject(ServerLevel pLevel, Settlement partner,
                                                             Settlement builder, String blueprintPath) {
        List<Container> pStorage = Storage.resolve(pLevel, partner.storagePositions());
        if (pStorage.isEmpty()) return List.of();
        ServerLevel bLevel = pLevel.getServer().getLevel(builder.dimension);
        TownSnapshot snapB = bLevel != null ? snapshot(bLevel, builder) : SNAPSHOTS.getOrDefault(builder.id,
                new TownSnapshot(0, Council.mealTarget(builder), Map.of(), Map.copyOf(builder.councilStock), 0));

        Map<Item, Integer> needed = new LinkedHashMap<>();
        for (BuildProject p : builder.buildQueue) {
            if (!blueprintPath.equals(p.blueprintId.getPath())) continue;
            Blueprint bp = p.blueprint();
            if (bp == null) continue;
            int totalOps = Math.max(1, bp.ops(p.origin, p.facing).size());
            int remainingPct = Math.max(10, 100 - (p.progress * 100) / totalOps);
            for (Blueprint.Material m : bp.materialList()) {
                int rem = Math.max(1, (m.count() * remainingPct + 99) / 100);
                int have = countBlueprintCompatible(snapB.stock(), m.icon());
                int miss = Math.max(0, rem - have);
                int half = (miss + 1) / 2;
                if (half > 0) needed.merge(m.icon(), half, Integer::sum);
            }
        }
        if (needed.isEmpty()) return List.of();

        Map<Item, Integer> pReserve = new LinkedHashMap<>(partner.councilStock);
        for (Map.Entry<Item, Integer> e : buildMaterialNeeds(partner).entrySet()) {
            pReserve.merge(e.getKey(), e.getValue(), Integer::sum);
        }
        Map<Item, Integer> pHave = new LinkedHashMap<>();
        for (Container c : pStorage) {
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack st = c.getItem(i);
                if (!isForbiddenCargo(st)) pHave.merge(st.getItem(), st.getCount(), Integer::sum);
            }
        }
        List<ItemStack> out = new ArrayList<>();
        for (Map.Entry<Item, Integer> e : needed.entrySet()) {
            if (out.size() >= Balance.ROAD_CONVOY_STACKS) break;
            Item need = e.getKey();
            int want = e.getValue();
            for (Container c : pStorage) {
                for (int i = 0; i < c.getContainerSize() && want > 0 && out.size() < Balance.ROAD_CONVOY_STACKS; i++) {
                    ItemStack st = c.getItem(i);
                    if (isForbiddenCargo(st)) continue;
                    if (!st.is(need) && !Blueprint.accepts(need, st)) continue;
                    int avail = pHave.getOrDefault(st.getItem(), 0) - reservedForItem(pReserve, st.getItem());
                    if (avail <= 0) continue;
                    int takeN = Math.min(st.getCount(), Math.min(want, Math.min(st.getMaxStackSize(), avail)));
                    if (takeN <= 0) continue;
                    ItemStack taken = st.split(takeN);
                    c.setChanged();
                    pHave.put(st.getItem(), pHave.getOrDefault(st.getItem(), 0) - taken.getCount());
                    out.add(taken);
                    want -= taken.getCount();
                }
            }
        }
        return out;
    }

    private static @Nullable BlockPos firstStoragePos(ServerLevel level, Settlement s) {
        for (BlockPos p : s.storagePositions()) {
            if (level.isLoaded(p)) return p;
        }
        return null;
    }
}
