package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.combat.Cavalry;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.animal.equine.Horse;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** Goes to the assigned bed and sleeps until morning; ties a cavalry mount to a nearby fence first when holding a lead. */
public final class SleepActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private @Nullable BlockPos tetherFence;
    private boolean slept;
    private int retry;

    public SleepActivity(SettlerEntity s) { this.s = s; }

    @Override
    public boolean wants() {
        return !s.isLeaving() && s.hasArrived() && (s.isSleepTime() || wantsTether());
    }

    private boolean wantsTether() {
        if (!s.isCavalryMounted() || s.isWorkTime() || s.getTarget() != null || s.inParty()) return false;
        Settlement st = s.settlement();
        if (st != null && (st.alarm || st.rift.open())) return false;
        return s.level() instanceof ServerLevel sl && Cavalry.canTetherNow(sl, s);
    }

    @Override
    public void start() {
        tetherFence = null;
        if (s.isCavalryMounted()) {
            if (s.level() instanceof ServerLevel sl && s.has(Items.LEAD)) {
                tetherFence = Cavalry.findTetherFence(sl, s);
            }
            if (tetherFence == null) {
                Cavalry.dismount(s);
            }
        }
        walk = null;
        slept = false;
    }

    @Override
    public boolean tick() {
        if (!s.isSleepTime() && !(s.isCavalryMounted() && tetherFence != null)) return false;
        if (s.isSleeping()) {
            slept = true;
            s.setStatus("sleeping");
            return true;
        }
        if (s.isCavalryMounted()) {
            if (tetherFence != null && s.level() instanceof ServerLevel sl && sl.getBlockState(tetherFence).is(BlockTags.FENCES)) {
                s.setStatus("tethering_horse");
                if (walk == null) walk = MoveTo.block(tetherFence, 2.8);
                if (Cavalry.feet(s).distSqr(tetherFence) > 12 && walk.tick(s) == Task.Status.RUNNING) {
                    return true;
                }
                Horse h = Cavalry.mountOf(s);
                if (h == null || !Cavalry.tieHorseToFence(s, h, tetherFence)) {
                    Cavalry.dismount(s);
                }
            } else {
                Cavalry.dismount(s);
            }
            tetherFence = null;
            walk = null;
            return true;
        }
        BlockPos bed = s.bed();
        BlockState state = bed == null ? null : s.level().getBlockState(bed);
        boolean isCradle = bed != null && s.isChild() && state.getBlock() instanceof io.github.operagtx.hearthholm.block.CradleBlock;
        boolean isBed = bed != null && state.getBlock() instanceof BedBlock;
        if (bed == null || (!isBed && !isCradle)) {
            s.setStatus("no_bed");
            Settlement st = s.settlement();
            if (st != null && walk == null && s.blockPosition().distSqr(st.center) > 36
                    && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, st.center)) {
                walk = MoveTo.block(st.center, 4);
            }
            if (walk != null && walk.tick(s) != Task.Status.RUNNING) walk = null;
            return true;
        }
        if (isCradle && bed.distSqr(s.blockPosition()) <= 3) {
            walk = null;
            s.getNavigation().stop();
            slept = true;
            s.setSleptLastNight(true);
            s.setStatus("sleeping");
            return true;
        }
        if (retry > 0) { retry--; return true; }
        if (walk == null) walk = MoveTo.block(bed, 1.6);
        Task.Status r = walk.tick(s);
        if (r == Task.Status.RUNNING) {
            s.setStatus("going_to_bed");
            return true;
        }
        walk = null;
        if (isCradle) {
            if (r == Task.Status.DONE) {
                slept = true;
                s.setSleptLastNight(true);
                s.setStatus("sleeping");
            } else {
                retry = 100;
            }
        } else if (r == Task.Status.DONE && !state.getValue(BedBlock.OCCUPIED)) {
            s.startSleeping(bed);
            slept = true;
        } else {
            s.setStatus("bed_taken");
            retry = 200;
        }
        return true;
    }

    @Override
    public void stop() {
        if (s.isSleeping()) s.stopSleeping();
        if (walk != null) walk.stop(s);
        walk = null;
        s.setSleptLastNight(slept);
    }
}
