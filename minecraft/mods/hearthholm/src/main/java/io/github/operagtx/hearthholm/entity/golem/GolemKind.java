package io.github.operagtx.hearthholm.entity.golem;

import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * G1 golems (owner request): the player's stone pet and the four town golems. Each kind has its base strength, the
 * items that mend it (health per item) and a name pool. Strength grows with the golem's level (1..5).
 */
public enum GolemKind {
    PET("pet", 70, 7, 0.30, 6),
    FLOWER("flower", 34, 0, 0.26, 0),
    GIANT("giant", 220, 13, 0.24, 10),
    RIFT("rift", 80, 3, 0.28, 2),
    WOOD("wood", 64, 6, 0.27, 2);

    /** The item tag {@code minecraft:small_flowers} (no constant in ItemTags). */
    public static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> SMALL_FLOWERS =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, net.minecraft.resources.Identifier.withDefaultNamespace("small_flowers"));

    public final String id;
    public final double health, damage, speed, armor;

    GolemKind(String id, double health, double damage, double speed, double armor) {
        this.id = id;
        this.health = health;
        this.damage = damage;
        this.speed = speed;
        this.armor = armor;
    }

    /** Health one item of {@code stack} mends (0 = this kind is not mended by it). */
    public int repairValue(ItemStack stack) {
        return switch (this) {
            case PET -> stack.is(Items.IRON_INGOT) ? 15 : stack.is(ItemTags.STONE_CRAFTING_MATERIALS) ? 4 : 0;
            case FLOWER -> stack.is(Items.BONE_MEAL) ? 6 : stack.is(SMALL_FLOWERS) ? 4 : stack.is(Items.DIRT) || stack.is(Items.MOSS_BLOCK) ? 3 : 0;
            case GIANT -> stack.is(Items.IRON_INGOT) ? 20 : stack.is(Items.COPPER_INGOT) ? 10 : stack.is(Items.IRON_BLOCK) ? 160 : 0;
            case RIFT -> stack.is(io.github.operagtx.hearthholm.registry.ModItems.RIFT_SHARD) ? 25 : stack.is(Items.AMETHYST_SHARD) ? 8 : stack.is(Items.REDSTONE) ? 4 : 0;
            case WOOD -> stack.is(ItemTags.LOGS) ? 12 : stack.is(ItemTags.PLANKS) ? 4 : stack.is(Items.STICK) ? 1 : 0;
        };
    }

    /** What the smith (or another helper) brings to mend this kind: the item and how many. */
    public ItemStack townRepairKit() {
        return switch (this) {
            case PET -> new ItemStack(Items.IRON_INGOT, 3);
            case FLOWER -> new ItemStack(Items.BONE_MEAL, 4);
            case GIANT -> new ItemStack(Items.IRON_INGOT, 6);
            case RIFT -> new ItemStack(Items.AMETHYST_SHARD, 6);
            case WOOD -> new ItemStack(Items.OAK_LOG, 4);
        };
    }

    /** True for the matter the smith fetches for this kind (any log counts for the wooden golem). */
    public boolean isKitItem(ItemStack s) {
        return switch (this) {
            case WOOD -> s.is(ItemTags.LOGS);
            case FLOWER -> s.is(Items.BONE_MEAL);
            default -> s.is(townRepairKit().getItem());
        };
    }

    public boolean townGolem() { return this != PET; }

    public static final int NAMES = 8;

    public String translationKey() { return "entity.hearthholm." + id + "_golem"; }

    public static GolemKind byId(String id) {
        for (GolemKind k : values()) if (k.id.equals(id)) return k;
        return PET;
    }
}
