package io.github.operagtx.hearthholm.combat;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/**
 * Wave T1: hostile mobs named with a name tag are treated as peaceful farm/display mobs by settlement
 * fighters until they actually hurt any {@link SettlerEntity}. Mod enemies, raid members and rift
 * spawns are excluded from this protection.
 */
public final class NamedMobs {
    public static final String PROVOKED_TAG = "hearthholm_provoked";
    public static final String RIFT_MOB_TAG = "hearthholm_rift_mob";

    private NamedMobs() {}

    public static void init() {
        ServerLivingEntityEvents.ALLOW_DAMAGE.register(NamedMobs::allowDamage);
    }

    /** True when {@code entity} is a named non-mod mob that has not attacked any settler and is not part of a raid or rift. */
    public static boolean isPeaceful(@Nullable LivingEntity entity) {
        if (!(entity instanceof Mob mob) || !mob.hasCustomName()) return false;
        String ns = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).getNamespace();
        if (Hearthholm.MOD_ID.equals(ns)) return false;
        var tags = mob.entityTags();
        if (tags.contains(PROVOKED_TAG) || tags.contains(RIFT_MOB_TAG)) return false;
        if (mob.level() instanceof ServerLevel sl) {
            UUID id = mob.getUUID();
            for (Settlement s : SettlementManager.get(sl.getServer()).all()) {
                if (s.raid.raiders.contains(id) || s.rift.mobs.contains(id)) return false;
            }
        }
        return true;
    }

    /** Resolves the attacking living entity (direct melee attacker or projectile owner). */
    public static @Nullable LivingEntity livingAttacker(DamageSource source) {
        if (source.getEntity() instanceof LivingEntity le) return le;
        if (source.getDirectEntity() instanceof Projectile p && p.getOwner() instanceof LivingEntity owner) return owner;
        return null;
    }

    /** Marks a peaceful named mob as provoked when it hurts a settler (hitting a player does not provoke). */
    public static void provokeFrom(DamageSource source) {
        LivingEntity attacker = livingAttacker(source);
        if (attacker instanceof Mob mob && !(attacker instanceof Player) && isPeaceful(mob)) {
            mob.addTag(PROVOKED_TAG);
        }
    }

    /** Blocks all direct, AoE, ram, sweep and stray-projectile damage from settlers to peaceful named mobs. */
    public static boolean allowDamage(LivingEntity victim, DamageSource source, float amount) {
        Entity attacker = source.getEntity();
        if (attacker == null && source.getDirectEntity() instanceof Projectile p) attacker = p.getOwner();
        if ((attacker instanceof SettlerEntity || attacker instanceof io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity || attacker instanceof io.github.operagtx.hearthholm.entity.golem.TownGolemEntity) && isPeaceful(victim)) return false;
        return true;
    }

    /** Clears a fighter's target if it points to a currently peaceful named mob (e.g. pre-T1 saves or freshly tagged). */
    public static boolean clearIfPeaceful(SettlerEntity settler) {
        LivingEntity target = settler.getTarget();
        if (target != null && isPeaceful(target)) {
            settler.setTarget(null);
            return true;
        }
        return false;
    }
}
