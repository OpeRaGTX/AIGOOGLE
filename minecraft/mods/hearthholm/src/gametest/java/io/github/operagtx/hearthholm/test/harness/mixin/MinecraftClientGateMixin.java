package io.github.operagtx.hearthholm.test.harness.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import io.github.operagtx.hearthholm.test.harness.ServerGate;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Test-only: inside a gated world the client runs a game tick only for a client permit (lockstep 1:1, see {@link ServerGate}). */
@Mixin(Minecraft.class)
public abstract class MinecraftClientGateMixin {
    @ModifyExpressionValue(method = "runTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/DeltaTracker$Timer;advanceGameTime(J)I"))
    private int hhtest$gateClientTicks(int ticksToDo) {
        return ServerGate.clientTicksAllowed(ticksToDo);
    }
}
