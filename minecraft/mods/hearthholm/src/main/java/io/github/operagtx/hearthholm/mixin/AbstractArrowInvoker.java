package io.github.operagtx.hearthholm.mixin;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Wave W3: the chain bolt pierces several foes (vanilla sets the pierce level only from the Piercing enchantment). */
@Mixin(AbstractArrow.class)
public interface AbstractArrowInvoker {
    @Invoker("setPierceLevel")
    void hearthholm$setPierceLevel(byte level);
}
