package io.github.operagtx.hearthholm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Logs blocks broken directly by a Wither boss in customServerAiStep;
 * Fabric API has no mob-grief block destruction event.
 */
@Mixin(WitherBoss.class)
public abstract class WitherBossMixin {
    @WrapOperation(
            method = "customServerAiStep(Lnet/minecraft/server/level/ServerLevel;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;destroyBlock(Lnet/minecraft/core/BlockPos;ZLnet/minecraft/world/entity/Entity;)Z")
    )
    private boolean hearthholm$logWitherBreak(ServerLevel level, BlockPos pos, boolean dropBlock, Entity entity, Operation<Boolean> original) {
        BlockState prev = level.getBlockState(pos);
        boolean destroyed = original.call(level, pos, dropBlock, entity);
        if (destroyed) {
            DamageHooks.onMobBreak(level, pos, prev, entity);
        }
        return destroyed;
    }
}
