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
        if (!attacker.level().isClientSide() && ShardGear.isAshborn(target)) {
            ShardToolAbilities.trySwordHeal(attacker);   // G1.3: settlers heal too
        }
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (hand == InteractionHand.OFF_HAND && !io.github.operagtx.hearthholm.combat.DualWield.allowedFor(player)) {
            return InteractionResult.PASS;   // W2: the off-hand dash comes with "Dual wielding"
        }
        ensureOwnDash(player, hand, stack);
        if (player.getCooldowns().isOnCooldown(stack)) {
            return InteractionResult.PASS;
        }
        dash(player, player.getLookAngle());
        player.getCooldowns().addCooldown(stack, Balance.SHARD_SWORD_DASH_COOLDOWN_TICKS);
        return InteractionResult.SUCCESS;
    }

    private static final net.minecraft.resources.Identifier DASH_A = io.github.operagtx.hearthholm.Hearthholm.id("shard_dash_a");
    private static final net.minecraft.resources.Identifier DASH_B = io.github.operagtx.hearthholm.Hearthholm.id("shard_dash_b");

    /**
     * W2: each shard sword gets its own cooldown group (a or b, never the one of the sword in the other hand), so two
     * swords dash separately and the hotbar shows each one's own cooldown.
     */
    static void ensureOwnDash(Player player, InteractionHand hand, ItemStack stack) {
        ItemStack other = player.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        net.minecraft.resources.Identifier mine = groupOf(stack);
        net.minecraft.resources.Identifier theirs = other.getItem() instanceof ShardSwordItem ? groupOf(other) : null;
        if (mine != null && !mine.equals(theirs)) return;
        net.minecraft.resources.Identifier pick = DASH_A.equals(theirs) ? DASH_B : DASH_A;
        stack.set(net.minecraft.core.component.DataComponents.USE_COOLDOWN, new net.minecraft.world.item.component.UseCooldown(
                Balance.SHARD_SWORD_DASH_COOLDOWN_TICKS / 20f, java.util.Optional.of(pick)));
    }

    private static net.minecraft.resources.@org.jetbrains.annotations.Nullable Identifier groupOf(ItemStack st) {
        var uc = st.get(net.minecraft.core.component.DataComponents.USE_COOLDOWN);
        return uc == null ? null : uc.cooldownGroup().orElse(null);
    }

    /** The forward dash along {@code dir} (horizontal part), for the player and for combat settlers (G1.3). */
    public static void dash(LivingEntity e, Vec3 dir) {
        Vec3 horiz = new Vec3(dir.x, 0.0, dir.z);
        if (horiz.lengthSqr() < 1.0e-4) {
            horiz = Vec3.directionFromRotation(0.0f, e.getYRot());
        }
        horiz = horiz.normalize();
        double impulse = Balance.SHARD_SWORD_DASH_IMPULSE_X100 / 100.0;
        e.setDeltaMovement(horiz.x * impulse, Math.max(0.28, e.getDeltaMovement().y + 0.25), horiz.z * impulse);
        e.needsSync = true;
        e.syncVelocity = true;
        e.fallDistance = 0.0f;
        if (e.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, e.getX(), e.getY() + 0.9, e.getZ(), 12, 0.35, 0.3, 0.35, 0.05);
            sl.playSound(null, e.blockPosition(), SoundEvents.WIND_CHARGE_BURST.value(), SoundSource.PLAYERS, 0.8f, 1.15f);
        }
    }
}
