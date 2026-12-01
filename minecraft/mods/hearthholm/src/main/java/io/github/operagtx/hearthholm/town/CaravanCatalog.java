package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.Storage;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Supplier;

/**
 * Data-driven catalog for the Hearthholm Caravan Trader and Fair street vendors.
 *
 * <p>Features:
 * <ul>
 *   <li><b>Archetype specialization</b>: 60% of caravan offers (70% for fair vendors) come from the merchant's
 *       {@link MerchantArchetype}, and 40% from general pools; offer counts scale with {@link Balance#CARAVAN_OFFERS_BY_TIER}.</li>
 *   <li><b>Price variance</b>: regular offers vary by &plusmn;{@link Balance#CARAVAN_PRICE_VARIANCE_PERCENT}% per visit seed.</li>
 *   <li><b>Livestock animals</b> ({@code kind = "animal"}): cows, sheep, pigs, chickens, and horses.</li>
 *   <li><b>Rotating demand</b>: {@link Balance#CARAVAN_DEMAND_COUNT} settlement-producible goods pay +50% on sell.</li>
 *   <li><b>No blueprints</b>: blueprints are never sold by the caravan or fair vendors.</li>
 * </ul>
 */
public final class CaravanCatalog {
    public record SellRate(Item item, int batchSize, int marksPerBatch, int reserve) {}

    /**
     * One offer sold by the caravan or a fair vendor.
     * {@code kind} is {@code "item"}, {@code "animal"}, {@code "book"}, {@code "egg"}, or {@code "hire"}.
     */
    public record Offer(String kind, ItemStack stack, int price, int maxStock, String ref, int basePrice) {
        public Offer(String kind, ItemStack stack, int price, int maxStock, String ref) {
            this(kind, stack, price, maxStock, ref, price);
        }
    }

    public record PoolItem(String kind, Supplier<ItemStack> stack, int basePrice, int minStock, int maxStock, String ref) {
        public PoolItem(Item item, int count, int basePrice, int minStock, int maxStock) {
            this("item", () -> new ItemStack(item, count), basePrice, minStock, maxStock, "");
        }
    }

    private record BookEntry(ResourceKey<Enchantment> enchantment, int level) {}

    private CaravanCatalog() {}

    // ---- 1. Tiered sell rates & rotating demand ---------------------------------------------------------

    public static List<SellRate> sellRates() {
        List<SellRate> list = new ArrayList<>();
        // Tier 1: Bulk raw goods -> 1 mark per large batch
        addSell(list, Items.COBBLESTONE, 32, 1, 64);
        addSell(list, Items.COBBLED_DEEPSLATE, 32, 1, 64);
        addSell(list, Items.SAND, 32, 1, 48);
        addSell(list, Items.GRAVEL, 32, 1, 48);
        addSell(list, Items.DIRT, 32, 1, 64);
        addSell(list, Items.OAK_LOG, 16, 1, 48);
        addSell(list, Items.SPRUCE_LOG, 16, 1, 48);
        addSell(list, Items.BIRCH_LOG, 16, 1, 48);
        addSell(list, Items.DARK_OAK_LOG, 16, 1, 48);
        addSell(list, Items.ACACIA_LOG, 16, 1, 48);
        addSell(list, Items.JUNGLE_LOG, 16, 1, 48);
        addSell(list, Items.CHERRY_LOG, 16, 1, 48);
        addSell(list, Items.OAK_PLANKS, 24, 1, 64);
        addSell(list, Items.SPRUCE_PLANKS, 24, 1, 64);
        addSell(list, Items.BIRCH_PLANKS, 24, 1, 64);
        addSell(list, Items.WHEAT, 16, 1, 32);
        addSell(list, Items.CARROT, 16, 1, 32);
        addSell(list, Items.POTATO, 16, 1, 32);
        addSell(list, Items.BEETROOT, 16, 1, 32);
        addSell(list, Items.SUGAR_CANE, 16, 1, 24);
        addSell(list, Items.SWEET_BERRIES, 16, 1, 24);
        addSell(list, Items.EGG, 12, 1, 16);
        addSell(list, Items.FEATHER, 12, 1, 16);
        addSell(list, Items.STRING, 12, 1, 16);
        addSell(list, Items.BONE, 12, 1, 16);
        addSell(list, Items.ARROW, 16, 1, 32);
        addSell(list, Items.WOOL.white(), 12, 1, 16);
        addSell(list, Items.WOOL.brown(), 12, 1, 16);
        addSell(list, Items.WOOL.gray(), 12, 1, 16);
        addSell(list, Items.WOOL.black(), 12, 1, 16);
        addSell(list, Items.COD, 10, 1, 16);
        addSell(list, Items.SALMON, 10, 1, 16);
        addSell(list, Items.BREAD, 10, 1, 24);
        addSell(list, Items.APPLE, 10, 1, 16);
        addSell(list, Items.BAKED_POTATO, 10, 1, 24);
        addSell(list, Items.COAL, 10, 1, 24);
        addSell(list, Items.CHARCOAL, 10, 1, 24);
        addSell(list, Items.COPPER_INGOT, 8, 1, 24);
        addSell(list, Items.FLINT, 8, 1, 16);
        addSell(list, Items.BRICK, 8, 1, 24);
        addSell(list, Items.GLASS, 8, 1, 24);

        // Tier 2: Processed goods, livestock products, Hearthholm dishes & common ores
        addSell(list, Items.LEATHER, 8, 2, 16);
        addSell(list, Items.COOKED_BEEF, 8, 2, 16);
        addSell(list, Items.COOKED_PORKCHOP, 8, 2, 16);
        addSell(list, Items.COOKED_MUTTON, 8, 2, 16);
        addSell(list, Items.COOKED_CHICKEN, 8, 2, 16);
        addSell(list, Items.COOKED_COD, 8, 2, 16);
        addSell(list, Items.COOKED_SALMON, 8, 2, 16);
        addSell(list, Items.HONEYCOMB, 6, 2, 12);
        addSell(list, Items.HONEY_BOTTLE, 4, 2, 12);
        addSell(list, Items.PUMPKIN_PIE, 4, 2, 12);
        addSell(list, ModItems.food("cheese_wedge"), 6, 2, 12);
        addSell(list, ModItems.food("sausage"), 6, 2, 12);
        addSell(list, ModItems.food("rye_loaf"), 6, 2, 12);
        addSell(list, ModItems.food("porridge"), 6, 2, 12);
        addSell(list, ModItems.food("roast_vegetables"), 6, 2, 12);
        addSell(list, ModItems.food("smoked_fish"), 4, 2, 12);
        addSell(list, ModItems.food("fried_fish"), 4, 2, 12);
        addSell(list, ModItems.food("fish_pie"), 4, 2, 12);
        addSell(list, ModItems.food("berry_pie"), 4, 2, 12);
        addSell(list, ModItems.food("apple_pie"), 4, 2, 12);
        addSell(list, ModItems.food("honey_bun"), 4, 2, 12);
        addSell(list, ModItems.food("honey_pie"), 2, 3, 8);
        addSell(list, ModItems.food("meat_pie"), 2, 3, 8);
        addSell(list, ModItems.food("meat_stew"), 2, 3, 8);
        addSell(list, ModItems.food("ale"), 2, 3, 8);
        addSell(list, ModItems.food("cider"), 2, 3, 8);
        addSell(list, ModItems.food("herbal_tea"), 2, 3, 8);
        addSell(list, ModItems.food("mead"), 2, 4, 8);
        addSell(list, ModItems.HEALING_SALVE, 2, 4, 8);
        addSell(list, ModItems.CLOTH, 4, 2, 12);
        addSell(list, ModItems.CARPENTRY_GOODS, 1, 2, 0);
        addSell(list, ModItems.MASONRY_GOODS, 1, 2, 0);
        addSell(list, ModItems.SMITHY_GOODS, 1, 2, 0);
        addSell(list, ModItems.WEAVING_GOODS, 1, 2, 0);
        addSell(list, ModItems.TAILORING_GOODS, 1, 2, 0);
        addSell(list, Items.IRON_INGOT, 4, 2, 24);
        addSell(list, Items.REDSTONE, 8, 2, 24);
        addSell(list, Items.LAPIS_LAZULI, 6, 2, 16);
        addSell(list, Items.QUARTZ, 6, 2, 16);
        addSell(list, Items.GOLD_INGOT, 2, 3, 12);
        addSell(list, Items.SLIME_BALL, 2, 3, 8);
        addSell(list, Items.GLOWSTONE_DUST, 4, 3, 12);
        addSell(list, Items.ENDER_PEARL, 2, 4, 8);

        // Tier 3: Rare treasures (sold 1-by-1 for safety)
        addSell(list, Items.EMERALD, 1, 5, 0);
        addSell(list, Items.BLAZE_ROD, 1, 5, 0);
        addSell(list, Items.GHAST_TEAR, 1, 5, 0);
        addSell(list, Items.PHANTOM_MEMBRANE, 1, 5, 0);
        addSell(list, Items.NAUTILUS_SHELL, 1, 6, 0);
        addSell(list, ModItems.RIFT_SHARD, 1, 8, 4);
        addSell(list, Items.DIAMOND, 1, 12, 4);
        addSell(list, Items.ANCIENT_DEBRIS, 1, 28, 0);
        addSell(list, Items.NETHERITE_SCRAP, 1, 28, 0);
        addSell(list, Items.HEART_OF_THE_SEA, 1, 45, 0);
        addSell(list, Items.TOTEM_OF_UNDYING, 1, 45, 0);
        addSell(list, Items.NETHERITE_INGOT, 1, 95, 0);
        return list;
    }

    private static void addSell(List<SellRate> list, @Nullable Item item, int batchSize, int marksPerBatch, int reserve) {
        if (item != null && item != Items.AIR) {
            list.add(new SellRate(item, batchSize, marksPerBatch, reserve));
        }
    }

    /** Settlement-producible items eligible to become a visit's high-demand goods (+50% payout). */
    public static List<Item> demandCandidates() {
        List<Item> list = new ArrayList<>();
        for (Item item : new Item[]{
                Items.IRON_INGOT, Items.HONEYCOMB, Items.LEATHER, Items.WOOL.white(), ModItems.CLOTH,
                Items.COD, Items.SALMON, Items.OAK_LOG, Items.SPRUCE_LOG, Items.COAL, Items.COPPER_INGOT,
                ModItems.food("cheese_wedge"), ModItems.food("smoked_fish"), ModItems.food("meat_pie"),
                ModItems.food("mead"), ModItems.food("ale"),
                ModItems.CARPENTRY_GOODS, ModItems.MASONRY_GOODS, ModItems.SMITHY_GOODS,
                ModItems.WEAVING_GOODS, ModItems.TAILORING_GOODS,
                Items.WHEAT, Items.CARROT, Items.POTATO, Items.BREAD, ModItems.food("honey_pie")
        }) {
            if (item != null && item != Items.AIR) list.add(item);
        }
        return list;
    }

    /** Deterministic set of {@link Balance#CARAVAN_DEMAND_COUNT} high-demand items for {@code caravanSeed}. */
    public static Set<Item> demandedItems(int caravanSeed) {
        List<Item> pool = demandCandidates();
        if (pool.isEmpty() || Balance.CARAVAN_DEMAND_COUNT <= 0) return Set.of();
        Collections.shuffle(pool, new Random(caravanSeed * 48271L + 104729L));
        int count = Math.min(Balance.CARAVAN_DEMAND_COUNT, pool.size());
        return Set.copyOf(pool.subList(0, count));
    }

    /** Final sell payout per batch after applying demand (+50%) and active fair (+20%) bonuses. */
    public static int effectiveSellMarks(int baseMarks, boolean demanded, boolean fairActive) {
        int mult = 100
                + (demanded ? Balance.CARAVAN_DEMAND_BONUS_PERCENT : 0)
                + (fairActive ? Balance.FAIR_SELL_BONUS_PERCENT : 0);
        int out = Math.max(1, (baseMarks * mult + 50) / 100);
        if (demanded && out <= baseMarks) out = baseMarks + 1;
        return out;
    }

    /**
     * Wave N7: single seasonal price modifier in percent (100 = neutral).
     * Spring: seeds/saplings -20% (80); Autumn: food sold by settlement +20% (120);
     * Winter: coal/wood fuel &amp; food from trader +30% (130).
     */
    public static int seasonPriceModifier(Item item, @Nullable Seasons.Season season) {
        if (Balance.SEASONS_ENABLED == 0 || season == null || item == null || item == Items.AIR) return 100;
        return switch (season) {
            case SPRING -> isSeedOrSapling(item) ? 80 : 100;
            case AUTUMN -> Storage.nutrition(new ItemStack(item)) > 0 ? 120 : 100;
            case WINTER -> (Fuel.burn(item) >= 300 || Storage.nutrition(new ItemStack(item)) > 0) ? 130 : 100;
            default -> 100;
        };
    }

    private static boolean isSeedOrSapling(Item item) {
        if (item.builtInRegistryHolder().is(ItemTags.SAPLINGS)) return true;
        if (item == Items.WHEAT_SEEDS || item == Items.BEETROOT_SEEDS || item == Items.MELON_SEEDS
                || item == Items.PUMPKIN_SEEDS || item == Items.TORCHFLOWER_SEEDS || item == Items.PITCHER_POD
                || item == Items.CARROT || item == Items.POTATO || item == Items.COCOA_BEANS
                || item == Items.NETHER_WART) {
            return true;
        }
        for (PoolItem p : SAPLINGS_AND_SEEDS) {
            ItemStack st = p.stack().get();
            if (!st.isEmpty() && st.is(item)) return true;
        }
        return false;
    }

    // ---- 2. Specialized & general buy pools (NO blueprints!) --------------------------------------------

    public static final List<PoolItem> SAPLINGS_AND_SEEDS = List.of(
            new PoolItem(Items.CHERRY_SAPLING, 4, 5, 2, 4),
            new PoolItem(Items.MANGROVE_PROPAGULE, 4, 5, 2, 4),
            new PoolItem(Items.PALE_OAK_SAPLING, 4, 6, 2, 3),
            new PoolItem(Items.DARK_OAK_SAPLING, 4, 4, 2, 4),
            new PoolItem(Items.JUNGLE_SAPLING, 4, 4, 2, 4),
            new PoolItem(Items.ACACIA_SAPLING, 4, 4, 2, 4),
            new PoolItem(Items.FLOWERING_AZALEA, 4, 5, 2, 4),
            new PoolItem(Items.BAMBOO, 8, 4, 2, 4),
            new PoolItem(Items.MELON_SEEDS, 8, 3, 2, 4),
            new PoolItem(Items.PUMPKIN_SEEDS, 8, 3, 2, 4),
            new PoolItem(Items.BEETROOT_SEEDS, 16, 2, 2, 4),
            new PoolItem(Items.COCOA_BEANS, 8, 4, 2, 4),
            new PoolItem(Items.GLOW_BERRIES, 8, 4, 2, 4),
            new PoolItem(Items.SWEET_BERRIES, 8, 2, 2, 4),
            new PoolItem(Items.TORCHFLOWER_SEEDS, 2, 8, 1, 3),
            new PoolItem(Items.PITCHER_POD, 2, 8, 1, 3),
            new PoolItem(Items.LILY_PAD, 8, 3, 2, 4)
    );

    public static final List<PoolItem> LIVESTOCK_ANIMALS = List.of(
            new PoolItem("animal", () -> new ItemStack(Items.CHICKEN_SPAWN_EGG), 8, 1, 3, "chicken"),
            new PoolItem("animal", () -> new ItemStack(Items.PIG_SPAWN_EGG), 12, 1, 2, "pig"),
            new PoolItem("animal", () -> new ItemStack(Items.SHEEP_SPAWN_EGG), 14, 1, 2, "sheep"),
            new PoolItem("animal", () -> new ItemStack(Items.COW_SPAWN_EGG), 16, 1, 2, "cow"),
            new PoolItem("animal", () -> new ItemStack(Items.HORSE_SPAWN_EGG), 38, 1, 1, "horse")
    );

    public static final List<PoolItem> HORSE_TACK = List.of(
            new PoolItem(Items.SADDLE, 1, 14, 1, 2),
            new PoolItem(Items.LEATHER_HORSE_ARMOR, 1, 12, 1, 2),
            new PoolItem(Items.COPPER_HORSE_ARMOR, 1, 15, 1, 2),
            new PoolItem(Items.IRON_HORSE_ARMOR, 1, 20, 1, 2),
            new PoolItem(Items.LEAD, 4, 4, 2, 3),
            new PoolItem(Items.HAY_BLOCK, 8, 4, 2, 4)
    );

    public static final List<PoolItem> BLOCKS_AND_RESOURCES = List.of(
            new PoolItem(Items.MOSS_BLOCK, 16, 4, 2, 4),
            new PoolItem(Items.CALCITE, 16, 4, 2, 4),
            new PoolItem(Items.TERRACOTTA, 16, 4, 2, 4),
            new PoolItem(Items.MUD_BRICKS, 16, 4, 2, 4),
            new PoolItem(Items.STONE_BRICKS, 16, 4, 2, 4),
            new PoolItem(Items.DEEPSLATE_BRICKS, 16, 5, 2, 4),
            new PoolItem(Items.QUARTZ_BLOCK, 16, 8, 2, 4),
            new PoolItem(Items.PRISMARINE_BRICKS, 8, 7, 2, 4),
            new PoolItem(Items.GLOWSTONE, 8, 8, 2, 3),
            new PoolItem(Items.HONEY_BLOCK, 4, 8, 1, 3),
            new PoolItem(Items.OBSIDIAN, 4, 10, 1, 3),
            new PoolItem(Items.LANTERN, 8, 5, 2, 4),
            new PoolItem(Items.BOOKSHELF, 4, 9, 1, 3),
            new PoolItem(Items.RAW_COPPER_BLOCK, 4, 6, 2, 4)
    );

    public static final List<PoolItem> DECOR_AND_DYES = List.of(
            new PoolItem(Items.DYED_TERRACOTTA.white(), 16, 5, 2, 4),
            new PoolItem(Items.DYED_TERRACOTTA.red(), 16, 5, 2, 4),
            new PoolItem(Items.DYED_TERRACOTTA.cyan(), 16, 5, 2, 4),
            new PoolItem(Items.STAINED_GLASS.white(), 16, 5, 2, 4),
            new PoolItem(Items.STAINED_GLASS.lightBlue(), 16, 5, 2, 4),
            new PoolItem(Items.STAINED_GLASS.yellow(), 16, 5, 2, 4),
            new PoolItem(Items.CONCRETE_POWDER.white(), 16, 5, 2, 4),
            new PoolItem(Items.CONCRETE_POWDER.red(), 16, 5, 2, 4),
            new PoolItem(Items.CONCRETE_POWDER.lightBlue(), 16, 5, 2, 4),
            new PoolItem(Items.DYE.red(), 8, 3, 2, 4),
            new PoolItem(Items.DYE.blue(), 8, 3, 2, 4),
            new PoolItem(Items.DYE.yellow(), 8, 3, 2, 4),
            new PoolItem(Items.DYE.cyan(), 8, 3, 2, 4),
            new PoolItem(Items.DYE.purple(), 8, 3, 2, 4),
            new PoolItem(Items.FLOWER_POT, 4, 4, 2, 4),
            new PoolItem(Items.PAINTING, 2, 4, 1, 3),
            new PoolItem(Items.ITEM_FRAME, 4, 4, 1, 3),
            new PoolItem(Items.CANDLE, 8, 4, 2, 4)
    );

    public static final List<PoolItem> ARMORER_GEAR = List.of(
            new PoolItem(Items.IRON_SWORD, 1, 9, 1, 2),
            new PoolItem(Items.IRON_AXE, 1, 9, 1, 2),
            new PoolItem(Items.IRON_HELMET, 1, 11, 1, 2),
            new PoolItem(Items.IRON_CHESTPLATE, 1, 16, 1, 2),
            new PoolItem(Items.IRON_LEGGINGS, 1, 14, 1, 2),
            new PoolItem(Items.IRON_BOOTS, 1, 10, 1, 2),
            new PoolItem(Items.SHIELD, 1, 7, 1, 3),
            new PoolItem(Items.BOW, 1, 8, 1, 2),
            new PoolItem(Items.CROSSBOW, 1, 10, 1, 2),
            new PoolItem(Items.ARROW, 32, 6, 2, 4),
            new PoolItem(Items.SPECTRAL_ARROW, 16, 9, 1, 3),
            new PoolItem(Items.SADDLE, 1, 14, 1, 2),
            new PoolItem(Items.IRON_HORSE_ARMOR, 1, 18, 1, 2),
            new PoolItem(Items.LEATHER_HORSE_ARMOR, 1, 12, 1, 2)
    );

    /** At most 1 expensive diamond piece may appear per Armorer visit. */
    public static final List<PoolItem> ARMORER_DIAMOND = List.of(
            new PoolItem(Items.DIAMOND_SWORD, 1, 34, 1, 1),
            new PoolItem(Items.DIAMOND_CHESTPLATE, 1, 44, 1, 1),
            new PoolItem(Items.DIAMOND_HELMET, 1, 32, 1, 1),
            new PoolItem(Items.DIAMOND_PICKAXE, 1, 34, 1, 1)
    );

    /** Safe rare curiosities (never echo shards, mob heads, or boss eggs). */
    public static final List<PoolItem> CURIOSITY_RARES = List.of(
            new PoolItem(Items.AMETHYST_SHARD, 8, 6, 2, 4),
            new PoolItem(Items.AMETHYST_BLOCK, 4, 12, 1, 3),
            new PoolItem(Items.PRISMARINE_SHARD, 8, 6, 2, 4),
            new PoolItem(Items.PRISMARINE_CRYSTALS, 8, 7, 2, 4),
            new PoolItem(Items.SEA_LANTERN, 4, 10, 1, 3),
            new PoolItem(Items.GLOW_BERRIES, 8, 4, 2, 4),
            new PoolItem(Items.GLOW_INK_SAC, 6, 7, 1, 3),
            new PoolItem(Items.SPYGLASS, 1, 9, 1, 2),
            new PoolItem(Items.NAME_TAG, 2, 10, 1, 2),
            new PoolItem(Items.BUNDLE, 1, 6, 1, 2),
            new PoolItem(Items.SLIME_BALL, 4, 10, 1, 3),
            new PoolItem(Items.ENDER_PEARL, 2, 10, 1, 3),
            new PoolItem(Items.BLAZE_POWDER, 3, 12, 1, 2),
            new PoolItem(Items.MUSIC_DISC_13, 1, 22, 1, 1),
            new PoolItem(Items.MUSIC_DISC_CAT, 1, 22, 1, 1),
            new PoolItem(Items.MUSIC_DISC_BLOCKS, 1, 24, 1, 1),
            new PoolItem(Items.MUSIC_DISC_CHIRP, 1, 24, 1, 1),
            new PoolItem("item", () -> new ItemStack(ModItems.FORT_MAP), Balance.FORT_MAP_PRICE, 1, 1, "fort_map")
    );

    public static List<PoolItem> foodAndModPool() {
        List<PoolItem> list = new ArrayList<>();
        addPool(list, ModItems.food("honey_pie"), 4, 6, 2, 4);
        addPool(list, ModItems.food("meat_pie"), 4, 6, 2, 4);
        addPool(list, ModItems.food("mead"), 3, 7, 2, 3);
        addPool(list, ModItems.food("ale"), 4, 5, 2, 4);
        addPool(list, ModItems.food("cider"), 4, 5, 2, 4);
        addPool(list, ModItems.food("herbal_tea"), 4, 5, 2, 4);
        addPool(list, ModItems.HEALING_SALVE, 3, 9, 1, 3);
        addPool(list, ModItems.food("cheese_wedge"), 6, 4, 2, 4);
        addPool(list, ModItems.food("smoked_fish"), 6, 4, 2, 4);
        addPool(list, ModItems.food("fried_fish"), 6, 4, 2, 4);
        addPool(list, ModItems.food("fish_pie"), 4, 6, 2, 4);
        addPool(list, ModItems.food("berry_pie"), 4, 5, 2, 4);
        addPool(list, ModItems.food("apple_pie"), 4, 5, 2, 4);
        addPool(list, ModItems.food("honey_bun"), 4, 4, 2, 4);
        addPool(list, ModItems.food("sausage"), 6, 5, 2, 4);
        addPool(list, ModItems.food("rye_loaf"), 6, 4, 2, 4);
        addPool(list, ModItems.food("porridge"), 6, 4, 2, 4);
        addPool(list, ModItems.food("roast_vegetables"), 6, 4, 2, 4);
        addPool(list, Items.GOLDEN_CARROT, 8, 7, 2, 4);
        addPool(list, Items.GOLDEN_APPLE, 1, 14, 1, 2);
        addPool(list, Items.CAKE, 1, 4, 1, 3);
        addPool(list, Items.PUMPKIN_PIE, 6, 4, 2, 4);
        addPool(list, Items.COOKIE, 16, 2, 2, 4);
        return list;
    }

    public static List<PoolItem> grocerPool() {
        List<PoolItem> list = new ArrayList<>(foodAndModPool());
        addPool(list, Items.COCOA_BEANS, 8, 4, 2, 4);
        addPool(list, Items.SUGAR, 16, 3, 2, 4);
        addPool(list, Items.HONEY_BOTTLE, 4, 6, 2, 4);
        return list;
    }

    private static void addPool(List<PoolItem> list, @Nullable Item item, int count, int basePrice, int minS, int maxS) {
        if (item != null && item != Items.AIR) list.add(new PoolItem(item, count, basePrice, minS, maxS));
    }

    private static final List<BookEntry> ENCHANTED_BOOKS = List.of(
            new BookEntry(Enchantments.SHARPNESS, 3),
            new BookEntry(Enchantments.EFFICIENCY, 3),
            new BookEntry(Enchantments.UNBREAKING, 3),
            new BookEntry(Enchantments.PROTECTION, 3),
            new BookEntry(Enchantments.FORTUNE, 2),
            new BookEntry(Enchantments.LOOTING, 2),
            new BookEntry(Enchantments.FEATHER_FALLING, 3),
            new BookEntry(Enchantments.SILK_TOUCH, 1),
            new BookEntry(Enchantments.POWER, 3),
            new BookEntry(Enchantments.QUICK_CHARGE, 2),
            new BookEntry(Enchantments.PIERCING, 3),
            new BookEntry(Enchantments.FIRE_ASPECT, 2),
            new BookEntry(Enchantments.MENDING, 1)
    );

    private static final List<Item> COLLECTOR_SPAWN_EGGS = List.of(
            Items.FOX_SPAWN_EGG, Items.PANDA_SPAWN_EGG, Items.WOLF_SPAWN_EGG, Items.CAT_SPAWN_EGG,
            Items.PARROT_SPAWN_EGG, Items.AXOLOTL_SPAWN_EGG, Items.HORSE_SPAWN_EGG, Items.DONKEY_SPAWN_EGG,
            Items.CAMEL_SPAWN_EGG, Items.LLAMA_SPAWN_EGG, Items.BEE_SPAWN_EGG, Items.FROG_SPAWN_EGG,
            Items.GOAT_SPAWN_EGG, Items.TURTLE_SPAWN_EGG, Items.RABBIT_SPAWN_EGG, Items.POLAR_BEAR_SPAWN_EGG,
            Items.OCELOT_SPAWN_EGG, Items.ARMADILLO_SPAWN_EGG, Items.MOOSHROOM_SPAWN_EGG,
            Items.ALLAY_SPAWN_EGG, Items.SNIFFER_SPAWN_EGG
    );

    private static List<PoolItem> archetypePool(MerchantArchetype arch) {
        return switch (arch) {
            case FARMER -> {
                List<PoolItem> list = new ArrayList<>(SAPLINGS_AND_SEEDS);
                list.addAll(LIVESTOCK_ANIMALS);
                list.addAll(HORSE_TACK);
                yield list;
            }
            case BUILDER -> {
                List<PoolItem> list = new ArrayList<>(BLOCKS_AND_RESOURCES);
                list.addAll(DECOR_AND_DYES);
                yield list;
            }
            case ARMORER -> ARMORER_GEAR;
            case CURIOSITY -> CURIOSITY_RARES;
            case GROCER -> grocerPool();
        };
    }

    private static List<PoolItem> generalPool() {
        List<PoolItem> list = new ArrayList<>();
        list.addAll(SAPLINGS_AND_SEEDS);
        list.addAll(BLOCKS_AND_RESOURCES);
        list.addAll(foodAndModPool());
        list.addAll(HORSE_TACK);
        list.addAll(DECOR_AND_DYES);
        addPool(list, ModItems.WARM_COAT, 1, Balance.CARAVAN_COAT_PRICE, 1, 2);
        addPool(list, ModItems.FORT_MAP, 1, Balance.FORT_MAP_PRICE, 1, 1);
        return list;
    }

    /** Applies &plusmn;{@link Balance#CARAVAN_PRICE_VARIANCE_PERCENT}% variance to {@code basePrice} (minimum 1 mark). */
    public static int applyVariance(int basePrice, Random r) {
        int v = Math.max(0, Math.min(50, Balance.CARAVAN_PRICE_VARIANCE_PERCENT));
        int pct = v == 0 ? 100 : (100 - v) + r.nextInt(2 * v + 1);
        return Math.max(1, (basePrice * pct + 50) / 100);
    }

    /** Generates a fresh, tier-scaled, archetype-weighted rotating assortment for the main caravan (NO blueprints). */
    public static List<Offer> generateOffers(@Nullable ServerLevel level, Settlement s) {
        int[] tiers = Balance.CARAVAN_OFFERS_BY_TIER;
        int tierIdx = Math.max(0, Math.min(tiers.length - 1, s.tier().index()));
        int targetTotal = tiers[tierIdx];
        if (targetTotal <= 0) return List.of();

        Random r = new Random(s.civic.caravanSeed * 31L + 7919L);
        boolean hasEgg = s.civic.caravanSeed == 100100 || r.nextInt(100) < 45;
        int specialCount = Math.min(targetTotal, hasEgg ? 3 : 2);
        int poolSlots = Math.max(0, targetTotal - specialCount);
        int archSlots = Math.round(poolSlots * 0.6f);
        int genSlots = poolSlots - archSlots;

        Seasons.Season season = level != null ? Seasons.season(level) : null;
        MerchantArchetype arch = MerchantArchetype.current(s);
        List<Offer> out = new ArrayList<>(targetTotal);
        Set<String> seen = new HashSet<>();

        if (arch == MerchantArchetype.FARMER && archSlots > 0) {
            List<PoolItem> animals = new ArrayList<>(LIVESTOCK_ANIMALS);
            Collections.shuffle(animals, r);
            addFromPool(out, seen, animals, 1, r, season);
        }
        if (arch == MerchantArchetype.ARMORER && archSlots > 1 && r.nextInt(100) < 55) {
            List<PoolItem> diamonds = new ArrayList<>(ARMORER_DIAMOND);
            Collections.shuffle(diamonds, r);
            addFromPool(out, seen, diamonds, 1, r, season);
        }
        if ((season == Seasons.Season.AUTUMN || season == Seasons.Season.WINTER) && poolSlots > out.size() && ModItems.WARM_COAT != null) {
            addFromPool(out, seen, List.of(new PoolItem(ModItems.WARM_COAT, 1, Balance.CARAVAN_COAT_PRICE, 1, 2)), 1, r, season);
        }

        List<PoolItem> archList = new ArrayList<>(archetypePool(arch));
        Collections.shuffle(archList, r);
        int addedArch = out.size();
        addFromPool(out, seen, archList, Math.max(0, archSlots - addedArch), r, season);

        List<PoolItem> genList = new ArrayList<>(generalPool());
        Collections.shuffle(genList, r);
        addFromPool(out, seen, genList, Math.max(0, poolSlots - out.size()), r, season);

        if (out.size() < poolSlots) {
            addFromPool(out, seen, archList, poolSlots - out.size(), r, season);
        }

        // Special slots at the end: Enchanted Book (50m), Rare Recruit (30m), optional Collector Spawn Egg (100m)
        if (out.size() < targetTotal) {
            BookEntry bk = ENCHANTED_BOOKS.get(r.nextInt(ENCHANTED_BOOKS.size()));
            ItemStack bookStack = makeEnchantedBook(level, bk.enchantment(), bk.level());
            out.add(new Offer("book", bookStack, Balance.PRICE_ENCHANTED_BOOK, 1,
                    bk.enchantment().identifier().getPath() + "_" + bk.level(), Balance.PRICE_ENCHANTED_BOOK));
        }
        if (out.size() < targetTotal) {
            out.add(new Offer("hire", new ItemStack(Items.NAME_TAG), Balance.PRICE_RARE_HIRE, 1, "", Balance.PRICE_RARE_HIRE));
        }
        if (hasEgg && out.size() < targetTotal) {
            Item egg = COLLECTOR_SPAWN_EGGS.get(r.nextInt(COLLECTOR_SPAWN_EGGS.size()));
            out.add(new Offer("egg", new ItemStack(egg, 1), Balance.PRICE_COLLECTOR_EGG, 1, "collector_egg", Balance.PRICE_COLLECTOR_EGG));
        }
        return out;
    }

    /** Generates 5-6 offers for a Fair street vendor using {@code arch} (70% archetype, 30% general). */
    public static List<Offer> generateVendorOffers(@Nullable ServerLevel level, Settlement s, MerchantArchetype arch, int vendorIndex) {
        Random r = new Random(s.fair.seed ^ ((vendorIndex + 1L) * 0x9E3779B97F4A7C15L));
        int total = 5 + r.nextInt(2);
        int archSlots = Math.round(total * 0.7f);
        List<Offer> out = new ArrayList<>(total);
        Set<String> seen = new HashSet<>();

        Seasons.Season season = level != null ? Seasons.season(level) : null;
        if (arch == MerchantArchetype.FARMER) {
            List<PoolItem> animals = new ArrayList<>(LIVESTOCK_ANIMALS);
            Collections.shuffle(animals, r);
            addFromPool(out, seen, animals, 1, r, season);
        } else if (arch == MerchantArchetype.CURIOSITY && total >= 5) {
            BookEntry bk = ENCHANTED_BOOKS.get(r.nextInt(ENCHANTED_BOOKS.size()));
            ItemStack bookStack = makeEnchantedBook(level, bk.enchantment(), bk.level());
            out.add(new Offer("book", bookStack, applyVariance(Balance.PRICE_ENCHANTED_BOOK, r), 1,
                    bk.enchantment().identifier().getPath() + "_" + bk.level(), Balance.PRICE_ENCHANTED_BOOK));
            seen.add("book");
        } else if (arch == MerchantArchetype.ARMORER && r.nextInt(100) < 40) {
            List<PoolItem> diamonds = new ArrayList<>(ARMORER_DIAMOND);
            Collections.shuffle(diamonds, r);
            addFromPool(out, seen, diamonds, 1, r, season);
        }

        List<PoolItem> archList = new ArrayList<>(archetypePool(arch));
        Collections.shuffle(archList, r);
        addFromPool(out, seen, archList, Math.max(0, archSlots - out.size()), r, season);

        List<PoolItem> genList = new ArrayList<>(generalPool());
        Collections.shuffle(genList, r);
        addFromPool(out, seen, genList, Math.max(0, total - out.size()), r, season);

        if (out.size() < total) {
            addFromPool(out, seen, archList, total - out.size(), r, season);
        }
        return out;
    }

    private static void addFromPool(List<Offer> out, Set<String> seen, List<PoolItem> pool, int count, Random r,
                                    @Nullable Seasons.Season season) {
        if (count <= 0) return;
        int added = 0;
        for (PoolItem e : pool) {
            if (added >= count) break;
            ItemStack st = e.stack().get();
            if (st == null || st.isEmpty()) continue;
            String key = e.kind() + ":" + (e.ref().isEmpty() ? st.getItem().toString() : e.ref());
            if (!seen.add(key)) continue;
            int stock = e.minStock() + (e.maxStock() > e.minStock() ? r.nextInt(e.maxStock() - e.minStock() + 1) : 0);
            int sMod = (season == Seasons.Season.SPRING || season == Seasons.Season.WINTER)
                    ? seasonPriceModifier(st.getItem(), season) : 100;
            int base = Math.max(1, (e.basePrice() * sMod + 50) / 100);
            int price = applyVariance(base, r);
            out.add(new Offer(e.kind(), st, price, stock, e.ref(), base));
            added++;
        }
    }

    /** Builds a real MC 26.3 Enchanted Book with {@code DataComponents.STORED_ENCHANTMENTS}. */
    public static ItemStack makeEnchantedBook(@Nullable ServerLevel level, ResourceKey<Enchantment> key, int lvl) {
        ItemStack stack = new ItemStack(Items.ENCHANTED_BOOK);
        if (level != null) {
            HolderLookup.RegistryLookup<Enchantment> lookup = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            lookup.get(key).ifPresent(holder -> {
                ItemEnchantments.Mutable mut = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
                mut.set(holder, lvl);
                stack.set(DataComponents.STORED_ENCHANTMENTS, mut.toImmutable());
            });
        }
        return stack;
    }

    /** Builds an enchanted tool or weapon stack cleanly (also reused by TavernMaster gifts). */
    public static ItemStack makeEnchantedItem(@Nullable ServerLevel level, Item item,
                                              ResourceKey<Enchantment> ench1, int lvl1,
                                              @Nullable ResourceKey<Enchantment> ench2, int lvl2) {
        ItemStack stack = new ItemStack(item);
        if (level != null) {
            HolderLookup.RegistryLookup<Enchantment> lookup = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            ItemEnchantments.Mutable mut = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            lookup.get(ench1).ifPresent(h -> mut.set(h, lvl1));
            if (ench2 != null && lvl2 > 0) lookup.get(ench2).ifPresent(h -> mut.set(h, lvl2));
            stack.set(DataComponents.ENCHANTMENTS, mut.toImmutable());
        }
        return stack;
    }

    public static Component offerLabel(Offer o) {
        return switch (o.kind()) {
            case "hire" -> Component.translatable("trade.hearthholm.hire");
            case "animal" -> Component.translatable("trade.hearthholm.animal." + o.ref())
                    .withStyle(ChatFormatting.AQUA);
            case "egg" -> Component.translatable("trade.hearthholm.collector_egg", o.stack().getHoverName())
                    .withStyle(ChatFormatting.LIGHT_PURPLE);
            case "book" -> {
                ItemEnchantments stored = o.stack().get(DataComponents.STORED_ENCHANTMENTS);
                if (stored != null && !stored.isEmpty()) {
                    var entry = stored.entrySet().iterator().next();
                    yield Enchantment.getFullname(entry.getKey(), entry.getIntValue());
                }
                yield o.stack().getHoverName();
            }
            default -> Component.translatable("trade.hearthholm.item", o.stack().getCount(), o.stack().getHoverName());
        };
    }
}
