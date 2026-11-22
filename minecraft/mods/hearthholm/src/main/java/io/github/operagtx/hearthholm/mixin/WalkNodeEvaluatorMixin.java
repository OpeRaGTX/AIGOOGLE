package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Lets Hearthholm settlers (and ONLY settlers) plan paths through closed wooden fence gates.
 *
 * <p>Injecting into the instance method {@link WalkNodeEvaluator#getPathType} instead of the static
 * {@code getPathTypeFromState} avoids polluting the global {@code PathTypeCache} and guarantees:
 * <ol>
 *   <li>Livestock, zombies, vindicators, and vanilla villagers keep 100% vanilla {@link PathType#FENCE}
 *       behavior (animals stay inside pens, hostile mobs never treat gates as doors).</li>
 *   <li>Air blocks above closed fence gates still evaluate against vanilla {@link PathType#FENCE},
 *       so no entity tries to climb on top of a closed gate.</li>
 *   <li>Settlers convert {@link PathType#DOOR_WOOD_CLOSED} into {@link PathType#WALKABLE_DOOR}
 *       and open/close gates cleanly via {@code OpenFenceGateGoal}.</li>
 * </ol>
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin extends NodeEvaluator {
    @Unique
    private final BlockPos.MutableBlockPos hearthholm$gateCheckPos = new BlockPos.MutableBlockPos();

    @Inject(method = "getPathType", at = @At("HEAD"), cancellable = true)
    private void hearthholm$settlerFenceGateAsDoor(
            PathfindingContext context,
            int x,
            int y,
            int z,
            CallbackInfoReturnable<PathType> cir
    ) {
        BlockState state = context.getBlockState(this.hearthholm$gateCheckPos.set(x, y, z));
        if (state.getBlock() instanceof PalisadeGateBlock
                && state.hasProperty(DoorBlock.OPEN)
                && !state.getValue(DoorBlock.OPEN)) {
            // Settlers walk cleanly through palisade gates; zombies, raiders and animals stay strictly blocked
            cir.setReturnValue(this.mob instanceof SettlerEntity
                    ? PathType.DOOR_WOOD_CLOSED
                    : PathType.DOOR_IRON_CLOSED);
            return;
        }
        if (!(this.mob instanceof SettlerEntity)) return;
        if (state.getBlock() instanceof FenceGateBlock
                && state.hasProperty(FenceGateBlock.OPEN)
                && !state.getValue(FenceGateBlock.OPEN)) {
            cir.setReturnValue(PathType.DOOR_WOOD_CLOSED);
        }
    }
}
