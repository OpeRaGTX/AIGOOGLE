package io.github.operagtx.hearthholm.item;

import io.github.operagtx.hearthholm.town.war.Armies;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.town.war.WarState;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.function.Consumer;

/**
 * Wave WAR2: the campaign banner. Use on a block: rally point. Use in the air: march on. Sneak + use in the air:
 * next formation. Use on a creature: the army attacks it (never players). Recall is at the war table.
 */
public class CampaignBannerItem extends Item {
    private static final String[] FORMS = {"column", "line", "wedge"};

    public CampaignBannerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        WarState.Campaign c = campaign(sp);
        if (c == null) return InteractionResult.SUCCESS;
        if (sp.isShiftKeyDown()) {
            int f = Armies.cycleFormation(sp.level().getServer(), c);
            say(sp, Component.translatable("message.hearthholm.war_banner_form",
                    Component.translatable("war.hearthholm.form." + FORMS[f])));
        } else if (Armies.resume(sp.level().getServer(), c)) {
            say(sp, Component.translatable("message.hearthholm.war_banner_on", c.targetName));
        } else {
            say(sp, Component.translatable("message.hearthholm.war_banner_help"));
        }
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (!(ctx.getPlayer() instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        WarState.Campaign c = campaign(sp);
        if (c == null) return InteractionResult.SUCCESS;
        var at = ctx.getClickedPos().relative(ctx.getClickedFace());
        if (Armies.setRally(sp.level().getServer(), c, at))
            say(sp, Component.translatable("message.hearthholm.war_banner_rally", at.getX(), at.getY(), at.getZ()));
        return InteractionResult.SUCCESS;
    }

    @Override
    public InteractionResult interactLivingEntity(ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!(player instanceof ServerPlayer sp)) return InteractionResult.SUCCESS;
        WarState.Campaign c = campaign(sp);
        if (c == null) return InteractionResult.PASS;
        int n = Armies.orderAttack(sp.level().getServer(), c, target);
        say(sp, n > 0 ? Component.translatable("message.hearthholm.war_banner_attack", n, target.getName())
                : Component.translatable("message.hearthholm.war_banner_no_attack"));
        return InteractionResult.SUCCESS;
    }

    private static WarState.Campaign campaign(ServerPlayer sp) {
        WarState.Campaign c = War.campaignOf(sp);
        if (c == null) say(sp, Component.translatable("message.hearthholm.war_banner_none"));
        return c;
    }

    private static void say(ServerPlayer sp, Component msg) {
        sp.sendSystemMessage(msg.copy().withStyle(ChatFormatting.GOLD), true);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, TooltipDisplay display, Consumer<Component> tooltip, TooltipFlag flag) {
        tooltip.accept(Component.translatable("item.hearthholm.campaign_banner.desc").withStyle(ChatFormatting.GRAY));
        tooltip.accept(Component.translatable("item.hearthholm.campaign_banner.desc2").withStyle(ChatFormatting.DARK_GRAY));
    }
}
