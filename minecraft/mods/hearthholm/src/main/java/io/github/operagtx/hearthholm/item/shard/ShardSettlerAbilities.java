package io.github.operagtx.hearthholm.item.shard;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave G1.3 (owner's wish): settlers get every shard ability the player has, except the player-only tool tricks
 * (3x3 digging, tree felling: their job plans decide every block). Called once a second from the military tick.
 * <ul>
 *   <li>armour: night vision, path/snow speed, full-set fire resistance (fire/fall reduction and the ash wave already
 *   work for any living entity);</li>
 *   <li>sword: the heal on Ashborn hits (in {@link ShardSwordItem#postHurtEnemy}) and the dash: a settler with a shard
 *   sword dashes at its target when it is 3.5..9 blocks away, in sight, and the dash is off cooldown.</li>
 * </ul>
 */
public final class ShardSettlerAbilities {
    private static final Map<UUID, Long> DASH_COOLDOWN = new HashMap<>();
    /** Wave W2: a dual-wielding settler's second shard sword has its own dash. */
    private static final Map<UUID, Long> DASH_COOLDOWN_OFF = new HashMap<>();

    private ShardSettlerAbilities() {}

    public static void reset() {
        DASH_COOLDOWN.clear();
        DASH_COOLDOWN_OFF.clear();
    }

    /** W2: the off-hand shard sword's dash. */
    public static boolean isOffDashOnCooldown(SettlerEntity s) {
        return DASH_COOLDOWN_OFF.getOrDefault(s.getUUID(), 0L) > s.level().getGameTime();
    }

    public static boolean isDashOnCooldown(SettlerEntity s) {
        return DASH_COOLDOWN.getOrDefault(s.getUUID(), 0L) > s.level().getGameTime();
    }

    public static void tick(SettlerEntity s, ServerLevel sl) {
        if (!s.isAlive()) return;
        if (ShardGear.wearsAny(s)) ShardArmorAbilities.tickArmorBuffs(s);
        boolean main = s.getMainHandItem().is(ModItems.SHARD_SWORD);
        boolean off = s.getOffhandItem().is(ModItems.SHARD_SWORD) && io.github.operagtx.hearthholm.combat.DualWield.allowed(s);
        if (!main && !off) return;
        LivingEntity target = s.getTarget();
        if (target == null || !target.isAlive() || s.isPassenger() || !s.onGround() || s.isSleeping()) return;
        double d = s.distanceTo(target);
        if (d < Balance.SHARD_SETTLER_DASH_MIN_X10 / 10.0 || d > Balance.SHARD_SETTLER_DASH_MAX_X10 / 10.0) return;
        if (!s.hasLineOfSight(target)) return;
        long now = sl.getGameTime();
        Map<UUID, Long> cd = main && DASH_COOLDOWN.getOrDefault(s.getUUID(), 0L) <= now ? DASH_COOLDOWN
                : off && DASH_COOLDOWN_OFF.getOrDefault(s.getUUID(), 0L) <= now ? DASH_COOLDOWN_OFF : null;
        if (cd == null) return;
        cd.put(s.getUUID(), now + Balance.SHARD_SWORD_DASH_COOLDOWN_TICKS);
        if (cd == DASH_COOLDOWN_OFF) s.swingArm(net.minecraft.world.InteractionHand.OFF_HAND);
        s.getLookControl().setLookAt(target);
        ShardSwordItem.dash(s, target.position().subtract(s.position()));
    }
}
