package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.settlement.Settlement;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Wave NAV1: the coarse half of a long walk. Vanilla A* is good for the last few dozen blocks but gives up or wanders
 * on long walks (follow range, node budget, walls of houses). For a walk longer than {@link #MIN_DIST} this planner
 * runs A* over a grid of {@value #CELL}x{@value #CELL} columns on the ground: a cell is usable when a settler can
 * stand in it near the height it is reached from (roofs and bridges above do not count), two cells connect when the ground between them has no step higher than one block (wooden
 * doors and palisade gates count as passages, vanilla fence gates and palisades do not), and a step onto a road or a
 * trodden trail is cheaper. The result is a short list of waypoints (legs of at most {@value #MAX_LEG} blocks);
 * {@code MoveTo} walks each leg with vanilla A* and finishes the last metres directly. Routes are cached in
 * {@link RouteCache} (home ↔ work walks are planned once).
 */
public final class RoutePlanner {
    public static final int CELL = 4;
    /** Shorter walks need no coarse route. */
    public static final int MIN_DIST = 28;
    public static final int MAX_LEG = 14;
    private static final int MARGIN = 48;
    private static final int MAX_SPAN = 320;
    private static final int MAX_EXPANSIONS = 9000;
    private static final double ROAD_FACTOR = 0.7, TRAIL_FACTOR = 0.85, HEURISTIC_FACTOR = ROAD_FACTOR;
    private static final int NO_STAND = Integer.MIN_VALUE;
    private static final BlockPos NO_DOOR = new BlockPos(0, Integer.MIN_VALUE, 0);
    private static final int[] STAND_DY = {0, 1, -1, 2, -2, -3, 3, -4};
    private static final int[] COLUMN_DY = {0, 1, -1};
    /** Columns inside a cell tried for its stand, centre first. */
    private static final int[][] STAND_OFFSETS = {{2, 2}, {1, 1}, {3, 3}, {1, 3}, {3, 1}};
    public static boolean DEBUG = Boolean.getBoolean("hearthholm.debugRoutes");

    private RoutePlanner() {}

    /** Waypoints from {@code from} toward {@code to} (the last one near {@code to}), or null if no coarse route is known. */
    public static @Nullable List<BlockPos> plan(ServerLevel level, BlockPos from, BlockPos to, @Nullable Settlement st) {
        List<BlockPos> cached = RouteCache.get(level, from, to);
        if (cached != null) return cached;
        List<BlockPos> route = new Search(level, from, to, st == null || st.trailHeat.isEmpty() ? null : st.trailHeat).run();
        if (route != null) RouteCache.put(level, from, to, route);
        return route;
    }

    static long cellKey(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static final class Search {
        final ServerLevel level;
        final BlockPos from, to;
        final @Nullable Map<BlockPos, Integer> heat;
        final int minCx, minCz, maxCx, maxCz;
        final Long2IntOpenHashMap standY = new Long2IntOpenHashMap();   // cell -> stand y (NO_STAND: unusable)
        final Long2IntOpenHashMap standXZ = new Long2IntOpenHashMap();  // cell -> packed column offset inside the cell
        final Long2ObjectOpenHashMap<BlockPos> doorOf = new Long2ObjectOpenHashMap<>();   // cell -> its door/gate (NO_DOOR: none)
        final Long2ObjectOpenHashMap<BlockPos> via = new Long2ObjectOpenHashMap<>();      // cell -> door passed on the way into it
        final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        Search(ServerLevel level, BlockPos from, BlockPos to, @Nullable Map<BlockPos, Integer> heat) {
            this.level = level;
            this.from = from;
            this.to = to;
            this.heat = heat;
            int x0 = Math.min(from.getX(), to.getX()) - MARGIN, x1 = Math.max(from.getX(), to.getX()) + MARGIN;
            int z0 = Math.min(from.getZ(), to.getZ()) - MARGIN, z1 = Math.max(from.getZ(), to.getZ()) + MARGIN;
            minCx = Math.floorDiv(x0, CELL);
            maxCx = Math.floorDiv(x1, CELL);
            minCz = Math.floorDiv(z0, CELL);
            maxCz = Math.floorDiv(z1, CELL);
            standY.defaultReturnValue(Integer.MAX_VALUE);
        }

        @Nullable List<BlockPos> run() {
            if (Math.abs(to.getX() - from.getX()) > MAX_SPAN || Math.abs(to.getZ() - from.getZ()) > MAX_SPAN) return null;
            int scx = Math.floorDiv(from.getX(), CELL), scz = Math.floorDiv(from.getZ(), CELL);
            int gcx = Math.floorDiv(to.getX(), CELL), gcz = Math.floorDiv(to.getZ(), CELL);
            long start = cellKey(scx, scz), goal = cellKey(gcx, gcz);
            // the start and goal cells stand where the walker and the target are (they may be indoors)
            standY.put(start, from.getY());
            standXZ.put(start, pack(from.getX() - scx * CELL, from.getZ() - scz * CELL));
            if (stand(gcx, gcz, to.getY()) == NO_STAND) {
                standY.put(goal, to.getY());
                standXZ.put(goal, pack(to.getX() - gcx * CELL, to.getZ() - gcz * CELL));
            }
            Long2DoubleOpenHashMap g = new Long2DoubleOpenHashMap();
            g.defaultReturnValue(Double.MAX_VALUE);
            Long2LongOpenHashMap came = new Long2LongOpenHashMap();
            PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
            g.put(start, 0);
            open.add(new double[]{h(scx, scz, gcx, gcz), scx, scz});
            int expansions = 0;
            long reached = Long.MIN_VALUE;
            while (!open.isEmpty() && expansions++ < MAX_EXPANSIONS) {
                double[] cur = open.poll();
                int cx = (int) cur[1], cz = (int) cur[2];
                long key = cellKey(cx, cz);
                double gc = g.get(key);
                if (cur[0] > gc + h(cx, cz, gcx, gcz) + 1e-6) continue;   // stale entry
                if (Math.abs(cx - gcx) <= 1 && Math.abs(cz - gcz) <= 1) {
                    reached = key;
                    break;
                }
                BlockPos a = standPos(cx, cz);
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dz == 0) continue;
                        int nx = cx + dx, nz = cz + dz;
                        if (nx < minCx || nx > maxCx || nz < minCz || nz > maxCz) continue;
                        if (stand(nx, nz, a.getY()) == NO_STAND) continue;
                        BlockPos b = standPos(nx, nz);
                        BlockPos door = null;
                        if (!lineClear(a, b)) {
                            door = portal(a, b, cx, cz, nx, nz);   // a wall between the cells: pass it through its door
                            if (door == null) continue;
                        }
                        double len = door == null ? Math.sqrt(a.distSqr(b)) : Math.sqrt(a.distSqr(door)) + Math.sqrt(door.distSqr(b));
                        double step = len * factor(b) + Math.abs(b.getY() - a.getY()) * 0.5;
                        long nkey = cellKey(nx, nz);
                        double ng = gc + step;
                        if (ng < g.get(nkey)) {
                            g.put(nkey, ng);
                            came.put(nkey, key);
                            if (door != null) via.put(nkey, door);
                            else via.remove(nkey);
                            open.add(new double[]{ng + h(nx, nz, gcx, gcz), nx, nz});
                        }
                    }
                }
            }
            if (DEBUG) System.out.println("HHROUTE from=" + from.toShortString() + " to=" + to.toShortString() + " expansions=" + expansions + " reached=" + (reached != Long.MIN_VALUE)
                    + " cells=" + standY.size() + " usable=" + standY.values().intStream().filter(v -> v != NO_STAND).count());
            if (reached == Long.MIN_VALUE) return null;
            List<BlockPos> cells = new ArrayList<>();
            for (long k = reached; k != start; k = came.get(k)) {
                cells.add(standPos((int) (k >> 32), (int) k));
                BlockPos door = via.get(k);
                if (door != null) cells.add(door);   // reversed below: the door comes before the cell behind it
            }
            Collections.reverse(cells);
            cells.add(to.immutable());
            return smooth(cells);
        }

        /** Drops waypoints the walker can skip in a straight line (legs stay at most MAX_LEG long). */
        List<BlockPos> smooth(List<BlockPos> pts) {
            List<BlockPos> out = new ArrayList<>();
            BlockPos cur = from;
            int i = 0;
            while (i < pts.size()) {
                int j = i;
                while (j + 1 < pts.size() && Math.sqrt(cur.distSqr(pts.get(j + 1))) <= MAX_LEG && lineClear(cur, pts.get(j + 1))) j++;
                cur = pts.get(j);
                out.add(cur);
                i = j + 1;
            }
            return List.copyOf(out);
        }

        double h(int cx, int cz, int gcx, int gcz) {
            int dx = Math.abs(cx - gcx), dz = Math.abs(cz - gcz);
            return (Math.max(dx, dz) + (Math.sqrt(2) - 1) * Math.min(dx, dz)) * CELL * HEURISTIC_FACTOR;   // admissible: never above the cheapest (road) cost
        }

        double factor(BlockPos stand) {
            BlockState floor = level.getBlockState(m.set(stand.getX(), stand.getY() - 1, stand.getZ()));
            if (floor.is(SettlerNodeEvaluator.ROAD) || level.getBlockState(stand).is(SettlerNodeEvaluator.ROAD)) return ROAD_FACTOR;
            if (heat != null) {
                Integer v = heat.get(m);
                if (v != null && v >= SettlerNodeEvaluator.TRAIL_ROAD_HEAT) return TRAIL_FACTOR;
            }
            return 1.0;
        }

        BlockPos standPos(int cx, int cz) {
            int y = standY.get(cellKey(cx, cz)), off = standXZ.get(cellKey(cx, cz));
            return new BlockPos(cx * CELL + (off >> 4), y, cz * CELL + (off & 15));
        }

        /**
         * Stand y of a cell's usable column (centre first) near {@code refY} (the height of the cell the walker comes
         * from), NO_STAND if none. Height-aware on purpose: roofs, bridges and arcades above the ground are not "the
         * surface" a settler walks on. A cell keeps the height it was first reached at.
         */
        int stand(int cx, int cz, int refY) {
            long key = cellKey(cx, cz);
            int y = standY.get(key);
            if (y != Integer.MAX_VALUE) return y;
            // a walkable column a step away from refY in any of the five columns first, a big height change only after:
            // otherwise a wall through the cell centre gives the cell a "stand" on the wall top and cuts the cell off
            y = stand(cx, cz, refY, COLUMN_DY);
            if (y == NO_STAND) y = stand(cx, cz, refY, STAND_DY);
            standY.put(key, y);
            return y;
        }

        private int stand(int cx, int cz, int refY, int[] dys) {
            for (int[] o : STAND_OFFSETS) {
                int x = cx * CELL + o[0], z = cz * CELL + o[1];
                if (!level.hasChunkAt(m.set(x, 0, z))) return NO_STAND;
                for (int dy : dys) {
                    if (SmartRouting.isSafeStandPos(level, m.set(x, refY + dy, z))) {
                        standXZ.put(cellKey(cx, cz), pack(o[0], o[1]));
                        return refY + dy;
                    }
                }
            }
            return NO_STAND;
        }

        /**
         * A wooden door or palisade gate in cell a or cell b that joins the two stands in straight lines, or null.
         * Cell stands sit near the cell centre, so a one-block doorway is crossed only when the centre line happens to
         * hit it; without this a wall with a door in it reads as a solid wall and the route walks around it.
         */
        @Nullable BlockPos portal(BlockPos a, BlockPos b, int acx, int acz, int bcx, int bcz) {
            for (BlockPos d : new BlockPos[]{doorIn(bcx, bcz, a.getY()), doorIn(acx, acz, a.getY())}) {
                if (d != null && Math.abs(d.getY() - a.getY()) <= 1 && Math.abs(d.getY() - b.getY()) <= 1
                        && lineClear(a, d) && lineClear(d, b)) return d;
            }
            return null;
        }

        /** The lower block of a passable door or gate standing on firm ground in the cell near height refY (cached per cell). */
        @Nullable BlockPos doorIn(int cx, int cz, int refY) {
            long key = cellKey(cx, cz);
            BlockPos known = doorOf.get(key);
            if (known != null) return known == NO_DOOR ? null : known;
            BlockPos found = NO_DOOR;
            outer:
            for (int ox = 0; ox < CELL; ox++) {
                for (int oz = 0; oz < CELL; oz++) {
                    int x = cx * CELL + ox, z = cz * CELL + oz;
                    if (!level.hasChunkAt(m.set(x, 0, z))) continue;
                    for (int dy : COLUMN_DY) {
                        int y = refY + dy;
                        if (SmartRouting.isPassableDoorOrGate(level.getBlockState(m.set(x, y, z)))
                                && level.getBlockState(m.set(x, y - 1, z)).isFaceSturdy(level, m, net.minecraft.core.Direction.UP)) {
                            found = new BlockPos(x, y, z);
                            break outer;
                        }
                    }
                }
            }
            doorOf.put(key, found);
            return found == NO_DOOR ? null : found;
        }

        /** True if the ground from a to b has no step over one block, no wall, no water (doors and palisade gates pass). */
        boolean lineClear(BlockPos a, BlockPos b) {
            int dx = b.getX() - a.getX(), dz = b.getZ() - a.getZ();
            int steps = Math.max(Math.abs(dx), Math.abs(dz));
            int prevY = a.getY();
            for (int t = 1; t <= steps; t++) {
                int x = a.getX() + Math.round((float) dx * t / steps), z = a.getZ() + Math.round((float) dz * t / steps);
                if (!level.hasChunkAt(m.set(x, 0, z))) return false;
                int y;
                if (t == steps) y = b.getY();
                else {
                    y = columnStand(x, z, prevY);
                    if (y == NO_STAND) return false;
                }
                if (Math.abs(y - prevY) > 1) return false;
                prevY = y;
            }
            return true;
        }

        /** Where a walker coming at height refY stands in column (x, z): one block up or down at most, or in a door/gate. */
        int columnStand(int x, int z, int refY) {
            for (int dy : COLUMN_DY) {
                int y = refY + dy;
                BlockState feet = level.getBlockState(m.set(x, y, z));
                if (SmartRouting.isPassableDoorOrGate(feet) && level.getBlockState(m.set(x, y - 1, z)).isFaceSturdy(level, m, net.minecraft.core.Direction.UP)) return y;
                if (SmartRouting.isSafeStandPos(level, m.set(x, y, z))) return y;
            }
            return NO_STAND;
        }

        static int pack(int ox, int oz) {
            return (ox << 4) | (oz & 15);
        }
    }
}
