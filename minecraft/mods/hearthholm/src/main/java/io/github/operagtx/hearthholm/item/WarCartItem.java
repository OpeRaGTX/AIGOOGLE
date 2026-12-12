package io.github.operagtx.hearthholm.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

/** Wave WAR3: a war cart with its mule, made by the carpenter. Kept in the warehouse, it goes with the army when the
 *  war table's "cart" box is ticked: 27 more slots of loot. */
public class WarCartItem extends Item {
    public WarCartItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.translatable("item.hearthholm.war_cart.desc").withStyle(ChatFormatting.GRAY));
    }
}
