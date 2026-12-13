package io.github.operagtx.hearthholm.town.auction;

import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.PaintingVariantTags;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

/** Hash for indexing only. Component equality is always checked before a trade. */
public final class AuctionKey {
    private final ItemStack proto;

    public AuctionKey(ItemStack stack) {
        proto = stack.copyWithCount(1);
    }

    public boolean matches(ItemStack stack) {
        return ItemStack.isSameItemSameComponents(proto, stack);
    }

    @Override public boolean equals(Object other) {
        return other instanceof AuctionKey key && matches(key.proto);
    }

    @Override public int hashCode() {
        return 31 * BuiltInRegistries.ITEM.getKey(proto.getItem()).hashCode() + proto.getComponentsPatch().hashCode();
    }

    public static boolean simple(ItemStack stack) {
        return stack.getComponentsPatch().isEmpty();
    }

    public static boolean allowed(ItemStack stack) {
        if (stack.isEmpty() || stack.getCount() > stack.getMaxStackSize()) return false;
        Item item = stack.getItem();
        var variant = stack.get(DataComponents.PAINTING_VARIANT);
        if (variant != null && !variant.is(PaintingVariantTags.PLACEABLE)) return false;
        if (item instanceof BlockItem b && b.getBlock() instanceof io.github.operagtx.hearthholm.block.StateTreasuryBlock) return false;
        if (item == ModItems.HEARTH_MARK || item instanceof GameMasterBlockItem || item instanceof SpawnEggItem
                || item == Items.DEBUG_STICK || item == Items.COMMAND_BLOCK_MINECART || item == Items.LIGHT
                || item == Items.STRUCTURE_VOID || item == Items.BARRIER || item == Items.TEST_BLOCK
                || item == Items.TEST_INSTANCE_BLOCK) return false;
        return !(item instanceof BlockItem block && block.getBlock() instanceof ShulkerBoxBlock)
                || !stack.getOrDefault(DataComponents.CONTAINER, ItemContainerContents.EMPTY).nonEmptyItems().iterator().hasNext();
    }
}
