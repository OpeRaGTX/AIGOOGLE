package io.github.operagtx.hearthholm.mixin.client;

import io.github.operagtx.hearthholm.client.ClientDualWield;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Wave W2: a left click while the main hand recharges strikes with the off-hand weapon instead. */
@Mixin(Minecraft.class)
public abstract class DualWieldAttackMixin {
    @Shadow protected int missTime;

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void hearthholm$offhandBlow(CallbackInfoReturnable<Boolean> cir) {
        if (missTime <= 0 && ClientDualWield.tryOffhand((Minecraft) (Object) this)) cir.setReturnValue(true);
    }
}
