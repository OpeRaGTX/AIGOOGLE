package io.github.operagtx.hearthholm.skills;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.world.effect.*;
import net.minecraft.world.entity.ai.attributes.*;
public final class RalliedEffect extends MobEffect {
    public RalliedEffect() {
        super(MobEffectCategory.BENEFICIAL, 0xdcb655);
        addAttributeModifier(Attributes.ATTACK_DAMAGE, Hearthholm.id("rallied"), Balance.BANNER_PERCENT / 100d,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    }
}
