package io.github.operagtx.hearthholm.perf;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.Storage;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleItemRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PERF3: a sleeping town keeps working at a tenth of its real pace.
 * <p><b>Measuring</b>: every time a worker unloads its pockets into a chest ({@code BaseJob.unloadInto}) the goods are
 * counted for the day, per item, as raw ({@code g}: gatherers - lumberjack, miner, farmer, fisher, herder, beekeeper) or
 * made ({@code c}: crafters). Haulers and fighters do not count (they move or loot, they do not produce). Three day slots
 * are kept in {@link Settlement#stats} ({@code prod.<slot>.<g|c>.<item>}, {@code prod.day.<slot>}).
 * <p><b>On waking</b>: for {@code min(days slept, 7)} days the town gets 10% of its mean day over the finished awake days
 * it measured. Raw goods simply appear; made goods use up their recipe's ingredients from the warehouse (no
 * ingredients, no goods). Nothing more comes once the warehouse is full. With no measured day yet, a small table by
 * profession, level and tool stands in for the gatherers; a measured day never counts for more than twice the table.
 * Food is not eaten while asleep.
 */
public final class SleepingWork {
    public static final double SHARE = 0.10;
    public static final int MAX_DAYS = 7;
    private static final int SLOTS = 3;

    private SleepingWork() {}

    /** What a gatherer of level 1 with its tool brings in one day (the fallback table). */
    private static final Map<String, Map<Item, Integer>> TABLE = Map.of(
            "lumberjack", Map.of(Items.OAK_LOG, 64),
            "miner", Map.of(Items.COBBLESTONE, 128, Items.COAL, 12, Items.RAW_IRON, 8),
            "farmer", Map.of(Items.WHEAT, 96),
            "fisher", Map.of(Items.COD, 16),
            "beekeeper", Map.of(Items.HONEYCOMB, 8),
            "herder", Map.of(Items.LEATHER, 4, Items.FEATHER, 8));

    private static boolean gatherer(String prof) {
        return TABLE.containsKey(prof);
    }

    private static boolean counts(String prof) {
        return !prof.equals("hauler") && !prof.equals("unemployed") && !prof.equals("guard") && !prof.equals("archer")
                && !prof.equals("crossbowman") && !prof.equals("warrior") && !prof.equals("knight") && !prof.equals("cavalryman")
                && !prof.equals("builder");
    }

    /** A worker just put {@code count} of {@code item} into a chest. */
    public static void record(SettlerEntity s, Item item, int count) {
        if (count <= 0 || !(s.level() instanceof ServerLevel sl)) return;
        String prof = s.professionId().getPath();
        if (!counts(prof)) return;
        Settlement st = s.settlement();
        if (st == null) return;
        int day = (int) SettlementService.day(sl);
        int slot = Math.floorMod(day, SLOTS);
        String dayKey = "prod.day." + slot;
        if (st.stats.getOrDefault(dayKey, Integer.MIN_VALUE) != day) {
            String prefix = "prod." + slot + ".";
            st.stats.keySet().removeIf(k -> k.startsWith(prefix));
            st.stats.put(dayKey, day);
        }
        st.count("prod." + slot + "." + (gatherer(prof) ? "g" : "c") + "." + BuiltInRegistries.ITEM.getKey(item), count);
    }

    /** Mean goods per day over the finished measured days: kind {@code g} or {@code c} -> item -> amount. */
    static Map<String, Map<Item, Double>> meanDay(Settlement st, int today) {
        Map<String, Map<Item, Double>> out = new HashMap<>();
        out.put("g", new LinkedHashMap<>());
        out.put("c", new LinkedHashMap<>());
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < SLOTS; i++) {
            Integer d = st.stats.get("prod.day." + i);
            if (d != null && d < today) slots.add(i);
        }
        if (slots.isEmpty()) return out;
        for (var e : st.stats.entrySet()) {
            String k = e.getKey();
            if (!k.startsWith("prod.") || k.startsWith("prod.day.")) continue;
            String[] p = k.split("\\.", 4);
            if (p.length < 4 || !slots.contains(Integer.parseInt(p[1]))) continue;
            Identifier id = Identifier.tryParse(p[3]);
            Item item = id == null ? null : BuiltInRegistries.ITEM.getValue(id);
            if (item == null || item == Items.AIR) continue;
            out.get(p[2]).merge(item, e.getValue() / (double) slots.size(), Double::sum);
        }
        return out;
    }

    /** The fallback table for this town's gatherers: profession x level x tool. */
    static Map<Item, Double> tableDay(ServerLevel level, Settlement st) {
        Map<Item, Double> out = new LinkedHashMap<>();
        for (ResidentRecord r : st.residents) {
            Map<Item, Integer> row = TABLE.get(r.profession.getPath());
            if (row == null) continue;
            double tool = level.getEntity(r.uuid) instanceof SettlerEntity e && !e.getMainHandItem().isEmpty() ? 1.0 : 0.6;
            double lvl = 1.0 + 0.1 * Math.max(0, r.level - 1);
            row.forEach((item, n) -> out.merge(item, n * tool * lvl, Double::sum));
        }
        return out;
    }

    /**
     * The town wakes after {@code days} asleep: its warehouse gets 10% of a measured day per day slept (at most 7).
     * Returns the number of goods added.
     */
    public static int produce(ServerLevel level, Settlement st, int days) {
        int d = Math.min(days, MAX_DAYS);
        if (d <= 0) return 0;
        List<Container> store = Storage.resolve(level, st.storagePositions());
        if (store.isEmpty()) return 0;
        Map<String, Map<Item, Double>> mean = meanDay(st, (int) SettlementService.day(level));
        Map<Item, Double> table = tableDay(level, st);
        Map<Item, Double> raw = mean.get("g");
        if (raw.isEmpty()) raw = table;
        int added = 0;
        for (var e : raw.entrySet()) {
            double perDay = e.getValue();
            Double cap = table.get(e.getKey());
            if (cap != null) perDay = Math.min(perDay, cap * 2);
            int n = (int) Math.floor(perDay * SHARE * d);
            if (n <= 0) continue;
            int put = insert(store, e.getKey(), n);
            added += put;
            if (put < n) return added;   // the warehouse is full
        }
        for (var e : mean.get("c").entrySet()) {
            int n = (int) Math.floor(e.getValue() * SHARE * d);
            for (int i = 0; i < n; i++) {
                int made = craftOne(level, store, e.getKey());
                if (made < 0) return added;   // full
                if (made == 0) break;   // no ingredients left
                added += made;
            }
        }
        return added;
    }

    private static int insert(List<Container> store, Item item, int n) {
        int put = 0;
        while (put < n) {
            int part = Math.min(item.getDefaultMaxStackSize(), n - put);
            ItemStack rest = Storage.insert(store, new ItemStack(item, part));
            put += part - rest.getCount();
            if (!rest.isEmpty()) break;
        }
        return put;
    }

    /** Makes one batch of {@code item} from ingredients in the warehouse: items made, 0 without ingredients, -1 when full. */
    private static int craftOne(ServerLevel level, List<Container> store, Item item) {
        for (Recipe<?> r : recipesFor(level, item)) {
            List<Ingredient> ings = r.placementInfo().ingredients();
            List<Item> use = ings.isEmpty() ? null : pick(store, ings);
            if (use == null) continue;
            ItemStack out = result(r);
            if (out.isEmpty()) continue;
            for (Item it : use) Storage.take(store, x -> x.is(it), 1);
            ItemStack rest = Storage.insert(store, out.copy());
            return rest.isEmpty() ? out.getCount() : -1;
        }
        return 0;
    }

    /** One warehouse item for each ingredient (counting what is left), or null when something is missing. */
    private static List<Item> pick(List<Container> store, List<Ingredient> ings) {
        Map<Item, Integer> left = new LinkedHashMap<>();
        for (Container c : store) for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack st = c.getItem(i);
            if (!st.isEmpty() && !st.isDamaged()) left.merge(st.getItem(), st.getCount(), Integer::sum);
        }
        List<Item> use = new ArrayList<>();
        for (Ingredient ing : ings) {
            Item found = null;
            for (var e : left.entrySet()) if (e.getValue() > 0 && ing.test(new ItemStack(e.getKey()))) { found = e.getKey(); break; }
            if (found == null) return null;
            left.merge(found, -1, Integer::sum);
            use.add(found);
        }
        return use;
    }

    private static ItemStack result(Recipe<?> r) {
        try {
            if (r instanceof ShapedRecipe s) return s.assemble(CraftingInput.EMPTY);
            if (r instanceof ShapelessRecipe s) return s.assemble(CraftingInput.EMPTY);
            if (r instanceof SingleItemRecipe s) return s.assemble(new SingleRecipeInput(ItemStack.EMPTY));
        } catch (RuntimeException ignored) {
        }
        return ItemStack.EMPTY;
    }

    private static Object indexFor;
    private static Map<Item, List<Recipe<?>>> index = Map.of();

    private static List<Recipe<?>> recipesFor(ServerLevel level, Item item) {
        var rm = level.recipeAccess();
        if (indexFor != rm) {
            Map<Item, List<Recipe<?>>> idx = new HashMap<>();
            for (RecipeHolder<?> h : rm.getRecipes()) {
                ItemStack out = result(h.value());
                if (!out.isEmpty()) idx.computeIfAbsent(out.getItem(), k -> new ArrayList<>()).add(h.value());
            }
            index = idx;
            indexFor = rm;
        }
        return index.getOrDefault(item, List.of());
    }
}
