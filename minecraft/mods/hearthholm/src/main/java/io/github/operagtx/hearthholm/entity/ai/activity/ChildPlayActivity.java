package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.council.People;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Wave N8/S3: Daytime play behavior for child settlers (stage 0) — playing tag with other children,
 * hide-and-seek around home corners, following a parent, and watching a master to learn their trade.
 */
public final class ChildPlayActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private int pause;
    private @Nullable UUID watchMaster;
    private int watchTicks;
    private boolean watchArrived;

    public ChildPlayActivity(SettlerEntity s) {
        this.s = s;
    }

    @Override
    public boolean wants() {
        return s.isChild() && !s.isLeaving() && s.hasArrived() && !s.isSleepTime();
    }

    @Override
    public void start() {
        walk = null;
        pause = 10;
        watchMaster = null;
        watchTicks = 0;
        watchArrived = false;
    }

    @Override
    public boolean tick() {
        if (!s.isChild() || s.isLeaving() || s.isSleepTime()) return false;
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel sl)) return false;

        Identifier trade = People.apprenticeTrade(st, s);
        if (watchMaster != null) {
            SettlerEntity master = trade == null ? null : People.validWatchMaster(sl, st, s, watchMaster);
            if (master == null || (watchArrived && s.distanceToSqr(master) > 16.0 * 16.0)) {
                stopWatch();
                pause = 25;
                return true;
            }
            if (!watchArrived) {
                if (walk == null) walk = MoveTo.block(People.watchSpot(sl, master, s), 1.8).noHop();
                Task.Status r = walk.tick(s);
                if (s.distanceToSqr(master) <= 3.5 * 3.5 && !s.blockPosition().equals(master.blockPosition())) {
                    if (walk != null) walk.stop(s);
                    walk = null;
                    watchArrived = true;
                    watchTicks = 0;
                } else if (r == Task.Status.FAILED) {
                    stopWatch();
                    pause = 30;
                } else if (r == Task.Status.DONE) {
                    walk = MoveTo.block(People.watchSpot(sl, master, s), 1.8).noHop();
                }
                s.setStatus("apprentice", Professions.get(trade).label());
                return true;
            }
            s.setStatus("apprentice_watch", Professions.get(trade).label());
            if (s.distanceToSqr(master) > 5.0 * 5.0 || s.blockPosition().equals(master.blockPosition())) {
                if (walk == null) walk = MoveTo.block(People.watchSpot(sl, master, s), 1.8).noHop();
                Task.Status r = walk.tick(s);
                if (r != Task.Status.RUNNING) {
                    walk.stop(s);
                    walk = null;
                }
                return true;
            }
            if (walk != null) {
                walk.stop(s);
                walk = null;
            }
            s.getNavigation().stop();
            s.getLookControl().setLookAt(master);
            watchTicks++;
            if (watchTicks >= Balance.COUNCIL_APPRENTICE_WATCH_TICKS) {
                People.onWatched(sl, st, s);
                stopWatch();
                pause = 40 + s.getRandom().nextInt(40);
            }
            return true;
        }

        if (trade != null) s.setStatus("apprentice", Professions.get(trade).label());
        else s.setStatus("child_playing");
        if (s.getRandom().nextInt(160) == 0) {
            Social.say(s, "child_play", 4);
        }

        if (walk != null) {
            Task.Status r = walk.tick(s);
            if (r == Task.Status.RUNNING) return true;
            walk = null;
            pause = 30 + s.getRandom().nextInt(50);
            return true;
        }
        if (pause > 0) {
            pause--;
            return true;
        }

        BlockPos school = io.github.operagtx.hearthholm.town.BuildingBonuses.strollTarget(s, st, s.getRandom());   // wave N5: by day the children go to the school
        if (school != null) {
            walk = MoveTo.block(school, 1.8).noHop();
            return true;
        }
        if (trade != null && s.getRandom().nextInt(100) < Balance.COUNCIL_APPRENTICE_WATCH_PERCENT) {
            SettlerEntity master = People.findMasterForWatch(sl, st, s);
            if (master != null) {
                watchMaster = master.getUUID();
                watchTicks = 0;
                watchArrived = false;
                walk = MoveTo.block(People.watchSpot(sl, master, s), 1.8).noHop();
                return true;
            }
        }
        BlockPos target = pickPlayTarget(sl, st);
        if (target != null) walk = MoveTo.block(target, 1.8).noHop();
        return true;
    }

    private void stopWatch() {
        if (walk != null) { walk.stop(s); walk = null; }
        watchMaster = null;
        watchTicks = 0;
        watchArrived = false;
    }

    private @Nullable BlockPos pickPlayTarget(ServerLevel sl, Settlement st) {
        // Play tag with another loaded child when one is nearby
        List<SettlerEntity> playmates = sl.getEntitiesOfClass(SettlerEntity.class,
                s.getBoundingBox().inflate(18.0),
                x -> x != s && x.isAlive() && x.isChild() && st.id.equals(x.settlementId())
                        && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, x.blockPosition()));
        if (!playmates.isEmpty() && s.getRandom().nextFloat() < 0.45f) {
            SettlerEntity buddy = playmates.get(s.getRandom().nextInt(playmates.size()));
            BlockPos cand = buddy.blockPosition().offset(s.getRandom().nextInt(5) - 2, 0, s.getRandom().nextInt(5) - 2);
            if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, cand)) return cand;
        }

        // Occasionally tag along behind a parent
        if (!s.family().parents().isEmpty() && s.getRandom().nextFloat() < 0.30f) {
            UUID pid = s.family().parents().get(s.getRandom().nextInt(s.family().parents().size()));
            if (sl.getEntity(pid) instanceof SettlerEntity parent && parent.isAlive()
                    && parent.distanceToSqr(s) < 32 * 32
                    && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, parent.blockPosition())) {
                BlockPos cand = parent.blockPosition().offset(s.getRandom().nextInt(3) - 1, 0, s.getRandom().nextInt(3) - 1);
                if (!io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, cand)) return cand;
            }
        }

        // Hide-and-seek / run around home or village square
        BlockPos anchor = st.square != null && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, st.square)
                ? st.square : st.center;
        if (s.bed() != null && s.getRandom().nextFloat() < 0.55f) {
            BuildingRecord home = st.buildingWithBed(s.bed());
            if (home != null && !io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, home.anchor())) anchor = home.anchor();
        }
        for (int attempt = 0; attempt < 6; attempt++) {
            int dx = s.getRandom().nextInt(11) - 5;
            int dz = s.getRandom().nextInt(11) - 5;
            int x = anchor.getX() + dx;
            int z = anchor.getZ() + dz;
            if (io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(st, x, z)) continue;
            int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            return new BlockPos(x, Math.abs(y - anchor.getY()) <= 3 ? y : anchor.getY(), z);
        }
        return null;
    }

    @Override
    public void stop() {
        if (walk != null) walk.stop(s);
        walk = null;
    }
}
