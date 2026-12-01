package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.town.theatre.TheatreShow;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * Wave B2: show night at the theatre (from {@link TheatreShow#GATHER}). The two actors go to the costume trunk, put on their
 * costumes and take their marks; the bard takes the narrator's mark; everybody else who is off duty finds a seat (or a spot in
 * front of the stage) and watches. The lines themselves come from {@link TheatreShow}.
 */
public final class TheatreActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private BlockPos walkTo;
    private BlockPos targetSeat;
    private final Map<BlockPos, Long> failedSeats = new HashMap<>();
    private int repath;
    private boolean dressedLine;

    public TheatreActivity(SettlerEntity s) { this.s = s; }

    @Override
    public boolean wants() {
        if (s.isLeaving() || !s.hasArrived() || s.isSleeping() || s.inParty() || s.getTarget() != null) return false;
        TheatreShow.Show sh = TheatreShow.showFor(s);
        if (sh == null || TheatreShow.trunk(s.settlement()) == null) return false;
        return sh.roleOf(s.getUUID()) >= 0 || Tavern.offDuty(s);
    }

    @Override
    public void start() {
        walk = null;
        walkTo = null;
        targetSeat = null;
        repath = 0;
        dressedLine = false;
    }

    @Override
    public boolean tick() {
        if (!(s.level() instanceof ServerLevel sl) || s.isSleeping() || s.isLeaving()) return false;
        TheatreShow.Show sh = TheatreShow.showFor(s);
        BlockPos trunk = TheatreShow.trunk(s.settlement());
        if (sh == null || trunk == null) return false;
        int role = sh.roleOf(s.getUUID());
        if (role < 0 && !Tavern.offDuty(s)) return false;
        Vec3 stage = Vec3.atCenterOf(TheatreShow.stageCentre(sl, trunk));
        if (role >= 0) {
            TheatreShow.standUp(s);
            int costume = sh.playDef().costume(role);
            if (costume != 0 && s.costume() != costume) {   // actors: first the costume trunk
                s.setStatus("theatre_dressing");
                if (go(trunk, 1.8)) return true;
                s.setCostume(costume);
                if (!dressedLine) {
                    dressedLine = true;
                    Social.say(s, "theatre_dress", 99);
                }
                return true;
            }
            BlockPos mark = TheatreShow.mark(sl, trunk, role);
            s.setStatus(role == 0 ? "theatre_directing" : "theatre_acting");
            if (s.distanceToSqr(Vec3.atBottomCenterOf(mark)) > 0.8 && go(mark, 0.6)) return true;
            stopWalk();
            s.getNavigation().stop();
            float yaw = TheatreShow.front(sl, trunk).toYRot();   // play to the house: body and head turned to the audience
            s.setYRot(yaw);
            s.setYBodyRot(yaw);
            s.setYHeadRot(yaw);
            Vec3 audience = Vec3.atCenterOf(trunk.relative(TheatreShow.front(sl, trunk), 6));
            s.getLookControl().setLookAt(audience.x, s.getEyeY(), audience.z);
            return true;
        }

        // the audience: a seat in front of the stage, or a spot near it when every seat is taken
        if (s.getVehicle() instanceof SeatEntity) {
            s.getNavigation().stop();
            s.setStatus("theatre_watching");
            s.getLookControl().setLookAt(stage);
            return true;
        }
        if (targetSeat != null && (!Tavern.isSeat(sl, targetSeat) || SeatEntity.isOccupied(sl, targetSeat))) {
            Tavern.releaseReservation(targetSeat);
            targetSeat = null;
            stopWalk();
        }
        if (targetSeat == null) {
            long now = sl.getGameTime();
            failedSeats.entrySet().removeIf(e -> e.getValue() < now);
            targetSeat = Tavern.findAvailableSeat(sl, TheatreShow.hallCentre(sl, trunk), s, failedSeats.keySet());
        }
        if (targetSeat != null) {
            if (s.distanceToSqr(Vec3.atBottomCenterOf(targetSeat)) <= 2.25) {
                if (SeatEntity.sit(sl, targetSeat, s, Tavern.seatSurface(sl.getBlockState(targetSeat)))) {
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                    stopWalk();
                    s.setStatus("theatre_watching");
                    return true;
                }
                Tavern.releaseReservation(targetSeat);
                failedSeats.put(targetSeat, sl.getGameTime() + 240);
                targetSeat = null;
                stopWalk();
                return true;
            }
            s.setStatus("going_theatre");
            if (!go(targetSeat, 1.35)) {
                if (s.distanceToSqr(Vec3.atBottomCenterOf(targetSeat)) > 2.25) {
                    Tavern.releaseReservation(targetSeat);
                    failedSeats.put(targetSeat, sl.getGameTime() + 240);
                    targetSeat = null;
                }
            }
            return true;
        }
        BlockPos spot = trunk.relative(TheatreShow.front(sl, trunk), 5).below();
        s.setStatus("theatre_watching");
        if (s.blockPosition().distSqr(spot) > 16 && go(spot, 3.0)) return true;
        stopWalk();
        s.getNavigation().stop();
        s.getLookControl().setLookAt(stage);
        return true;
    }

    /** Walks towards {@code target}; true while still on the way (repaths every 2 s, never cancels a healthy path). */
    private boolean go(BlockPos target, double range) {
        if (walk == null || !target.equals(walkTo) || (++repath % 40 == 0 && !s.getNavigation().isInProgress())) {
            if (walk != null) walk.stop(s);
            walk = MoveTo.block(target, range).noHop();
            walkTo = target;
        }
        if (walk.tick(s) == Task.Status.RUNNING) return true;
        walk = null;
        walkTo = null;
        return false;
    }

    private void stopWalk() {
        if (walk != null) walk.stop(s);
        walk = null;
        walkTo = null;
    }

    @Override
    public void stop() {
        TheatreShow.standUp(s);
        if (targetSeat != null) {
            Tavern.releaseReservation(targetSeat);
            targetSeat = null;
        }
        stopWalk();
        if (s.costume() != 0) s.setCostume(0);
    }
}
