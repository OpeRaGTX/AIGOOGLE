package io.github.operagtx.hearthholm.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Treats closed fence gates as closed wooden doors during path calculation.
 *
 * In vanilla Minecraft, closed fence gates are classified as PathType.FENCE with a malus
 * of -1.0F (impassable), preventing NPCs capable of opening doors from ever calculating
 * a path through them. By returning PathType.DOOR_WOOD_CLOSED:
 * 1. Mobs with canOpenDoors() (like SettlerEntity) convert it to PathType.WALKABLE_DOOR
 *    with malus 0.0F, generating seamless paths through fence gates.
 * 2. Mobs without canOpenDoors() (like livestock animals) retain the impassable malus
 *    of DOOR_WOOD_CLOSED (-1.0F), preventing animals from escaping pens.
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin {
    @Inject(method = "getPathTypeFromState", at = @At("HEAD"), cancellable = true)
    private static void hearthholm$fenceGateAsDoor(BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof FenceGateBlock && state.hasProperty(FenceGateBlock.OPEN) && !state.getValue(FenceGateBlock.OPEN)) {
            cir.setReturnValue(PathType.DOOR_WOOD_CLOSED);
        }
    }
}
