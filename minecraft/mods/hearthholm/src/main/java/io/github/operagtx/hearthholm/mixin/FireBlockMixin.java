package io.github.operagtx.hearthholm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Records flammable blocks consumed by fire inside a settlement before FireBlock replaces or removes them;
 * Fabric API has no fire-burnout block event.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
    @WrapOperation(
            method = "checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;ILnet/minecraft/core/Direction;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z")
    )
    private boolean hearthholm$logBurnReplace(Level level, BlockPos pos, BlockState newState, Operation<Boolean> original) {
        BlockState prev = level.getBlockState(pos);
        boolean changed = original.call(level, pos, newState);
        if (changed && level instanceof ServerLevel sl) {
            DamageHooks.onFireBurn(sl, pos, prev);
        }
        return changed;
    }

    @WrapOperation(
            method = "checkBurnOut(Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;ILnet/minecraft/util/RandomSource;ILnet/minecraft/core/Direction;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z")
    )
    private boolean hearthholm$logBurnRemove(Level level, BlockPos pos, boolean movedByPiston, Operation<Boolean> original) {
        BlockState prev = level.getBlockState(pos);
        boolean removed = original.call(level, pos, movedByPiston);
        if (removed && level instanceof ServerLevel sl) {
            DamageHooks.onFireBurn(sl, pos, prev);
        }
        return removed;
    }
}
