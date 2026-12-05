package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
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
            startDirectOrApproach(s, moveSpeed);
            return Status.RUNNING;
        }

        // Track genuine progress toward the destination so long legitimate walks never time out
        double dist = Math.sqrt(distSqr);
        if (dist + 1.5 < bestDistToTarget) {
            bestDistToTarget = dist;
            totalStuckTicks = 0;
        }

        // If following a temporary doorway / wall-follow waypoint, wait until reached or timed out
        if (waypoint != null) {
            waypointTicks++;
            boolean arrivedAtWp = curPos.distanceToSqr(Vec3.atBottomCenterOf(waypoint)) <= (mount != null ? 5.29 : 3.24);
            if (arrivedAtWp || waypointTicks >= 75 || s.getNavigation().isDone()) {
                waypoint = null;
                waypointTicks = 0;
                // Now resume direct pathing toward the true target
                startDirectOrApproach(s, moveSpeed);
            }
        } else if (s.getNavigation().isDone() && ticks % 10 == 0) {
            // Direct navigation finished short of target: re-plan or recover
            if (!startDirectOrApproach(s, moveSpeed)) {
                recoverFromStall(s, moveSpeed);
            }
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
                if (waypoint != null) {
                    waypoint = null;
                    waypointTicks = 0;
                }
                recoverFromStall(s, moveSpeed);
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
