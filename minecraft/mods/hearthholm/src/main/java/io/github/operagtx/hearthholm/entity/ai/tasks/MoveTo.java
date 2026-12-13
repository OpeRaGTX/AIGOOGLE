package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.RouteCache;
import io.github.operagtx.hearthholm.entity.ai.navigation.RoutePlanner;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Walks smoothly to a target point without interrupting working A* paths.
 *
 * <p>Core guarantees:
 * <ul>
 *   <li>A working direct or progressive partial A* path is NEVER prematurely cancelled on a timer.</li>
 *   <li>Only when direct A* cannot advance (or the settler has truly stalled for 2 seconds) does it
 *       escalate cleanly through: (1) adjacent reachable approach tile, (2) nearest building door/gate,
 *       (3) committed one-sided wall-following waypoint (remembering visited points to prevent loops).</li>
 *   <li>Only as a final fallback (when {@code hop} is enabled) does it call {@link SettlerEntity#hopNear}.</li>
 * </ul>
 */
public final class MoveTo implements Task {
    private final Vec3 target;
    private final double range;
    private final double rangeSqr;
    private final double speed;

    private boolean hop = true;
    private boolean initialized;
    private int ticks;
    private int stallTicks;
    private int totalStuckTicks;
    private Vec3 lastCheckPos;
    private double bestDistToTarget = Double.MAX_VALUE;

    private @Nullable BlockPos waypoint;
    private int waypointTicks;
    private int preferredSide;
    private int wallStage;
    private boolean flippedSide;
    private final List<BlockPos> visitedWaypoints = new ArrayList<>(6);

    /** Wave NAV1: coarse route of a long walk (legs walked with vanilla A*), see {@link io.github.operagtx.hearthholm.entity.ai.navigation.RoutePlanner}. */
    private @Nullable List<BlockPos> route;
    private int routeIdx;
    private boolean routeTried;
    private boolean legActive;
    private @Nullable BlockPos routeFrom;
    /** PERF1: a planning step waiting for the path budget (one of the PLAN_* kinds) and how long it has waited. */
    private int pending;
    private int waited;
    private static final int PLAN_ONLY = 1, PLAN_OR_RECOVER = 2, RECOVER = 3;

    public MoveTo(Vec3 target, double range, double speed) {
        this.target = target;
        this.range = range;
        this.rangeSqr = range * range;
        this.speed = speed;
    }

    /** Gives up instead of hopping when stuck (idle strolls, tavern seats). */
    public MoveTo noHop() {
        hop = false;
        return this;
    }

    public static MoveTo block(BlockPos pos, double range) {
        return new MoveTo(Vec3.atBottomCenterOf(pos), range, 0.6);
    }

    public static MoveTo run(BlockPos pos, double range) {
        return new MoveTo(Vec3.atBottomCenterOf(pos), range, 0.9);
    }

    @Override
    public Status tick(SettlerEntity s) {
        net.minecraft.world.entity.animal.equine.Horse mount = io.github.operagtx.hearthholm.combat.Cavalry.mountOf(s);
        Vec3 curPos = mount != null ? mount.position() : s.position();
        double effectiveRangeSqr = mount != null ? Math.max(rangeSqr, 2.2 * 2.2) : rangeSqr;
        double distSqr = curPos.distanceToSqr(target);
        if (distSqr <= effectiveRangeSqr) {
            s.getNavigation().stop();
            return Status.DONE;
        }
        ticks++;
        double moveSpeed = mount != null
                ? io.github.operagtx.hearthholm.combat.Cavalry.navSpeed(mount, speed)
                : speed * s.moveFactor();

        if (!initialized) {
            initialized = true;
            preferredSide = ((s.getId() & 1) == 0) ? 1 : -1;
            lastCheckPos = curPos;
            bestDistToTarget = Math.sqrt(distSqr);
            plan(PLAN_ONLY);
            runPending(s, moveSpeed);
            return Status.RUNNING;
        }
        runPending(s, moveSpeed);

        // Track genuine progress toward the destination so long legitimate walks never time out
        double dist = Math.sqrt(distSqr);
        if (dist + 1.5 < bestDistToTarget) {
            bestDistToTarget = dist;
            totalStuckTicks = 0;
        }

        if (pending != 0) {
            // PERF1: a planning step waits for its turn; the settler keeps walking the path it has
        } else if (route != null && waypoint == null) {
            // NAV1: next leg once this waypoint is reached (or the leg's path ended)
            BlockPos wp = route.get(routeIdx);
            double wx = wp.getX() + 0.5 - curPos.x, wz = wp.getZ() + 0.5 - curPos.z;
            boolean near = wx * wx + wz * wz <= 6.25;
            if (near || s.getNavigation().isDone()) {
                if (near || legActive) routeIdx++;
                plan(PLAN_OR_RECOVER);
            }
        } else
        // If following a temporary doorway / wall-follow waypoint, wait until reached or timed out
        if (waypoint != null) {
            waypointTicks++;
            boolean arrivedAtWp = curPos.distanceToSqr(Vec3.atBottomCenterOf(waypoint)) <= (mount != null ? 5.29 : 3.24);
            if (arrivedAtWp || waypointTicks >= 75 || s.getNavigation().isDone()) {
                waypoint = null;
                waypointTicks = 0;
                // Now resume direct pathing toward the true target
                plan(PLAN_ONLY);
            }
        } else if (mount == null && s.getNavigation().isDone() && finishDirectly(s, curPos, moveSpeed)) {
            // the path ended next to the goal but just out of range: the last metre is walked straight
        } else if (s.getNavigation().isDone() && ticks % 10 == 0) {
            // Direct navigation finished short of target: re-plan or recover
            plan(PLAN_OR_RECOVER);
        }

        // Progress check once per second (never cancels a healthy walking path!)
        if (ticks % 20 == 0) {
            double movedSqr = lastCheckPos != null ? lastCheckPos.distanceToSqr(curPos) : 1.0;
            lastCheckPos = curPos;

            if (movedSqr < 0.36) {
                stallTicks += 20;
                totalStuckTicks += 20;
            } else {
                stallTicks = 0;
                if (waypoint == null && dist + 0.75 < bestDistToTarget) {
                    wallStage = 0;
                }
            }

            if (mount != null) {
                if (stallTicks >= 20 && mount.horizontalCollision && mount.onGround() && canStepUpAhead(mount)) {
                    mount.getJumpControl().jump();
                }
            } else if (stallTicks >= 20 && s.horizontalCollision && s.onGround() && canStepUpAhead(s)) {
                s.getJumpControl().jump();
            }

            // Escalate ONLY when genuinely stuck for 2 full seconds
            if (stallTicks >= 40) {
                dropRoute(s, true);   // NAV1: a blocked leg: forget the route, recover as before
                if (waypoint != null) {
                    waypoint = null;
                    waypointTicks = 0;
                }
                pending = RECOVER;
                runPending(s, moveSpeed);
                // Give the recovery path time to accelerate instead of spamming every second
                stallTicks = 10;
            }
        }

        if (totalStuckTicks >= 200 || ticks > 1600) {
            BlockPos from = s.blockPosition();
            if (!hop || io.github.operagtx.hearthholm.settlement.TerritoryMask.blocksWalk(s, BlockPos.containing(target))) return report(s, from, "gave up");
            boolean hopped = mount != null
                    ? io.github.operagtx.hearthholm.combat.Cavalry.hopMountNear(s, mount, target)
                    : s.hopNear(BlockPos.containing(target));
            if (!hopped) return report(s, from, "no hop spot");
            report(s, from, "hopped");
            return Status.DONE;
        }
        return Status.RUNNING;
    }

    /**
     * A* accepts a path that ends on a node a block from the goal ({@code acceptDist}), and path following counts a node
     * reached up to ~0.45 blocks short of its centre, so a walker can stop 1.2-1.5 blocks from the target, out of a
     * small {@code range}. Re-planning from there only gives a one-node path that is "already there" and the walker
     * stood until it gave up. Instead, once the path is done and the target is that close, on the same level and
     * over safe ground, the settler steps straight to it (a solid target just stops it at its face).
     */
    private boolean finishDirectly(SettlerEntity s, Vec3 pos, double moveSpeed) {
        double dx = target.x - pos.x, dz = target.z - pos.z;
        double reach = range + 1.5;
        if (dx * dx + dz * dz > reach * reach || Math.abs(target.y - pos.y) > 0.6) return false;
        BlockPos goal = BlockPos.containing(target);
        double len = Math.sqrt(dx * dx + dz * dz);
        for (double t = 0.5; t < len; t += 0.5) {
            BlockPos p = BlockPos.containing(pos.x + dx * t / len, pos.y + 0.1, pos.z + dz * t / len);
            if (!p.equals(goal) && !SmartRouting.isSafeStandPos(s.level(), p)) return false;
        }
        s.getMoveControl().setWantedPosition(target.x, target.y, target.z, moveSpeed);
        return true;
    }

    private void plan(int kind) {
        pending = Math.max(pending, kind);
    }

    /**
     * PERF1: runs the waiting planning step once the server-wide path budget allows it (urgent walks never wait, nobody
     * waits longer than {@code pathMaxWaitTicks}). Until then the settler keeps walking its current path.
     */
    private void runPending(SettlerEntity s, double moveSpeed) {
        if (pending == 0) return;
        if (!io.github.operagtx.hearthholm.perf.PathBudget.allow(s, false, waited)
                && speed < 0.85 && !io.github.operagtx.hearthholm.perf.PathBudget.urgent(s)) {
            waited++;
            return;
        }
        int kind = pending;
        pending = 0;
        if (waited > 0) io.github.operagtx.hearthholm.perf.PathStats.waited(s, waited);
        waited = 0;
        switch (kind) {
            case PLAN_ONLY -> startDirectOrApproach(s, moveSpeed);
            case PLAN_OR_RECOVER -> {
                if (!startDirectOrApproach(s, moveSpeed)) recoverFromStall(s, moveSpeed);
            }
            default -> recoverFromStall(s, moveSpeed);
        }
    }

    /** PERF1: true while a planning step waits for the path budget (tests, debug). */
    public boolean waitingForBudget() {
        return pending != 0;
    }

    private static final java.util.Map<java.util.UUID, Long> LAST_REPORT = new java.util.concurrent.ConcurrentHashMap<>();

    /** Playtest diagnostics: a settler that could not walk to its goal goes into the log (once a minute per settler). */
    private Status report(SettlerEntity s, BlockPos from, String what) {
        long now = s.level().getGameTime();
        Long last = LAST_REPORT.get(s.getUUID());
        if (last == null || now - last >= 1200 || now < last) {
            LAST_REPORT.put(s.getUUID(), now);
            if (LAST_REPORT.size() > 512) LAST_REPORT.clear();
            io.github.operagtx.hearthholm.Hearthholm.LOG.info("[HH path] {} ({}, \"{}\") {} walking {} -> {} after {} ticks",
                    s.getName().getString(), s.professionId().getPath(), s.status().getString(), what,
                    from.toShortString(), BlockPos.containing(target).toShortString(), ticks);
        }
        return what.equals("hopped") ? Status.DONE : Status.FAILED;
    }

    /**
     * Plans a direct path (accepting progressive partial paths for long distances!) or an adjacent
     * approach path around a solid target block. Returns true if a valid advancing path was started.
     */
    private boolean startDirectOrApproach(SettlerEntity s, double moveSpeed) {
        if (followRoute(s, moveSpeed)) return true;
        BlockPos goalBlock = BlockPos.containing(target);
        int acceptDist = Math.max(1, (int) Math.floor(range));
        Path direct = s.getNavigation().createPath(goalBlock, acceptDist);
        if (isAdvancingPath(s, direct)) {
            s.getNavigation().moveTo(direct, moveSpeed);
            return true;
        }

        Path approach = SmartRouting.findReachableApproach(s, target, Math.max(2, (int) Math.ceil(range) + 1));
        if (approach != null) {
            s.getNavigation().moveTo(approach, moveSpeed);
            return true;
        }

        if (direct != null && direct.getNodeCount() > 1) {
            s.getNavigation().moveTo(direct, moveSpeed);
            return true;
        }
        return false;
    }

    /**
     * NAV1: on a long walk, plans (or takes from the cache) a coarse route once and walks its next leg with vanilla A*.
     * Returns false when there is no route (short walk, none found, last leg reached): the caller walks directly.
     */
    private boolean followRoute(SettlerEntity s, double moveSpeed) {
        if (!(s.level() instanceof net.minecraft.server.level.ServerLevel sl)) return false;
        Vec3 pos = s.position();
        double hx = target.x - pos.x, hz = target.z - pos.z, flat = Math.sqrt(hx * hx + hz * hz);
        if (route == null) {
            if (routeTried || flat <= RoutePlanner.MIN_DIST) return false;
            routeTried = true;
            routeFrom = s.blockPosition();
            route = RoutePlanner.plan(sl, routeFrom, BlockPos.containing(target), s.settlement());
            routeIdx = 0;
            if (route == null) return false;
        }
        // skip waypoints already behind; hand over to the direct walk for the last metres
        while (routeIdx < route.size() && Vec3.atBottomCenterOf(route.get(routeIdx)).distanceToSqr(pos) <= 6.25) routeIdx++;
        if (routeIdx >= route.size() || flat <= RoutePlanner.MIN_DIST * 0.75) {
            route = null;
            return false;
        }
        BlockPos wp = route.get(routeIdx);
        legActive = false;
        // not on the ground yet (just spawned, falling, jumping): vanilla cannot plan now, keep the route and retry next tick
        if (!s.onGround() && !s.isInLiquid() && !s.isPassenger()) return true;
        Path leg = s.getNavigation().createPath(java.util.Set.of(wp), 1);   // waypoints are stands (or doorways): no surface lift
        if (leg != null && leg.getNodeCount() > 1) {
            s.getNavigation().moveTo(leg, moveSpeed);
            legActive = true;
            return true;
        }
        dropRoute(s, true);
        return false;
    }

    private void dropRoute(SettlerEntity s, boolean blocked) {
        if (route == null) return;
        if (blocked && routeFrom != null && s.level() instanceof net.minecraft.server.level.ServerLevel sl) RouteCache.invalidate(sl, routeFrom, BlockPos.containing(target));
        route = null;
    }

    /** NAV1: the coarse route of this walk (null when walking directly), for tests and debug. */
    public @Nullable List<BlockPos> route() {
        return route;
    }

    /**
     * Called ONLY when the settler cannot advance directly or has stalled for >= 2 seconds.
     * Tries in strict order: (1) reachable approach tile, (2) building door/gate, (3) one-sided wall follow.
     */
    private void recoverFromStall(SettlerEntity s, double moveSpeed) {
        // 1. Try an alternate unobstructed stand tile right beside the target
        Path approach = SmartRouting.findReachableApproach(s, target, Math.max(2, (int) Math.ceil(range) + 1));
        if (approach != null) {
            s.getNavigation().moveTo(approach, moveSpeed);
            return;
        }

        // 2. If blocked by a building wall or palisade, route to a reachable door/gate first
        BlockPos doorWp = SmartRouting.findBuildingDoorway(s, target, visitedWaypoints);
        if (doorWp != null) {
            beginWaypoint(s, doorWp, moveSpeed);
            return;
        }

        // 3. Committed one-sided wall-following detour (never ping-pongs left-right on every arrival)
        BlockPos wallWp = SmartRouting.findWallFollowWaypoint(s, target, preferredSide, wallStage, visitedWaypoints);
        if (wallWp == null && !flippedSide) {
            // First side hit a dead end: flip ONCE to try the opposite side around the obstacle
            flippedSide = true;
            preferredSide = -preferredSide;
            wallStage = 0;
            wallWp = SmartRouting.findWallFollowWaypoint(s, target, preferredSide, wallStage, visitedWaypoints);
        }
        if (wallWp != null) {
            wallStage = Math.min(wallStage + 1, 2);
            beginWaypoint(s, wallWp, moveSpeed);
            return;
        }

        // Final best-effort nudge toward target
        s.getNavigation().moveTo(target.x, target.y, target.z, moveSpeed);
    }

    private void beginWaypoint(SettlerEntity s, BlockPos wp, double moveSpeed) {
        waypoint = wp.immutable();
        waypointTicks = 0;
        if (visitedWaypoints.size() >= 8) {
            visitedWaypoints.removeFirst();
        }
        visitedWaypoints.add(waypoint);
        s.getNavigation().moveTo(waypoint.getX() + 0.5, waypoint.getY(), waypoint.getZ() + 0.5, moveSpeed);
    }

    /**
     * True if {@code path} either reaches near {@code target} OR meaningfully moves the settler
     * closer to {@code target} (critical so long multi-segment walks across the village are never aborted!).
     */
    private boolean isAdvancingPath(SettlerEntity s, @Nullable Path path) {
        if (path == null || path.getNodeCount() == 0) return false;
        if (path.canReach()) return true;
        Node end = path.getEndNode();
        if (end == null) return false;
        double endDist = Math.sqrt(Vec3.atBottomCenterOf(end.asBlockPos()).distanceToSqr(target));
        if (endDist <= range + 1.5) return true;
        double curDist = Math.sqrt(s.position().distanceToSqr(target));
        return (curDist - endDist) >= 1.5;
    }

    /** True only if the block directly ahead is a climbable 1-block ledge (never jump blindly against 2-block walls/palisades!). */
    private static boolean canStepUpAhead(net.minecraft.world.entity.Mob mover) {
        BlockPos ahead = mover.blockPosition().relative(mover.getDirection());
        var level = mover.level();
        var feet = level.getBlockState(ahead);
        if (feet.getCollisionShape(level, ahead).isEmpty()) return false;
        if (feet.getCollisionShape(level, ahead).max(net.minecraft.core.Direction.Axis.Y) > 1.05) return false;
        return level.getBlockState(ahead.above()).getCollisionShape(level, ahead.above()).isEmpty()
                && level.getBlockState(ahead.above(2)).getCollisionShape(level, ahead.above(2)).isEmpty();
    }

    @Override
    public void stop(SettlerEntity s) {
        waypoint = null;
        s.getNavigation().stop();
    }
}
