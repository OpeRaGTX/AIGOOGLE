package io.github.operagtx.hearthholm.item.shard;

import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Shard Sword:
 * - +50% damage against Ashborn (applies for both players and settlers).
 * - Hitting an Ashborn heals a player holder by 2 HP (1 s cooldown).
 * - Right-click triggers a forward impulse dash (~6 blocks, 20 s cooldown with item cooldown overlay).
 */
public class ShardSwordItem extends ShardGearItem {
    public ShardSwordItem(Properties properties) {
        super(properties, "item.hearthholm.shard_sword.desc");
    }

    @Override
    public float getAttackDamageBonus(Entity target, float baseDamage, DamageSource source) {
        if (ShardGear.isAshborn(target)) {
            return baseDamage * Balance.SHARD_SWORD_ASHBORN_BONUS_PERCENT / 100.0f;
        }
        return 0.0f;
    }

    @Override
    public void postHurtEnemy(ItemStack stack, LivingEntity target, LivingEntity attacker) {
        super.postHurtEnemy(stack, target, attacker);
        if (attacker instanceof ServerPlayer sp && ShardGear.isAshborn(target)) {
            ShardToolAbilities.trySwordHeal(sp);
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.PASS;
        }
        Vec3 look = player.getLookAngle();
        Vec3 horiz = new Vec3(look.x, 0.0, look.z);
        if (horiz.lengthSqr() < 1.0e-4) {
            horiz = Vec3.directionFromRotation(0.0f, player.getYRot());
        }
        horiz = horiz.normalize();
        double impulse = Balance.SHARD_SWORD_DASH_IMPULSE_X100 / 100.0;
        player.setDeltaMovement(horiz.x * impulse, Math.max(0.28, player.getDeltaMovement().y + 0.25), horiz.z * impulse);
        player.syncVelocity = true;
        player.needsSync = true;
        player.fallDistance = 0.0f;
        player.getCooldowns().addCooldown(stack, Balance.SHARD_SWORD_DASH_COOLDOWN_TICKS);
        if (level instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, player.getX(), player.getY() + 0.9, player.getZ(), 12, 0.35, 0.3, 0.35, 0.05);
            sl.playSound(null, player.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.8f, 1.15f);
        }
        return InteractionResult.SUCCESS;
    }
}
