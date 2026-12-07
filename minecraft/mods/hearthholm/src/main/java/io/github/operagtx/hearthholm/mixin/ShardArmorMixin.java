package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.item.shard.ShardArmorAbilities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Scales incoming fire/lava damage (-40% with shard chestplate) and fall damage (-50% with shard boots).
 */
@Mixin(LivingEntity.class)
public abstract class ShardArmorMixin {
    @Unique
    private static final ThreadLocal<DamageSource> HEARTHHOLM$DAMAGE_SOURCE = new ThreadLocal<>();

    @Inject(method = "hurtServer", at = @At("HEAD"), order = 900)
    private void hearthholm$captureDamageSource(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        HEARTHHOLM$DAMAGE_SOURCE.set(source);
    }

    @ModifyVariable(method = "hurtServer", at = @At("HEAD"), argsOnly = true, order = 1100)
    private float hearthholm$scaleShardArmorDamage(float amount) {
        DamageSource source = HEARTHHOLM$DAMAGE_SOURCE.get();
        HEARTHHOLM$DAMAGE_SOURCE.remove();
        if (source == null) return amount;
        float a = ShardArmorAbilities.modifyIncomingDamage((LivingEntity) (Object) this, source, amount);
        return io.github.operagtx.hearthholm.combat.BladeArts.modifyIncoming((LivingEntity) (Object) this, source, a);   // W3 riposte
    }

    @Inject(method = "hurtServer", at = @At("RETURN"))
    private void hearthholm$clearDamageSource(ServerLevel level, DamageSource source, float amount, CallbackInfoReturnable<Boolean> cir) {
        HEARTHHOLM$DAMAGE_SOURCE.remove();
    }
}
