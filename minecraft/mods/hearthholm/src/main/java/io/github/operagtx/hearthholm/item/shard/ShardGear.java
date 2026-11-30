package io.github.operagtx.hearthholm.item.shard;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ToolMaterial;
import net.minecraft.world.item.equipment.ArmorMaterial;
import net.minecraft.world.item.equipment.ArmorType;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Shared definitions, materials, tags, and helpers for Wave G1 shard gear.
 */
public final class ShardGear {
    private ShardGear() {}

    public static final TagKey<Item> SHARD_REPAIR = TagKey.create(Registries.ITEM, Hearthholm.id("shard_repair"));
    public static final TagKey<EntityType<?>> ASHBORN_TAG = TagKey.create(Registries.ENTITY_TYPE, Hearthholm.id("ashborn"));
    public static final ResourceKey<EquipmentAsset> SHARD_ASSET = ResourceKey.create(EquipmentAssets.ROOT_ID, Hearthholm.id("shard"));

    public static final ToolMaterial SHARD_TOOL_MATERIAL = new ToolMaterial(
            BlockTags.INCORRECT_FOR_DIAMOND_TOOL,
            1800,
            8.5f,
            3.5f,
            18,
            SHARD_REPAIR
    );

    public static final ArmorMaterial SHARD_ARMOR_MATERIAL = new ArmorMaterial(
            35,
            Map.of(
                    ArmorType.HELMET, 3,
                    ArmorType.CHESTPLATE, 8,
                    ArmorType.LEGGINGS, 6,
                    ArmorType.BOOTS, 3
            ),
            18,
            SoundEvents.ARMOR_EQUIP_NETHERITE,
            2.5f,
            0.0f,
            SHARD_REPAIR,
            SHARD_ASSET
    );

    /** Whether any shard armour piece is worn (cheap pre-check for the once-a-second settler tick). */
    public static boolean wearsAny(LivingEntity e) {
        return e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD).is(io.github.operagtx.hearthholm.registry.ModItems.SHARD_HELMET)
                || e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).is(io.github.operagtx.hearthholm.registry.ModItems.SHARD_CHESTPLATE)
                || e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.LEGS).is(io.github.operagtx.hearthholm.registry.ModItems.SHARD_LEGGINGS)
                || e.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.FEET).is(io.github.operagtx.hearthholm.registry.ModItems.SHARD_BOOTS);
    }

    public static boolean hasFullSet(LivingEntity entity) {
        return entity.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SHARD_HELMET)
                && entity.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.SHARD_CHESTPLATE)
                && entity.getItemBySlot(EquipmentSlot.LEGS).is(ModItems.SHARD_LEGGINGS)
                && entity.getItemBySlot(EquipmentSlot.FEET).is(ModItems.SHARD_BOOTS);
    }

    public static boolean isAshborn(@Nullable Entity entity) {
        return entity != null && entity.getType().builtInRegistryHolder().is(ASHBORN_TAG);
    }

    public static boolean isSettlementBlock(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals(Hearthholm.MOD_ID);
    }

    public static boolean isStone(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD)
                || state.is(BlockTags.BASE_STONE_NETHER)
                || state.is(Blocks.COBBLESTONE)
                || state.is(Blocks.COBBLED_DEEPSLATE);
    }

    public static boolean isOre(BlockState state) {
        return state.is(BlockTags.ORES) || state.is(Blocks.ANCIENT_DEBRIS);
    }
}
