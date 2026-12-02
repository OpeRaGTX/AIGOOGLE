package io.github.operagtx.hearthholm.settlement;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.DropExperienceBlock;

import java.util.List;
import java.util.function.Predicate;

/**
 * Roles for settlement chests allowing automatic produce sorting by haulers and workers.
 * Each role defines an identifier, visual badge icon, theme color, and accepted items filter.
 */
public enum ChestRole {
    ALL("all", "📦", 0xFFB0BEC5, "gui.hearthholm.chest_role.all", stack -> true),
    MINING("mining", "⛏", 0xFF4DD0E1, "gui.hearthholm.chest_role.mining", ChestRole::isMining),
    WOOD("wood", "🪓", 0xFF81C784, "gui.hearthholm.chest_role.wood", ChestRole::isWood),
    FOOD("food", "🌾", 0xFFFFD54F, "gui.hearthholm.chest_role.food", ChestRole::isFood),
    HERD("herd", "🐑", 0xFFF48FB1, "gui.hearthholm.chest_role.herd", ChestRole::isHerd),
    SMITH("smith", "⚒", 0xFFFF7043, "gui.hearthholm.chest_role.smith", ChestRole::isSmith),
    BUILDING("building", "🧱", 0xFFFF8A65, "gui.hearthholm.chest_role.building", ChestRole::isBuilding),
    PARCEL("parcel", "✉", 0xFFCE93D8, "gui.hearthholm.chest_role.parcel", stack -> false);

    private final String id;
    private final String icon;
    private final int color;
    private final String translationKey;
    private final Predicate<ItemStack> filter;

    ChestRole(String id, String icon, int color, String translationKey, Predicate<ItemStack> filter) {
        this.id = id;
        this.icon = icon;
        this.color = color;
        this.translationKey = translationKey;
        this.filter = filter;
    }

    public String id() { return id; }
    public String icon() { return icon; }
    public int color() { return color; }
    public Component title() { return Component.translatable(translationKey); }
    public boolean accepts(ItemStack stack) { return !stack.isEmpty() && filter.test(stack); }

    public static ChestRole byId(String id) {
        if (id == null || id.isEmpty()) return ALL;
        for (ChestRole r : values()) {
            if (r.id.equalsIgnoreCase(id)) return r;
        }
        return ALL;
    }

    public static List<ChestRole> all() {
        return List.of(values());
    }

    private static boolean isFood(ItemStack stack) {
        return stack.has(DataComponents.FOOD)
                || stack.is(ItemTags.VILLAGER_PLANTABLE_SEEDS)
                || stack.is(Items.WHEAT)
                || stack.is(Items.CARROT)
                || stack.is(Items.POTATO)
                || stack.is(Items.BEETROOT)
                || stack.is(Items.MELON_SLICE)
                || stack.is(Items.SWEET_BERRIES)
                || stack.is(Items.GLOW_BERRIES)
                || stack.is(Items.SUGAR_CANE)
                || stack.is(Items.EGG)
                || stack.is(Items.PUMPKIN)
                || stack.is(Items.MELON);
    }

    private static boolean isMining(ItemStack stack) {
        return stack.is(ItemTags.COALS)
                || stack.is(Items.RAW_IRON)
                || stack.is(Items.RAW_GOLD)
                || stack.is(Items.RAW_COPPER)
                || stack.is(Items.DIAMOND)
                || stack.is(Items.EMERALD)
                || stack.is(Items.REDSTONE)
                || stack.is(Items.LAPIS_LAZULI)
                || stack.is(Items.AMETHYST_SHARD)
                || stack.is(Items.QUARTZ)
                || stack.is(Items.COBBLESTONE)
                || stack.is(Items.COBBLED_DEEPSLATE)
                || stack.is(Items.STONE)
                || stack.is(Items.DEEPSLATE)
                || stack.is(Items.ANDESITE)
                || stack.is(Items.DIORITE)
                || stack.is(Items.GRANITE)
                || stack.is(Items.TUFF)
                || stack.is(Items.GRAVEL)
                || stack.is(Items.FLINT)
                || stack.is(Items.OBSIDIAN)
                || (stack.getItem() instanceof BlockItem bi && bi.getBlock() instanceof DropExperienceBlock);
    }

    private static boolean isWood(ItemStack stack) {
        return stack.is(ItemTags.LOGS)
                || stack.is(ItemTags.PLANKS)
                || stack.is(ItemTags.SAPLINGS)
                || stack.is(ItemTags.LEAVES)
                || stack.is(Items.STICK)
                || stack.is(Items.BAMBOO);
    }

    private static boolean isHerd(ItemStack stack) {
        return stack.is(ItemTags.WOOL)
                || stack.is(Items.LEATHER)
                || stack.is(Items.FEATHER)
                || stack.is(Items.MILK_BUCKET)
                || stack.is(Items.LEAD)
                || stack.is(Items.HONEYCOMB)
                || stack.is(Items.HONEY_BOTTLE)
                || stack.is(Items.BEEF)
                || stack.is(Items.PORKCHOP)
                || stack.is(Items.MUTTON)
                || stack.is(Items.CHICKEN)
                || stack.is(Items.RABBIT);
    }

    private static boolean isSmith(ItemStack stack) {
        return stack.is(Items.IRON_INGOT)
                || stack.is(Items.GOLD_INGOT)
                || stack.is(Items.COPPER_INGOT)
                || stack.is(Items.NETHERITE_INGOT)
                || stack.is(Items.IRON_NUGGET)
                || stack.is(Items.GOLD_NUGGET)
                || stack.is(ItemTags.AXES)
                || stack.is(ItemTags.PICKAXES)
                || stack.is(ItemTags.SHOVELS)
                || stack.is(ItemTags.HOES)
                || stack.is(ItemTags.SWORDS)
                || stack.is(Items.BOW)
                || stack.is(Items.CROSSBOW)
                || stack.is(Items.SHIELD)
                || stack.is(ItemTags.HEAD_ARMOR)
                || stack.is(ItemTags.CHEST_ARMOR)
                || stack.is(ItemTags.LEG_ARMOR)
                || stack.is(ItemTags.FOOT_ARMOR);
    }

    private static boolean isBuilding(ItemStack stack) {
        if (stack.getItem() instanceof BlockItem bi) {
            var st = bi.getBlock().defaultBlockState();
            if (st.is(BlockTags.STAIRS)
                    || st.is(BlockTags.SLABS)
                    || st.is(BlockTags.WALLS)
                    || st.is(BlockTags.FENCES)
                    || st.is(BlockTags.DOORS)
                    || st.is(BlockTags.TRAPDOORS)) {
                return true;
            }
        }
        return stack.is(Items.BRICK)
                || stack.is(Items.BRICKS)
                || stack.is(Items.STONE_BRICKS)
                || stack.is(Items.MUD_BRICKS)
                || stack.is(Items.GLASS)
                || stack.is(Items.GLASS_PANE)
                || stack.is(Items.TORCH)
                || stack.is(Items.LANTERN)
                || stack.is(Items.LADDER);
    }
}
