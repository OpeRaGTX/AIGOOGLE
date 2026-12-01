package io.github.operagtx.hearthholm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Enderman;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Logs blocks picked up by an Enderman inside a settlement; Fabric API exposes no mob-grief block event.
 */
@Mixin(targets = "net.minecraft.world.entity.monster.Enderman$EndermanTakeBlockGoal")
public abstract class EndermanTakeBlockMixin {
    @Shadow @Final private Enderman enderman;

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z")
    )
    private boolean hearthholm$logEndermanTake(Level level, BlockPos pos, boolean movedByPiston, Operation<Boolean> original) {
        BlockState prev = level.getBlockState(pos);
        boolean removed = original.call(level, pos, movedByPiston);
        if (removed && level instanceof ServerLevel sl) {
            DamageHooks.onMobBreak(sl, pos, prev, enderman);
        }
        return removed;
    }
}
