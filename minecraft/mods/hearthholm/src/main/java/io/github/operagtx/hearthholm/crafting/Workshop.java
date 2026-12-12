package io.github.operagtx.hearthholm.crafting;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import java.util.Set;

/**
 * The kinds of workshop (plus the herbalist table and the barracks rack). Each one is a building role (bit flag in {@code BuildingRecord}),
 * an anchor block, a crafter profession, a curated list of things the crafter may make (also the
 * order-board catalogue) and the vanilla recipe types it may use. Smelting-type recipes need a
 * furnace in the room, except in the kitchen where the stove itself is the heat source.
 */
public enum Workshop {
    CARPENTRY("carpentry", 8, "carpenter", false, List.of(RecipeType.CRAFTING),
            () -> withTannery(List.of(Items.OAK_PLANKS, Items.SPRUCE_PLANKS, Items.BIRCH_PLANKS, Items.STICK, Items.CHEST, Items.BARREL,
                    Items.LADDER, Items.CRAFTING_TABLE, Items.OAK_DOOR, Items.OAK_TRAPDOOR, Items.OAK_FENCE, Items.BOWL,
                    Items.BED.red(), Items.BED.blue(), Items.BED.green(), Items.TORCH,
                    // wave H2: roof stairs/slabs, awning wool
                    Items.OAK_STAIRS, Items.OAK_SLAB, Items.SPRUCE_STAIRS, Items.SPRUCE_SLAB, Items.WOOL.red(), Items.WOOL.white(),
                    deco(ModBlocks.CARPENTER_BENCH), deco(ModBlocks.WEAPON_RACK), deco(ModBlocks.MARKET_STALL), deco(ModBlocks.ALARM_BELL), deco(ModBlocks.TAVERN_KEG), deco(ModBlocks.COSTUME_TRUNK), deco(ModBlocks.BENCH), deco(ModBlocks.COUNTER),
                    deco(ModBlocks.FLOWER_BOX), deco(ModBlocks.SIGNPOST), deco(ModBlocks.SIGNS.get(0)), deco(ModBlocks.SIGNS.get(4)),
                    // wave H1: furniture and table things (data only)
                    deco(ModBlocks.ROUND_TABLE), deco(ModBlocks.LONG_TABLE), deco(ModBlocks.CHAIR), deco(ModBlocks.STOOL), deco(ModBlocks.BARREL_RACK),
                    deco(ModBlocks.CRATE), deco(ModBlocks.FIREWOOD_PILE), deco(ModBlocks.WALL_SHELF), deco(ModBlocks.HANGING_HERBS), deco(ModBlocks.RUG_RED),
                    deco(ModBlocks.RUG_BLUE), deco(ModBlocks.MUG), deco(ModBlocks.PLATE_BREAD), deco(ModBlocks.PLATE_ROAST), deco(ModBlocks.PLATE_FISH),
                    io.github.operagtx.hearthholm.registry.ModItems.CARPENTRY_GOODS, io.github.operagtx.hearthholm.registry.ModItems.WAR_CART))),
    MASONRY("masonry", 16, "mason", false, List.of(RecipeType.CRAFTING, RecipeType.STONECUTTING, RecipeType.SMELTING),
            () -> List.of(Items.STONE_BRICKS, Items.STONE, Items.SMOOTH_STONE, Items.SMOOTH_SANDSTONE, Items.SMOOTH_RED_SANDSTONE, Items.DEEPSLATE, Items.STONE_BRICK_STAIRS, Items.STONE_BRICK_SLAB,
                    Items.COBBLESTONE_STAIRS, Items.COBBLESTONE_SLAB, Items.COBBLESTONE_WALL, Items.STONE_STAIRS,
                    Items.STONE_SLAB, Items.FURNACE, Items.TERRACOTTA, Items.DYED_TERRACOTTA.white(), Items.GLASS_PANE, deco(ModBlocks.WELL), deco(ModBlocks.SIGNS.get(1)),
                    deco(ModBlocks.BOTTLES), deco(ModBlocks.CANDLES), deco(ModBlocks.CHIMNEY_CAP), deco(ModBlocks.MEMORIAL_STONE),
                    io.github.operagtx.hearthholm.registry.ModItems.MASONRY_GOODS)),
    // wave L1 + wave 8: full catalog of ingots, nuggets, metal blocks, tools, weapons (incl. spears & mace), armor, mechanisms & copper/iron craftables
    SMITHY("smithy", 32, "smith", false, List.of(RecipeType.CRAFTING, RecipeType.BLASTING, RecipeType.SMELTING, RecipeType.SMITHING),
            () -> List.of(
                    // Ingots, nuggets & storage blocks
                    Items.IRON_INGOT, Items.COPPER_INGOT, Items.GOLD_INGOT, Items.NETHERITE_SCRAP, Items.NETHERITE_INGOT,
                    Items.IRON_NUGGET, Items.COPPER_NUGGET, Items.GOLD_NUGGET,
                    Items.IRON_BLOCK, Items.COPPER_BLOCK.weathering().unaffected(), Items.GOLD_BLOCK, Items.DIAMOND_BLOCK, Items.NETHERITE_BLOCK,
                    // Copper tools & armor & spear
                    Items.COPPER_PICKAXE, Items.COPPER_AXE, Items.COPPER_SHOVEL, Items.COPPER_HOE, Items.COPPER_SWORD, Items.COPPER_SPEAR,
                    Items.COPPER_HELMET, Items.COPPER_CHESTPLATE, Items.COPPER_LEGGINGS, Items.COPPER_BOOTS,
                    // Iron tools & armor & spear
                    Items.IRON_PICKAXE, Items.IRON_AXE, Items.IRON_SHOVEL, Items.IRON_HOE, Items.IRON_SWORD, Items.IRON_SPEAR,
                    Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS,
                    // Gold tools & armor & spear
                    Items.GOLDEN_PICKAXE, Items.GOLDEN_AXE, Items.GOLDEN_SHOVEL, Items.GOLDEN_HOE, Items.GOLDEN_SWORD, Items.GOLDEN_SPEAR,
                    Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.GOLDEN_LEGGINGS, Items.GOLDEN_BOOTS,
                    // Diamond tools & armor & spear
                    Items.DIAMOND_PICKAXE, Items.DIAMOND_AXE, Items.DIAMOND_SHOVEL, Items.DIAMOND_HOE, Items.DIAMOND_SWORD, Items.DIAMOND_SPEAR,
                    Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS,
                    // Netherite tools & armor & spear
                    Items.NETHERITE_PICKAXE, Items.NETHERITE_AXE, Items.NETHERITE_SHOVEL, Items.NETHERITE_HOE, Items.NETHERITE_SWORD, Items.NETHERITE_SPEAR,
                    Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS,
                    // Special weapons, tools & metal gear
                    io.github.operagtx.hearthholm.registry.ModItems.OBSIDIAN_PICKAXE, io.github.operagtx.hearthholm.registry.ModItems.STEEL_ROD, io.github.operagtx.hearthholm.registry.ModItems.SAMURAI_BLADE, Items.MACE, Items.SHIELD, Items.CROSSBOW,
                    Items.SHEARS, Items.FLINT_AND_STEEL, Items.BUCKET, Items.BRUSH, Items.SPYGLASS,
                    Items.COMPASS, Items.RECOVERY_COMPASS, Items.CLOCK, Items.LODESTONE, Items.GOLDEN_APPLE, Items.GOLDEN_CARROT,
                    // Stations, iron/copper architecture, mechanisms, rails & lighting
                    Items.ANVIL, Items.SMITHING_TABLE, Items.BLAST_FURNACE, Items.CAULDRON, Items.HOPPER, Items.ENCHANTING_TABLE, Items.JUKEBOX,
                    Items.LANTERN, Items.SOUL_LANTERN, Items.COPPER_LANTERN.weathering().unaffected(), Items.COPPER_TORCH,
                    Items.IRON_BARS, Items.COPPER_BARS.weathering().unaffected(), Items.IRON_CHAIN, Items.COPPER_CHAIN.weathering().unaffected(),
                    Items.IRON_DOOR, Items.IRON_TRAPDOOR, Items.COPPER_DOOR.weathering().unaffected(), Items.COPPER_TRAPDOOR.weathering().unaffected(),
                    Items.LIGHTNING_ROD.weathering().unaffected(), Items.COPPER_GRATE.weathering().unaffected(),
                    Items.COPPER_BULB.weathering().unaffected(), Items.COPPER_CHEST.weathering().unaffected(),
                    Items.HEAVY_WEIGHTED_PRESSURE_PLATE, Items.LIGHT_WEIGHTED_PRESSURE_PLATE, Items.TRIPWIRE_HOOK,
                    Items.RAIL, Items.POWERED_RAIL, Items.DETECTOR_RAIL, Items.ACTIVATOR_RAIL,
                    Items.MINECART, Items.CHEST_MINECART, Items.HOPPER_MINECART, Items.FURNACE_MINECART,
                    // Mod metal decor
                    deco(ModBlocks.LAMP_POST), deco(ModBlocks.SIGNS.get(2)), deco(ModBlocks.CANDLESTICK), deco(ModBlocks.HANGING_LANTERN),
                    deco(ModBlocks.IRON_TRAP),   // R6: the guard's traps
                    io.github.operagtx.hearthholm.registry.ModItems.SMITHY_GOODS)),
    KITCHEN("kitchen", 64, "cook", true, List.of(RecipeType.CRAFTING, RecipeType.SMOKING, RecipeType.SMELTING, RecipeType.CAMPFIRE_COOKING),
            () -> {
                List<Item> l = new ArrayList<>(List.of(Items.BREAD, Items.BAKED_POTATO, Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_CHICKEN,
                        Items.COOKED_MUTTON, Items.COOKED_COD, Items.COOKED_SALMON, Items.MUSHROOM_STEW, Items.BEETROOT_SOUP,
                        Items.PUMPKIN_PIE, Items.COOKIE));
                l.addAll(io.github.operagtx.hearthholm.registry.ModItems.FOODS.values());   // wave H1: the new dishes
                l.add(deco(ModBlocks.SIGNS.get(3)));
                return l;
            }),
    /** Wave D: the healer's herbalist table. No orders: the healer brews salves on its own (see HealerJob). */
    HERBALISM("herbalism", 128, "healer", false, List.of(), List::of),
    /** Wave D: a barracks is a room with a weapon rack; combat settlers rest there. Has no crafter. */
    BARRACKS("barracks", 256, "barracks_none", false, List.of(), List::of),
    /** Wave E: a tavern is a room with a keg; the innkeeper bakes honey pies and brews drinks by day (configured via the keg menu) and serves guests in the evening. */
    TAVERN("tavern", 512, "innkeeper", false, List.of(RecipeType.CRAFTING),
            () -> List.of(
                    io.github.operagtx.hearthholm.registry.ModItems.food("honey_pie"),
                    io.github.operagtx.hearthholm.registry.ModItems.food("honey_bun"),
                    io.github.operagtx.hearthholm.registry.ModItems.food("mead"),
                    io.github.operagtx.hearthholm.registry.ModItems.food("ale"),
                    io.github.operagtx.hearthholm.registry.ModItems.food("cider"),
                    io.github.operagtx.hearthholm.registry.ModItems.food("herbal_tea")
            )),
    /** Wave C1: weaver loom room — weaves cloth from wool (#minecraft:wool). */
    WEAVING("weaving", 1024, "weaver", false, List.of(RecipeType.CRAFTING),
            () -> List.of(io.github.operagtx.hearthholm.registry.ModItems.CLOTH, deco(ModBlocks.THEATRE_CURTAIN),
                    io.github.operagtx.hearthholm.registry.ModItems.WEAVING_GOODS)),
    /** Wave C1: tailor workshop — sews warm coats and wool hats from cloth & leather. */
    TAILORING("tailoring", 2048, "tailor", false, List.of(RecipeType.CRAFTING),
            () -> List.of(io.github.operagtx.hearthholm.registry.ModItems.WARM_COAT,
                    io.github.operagtx.hearthholm.registry.ModItems.WOOL_HAT,
                    io.github.operagtx.hearthholm.registry.ModItems.TAILORING_GOODS)),
    /** Wave B2: a theatre is a room with a costume trunk; the bard stages plays there in the evening. Has no crafter. */
    THEATRE("theatre", 4096, "theatre_none", false, List.of(), List::of),
    /** Wave W1: the engineer's laboratory - a room with a research table. No orders: research and assembly go through the table's own screen. */
    LABORATORY("laboratory", 8192, "engineer", false, List.of(), List::of);

    /** Without any kitchen order, cooks keep this many meals in the warehouse. */
    public static final int DEFAULT_MEALS = 32;

    private final String key;
    private final int role;
    private final Identifier profession;
    private final boolean ownHeat;
    private final List<RecipeType<?>> types;
    private final Supplier<List<Item>> catalogSupplier;
    private List<Item> catalog;

    Workshop(String key, int role, String profession, boolean ownHeat, List<RecipeType<?>> types, Supplier<List<Item>> catalog) {
        this.key = key;
        this.role = role;
        this.profession = Hearthholm.id(profession);
        this.ownHeat = ownHeat;
        this.types = types;
        this.catalogSupplier = catalog;
    }

    public String key() { return key; }
    public int role() { return role; }
    public Identifier profession() { return profession; }
    /** Resolved lazily: decor blocks (wave F) are registered after this enum loads. */
    public synchronized List<Item> catalog() {
        if (catalog == null) catalog = List.copyOf(new ArrayList<>(catalogSupplier.get()));
        return catalog;
    }

    private static Item deco(net.minecraft.world.level.block.Block b) { return b.asItem(); }

    /** Wave R1: the carpenter also works leather (see {@link Tannery}). */
    private static List<Item> withTannery(List<Item> base) {
        List<Item> l = new ArrayList<>(base);
        l.addAll(Tannery.catalog());
        return l;
    }
    public List<RecipeType<?>> recipeTypes() { return types; }

    /** Whether cooking-type recipes work here without a furnace in the room. */
    public boolean ownHeat() { return ownHeat; }

    /**
     * Wave M1: whether this workshop uses cooking-type recipes (smelting, blasting, smoking...) at all. Only those can be blocked by a missing
     * furnace, so only those workshops get the "furnace in the room" hint; the carpenter (crafting only) never does.
     */
    public boolean smelts() {
        for (RecipeType<?> t : types) if (cooking(t)) return true;
        return false;
    }

    /** Whether orders can be placed for this kind (it has a catalogue). */
    public boolean hasCatalog() {
        return this != HERBALISM && this != BARRACKS && this != TAVERN && this != WEAVING && this != TAILORING && this != THEATRE && this != LABORATORY;
    }

    public Component label() {
        return Component.translatable("workshop.hearthholm." + key);
    }

    public net.minecraft.sounds.SoundEvent sound() {
        return switch (this) {
            case CARPENTRY -> io.github.operagtx.hearthholm.registry.ModSounds.SAW;
            case MASONRY -> io.github.operagtx.hearthholm.registry.ModSounds.CHISEL;
            case SMITHY -> io.github.operagtx.hearthholm.registry.ModSounds.HAMMER;
            case KITCHEN -> io.github.operagtx.hearthholm.registry.ModSounds.SIZZLE;
            case HERBALISM, BARRACKS, TAVERN -> io.github.operagtx.hearthholm.registry.ModSounds.SIZZLE;
            case WEAVING -> net.minecraft.sounds.SoundEvents.WOOL_PLACE;
            case TAILORING -> net.minecraft.sounds.SoundEvents.SHEEP_SHEAR;
            case THEATRE -> net.minecraft.sounds.SoundEvents.WOOL_PLACE;
            case LABORATORY -> net.minecraft.sounds.SoundEvents.VILLAGER_WORK_CARTOGRAPHER;
        };
    }

    public static @Nullable Workshop forProfession(Identifier profession) {
        for (Workshop w : values()) if (w.profession.equals(profession)) return w;
        return null;
    }

    public static @Nullable Workshop forItem(Item item) {
        for (Workshop w : values()) if (w.catalog().contains(item)) return w;
        return null;
    }

    public static boolean cooking(RecipeType<?> type) {
        return type != RecipeType.CRAFTING && type != RecipeType.STONECUTTING && type != RecipeType.SMITHING;
    }

    /** Ready meals: they give the "Tasty meal" mood bonus when eaten. */
    public static final Set<Item> MEALS = new java.util.HashSet<>(Set.of(Items.BREAD, Items.BAKED_POTATO, Items.COOKED_BEEF, Items.COOKED_PORKCHOP,
            Items.COOKED_CHICKEN, Items.COOKED_MUTTON, Items.COOKED_COD, Items.COOKED_SALMON, Items.MUSHROOM_STEW,
            Items.BEETROOT_SOUP, Items.RABBIT_STEW, Items.PUMPKIN_PIE, Items.COOKIE, Items.CAKE));   // wave H1 adds the new foods (ModItems)
}
