package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Tavern;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/** Evening: off-duty settlers meet at the tavern, sit down on chairs/stools; the innkeeper pours. */
public final class TavernActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private BlockPos targetSeat;
    private final Map<BlockPos, Long> failedSeats = new HashMap<>();
    private int wander, serve;

    public TavernActivity(SettlerEntity s) { this.s = s; }

    private @org.jetbrains.annotations.Nullable BlockPos keg() {
        return Tavern.keg(s.settlement());
    }

    @Override
    public boolean wants() {
        if (s.isCavalryMounted() && s.level() instanceof ServerLevel sl
                && io.github.operagtx.hearthholm.combat.Cavalry.canTetherNow(sl, s)) {
            return false;
        }
        return !s.isLeaving() && s.hasArrived() && !s.isChild() && !s.isSleeping() && !s.inParty() && s.getTarget() == null
                && Tavern.offDuty(s) && keg() != null;
    }

    @Override
    public void start() {
        if (s.isCavalryMounted()) io.github.operagtx.hearthholm.combat.Cavalry.dismount(s);
        walk = null;
        targetSeat = null;
        wander = 40;
        serve = 60;
    }

    @Override
    public boolean tick() {
        BlockPos keg = keg();
        Settlement st = s.settlement();
        if (keg == null || st == null || s.isChild() || !Tavern.offDuty(s) || s.isSleeping() || !(s.level() instanceof ServerLevel sl)) return false;
        boolean keeper = s.profession() == Professions.INNKEEPER;
        if (s.profession() == Professions.BARD) {
            if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
            if (s.blockPosition().distSqr(keg) > 9 && walk == null) {
                walk = MoveTo.block(keg, 1.8).noHop();
            }
            if (walk != null) {
                s.setStatus("going_tavern");
                if (walk.tick(s) != Task.Status.RUNNING) walk = null;
                return true;
            }
            if (io.github.operagtx.hearthholm.town.bard.BardPerformance.tickEvening(sl, st, s, keg)) {
                return true;
            }
            s.setStatus("at_tavern");
            s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
            return true;
        }

        if (keeper) {
            if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
            if (s.blockPosition().distSqr(keg) > 9 && walk == null) {
                walk = MoveTo.block(keg, 1.8).noHop();
            }
            if (walk != null) {
                s.setStatus("going_tavern");
                if (walk.tick(s) != Task.Status.RUNNING) walk = null;
                return true;
            }
            s.setStatus("tavern_serving");
            s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
            if (--serve <= 0) {
                serve = 70;
                Tavern.serve(sl, st, s, keg);
            }
            return true;
        }

        // --- Patron (guest) logic ---
        // 1. If already sitting on a seat: stay relaxed, enjoy the evening
        if (s.getVehicle() instanceof SeatEntity) {
            s.getNavigation().stop();
            s.setStatus("at_tavern");
            Tavern.arrive(s);
            SettlerEntity singingBard = io.github.operagtx.hearthholm.town.bard.BardPerformance.activeBard(sl, st);
            if (singingBard != null && s.distanceToSqr(singingBard) <= 144.0) {
                if (s.getRandom().nextInt(25) == 0) s.getLookControl().setLookAt(singingBard);
                if (s.getRandom().nextInt(140) == 0) Social.say(s, "ballad_listen", 4);
            } else {
                if (s.getRandom().nextInt(40) == 0) {
                    s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
                }
                if (s.getRandom().nextInt(150) == 0) {
                    Social.say(s, "tavern", 4);
                }
            }
            return true;
        }

        // 2. Not sitting yet: find and walk to an available chair/stool
        if (targetSeat != null) {
            if (!Tavern.isSeat(sl, targetSeat) || SeatEntity.isOccupied(sl, targetSeat)) {
                Tavern.releaseReservation(targetSeat);
                targetSeat = null;
                if (walk != null) { walk.stop(s); walk = null; }
            }
        }

        if (targetSeat == null) {
            long now = sl.getGameTime();
            failedSeats.entrySet().removeIf(e -> e.getValue() < now);
            targetSeat = Tavern.findAvailableSeat(sl, keg, s, failedSeats.keySet());
        }

        if (targetSeat != null) {
            double dSqr = s.distanceToSqr(Vec3.atBottomCenterOf(targetSeat));
            if (dSqr <= 2.25) { // Close enough to sit down
                double surface = Tavern.seatSurface(sl.getBlockState(targetSeat));
                if (SeatEntity.sit(sl, targetSeat, s, surface)) {
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                    if (walk != null) { walk.stop(s); walk = null; }
                    s.setStatus("at_tavern");
                    Tavern.arrive(s);
                    return true;
                } else {
                    Tavern.releaseReservation(targetSeat);
                    failedSeats.put(targetSeat, sl.getGameTime() + 240);
                    targetSeat = null;
                    if (walk != null) { walk.stop(s); walk = null; }
                }
            } else {
                if (walk == null) walk = MoveTo.block(targetSeat, 1.35).noHop();
                s.setStatus("going_tavern");
                if (walk.tick(s) != Task.Status.RUNNING) {
                    walk = null;
                    if (s.distanceToSqr(Vec3.atBottomCenterOf(targetSeat)) > 2.25) {
                        Tavern.releaseReservation(targetSeat);
                        failedSeats.put(targetSeat, sl.getGameTime() + 240);
                        targetSeat = null;
                    }
                }
                return true;
            }
        }

        // 3. Fallback when all seats are full (or no seats): stand around the tavern
        if (s.blockPosition().distSqr(keg) > 25 && walk == null) {
            walk = MoveTo.block(keg, 3.5).noHop();
        }
        if (walk != null) {
            s.setStatus("going_tavern");
            if (walk.tick(s) != Task.Status.RUNNING) walk = null;
            return true;
        }
        s.setStatus("at_tavern");
        Tavern.arrive(s);
        SettlerEntity singingBard = io.github.operagtx.hearthholm.town.bard.BardPerformance.activeBard(sl, st);
        if (singingBard != null && s.distanceToSqr(singingBard) <= 144.0) {
            s.getLookControl().setLookAt(singingBard);
            if (s.getRandom().nextInt(140) == 0) Social.say(s, "ballad_listen", 4);
        } else {
            s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
        }
        if (--wander <= 0) {
            wander = 80 + s.getRandom().nextInt(60);
            walk = new MoveTo(Vec3.atBottomCenterOf(keg).add(s.getRandom().nextInt(7) - 3, 0, s.getRandom().nextInt(7) - 3), 1.5, 0.4).noHop();
        }
        return true;
    }

    @Override
    public void stop() {
        if (s.getVehicle() instanceof SeatEntity) {
            s.stopRiding();
        }
        if (targetSeat != null) {
            Tavern.releaseReservation(targetSeat);
            targetSeat = null;
        }
        if (walk != null) walk.stop(s);
        walk = null;
    }
}
