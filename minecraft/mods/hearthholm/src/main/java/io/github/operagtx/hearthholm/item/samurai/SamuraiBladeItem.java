package io.github.operagtx.hearthholm.item.samurai;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.combat.DualWield;
import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.component.UseCooldown;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Optional;
import java.util.function.Consumer;

/**
 * Wave W7: the samurai blade - a fast, tough sword. The use key dashes {@link Balance#SAMURAI_DASH_BLOCKS} blocks forward
 * and cuts every foe on the way ({@link SamuraiBlade#dash}). With "Dual wielding" a blade in each hand dashes on its own
 * cooldown; with a blade in either hand the parry moves to sneak + use, as with the shard sword.
 */
public class SamuraiBladeItem extends Item {
    private static final Identifier DASH_A = Hearthholm.id("samurai_dash_a");
    private static final Identifier DASH_B = Hearthholm.id("samurai_dash_b");

    public SamuraiBladeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand == InteractionHand.OFF_HAND && !DualWield.allowedFor(player)) return InteractionResult.PASS;
        ensureOwnDash(player, hand, stack);
        if (player.getCooldowns().isOnCooldown(stack)) return InteractionResult.PASS;
        if (!level.isClientSide()) SamuraiBlade.dash(player, player.getLookAngle(), hand);
        player.getCooldowns().addCooldown(stack, Balance.SAMURAI_DASH_COOLDOWN_TICKS);
        return InteractionResult.SUCCESS;
    }

    /** Each blade gets its own cooldown group (a or b, never the one of the blade in the other hand). */
    private static void ensureOwnDash(Player player, InteractionHand hand, ItemStack stack) {
        ItemStack other = player.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        Identifier mine = groupOf(stack);
        Identifier theirs = other.getItem() instanceof SamuraiBladeItem ? groupOf(other) : null;
        if (mine != null && !mine.equals(theirs)) return;
        Identifier pick = DASH_A.equals(theirs) ? DASH_B : DASH_A;
        stack.set(DataComponents.USE_COOLDOWN, new UseCooldown(Balance.SAMURAI_DASH_COOLDOWN_TICKS / 20f, Optional.of(pick)));
    }

    private static @Nullable Identifier groupOf(ItemStack st) {
        UseCooldown uc = st.get(DataComponents.USE_COOLDOWN);
        return uc == null ? null : uc.cooldownGroup().orElse(null);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.translatable("item.hearthholm.samurai_blade.desc", Balance.SAMURAI_DASH_BLOCKS,
                Balance.SAMURAI_DASH_COOLDOWN_TICKS / 20).withStyle(ChatFormatting.DARK_AQUA, ChatFormatting.ITALIC));
        super.appendHoverText(stack, context, display, tooltip, flag);
    }
}
