package io.github.operagtx.hearthholm.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.ai.goal.DoorInteractGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Logs wooden doors broken by zombies or other mobs running BreakDoorGoal inside a settlement;
 * Fabric API has no mob-grief door-break event.
 */
@Mixin(BreakDoorGoal.class)
public abstract class BreakDoorGoalMixin extends DoorInteractGoal {
    protected BreakDoorGoalMixin() {
        super(null);
    }

    @WrapOperation(
            method = "tick()V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;removeBlock(Lnet/minecraft/core/BlockPos;Z)Z")
    )
    private boolean hearthholm$logBreakDoor(Level level, BlockPos pos, boolean movedByPiston, Operation<Boolean> original) {
        BlockState prev = level.getBlockState(pos);
        boolean removed = original.call(level, pos, movedByPiston);
        if (removed && level instanceof ServerLevel sl) {
            DamageHooks.onMobBreak(sl, pos, prev, this.mob);
        }
        return removed;
    }
}
