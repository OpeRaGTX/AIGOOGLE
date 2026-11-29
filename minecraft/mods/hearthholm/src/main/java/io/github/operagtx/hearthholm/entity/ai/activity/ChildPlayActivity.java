package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.social.Social;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.List;
import java.util.UUID;

/**
 * Wave N8: Daytime play behavior for child settlers (stage 0) — playing tag with other children,
 * hide-and-seek around home corners, following a parent, and reacting on festival/fair days.
 */
public final class ChildPlayActivity implements Activity {
    private final SettlerEntity s;
    private MoveTo walk;
    private int pause;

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
    }

    @Override
    public boolean tick() {
        if (!s.isChild() || s.isLeaving() || s.isSleepTime()) return false;
        Settlement st = s.settlement();
        if (st == null || !(s.level() instanceof ServerLevel sl)) return false;

        s.setStatus("child_playing");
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

        BlockPos target = pickPlayTarget(sl, st);
        walk = MoveTo.block(target, 1.8).noHop();
        return true;
    }

    private BlockPos pickPlayTarget(ServerLevel sl, Settlement st) {
        BlockPos school = io.github.operagtx.hearthholm.town.BuildingBonuses.strollTarget(s, st, s.getRandom());   // wave N5: by day the children go to the school
        if (school != null) return school;
        // Play tag with another loaded child when one is nearby
        List<SettlerEntity> playmates = sl.getEntitiesOfClass(SettlerEntity.class,
                s.getBoundingBox().inflate(18.0),
                x -> x != s && x.isAlive() && x.isChild() && st.id.equals(x.settlementId()));
        if (!playmates.isEmpty() && s.getRandom().nextFloat() < 0.45f) {
            SettlerEntity buddy = playmates.get(s.getRandom().nextInt(playmates.size()));
            return buddy.blockPosition().offset(s.getRandom().nextInt(5) - 2, 0, s.getRandom().nextInt(5) - 2);
        }

        // Occasionally tag along behind a parent
        if (!s.family().parents().isEmpty() && s.getRandom().nextFloat() < 0.30f) {
            UUID pid = s.family().parents().get(s.getRandom().nextInt(s.family().parents().size()));
            if (sl.getEntity(pid) instanceof SettlerEntity parent && parent.isAlive()
                    && parent.distanceToSqr(s) < 32 * 32) {
                return parent.blockPosition().offset(s.getRandom().nextInt(3) - 1, 0, s.getRandom().nextInt(3) - 1);
            }
        }

        // Hide-and-seek / run around home or village square
        BlockPos anchor = st.square != null ? st.square : st.center;
        if (s.bed() != null && s.getRandom().nextFloat() < 0.55f) {
            BuildingRecord home = st.buildingWithBed(s.bed());
            if (home != null) anchor = home.anchor();
        }
        int dx = s.getRandom().nextInt(11) - 5;
        int dz = s.getRandom().nextInt(11) - 5;
        int x = anchor.getX() + dx;
        int z = anchor.getZ() + dz;
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new BlockPos(x, Math.abs(y - anchor.getY()) <= 3 ? y : anchor.getY(), z);
    }

    @Override
    public void stop() {
        if (walk != null) walk.stop(s);
        walk = null;
    }
}
