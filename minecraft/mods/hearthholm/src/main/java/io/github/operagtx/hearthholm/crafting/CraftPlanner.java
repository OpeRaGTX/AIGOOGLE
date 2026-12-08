package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.crafting.Recipes.Option;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Decides what a crafter makes: the first unmet order of its workshop whose ingredients are in
 * the warehouse (or the default meal stock for cooks), and explains why an order is stuck.
 * Ingredients are matched greedily, picking the most plentiful fitting item for each slot.
 */
public final class CraftPlanner {
    public static final int MAX_BATCHES = 12;

    private CraftPlanner() {}

    /** A crafting job: what to make, how many times, and which items to take for that. */
    public record Plan(Item order, Option option, int batches, Map<Item, Integer> take) {}

    /** Result of evaluating one order. {@code plan} is set when work is possible now. */
    public record Verdict(Item item, int target, int stock, @Nullable Plan plan, Component status, int color) {}

    public static final int OK = 0xFF8FD46B, WARN = 0xFFE8B84A, BAD = 0xFFE36B5B, DIM = 0xFFA6977E;

    public static Map<Item, Integer> stock(List<Container> containers) {
        Map<Item, Integer> out = new HashMap<>();
        for (Container c : containers)
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && !s.isDamaged() && !Masterpieces.is(s)) out.merge(s.getItem(), s.getCount(), Integer::sum);
            }
        return out;
    }

    public static Map<Item, Integer> stock(Iterable<ItemStack> stacks) {
        Map<Item, Integer> out = new HashMap<>();
        for (ItemStack s : stacks) if (!s.isEmpty() && !Masterpieces.is(s)) out.merge(s.getItem(), s.getCount(), Integer::sum);
        return out;
    }

    /** Takes one batch of inputs out of {@code stock} (mutated); returns what was used or null. */
    public static @Nullable Map<Item, Integer> allocate(Option o, Map<Item, Integer> stock) {
        Map<Item, Integer> used = new HashMap<>();
        for (Ingredient ing : o.inputs()) {
            Item best = null;
            int bestCount = 0;
            for (Map.Entry<Item, Integer> e : stock.entrySet()) {
                if (e.getValue() > bestCount && ing.acceptsItem(e.getKey().builtInRegistryHolder())) {
                    best = e.getKey();
                    bestCount = e.getValue();
                }
            }
            if (best == null) {
                used.forEach((it, n) -> stock.merge(it, n, Integer::sum));
                return null;
            }
            stock.merge(best, -1, Integer::sum);
            used.merge(best, 1, Integer::sum);
        }
        return used;
    }

    /** How many batches the stock allows (up to {@code max}); fills {@code take}. */
    public static int batches(Option o, Map<Item, Integer> stock, int max, Map<Item, Integer> take) {
        Map<Item, Integer> s = new HashMap<>(stock);
        int n = 0;
        int itemsPerBatch = o.inputs().size();
        while (n < max && (n + 1) * itemsPerBatch <= 64 * 10) {
            Map<Item, Integer> used = allocate(o, s);
            if (used == null) break;
            used.forEach((it, k) -> take.merge(it, k, Integer::sum));
            n++;
        }
        return n;
    }

    /** The first ingredient the stock cannot cover for one batch, with how many are missing. */
    public static Component lacking(Option o, Map<Item, Integer> stock) {
        Map<Ingredient, Integer> need = new LinkedHashMap<>();
        for (Ingredient i : o.inputs()) need.merge(i, 1, Integer::sum);
        for (Map.Entry<Ingredient, Integer> e : need.entrySet()) {
            int have = 0;
            for (Map.Entry<Item, Integer> s : stock.entrySet())
                if (s.getValue() > 0 && e.getKey().acceptsItem(s.getKey().builtInRegistryHolder())) have += s.getValue();
            if (have < e.getValue()) {
                ItemStack shown = e.getKey().items().findFirst().map(h -> new ItemStack(h.value())).orElse(ItemStack.EMPTY);
                return Component.translatable("order.hearthholm.needs", e.getValue() - have, shown.getHoverName());
            }
        }
        return Component.translatable("order.hearthholm.needs_more");
    }

    public static @Nullable BuildingRecord workshop(Settlement st, Workshop kind) {
        for (BuildingRecord b : st.buildings) {
            if (!b.is(kind.role()) || !b.valid() || b.stations().isEmpty()) continue;
            for (BlockPos p : b.stations()) {
                if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, p)) return b;
            }
        }
        return null;
    }

    public static boolean heat(Workshop kind, @Nullable BuildingRecord shop) {
        return kind.ownHeat() || (shop != null && shop.has(BuildingRecord.FURNACE));
    }

    /** Orders of this workshop kind (Tavern uses its own dedicated keg-menu orders). */
    public static List<Settlement.Order> ordersFor(Settlement st, Workshop kind) {
        List<Settlement.Order> out = new ArrayList<>();
        List<Settlement.Order> source = kind == Workshop.TAVERN ? st.tavernOrders : st.orders;
        for (Settlement.Order o : source) if (kind.catalog().contains(o.item())) out.add(o);
        if (kind != Workshop.TAVERN) {   // wave S1: the council's stock norms, unless the player ordered the same item
            for (Map.Entry<Item, Integer> e : st.councilStock.entrySet()) {
                if (!kind.catalog().contains(e.getKey())) continue;
                boolean mine = false;
                for (Settlement.Order o : source) if (o.item() == e.getKey()) { mine = true; break; }
                if (!mine) out.add(new Settlement.Order(e.getKey(), e.getValue()));
            }
        }
        return out;
    }

    public static Verdict evaluate(ServerLevel level, Settlement st, Workshop kind, Settlement.Order order,
                                   Map<Item, Integer> stock, @Nullable BuildingRecord shop, boolean crafterPresent) {
        boolean stonecutter = kind == Workshop.MASONRY && st.residents.stream().anyMatch(r -> r.profession.equals(kind.profession()) && r.perks.contains("mason_stonecutter"));
        return evaluate(level,st,kind,order,stock,shop,crafterPresent,stonecutter);
    }

    private static Verdict evaluate(ServerLevel level, Settlement st, Workshop kind, Settlement.Order order,
                                    Map<Item,Integer> stock, @Nullable BuildingRecord shop, boolean crafterPresent, boolean stonecutter) {
        Item item = order.item();
        int have = stock.getOrDefault(item, 0);
        if (have >= order.amount()) return new Verdict(item, order.amount(), have, null, Component.translatable("order.hearthholm.stocked"), OK);
        if (shop == null) return new Verdict(item, order.amount(), have, null,
                Component.translatable("order.hearthholm.no_workshop", kind.label()), BAD);
        if (!crafterPresent) return new Verdict(item, order.amount(), have, null,
                Component.translatable("order.hearthholm.no_crafter", Component.translatable("profession.hearthholm." + kind.profession().getPath())), BAD);
        boolean heat = heat(kind, shop);
        List<Option> opts = Recipes.usable(level, item, kind, heat, stonecutter);
        if (kind == Workshop.SMITHY && item == io.github.operagtx.hearthholm.registry.ModItems.SAMURAI_BLADE) {   // wave W7: smith only, after the research
            if (!io.github.operagtx.hearthholm.item.samurai.SamuraiBlade.researched(st)) return new Verdict(item, order.amount(), have, null,
                    Component.translatable("order.hearthholm.needs_research", Component.translatable("lab.hearthholm.tech.samurai_blade")), BAD);
            io.github.operagtx.hearthholm.item.samurai.SamuraiBlade.forgeOptions(st, item, opts);
        }
        if (opts.isEmpty()) {
            boolean needsFurnace = !Recipes.usable(level, item, kind, true).isEmpty();
            return new Verdict(item, order.amount(), have, null,
                    Component.translatable(needsFurnace ? "order.hearthholm.needs_furnace" : "order.hearthholm.no_recipe"), BAD);
        }
        Component lack = null, fuelLack = null;
        boolean noFuel = Fuel.available(stock) <= 0 && st.stats.getOrDefault(Fuel.BUFFER, 0) < Fuel.BATCH;
        for (Option o : opts) {
            int perBatch = Math.max(1, o.output().getCount());
            int wantBatches = Math.min(MAX_BATCHES, (order.amount() - have + perBatch - 1) / perBatch);
            Map<Item, Integer> take = new HashMap<>();
            int n = batches(o, stock, wantBatches, take);
            if (o.cooking() && noFuel && n > 0) {   // wave N2: the ore is there, only the fuel is missing; with no ore the material is reported instead
                if (fuelLack == null) fuelLack = Component.translatable("order.hearthholm.needs_fuel");
                continue;
            }
            if (n > 0) {
                String who = st.crafting.get(item);
                Component status = who != null ? Component.translatable("order.hearthholm.crafting", who)
                        : Component.translatable("order.hearthholm.queued");
                return new Verdict(item, order.amount(), have, new Plan(item, o, n, take), status, WARN);
            }
            if (lack == null) lack = lacking(o, stock);
        }
        if (fuelLack != null) lack = fuelLack;
        return new Verdict(item, order.amount(), have, null, lack, BAD);
    }

    public static boolean hasCrafter(Settlement st, Workshop kind) {
        for (ResidentRecord r : st.residents) if (r.profession.equals(kind.profession())) return true;
        return false;
    }

    /**
     * What a crafter of this kind should do now. Returns a verdict with a plan, or the verdict
     * that best explains why nothing can be made (null when there is simply nothing to do).
     */
    public static @Nullable Verdict choose(ServerLevel level, Settlement st, Workshop kind, @Nullable BuildingRecord shop) {
        return choose(level,st,kind,shop,false);
    }

    public static @Nullable Verdict choose(ServerLevel level, Settlement st, Workshop kind, @Nullable BuildingRecord shop, boolean stonecutter) {
        List<Container> storage = Storage.resolve(level, st.storagePositions());
        Map<Item, Integer> stock = stock(storage);
        List<Settlement.Order> orders = ordersFor(st, kind);
        if (orders.isEmpty() && kind == Workshop.KITCHEN) {
            for (Settlement.Order d : io.github.operagtx.hearthholm.town.Feasts.dishOrders(st, stock)) {   // wave W6: helping dishes first, when they can be made
                Verdict v = evaluate(level, st, kind, d, stock, shop, true, stonecutter);
                if (v.plan() != null) return v;
            }
            int meals = 0;
            for (Item it : kind.catalog()) meals += stock.getOrDefault(it, 0);
            int targetMeals = io.github.operagtx.hearthholm.town.council.Council.mealTarget(st);
            if (meals >= targetMeals) return null;
            for (Item it : kind.catalog()) orders.add(new Settlement.Order(it, stock.getOrDefault(it, 0) + targetMeals - meals));
        }
        if (kind == Workshop.CARPENTRY) {   // wave R1: standing leather work, after the player's and the council's orders
            for (Settlement.Order t : Tannery.orders(level, st, stock)) {
                boolean dup = false;
                for (Settlement.Order o : orders) if (o.id().equals(t.id())) { dup = true; break; }
                if (!dup) orders.add(t);
            }
        }
        Verdict firstProblem = null;
        for (Settlement.Order o : orders) {
            Verdict v = evaluate(level, st, kind, o, stock, shop, true, stonecutter);
            if (v.plan() != null) return v;
            if (firstProblem == null && v.stock() < v.target()) firstProblem = v;
        }
        if (kind == Workshop.SMITHY) {   // R6: traps for the guards, only when they can be made now (never a "lacks" reason)
            Settlement.Order t = io.github.operagtx.hearthholm.combat.Traps.standingOrder(level, st, stock);
            if (t != null) {
                Verdict v = evaluate(level, st, kind, t, stock, shop, true, stonecutter);
                if (v.plan() != null) return v;
            }
        }
        return firstProblem;
    }
}
