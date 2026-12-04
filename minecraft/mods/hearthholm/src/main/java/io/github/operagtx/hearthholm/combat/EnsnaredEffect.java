package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;

/**
 * R6: caught in an iron trap. No speed, no jump, no blow (attack damage x0); every tick the mob loses its target and
 * stops, so it cannot even turn on whoever hits it - the guard finishes it off in peace.
 */
public class EnsnaredEffect extends MobEffect {
    public EnsnaredEffect() {
        super(MobEffectCategory.HARMFUL, 0x5d5f66);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, Hearthholm.id("ensnared_speed"), -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        addAttributeModifier(Attributes.ATTACK_DAMAGE, Hearthholm.id("ensnared_attack"), -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        addAttributeModifier(Attributes.JUMP_STRENGTH, Hearthholm.id("ensnared_jump"), -1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        addAttributeModifier(Attributes.KNOCKBACK_RESISTANCE, Hearthholm.id("ensnared_knockback"), 1.0, AttributeModifier.Operation.ADD_VALUE);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int tickCount, int amplification) {
        return true;
    }

    @Override
    public boolean applyEffectTick(ServerLevel level, LivingEntity entity, int amplification) {
        if (entity instanceof Mob m) {
            m.setTarget(null);
            m.getNavigation().stop();
            m.setAggressive(false);
            if (m instanceof Creeper c) c.setSwellDir(-1);
        }
        entity.setSprinting(false);
        entity.setDeltaMovement(0, Math.min(0, entity.getDeltaMovement().y), 0);
        return true;
    }
}
