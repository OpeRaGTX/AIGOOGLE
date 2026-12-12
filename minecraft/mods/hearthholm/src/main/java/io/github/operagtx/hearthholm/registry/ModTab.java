package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

public final class ModTab {
    private ModTab() {}

    public static void init() {
        CreativeModeTab tab = CreativeModeTab.builder()
                .title(Component.translatable("itemGroup.hearthholm"))
                .icon(() -> new ItemStack(ModBlocks.TOWN_HALL_DESK))
                .displayItems((params, output) -> {
                    for (Block b : ModBlocks.TAB_ORDER) output.accept(b);
                    for (var f : ModItems.FOODS.values()) output.accept(f);
                    output.accept(ModItems.FOUNDERS_CHRONICLE);
                    output.accept(ModItems.CROP_DUSTER);   // W1
                    output.accept(ModItems.BALLISTA);
                    output.accept(ModItems.INCENDIARY_BOLT);
                    output.accept(ModItems.EXPLOSIVE_BOLT);
                    output.accept(ModItems.CHAIN_BOLT);
                    output.accept(ModItems.HEARTH_MARK);
                    output.accept(ModItems.RIFT_SHARD);
                    output.accept(ModItems.FOREMAN_HARDHAT);
                    output.accept(ModItems.CONSTRUCTION_HAMMER);
                    output.accept(ModItems.OBSIDIAN_PICKAXE);
                    output.accept(ModItems.STEEL_ROD);
                    output.accept(ModItems.SHARD_PICKAXE);
                    output.accept(ModItems.SHARD_AXE);
                    output.accept(ModItems.SHARD_SHOVEL);
                    output.accept(ModItems.SHARD_HOE);
                    output.accept(ModItems.SHARD_SWORD);
                    output.accept(ModItems.SAMURAI_BLADE);
                    output.accept(ModItems.NINJA_MASK);
                    output.accept(ModItems.NINJA_SUIT);
                    output.accept(ModItems.TAMAHAGANE);
                    output.accept(ModItems.SHADOW_SILK);
                    output.accept(ModItems.SHARD_HELMET);
                    output.accept(ModItems.SHARD_CHESTPLATE);
                    output.accept(ModItems.SHARD_LEGGINGS);
                    output.accept(ModItems.SHARD_BOOTS);
                    output.accept(ModItems.STORAGE_TAG);
                    output.accept(ModItems.WAR_HORN);
                    output.accept(ModItems.HEALING_SALVE);
                    output.accept(ModItems.CLOTH);
                    output.accept(ModItems.WARM_COAT);
                    output.accept(ModItems.WOOL_HAT);
                    output.accept(ModItems.CARPENTRY_GOODS);
                    output.accept(ModItems.MASONRY_GOODS);
                    output.accept(ModItems.SMITHY_GOODS);
                    output.accept(ModItems.WEAVING_GOODS);
                    output.accept(ModItems.TAILORING_GOODS);
                    output.accept(ModItems.LUNCH_BASKET);
                    output.accept(ModItems.LUTE);
                    output.accept(ModItems.GOLEM_HEART);
                    output.accept(ModItems.FLOWER_GOLEM_HEART);
                    output.accept(ModItems.GIANT_GOLEM_HEART);
                    output.accept(ModItems.RIFT_GOLEM_HEART);
                    output.accept(ModItems.WOOD_GOLEM_HEART);
                    output.accept(ModItems.ASH_SIGIL);
                    output.accept(ModItems.ASH_SHARD_COMPASS);
                    output.accept(ModItems.LAIR_MAP);
                    output.accept(ModItems.FORT_MAP);
                    output.accept(ModItems.TOWN_LEDGER);   // WAR1
                    output.accept(ModItems.CAMPAIGN_BANNER);   // WAR2
                    output.accept(ModItems.WAR_CART);   // WAR3
                    output.accept(ModItems.CHIEFTAIN_TROPHY);
                    output.accept(ModItems.FOUNDERS_WHISTLE);
                    for (var egg : ModItems.SPAWN_EGGS) output.accept(egg);
                })
                .build();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Hearthholm.id("main"), tab);
    }
}
