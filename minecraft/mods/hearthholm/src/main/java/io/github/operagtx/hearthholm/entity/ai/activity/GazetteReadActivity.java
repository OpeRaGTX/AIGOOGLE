package io.github.operagtx.hearthholm.entity.ai.activity;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Activity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.social.Social;
import io.github.operagtx.hearthholm.town.gazette.GazetteIssue;
import io.github.operagtx.hearthholm.town.gazette.GazetteService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Wave B1: Free adult residents occasionally walk up to a Notice Board (~25% daily chance) to read
 * the latest Herald for 3 seconds, speaking a reader bubble and gaining {@code fresh_news} mood if fresh.
 */
public final class GazetteReadActivity implements Activity {
    private static final int READ_TICKS = 60;
    private static final Map<UUID, Long> LAST_ROLLED_DAY = new HashMap<>();

    private final SettlerEntity s;
    private @Nullable BlockPos board;
    private @Nullable MoveTo walk;
    private int ticks;
    private int readTicks;
    private boolean finished;

    public GazetteReadActivity(SettlerEntity s) {
        this.s = s;
    }

    public static void reset() {
        LAST_ROLLED_DAY.clear();
    }

    @Override
    public boolean wants() {
        Settlement st = s.settlement();
        if (st == null || st.noticeBoards.isEmpty() || st.gazetteIssues.isEmpty()) return false;
        if (st.alarm || s.isChild() || s.isSleeping() || s.isLeaving() || !s.hasArrived()
                || s.inParty() || s.getTarget() != null || s.isWorkTime() || s.isSleepTime()) {
            return false;
        }
        if (!(s.level() instanceof ServerLevel sl)) return false;
        long day = SettlementService.day(sl);
        if (Long.valueOf(day).equals(LAST_ROLLED_DAY.get(s.getUUID()))) return false;
        LAST_ROLLED_DAY.put(s.getUUID(), day);
        return s.getRandom().nextInt(100) < Math.max(0, Balance.GAZETTE_READ_PERCENT);
    }

    /** Test/direct helper: queues a read visit on the nearest notice board immediately. */
    public boolean startDirect(BlockPos targetBoard) {
        this.board = targetBoard.immutable();
        this.walk = null;
        this.ticks = 0;
        this.readTicks = 0;
        this.finished = false;
        return true;
    }

    @Override
    public void start() {
        Settlement st = s.settlement();
        if (st == null || st.noticeBoards.isEmpty()) {
            board = null;
            finished = true;
            return;
        }
        board = nearestBoard(st);
        walk = null;
        ticks = 0;
        readTicks = 0;
        finished = board == null;
    }

    private @Nullable BlockPos nearestBoard(Settlement st) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos p : st.noticeBoards) {
            double d = p.distSqr(s.blockPosition());
            if (d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    @Override
    public boolean tick() {
        Settlement st = s.settlement();
        if (finished || board == null || st == null || st.alarm || s.isSleeping() || s.isLeaving()
                || !(s.level() instanceof ServerLevel sl)) {
            return false;
        }
        if (s.blockPosition().distSqr(board) > 6.25) {
            if (walk == null || ticks % 40 == 0) walk = MoveTo.block(board, 2.0).noHop();
            s.setStatus("reading_gazette");
            if (walk.tick(s) != Task.Status.RUNNING) {
                walk = null;
                if (s.blockPosition().distSqr(board) > 9.0) return false;
            }
            ticks++;
            return ticks < 240;
        }
        if (walk != null) {
            walk.stop(s);
            walk = null;
        }
        s.getNavigation().stop();
        s.getLookControl().setLookAt(Vec3.atCenterOf(board));
        s.setStatus("reading_gazette");
        // Reading time counts from arrival: the walk used to eat it, so a reader turned away the moment it reached the board.
        if (readTicks == 0) {
            Social.say(s, "gazette_read", 4);
        }
        readTicks++;
        if (readTicks >= READ_TICKS) {
            completeRead(sl, st, s);
            finished = true;
            return false;
        }
        return true;
    }

    public static void completeRead(ServerLevel level, Settlement st, SettlerEntity reader) {
        if (!st.gazetteIssues.isEmpty()) {
            GazetteIssue latest = st.gazetteIssues.getFirst();
            long ageDays = GazetteService.currentDisplayDay(level) - latest.day();
            if (ageDays <= 2L) {
                reader.addThought("fresh_news", Balance.GAZETTE_MOOD, 24000);
            }
        }
        reader.gainXp(1);
    }

    @Override
    public void stop() {
        if (walk != null) {
            walk.stop(s);
            walk = null;
        }
        board = null;
    }
}
