package io.github.operagtx.hearthholm.entity.ai.tasks;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.navigation.SmartRouting;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Walks to a point with active detour &amp; alternative-approach routing via {@link SmartRouting}.
 *
 * <p>When a direct route is blocked or the settler stalls against a corner/wall/fence, it tries:
 * <ol>
 *   <li>An alternative reachable stand tile adjacent to the target;</li>
 *   <li>Alternating left/right flanking or step-back detour waypoints to get around the obstacle;</li>
 *   <li>Only as a last resort (if {@code hop} is enabled), {@link SettlerEntity#hopNear}.</li>
 * </ol>
 */
public final class MoveTo implements Task {
    private final Vec3 target;
    private final double range;
    private final double rangeSqr;
    private final double speed;
    private int repath;
    private int ticks;
    private int stuck;
    private Vec3 last;
    private boolean hop = true;

    private @Nullable BlockPos detourWaypoint;
    private int detourTicks;
    private int detourAttempts;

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
        if (s.position().distanceToSqr(target) <= rangeSqr) {
            s.getNavigation().stop();
            return Status.DONE;
        }
        ticks++;
        double moveSpeed = speed * s.moveFactor();

        if (detourWaypoint != null) {
            detourTicks++;
            if (s.position().distanceToSqr(Vec3.atBottomCenterOf(detourWaypoint)) <= 2.56 || detourTicks >= 55) {
                detourWaypoint = null;
                detourTicks = 0;
                repath = 0;
            } else if (--repath <= 0) {
                repath = 20;
                s.getNavigation().moveTo(detourWaypoint.getX() + 0.5, detourWaypoint.getY(), detourWaypoint.getZ() + 0.5, moveSpeed);
            }
        } else if (--repath <= 0) {
            repath = 25;
            planDirectOrDetour(s, moveSpeed);
        }

        if (ticks % 20 == 0) {
            if (last != null && last.distanceToSqr(s.position()) < 0.16) {
                stuck += 20;
            } else {
                stuck = 0;
                if (detourWaypoint == null) detourAttempts = 0;
            }
            last = s.position();

            if (stuck >= 20) {
                if (s.horizontalCollision && s.onGround()) {
                    s.getJumpControl().jump();
                }
                if (detourWaypoint != null && stuck >= 40) {
                    // Current detour also stalled — abandon and try another angle
                    detourWaypoint = null;
                    detourTicks = 0;
                }
                if (detourWaypoint == null) {
                    tryDetourOrApproach(s, moveSpeed);
                }
            }
        }

        if (stuck >= 200 || ticks > 1600) {
            return hop && s.hopNear(BlockPos.containing(target)) ? Status.DONE : Status.FAILED;
        }
        return Status.RUNNING;
    }

    private void planDirectOrDetour(SettlerEntity s, double moveSpeed) {
        BlockPos goalBlock = BlockPos.containing(target);
        Path direct = s.getNavigation().createPath(goalBlock, Math.max(1, (int) Math.floor(range)));
        if (isPathGoodEnough(direct)) {
            s.getNavigation().moveTo(direct, moveSpeed);
            return;
        }
        if (!tryDetourOrApproach(s, moveSpeed)) {
            // Fallback to best-effort partial vanilla path
            if (direct != null) {
                s.getNavigation().moveTo(direct, moveSpeed);
            } else {
                s.getNavigation().moveTo(target.x, target.y, target.z, moveSpeed);
            }
        }
    }

    private boolean tryDetourOrApproach(SettlerEntity s, double moveSpeed) {
        Path altApproach = SmartRouting.findReachableApproach(s, target, Math.max(2, (int) Math.ceil(range)));
        if (altApproach != null) {
            s.getNavigation().moveTo(altApproach, moveSpeed);
            return true;
        }
        BlockPos detour = SmartRouting.findDetourWaypoint(s, target, detourAttempts++);
        if (detour != null) {
            detourWaypoint = detour;
            detourTicks = 0;
            repath = 20;
            s.getNavigation().moveTo(detour.getX() + 0.5, detour.getY(), detour.getZ() + 0.5, moveSpeed);
            return true;
        }
        return false;
    }

    private boolean isPathGoodEnough(@Nullable Path path) {
        if (path == null || path.getNodeCount() == 0) return false;
        if (path.canReach()) return true;
        Node end = path.getEndNode();
        if (end == null) return false;
        double endDistSqr = Vec3.atBottomCenterOf(end.asBlockPos()).distanceToSqr(target);
        double accept = range + 1.5;
        return endDistSqr <= accept * accept;
    }

    @Override
    public void stop(SettlerEntity s) {
        detourWaypoint = null;
        s.getNavigation().stop();
    }
}
