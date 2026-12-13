package io.github.operagtx.hearthholm.mixin.client;

import io.github.operagtx.hearthholm.client.screen.HhScreen;
import io.github.operagtx.hearthholm.client.screen.HhTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Wave VIS3: buttons on Hearthholm screens get the dark slate face of {@link HhTheme} instead of the grey stone sprite. No event exists for this. */
@Mixin(AbstractButton.class)
public abstract class HhButtonStyleMixin {
    @Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
    private void hearthholm$darkButton(GuiGraphicsExtractor g, CallbackInfo ci) {
        var screen = Minecraft.getInstance().gui.screen();
        if (!(screen instanceof HhScreen) && !(screen instanceof io.github.operagtx.hearthholm.client.screen.AuctionScreen)) return;
        AbstractWidget w = (AbstractWidget) (Object) this;
        HhTheme.button(g, w.getX(), w.getY(), w.getWidth(), w.getHeight(), w.isHoveredOrFocused(), w.active);
        ci.cancel();
    }
}
