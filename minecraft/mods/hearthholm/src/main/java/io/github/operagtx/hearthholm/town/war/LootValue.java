package io.github.operagtx.hearthholm.town.war;

import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.HashMap;
import java.util.Map;

/**
 * WAR3: what a stack is worth to a raider, in "marks" (a hearth mark = 8). Precious metals and gems first, then
 * crafted goods, weapons and armour by material, food and building stuff last. Raiders take the dearest stacks first
 * and stop at 25% of the town's whole chest value.
 */
public final class LootValue {
    private static final Map<Item, Double> UNIT = new HashMap<>();

    static {
        put(64, Items.NETHERITE_INGOT, Items.NETHERITE_BLOCK);
        put(32, Items.DIAMOND, Items.ENCHANTED_GOLDEN_APPLE);
        put(16, Items.NETHERITE_SCRAP);
        put(12, Items.EMERALD, Items.ENCHANTED_BOOK, Items.TOTEM_OF_UNDYING);
        put(6, Items.GOLD_INGOT, Items.GOLDEN_APPLE);
        put(4, Items.IRON_INGOT, Items.AMETHYST_SHARD);
        put(3, Items.RAW_GOLD);
        put(2, Items.RAW_IRON, Items.LAPIS_LAZULI, Items.QUARTZ);
        put(1, Items.COPPER_INGOT, Items.REDSTONE, Items.RAW_COPPER, Items.LEATHER, Items.BOOK);
        put(0.7, Items.GOLD_NUGGET);
        put(0.5, Items.IRON_NUGGET, Items.COAL, Items.CHARCOAL);
        put(81 * 4, Items.DIAMOND_BLOCK);
        put(9 * 12, Items.EMERALD_BLOCK);
        put(9 * 6, Items.GOLD_BLOCK);
        put(9 * 4, Items.IRON_BLOCK);
    }

    private static void put(double v, Item... items) { for (Item i : items) UNIT.put(i, v); }

    private LootValue() {}

    /** Value of one item of this stack. */
    public static double unit(ItemStack st) {
        if (st.isEmpty()) return 0;
        Item it = st.getItem();
        if (it == ModItems.HEARTH_MARK) return 8;
        if (it == ModItems.CARPENTRY_GOODS || it == ModItems.MASONRY_GOODS || it == ModItems.SMITHY_GOODS
                || it == ModItems.TAILORING_GOODS || it == ModItems.WEAVING_GOODS) return 6;
        if (it == ModItems.CLOTH) return 2;
        Double u = UNIT.get(it);
        double v = u != null ? u : 0.25;
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(it).getPath();
        if (u == null && st.getMaxStackSize() == 1) {   // tools, weapons, armour: by material
            v = id.startsWith("netherite_") ? 160 : id.startsWith("diamond_") ? 64 : id.startsWith("golden_") ? 12
                    : id.startsWith("iron_") || id.startsWith("chainmail_") ? 14 : id.contains("bow") || id.contains("trident") ? 8 : 2;
        } else if (u == null && st.has(DataComponents.FOOD)) v = 0.5;
        ItemEnchantments ench = st.get(DataComponents.ENCHANTMENTS);
        if (ench != null && !ench.isEmpty()) v += 10 * ench.size();
        return v;
    }

    public static double value(ItemStack st) { return unit(st) * st.getCount(); }
}
