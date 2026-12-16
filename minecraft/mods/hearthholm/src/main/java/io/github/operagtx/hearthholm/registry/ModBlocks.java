package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.*;
import io.github.operagtx.hearthholm.block.OrderBoardBlock;
import io.github.operagtx.hearthholm.block.WarehouseLedgerBlock;
import io.github.operagtx.hearthholm.block.WorkshopBlock;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlock;
import io.github.operagtx.hearthholm.worksite.WorkSiteTypes;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

public final class ModBlocks {
    /** Blocks shown in the creative tab, in order. */
    public static final List<Block> TAB_ORDER = new ArrayList<>();
    public static final List<WorkSiteBlock> WORK_SITES = new ArrayList<>();

    public static Block TOWN_HALL_DESK;
    public static Block WAREHOUSE_LEDGER;
    public static WorkshopBlock CARPENTER_BENCH;
    public static WorkshopBlock MASON_TABLE;
    public static WorkshopBlock SMITH_ANVIL;
    public static WorkshopBlock COOK_STOVE;
    public static Block ORDER_BOARD;
    public static WorkSiteBlock CONSTRUCTION_STAKE;
    public static WorkSiteBlock MINE_MARKER;
    public static WorkSiteBlock FOREST_MARKER;
    public static WorkSiteBlock FARM_MARKER;
    public static WorkSiteBlock FISHING_MARKER;
    public static WorkSiteBlock HERD_MARKER;
    public static WorkSiteBlock APIARY_MARKER;
    public static WorkSiteBlock HUNT_MARKER;   // W4
    public static Block BOUNDARY_STAKE;   // W4
    public static WorkSiteBlock PATROL_POST;
    public static WorkSiteBlock TERRITORY_BANNER;
    public static WorkshopBlock HERBALIST_TABLE, WEAPON_RACK;
    public static WorkshopBlock TAVERN_KEG;
    public static WorkshopBlock LOOM_STATION, TAILOR_TABLE;
    public static Block LAMP_POST, SIGNPOST, BENCH, WELL, COUNTER, FLOWER_BOX, SETTLEMENT_BANNER, BULLETIN_BOARD, MARKET_STALL;
    /** Wave B1 (model & textures by Claude): notice board for weekly town gazettes. */
    public static Block NOTICE_BOARD;
    /** Wave B2: the theatre - costume trunk (station) and stage curtain. */
    public static WorkshopBlock COSTUME_TRUNK;
    public static Block THEATRE_CURTAIN;
    public static final List<Block> SIGNS = new ArrayList<>();
    /** Wave H1: coziness. */
    public static Block WELL_PART, ROUND_TABLE, LONG_TABLE, CHAIR, STOOL, BOTTLES, MUG, PLATE_BREAD, PLATE_ROAST, PLATE_FISH, CANDLES, CANDLESTICK,
            WALL_SHELF, HANGING_HERBS, BARREL_RACK, RUG_RED, RUG_BLUE, CRATE, FIREWOOD_PILE, HANGING_LANTERN, CHIMNEY_CAP;
    /** Wave G2 (art by Claude): the Ashborn fort materials and decor, and the banner of a captured outpost. */
    public static Block CHARRED_LOG, CHARRED_PLANKS, ASH_BRAZIER, ASH_WAR_BANNER, HEARTH_BANNER;
    /** Wave G3 (art by Claude): the banners of the three neighbour village kinds. */
    public static Block VILLAGE_BANNER_FOREST, VILLAGE_BANNER_FISHING, VILLAGE_BANNER_MINING;
    public static Block CATHEDRAL_ALTAR, LIGHTHOUSE_FIRE, GREAT_ANVIL, FOUNDER_PLINTH;
    /** R6: the guard's iron trap. */
    public static Block FISHING_NET, IRON_TRAP;
    public static Block SEASON_CUP_GOLD, SEASON_CUP_SILVER, SEASON_CUP_BRONZE;   // SEA1
    public static Block[] SEASON_CUPS;
    /** Wave W1: the engineer's research table (laboratory anchor) and the searchlight. */
    public static WorkshopBlock RESEARCH_TABLE;
    public static Block SEARCHLIGHT;
    public static Block BALLISTA_MOUNT;   // W3
    public static Block ALARM_BELL, PALISADE, PALISADE_GATE, RIFT_CORE, RIFT_LANTERN, CHIEFTAIN_BANNER, MEMORIAL_STONE, CRADLE, EXPEDITION_TABLE, HARBOR_POST, WAR_TABLE;
    /** Wave V1: peaceful multiplayer trading post and shared union stone monument heart. */
    public static Block CONTRACT_BOARD;   // ORD1: the kingdom's order board (operator block)
    public static Block TOURNAMENT_TABLE;   // TRN1: the tournament table (operator block, one per server)
    public static Block STATE_TREASURY, AUCTION_TABLE, TRADING_POST, UNION_STONE;
    // SPN1: the royal capital's building blocks (models/recipes: tools/spn_assets.py, textures: tools/gen_spn_tex.py)
    public static Block ROYAL_TILES, ROYAL_TILE_STAIRS, ROYAL_TILE_SLAB, SLATE_TILES, SLATE_TILE_STAIRS, SLATE_TILE_SLAB;
    public static Block PLASTER, TIMBER_CROSS, TIMBER_BRACE_LEFT, TIMBER_BRACE_RIGHT;
    public static Block BLUE_AWNING_STAIRS, BLUE_AWNING_SLAB, GOLD_AWNING_STAIRS, GOLD_AWNING_SLAB, ROYAL_TAPESTRY, RACE_GATE;
    public static Block LEADED_WINDOW, ROYAL_FLOWER_BOX;

    private ModBlocks() {}

    public static <B extends Block> B register(String name, Function<BlockBehaviour.Properties, B> factory, BlockBehaviour.Properties props) {
        Identifier id = Hearthholm.id(name);
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
        B block = Registry.register(BuiltInRegistries.BLOCK, key, factory.apply(props.setId(key)));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(BuiltInRegistries.ITEM, itemKey,
                block instanceof io.github.operagtx.hearthholm.skills.FishingNetBlock
                        ? new io.github.operagtx.hearthholm.skills.FishingNetItem(block,new Item.Properties().setId(itemKey).useBlockDescriptionPrefix())
                        : new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
        TAB_ORDER.add(block);
        return block;
    }

    /** Wave G4: a great building's heart block, with the bonus tooltip on its item. */
    private static Block heart(String name, io.github.operagtx.hearthholm.town.GreatWorks.Kind kind, VoxelShape shape, BlockBehaviour.Properties props) {
        Identifier id = Hearthholm.id(name);
        ResourceKey<Block> key = ResourceKey.create(Registries.BLOCK, id);
        var block = Registry.register(BuiltInRegistries.BLOCK, key,
                new io.github.operagtx.hearthholm.block.GreatWorkBlock(props.setId(key), shape, kind));
        ResourceKey<Item> itemKey = ResourceKey.create(Registries.ITEM, id);
        Registry.register(BuiltInRegistries.ITEM, itemKey, new io.github.operagtx.hearthholm.block.GreatWorkBlock.HeartItem(block,
                new Item.Properties().setId(itemKey).useBlockDescriptionPrefix().rarity(net.minecraft.world.item.Rarity.RARE)));
        TAB_ORDER.add(block);
        return block;
    }

    /** Registers a marker block for a work-site type (used by add-ons too). */
    public static WorkSiteBlock workSite(String name, Identifier type, MapColor color) {
        WorkSiteBlock b = register(name, p -> new WorkSiteBlock(p, type), BlockBehaviour.Properties.of()
                .mapColor(color).strength(0.8f).sound(SoundType.WOOD).noOcclusion());
        WORK_SITES.add(b);
        return b;
    }

    public static void init() {
        TOWN_HALL_DESK = register("town_hall_desk", TownHallDeskBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(2.5f).sound(SoundType.WOOD).noOcclusion());
        WAREHOUSE_LEDGER = register("warehouse_ledger", WarehouseLedgerBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        CARPENTER_BENCH = register("carpenter_bench", p -> new WorkshopBlock(p, Workshop.CARPENTRY, Block.box(0, 0, 0, 16, 14, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        MASON_TABLE = register("mason_table", p -> new WorkshopBlock(p, Workshop.MASONRY, Block.box(0, 0, 0, 16, 14, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.5f).sound(SoundType.STONE).noOcclusion());
        SMITH_ANVIL = register("smith_anvil", p -> new WorkshopBlock(p, Workshop.SMITHY, Block.box(1, 0, 2, 15, 12, 14)),
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3f).sound(SoundType.ANVIL).noOcclusion());
        COOK_STOVE = register("cook_stove", p -> new WorkshopBlock(p, Workshop.KITCHEN, Block.box(0, 0, 0, 16, 16, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(2.5f).sound(SoundType.STONE).lightLevel(st -> 11));
        ORDER_BOARD = register("order_board", OrderBoardBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        CONSTRUCTION_STAKE = workSite("construction_stake", WorkSiteTypes.CONSTRUCTION_ID, MapColor.COLOR_YELLOW);
        MINE_MARKER = workSite("mine_marker", WorkSiteTypes.MINE_ID, MapColor.STONE);
        FOREST_MARKER = workSite("forest_marker", WorkSiteTypes.FOREST_ID, MapColor.PLANT);
        FARM_MARKER = workSite("farm_marker", WorkSiteTypes.FARM_ID, MapColor.COLOR_YELLOW);
        FISHING_MARKER = workSite("fishing_marker", WorkSiteTypes.FISHING_ID, MapColor.WATER);
        HERD_MARKER = workSite("herd_marker", WorkSiteTypes.HERD_ID, MapColor.COLOR_YELLOW);
        APIARY_MARKER = workSite("apiary_marker", WorkSiteTypes.APIARY_ID, MapColor.COLOR_YELLOW);
        HUNT_MARKER = workSite("hunt_marker", WorkSiteTypes.HUNT_ID, MapColor.COLOR_BROWN);   // wave W4: the herder's hunting grounds
        PATROL_POST = workSite("patrol_post", WorkSiteTypes.PATROL_ID, MapColor.COLOR_BLUE);
        TERRITORY_BANNER = workSite("territory_banner", WorkSiteTypes.TERRITORY_ID, MapColor.COLOR_RED);
        // wave C: defence and threats
        ALARM_BELL = register("alarm_bell", AlarmBellBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.GOLD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        PALISADE = register("palisade", PalisadeBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(3f, 12f).sound(SoundType.WOOD));
        PALISADE_GATE = register("palisade_gate", PalisadeGateBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(3f, 12f).sound(SoundType.WOOD).noOcclusion());
        RIFT_CORE = register("rift_core", RiftCoreBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE).strength(-1f, 3600000f).sound(SoundType.AMETHYST).lightLevel(st -> 15).noLootTable());
        RIFT_LANTERN = register("rift_lantern", RiftLanternBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_PURPLE).strength(1.5f).sound(SoundType.LANTERN).lightLevel(st -> 15).noOcclusion());
        CHIEFTAIN_BANNER = register("chieftain_banner", ChieftainBannerBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_RED).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        // wave G2: Ashborn fort materials and decor (models: tools/g2_models.py, textures: tools/gen_g2_tex.py)
        CHARRED_LOG = register("charred_log", net.minecraft.world.level.block.RotatedPillarBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK).strength(2f).sound(SoundType.WOOD));
        CHARRED_PLANKS = register("charred_planks", Block::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK).strength(2f, 3f).sound(SoundType.WOOD));
        ASH_BRAZIER = register("ash_brazier", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(2, 0, 2, 14, 13, 14)),
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3f).sound(SoundType.METAL).lightLevel(st -> 15).noOcclusion());
        ASH_WAR_BANNER = register("ash_war_banner", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(3, 0, 3, 13, 16, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLACK).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        HEARTH_BANNER = register("hearth_banner", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(3, 0, 3, 13, 16, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        // wave G3: neighbour village banners (decor; the village code reads them as the village's flag)
        VILLAGE_BANNER_FOREST = register("village_banner_forest", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(3, 0, 3, 13, 16, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GREEN).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        VILLAGE_BANNER_FISHING = register("village_banner_fishing", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(3, 0, 3, 13, 16, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        VILLAGE_BANNER_MINING = register("village_banner_mining", p -> new io.github.operagtx.hearthholm.block.FortDecorBlock(p, Block.box(3, 0, 3, 13, 16, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        // wave G4: hearts of the great buildings (models: tools/g4_models.py, textures: tools/gen_g4_tex.py)
        CATHEDRAL_ALTAR = heart("cathedral_altar", io.github.operagtx.hearthholm.town.GreatWorks.Kind.CATHEDRAL, Block.box(0, 0, 2, 16, 14, 14),
                BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ).strength(3f).sound(SoundType.STONE).lightLevel(st -> 10).noOcclusion());
        LIGHTHOUSE_FIRE = heart("lighthouse_fire", io.github.operagtx.hearthholm.town.GreatWorks.Kind.LIGHTHOUSE, Block.box(1, 0, 1, 15, 15, 15),
                BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(3f).sound(SoundType.METAL).lightLevel(st -> 15).noOcclusion());
        GREAT_ANVIL = heart("great_anvil", io.github.operagtx.hearthholm.town.GreatWorks.Kind.GREAT_FORGE, Block.box(0, 0, 2, 16, 13, 14),
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(5f).sound(SoundType.ANVIL).noOcclusion());
        FOUNDER_PLINTH = heart("founder_plinth", io.github.operagtx.hearthholm.town.GreatWorks.Kind.MONUMENT, Block.box(1, 0, 1, 15, 16, 15),
                BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3f).sound(SoundType.STONE).noOcclusion());
        // wave D: party and military
        HERBALIST_TABLE = register("herbalist_table", p -> new WorkshopBlock(p, Workshop.HERBALISM, Block.box(0, 0, 0, 16, 14, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.PLANT).strength(2f).sound(SoundType.WOOD).noOcclusion());
        WEAPON_RACK = register("weapon_rack", p -> new WorkshopBlock(p, Workshop.BARRACKS, Block.box(0, 0, 0, 16, 16, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        // wave E: square and market
        TAVERN_KEG = register("tavern_keg", p -> new WorkshopBlock(p, Workshop.TAVERN, Block.box(1, 0, 1, 15, 14, 15)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        // wave C1: weaving & tailoring workstations (shape < 16x16x16, pathfinding blocked via HorizontalBlock.isPathfindable)
        LOOM_STATION = register("loom_station", p -> new WorkshopBlock(p, Workshop.WEAVING, Block.box(0, 0, 0, 16, 15, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        TAILOR_TABLE = register("tailor_table", p -> new WorkshopBlock(p, Workshop.TAILORING, Block.box(0, 0, 0, 16, 14, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        BlockBehaviour.Properties wood = BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion();
        LAMP_POST = register("lamp_post", p -> new io.github.operagtx.hearthholm.block.LampPostBlock(p, Block.box(5, 0, 5, 11, 16, 11)), BlockBehaviour.Properties.of()   // wave U1: lit/unlit
                .mapColor(MapColor.METAL).strength(1.5f).sound(SoundType.LANTERN).lightLevel(st -> st.getValue(io.github.operagtx.hearthholm.block.LampPostBlock.LIT) ? 15 : 0).noOcclusion());
        SIGNPOST = register("signpost", p -> new DecorBlock(p, Block.box(5, 0, 5, 11, 16, 11)), wood);
        BENCH = register("bench", p -> new DecorBlock(p, Block.box(1, 0, 3, 15, 9, 13)), wood);
        WELL = register("well", WellBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE).strength(2f).sound(SoundType.STONE).noOcclusion().noLootTable());
        COUNTER = register("counter", p -> new DecorBlock(p, Block.box(0, 0, 0, 16, 14, 16)), wood);
        FLOWER_BOX = register("flower_box", p -> new DecorBlock(p, Block.box(0, 0, 3, 16, 10, 13)), wood);
        for (String kind : List.of("carpenter", "mason", "smith", "cook", "tavern")) {
            SIGNS.add(register("sign_" + kind, p -> new DecorBlock(p, Block.box(1, 2, 6, 15, 15, 10)), BlockBehaviour.Properties.of()
                    .mapColor(MapColor.WOOD).strength(1f).sound(SoundType.WOOD).noOcclusion().noCollision()));
        }
        SETTLEMENT_BANNER = register("settlement_banner", SettlementBannerBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_RED).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        BULLETIN_BOARD = register("bulletin_board", BulletinBoardBlock::new, wood);
        NOTICE_BOARD = register("notice_board", NoticeBoardBlock::new, wood);
        COSTUME_TRUNK = register("costume_trunk", p -> new WorkshopBlock(p, Workshop.THEATRE, Block.box(1, 0, 3, 15, 13, 13)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        THEATRE_CURTAIN = register("theatre_curtain", TheatreCurtainBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_RED).strength(0.8f).sound(SoundType.WOOL).noOcclusion().noCollision());
        MARKET_STALL = register("market_stall", MarketStallBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        MEMORIAL_STONE = register("memorial_stone", MemorialStoneBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.STONE).strength(2.5f, 6f).sound(SoundType.STONE).noOcclusion()
                .lightLevel(st -> st.getValue(MemorialStoneBlock.DEDICATED) ? 9 : 0));
        FISHING_NET = register("fishing_net", io.github.operagtx.hearthholm.skills.FishingNetBlock::new, BlockBehaviour.Properties.of().strength(.4f).noCollision().noOcclusion());
        RESEARCH_TABLE = register("research_table", p -> new WorkshopBlock(p, Workshop.LABORATORY, Block.box(0, 0, 0, 16, 14, 16)),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2f).sound(SoundType.WOOD).noOcclusion());
        SEARCHLIGHT = register("searchlight", p -> new io.github.operagtx.hearthholm.block.SearchlightBlock(p, Block.box(2, 0, 2, 14, 15, 14)),
                BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(3f, 6f).sound(SoundType.LANTERN).lightLevel(st -> 15).noOcclusion());
        BALLISTA_MOUNT = register("ballista_mount", io.github.operagtx.hearthholm.block.BallistaMountBlock::new,
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(3f, 8f).sound(SoundType.WOOD));
        BOUNDARY_STAKE = register("boundary_stake", io.github.operagtx.hearthholm.block.BoundaryStakeBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.WOOD).strength(0.4f).sound(SoundType.WOOD).noOcclusion().noCollision());   // wave W4
        IRON_TRAP = register("iron_trap", io.github.operagtx.hearthholm.block.IronTrapBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(2f, 6f).sound(SoundType.CHAIN).noOcclusion().noCollision());
        SEASON_CUP_GOLD = register("season_cup_gold", io.github.operagtx.hearthholm.block.SeasonCupBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.GOLD).strength(1f, 6f).sound(SoundType.METAL).noOcclusion());
        SEASON_CUP_SILVER = register("season_cup_silver", io.github.operagtx.hearthholm.block.SeasonCupBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.METAL).strength(1f, 6f).sound(SoundType.METAL).noOcclusion());
        SEASON_CUP_BRONZE = register("season_cup_bronze", io.github.operagtx.hearthholm.block.SeasonCupBlock::new, BlockBehaviour.Properties.of()
                .mapColor(MapColor.TERRACOTTA_ORANGE).strength(1f, 6f).sound(SoundType.METAL).noOcclusion());
        SEASON_CUPS = new Block[] {SEASON_CUP_GOLD, SEASON_CUP_SILVER, SEASON_CUP_BRONZE};
        initCozy();
    }

    /** Wave H1: furniture and table things, the well parts. */
    private static void initCozy() {
        Identifier wpId = Hearthholm.id("well_part");
        ResourceKey<Block> wpKey = ResourceKey.create(Registries.BLOCK, wpId);
        WELL_PART = Registry.register(BuiltInRegistries.BLOCK, wpKey, new WellPartBlock(BlockBehaviour.Properties.of().setId(wpKey)
                .mapColor(MapColor.STONE).strength(2f).sound(SoundType.STONE).noOcclusion().noLootTable()));
        java.util.function.Supplier<BlockBehaviour.Properties> wood = () -> BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion();
        BlockBehaviour.Properties glass = BlockBehaviour.Properties.of().mapColor(MapColor.NONE).strength(0.3f).sound(SoundType.GLASS).noOcclusion().instabreak();
        ROUND_TABLE = register("round_table", p -> new FacingShapeBlock(p, new double[]{0, 12, 0, 16, 14, 16}, new double[]{4, 0, 4, 12, 12, 12}), wood.get());
        LONG_TABLE = register("long_table", LongTableBlock::new, wood.get());
        CHAIR = register("chair", p -> new SeatBlock(p, 10, new double[]{3, 0, 3, 13, 10, 13}, new double[]{3, 10, 11, 13, 16, 13}), wood.get());
        STOOL = register("stool", p -> new SeatBlock(p, 11, new double[]{3, 0, 3, 13, 11, 13}), wood.get());
        BOTTLES = register("bottles", p -> new SmallStackBlock(p, 3, 11), glass);
        MUG = register("mug", p -> new SmallStackBlock(p, 3, 6), wood.get().instabreak());
        BlockBehaviour.Properties plate = BlockBehaviour.Properties.of().mapColor(MapColor.TERRACOTTA_WHITE).strength(0.3f).sound(SoundType.DECORATED_POT).noOcclusion().instabreak();
        PLATE_BREAD = register("plate_bread", p -> new SmallStackBlock(p, 1, 4), plate);
        PLATE_ROAST = register("plate_roast", p -> new SmallStackBlock(p, 1, 5), plate);
        PLATE_FISH = register("plate_fish", p -> new SmallStackBlock(p, 1, 3), plate);
        CANDLES = register("candles", p -> new SmallStackBlock(p, 3, 11), BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(0.1f).sound(SoundType.CANDLE)
                .noOcclusion().instabreak().lightLevel(st -> 4 + 2 * st.getValue(SmallStackBlock.COUNT)));
        CANDLESTICK = register("candlestick", p -> new SmallStackBlock(p, 1, 16), BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(0.3f)
                .sound(SoundType.LANTERN).noOcclusion().instabreak().lightLevel(st -> 12));
        WALL_SHELF = register("wall_shelf", p -> new WallDecorBlock(p, new double[]{0, 5, 10, 16, 14, 16}), wood.get());
        HANGING_HERBS = register("hanging_herbs", p -> new WallDecorBlock(p, new double[]{0, 4, 5, 16, 16, 11}), wood.get().noCollision().instabreak());
        BARREL_RACK = register("barrel_rack", p -> new FacingShapeBlock(p, new double[]{0, 0, 1, 16, 16, 15}), wood.get());
        BlockBehaviour.Properties rug = BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(0.2f).sound(SoundType.WOOL).noOcclusion();
        RUG_RED = register("rug_red", p -> new FacingShapeBlock(p, new double[]{0, 0, 0, 16, 1, 16}), rug);
        RUG_BLUE = register("rug_blue", p -> new FacingShapeBlock(p, new double[]{0, 0, 0, 16, 1, 16}), rug);
        CRATE = register("crate", p -> new FacingShapeBlock(p, new double[]{0, 0, 0, 16, 16, 16}), BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD));
        FIREWOOD_PILE = register("firewood_pile", p -> new FacingShapeBlock(p, new double[]{0, 0, 0, 16, 12, 16}), wood.get());
        CHIMNEY_CAP = register("chimney_cap", io.github.operagtx.hearthholm.block.ChimneyCapBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.STONE)
                .strength(1.5f, 6f).sound(SoundType.STONE).noOcclusion());
        HANGING_LANTERN = register("hanging_lantern", io.github.operagtx.hearthholm.block.LitLanternBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.METAL).strength(1.5f)   // wave U1: lit/unlit
                .sound(SoundType.LANTERN).lightLevel(st -> st.getValue(io.github.operagtx.hearthholm.block.LitLanternBlock.LIT) ? 13 : 0).noOcclusion());
        CRADLE = register("cradle", CradleBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
                .strength(1.0f).sound(SoundType.WOOD).noOcclusion());
        EXPEDITION_TABLE = register("expedition_table", ExpeditionTableBlock::new, BlockBehaviour.Properties.of().mapColor(MapColor.WOOD)
                .strength(2.0f).sound(SoundType.WOOD).noOcclusion());
        WAR_TABLE = register("war_table", io.github.operagtx.hearthholm.block.WarTableBlock::new,   // WAR1
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD).noOcclusion());
        HARBOR_POST = register("harbor_post", io.github.operagtx.hearthholm.block.HarborPostBlock::new,   // wave T4
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD).noOcclusion());
        STATE_TREASURY = register("state_treasury", io.github.operagtx.hearthholm.block.StateTreasuryBlock::new,
                BlockBehaviour.Properties.of().strength(-1.0f, 3600000.0f)
                        .pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE));
        TAB_ORDER.remove(STATE_TREASURY);
        CONTRACT_BOARD = register("contract_board", io.github.operagtx.hearthholm.block.ContractBoardBlock::new,
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(-1.0f, 3600000.0f).sound(SoundType.WOOD).noOcclusion()
                        .pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE));
        TAB_ORDER.remove(CONTRACT_BOARD);
        TOURNAMENT_TABLE = register("tournament_table", io.github.operagtx.hearthholm.block.TournamentTableBlock::new,
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_RED).strength(-1.0f, 3600000.0f).sound(SoundType.WOOD)
                        .pushReaction(net.minecraft.world.level.material.PushReaction.IMMOVEABLE));
        TAB_ORDER.remove(TOURNAMENT_TABLE);
        AUCTION_TABLE = register("auction_table", io.github.operagtx.hearthholm.block.AuctionTableBlock::new,
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD).noOcclusion());
        TRADING_POST = register("trading_post", io.github.operagtx.hearthholm.block.TradingPostBlock::new,   // wave V1
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(2.0f).sound(SoundType.WOOD).noOcclusion());
        UNION_STONE = register("union_stone", io.github.operagtx.hearthholm.block.UnionStoneBlock::new,   // wave V1
                BlockBehaviour.Properties.of().mapColor(MapColor.STONE).strength(3.0f).sound(SoundType.STONE).noOcclusion());
        initCapital();
    }

    private static net.minecraft.world.level.block.state.BlockState BLUE_AWNING_BASE() { return Blocks.WOOL.blue().defaultBlockState(); }
    private static net.minecraft.world.level.block.state.BlockState GOLD_AWNING_BASE() { return Blocks.WOOL.yellow().defaultBlockState(); }

    /** SPN1: roof tiles, half-timbering, striped awnings, the royal tapestry and the race gate. */
    private static void initCapital() {
        var tiles = BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(2f, 6f).sound(SoundType.DECORATED_POT).requiresCorrectToolForDrops();
        ROYAL_TILES = register("royal_tiles", Block::new, tiles);
        ROYAL_TILE_STAIRS = register("royal_tile_stairs", p -> new net.minecraft.world.level.block.StairBlock(ROYAL_TILES.defaultBlockState(), p), tiles);
        ROYAL_TILE_SLAB = register("royal_tile_slab", net.minecraft.world.level.block.SlabBlock::new, tiles);
        var slate = BlockBehaviour.Properties.of().mapColor(MapColor.DEEPSLATE).strength(2f, 6f).sound(SoundType.DEEPSLATE_TILES).requiresCorrectToolForDrops();
        SLATE_TILES = register("slate_tiles", Block::new, slate);
        SLATE_TILE_STAIRS = register("slate_tile_stairs", p -> new net.minecraft.world.level.block.StairBlock(SLATE_TILES.defaultBlockState(), p), slate);
        SLATE_TILE_SLAB = register("slate_tile_slab", net.minecraft.world.level.block.SlabBlock::new, slate);
        var plaster = BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ).strength(1.2f, 4f).sound(SoundType.CALCITE);
        PLASTER = register("plaster", Block::new, plaster);
        var timber = BlockBehaviour.Properties.of().mapColor(MapColor.QUARTZ).strength(1.5f, 4f).sound(SoundType.WOOD);
        TIMBER_CROSS = register("timber_cross", Block::new, timber);
        TIMBER_BRACE_LEFT = register("timber_brace_left", Block::new, timber);
        TIMBER_BRACE_RIGHT = register("timber_brace_right", Block::new, timber);
        var cloth = BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(0.8f).sound(SoundType.WOOL).ignitedByLava();
        BLUE_AWNING_STAIRS = register("blue_awning_stairs", p -> new net.minecraft.world.level.block.StairBlock(BLUE_AWNING_BASE(), p), cloth);
        BLUE_AWNING_SLAB = register("blue_awning_slab", net.minecraft.world.level.block.SlabBlock::new, cloth);
        var gold = BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(0.8f).sound(SoundType.WOOL).ignitedByLava();
        GOLD_AWNING_STAIRS = register("gold_awning_stairs", p -> new net.minecraft.world.level.block.StairBlock(GOLD_AWNING_BASE(), p), gold);
        GOLD_AWNING_SLAB = register("gold_awning_slab", net.minecraft.world.level.block.SlabBlock::new, gold);
        ROYAL_TAPESTRY = register("royal_tapestry", p -> new FacingShapeBlock(p, new double[]{1, 0, 15, 15, 16, 16}),
                BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_BLUE).strength(0.8f).sound(SoundType.WOOL).noOcclusion().noCollision().ignitedByLava());
        RACE_GATE = register("race_gate", p -> new FacingShapeBlock(p, new double[]{6, 0, 6, 10, 16, 10}),
                BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).strength(1.5f).sound(SoundType.WOOD).noOcclusion());
        LEADED_WINDOW = register("leaded_window", p -> new WallDecorBlock(p, new double[]{0, 0, 0, 16, 16, 16}),
                BlockBehaviour.Properties.of().mapColor(MapColor.GOLD).strength(0.8f).sound(SoundType.GLASS).lightLevel(s -> 12));
        ROYAL_FLOWER_BOX = register("royal_flower_box", RoyalFlowerBoxBlock::new,
                BlockBehaviour.Properties.of().mapColor(MapColor.PLANT).strength(0.8f).sound(SoundType.WOOD).noOcclusion());
    }
}
