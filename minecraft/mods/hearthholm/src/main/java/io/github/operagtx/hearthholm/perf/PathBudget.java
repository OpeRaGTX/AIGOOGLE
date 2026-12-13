package io.github.operagtx.hearthholm.perf;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.server.level.ServerLevel;

/**
 * PERF1: one server-wide budget of path searches per tick ({@link ServerConfig#pathSearchesPerTick}).
 * <p>Two limits, both per tick: a count ({@link ServerConfig#pathSearchesPerTick}) and a time
 * ({@link ServerConfig#pathMsPerTick}) - one search across a big town can cost as much as twenty short ones.
 * Every real A* search of a settler counts ({@code SettlerPathNavigation.createPath}). A settler planning a work
 * walk or a stroll asks {@link #allow} first; once the budget of this tick is spent it waits a tick and keeps walking
 * its old path - at most {@link ServerConfig#pathMaxWaitTicks} ticks, then it plans anyway. Urgent walks (combat,
 * alarm, running, errands for a player) never wait. Nothing is ever cancelled: only the start of a search moves.
 */
public final class PathBudget {
    private static int stamp = Integer.MIN_VALUE;
    private static int used;
    private static long usedNanos;

    private PathBudget() {}

    private static void roll(int tick) {
        if (tick != stamp) {
            stamp = tick;
            used = 0;
            usedNanos = 0;
        }
    }

    /** A real search just ran (urgent or not): it spends the budget of this tick. */
    public static void spent(ServerLevel level, long nanos) {
        roll(level.getServer().getTickCount());
        used++;
        usedNanos += nanos;
    }

    /** Searches already run this tick. */
    public static int usedNow(ServerLevel level) {
        roll(level.getServer().getTickCount());
        return used;
    }

    /**
     * May a settler start a search now? {@code waited} is how many ticks it has waited for this one: past the limit
     * it goes ahead whatever the budget says.
     */
    public static boolean allow(SettlerEntity s, boolean urgent, int waited) {
        if (urgent || waited >= ServerConfig.pathMaxWaitTicks || !(s.level() instanceof ServerLevel sl)) return true;
        return usedNow(sl) < ServerConfig.pathSearchesPerTick && usedNanos < ServerConfig.pathMsPerTick * 1_000_000L;
    }

    /** Fighting, a raised alarm or a player's errand: never queued. */
    public static boolean urgent(SettlerEntity s) {
        if (s.getTarget() != null || s.getLastHurtByMob() != null && s.tickCount - s.getLastHurtByMobTimestamp() < 100) return true;
        Settlement t = s.settlement();
        return t != null && t.alarm;
    }
}
