package io.github.operagtx.hearthholm.registry;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.item.FortMapItem;
import io.github.operagtx.hearthholm.item.FoundersWhistleItem;
import io.github.operagtx.hearthholm.item.shard.ShardGear;
import io.github.operagtx.hearthholm.item.shard.ShardGearItem;
import io.github.operagtx.hearthholm.item.shard.ShardHoeItem;
import io.github.operagtx.hearthholm.item.shard.ShardShovelItem;
import io.github.operagtx.hearthholm.item.shard.ShardSwordItem;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.equipment.ArmorType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Plain items (block items are registered by {@link ModBlocks}). */
public final class ModItems {
    /** Settlement currency, minted in the town hall from surplus goods. */
    public static Item HEARTH_MARK;
    /** Dropped by closed rifts and rift wisps; crafted into the rift lantern. */
    public static Item RIFT_SHARD;
    /** Creative-only debug tool: forces a raid, a rift or the chieftain. */
    public static Item FOUNDERS_WHISTLE;
    /** Wave D: calls up to 4 combat settlers into a party; use again to send them home. */
    public static Item WAR_HORN;
    /** Wave D: brewed by healers from herbs; heals whoever drinks it. */
    public static Item HEALING_SALVE;
    /** Wave F: the in-game guide book, given once when a settlement is founded. */
    public static Item FOUNDERS_CHRONICLE;
    /** Foreman's hardhat for designating excavation zones for village miners. */
    public static Item FOREMAN_HARDHAT;
    /** Master's mythical tool forged in fire and steel. */
    public static Item OBSIDIAN_PICKAXE;
    /** Storage tag for assigning sorting roles to settlement chests. */
    public static Item STORAGE_TAG;
    /** Construction Hammer for previewing, nudging, and queuing buildings. */
    public static Item CONSTRUCTION_HAMMER;
    /** Wave N6 (story chain): dropped by Ashborn, handed in at the town hall in chapter I. */
    public static Item ASH_SIGIL;
    /** Wave N6: delivered by the herbalist at the end of chapter II; shows the way to the nearest open rift. */
    public static Item ASH_SHARD_COMPASS;
    /** Wave G2: points toward the nearest uncleared Ashborn fort. */
    public static Item FORT_MAP, TOWN_LEDGER, CAMPAIGN_BANNER, WAR_CART;
    /** Wave N6: brought by the expedition of chapter III; shows the direction and distance to the Ash Chieftain's lair. */
    public static Item LAIR_MAP;
    /** Wave N6: the keepsake for killing the Ash Chieftain (finale). */
    public static Item CHIEFTAIN_TROPHY;
    /** Wave C1: woven cloth and warm winter garments (weaver -> tailor). */
    public static Item CLOTH;
    public static Item WARM_COAT;
    public static Item WOOL_HAT;
    /** Wave G1: shard gear (steel rod, five tools/sword, four armor pieces). */
    public static Item STEEL_ROD;
    public static Item SHARD_PICKAXE;
    public static Item SHARD_AXE;
    public static Item SHARD_SHOVEL;
    public static Item SHARD_HOE;
    public static Item SHARD_SWORD;
    /** Wave W7: the samurai blade (forged by the smith only, after the research). */
    public static Item SAMURAI_BLADE;
    /** Wave W8: the ninja gear and the samurai's rare materials. */
    public static Item NINJA_MASK, NINJA_SUIT, TAMAHAGANE, SHADOW_SILK;
    public static Item SHARD_HELMET;
    public static Item SHARD_CHESTPLATE;
    public static Item SHARD_LEGGINGS;
    public static Item SHARD_BOOTS;
    /** Wave P1: workshop trade goods & cook's field lunch basket. */
    public static Item CARPENTRY_GOODS;
    public static Item MASONRY_GOODS;
    public static Item SMITHY_GOODS;
    public static Item WEAVING_GOODS;
    public static Item TAILORING_GOODS;
    public static Item LUNCH_BASKET;
    /** Wave B1 (art by Claude): the bard's lute. */
    public static Item LUTE;
    /** Wave W1: engineer-built machines (the searchlight item is its block's). */
    public static Item CROP_DUSTER, BALLISTA, SEARCHLIGHT;
    public static Item INCENDIARY_BOLT, EXPLOSIVE_BOLT, CHAIN_BOLT;   // W3
    /** R6: used on a miner, it raises his stone golem. */
    public static Item GOLEM_HEART;
    /** Q1: hearts of the town golems. */
    public static Item FLOWER_GOLEM_HEART, GIANT_GOLEM_HEART, RIFT_GOLEM_HEART, WOOD_GOLEM_HEART;
    public static final net.minecraft.world.item.ToolMaterial OBSIDIAN_TOOL_MATERIAL = new net.minecraft.world.item.ToolMaterial(
            net.minecraft.tags.BlockTags.INCORRECT_FOR_DIAMOND_TOOL,
            3122,
            7.0f,
            2.0f,
            15,
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.Identifier.withDefaultNamespace("obsidian"))
    );
    public static final List<Item> SPAWN_EGGS = new ArrayList<>();
    /** Wave H1: new foods by id path (fried_fish, ale, ...), in creative-tab order. */
    public static final java.util.Map<String, Item> FOODS = new java.util.LinkedHashMap<>();

    private ModItems() {}

    private static Item reg(String name, Function<Item.Properties, Item> factory, Item.Properties props) {
        ResourceKey<Item> key = ResourceKey.create(Registries.ITEM, Hearthholm.id(name));
        return Registry.register(BuiltInRegistries.ITEM, key, factory.apply(props.setId(key)));
    }

    private static void egg(String name, EntityType<?> type) {
        SPAWN_EGGS.add(reg(name + "_spawn_egg", SpawnEggItem::new, new Item.Properties().spawnEgg(type)));
    }

    public static Item food(String name) {
        return FOODS.get(name);
    }

    /** What a food does when eaten: nutrition, saturation, and for drinks/bowls what is left over and a small buff. */
    private static void food(String name, int nutrition, float saturation, Item leftover, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> buff, int buffTicks, boolean drink) {
        net.minecraft.world.food.FoodProperties.Builder fb = new net.minecraft.world.food.FoodProperties.Builder().nutrition(nutrition).saturationModifier(saturation);
        Item.Properties props = new Item.Properties().stacksTo(leftover != null ? 16 : 64);
        if (drink) fb.alwaysEdible();
        if (drink || buff != null) {
            var cb = net.minecraft.world.item.component.Consumable.builder().consumeSeconds(1.6f);
            if (drink) cb.animation(net.minecraft.world.item.ItemUseAnimation.DRINK).sound(net.minecraft.sounds.SoundEvents.GENERIC_DRINK).hasConsumeParticles(false);
            if (buff != null) cb.onConsume(new net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect(new net.minecraft.world.effect.MobEffectInstance(buff, buffTicks)));
            props.food(fb.build(), cb.build());
        } else {
            props.food(fb.build());
        }
        if (leftover != null) props.usingConvertsTo(leftover);
        FOODS.put(name, reg(name, Item::new, props));
    }

    private static void foods() {
        var bowl = net.minecraft.world.item.Items.BOWL;
        var bottle = net.minecraft.world.item.Items.GLASS_BOTTLE;
        food("fried_fish", 6, 0.7f, null, null, 0, false);
        food("fish_pie", 8, 0.8f, null, null, 0, false);
        food("smoked_fish", 6, 0.6f, null, null, 0, false);
        food("fish_soup", 7, 0.7f, bowl, null, 0, false);
        food("meat_stew", 10, 0.8f, bowl, null, 0, false);
        food("sausage", 5, 0.6f, null, null, 0, false);
        food("cheese_wedge", 4, 0.4f, null, null, 0, false);
        food("berry_pie", 8, 0.3f, null, null, 0, false);
        food("apple_pie", 8, 0.3f, null, null, 0, false);
        food("meat_pie", 10, 0.7f, null, null, 0, false);
        food("honey_pie", 10, 0.7f, null, null, 0, false);
        food("rye_loaf", 6, 0.7f, null, null, 0, false);
        food("honey_bun", 6, 0.4f, null, null, 0, false);
        food("porridge", 6, 0.5f, bowl, null, 0, false);
        food("roast_vegetables", 8, 0.8f, null, null, 0, false);
        food("ale", 2, 0.2f, bottle, net.minecraft.world.effect.MobEffects.RESISTANCE, 300, true);
        food("mead", 3, 0.3f, bottle, net.minecraft.world.effect.MobEffects.STRENGTH, 200, true);
        food("cider", 3, 0.3f, bottle, net.minecraft.world.effect.MobEffects.SPEED, 400, true);
        food("herbal_tea", 2, 0.4f, bottle, net.minecraft.world.effect.MobEffects.REGENERATION, 100, true);
        food("broth", 6, 0.6f, bowl, net.minecraft.world.effect.MobEffects.REGENERATION, 100, false);   // wave W5: the healer's broth
        food("hearty_stew", 12, 1.0f, bowl, net.minecraft.world.effect.MobEffects.HASTE, 3600, false);   // wave W6: heavy trades work faster
        food("field_bread", 8, 0.9f, null, net.minecraft.world.effect.MobEffects.ABSORPTION, 2400, false);   // wave W6: fighters' bread
        // cooked meals count as "tasty meals" for settlers
        io.github.operagtx.hearthholm.crafting.Workshop.MEALS.addAll(FOODS.values());
    }

    public static void init() {
        foods();
        HEARTH_MARK = reg("hearth_mark", Item::new, new Item.Properties().stacksTo(64));
        RIFT_SHARD = reg("rift_shard", Item::new, new Item.Properties().stacksTo(64).rarity(Rarity.UNCOMMON));
        FOUNDERS_WHISTLE = reg("founders_whistle", FoundersWhistleItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.EPIC));
        WAR_HORN = reg("war_horn", io.github.operagtx.hearthholm.item.WarHornItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
        HEALING_SALVE = reg("healing_salve", io.github.operagtx.hearthholm.item.HealingSalveItem::new, new Item.Properties().stacksTo(16));
        FOUNDERS_CHRONICLE = reg("founders_chronicle", io.github.operagtx.hearthholm.item.ChronicleItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
        FOREMAN_HARDHAT = reg("foreman_hardhat", io.github.operagtx.hearthholm.item.ForemanHardhatItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
        OBSIDIAN_PICKAXE = reg("obsidian_pickaxe", io.github.operagtx.hearthholm.item.ObsidianPickaxeItem::new, new Item.Properties().pickaxe(OBSIDIAN_TOOL_MATERIAL, 1.0f, -2.8f).rarity(Rarity.RARE));
        STORAGE_TAG = reg("storage_tag", io.github.operagtx.hearthholm.item.StorageTagItem::new, new Item.Properties().stacksTo(64));
        CONSTRUCTION_HAMMER = reg("construction_hammer", io.github.operagtx.hearthholm.item.ConstructionHammerItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));
        ASH_SIGIL = reg("ash_sigil", io.github.operagtx.hearthholm.item.StoryItem::new, new Item.Properties().stacksTo(16).rarity(Rarity.UNCOMMON));
        ASH_SHARD_COMPASS = reg("ash_shard_compass", io.github.operagtx.hearthholm.item.AshShardCompassItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
        LAIR_MAP = reg("lair_map", io.github.operagtx.hearthholm.item.LairMapItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
        CHIEFTAIN_TROPHY = reg("chieftain_trophy", io.github.operagtx.hearthholm.item.StoryItem::new, new Item.Properties().stacksTo(1).rarity(Rarity.EPIC));
        CLOTH = reg("cloth", Item::new, new Item.Properties().stacksTo(64));
        WARM_COAT = reg("warm_coat", Item::new, new Item.Properties().stacksTo(16));
        WOOL_HAT = reg("wool_hat", Item::new, new Item.Properties().stacksTo(16));
        STEEL_ROD = reg("steel_rod", Item::new, new Item.Properties().stacksTo(64));
        SHARD_PICKAXE = reg("shard_pickaxe", p -> new ShardGearItem(p, "item.hearthholm.shard_pickaxe.desc"),
                new Item.Properties().pickaxe(ShardGear.SHARD_TOOL_MATERIAL, 1.0f, -2.8f).rarity(Rarity.RARE));
        SHARD_AXE = reg("shard_axe", p -> new ShardGearItem(p, "item.hearthholm.shard_axe.desc"),
                new Item.Properties().axe(ShardGear.SHARD_TOOL_MATERIAL, 5.0f, -3.0f).rarity(Rarity.RARE));
        SHARD_SHOVEL = reg("shard_shovel", ShardShovelItem::new,
                new Item.Properties().shovel(ShardGear.SHARD_TOOL_MATERIAL, 1.5f, -3.0f).rarity(Rarity.RARE));
        SHARD_HOE = reg("shard_hoe", ShardHoeItem::new,
                new Item.Properties().hoe(ShardGear.SHARD_TOOL_MATERIAL, -3.0f, 0.0f).rarity(Rarity.RARE));
        SHARD_SWORD = reg("shard_sword", ShardSwordItem::new,
                new Item.Properties().sword(ShardGear.SHARD_TOOL_MATERIAL, 3.0f, -2.4f).rarity(Rarity.RARE));
        SAMURAI_BLADE = reg("samurai_blade", io.github.operagtx.hearthholm.item.samurai.SamuraiBladeItem::new,
                new Item.Properties().sword(new net.minecraft.world.item.ToolMaterial(net.minecraft.tags.BlockTags.INCORRECT_FOR_IRON_TOOL,
                        io.github.operagtx.hearthholm.core.Balance.SAMURAI_BLADE_DURABILITY, 6.0f, 2.5f, 16, net.minecraft.tags.ItemTags.IRON_TOOL_MATERIALS),
                        io.github.operagtx.hearthholm.core.Balance.SAMURAI_BLADE_DAMAGE, io.github.operagtx.hearthholm.core.Balance.SAMURAI_BLADE_SPEED).rarity(Rarity.RARE));
        NINJA_MASK = reg("ninja_mask", p -> new ShardGearItem(p, "item.hearthholm.ninja_mask.desc"),
                new Item.Properties().humanoidArmor(io.github.operagtx.hearthholm.combat.ShadowArts.ARMOR, ArmorType.HELMET).rarity(Rarity.EPIC));
        NINJA_SUIT = reg("ninja_suit", p -> new ShardGearItem(p, "item.hearthholm.ninja_suit.desc"),
                new Item.Properties().humanoidArmor(io.github.operagtx.hearthholm.combat.ShadowArts.ARMOR, ArmorType.CHESTPLATE).rarity(Rarity.EPIC));
        TAMAHAGANE = reg("tamahagane", Item::new, new Item.Properties().stacksTo(64).rarity(Rarity.UNCOMMON));
        SHADOW_SILK = reg("shadow_silk", Item::new, new Item.Properties().stacksTo(64).rarity(Rarity.UNCOMMON));
        SHARD_HELMET = reg("shard_helmet", p -> new ShardGearItem(p, "item.hearthholm.shard_helmet.desc"),
                new Item.Properties().humanoidArmor(ShardGear.SHARD_ARMOR_MATERIAL, ArmorType.HELMET).rarity(Rarity.RARE));
        SHARD_CHESTPLATE = reg("shard_chestplate", p -> new ShardGearItem(p, "item.hearthholm.shard_chestplate.desc"),
                new Item.Properties().humanoidArmor(ShardGear.SHARD_ARMOR_MATERIAL, ArmorType.CHESTPLATE).rarity(Rarity.RARE));
        SHARD_LEGGINGS = reg("shard_leggings", p -> new ShardGearItem(p, "item.hearthholm.shard_leggings.desc"),
                new Item.Properties().humanoidArmor(ShardGear.SHARD_ARMOR_MATERIAL, ArmorType.LEGGINGS).rarity(Rarity.RARE));
        SHARD_BOOTS = reg("shard_boots", p -> new ShardGearItem(p, "item.hearthholm.shard_boots.desc"),
                new Item.Properties().humanoidArmor(ShardGear.SHARD_ARMOR_MATERIAL, ArmorType.BOOTS).rarity(Rarity.RARE));
        FORT_MAP = reg("fort_map", FortMapItem::new, new Item.Properties().stacksTo(1));
        TOWN_LEDGER = reg("town_ledger", io.github.operagtx.hearthholm.item.TownLedgerItem::new, new Item.Properties().stacksTo(1));   // WAR1
        WAR_CART = reg("war_cart", io.github.operagtx.hearthholm.item.WarCartItem::new, new Item.Properties().stacksTo(1));   // WAR3
        CAMPAIGN_BANNER = reg("campaign_banner", io.github.operagtx.hearthholm.item.CampaignBannerItem::new, new Item.Properties().stacksTo(1));   // WAR2
        CARPENTRY_GOODS = reg("carpentry_goods", Item::new, new Item.Properties().stacksTo(64));
        MASONRY_GOODS = reg("masonry_goods", Item::new, new Item.Properties().stacksTo(64));
        SMITHY_GOODS = reg("smithy_goods", Item::new, new Item.Properties().stacksTo(64));
        WEAVING_GOODS = reg("weaving_goods", Item::new, new Item.Properties().stacksTo(64));
        TAILORING_GOODS = reg("tailoring_goods", Item::new, new Item.Properties().stacksTo(64));
        LUNCH_BASKET = reg("lunch_basket", Item::new, new Item.Properties().stacksTo(1));
        LUTE = reg("lute", Item::new, new Item.Properties().stacksTo(1));
        CROP_DUSTER = reg("crop_duster", p -> new io.github.operagtx.hearthholm.item.VehicleItem(p, () -> ModEntities.CROP_DUSTER), new Item.Properties().stacksTo(1).fireResistant());
        BALLISTA = reg("ballista", p -> new io.github.operagtx.hearthholm.item.VehicleItem(p, () -> ModEntities.BALLISTA), new Item.Properties().stacksTo(4));
        SEARCHLIGHT = ModBlocks.SEARCHLIGHT.asItem();
        INCENDIARY_BOLT = reg("incendiary_bolt", Item::new, new Item.Properties().stacksTo(64));
        EXPLOSIVE_BOLT = reg("explosive_bolt", Item::new, new Item.Properties().stacksTo(64));
        CHAIN_BOLT = reg("chain_bolt", Item::new, new Item.Properties().stacksTo(64));
        GOLEM_HEART = reg("golem_heart", p -> new io.github.operagtx.hearthholm.item.GolemHeartItem(io.github.operagtx.hearthholm.entity.golem.GolemKind.PET, p), new Item.Properties().stacksTo(16));
        FLOWER_GOLEM_HEART = reg("flower_golem_heart", p -> new io.github.operagtx.hearthholm.item.GolemHeartItem(io.github.operagtx.hearthholm.entity.golem.GolemKind.FLOWER, p), new Item.Properties().stacksTo(16));   // Q1
        GIANT_GOLEM_HEART = reg("giant_golem_heart", p -> new io.github.operagtx.hearthholm.item.GolemHeartItem(io.github.operagtx.hearthholm.entity.golem.GolemKind.GIANT, p), new Item.Properties().stacksTo(16));
        RIFT_GOLEM_HEART = reg("rift_golem_heart", p -> new io.github.operagtx.hearthholm.item.GolemHeartItem(io.github.operagtx.hearthholm.entity.golem.GolemKind.RIFT, p), new Item.Properties().stacksTo(16));
        WOOD_GOLEM_HEART = reg("wood_golem_heart", p -> new io.github.operagtx.hearthholm.item.GolemHeartItem(io.github.operagtx.hearthholm.entity.golem.GolemKind.WOOD, p), new Item.Properties().stacksTo(16));
        egg("ash_raider", ModEntities.ASH_RAIDER);
        egg("ash_arsonist", ModEntities.ASH_ARSONIST);
        egg("ash_archer", ModEntities.ASH_ARCHER);
        egg("ash_brute", ModEntities.ASH_BRUTE);
        egg("ash_chieftain", ModEntities.ASH_CHIEFTAIN);
        egg("samurai", ModEntities.SAMURAI);   // W8
        egg("ninja", ModEntities.NINJA);
        egg("rift_wisp", ModEntities.RIFT_WISP);
        egg("shepherd_dog", ModEntities.SHEPHERD_DOG);
        egg("stone_golem", ModEntities.STONE_GOLEM);
        egg("pet_golem", ModEntities.PET_GOLEM);   // Q1
        egg("flower_golem", ModEntities.FLOWER_GOLEM);
        egg("giant_golem", ModEntities.GIANT_GOLEM);
        egg("rift_golem", ModEntities.RIFT_GOLEM);
        egg("wood_golem", ModEntities.WOOD_GOLEM);
    }
}
