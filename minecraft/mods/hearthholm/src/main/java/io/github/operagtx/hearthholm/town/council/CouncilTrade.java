package io.github.operagtx.hearthholm.town.council;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.town.Caravan;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.town.Fair;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Wave S4: council area {@link Council.Area#TRADE} ("Торговля").
 * Runs once per caravan visit during the first council session after arrival: sells surplus low-value warehouse
 * goods (respecting keeps, food shortage, active build queue blocks, and council norms) and buys missing food
 * and council norms exclusively using warehouse marks within the player-configured budget while keeping
 * {@link Balance#COUNCIL_TRADE_MARK_RESERVE} marks on hand.
 */
public final class CouncilTrade {
    public static final String STAT_VISIT = "s4_trade_visit";
    public static final String STAT_SPENT = "s4_trade_spent";
    public static final String STAT_BUDGET = "s4_trade_budget";

    private CouncilTrade() {}

    public static int budgetIndex(Settlement st) {
        int[] options = Balance.COUNCIL_TRADE_BUDGETS;
        int def = Math.max(0, Math.min(options.length - 1, Balance.COUNCIL_TRADE_BUDGET_DEFAULT_INDEX));
        int idx = st.stats.getOrDefault(STAT_BUDGET, def);
        return Math.max(0, Math.min(options.length - 1, idx));
    }

    public static int budgetMarks(Settlement st) {
        int[] options = Balance.COUNCIL_TRADE_BUDGETS;
        return options.length == 0 ? 0 : options[budgetIndex(st)];
    }

    /** Server-validated handler for C2S {@code TownHallAction.COUNCIL_BUDGET}. */
    public static void handleBudgetAction(ServerLevel level, Settlement st, int index) {
        if (index < 0 || index >= Balance.COUNCIL_TRADE_BUDGETS.length) return;
        st.stats.put(STAT_BUDGET, index);
        SettlementService.manager(level).setDirty();
    }

    public static void session(ServerLevel level, Settlement st) {
        if (!st.civic.caravanHere(level.getGameTime())) return;
        int visit = (int) st.civic.lastCaravan;
        if (st.stats.getOrDefault(STAT_VISIT, Integer.MIN_VALUE) == visit) return;

        st.stats.put(STAT_VISIT, visit);
        st.stats.put(STAT_SPENT, 0);
        SettlementService.manager(level).setDirty();

        sellSurplus(level, st);
        int spent = buyMissing(level, st);
        st.stats.put(STAT_SPENT, spent);
        SettlementService.manager(level).setDirty();
    }

    private static void sellSurplus(ServerLevel level, Settlement st) {
        List<Views.SellLine> lines = Caravan.sells(level, st);
        if (lines.isEmpty()) return;

        Map<Item, CaravanCatalog.SellRate> rates = new HashMap<>();
        for (CaravanCatalog.SellRate r : CaravanCatalog.sellRates()) {
            rates.putIfAbsent(r.item(), r);
        }

        List<Container> storage = Storage.resolve(level, st.storagePositions());
        boolean foodShort = isFoodShort(st, storage);
        boolean buildingQueued = !st.buildQueue.isEmpty();

        int batchesLeft = Math.max(0, Balance.COUNCIL_TRADE_SELL_BATCHES);
        int totalMarks = 0;
        Map<Item, Integer> soldCounts = new LinkedHashMap<>();

        for (Views.SellLine line : lines) {
            if (batchesLeft <= 0) break;
            Item item = line.stack().getItem();
            CaravanCatalog.SellRate rate = rates.get(item);
            if (rate == null || rate.marksPerBatch() >= 5) continue;
            if (foodShort && Storage.isFood(line.stack())) continue;
            if (buildingQueued && item instanceof BlockItem) continue;
            if (st.councilStock.containsKey(item)) continue;

            int have = Storage.count(storage, x -> x.is(item));
            int keepFloor = Math.max(rate.reserve(), rate.reserve() * Balance.COUNCIL_TRADE_KEEP_MULT);
            if (have <= keepFloor) continue;

            int canBatches = Math.min(batchesLeft, (have - keepFloor) / rate.batchSize());
            if (canBatches <= 0) continue;

            int earned = Caravan.sellForTown(level, st, rate, canBatches);
            if (earned > 0) {
                batchesLeft -= canBatches;
                totalMarks += earned;
                soldCounts.merge(item, canBatches * rate.batchSize(), Integer::sum);
                storage = Storage.resolve(level, st.storagePositions());
            }
        }

        if (totalMarks > 0 && !soldCounts.isEmpty()) {
            Council.decree(level, st, Council.Area.TRADE,
                    Component.translatable("council.hearthholm.trade_sold", formatGoodsList(soldCounts), totalMarks),
                    false);
        }
    }

    private static int buyMissing(ServerLevel level, Settlement st) {
        int budget = budgetMarks(st);
        if (budget <= 0) return 0;

        int spent = 0;
        Map<Item, Integer> boughtCounts = new LinkedHashMap<>();

        // 1. Food deficit first while settlement food nutrition is below threshold
        while (spent < budget) {
            List<Container> storage = Storage.resolve(level, st.storagePositions());
            if (!isFoodShort(st, storage)) break;
            int whMarks = Caravan.marks(level, st, null);
            OfferPick best = findBestFoodOffer(level, st, budget - spent, whMarks);
            if (best == null) break;
            if (!Caravan.buyForTown(level, st, best.vendorIndex(), best.offerIndex())) break;
            spent += best.offer().price();
            boughtCounts.merge(best.offer().stack().getItem(), best.offer().stack().getCount(), Integer::sum);
        }

        // 2. Deficits in councilStock (spare tools, torches)
        for (Map.Entry<Item, Integer> need : st.councilStock.entrySet()) {
            if (spent >= budget) break;
            Item targetItem = need.getKey();
            int targetCount = need.getValue();
            while (spent < budget) {
                List<Container> storage = Storage.resolve(level, st.storagePositions());
                if (Storage.count(storage, x -> x.is(targetItem)) >= targetCount) break;
                int whMarks = Caravan.marks(level, st, null);
                OfferPick best = findMatchingOffer(level, st, targetItem, budget - spent, whMarks);
                if (best == null) break;
                if (!Caravan.buyForTown(level, st, best.vendorIndex(), best.offerIndex())) break;
                spent += best.offer().price();
                boughtCounts.merge(targetItem, best.offer().stack().getCount(), Integer::sum);
            }
        }

        if (spent > 0 && !boughtCounts.isEmpty()) {
            Council.decree(level, st, Council.Area.TRADE,
                    Component.translatable("council.hearthholm.trade_bought", formatGoodsList(boughtCounts), spent),
                    false);
        }
        return spent;
    }

    private record OfferPick(int vendorIndex, int offerIndex, CaravanCatalog.Offer offer, double score) {}

    private static @Nullable OfferPick findBestFoodOffer(ServerLevel level, Settlement st, int budgetLeft, int whMarks) {
        OfferPick best = null;
        for (int vendorIdx : activeVendors(level, st)) {
            List<CaravanCatalog.Offer> offers = Caravan.offersFor(level, st, vendorIdx);
            for (int i = 0; i < offers.size(); i++) {
                CaravanCatalog.Offer o = offers.get(i);
                if (!isAffordableTownItem(st, vendorIdx, i, o, budgetLeft, whMarks)) continue;
                int nut = Storage.nutrition(o.stack()) * o.stack().getCount();
                if (nut <= 0) continue;
                double ratio = (double) nut / Math.max(1, o.price());
                if (best == null || ratio > best.score()) {
                    best = new OfferPick(vendorIdx, i, o, ratio);
                }
            }
        }
        return best;
    }

    private static @Nullable OfferPick findMatchingOffer(ServerLevel level, Settlement st, Item wantItem,
                                                         int budgetLeft, int whMarks) {
        OfferPick best = null;
        for (int vendorIdx : activeVendors(level, st)) {
            List<CaravanCatalog.Offer> offers = Caravan.offersFor(level, st, vendorIdx);
            for (int i = 0; i < offers.size(); i++) {
                CaravanCatalog.Offer o = offers.get(i);
                if (!isAffordableTownItem(st, vendorIdx, i, o, budgetLeft, whMarks)) continue;
                if (!o.stack().is(wantItem)) continue;
                double sc = -o.price();
                if (best == null || sc > best.score()) {
                    best = new OfferPick(vendorIdx, i, o, sc);
                }
            }
        }
        return best;
    }

    private static boolean isAffordableTownItem(Settlement st, int vendorIdx, int idx,
                                                CaravanCatalog.Offer o, int budgetLeft, int whMarks) {
        if (!"item".equals(o.kind())) return false;
        if (Caravan.remainingStock(st, vendorIdx, idx, o) <= 0) return false;
        return o.price() <= budgetLeft && whMarks - o.price() >= Balance.COUNCIL_TRADE_MARK_RESERVE;
    }

    private static List<Integer> activeVendors(ServerLevel level, Settlement st) {
        List<Integer> out = new ArrayList<>();
        out.add(-1);
        for (int i = 0; i < st.fair.vendors.size(); i++) {
            if (Fair.isVendorValid(level, st, i)) out.add(i);
        }
        return out;
    }

    private static boolean isFoodShort(Settlement st, List<Container> storage) {
        return Storage.totalNutrition(storage) < st.residents.size() * Balance.COUNCIL_FOOD_SHORT_PER_RESIDENT;
    }

    private static Component formatGoodsList(Map<Item, Integer> items) {
        MutableComponent list = Component.empty();
        int n = 0;
        for (Map.Entry<Item, Integer> e : items.entrySet()) {
            if (n >= 3) break;
            if (n > 0) list.append(Component.literal(", "));
            list.append(Component.literal(e.getValue() + " × ").append(new ItemStack(e.getKey()).getHoverName()));
            n++;
        }
        if (items.size() > 3) {
            return Component.translatable("council.hearthholm.trade_more", list);
        }
        return list;
    }
}
