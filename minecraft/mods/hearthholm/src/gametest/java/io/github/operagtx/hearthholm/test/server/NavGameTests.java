package io.github.operagtx.hearthholm.test.server;

import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.goals.SettlerBrainGoal;
import io.github.operagtx.hearthholm.entity.ai.navigation.RouteCache;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.mixin.MobAccessor;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/**
 * Wave NAV1 server GameTests. The plate's top is y = 0 (dirt), settlers stand at y = 1. Every settler here has no
 * town and no brain (its {@code SettlerBrainGoal} is removed), so only the {@link MoveTo} under test moves it.
 */
final class NavGameTests {
    private NavGameTests() {}

    /** A 24-block walk with a road two blocks to the side: the walker keeps to the road most of the way. */
    static void roadPreference(GameTestHelper h) {
        for (int z = 3; z <= 27; z++) h.setBlock(at(h, 6, 0, z), Blocks.DIRT_PATH);
        for (int x = 4; x <= 6; x++) {
            h.setBlock(at(h, x, 0, 3), Blocks.DIRT_PATH);
            h.setBlock(at(h, x, 0, 27), Blocks.DIRT_PATH);
        }
        SettlerEntity s = settler(h, at(h, 4, 1, 3));
        MoveTo walk = MoveTo.block(h.absolutePos(at(h, 4, 1, 27)), 1.2).noHop();
        int[] steps = {0, 0};   // all ticks on the ground, ticks on the road
        h.succeedWhen(() -> {
            Task.Status st = walk.tick(s);
            trace(h, "R", s, walk);
            if (s.onGround()) {
                steps[0]++;
                if (h.getLevel().getBlockState(s.blockPosition().below()).is(Blocks.DIRT_PATH) || h.getLevel().getBlockState(s.blockPosition()).is(Blocks.DIRT_PATH)) steps[1]++;
            }
            if (st == Task.Status.FAILED) h.fail("the walker gave up");
            if (st != Task.Status.DONE) throw h.assertionException("still walking");
            double share = steps[1] / (double) Math.max(1, steps[0]);
            h.assertTrue(share >= 0.6, "the walker should keep to the road, road share " + share);
        });
    }

    /** A 57-block walk past two walls: a coarse route is planned once, cached, and reused backwards by a second walker. */
    static void longRouteCached(GameTestHelper h) {
        for (int z = 0; z <= 23; z++) {
            for (int y = 1; y <= 3; y++) {
                if (z < 18 || z > 19) h.setBlock(at(h, 20, y, z), Blocks.STONE_BRICKS);
                if (z < 3 || z > 4) h.setBlock(at(h, 44, y, z), Blocks.STONE_BRICKS);
            }
        }
        BlockPos a = at(h, 4, 1, 4), b = at(h, 60, 1, 20);
        RouteCache.reset();
        SettlerEntity first = settler(h, a);
        MoveTo go = MoveTo.block(h.absolutePos(b), 1.5).noHop();
        SettlerEntity[] second = {null};
        MoveTo[] back = {null};
        boolean[] state = {false, false, false};   // route seen, first arrived, second arrived
        int[] cacheSize = {0};
        h.succeedWhen(() -> {
            if (!state[1]) {
                trace(h, "L", first, go);
                Task.Status st = go.tick(first);
                if (go.route() != null) state[0] = true;
                if (st == Task.Status.FAILED) h.fail("the first walker gave up");
                if (st == Task.Status.DONE) {
                    if (!state[0]) h.fail("a coarse route should be planned for a long walk");
                    cacheSize[0] = RouteCache.size();
                    if (cacheSize[0] < 1) h.fail("the route should be cached");
                    second[0] = settler(h, b.north());
                    back[0] = MoveTo.block(h.absolutePos(a), 1.5).noHop();
                    state[1] = true;
                }
                throw h.assertionException("first walker on the way");
            }
            Task.Status st = back[0].tick(second[0]);
            if (st == Task.Status.FAILED) h.fail("the second walker gave up");
            if (st != Task.Status.DONE) throw h.assertionException("second walker on the way");
            h.assertTrue(RouteCache.size() == cacheSize[0], "the walk back should reuse the cached route, cache " + cacheSize[0] + " -> " + RouteCache.size());
        });
    }

    /** Two walkers meet head-on in a two-wide lane: they pass each other (one steps right) and both arrive. */
    static void crowdPass(GameTestHelper h) {
        for (int z = 3; z <= 28; z++) {
            for (int y = 1; y <= 2; y++) {
                h.setBlock(at(h, 10, y, z), Blocks.STONE_BRICKS);
                h.setBlock(at(h, 13, y, z), Blocks.STONE_BRICKS);
            }
        }
        SettlerEntity south = settler(h, at(h, 11, 1, 4)), north = settler(h, at(h, 11, 1, 27));
        MoveTo goS = MoveTo.block(h.absolutePos(at(h, 11, 1, 26)), 1.2).noHop();
        MoveTo goN = MoveTo.block(h.absolutePos(at(h, 11, 1, 5)), 1.2).noHop();
        boolean[] done = {false, false};
        h.succeedWhen(() -> {
            if (!done[0]) {
                trace(h, "S", south, goS);
                Task.Status st = goS.tick(south);
                if (st == Task.Status.FAILED) h.fail("the south-bound walker gave up");
                done[0] = st == Task.Status.DONE;
            }
            if (!done[1]) {
                trace(h, "N", north, goN);
                Task.Status st = goN.tick(north);
                if (st == Task.Status.FAILED) h.fail("the north-bound walker gave up");
                done[1] = st == Task.Status.DONE;
            }
            if (!done[0] || !done[1]) throw h.assertionException("walkers still passing");
        });
    }

    /**
     * A wall with a vanilla fence gate on the straight line and a wooden door 8 blocks aside, then a wall with a double
     * palisade gate: the walker never opens the fence gate (CLAUDE.md rule 4), goes through the door and the palisade
     * gate, and closes them behind it.
     */
    static void doorsAndGates(GameTestHelper h) {
        for (int x = 0; x <= 31; x++) {
            for (int y = 1; y <= 3; y++) {
                h.setBlock(at(h, x, y, 12), Blocks.STONE_BRICKS);
                h.setBlock(at(h, x, y, 20), Blocks.STONE_BRICKS);
            }
        }
        BlockPos gate = at(h, 4, 1, 12);
        h.setBlock(gate, Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(FenceGateBlock.FACING, Direction.SOUTH));
        h.setBlock(gate.above(), Blocks.AIR);
        h.setBlock(gate.above(2), Blocks.AIR);
        BlockPos door = at(h, 12, 1, 12);
        door(h, door, Blocks.OAK_DOOR, DoorHingeSide.LEFT);
        BlockPos pg1 = at(h, 4, 1, 20), pg2 = at(h, 5, 1, 20);
        door(h, pg1, ModBlocks.PALISADE_GATE, DoorHingeSide.LEFT);
        door(h, pg2, ModBlocks.PALISADE_GATE, DoorHingeSide.RIGHT);
        SettlerEntity s = settler(h, at(h, 4, 1, 4));
        MoveTo walk = MoveTo.block(h.absolutePos(at(h, 4, 1, 26)), 1.2).noHop();
        int[] after = {-1};
        h.succeedWhen(() -> {
            BlockState gs = h.getLevel().getBlockState(h.absolutePos(gate));
            if (gs.getValue(FenceGateBlock.OPEN)) h.fail("a settler opened a vanilla fence gate");
            if (after[0] < 0) {
                trace(h, "D", s, walk);
                Task.Status st = walk.tick(s);
                if (st == Task.Status.FAILED) h.fail("the walker gave up");
                if (st == Task.Status.DONE) after[0] = 0;
                throw h.assertionException("walking");
            }
            if (++after[0] < 60) throw h.assertionException("waiting for the doors to close");
            h.assertTrue(!open(h, door), "the wooden door should be closed behind the walker");
            h.assertTrue(!open(h, pg1) && !open(h, pg2), "the palisade gate should be closed behind the walker");
        });
    }

    // ---- helpers ----

    /** Relative y of the plate's top block (the framework places the structure one block lower than its origin). */
    static int floorY(GameTestHelper h) {
        for (int y = 2; y >= -3; y--) if (!h.getLevel().getBlockState(h.absolutePos(new BlockPos(1, y, 1))).isAir()) return y;
        throw h.assertionException("no plate");
    }

    /** rel position at plate-relative height dy (0 = the plate, 1 = where settlers stand). */
    static BlockPos at(GameTestHelper h, int x, int dy, int z) {
        return new BlockPos(x, floorY(h) + dy, z);
    }

    /** Every 20 ticks: where the walker is and what its navigation does (test log, prefix HHNAV). */
    static void trace(GameTestHelper h, String tag, SettlerEntity s, MoveTo walk) {
        if (!io.github.operagtx.hearthholm.entity.ai.navigation.RoutePlanner.DEBUG || s.tickCount % 20 != 0) return;
        var nav = s.getNavigation();
        var path = nav.getPath();
        System.out.println("HHNAV " + tag + " t=" + s.tickCount + " pos=" + h.relativePos(s.blockPosition()).toShortString()
                + " nav=" + (nav.isDone() ? "done" : "moving") + " path=" + (path == null ? "-" : path.getNextNodeIndex() + "/" + path.getNodeCount()
                + (path.getEndNode() == null ? "" : " end=" + h.relativePos(path.getEndNode().asBlockPos()).toShortString()) + " reach=" + path.canReach())
                + " route=" + (walk.route() == null ? "-" : walk.route().size()) + " speed=" + String.format("%.3f", s.getDeltaMovement().horizontalDistance()));
    }

    static SettlerEntity settler(GameTestHelper h, BlockPos rel) {
        ServerLevel l = h.getLevel();
        SettlerEntity s = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
        if (s == null) throw h.assertionException("no settler");
        s.setup(SettlerProfile.random(l.getRandom(), false), null);
        s.markArrived();
        BlockPos p = h.absolutePos(rel);
        s.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
        l.addFreshEntity(s);
        ((MobAccessor) s).hearthholm$goalSelector().removeAllGoals(g -> g instanceof SettlerBrainGoal);
        return s;
    }

    static void door(GameTestHelper h, BlockPos rel, Block block, DoorHingeSide hinge) {
        BlockState lower = block.defaultBlockState().setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.HINGE, hinge)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER).setValue(DoorBlock.OPEN, false);
        h.setBlock(rel, lower);
        h.setBlock(rel.above(), lower.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }

    static boolean open(GameTestHelper h, BlockPos rel) {
        return h.getLevel().getBlockState(h.absolutePos(rel)).getValue(DoorBlock.OPEN);
    }
}
