package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.samurai.ShadowCloneEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave W8: the ninja gear. Works for whoever wears it - the player, a settler, a ninja raider - on a melee hit:
 * <ul>
 *   <li><b>Ninja mask</b> (head): the wearer steps behind the one it hits, facing straight at its back
 *   ({@link Balance#NINJA_MASK_COOLDOWN_TICKS});</li>
 *   <li><b>Ninja suit</b> (chest): two shadow clones appear beside the foe, fight it and draw its attacks
 *   ({@link Balance#NINJA_SUIT_COOLDOWN_TICKS}).</li>
 * </ul>
 */
public final class ShadowArts {
    private ShadowArts() {}

    public static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> REPAIR = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.ITEM, io.github.operagtx.hearthholm.Hearthholm.id("ninja_repair"));
    /** The ninja gear: light cloth over thin tamahagane plates. */
    public static final net.minecraft.world.item.equipment.ArmorMaterial ARMOR = new net.minecraft.world.item.equipment.ArmorMaterial(28,
            Map.of(net.minecraft.world.item.equipment.ArmorType.HELMET, 3, net.minecraft.world.item.equipment.ArmorType.CHESTPLATE, 7,
                    net.minecraft.world.item.equipment.ArmorType.LEGGINGS, 5, net.minecraft.world.item.equipment.ArmorType.BOOTS, 2),
            15, SoundEvents.ARMOR_EQUIP_LEATHER, 1.0f, 0.0f, REPAIR,
            net.minecraft.resources.ResourceKey.create(net.minecraft.world.item.equipment.EquipmentAssets.ROOT_ID, io.github.operagtx.hearthholm.Hearthholm.id("ninja")));

    private static final Map<UUID, Long> MASK_READY = new HashMap<>();
    private static final Map<UUID, Long> SUIT_READY = new HashMap<>();
    /** Test counters. */
    public static int steps, cloneCalls;

    public static void register() {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((victim, source, base, dealt, blocked) -> onHit(victim, source, dealt, blocked));
    }

    public static void reset() {
        MASK_READY.clear();
        SUIT_READY.clear();
        steps = cloneCalls = 0;
    }

    public static boolean wearsMask(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.HEAD).is(ModItems.NINJA_MASK);
    }

    public static boolean wearsSuit(LivingEntity e) {
        return e.getItemBySlot(EquipmentSlot.CHEST).is(ModItems.NINJA_SUIT);
    }

    private static void onHit(LivingEntity victim, DamageSource source, float dealt, boolean blocked) {
        if (blocked || dealt <= 0 || !(victim.level() instanceof ServerLevel sl)) return;
        Entity by = source.getEntity();
        if (!(by instanceof LivingEntity a) || a == victim || source.getDirectEntity() != a || !a.isAlive()) return;   // melee only
        if (victim instanceof ShadowCloneEntity) return;
        long now = sl.getGameTime();
        if (wearsMask(a) && MASK_READY.getOrDefault(a.getUUID(), 0L) <= now && stepBehind(sl, a, victim)) {
            MASK_READY.put(a.getUUID(), now + Balance.NINJA_MASK_COOLDOWN_TICKS);
        }
        if (wearsSuit(a) && SUIT_READY.getOrDefault(a.getUUID(), 0L) <= now && victim.isAlive()) {
            SUIT_READY.put(a.getUUID(), now + Balance.NINJA_SUIT_COOLDOWN_TICKS);
            callClones(sl, a, victim);
        }
    }

    /** Puts {@code a} right behind {@code v}, looking at its back. False when there is no room there. */
    public static boolean stepBehind(ServerLevel sl, LivingEntity a, LivingEntity v) {
        Vec3 back = Vec3.directionFromRotation(0f, v.getYRot()).scale(-1);
        double dist = v.getBbWidth() / 2 + a.getBbWidth() / 2 + 0.55;
        Vec3 spot = v.position().add(back.x * dist, 0, back.z * dist);
        AABB box = a.getBoundingBox().move(spot.subtract(a.position()));
        if (!sl.noCollision(a, box)) {
            spot = spot.add(0, 1, 0);
            if (!sl.noCollision(a, box.move(0, 1, 0))) return false;
        }
        Vec3 aim = new Vec3(v.getX(), v.getY() + v.getBbHeight() * 0.62, v.getZ());
        Vec3 eye = spot.add(0, a.getEyeHeight(), 0);
        Vec3 d = aim.subtract(eye);
        float yaw = (float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f;
        float pitch = (float) -(Mth.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)) * Mth.RAD_TO_DEG);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, a.getX(), a.getY() + 1, a.getZ(), 12, 0.3, 0.5, 0.3, 0.02);
        if (a instanceof ServerPlayer p) {
            p.teleportTo(sl, spot.x, spot.y, spot.z, java.util.Set.of(), yaw, pitch, true);
        } else {
            a.snapTo(spot.x, spot.y, spot.z, yaw, pitch);
            a.setYHeadRot(yaw);
            a.setYBodyRot(yaw);
            a.setDeltaMovement(Vec3.ZERO);
        }
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, spot.x, spot.y + 1, spot.z, 12, 0.3, 0.5, 0.3, 0.02);
        sl.playSound(null, a.blockPosition(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 0.8f, 1.5f);
        steps++;
        return true;
    }

    /** Two shadow clones beside the foe; a mob foe turns on the first of them. */
    public static void callClones(ServerLevel sl, LivingEntity a, LivingEntity v) {
        Vec3 line = v.position().subtract(a.position());
        Vec3 side = new Vec3(-line.z, 0, line.x);
        side = side.lengthSqr() < 1.0e-4 ? new Vec3(1, 0, 0) : side.normalize();
        ShadowCloneEntity first = null;
        for (int i = 0; i < 2; i++) {
            Vec3 p = v.position().add(side.scale(i == 0 ? 1.6 : -1.6));
            ShadowCloneEntity c = ModEntities.SHADOW_CLONE.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (c == null) continue;
            c.snapTo(p.x, v.getY(), p.z, a.getYRot(), 0f);
            if (!sl.noCollision(c, c.getBoundingBox())) c.snapTo(a.getX(), a.getY(), a.getZ(), a.getYRot(), 0f);
            c.setup(a, v);
            sl.addFreshEntity(c);
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, c.getX(), c.getY() + 1, c.getZ(), 14, 0.3, 0.6, 0.3, 0.03);
            if (first == null) first = c;
        }
        if (first != null && v instanceof Mob m) m.setTarget(first);
        sl.playSound(null, v.blockPosition(), SoundEvents.ILLUSIONER_MIRROR_MOVE, SoundSource.PLAYERS, 1f, 1.2f);
        cloneCalls++;
    }

    /** Test hook: both gear pieces are ready for {@code e}. */
    public static void ready(LivingEntity e) {
        MASK_READY.remove(e.getUUID());
        SUIT_READY.remove(e.getUUID());
    }
}
