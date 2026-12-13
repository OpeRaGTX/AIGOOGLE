package io.github.operagtx.hearthholm.entity.ai.navigation;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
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

    // ---- PERF1: path budget, failure cache, stats -------------------------------------------------

    private @Nullable java.util.Set<BlockPos> failTargets;
    private @Nullable BlockPos failFrom;
    private @Nullable Path failPath;
    private long failUntil;
    private int recomputeWait;

    /**
     * PERF1: every real A* search is timed and counted (per town, for {@code /hearthholm perf}) and spends the server-wide
     * path budget. A search that cannot reach its goal (it explores every node it may before giving up - the most expensive
     * kind) is remembered for a second: asking again for the same goal from
     * (almost) the same block gets the same answer at once instead of the same expensive failure.
     */
    @Override
    protected @Nullable Path createPath(java.util.Set<BlockPos> targets, int radiusOffset, boolean above, int reachRange, float maxPathLength) {
        if (level.isClientSide() || !(mob instanceof SettlerEntity s) || !(level instanceof net.minecraft.server.level.ServerLevel sl)
                || targets.isEmpty() || !canUpdatePath() || mob.getY() < level.getMinY()) {
            return super.createPath(targets, radiusOffset, above, reachRange, maxPathLength);
        }
        if (path != null && !path.isDone() && targets.contains(getTargetPos())) return path;   // vanilla reuse: no search
        long now = level.getGameTime();
        BlockPos from = mob.blockPosition();
        if (failPath != null && now < failUntil && from.distManhattan(failFrom) <= 1 && targets.equals(failTargets)) {
            io.github.operagtx.hearthholm.perf.PathStats.cached(s);
            return failPath.copy();
        }
        long t0 = System.nanoTime();
        Path p = super.createPath(targets, radiusOffset, above, reachRange, maxPathLength);
        long dt = System.nanoTime() - t0;
        io.github.operagtx.hearthholm.perf.PathBudget.spent(sl, dt);
        boolean ok = p != null && p.canReach();
        io.github.operagtx.hearthholm.perf.PathStats.search(s, dt, ok);
        if (!ok && p != null) {   // no way to the goal (a partial path at best): the same question from here gets the same answer
            failTargets = java.util.Set.copyOf(targets);
            failFrom = from;
            failPath = p.copy();
            failUntil = now + 20;
        } else {
            failPath = null;
        }
        return p;
    }

    /**
     * PERF1: a block changed next to the path. Vanilla re-plans at once; under a spent budget a working settler keeps
     * its old path a few ticks longer (vanilla's own delayed-recompute flag) - at most {@code pathMaxWaitTicks}.
     */
    @Override
    public void recomputePath() {
        if (!level.isClientSide() && mob instanceof SettlerEntity s && getTargetPos() != null
                && !io.github.operagtx.hearthholm.perf.PathBudget.allow(s, io.github.operagtx.hearthholm.perf.PathBudget.urgent(s), recomputeWait)) {
            recomputeWait++;
            hasDelayedRecomputation = true;
            return;
        }
        if (recomputeWait > 0 && mob instanceof SettlerEntity s) io.github.operagtx.hearthholm.perf.PathStats.waited(s, recomputeWait);
        recomputeWait = 0;
        super.recomputePath();
    }

    /**
     * PERF1: vanilla re-plans when a block changes anywhere in a big sphere around the path, so every chopped log, tilled
     * field or placed brick made all nearby walkers search again (half of all path searches in the load test). A settler
     * re-plans only when the block that changed touches what is left of its path: the floor, the feet or head space of
     * a node, or a block right beside it. A door or gate that swings never counts (settlers open doors; they never use
     * fence gates either way).
     */
    @Override
    public boolean shouldRecomputePath(BlockPos pos) {
        if (!super.shouldRecomputePath(pos)) return false;
        if (!(mob instanceof SettlerEntity) || path == null) return true;
        var block = level.getBlockState(pos).getBlock();
        if (block instanceof net.minecraft.world.level.block.DoorBlock   // palisade gates are doors too
                || block instanceof net.minecraft.world.level.block.FenceGateBlock) return false;
        for (int i = Math.max(0, path.getNextNodeIndex() - 1); i < path.getNodeCount(); i++) {
            Node n = path.getNode(i);
            int dy = pos.getY() - n.y;
            if (Math.abs(n.x - pos.getX()) <= 1 && Math.abs(n.z - pos.getZ()) <= 1 && dy >= -1 && dy <= 2) return true;
        }
        return false;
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
