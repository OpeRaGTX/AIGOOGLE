package io.github.operagtx.hearthholm.perf;

import io.github.operagtx.hearthholm.entity.SettlerEntity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * PERF1: what each town costs the server, for {@code /hearthholm perf}. Counters fill for {@link #WINDOW} ticks, then the
 * finished window is what the command shows (so the numbers are a steady 10-second mean, not one noisy tick).
 * Per town and per profession: settler tick time, path searches (and their time), failed searches, searches answered
 * from the failure cache, and how long settlers waited for the path budget.
 */
public final class PathStats {
    public static final int WINDOW = 200;

    public static final class Counter {
        public long tickNanos, pathNanos;
        public int searches, failed, cached, waits, waitTicks, settlerTicks;

        void add(Counter o) {
            tickNanos += o.tickNanos;
            pathNanos += o.pathNanos;
            searches += o.searches;
            failed += o.failed;
            cached += o.cached;
            waits += o.waits;
            waitTicks += o.waitTicks;
            settlerTicks += o.settlerTicks;
        }

        /** Mean milliseconds per server tick over the window. */
        public double msPerTick() { return tickNanos / 1e6 / WINDOW; }
        public double searchesPerSec() { return searches * 20.0 / WINDOW; }
        public double meanWait() { return waits == 0 ? 0 : (double) waitTicks / waits; }
        /** Settlers that ticked, on average, over the window. */
        public double settlers() { return settlerTicks / (double) WINDOW; }
    }

    public static final class Town {
        public final Counter total = new Counter();
        public final Map<String, Counter> byProfession = new HashMap<>();

        Counter prof(String p) { return byProfession.computeIfAbsent(p, k -> new Counter()); }
    }

    private static Map<UUID, Town> cur = new HashMap<>();
    private static Map<UUID, Town> last = new HashMap<>();
    private static Counter globalCur = new Counter();
    private static Counter globalLast = new Counter();
    private static int windowStart = Integer.MIN_VALUE;
    private static final UUID NO_TOWN = new UUID(0, 0);

    private PathStats() {}

    /** Called once per server tick: closes the window when it is full. */
    public static void serverTick(int tick) {
        if (windowStart == Integer.MIN_VALUE) windowStart = tick;
        if (tick - windowStart < WINDOW && tick >= windowStart) return;
        windowStart = tick;
        last = cur;
        cur = new HashMap<>();
        globalLast = globalCur;
        globalCur = new Counter();
    }

    public static void reset() {
        cur = new HashMap<>();
        last = new HashMap<>();
        globalCur = new Counter();
        globalLast = new Counter();
        windowStart = Integer.MIN_VALUE;
    }

    private static Counter[] of(SettlerEntity s) {
        UUID id = s.settlementId();
        Town t = cur.computeIfAbsent(id == null ? NO_TOWN : id, k -> new Town());
        return new Counter[]{t.total, t.prof(s.professionId().getPath()), globalCur};
    }

    public static void settlerTick(SettlerEntity s, long nanos) {
        for (Counter c : of(s)) {
            c.tickNanos += nanos;
            c.settlerTicks++;
        }
    }

    public static void search(SettlerEntity s, long nanos, boolean ok) {
        for (Counter c : of(s)) {
            c.pathNanos += nanos;
            c.searches++;
            if (!ok) c.failed++;
        }
    }

    public static void cached(SettlerEntity s) {
        for (Counter c : of(s)) c.cached++;
    }

    public static void waited(SettlerEntity s, int ticks) {
        for (Counter c : of(s)) {
            c.waits++;
            c.waitTicks += ticks;
        }
    }

    /** The last full window, by town id. */
    public static Map<UUID, Town> lastWindow() { return last; }

    public static Counter global() { return globalLast; }

    /** The window being filled now (tests). */
    public static Counter currentGlobal() { return globalCur; }
}
