package io.github.operagtx.hearthholm.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Wave W2: the off-hand blow runs the vanilla attack with its own charge, so the main hand's charge is saved and restored. */
@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    @Accessor("attackStrengthTicker")
    int hearthholm$attackStrengthTicker();

    @Accessor("attackStrengthTicker")
    void hearthholm$setAttackStrengthTicker(int ticks);
}
