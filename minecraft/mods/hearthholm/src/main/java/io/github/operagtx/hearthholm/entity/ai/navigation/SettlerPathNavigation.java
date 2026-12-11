package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Wave NAV1: the settlers' own ground navigation.
 * <ul>
 *   <li>A* through {@link SettlerNodeEvaluator} (roads and trodden trails are cheaper than open ground);</li>
 *   <li>crowd avoidance: a settler coming the other way (or standing on the path) makes this one step to its
 *       <b>right</b> for a moment, as on a street, so two walkers pass instead of pushing; the side never flips, so
 *       there is no left/right ping-pong. With no room on the right (a doorway, a one-wide corridor) the settler with
 *       the higher entity id waits a moment and the other one passes first (never for one standing still, at work).
 *       No avoidance in the last 2.5 blocks of a path, and after 3 avoidances in a row it pauses for 2 s, so a settler
 *       never circles around a neighbour forever.</li>
 * </ul>
 * The path itself is never cancelled here: steering only changes the move target for a few ticks.
 */
public class SettlerPathNavigation extends GroundPathNavigation {
    private static final double LOOK_AHEAD = 1.8;
    private static final int SIDESTEP_TICKS = 8;
    private static final int YIELD_TICKS = 15;
    private static final int MAX_STREAK = 3;
    private static final int COOLDOWN_TICKS = 40;

    private int sidestepTicks;
    private int yieldTicks;
    private int avoidStreak;
    private int cooldownTicks;
    private boolean blockerStanding;
    private @Nullable Vec3 sideTarget;

    public SettlerPathNavigation(Mob mob, Level level) {
        super(mob, level);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        this.nodeEvaluator = new SettlerNodeEvaluator();
        this.nodeEvaluator.setCanPassDoors(true);
        this.nodeEvaluator.setCanOpenDoors(true);
        return new PathFinder(this.nodeEvaluator, maxVisitedNodes);
    }

    /** Ticks this settler still waits to let an oncoming one through (for tests and debug). */
    public int yieldTicks() {
        return yieldTicks;
    }

    @Override
    public void tick() {
        super.tick();
        if (level.isClientSide() || isDone() || path == null || !(mob instanceof SettlerEntity)) {
            sidestepTicks = 0;
            yieldTicks = 0;
            avoidStreak = 0;
            return;
        }
        if (cooldownTicks > 0) cooldownTicks--;
        Vec3 pos = mob.position();
        if (yieldTicks > 0) {
            yieldTicks--;
            mob.getMoveControl().setWantedPosition(pos.x, pos.y, pos.z, speedModifier);
            return;
        }
        if (sidestepTicks > 0 && sideTarget != null) {
            sidestepTicks--;
            mob.getMoveControl().setWantedPosition(sideTarget.x, sideTarget.y, sideTarget.z, speedModifier);
            return;
        }
        if (cooldownTicks > 0 || (mob.tickCount + mob.getId()) % 4 != 0) return;
        // the last metres: arrive (pushing handles a neighbour standing at the goal), never circle around it
        Node end = path.getEndNode();
        if (end != null && end.distanceToSqr(mob.blockPosition()) <= 6.25) return;
        Vec3 next = path.getNextEntityPos(mob);
        double dx = next.x - pos.x, dz = next.z - pos.z, len = Math.sqrt(dx * dx + dz * dz);
        if (len < 0.05) return;
        dx /= len;
        dz /= len;
        SettlerEntity blocker = null;
        double best = Double.MAX_VALUE;
        for (SettlerEntity other : level.getEntitiesOfClass(SettlerEntity.class, new AABB(pos, pos).inflate(LOOK_AHEAD, 1.0, LOOK_AHEAD), o -> o != mob && o.isAlive())) {
            double rx = other.getX() - pos.x, rz = other.getZ() - pos.z, d = Math.sqrt(rx * rx + rz * rz);
            if (d < 0.01 || d > LOOK_AHEAD || (rx * dx + rz * dz) / d < 0.6) continue;   // not in front
            Vec3 ov = other.getDeltaMovement();
            double ospeed = ov.horizontalDistance();
            boolean standing = ospeed < 0.01;
            if ((standing || (ov.x * dx + ov.z * dz) / ospeed < -0.2) && d < best) {
                best = d;
                blocker = other;
                blockerStanding = standing;
            }
        }
        if (blocker == null) {
            avoidStreak = 0;
            return;
        }
        // never dance forever: after a few avoidances in a row walk on and let vanilla pushing sort it out
        if (++avoidStreak > MAX_STREAK) {
            avoidStreak = 0;
            cooldownTicks = COOLDOWN_TICKS;
            return;
        }
        // step to the right of the walking direction (facing north, right is east)
        double rx = -dz, rz = dx;
        Vec3 side = new Vec3(pos.x + dx * 0.6 + rx * 0.9, pos.y, pos.z + dz * 0.6 + rz * 0.9);
        if (SmartRouting.isSafeStandPos(level, BlockPos.containing(side.x, pos.y + 0.1, side.z))) {
            sideTarget = side;
            sidestepTicks = SIDESTEP_TICKS;
            mob.getMoveControl().setWantedPosition(side.x, side.y, side.z, speedModifier);
        } else if (!blockerStanding && mob.getId() > blocker.getId()) {   // wait only for a walker, never for someone at work
            yieldTicks = YIELD_TICKS;
            mob.getMoveControl().setWantedPosition(pos.x, pos.y, pos.z, speedModifier);
        }
    }

    @Override
    public void stop() {
        super.stop();
        sidestepTicks = 0;
        yieldTicks = 0;
        avoidStreak = 0;
        sideTarget = null;
    }
}
