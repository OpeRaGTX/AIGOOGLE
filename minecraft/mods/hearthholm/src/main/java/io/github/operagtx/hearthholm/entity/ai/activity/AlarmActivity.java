package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.threat.Defense;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * Alarm: civilians shelter by their bed (or in the town hall) and stay there; guards and warriors gather
 * at the nearest alarm bell. While a rift is open, combat settlers go and hack at its core instead.
 * Combat goals still pre-empt this whenever an enemy is in sight.
 */
public final class AlarmActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private Task mountTask;
    private int recheck;
    private int mountCooldown;
    private Task lootTask;
    private int lootCheck;

    public AlarmActivity(SettlerEntity s) { this.s = s; }

    private boolean riftDuty(Settlement st) {
        return s.isCombatant() && st.rift.open();
    }

    @Override
    public boolean wants() {
        Settlement st = s.settlement();
        return st != null && !s.isLeaving() && s.hasArrived() && !s.isWoundedRecovering() && (st.alarm || riftDuty(st));
    }

    @Override
    public void start() {
        walk = null;
        mountTask = null;
        recheck = 0;
        mountCooldown = 0;
        lootTask = null;
        lootCheck = 0;
        if (s.isSleeping()) s.stopSleeping();
    }

    /** Where this settler should be right now. */
    public static BlockPos post(SettlerEntity s, Settlement st) {
        if (s.isCombatant()) return st.rift.open() && !st.alarm ? st.rift.core : Defense.rallyPoint(st, s.blockPosition());
        return s.bed() != null ? s.bed() : st.center;
    }

    @Override
    public boolean tick() {
        Settlement st = s.settlement();
        if (st == null || !(st.alarm || riftDuty(st))) return false;
        if (s.skillState.treat(s, true)) return true;
        // Cavalryman mounts a nearby saddled horse right before rallying to a raid/alarm!
        if (mountCooldown > 0) mountCooldown--;
        if (mountTask != null) {
            Task.Status ms = mountTask.tick(s);
            if (ms == Task.Status.RUNNING) return true;
            mountTask.stop(s);
            mountTask = null;
            if (ms == Task.Status.FAILED) mountCooldown = 120;
        } else if (mountCooldown == 0 && !s.isPassenger() && s.getTarget() == null
                && s.professionId().equals(io.github.operagtx.hearthholm.core.Professions.CAVALRYMAN_ID)) {
            if (s.tetheredHorseId() != null && s.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                if (sl.getEntity(s.tetheredHorseId()) instanceof net.minecraft.world.entity.animal.equine.Horse owned
                        && owned.isAlive() && !owned.isVehicle()) {
                    if (walk != null) { walk.stop(s); walk = null; }
                    mountTask = new io.github.operagtx.hearthholm.combat.Cavalry.MountHorseTask(owned, true);
                    return true;
                }
                s.clearTetheredHorse();
            }
            var horse = io.github.operagtx.hearthholm.combat.Cavalry.findSaddledHorse(s, st, 24);
            if (horse != null) {
                if (walk != null) { walk.stop(s); walk = null; }
                mountTask = new io.github.operagtx.hearthholm.combat.Cavalry.MountHorseTask(horse);
                return true;
            }
            mountCooldown = 80;
        }
        // wave N2: during a long raid the drops of fallen Ashborn used to rot at the palisade (guards never left the bell, the items despawned):
        // a fighter with nothing to shoot or hit picks up the claimed drops lying around before returning to the bell
        if (lootTask != null) {
            Task.Status ls = lootTask.tick(s);
            if (ls == Task.Status.RUNNING) return true;
            lootTask.stop(s);
            lootTask = null;
            lootCheck = ls == Task.Status.FAILED ? 100 : 0;
        } else if (s.isCombatant() && s.getTarget() == null && !st.rift.open() && s.freeSlots() > 2 && --lootCheck <= 0) {
            lootCheck = 40;
            var drop = io.github.operagtx.hearthholm.town.Loot.nearest(s, s.position(), 30);
            if (drop != null && s.level().getEntitiesOfClass(io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity.class,
                    s.getBoundingBox().inflate(10), a -> a.isAlive()).isEmpty()) {
                if (walk != null) { walk.stop(s); walk = null; }
                s.setStatus("collecting_loot");
                lootTask = new io.github.operagtx.hearthholm.entity.ai.tasks.Fetch(drop);
                return true;
            }
        }
        BlockPos post = post(s, st);
        boolean rift = s.isCombatant() && post.equals(st.rift.core);
        s.setStatus(rift ? "rift_duty" : s.isCombatant()
                ? (io.github.operagtx.hearthholm.town.council.CouncilDefense.isMilitia(st, s.getUUID()) ? "militia" : "at_the_bell")
                : "sheltering");
        if (walk != null) {
            if (walk.tick(s) == Task.Status.RUNNING) return true;
            walk = null;
        }
        if (--recheck > 0) return true;
        recheck = 40;
        if (s.isCombatant() && st.raid.phase == io.github.operagtx.hearthholm.threat.RaidState.ACTIVE && s.getTarget() == null) {
            // the raid is on: go after the nearest raider inside the settlement
            var foes = s.level().getEntitiesOfClass(io.github.operagtx.hearthholm.entity.ashborn.AshbornEntity.class,
                    new net.minecraft.world.phys.AABB(st.center).inflate(st.radius() + 8, 24, st.radius() + 8),
                    a -> a.isAlive() && !io.github.operagtx.hearthholm.combat.NamedMobs.isPeaceful(a)
                            && st.contains(s.level().dimension(), a.blockPosition()));
            var nearest = foes.stream().min(java.util.Comparator.comparingDouble(s::distanceToSqr)).orElse(null);
            if (nearest != null) {
                s.setTarget(nearest);
                return true;
            }
        }
        double near = s.isCombatant() ? (rift ? 2.5 : 4) : 1.8;
        if (s.blockPosition().distSqr(post) > near * near) {
            walk = s.isCombatant() ? MoveTo.block(post, near) : MoveTo.block(post, near);
        } else {
            s.getNavigation().stop();
            if (rift || s.isCombatant()) s.getLookControl().setLookAt(Vec3.atCenterOf(post));
        }
        return true;
    }

    @Override
    public void stop() {
        if (walk != null) walk.stop(s);
        walk = null;
        if (mountTask != null) mountTask.stop(s);
        mountTask = null;
        if (lootTask != null) lootTask.stop(s);
        lootTask = null;
    }
}
