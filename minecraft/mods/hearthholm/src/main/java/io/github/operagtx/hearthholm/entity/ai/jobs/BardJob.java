package io.github.operagtx.hearthholm.entity.ai.jobs;

import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Job;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.town.bard.BardPerformance;
import io.github.operagtx.hearthholm.town.bard.Songbook;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/**
 * Wave B1: The Bard works at the tavern — composes ballads from recent Chronicle events by day
 * and performs evening songs in {@link BardPerformance}.
 */
public final class BardJob implements Job {
    private @Nullable MoveTo walk;
    private @Nullable BlockPos targetSeat;
    private int ticks;

    public BardJob(SettlerEntity settler) {}

    @Override
    public @Nullable Task next(SettlerEntity s) {
        Settlement st = s.settlement();
        BlockPos keg = Tavern.keg(st);
        if (st == null || keg == null || !(s.level() instanceof ServerLevel)) {
            if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
            s.setStatus("need_workshop");
            return new Wait(60);
        }
        return new BardSession();
    }

    private final class BardSession implements Task {
        private int sessionTicks;

        @Override
        public Status tick(SettlerEntity s) {
            Settlement st = s.settlement();
            BlockPos keg = Tavern.keg(st);
            if (st == null || keg == null || !(s.level() instanceof ServerLevel level)) {
                return Status.FAILED;
            }
            BardPerformance.ensureLute(s);
            long tod = Math.floorMod(level.getOverworldClockTime(), 24000L);
            if (BardPerformance.isWindow(tod)) {
                if (s.blockPosition().distSqr(keg) > 9.0) {
                    if (walk == null || ++ticks % 40 == 0) walk = MoveTo.block(keg, 2.0).noHop();
                    s.setStatus("going_tavern");
                    walk.tick(s);
                    return Status.RUNNING;
                }
                if (walk != null) {
                    walk.stop(s);
                    walk = null;
                }
                if (BardPerformance.tickEvening(level, st, s, keg)) {
                    return ++sessionTicks >= 200 ? Status.DONE : Status.RUNNING;
                }
            }

            Songbook.composeFromChronicle(level, st, s);
            if (s.getVehicle() instanceof SeatEntity) {
                s.getNavigation().stop();
                s.setStatus("bard_composing");
                s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
                if (++ticks % 120 == 20) {
                    Social.say(s, "bard_compose", 4);
                    s.gainXp(1);
                }
                return ++sessionTicks >= 160 ? Status.DONE : Status.RUNNING;
            }

            if (targetSeat != null && (!Tavern.isSeat(level, targetSeat) || SeatEntity.isOccupied(level, targetSeat))) {
                Tavern.releaseReservation(targetSeat);
                targetSeat = null;
                if (walk != null) {
                    walk.stop(s);
                    walk = null;
                }
            }
            if (targetSeat == null) {
                targetSeat = Tavern.findAvailableSeat(level, keg, s, Set.of());
            }
            if (targetSeat != null) {
                if (s.distanceToSqr(Vec3.atBottomCenterOf(targetSeat)) <= 2.25) {
                    SeatEntity.sit(level, targetSeat, s, Tavern.seatSurface(level.getBlockState(targetSeat)));
                    Tavern.releaseReservation(targetSeat);
                    targetSeat = null;
                    if (walk != null) {
                        walk.stop(s);
                        walk = null;
                    }
                    s.setStatus("bard_composing");
                    return Status.RUNNING;
                }
                if (walk == null || ++ticks % 40 == 0) walk = MoveTo.block(targetSeat, 1.35).noHop();
                s.setStatus("bard_composing");
                if (walk.tick(s) != Status.RUNNING) walk = null;
                return Status.RUNNING;
            }

            if (s.blockPosition().distSqr(keg) > 9.0) {
                if (walk == null || ++ticks % 40 == 0) walk = MoveTo.block(keg, 2.0).noHop();
                s.setStatus("bard_composing");
                if (walk.tick(s) != Status.RUNNING) walk = null;
                return Status.RUNNING;
            }
            s.getNavigation().stop();
            s.setStatus("bard_composing");
            s.getLookControl().setLookAt(Vec3.atCenterOf(keg));
            if (++ticks % 120 == 20) {
                Social.say(s, "bard_compose", 4);
                s.gainXp(1);
            }
            return ++sessionTicks >= 160 ? Status.DONE : Status.RUNNING;
        }

        @Override
        public void stop(SettlerEntity s) {
            pause(s);
        }
    }

    @Override
    public void pause(SettlerEntity s) {
        if (s.getVehicle() instanceof SeatEntity) s.stopRiding();
        if (targetSeat != null) {
            Tavern.releaseReservation(targetSeat);
            targetSeat = null;
        }
        if (walk != null) {
            walk.stop(s);
            walk = null;
        }
    }

    @Override
    public void release(SettlerEntity s) {
        pause(s);
        if (ModItems.LUTE != null && s.getMainHandItem().is(ModItems.LUTE)) {
            s.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
        if (ModItems.LUTE != null) {
            s.takeFirst(stack -> stack.is(ModItems.LUTE), 64);
        }
    }
}
