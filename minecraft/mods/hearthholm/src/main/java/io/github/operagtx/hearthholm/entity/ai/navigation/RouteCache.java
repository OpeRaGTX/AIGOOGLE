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
 */
public final class RouteCache {
    public static final long TTL_TICKS = 6000;
    private static final int MAX_ROUTES = 512;
    private static final Map<ResourceKey<Level>, LinkedHashMap<Key, Route>> ROUTES = new LinkedHashMap<>();

    private record Key(long from, long to) {}

    private record Route(List<BlockPos> route, long created) {}

    private RouteCache() {}

    private static Key key(BlockPos from, BlockPos to) {
        return new Key(RoutePlanner.cellKey(Math.floorDiv(from.getX(), RoutePlanner.CELL), Math.floorDiv(from.getZ(), RoutePlanner.CELL)),
                RoutePlanner.cellKey(Math.floorDiv(to.getX(), RoutePlanner.CELL), Math.floorDiv(to.getZ(), RoutePlanner.CELL)));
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
        LinkedHashMap<Key, Route> map = of(level);
        long now = level.getGameTime();
        Key k = key(from, to);
        Route e = map.get(k);
        if (e != null && fresh(e, now)) return withEnd(e.route, to);
        Key back = new Key(k.to, k.from);
        Route r = map.get(back);
        if (r != null && fresh(r, now) && r.route.size() >= 1) {
            List<BlockPos> rev = new ArrayList<>(r.route.subList(0, r.route.size() - 1));   // the old end was its target
            Collections.reverse(rev);
            return withEnd(rev, to);
        }
        return null;
    }

    public static synchronized void put(ServerLevel level, BlockPos from, BlockPos to, List<BlockPos> route) {
        of(level).put(key(from, to), new Route(List.copyOf(route), level.getGameTime()));
    }

    /** A leg of this walk turned out blocked: forget the route both ways. */
    public static synchronized void invalidate(ServerLevel level, BlockPos from, BlockPos to) {
        LinkedHashMap<Key, Route> map = of(level);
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
