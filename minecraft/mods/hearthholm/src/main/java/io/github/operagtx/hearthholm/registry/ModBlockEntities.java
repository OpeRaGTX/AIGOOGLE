package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.MemorialStoneBlockEntity;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.block.TradingPostBlockEntity;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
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

    private ModBlockEntities() {}

    public static void init() {
        TOWN_HALL_DESK = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("town_hall_desk"),
                FabricBlockEntityTypeBuilder.create(TownHallDeskBlockEntity::new, ModBlocks.TOWN_HALL_DESK).build());
        WORK_SITE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("work_site"),
                FabricBlockEntityTypeBuilder.create(WorkSiteBlockEntity::new, ModBlocks.WORK_SITES.toArray(Block[]::new)).build());
        MEMORIAL_STONE = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("memorial_stone"),
                FabricBlockEntityTypeBuilder.create(MemorialStoneBlockEntity::new, ModBlocks.MEMORIAL_STONE).build());
        TRADING_POST = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("trading_post"),
                FabricBlockEntityTypeBuilder.create(TradingPostBlockEntity::new, ModBlocks.TRADING_POST).build());
        FISHING_NET = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("fishing_net"),
                FabricBlockEntityTypeBuilder.create(io.github.operagtx.hearthholm.skills.FishingNet::new, ModBlocks.FISHING_NET).build());
        IRON_TRAP = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Hearthholm.id("iron_trap"),
                FabricBlockEntityTypeBuilder.create(io.github.operagtx.hearthholm.block.IronTrapBlockEntity::new, ModBlocks.IRON_TRAP).build());
    }
}
