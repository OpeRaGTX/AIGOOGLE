package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.platform.HhEvents;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The "after death" hook at the same point Fabric had it: inside {@code LivingEntity.die}, after the loot dropped, when the death
 * is broadcast (server only). NeoForge's {@code LivingDeathEvent} comes before the drops, so town loot (wave N2) could not be tagged.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityDeathMixin {
    @Inject(method = "die", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;broadcastEntityEvent(Lnet/minecraft/world/entity/Entity;B)V"))
    private void hearthholm$afterDeath(DamageSource source, CallbackInfo ci) {
        HhEvents.fireAfterDeath((LivingEntity) (Object) this, source);
    }
}
