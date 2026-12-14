package io.github.operagtx.hearthholm.platform;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.RiftLanternBlock;
import io.github.operagtx.hearthholm.combat.CombatTargeting;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.world.damage.DamageHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.monster.Enemy;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;

/**
 * Vanilla behaviour changes that were mixins on Fabric and have a NeoForge event: natural spawns near rift lanterns
 * and searchlights, logging of hostile explosions, shard armour / riposte damage scaling, and hostile mobs
 * switching from a stealthed or shooting settler to the frontline.
 */
public final class VanillaHooks {
    private VanillaHooks() {}

    public static void init(IEventBus game) {
        game.addListener(VanillaHooks::onSpawnCheck);
        game.addListener((ExplosionEvent.Detonate e) -> DamageHooks.onExplosion(e.getExplosion(), e.getAffectedBlocks()));
        // before HhEvents' "allow damage" handlers (normal priority), as the Fabric mixin ran at the head of hurtServer
        game.addListener(EventPriority.HIGH, VanillaHooks::onIncomingDamage);
        game.addListener(VanillaHooks::onChangeTarget);
    }

    /** Rift lanterns and searchlights (wave W1) keep hostile mobs from spawning naturally around them. */
    private static void onSpawnCheck(MobSpawnEvent.PositionCheck e) {
        Mob self = e.getEntity();
        if (e.getSpawnType() != EntitySpawnReason.NATURAL || !(self instanceof Enemy) || Hearthholm.RIFT_LANTERN_POI == null) return;
        if (!(e.getLevel() instanceof ServerLevel server)) return;
        if (io.github.operagtx.hearthholm.world.capital.CapitalGuard.protects(server, self.blockPosition())) {   // SPN3
            e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
            return;
        }
        PoiManager poi = server.getPoiManager();
        if (poi.getCountInRange(h -> h.value() == Hearthholm.RIFT_LANTERN_POI, self.blockPosition(), RiftLanternBlock.RADIUS, PoiManager.Occupancy.ANY) > 0
                || Hearthholm.SEARCHLIGHT_POI != null && poi.getCountInRange(h -> h.value() == Hearthholm.SEARCHLIGHT_POI, self.blockPosition(),
                io.github.operagtx.hearthholm.core.Balance.SEARCHLIGHT_SPAWN_RADIUS, PoiManager.Occupancy.ANY) > 0) {
            e.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    private static void onIncomingDamage(LivingIncomingDamageEvent e) {
        LivingEntity self = e.getEntity();
        if (self.level().isClientSide()) return;
        float a = io.github.operagtx.hearthholm.item.shard.ShardArmorAbilities.modifyIncomingDamage(self, e.getSource(), e.getAmount());
        a = io.github.operagtx.hearthholm.combat.BladeArts.modifyIncoming(self, e.getSource(), a);   // W3 riposte
        if (a != e.getAmount()) e.setAmount(a);
    }

    /** A hostile mob never targets a stealthed archer and prefers a frontline defender over a settler it was told to attack. */
    private static void onChangeTarget(LivingChangeTargetEvent e) {
        if (!(e.getEntity() instanceof Mob self) || !(self instanceof Enemy) || self instanceof SettlerEntity) return;
        LivingEntity target = e.getNewAboutToBeSetTarget();
        if (target == null) return;
        if (CombatTargeting.isStealthed(target)) { e.setNewAboutToBeSetTarget(null); return; }
        SettlerEntity frontline = CombatTargeting.findPriorityDefender(self, target);
        if (frontline != null) e.setNewAboutToBeSetTarget(frontline);
    }
}
