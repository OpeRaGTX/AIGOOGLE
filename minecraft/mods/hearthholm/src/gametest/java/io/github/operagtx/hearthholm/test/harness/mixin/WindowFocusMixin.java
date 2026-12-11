package io.github.operagtx.hearthholm.test.harness.mixin;

import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only: the window never gains focus, so the mouse is never grabbed and the cursor stays where TestInput puts it. */
@Mixin(Window.class)
public abstract class WindowFocusMixin {
    @Inject(method = {"onFocus", "onIconified"}, at = @At("HEAD"), cancellable = true)
    private void hhtest$noFocus(CallbackInfo ci) {
        ci.cancel();
    }
}
