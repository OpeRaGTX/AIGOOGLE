package io.github.operagtx.hearthholm.test.harness.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.test.harness.TestInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Test-only: key state comes from TestInput and the cursor is never grabbed or warped (as on Fabric). */
@Mixin(InputConstants.class)
public abstract class InputConstantsMixin {
    @Inject(method = "isKeyDown", at = @At("HEAD"), cancellable = true)
    private static void hhtest$testKeys(int key, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(TestInput.isKeyDown(key));
    }

    @Inject(method = {"grabMouse", "releaseMouse"}, at = @At("HEAD"), cancellable = true)
    private static void hhtest$noGrab(CallbackInfo ci) {
        ci.cancel();
    }
}
