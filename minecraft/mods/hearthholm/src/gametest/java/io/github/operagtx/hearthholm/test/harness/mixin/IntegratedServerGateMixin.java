package io.github.operagtx.hearthholm.test.harness.mixin;

import io.github.operagtx.hearthholm.test.harness.ServerGate;
import net.minecraft.client.server.IntegratedServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

/** Test-only: the integrated server ticks only with a permit from the test thread (see {@link ServerGate}). */
@Mixin(IntegratedServer.class)
public abstract class IntegratedServerGateMixin {
    @Inject(method = "tickServer", at = @At("HEAD"), cancellable = true)
    private void hhtest$gate(BooleanSupplier haveTime, CallbackInfo ci) {
        if (!ServerGate.tryTick()) ci.cancel();
    }

    @Inject(method = "tickServer", at = @At("TAIL"))
    private void hhtest$counted(BooleanSupplier haveTime, CallbackInfo ci) {
        ServerGate.TICKS_DONE.incrementAndGet();
    }
}
