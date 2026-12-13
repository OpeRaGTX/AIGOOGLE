package io.github.operagtx.hearthholm.entity.ai.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wave NAV1: coarse routes by (start cell, goal cell), per dimension. A route is reused in both directions (the walk
 * home is the walk to work backwards), lives {@link #TTL_TICKS} and is dropped at once when a settler finds one of its
 * legs blocked ({@link #invalidate}). Least recently used routes go first past {@link #MAX_ROUTES}.
 *
 * <p>A walk that starts or ends a block or two from a cached route's ends reuses it too ({@link #NEAR}): keyed only by
 * cell, a settler leaving from the next block over could fall into the neighbouring cell and plan the same walk again.
 */
public final class RouteCache {
    public static final long TTL_TICKS = 6000;
    private static final int MAX_ROUTES = 512;
    /** How far (blocks, horizontally; one block up or down) a walk's ends may be from a cached route's ends. */
    private static final int NEAR = 2;
    private static final Map<ResourceKey<Level>, LinkedHashMap<Key, Route>> ROUTES = new LinkedHashMap<>();

    private record Key(long from, long to) {}

    private record Route(BlockPos from, BlockPos to, List<BlockPos> route, long created) {}

    /** A cached route matching a walk: forward (as planned) or backward. */
    private record Match(Key key, Route route, boolean backward) {}

    private RouteCache() {}

    private static Key key(BlockPos from, BlockPos to) {
        return new Key(cell(from, 0, 0), cell(to, 0, 0));
    }

    private static long cell(BlockPos p, int dcx, int dcz) {
        return RoutePlanner.cellKey(Math.floorDiv(p.getX(), RoutePlanner.CELL) + dcx, Math.floorDiv(p.getZ(), RoutePlanner.CELL) + dcz);
    }

    private static boolean near(BlockPos a, BlockPos b) {
        return Math.abs(a.getX() - b.getX()) <= NEAR && Math.abs(a.getZ() - b.getZ()) <= NEAR && Math.abs(a.getY() - b.getY()) <= 1;
    }

    /**
     * The fresh route for a walk from {@code from} to {@code to}: the exact cells forward, then backward, then routes of
     * the neighbouring cells whose ends lie {@link #NEAR} the walk's ends (forward first).
     */
    private static @Nullable Match find(LinkedHashMap<Key, Route> map, long now, BlockPos from, BlockPos to) {
        Key k = key(from, to);
        Route r = map.get(k);
        if (r != null && fresh(r, now)) return new Match(k, r, false);
        Key back = new Key(k.to, k.from);
        r = map.get(back);
        if (r != null && fresh(r, now)) return new Match(back, r, true);
        for (int pass = 0; pass < 2; pass++) {
            boolean backward = pass == 1;
            for (int fx = -1; fx <= 1; fx++) {
                for (int fz = -1; fz <= 1; fz++) {
                    for (int tx = -1; tx <= 1; tx++) {
                        for (int tz = -1; tz <= 1; tz++) {
                            long a = cell(from, fx, fz), b = cell(to, tx, tz);
                            Key nk = backward ? new Key(b, a) : new Key(a, b);
                            r = map.get(nk);
                            if (r == null || !fresh(r, now)) continue;
                            if (backward ? near(r.to, from) && near(r.from, to) : near(r.from, from) && near(r.to, to)) return new Match(nk, r, backward);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static LinkedHashMap<Key, Route> of(ServerLevel level) {
        return ROUTES.computeIfAbsent(level.dimension(), k -> new LinkedHashMap<>(64, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Key, Route> eldest) {
                return size() > MAX_ROUTES;
            }
        });
    }

    public static synchronized @Nullable List<BlockPos> get(ServerLevel level, BlockPos from, BlockPos to) {
        Match f = find(of(level), level.getGameTime(), from, to);
        if (f == null) return null;
        if (!f.backward) return withEnd(f.route.route, to);
        List<BlockPos> r = f.route.route;
        List<BlockPos> rev = new ArrayList<>(r.subList(0, Math.max(0, r.size() - 1)));   // the old end was its target
        Collections.reverse(rev);
        return withEnd(rev, to);
    }

    public static synchronized void put(ServerLevel level, BlockPos from, BlockPos to, List<BlockPos> route) {
        of(level).put(key(from, to), new Route(from.immutable(), to.immutable(), List.copyOf(route), level.getGameTime()));
    }

    /** A leg of this walk turned out blocked: forget the route both ways (and the near route the walk took, if any). */
    public static synchronized void invalidate(ServerLevel level, BlockPos from, BlockPos to) {
        LinkedHashMap<Key, Route> map = of(level);
        Match f = find(map, level.getGameTime(), from, to);
        if (f != null) map.remove(f.key);
        Key k = key(from, to);
        map.remove(k);
        map.remove(new Key(k.to, k.from));
    }

    public static synchronized void reset() {
        ROUTES.clear();
    }

    public static synchronized int size() {
        int n = 0;
        for (var m : ROUTES.values()) n += m.size();
        return n;
    }

    private static boolean fresh(Route e, long now) {
        return now >= e.created && now - e.created < TTL_TICKS;
    }

    private static List<BlockPos> withEnd(List<BlockPos> route, BlockPos to) {
        List<BlockPos> out = new ArrayList<>(route);
        if (!out.isEmpty() && out.getLast().distSqr(to) <= RoutePlanner.CELL * RoutePlanner.CELL * 2) out.removeLast();
        out.add(to.immutable());
        return List.copyOf(out);
    }
}
