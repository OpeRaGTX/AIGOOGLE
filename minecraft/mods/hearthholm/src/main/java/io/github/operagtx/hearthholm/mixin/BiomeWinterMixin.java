package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.world.SeasonHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.Biome;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Wave N7.5: real vanilla winter. In winter every biome that has precipitation reports a lower temperature, so
 * {@code getPrecipitationAt} answers SNOW instead of RAIN: the client renders snowfall, the server accumulates snow
 * layers ({@code ServerLevel.tickPrecipitation}), rain-only effects (wet entities, cauldron fill) stop.
 * Deserts, badlands and savannas have no precipitation and stay dry. Worldgen threads and anything but the live
 * server/client thread get vanilla behaviour ({@link SeasonHooks#winterActive()}).
 * <p>
 * Water freezing ({@code shouldFreeze}) deliberately keeps the vanilla temperature: ice made from natural freezing never
 * melts without block light, so winter ponds, wells and irrigation channels would stay frozen for good.
 */
@Mixin(Biome.class)
public abstract class BiomeWinterMixin {
    @Shadow
    protected abstract float getTemperature(BlockPos pos, int seaLevel);

    @Shadow
    public abstract boolean hasPrecipitation();

    @Inject(method = "warmEnoughToRain", at = @At("HEAD"), cancellable = true)
    private void hearthholm$winterCold(BlockPos pos, int seaLevel, CallbackInfoReturnable<Boolean> cir) {
        if (SeasonHooks.winterActive() && hasPrecipitation()) {
            cir.setReturnValue(getTemperature(pos, seaLevel) - Balance.WINTER_TEMP_DROP / 100.0f >= 0.15f);
        }
    }

    /** {@code shouldFreeze} asks {@code warmEnoughToRain}; answer with the unmodified vanilla temperature. */
    @Redirect(method = "shouldFreeze(Lnet/minecraft/world/level/LevelReader;Lnet/minecraft/core/BlockPos;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/biome/Biome;warmEnoughToRain(Lnet/minecraft/core/BlockPos;I)Z"))
    private boolean hearthholm$vanillaFreezeTemperature(Biome self, BlockPos pos, int seaLevel) {
        return getTemperature(pos, seaLevel) >= 0.15f;
    }
}
