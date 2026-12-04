package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.*;

import java.util.*;

/**
 * Index of the vanilla (and modded) recipes that make catalogue items, read from the server
 * {@link RecipeManager}. Rebuilt lazily whenever the recipe manager changes (/reload). Only
 * shaped, shapeless and single-item recipes (smelting, smoking, stonecutting...) are used;
 * recipes that unpack storage blocks are skipped so nobody turns iron blocks back into ingots.
 */
public final class Recipes {
    public record Option(Item result, ItemStack output, List<Ingredient> inputs, RecipeType<?> type) {
        public boolean cooking() { return Workshop.cooking(type); }
    }

    private static RecipeManager cachedFor;
    private static Map<Item, List<Option>> index = Map.of();

    private Recipes() {}

    public static synchronized List<Option> options(ServerLevel level, Item item) {
        RecipeManager rm = level.getServer().getRecipeManager();
        if (rm != cachedFor) {
            index = build(rm);
            cachedFor = rm;
        }
        return index.getOrDefault(item, List.of());
    }

    /** Options a workshop may use; cooking ones only with heat (stove or a furnace in the room). */
    public static List<Option> usable(ServerLevel level, Item item, Workshop shop, boolean heat) {
        return usable(level, item, shop, heat, false);
    }

    public static List<Option> usable(ServerLevel level, Item item, Workshop shop, boolean heat, boolean stonecutter) {
        List<Option> out = new ArrayList<>();
        if (stonecutter && shop == Workshop.MASONRY) io.github.operagtx.hearthholm.skills.ArtisanSkills.stone(out,item);
        for (Option o : options(level, item)) {
            if (!shop.recipeTypes().contains(o.type())) continue;
            if (o.cooking() && !heat) continue;
            out.add(o);
        }
        return out;
    }

    private static Map<Item, List<Option>> build(RecipeManager rm) {
        Set<Item> wanted = new HashSet<>();
        for (Workshop w : Workshop.values()) wanted.addAll(w.catalog());
        Map<Item, List<Option>> out = new HashMap<>();
        int n = 0;
        for (RecipeHolder<?> h : rm.getRecipes()) {
            Option o;
            try {
                o = option(h.value());
            } catch (RuntimeException e) {
                continue;
            }
            if (o == null || !wanted.contains(o.result())) continue;
            out.computeIfAbsent(o.result(), k -> new ArrayList<>()).add(o);
            n++;
        }
        // crafting first, then cooking; among the cooking options the raw materials (raw_iron...) come before the ore blocks
        for (List<Option> list : out.values()) list.sort(Comparator.<Option>comparingInt(o -> o.cooking() ? 1 : 0).thenComparingInt(o -> startsRaw(o) ? 0 : 1));
        Hearthholm.LOG.info("Hearthholm: indexed {} workshop recipes for {} items", n, out.size());
        return out;
    }

    private static Option option(Recipe<?> r) {
        List<Ingredient> inputs;
        ItemStack result;
        if (r instanceof ShapedRecipe sr) {
            List<ItemStack> grid = new ArrayList<>();
            inputs = new ArrayList<>();
            for (Optional<Ingredient> oi : sr.getIngredients()) {
                grid.add(oi.map(Recipes::first).orElse(ItemStack.EMPTY));
                oi.ifPresent(inputs::add);
            }
            result = sr.assemble(CraftingInput.of(sr.getWidth(), sr.getHeight(), grid));
        } else if (r instanceof ShapelessRecipe sl) {
            inputs = List.copyOf(sl.placementInfo().ingredients());
            List<ItemStack> grid = new ArrayList<>();
            for (Ingredient i : inputs) grid.add(first(i));
            result = sl.assemble(CraftingInput.of(grid.size(), 1, grid));
        } else if (r instanceof SingleItemRecipe si) {
            inputs = List.of(si.input());
            result = si.assemble(new SingleRecipeInput(first(si.input())));
        } else if (r instanceof net.minecraft.world.item.crafting.SmithingTransformRecipe st) {
            java.util.List<Ingredient> ins = new java.util.ArrayList<>();
            st.templateIngredient().ifPresent(ins::add);
            ins.add(st.baseIngredient());
            st.additionIngredient().ifPresent(ins::add);
            inputs = ins;
            result = st.assemble(new net.minecraft.world.item.crafting.SmithingRecipeInput(
                    st.templateIngredient().map(Recipes::first).orElse(ItemStack.EMPTY),
                    first(st.baseIngredient()),
                    st.additionIngredient().map(Recipes::first).orElse(ItemStack.EMPTY)));
        } else {
            return null;
        }
        if (result.isEmpty() || inputs.isEmpty()) return null;
        // wave N2: metal ingots are smelted from ore with fuel, never packed from nuggets (the smith used to hoard nuggets instead of smelting)
        if ((r instanceof ShapedRecipe || r instanceof ShapelessRecipe) && path(result.getItem()).endsWith("_ingot") && allNuggets(inputs)) return null;
        for (Ingredient i : inputs) {
            if (i.isEmpty()) return null;
            Optional<Holder<Item>> single = i.items().findFirst();
            // Skip single-ingredient uncrafting recipes (e.g., block -> 9 ingots), while still allowing multi-part craft (e.g., Anvil).
            if (inputs.size() == 1 && single.isPresent() && BuiltInRegistries.ITEM.getKey(single.get().value()).getPath().endsWith("_block")) return null;
        }
        return new Option(result.getItem(), result.copy(), inputs, r.getType());
    }

    private static String path(Item it) {
        return BuiltInRegistries.ITEM.getKey(it).getPath();
    }

    private static boolean allNuggets(List<Ingredient> inputs) {
        for (Ingredient i : inputs) if (!i.items().allMatch(h -> path(h.value()).endsWith("_nugget"))) return false;
        return true;
    }

    private static boolean startsRaw(Option o) {
        return o.inputs().getFirst().items().anyMatch(h -> path(h.value()).startsWith("raw_"));
    }

    private static ItemStack first(Ingredient i) {
        return i.items().findFirst().map(h -> new ItemStack(h.value())).orElse(ItemStack.EMPTY);
    }
}
