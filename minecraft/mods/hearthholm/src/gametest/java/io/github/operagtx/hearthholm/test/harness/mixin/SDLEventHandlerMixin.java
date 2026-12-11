package io.github.operagtx.hearthholm.test.harness.mixin;

import com.mojang.blaze3d.platform.SDLEventHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Test-only: real keyboard and mouse events never reach the game; only TestInput drives it (as on Fabric). */
@Mixin(SDLEventHandler.class)
public abstract class SDLEventHandlerMixin {
    @Inject(method = {"handleKeyEvent", "handleTextEditingEvent", "handleTextInputEvent", "handleMouseMotionEvent", "handleMouseButtonEvent",
            "handleMouseWheelEvent", "handleDropFileEvent", "handleDropBeginEvent", "handleDropCompleteEvent"}, at = @At("HEAD"), cancellable = true)
    private void hhtest$noRealInput(CallbackInfo ci) {
        ci.cancel();
    }
}
