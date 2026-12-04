package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.skills.PerkHooks;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Projectile.class)
abstract class SkillProjectileMixin {
    @Inject(method = "onHit", at = @At("TAIL"))
    private void hearthholm$blast(HitResult hit, CallbackInfo ci) {
        PerkHooks.blast((Projectile)(Object)this, hit);
    }
}
