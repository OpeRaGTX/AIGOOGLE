package io.github.operagtx.hearthholm.mixin.client;

import io.github.operagtx.hearthholm.client.screen.HhScreen;
import io.github.operagtx.hearthholm.registry.ModSounds;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Wave VIS5: widgets on Hearthholm screens answer with a soft wooden tock instead of the stone click. No event exists for this. */
@Mixin(AbstractWidget.class)
public abstract class HhClickSoundMixin {
    @Inject(method = "playDownSound", at = @At("HEAD"), cancellable = true)
    private void hearthholm$tock(SoundManager sounds, CallbackInfo ci) {
        if (!(Minecraft.getInstance().gui.screen() instanceof HhScreen)) return;
        sounds.play(SimpleSoundInstance.forUI(ModSounds.UI_CLICK, 1.0F));
        ci.cancel();
    }
}
