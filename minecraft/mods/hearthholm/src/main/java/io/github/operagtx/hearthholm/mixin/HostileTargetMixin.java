package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.combat.CombatTargeting;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Enforces shooter stealth and frontline-first priority across all hostile {@link Enemy} mobs
 * (vanilla zombies/skeletons/creepers, illagers, Ashborn raiders, etc.).
 */
@Mixin(Mob.class)
public abstract class HostileTargetMixin {
    @Inject(method = "canAttack(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void hearthholm$ignoreStealthedArcher(LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        if (((Object) this) instanceof Enemy && !(((Object) this) instanceof SettlerEntity)
                && CombatTargeting.isStealthed(target)) {
            cir.setReturnValue(false);
        }
    }

    @ModifyVariable(method = "setTarget(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("HEAD"), argsOnly = true)
    private @Nullable LivingEntity hearthholm$redirectFromArcher(@Nullable LivingEntity target) {
        if (!(((Object) this) instanceof Enemy) || ((Object) this) instanceof SettlerEntity || target == null) {
            return target;
        }
        if (CombatTargeting.isStealthed(target)) return null;
        SettlerEntity frontline = CombatTargeting.findPriorityDefender((Mob) (Object) this, target);
        return frontline != null ? frontline : target;
    }

    @Inject(method = "serverAiStep()V", at = @At("HEAD"))
    private void hearthholm$dropStealthedOrSwitchToFrontline(CallbackInfo ci) {
        if (!(((Object) this) instanceof Enemy) || ((Object) this) instanceof SettlerEntity) return;
        Mob self = (Mob) (Object) this;
        LivingEntity cur = self.getTarget();
        if (cur == null) return;
        if (CombatTargeting.isStealthed(cur)) {
            self.setTarget(null);
            return;
        }
        if ((self.tickCount & 7) == 0 && cur instanceof SettlerEntity s && Professions.isShooter(s.professionId())) {
            SettlerEntity frontline = CombatTargeting.findPriorityDefender(self, s);
            if (frontline != null) self.setTarget(frontline);
        }
    }
}
