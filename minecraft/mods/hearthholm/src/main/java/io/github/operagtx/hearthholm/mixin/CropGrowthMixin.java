package io.github.operagtx.hearthholm.mixin;

import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Wave N7: scales seasonal plant growth speed in the Overworld (Spring 125%, Summer 100%, Autumn 70%, Winter 0% / 50% sheltered). */
@Mixin({CropBlock.class, StemBlock.class, SweetBerryBushBlock.class, SaplingBlock.class})
public abstract class CropGrowthMixin {
    @Inject(method = "randomTick", at = @At("HEAD"), cancellable = true)
    private void hearthholm$seasonPre(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (Seasons.IN_EXTRA_TICK.get()) return;
        int pct = Seasons.cropGrowthPercent(level, pos);
        if (pct <= 0 || (pct < 100 && random.nextInt(100) >= pct)) {
            ci.cancel();
        }
    }

    @Inject(method = "randomTick", at = @At("TAIL"))
    private void hearthholm$seasonPost(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (Seasons.IN_EXTRA_TICK.get()) return;
        int pct = Seasons.cropGrowthPercent(level, pos);
        if (pct > 100 && random.nextInt(100) < (pct - 100)) {
            BlockState current = level.getBlockState(pos);
            if (current.getBlock() == (Object) this) {
                Seasons.IN_EXTRA_TICK.set(true);
                try {
                    current.randomTick(level, pos, random);
                } finally {
                    Seasons.IN_EXTRA_TICK.set(false);
                }
            }
        }
    }
}
