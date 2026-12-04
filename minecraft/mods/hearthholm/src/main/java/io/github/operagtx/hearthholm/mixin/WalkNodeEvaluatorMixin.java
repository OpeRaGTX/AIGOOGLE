package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.block.PalisadeBlock;
import io.github.operagtx.hearthholm.block.PalisadeGateBlock;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Enforces accurate pathfinding types for Hearthholm defensive barriers and T1 closed territory cells:
 * <ol>
 *   <li>{@link PalisadeBlock}: treated as {@link PathType#FENCE} for ALL mobs (settlers, hostiles,
 *       animals) because its 1.5-block tall collision shape is not a standard 16px full cube and
 *       would otherwise evaluate as walkable {@code PathType.OPEN}.</li>
 *   <li>{@link PalisadeGateBlock}: treated as {@link PathType#DOOR_WOOD_CLOSED} for Hearthholm
 *       {@link SettlerEntity} only (settlers route cleanly through gates and open them), while
 *       zombies, raiders, and animals get {@link PathType#DOOR_IRON_CLOSED} (strictly blocked).</li>
 *   <li>Vanilla {@code FenceGateBlock} is intentionally left 100% vanilla ({@link PathType#FENCE})
 *       so no NPC ever opens animal pen gates or lets livestock escape.</li>
 *   <li>Wave T1 {@link TerritoryMask}: cells painted closed on the territory map return {@link PathType#BLOCKED}
 *       for settlers unless one of the spec exceptions applies (combat target, already inside, player build).</li>
 * </ol>
 */
@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin extends NodeEvaluator {
    @Unique
    private final BlockPos.MutableBlockPos hearthholm$gateCheckPos = new BlockPos.MutableBlockPos();
    @Unique
    private @Nullable Settlement hearthholm$settlement;
    @Unique
    private boolean hearthholm$blockClosed;

    @Inject(method = "prepare(Lnet/minecraft/world/level/PathNavigationRegion;Lnet/minecraft/world/entity/Mob;)V", at = @At("TAIL"))
    private void hearthholm$prepareTerritory(PathNavigationRegion level, Mob entity, CallbackInfo ci) {
        this.hearthholm$settlement = null;
        this.hearthholm$blockClosed = false;
        SettlerEntity settler = entity instanceof SettlerEntity se ? se
                : (entity.getFirstPassenger() instanceof SettlerEntity rider ? rider : null);
        if (settler != null) {
            Settlement st = settler.settlement();
            if (st != null && !st.closedZone.isEmpty() && !TerritoryMask.mayEnterClosed(settler, st)) {
                this.hearthholm$settlement = st;
                this.hearthholm$blockClosed = true;
            }
        }
    }

    @Inject(method = "done()V", at = @At("HEAD"))
    private void hearthholm$doneTerritory(CallbackInfo ci) {
        this.hearthholm$settlement = null;
        this.hearthholm$blockClosed = false;
    }

    @Inject(method = "getPathType", at = @At("HEAD"), cancellable = true)
    private void hearthholm$barrierPathTypes(
            PathfindingContext context,
            int x,
            int y,
            int z,
            CallbackInfoReturnable<PathType> cir
    ) {
        if (this.hearthholm$blockClosed && TerritoryMask.closed(this.hearthholm$settlement, x, z)) {
            cir.setReturnValue(PathType.BLOCKED);
            return;
        }
        BlockState state = context.getBlockState(this.hearthholm$gateCheckPos.set(x, y, z));
        if (mob instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity dog && (state.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock || dog.inPen(x,y,z) && !dog.inPen(dog.getBlockX(),dog.getBlockY(),dog.getBlockZ()))) { cir.setReturnValue(PathType.BLOCKED); return; }   // R7: the dog never enters a pen, but may walk out of one
        if (state.getBlock() instanceof PalisadeBlock) {
            // Solid 1.5-block-tall wall: prevents every mob/settler from pathing through or climbing onto palisades
            cir.setReturnValue(PathType.FENCE);
            return;
        }
        if (state.getBlock() instanceof PalisadeGateBlock
                && state.hasProperty(DoorBlock.OPEN)
                && !state.getValue(DoorBlock.OPEN)) {
            // Settlers walk cleanly through palisade gates; zombies, raiders and animals stay strictly blocked
            cir.setReturnValue(this.mob instanceof SettlerEntity || mob instanceof io.github.operagtx.hearthholm.skills.ShepherdDogEntity
                    ? PathType.DOOR_WOOD_CLOSED
                    : PathType.DOOR_IRON_CLOSED);
        }
    }
}
