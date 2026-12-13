package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.MemorialStoneBlockEntity;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.block.TradingPostBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

public final class ModBlockEntities {
    public static BlockEntityType<TownHallDeskBlockEntity> TOWN_HALL_DESK;
    public static BlockEntityType<WorkSiteBlockEntity> WORK_SITE;
    public static BlockEntityType<MemorialStoneBlockEntity> MEMORIAL_STONE;
    public static BlockEntityType<TradingPostBlockEntity> TRADING_POST;
    public static BlockEntityType<io.github.operagtx.hearthholm.skills.FishingNet> FISHING_NET;
    public static BlockEntityType<io.github.operagtx.hearthholm.block.IronTrapBlockEntity> IRON_TRAP;
    public static BlockEntityType<io.github.operagtx.hearthholm.block.SeasonCupBlockEntity> SEASON_CUP;   // SEA1

    private ModBlockEntities() {}

    public static void init() {
        TOWN_HALL_DESK = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("town_hall_desk"),
                new BlockEntityType<>(TownHallDeskBlockEntity::new, ModBlocks.TOWN_HALL_DESK));
        WORK_SITE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("work_site"),
                new BlockEntityType<>(WorkSiteBlockEntity::new, ModBlocks.WORK_SITES.toArray(Block[]::new)));
        MEMORIAL_STONE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("memorial_stone"),
                new BlockEntityType<>(MemorialStoneBlockEntity::new, ModBlocks.MEMORIAL_STONE));
        TRADING_POST = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("trading_post"),
                new BlockEntityType<>(TradingPostBlockEntity::new, ModBlocks.TRADING_POST));
        FISHING_NET = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("fishing_net"),
                new BlockEntityType<>(io.github.operagtx.hearthholm.skills.FishingNet::new, ModBlocks.FISHING_NET));
        IRON_TRAP = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("iron_trap"),
                new BlockEntityType<>(io.github.operagtx.hearthholm.block.IronTrapBlockEntity::new, ModBlocks.IRON_TRAP));
        SEASON_CUP = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("season_cup"),
                new BlockEntityType<>(io.github.operagtx.hearthholm.block.SeasonCupBlockEntity::new, ModBlocks.SEASON_CUPS));
    }
}
