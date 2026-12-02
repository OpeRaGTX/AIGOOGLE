package io.github.operagtx.hearthholm.item.shard;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Server-side armor abilities for Wave G1 shard armor:
 * - Helmet: Night Vision underground (Y < 50 and sky light == 0), refreshed smoothly every 100 ticks for 220 ticks.
 * - Chestplate: -40% incoming fire & lava damage.
 * - Leggings: +10% movement speed on dirt_path, snow, and snow blocks.
 * - Boots: -50% incoming fall damage.
 * - Full set ("Ash Resilience"): permanent Fire Resistance + Ash Wave below 30% HP (60 s cooldown).
 */
public final class ShardArmorAbilities {
    private ShardArmorAbilities() {}

    public static final Identifier LEGGINGS_SPEED_ID = Hearthholm.id("shard_leggings_speed");
    private static final Map<UUID, Long> ASH_WAVE_COOLDOWN = new HashMap<>();

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(ShardArmorAbilities::tickPlayers);
        ServerLivingEntityEvents.AFTER_DAMAGE.register(ShardArmorAbilities::onAfterDamage);
    }

    public static void reset() {
        ASH_WAVE_COOLDOWN.clear();
    }

    public static boolean isAshWaveOnCooldown(LivingEntity entity) {
        return ASH_WAVE_COOLDOWN.getOrDefault(entity.getUUID(), 0L) > entity.level().getGameTime();
    }

    public static float modifyIncomingDamage(LivingEntity entity, DamageSource source, float amount) {
        if (amount <= 0.0f) return amount;
        if (source.is(DamageTypeTags.IS_FIRE) && entity.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.SHARD_CHESTPLATE)) {
            amount *= (100 - Balance.SHARD_CHEST_FIRE_REDUCTION_PERCENT) / 100.0f;
        }
        if (source.is(DamageTypeTags.IS_FALL) && entity.getItemBySlot(EquipmentSlot.FEET).is(ModItems.SHARD_BOOTS)) {
            amount *= (100 - Balance.SHARD_BOOTS_FALL_REDUCTION_PERCENT) / 100.0f;
        }
        return amount;
    }

    private static void tickPlayers(MinecraftServer server) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            tickArmorBuffs(sp);
        }
    }

    public static void tickArmorBuffs(LivingEntity sp) {   // players every tick, combat settlers once a second (G1.3)
        if (!sp.isAlive() || !(sp.level() instanceof ServerLevel sl)) return;

        // Helmet: Night Vision underground (Y < 50 and sky light == 0)
        if (sp.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.SHARD_HELMET)) {
            BlockPos eyePos = BlockPos.containing(sp.getEyePosition());
            if (sp.getBlockY() < Balance.SHARD_HELMET_NV_MAX_Y && sl.getBrightness(LightLayer.SKY, eyePos) == 0) {
                refreshEffect(sp, MobEffects.NIGHT_VISION, Balance.SHARD_HELMET_NV_DURATION_TICKS, Balance.SHARD_HELMET_NV_INTERVAL_TICKS);
            }
        }

        // Leggings: +10% movement speed on dirt_path, snow, and snow blocks
        AttributeInstance speedAttr = sp.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speedAttr != null) {
            boolean fast = sp.getItemBySlot(EquipmentSlot.LEGS).is(ModItems.SHARD_LEGGINGS)
                    && (isSpeedSurface(sl.getBlockState(sp.blockPosition()))
                    || isSpeedSurface(sl.getBlockState(sp.getBlockPosBelowThatAffectsMyMovement())));
            boolean hasMod = speedAttr.hasModifier(LEGGINGS_SPEED_ID);
            if (fast && !hasMod) {
                speedAttr.addTransientModifier(new AttributeModifier(
                        LEGGINGS_SPEED_ID,
                        Balance.SHARD_LEGGINGS_SPEED_PERCENT / 100.0,
                        AttributeModifier.Operation.ADD_MULTIPLIED_BASE
                ));
            } else if (!fast && hasMod) {
                speedAttr.removeModifier(LEGGINGS_SPEED_ID);
            }
        }

        // Full set: permanent Fire Resistance
        if (ShardGear.hasFullSet(sp)) {
            refreshEffect(sp, MobEffects.FIRE_RESISTANCE, Balance.SHARD_HELMET_NV_DURATION_TICKS, Balance.SHARD_HELMET_NV_INTERVAL_TICKS);
        }
    }

    private static void refreshEffect(LivingEntity entity, Holder<MobEffect> effect, int durationTicks, int intervalTicks) {
        MobEffectInstance cur = entity.getEffect(effect);
        if (cur == null || cur.getDuration() <= durationTicks - intervalTicks) {
            entity.addEffect(new MobEffectInstance(effect, durationTicks, 0, true, false, true));
        }
    }

    private static boolean isSpeedSurface(BlockState state) {
        return state.is(Blocks.DIRT_PATH)
                || state.is(Blocks.SNOW)
                || state.is(Blocks.SNOW_BLOCK)
                || state.is(Blocks.POWDER_SNOW);
    }

    private static void onAfterDamage(LivingEntity entity, DamageSource source, float baseDamageTaken, float damageTaken, boolean blocked) {
        if (!entity.isAlive() || !(entity.level() instanceof ServerLevel sl) || !ShardGear.hasFullSet(entity)) {
            return;
        }
        float threshold = entity.getMaxHealth() * Balance.SHARD_FULL_SET_WAVE_HP_PERCENT / 100.0f;
        if (entity.getHealth() <= 0.0f || entity.getHealth() >= threshold) {
            return;
        }
        long now = sl.getGameTime();
        if (ASH_WAVE_COOLDOWN.getOrDefault(entity.getUUID(), 0L) > now) {
            return;
        }
        ASH_WAVE_COOLDOWN.put(entity.getUUID(), now + Balance.SHARD_FULL_SET_WAVE_COOLDOWN_TICKS);

        double r = Balance.SHARD_FULL_SET_WAVE_RADIUS;
        DamageSource waveDmg = entity instanceof Player p ? sl.damageSources().playerAttack(p) : sl.damageSources().mobAttack(entity);
        for (LivingEntity other : sl.getEntitiesOfClass(LivingEntity.class, entity.getBoundingBox().inflate(r),
                e -> e != entity && e.isAlive() && (e instanceof Enemy || ShardGear.isAshborn(e))
                        && !(entity instanceof io.github.operagtx.hearthholm.entity.SettlerEntity && io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(e)))) {
            if (other.distanceToSqr(entity) > r * r) continue;
            Vec3 away = other.position().subtract(entity.position());
            Vec3 horiz = new Vec3(away.x, 0.0, away.z);
            if (horiz.lengthSqr() < 1.0e-4) {
                horiz = new Vec3(1.0, 0.0, 0.0);
            }
            horiz = horiz.normalize();
            other.push(horiz.x * 1.25, 0.35, horiz.z * 1.25);
            other.syncVelocity = true;
            other.needsSync = true;
            if (ShardGear.isAshborn(other)) {
                other.hurtServer(sl, waveDmg, Balance.SHARD_FULL_SET_WAVE_DAMAGE);
            }
        }
        sl.sendParticles(ParticleTypes.FLAME, entity.getX(), entity.getY() + 1.0, entity.getZ(), 24, 1.4, 0.35, 1.4, 0.08);
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, entity.getX(), entity.getY() + 1.0, entity.getZ(), 16, 1.4, 0.35, 1.4, 0.08);
        sl.playSound(null, entity.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 0.85f, 1.25f);
    }
}
