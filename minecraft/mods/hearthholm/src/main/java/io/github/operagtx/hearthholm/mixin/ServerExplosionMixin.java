package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Captures original block states destroyed by hostile explosions (creeper, ghast, wither skulls, etc.)
 * before vanilla clears or drops them; no Fabric event covers explosion block lists with their source entity.
 */
@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {
    @Inject(method = "interactWithBlocks(Ljava/util/List;)V", at = @At("HEAD"))
    private void hearthholm$logHostileExplosion(List<BlockPos> targetBlocks, CallbackInfo ci) {
        DamageHooks.onExplosion((ServerExplosion) (Object) this, targetBlocks);
    }
}
