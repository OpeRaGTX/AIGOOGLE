package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Scalable, data-driven catalog for the Hearthholm Caravan Trader.
 *
 * <p>Design goals:
 * <ul>
 *   <li><b>Fair, tiered selling economy</b>: easy-to-farm/mine items pay 1 mark per large batch
 *       (e.g., 32 cobble = 1 mark, 16 wheat = 1 mark), processed/mod goods pay fair mid prices
 *       (honey pie, mead, iron), and rare treasures pay high value (diamonds, emeralds, debris).</li>
 *   <li><b>Fresh rotating stock with per-item quantity limits</b>: each caravan visit shuffles
 *       saplings, seeds, interesting blocks/resources, vanilla &amp; Hearthholm foods, gear,
 *       a real enchanted book, a rare recruit, and a chance for 1 random collector's mob spawn egg
 *       priced at {@link Balance#PRICE_COLLECTOR_EGG} (100 marks).</li>
 *   <li><b>No blueprints</b>: blueprints are intentionally excluded from caravan offers.</li>
 * </ul>
 */
public final class CaravanCatalog {
    /**
     * What the trader buys from the player / settlement:
     * {@code batchSize} items yield {@code marksPerBatch} Hearth Marks; warehouse keeps {@code reserve}.
     */
    public record SellRate(Item item, int batchSize, int marksPerBatch, int reserve) {}

    /**
     * One offer sold by the caravan on this visit.
     * {@code kind} is {@code "item"}, {@code "book"}, {@code "egg"}, or {@code "hire"}.
     */
    public record Offer(String kind, ItemStack stack, int price, int maxStock, String ref) {}

    private record PoolEntry(Item item, int count, int price, int minStock, int maxStock) {}
    private record BookEntry(ResourceKey<Enchantment> enchantment, int level, int price) {}

    private CaravanCatalog() {}

    // ---- 1. Honest, tiered sell rates (easy = 1 mark, crafted/mod = mid, rare = high) ----------------

    public static List<SellRate> sellRates() {
        List<SellRate> list = new ArrayList<>();
        // Tier 1: Bulk / easy-to-gather raw goods -> 1 mark per large batch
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
        addSell(list, Items.IRON_INGOT, 4, 2, 24);
        addSell(list, Items.REDSTONE, 8, 2, 24);
        addSell(list, Items.LAPIS_LAZULI, 6, 2, 16);
        addSell(list, Items.QUARTZ, 6, 2, 16);
        addSell(list, Items.GOLD_INGOT, 2, 3, 12);
        addSell(list, Items.SLIME_BALL, 2, 3, 8);
        addSell(list, Items.GLOWSTONE_DUST, 4, 3, 12);
        addSell(list, Items.ENDER_PEARL, 2, 4, 8);

        // Tier 3: Rare & hard-to-get treasures -> high fair mark payouts (sold 1-by-1 for safety)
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

    // ---- 2. Rotating buy pools (shuffled every visit, limited stock, NO blueprints!) ----------------

    private static final List<PoolEntry> SAPLINGS_AND_SEEDS = List.of(
            new PoolEntry(Items.CHERRY_SAPLING, 4, 5, 2, 4),
            new PoolEntry(Items.MANGROVE_PROPAGULE, 4, 5, 2, 4),
            new PoolEntry(Items.PALE_OAK_SAPLING, 4, 6, 2, 3),
            new PoolEntry(Items.DARK_OAK_SAPLING, 4, 4, 2, 4),
            new PoolEntry(Items.JUNGLE_SAPLING, 4, 4, 2, 4),
            new PoolEntry(Items.ACACIA_SAPLING, 4, 4, 2, 4),
            new PoolEntry(Items.FLOWERING_AZALEA, 4, 5, 2, 4),
            new PoolEntry(Items.BAMBOO, 8, 4, 2, 4),
            new PoolEntry(Items.MELON_SEEDS, 8, 3, 2, 4),
            new PoolEntry(Items.PUMPKIN_SEEDS, 8, 3, 2, 4),
            new PoolEntry(Items.BEETROOT_SEEDS, 16, 2, 2, 4),
            new PoolEntry(Items.COCOA_BEANS, 8, 4, 2, 4),
            new PoolEntry(Items.GLOW_BERRIES, 8, 4, 2, 4),
            new PoolEntry(Items.SWEET_BERRIES, 8, 2, 2, 4),
            new PoolEntry(Items.TORCHFLOWER_SEEDS, 2, 8, 1, 3),
            new PoolEntry(Items.PITCHER_POD, 2, 8, 1, 3),
            new PoolEntry(Items.LILY_PAD, 8, 3, 2, 4)
    );

    private static final List<PoolEntry> BLOCKS_AND_RESOURCES = List.of(
            new PoolEntry(Items.MOSS_BLOCK, 16, 4, 2, 4),
            new PoolEntry(Items.CALCITE, 16, 4, 2, 4),
            new PoolEntry(Items.TERRACOTTA, 16, 4, 2, 4),
            new PoolEntry(Items.MUD_BRICKS, 16, 4, 2, 4),
            new PoolEntry(Items.QUARTZ_BLOCK, 16, 8, 2, 4),
            new PoolEntry(Items.PRISMARINE_BRICKS, 8, 7, 2, 4),
            new PoolEntry(Items.SEA_LANTERN, 4, 10, 1, 3),
            new PoolEntry(Items.AMETHYST_SHARD, 8, 6, 2, 4),
            new PoolEntry(Items.GILDED_BLACKSTONE, 8, 12, 1, 3),
            new PoolEntry(Items.GLOWSTONE, 8, 8, 2, 3),
            new PoolEntry(Items.HONEY_BLOCK, 4, 8, 1, 3),
            new PoolEntry(Items.SLIME_BALL, 4, 10, 1, 3),
            new PoolEntry(Items.OBSIDIAN, 4, 10, 1, 3),
            new PoolEntry(Items.ENDER_PEARL, 2, 10, 1, 3),
            new PoolEntry(Items.BLAZE_POWDER, 3, 12, 1, 2),
            new PoolEntry(Items.LANTERN, 8, 5, 2, 4),
            new PoolEntry(Items.BOOKSHELF, 4, 9, 1, 3),
            new PoolEntry(Items.RAW_COPPER_BLOCK, 4, 6, 2, 4)
    );

    private static List<PoolEntry> foodAndModPool() {
        List<PoolEntry> list = new ArrayList<>();
        addPool(list, ModItems.food("honey_pie"), 4, 6, 2, 4);
        addPool(list, ModItems.food("meat_pie"), 4, 6, 2, 4);
        addPool(list, ModItems.food("mead"), 3, 7, 2, 3);
        addPool(list, ModItems.food("ale"), 4, 5, 2, 4);
        addPool(list, ModItems.food("cider"), 4, 5, 2, 4);
        addPool(list, ModItems.food("herbal_tea"), 4, 5, 2, 4);
        addPool(list, ModItems.HEALING_SALVE, 3, 9, 1, 3);
        addPool(list, ModItems.food("cheese_wedge"), 6, 4, 2, 4);
        addPool(list, ModItems.food("smoked_fish"), 6, 4, 2, 4);
        addPool(list, ModItems.food("honey_bun"), 4, 4, 2, 4);
        addPool(list, Items.GOLDEN_CARROT, 8, 7, 2, 4);
        addPool(list, Items.GOLDEN_APPLE, 1, 14, 1, 2);
        addPool(list, Items.CAKE, 1, 4, 1, 3);
        addPool(list, Items.PUMPKIN_PIE, 6, 4, 2, 4);
        addPool(list, Items.COOKIE, 16, 2, 2, 4);
        return list;
    }

    private static void addPool(List<PoolEntry> list, @Nullable Item item, int count, int price, int minS, int maxS) {
        if (item != null && item != Items.AIR) list.add(new PoolEntry(item, count, price, minS, maxS));
    }

    private static final List<PoolEntry> GEAR_AND_TOOLS = List.of(
            new PoolEntry(Items.SADDLE, 1, 14, 1, 2),
            new PoolEntry(Items.IRON_HORSE_ARMOR, 1, 18, 1, 2),
            new PoolEntry(Items.GOLDEN_HORSE_ARMOR, 1, 24, 1, 1),
            new PoolEntry(Items.DIAMOND_HORSE_ARMOR, 1, 40, 1, 1),
            new PoolEntry(Items.NAME_TAG, 2, 10, 1, 2),
            new PoolEntry(Items.LEAD, 4, 4, 2, 3),
            new PoolEntry(Items.SPYGLASS, 1, 9, 1, 2),
            new PoolEntry(Items.CROSSBOW, 1, 10, 1, 2),
            new PoolEntry(Items.SHIELD, 1, 7, 1, 2),
            new PoolEntry(Items.BUNDLE, 1, 6, 1, 2),
            new PoolEntry(Items.IRON_PICKAXE, 1, 8, 1, 2),
            new PoolEntry(Items.IRON_SWORD, 1, 8, 1, 2),
            new PoolEntry(Items.DIAMOND_PICKAXE, 1, 32, 1, 1),
            new PoolEntry(Items.DIAMOND_SWORD, 1, 28, 1, 1)
    );

    private static final List<BookEntry> ENCHANTED_BOOKS = List.of(
            new BookEntry(Enchantments.SHARPNESS, 3, 22),
            new BookEntry(Enchantments.EFFICIENCY, 3, 20),
            new BookEntry(Enchantments.UNBREAKING, 3, 24),
            new BookEntry(Enchantments.PROTECTION, 3, 22),
            new BookEntry(Enchantments.FORTUNE, 2, 26),
            new BookEntry(Enchantments.LOOTING, 2, 24),
            new BookEntry(Enchantments.FEATHER_FALLING, 3, 20),
            new BookEntry(Enchantments.SILK_TOUCH, 1, 26),
            new BookEntry(Enchantments.POWER, 3, 20),
            new BookEntry(Enchantments.QUICK_CHARGE, 2, 18),
            new BookEntry(Enchantments.PIERCING, 3, 16),
            new BookEntry(Enchantments.FIRE_ASPECT, 2, 22),
            new BookEntry(Enchantments.MENDING, 1, 48)
    );

    private static final List<Item> COLLECTOR_SPAWN_EGGS = List.of(
            Items.FOX_SPAWN_EGG, Items.PANDA_SPAWN_EGG, Items.WOLF_SPAWN_EGG, Items.CAT_SPAWN_EGG,
            Items.PARROT_SPAWN_EGG, Items.AXOLOTL_SPAWN_EGG, Items.HORSE_SPAWN_EGG, Items.DONKEY_SPAWN_EGG,
            Items.CAMEL_SPAWN_EGG, Items.LLAMA_SPAWN_EGG, Items.BEE_SPAWN_EGG, Items.FROG_SPAWN_EGG,
            Items.GOAT_SPAWN_EGG, Items.TURTLE_SPAWN_EGG, Items.RABBIT_SPAWN_EGG, Items.POLAR_BEAR_SPAWN_EGG,
            Items.OCELOT_SPAWN_EGG, Items.ARMADILLO_SPAWN_EGG, Items.MOOSHROOM_SPAWN_EGG,
            Items.ALLAY_SPAWN_EGG, Items.SNIFFER_SPAWN_EGG
    );

    /** Generates a fresh, seed-deterministic rotating assortment for one caravan visit (NO blueprints). */
    public static List<Offer> generateOffers(@Nullable ServerLevel level, Settlement s) {
        Random r = new Random(s.civic.caravanSeed * 31L + 7919L);
        List<Offer> out = new ArrayList<>();

        // 2 shuffled saplings/seeds
        addDistinct(out, SAPLINGS_AND_SEEDS, 2, r);
        // 2 shuffled building blocks / resources
        addDistinct(out, BLOCKS_AND_RESOURCES, 2, r);
        // 2 shuffled foods / mod delicacies
        addDistinct(out, foodAndModPool(), 2, r);
        // 1-2 shuffled gear / utility items
        addDistinct(out, GEAR_AND_TOOLS, r.nextBoolean() ? 2 : 1, r);

        // 1 real enchanted book (stock = 1)
        BookEntry bk = ENCHANTED_BOOKS.get(r.nextInt(ENCHANTED_BOOKS.size()));
        ItemStack bookStack = makeEnchantedBook(level, bk.enchantment(), bk.level());
        out.add(new Offer("book", bookStack, bk.price(), 1, bk.enchantment().identifier().getPath() + "_" + bk.level()));

        // Rare legendary recruit candidate (stock = 1)
        out.add(new Offer("hire", new ItemStack(Items.NAME_TAG), Balance.PRICE_RARE_HIRE, 1, ""));

        // Collector's rare spawn egg (45% chance per caravan, 100 marks, stock = 1)
        // Special seed convention: if caravanSeed == 100100 (or r.nextInt(100) < 45), collector egg appears!
        if (s.civic.caravanSeed == 100100 || r.nextInt(100) < 45) {
            Item egg = COLLECTOR_SPAWN_EGGS.get(r.nextInt(COLLECTOR_SPAWN_EGGS.size()));
            out.add(new Offer("egg", new ItemStack(egg, 1), Balance.PRICE_COLLECTOR_EGG, 1, "collector_egg"));
        }

        return out;
    }

    private static void addDistinct(List<Offer> out, List<PoolEntry> pool, int count, Random r) {
        List<PoolEntry> copy = new ArrayList<>(pool);
        Collections.shuffle(copy, r);
        int take = Math.min(count, copy.size());
        for (int i = 0; i < take; i++) {
            PoolEntry e = copy.get(i);
            int stock = e.minStock() + (e.maxStock() > e.minStock() ? r.nextInt(e.maxStock() - e.minStock() + 1) : 0);
            out.add(new Offer("item", new ItemStack(e.item(), e.count()), e.price(), stock, ""));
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
