package io.github.operagtx.hearthholm.test.harness.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.operagtx.hearthholm.test.harness.ServerGate;
import net.minecraft.server.MinecraftServer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Test-only: permitted ticks run back to back instead of one per 50 ms. */
@Mixin(MinecraftServer.class)
public abstract class MinecraftServerHurryMixin {
    @ModifyExpressionValue(method = "runServer", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/ServerTickRateManager;nanosecondsPerTick()J"))
    private long hhtest$hurry(long original) {
        return ServerGate.hurry() ? 1L : original;
    }
}
