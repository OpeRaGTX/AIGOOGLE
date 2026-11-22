package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.goals.OpenFenceGateGoal;
import io.github.operagtx.hearthholm.entity.ai.jobs.BeekeeperJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.BuilderJob;
import io.github.operagtx.hearthholm.entity.ai.jobs.HerderJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.entity.ai.tasks.PlaceBlock;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.town.Tavern;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.bee.Bee;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.animal.sheep.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathComputationType;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end verification GameTest for Telegram Wave 3 + all prior fixes:
 * 1. PalisadeBlock is PathType.FENCE (never PathType.OPEN): Fisherman routes around solid palisade wall
 *    through the double PalisadeGateBlock without bouncing; Guard sallies out through gate and kills zombie;
 *    zombie cannot path through closed palisade gate.
 * 2. Vanilla FenceGateBlock NEVER opened by any NPC: Herder stays outside sealed cherry fence pen and uses
 *    6-block reach to pick up eggs, shear sheep, cull excess pigs, and feed/breed cows (0 escaped animals!).
 * 3. Builder-placed / existing-save apiary_marker auto-discovers & registers: Beekeeper immediately works
 *    on a builder-stamped bee_farm and harvests honeycomb over closed fence with 6-block reach (no "need_site"!).
 * 4. bee_farm hanging lanterns under bottom spruce slabs + automatic recovery from 99% "waiting_support"
 *    save state (replaces old top-slab with bottom-slab, hangs both lanterns, finishes to 100%).
 * 5. Custom furniture isPathfindable + Tavern roof-overhang / double-cherry-door entry + Chronicle 83 recipes.
 */
final class WaveFixesVerifyTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveFixesVerifyTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("FIXES FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static void placeDoubleDoor(ServerLevel sl, BlockPos westPos, BlockPos eastPos,
                                        net.minecraft.world.level.block.Block doorBlock, Direction facing) {
        BlockState lBot = doorBlock.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, DoorHingeSide.RIGHT)
                .setValue(DoorBlock.OPEN, false)
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
        BlockState lTop = lBot.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        BlockState rBot = doorBlock.defaultBlockState()
                .setValue(DoorBlock.FACING, facing)
                .setValue(DoorBlock.HINGE, DoorHingeSide.LEFT)
                .setValue(DoorBlock.OPEN, false)
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
        BlockState rTop = rBot.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER);
        sl.setBlock(westPos, lBot, 2);
        sl.setBlock(westPos.above(), lTop, 2);
        sl.setBlock(eastPos, rBot, 2);
        sl.setBlock(eastPos.above(), rTop, 2);
    }

    private static void suppressBrain(SettlerEntity e) {
        e.addTestGoal(new net.minecraft.world.entity.ai.goal.Goal() {
            { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
            @Override public boolean canUse() { return true; }
            @Override public boolean canContinueToUse() { return true; }
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("FIXES VERIFY TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 6000");

        // =========================================================================
        // SCENARIO 1: PalisadeBlock pathfinding + Double PalisadeGate + Fisherman & Guard
        // =========================================================================
        final BlockPos[] palBaseRef = new BlockPos[1];
        final BlockPos[] palGateLRef = new BlockPos[1];
        final BlockPos[] palGateRRef = new BlockPos[1];
        final SettlerEntity[] fisherRef = new SettlerEntity[1];
        final MoveTo[] fisherTaskRef = new MoveTo[1];
        final SettlerEntity[] guardRef = new SettlerEntity[1];
        final Zombie[] zombieRef = new Zombie[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos base = O.offset(34, 0, -28);
            palBaseRef[0] = base;

            for (int dx = -4; dx <= 16; dx++) {
                for (int dz = -4; dz <= 16; dz++) {
                    sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 5; dy++) {
                        sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Palisade fort [0..10] x [0..6] with double PalisadeGate at x=7..8, z=6
            for (int x = 0; x <= 10; x++) {
                for (int z = 0; z <= 6; z++) {
                    if (x == 0 || x == 10 || z == 0 || z == 6) {
                        if (z == 6 && (x == 7 || x == 8)) continue;
                        sl.setBlock(base.offset(x, 0, z), ModBlocks.PALISADE.defaultBlockState(), 2);
                        sl.setBlock(base.offset(x, 1, z), ModBlocks.PALISADE.defaultBlockState(), 2);
                    }
                }
            }
            BlockPos gL = base.offset(7, 0, 6);
            BlockPos gR = base.offset(8, 0, 6);
            palGateLRef[0] = gL;
            palGateRRef[0] = gR;
            placeDoubleDoor(sl, gL, gR, ModBlocks.PALISADE_GATE, Direction.SOUTH);

            // Unit check: PalisadeBlock MUST NOT be pathfindable!
            check(!ModBlocks.PALISADE.defaultBlockState().isPathfindable(PathComputationType.LAND),
                    "PalisadeBlock must NOT be pathfindable");

            // Spawn Fisherman behind SOLID palisade wall at x=2, z=4 -> target OUTSIDE directly across wall at x=2, z=9!
            // With PalisadeBlock fixed as PathType.FENCE, A* immediately routes east to gate (x=7..8) and exits with NO wall-bouncing!
            SettlerEntity fisher = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            fisher.setup(SettlerProfile.random(sl.getRandom()), st.id);
            fisher.markArrived();
            fisher.setProfession(Professions.FISHER);
            fisher.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.FISHING_ROD));
            fisher.setPos(base.getX() + 2.5, base.getY(), base.getZ() + 4.5);
            suppressBrain(fisher);
            sl.addFreshEntity(fisher);
            fisherRef[0] = fisher;
            fisherTaskRef[0] = MoveTo.block(base.offset(2, 0, 9), 1.5).noHop();

            // Spawn Guard inside fort + Zombie outside behind solid wall
            SettlerEntity guard = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            guard.setup(SettlerProfile.random(sl.getRandom()), st.id);
            guard.markArrived();
            guard.setProfession(Professions.GUARD);
            guard.setShift(SettlerEntity.SHIFT_ALWAYS);
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            guard.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            guard.setPos(base.getX() + 7.5, base.getY(), base.getZ() + 2.5);
            sl.addFreshEntity(guard);
            guardRef[0] = guard;

            Zombie z = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            z.setPos(base.getX() + 7.5, base.getY(), base.getZ() + 10.5);
            sl.addFreshEntity(z);
            zombieRef[0] = z;

            Path zombiePath = z.getNavigation().createPath(base.offset(7, 0, 2), 0);
            boolean zombieCanReach = zombiePath != null && zombiePath.canReach();
            log("FIXES S1: zombieCanReachThroughClosedPalisadeGate=" + zombieCanReach);
            check(!zombieCanReach, "Zombie must NOT path through closed PalisadeGateBlock");

            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() + 12.5, base.getY() + 6.5, base.getZ() + 13.5, Set.of(), 145f, 30f, false);
        });

        sp.getConnection().waitForChunksRender();
        final boolean[] fisherArrived = {false};
        final boolean[] palisadeOpened = {false};
        final boolean[] guardExited = {false};
        final boolean[] zombieKilled = {false};
        final boolean[] shotS1 = {false};
        for (int step = 0; step < 90; step++) {
            ctx.waitTicks(3);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                if (!fisherArrived[0] && fisherTaskRef[0] != null) {
                    if (fisherTaskRef[0].tick(fisherRef[0]) == Task.Status.DONE) {
                        fisherArrived[0] = true;
                    }
                }
                BlockState sL = sl.getBlockState(palGateLRef[0]);
                BlockState sR = sl.getBlockState(palGateRRef[0]);
                if ((sL.getBlock() instanceof DoorBlock && sL.getValue(DoorBlock.OPEN))
                        || (sR.getBlock() instanceof DoorBlock && sR.getValue(DoorBlock.OPEN))) {
                    palisadeOpened[0] = true;
                }
                if (guardRef[0].getZ() > palGateLRef[0].getZ() + 0.5) guardExited[0] = true;
                if (!zombieRef[0].isAlive()) zombieKilled[0] = true;
            });
            if (!shotS1[0] && (guardExited[0] || fisherArrived[0])) {
                ctx.takeScreenshot("hh_w3_01_palisade_pathing");
                shotS1[0] = true;
            }
            if (fisherArrived[0] && guardExited[0] && zombieKilled[0]) break;
        }
        if (!shotS1[0]) ctx.takeScreenshot("hh_w3_01_palisade_pathing");
        log("FIXES S1 RESULT: fisherRoutedAroundPalisade=" + fisherArrived[0]
                + " palisadeOpened=" + palisadeOpened[0] + " guardExited=" + guardExited[0] + " zombieKilled=" + zombieKilled[0]);
        check(fisherArrived[0], "Fisherman must route cleanly around solid PalisadeBlock wall through PalisadeGateBlock (noHop)");
        check(palisadeOpened[0], "PalisadeGateBlock must open for settlers");
        check(guardExited[0] && zombieKilled[0], "Guard must exit through PalisadeGateBlock and kill zombie outside");

        // =========================================================================
        // SCENARIO 2: Vanilla FenceGateBlock NEVER opened + Herder 6-block reach over closed fence
        // =========================================================================
        final BlockPos[] penGateRef = new BlockPos[1];
        final BlockPos[] penMinRef = new BlockPos[1];
        final BlockPos[] penMaxRef = new BlockPos[1];
        final SettlerEntity[] herderRef = new SettlerEntity[1];
        final List<Cow> cowsRef = new ArrayList<>();
        final List<Pig> pigsRef = new ArrayList<>();
        final Sheep[] sheepRef = new Sheep[1];
        final boolean[] gateEverOpened = {false};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos base = O.offset(34, 0, -4);
            penMinRef[0] = base.offset(1, 0, 1);
            penMaxRef[0] = base.offset(7, 2, 5);

            for (int dx = -3; dx <= 11; dx++) {
                for (int dz = -3; dz <= 10; dz++) {
                    sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 4; dy++) {
                        sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            // Sealed cherry fence pen [0..8] x [0..6] with closed CHERRY_FENCE_GATE at x=4, z=6
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 6; z++) {
                    if (x == 0 || x == 8 || z == 0 || z == 6) {
                        if (z == 6 && x == 4) continue;
                        sl.setBlock(base.offset(x, 0, z), Blocks.CHERRY_FENCE.defaultBlockState(), 2);
                    }
                }
            }
            BlockPos gatePos = base.offset(4, 0, 6);
            penGateRef[0] = gatePos;
            BlockState closedGate = Blocks.CHERRY_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.NORTH)
                    .setValue(FenceGateBlock.OPEN, false);
            sl.setBlock(gatePos, closedGate, 3);
            check(!OpenFenceGateGoal.isSupportedBarrier(closedGate),
                    "Vanilla FenceGateBlock must NEVER be opened by OpenFenceGateGoal");

            // Place herd_marker OUTSIDE the pen right next to the fence and register it
            BlockPos herdMarkerPos = base.offset(4, 0, 7);
            sl.setBlock(herdMarkerPos, ModBlocks.HERD_MARKER.defaultBlockState(), 3);
            SettlementService.onWorkSitePlaced(sl, herdMarkerPos, null);
            if (sl.getBlockEntity(herdMarkerPos) instanceof WorkSiteBlockEntity w) {
                // Set pig quota = 2 (we spawn 3 pigs so 1 excess must be culled!), cow quota = 4 (breed 2 cows!)
                int pigIdx = io.github.operagtx.hearthholm.worksite.WorkSiteTypes.HERD_ANIMALS.indexOf("pig");
                w.setOption("animal", pigIdx);
                w.setOption("herd_limit", 2);
                int cowIdx = io.github.operagtx.hearthholm.worksite.WorkSiteTypes.HERD_ANIMALS.indexOf("cow");
                w.setOption("animal", cowIdx);
                w.setOption("herd_limit", 4);
            }

            // Inside the closed pen (2-4 blocks past the fence): 2 cows, 3 pigs, 1 woolly sheep, 2 chicken eggs!
            for (int i = 0; i < 2; i++) {
                Cow c = EntityTypes.COW.create(sl, EntitySpawnReason.COMMAND);
                c.setPos(base.getX() + 3.0 + i * 2.0, base.getY(), base.getZ() + 3.5);
                sl.addFreshEntity(c);
                cowsRef.add(c);
            }
            for (int i = 0; i < 3; i++) {
                Pig pig = EntityTypes.PIG.create(sl, EntitySpawnReason.COMMAND);
                pig.setPos(base.getX() + 2.5 + i * 1.5, base.getY(), base.getZ() + 4.2);
                sl.addFreshEntity(pig);
                pigsRef.add(pig);
            }
            Sheep sheep = EntityTypes.SHEEP.create(sl, EntitySpawnReason.COMMAND);
            sheep.setPos(base.getX() + 5.5, base.getY(), base.getZ() + 4.0);
            sl.addFreshEntity(sheep);
            sheepRef[0] = sheep;

            sl.addFreshEntity(new ItemEntity(sl, base.getX() + 4.5, base.getY() + 0.2, base.getZ() + 3.5, new ItemStack(Items.EGG, 2)));

            // Spawn Herder OUTSIDE the closed pen with shears, iron sword, and wheat
            SettlerEntity herder = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            herder.setup(SettlerProfile.random(sl.getRandom()), st.id);
            herder.markArrived();
            herder.setProfession(Professions.HERDER);
            herder.inventory().addItem(new ItemStack(Items.SHEARS, 1));
            herder.inventory().addItem(new ItemStack(Items.IRON_SWORD, 1));
            herder.inventory().addItem(new ItemStack(Items.WHEAT, 8));
            herder.setPos(base.getX() + 4.5, base.getY(), base.getZ() + 7.5);
            sl.addFreshEntity(herder);
            herderRef[0] = herder;

            // Verify Herder CANNOT path inside through the closed cherry fence gate
            Path intoPen = herder.getNavigation().createPath(base.offset(4, 0, 3), 0);
            check(intoPen == null || !intoPen.canReach(), "Settler must NOT path through closed vanilla FenceGateBlock");

            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() + 4.5, base.getY() + 5.0, base.getZ() + 12.0, Set.of(), 180f, 34f, false);
        });

        sp.getConnection().waitForChunksRender();
        for (int step = 0; step < 50; step++) {
            ctx.waitTicks(4);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                BlockState gs = sl.getBlockState(penGateRef[0]);
                if (gs.getBlock() instanceof FenceGateBlock && gs.getValue(FenceGateBlock.OPEN)) {
                    gateEverOpened[0] = true;
                }
            });
        }
        final int[] herderEggs = {0};
        final int[] eggsLeftOnGround = {0};
        final boolean[] sheepSheared = {false};
        final int[] pigsAlive = {0};
        final boolean[] cowsBred = {false};
        final int[] escaped = {0};
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            herderEggs[0] = herderRef[0].count(s -> s.is(Items.EGG));
            // Herder may have already picked up AND delivered the eggs to storage — count storage too!
            for (var c : io.github.operagtx.hearthholm.settlement.Storage.resolve(sl, st.storagePositions())) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack s = c.getItem(i);
                    if (s.is(Items.EGG)) herderEggs[0] += s.getCount();
                }
            }
            for (ItemEntity ie : sl.getEntitiesOfClass(ItemEntity.class, new net.minecraft.world.phys.AABB(penMinRef[0]).inflate(8),
                    e -> e.isAlive() && e.getItem().is(Items.EGG))) {
                eggsLeftOnGround[0] += ie.getItem().getCount();
            }
            sheepSheared[0] = sheepRef[0].isSheared();
            for (Pig pig : pigsRef) if (pig.isAlive()) pigsAlive[0]++;
            for (Cow c : cowsRef) if (c.isInLove() || c.getAge() > 0) cowsBred[0] = true;
            if (!sl.getEntitiesOfClass(Cow.class, new net.minecraft.world.phys.AABB(penMinRef[0]).inflate(8), Cow::isBaby).isEmpty()) {
                cowsBred[0] = true;
            }
            BlockPos mn = penMinRef[0], mx = penMaxRef[0];
            for (Cow c : cowsRef) if (c.isAlive() && (c.getX() < mn.getX() - 0.5 || c.getX() > mx.getX() + 1.5 || c.getZ() < mn.getZ() - 0.5 || c.getZ() > mx.getZ() + 1.5)) escaped[0]++;
            for (Pig pig : pigsRef) if (pig.isAlive() && (pig.getX() < mn.getX() - 0.5 || pig.getX() > mx.getX() + 1.5 || pig.getZ() < mn.getZ() - 0.5 || pig.getZ() > mx.getZ() + 1.5)) escaped[0]++;
        });
        ctx.takeScreenshot("hh_w3_02_herder_closed_pen");
        log("FIXES S2 RESULT: gateEverOpened=" + gateEverOpened[0] + " escaped=" + escaped[0]
                + " eggsCollected=" + herderEggs[0] + " eggsLeftOnGround=" + eggsLeftOnGround[0]
                + " sheepSheared=" + sheepSheared[0] + " pigsAlive=" + pigsAlive[0] + " cowsBred=" + cowsBred[0]);
        check(!gateEverOpened[0], "Vanilla cherry fence gate must NEVER be opened by Herder!");
        check(escaped[0] == 0, "Zero animals must escape closed pen");
        check(herderEggs[0] >= 2 && eggsLeftOnGround[0] == 0, "Herder must pick up eggs over closed fence (6-block reach)");
        check(sheepSheared[0], "Herder must shear sheep over closed fence (6-block reach)");
        check(pigsAlive[0] <= 2, "Herder must cull excess pig over closed fence (6-block reach, alive=" + pigsAlive[0] + ")");
        check(cowsBred[0], "Herder must feed/breed cows over closed fence (6-block reach)");

        // =========================================================================
        // SCENARIO 3: Builder-placed apiary_marker auto-registration + Beekeeper working over closed fence
        // =========================================================================
        final BlockPos[] beeOriginRef = new BlockPos[1];
        final SettlerEntity[] beekeeperRef = new SettlerEntity[1];
        final BlockPos[] apiaryGateRef = new BlockPos[1];
        final boolean[] apiaryGateOpened = {false};

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos origin = O.offset(-22, 0, -14);
            beeOriginRef[0] = origin;

            for (int dx = -8; dx <= 8; dx++) {
                for (int dz = -2; dz <= 14; dz++) {
                    sl.setBlock(origin.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 6; dy++) {
                        sl.setBlock(origin.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Stamp bee_farm directly via level.setBlock (bypassing setPlacedBy — exact existing-save/builder scenario!)
            Blueprint beeBp = BlueprintLibrary.get(Hearthholm.id("bee_farm"));
            check(beeBp != null, "bee_farm blueprint must exist");
            if (beeBp != null) {
                for (Blueprint.BuildOp op : beeBp.ops(origin, Direction.SOUTH)) {
                    if (op.clear()) continue;
                    BlockState bs = op.state();
                    if (bs.getBlock() instanceof BeehiveBlock) {
                        bs = bs.setValue(BeehiveBlock.HONEY_LEVEL, BeehiveBlock.MAX_HONEY_LEVELS);
                    }
                    sl.setBlock(op.pos(), bs, 2);
                    if (bs.getBlock() instanceof FenceGateBlock) {
                        apiaryGateRef[0] = op.pos().immutable();
                    }
                }
            }
            // Deliberately make sure settlement.sites has NO apiary site registered yet (reproduces MSG 255/257!)
            st.sites.removeIf(r -> r.type().equals(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.APIARY_ID));

            // Spawn 3 bees around hives
            for (int i = 0; i < 3; i++) {
                Bee b = EntityTypes.BEE.create(sl, EntitySpawnReason.COMMAND);
                b.setPos(origin.getX() - 2 + i * 2, origin.getY() + 1.5, origin.getZ() + 4.5);
                sl.addFreshEntity(b);
            }

            // Spawn Beekeeper outside the bee_farm fence with shears + flowers
            SettlerEntity bk = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            bk.setup(SettlerProfile.random(sl.getRandom()), st.id);
            bk.markArrived();
            bk.setProfession(Professions.BEEKEEPER);
            bk.inventory().addItem(new ItemStack(Items.SHEARS, 1));
            bk.inventory().addItem(new ItemStack(Items.POPPY, 6));
            bk.setPos(origin.getX() + 6.5, origin.getY(), origin.getZ() + 4.5);
            sl.addFreshEntity(bk);
            beekeeperRef[0] = bk;

            ServerPlayer p = player(server);
            p.teleportTo(sl, origin.getX() + 8.5, origin.getY() + 5.5, origin.getZ() + 12.5, Set.of(), 145f, 28f, false);
        });

        sp.getConnection().waitForChunksRender();
        for (int step = 0; step < 55; step++) {
            ctx.waitTicks(4);
            sp.getServer().runOnServer(server -> {
                if (apiaryGateRef[0] != null) {
                    BlockState gs = server.overworld().getBlockState(apiaryGateRef[0]);
                    if (gs.getBlock() instanceof FenceGateBlock && gs.getValue(FenceGateBlock.OPEN)) {
                        apiaryGateOpened[0] = true;
                    }
                }
            });
        }
        final boolean[] apiaryRegistered = {false};
        final int[] harvestedHoneycomb = {0};
        final String[] bkStatus = {""};
        sp.getServer().runOnServer(server -> {
            Settlement st = SettlementManager.get(server).all().iterator().next();
            apiaryRegistered[0] = !st.sitesOf(io.github.operagtx.hearthholm.worksite.WorkSiteTypes.APIARY_ID).isEmpty();
            harvestedHoneycomb[0] = beekeeperRef[0].count(s -> s.is(Items.HONEYCOMB));
            // Also count honeycomb deposited in nearby chests or warehouse
            ServerLevel sl = server.overworld();
            for (BlockPos p : BlockPos.betweenClosed(beeOriginRef[0].offset(-6, -1, 0), beeOriginRef[0].offset(6, 2, 12))) {
                if (sl.getBlockEntity(p) instanceof net.minecraft.world.Container c) {
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        ItemStack s = c.getItem(i);
                        if (s.is(Items.HONEYCOMB)) harvestedHoneycomb[0] += s.getCount();
                    }
                }
            }
            bkStatus[0] = beekeeperRef[0].status().getString();
        });
        ctx.takeScreenshot("hh_w3_03_beekeeper_autoreg");
        log("FIXES S3 RESULT: apiaryAutoRegistered=" + apiaryRegistered[0] + " harvestedHoneycomb=" + harvestedHoneycomb[0]
                + " apiaryGateOpened=" + apiaryGateOpened[0] + " status='" + bkStatus[0] + "'");
        check(apiaryRegistered[0], "Builder-placed apiary_marker MUST auto-register in settlement.sites");
        check(harvestedHoneycomb[0] >= 3, "Beekeeper must harvest honeycomb over closed fence (got " + harvestedHoneycomb[0] + ")");
        check(!apiaryGateOpened[0], "Beekeeper must NOT open vanilla fence gate");

        // =========================================================================
        // SCENARIO 4: bee_farm hanging lanterns support & 99% "waiting_support" recovery (MSG 258)
        // =========================================================================
        final BlockPos[] buildOriginRef = new BlockPos[1];
        final SettlerEntity[] builderRef = new SettlerEntity[1];
        final List<BlockPos> hangingLanternPositions = new ArrayList<>();

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos origin = O.offset(-22, 0, 8);
            buildOriginRef[0] = origin;

            for (int dx = -8; dx <= 8; dx++) {
                for (int dz = -2; dz <= 14; dz++) {
                    sl.setBlock(origin.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 6; dy++) {
                        sl.setBlock(origin.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            Blueprint beeBp = BlueprintLibrary.get(Hearthholm.id("bee_farm"));
            List<Blueprint.BuildOp> ops = beeBp.ops(origin, Direction.SOUTH);

            // Simulate the user's EXACT 99% stuck save:
            // Place all non-hanging-lantern blocks, and intentionally put OLD buggy spruce_slab[type=top] above the 2 hanging lanterns!
            int firstHangingIdx = ops.size() - 1;
            for (int idx = 0; idx < ops.size(); idx++) {
                Blueprint.BuildOp op = ops.get(idx);
                if (op.clear()) continue;
                if (op.state().getBlock() instanceof LanternBlock && op.state().getValue(LanternBlock.HANGING)) {
                    hangingLanternPositions.add(op.pos().immutable());
                    firstHangingIdx = Math.min(firstHangingIdx, idx);
                    continue; // Leave unplaced!
                }
                sl.setBlock(op.pos(), op.state(), 2);
            }
            check(hangingLanternPositions.size() == 2, "bee_farm must have 2 hanging lanterns");
            // Corrupt the 2 slabs directly above the hanging lanterns to OLD type=top (exact state in user's 99% save!)
            for (BlockPos lp : hangingLanternPositions) {
                sl.setBlock(lp.above(), Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), 2);
                check(!PlaceBlock.hasSupport(sl, lp, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true)),
                        "Sanity check: hanging lantern cannot survive under type=top slab");
            }

            // Enqueue the 99% project into buildQueue!
            st.buildQueue.clear();
            BuildProject proj = new BuildProject(UUID.randomUUID(), beeBp.id(), origin, Direction.SOUTH, firstHangingIdx, true);
            st.buildQueue.add(proj);

            SettlerEntity builder = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            builder.setup(SettlerProfile.random(sl.getRandom()), st.id);
            builder.markArrived();
            builder.setProfession(Professions.BUILDER);
            builder.inventory().addItem(new ItemStack(Items.IRON_AXE, 1));
            builder.inventory().addItem(new ItemStack(Items.SPRUCE_SLAB, 8));
            builder.inventory().addItem(new ItemStack(Items.LANTERN, 4));
            builder.setPos(origin.getX() + 0.5, origin.getY(), origin.getZ() + 4.5);
            sl.addFreshEntity(builder);
            builderRef[0] = builder;

            ServerPlayer p = player(server);
            p.teleportTo(sl, origin.getX() + 0.5, origin.getY() + 2.2, origin.getZ() + 8.5, Set.of(), 180f, 5f, false);
        });

        sp.getConnection().waitForChunksRender();
        for (int step = 0; step < 65; step++) {
            ctx.waitTicks(4);
            final boolean[] finished = {false};
            sp.getServer().runOnServer(server -> {
                Settlement st = SettlementManager.get(server).all().iterator().next();
                if (st.buildQueue.isEmpty()) finished[0] = true;
            });
            if (finished[0]) break;
        }
        final boolean[] queueDone = {false};
        final int[] hangingPlaced = {0};
        sp.getServer().runOnServer(server -> {
            Settlement st = SettlementManager.get(server).all().iterator().next();
            queueDone[0] = st.buildQueue.isEmpty();
            ServerLevel sl = server.overworld();
            for (BlockPos lp : hangingLanternPositions) {
                BlockState stL = sl.getBlockState(lp);
                if (stL.getBlock() instanceof LanternBlock && stL.getValue(LanternBlock.HANGING)) {
                    hangingPlaced[0]++;
                }
            }
        });
        ctx.takeScreenshot("hh_w3_04_beefarm_100pct");
        log("FIXES S4 RESULT: queueFinished100Pct=" + queueDone[0] + " hangingLanternsPlaced=" + hangingPlaced[0] + "/2"
                + " builderStatus='" + builderRef[0].status().getString() + "'");
        check(queueDone[0], "Builder MUST recover from 99% waiting_support, replace top-slab with bottom-slab, and complete bee_farm to 100%");
        check(hangingPlaced[0] == 2, "Both hanging lanterns must be cleanly hung under bottom spruce slabs (" + hangingPlaced[0] + "/2)");

        // =========================================================================
        // SCENARIO 5: Furniture pathfinding + Tavern double doors & overhang + Chronicle 83 recipes
        // =========================================================================
        final BlockPos[] tavBaseRef = new BlockPos[1];
        final List<BlockPos> chairsRef = new ArrayList<>();
        final List<SettlerEntity> patronsRef = new ArrayList<>();
        final List<MoveTo> patronTasks = new ArrayList<>();

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();

            // Verify solid custom blocks are NOT pathfindable while flat rugs & work markers stay passable
            check(!ModBlocks.LONG_TABLE.defaultBlockState().isPathfindable(PathComputationType.LAND), "LongTable must not be pathfindable");
            check(!ModBlocks.FLOWER_BOX.defaultBlockState().isPathfindable(PathComputationType.LAND), "FlowerBox must not be pathfindable");
            check(!ModBlocks.TOWN_HALL_DESK.defaultBlockState().isPathfindable(PathComputationType.LAND), "TownHallDesk must not be pathfindable");
            check(ModBlocks.RUG_RED.defaultBlockState().isPathfindable(PathComputationType.LAND), "Flat rug must remain pathfindable");
            check(ModBlocks.APIARY_MARKER.defaultBlockState().isPathfindable(PathComputationType.LAND), "WorkSite marker must remain pathfindable");

            BlockPos base = O.offset(34, 0, 18);
            tavBaseRef[0] = base;

            for (int dx = -4; dx <= 14; dx++) {
                for (int dz = -4; dz <= 14; dz++) {
                    sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 7; dy++) {
                        sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 6; z++) {
                    sl.setBlock(base.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                    if (x == 0 || x == 8 || z == 0 || z == 6) {
                        if (z == 6 && (x == 4 || x == 5)) continue;
                        for (int y = 0; y <= 2; y++) {
                            sl.setBlock(base.offset(x, y, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                        }
                    }
                }
            }
            for (int x = -1; x <= 9; x++) {
                for (int z = -1; z <= 7; z++) {
                    sl.setBlock(base.offset(x, 3, z), Blocks.OAK_SLAB.defaultBlockState(), 2);
                    if (z == -1 || z == 7) {
                        sl.setBlock(base.offset(x, 4, z), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.BOTTOM), 2);
                    }
                }
            }
            // Flower box right outside wall + outdoor porch stair + roof stair
            sl.setBlock(base.offset(2, 0, 7), Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.BOTTOM), 2);
            sl.setBlock(base.offset(6, 0, 7), ModBlocks.FLOWER_BOX.defaultBlockState(), 2);
            placeDoubleDoor(sl, base.offset(4, 0, 6), base.offset(5, 0, 6), Blocks.CHERRY_DOOR, Direction.SOUTH);

            sl.setBlock(base.offset(4, 0, 1), ModBlocks.TAVERN_KEG.defaultBlockState(), 3);
            BlockPos c1 = base.offset(2, 0, 2), c2 = base.offset(4, 0, 3), c3 = base.offset(6, 0, 2);
            sl.setBlock(c1, ModBlocks.CHAIR.defaultBlockState(), 3);
            sl.setBlock(c2, ModBlocks.CHAIR.defaultBlockState(), 3);
            sl.setBlock(c3, ModBlocks.CHAIR.defaultBlockState(), 3);
            chairsRef.addAll(List.of(c1, c2, c3));

            check(!Tavern.isSeat(sl, base.offset(2, 0, 7)), "Outdoor porch stair must NOT be a tavern seat");
            check(!Tavern.isSeat(sl, base.offset(4, 4, 7)), "Roof stair must NOT be a tavern seat");
            check(Tavern.isSeat(sl, c1), "Indoor chair MUST be a tavern seat");

            BlockPos[] starts = { base.offset(2, 0, -1), base.offset(4, 0, -1), base.offset(6, 0, -1) };
            for (int i = 0; i < 3; i++) {
                SettlerEntity pat = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
                pat.setup(SettlerProfile.random(sl.getRandom()), st.id);
                pat.markArrived();
                suppressBrain(pat);
                pat.setPos(starts[i].getX() + 0.5, starts[i].getY(), starts[i].getZ() + 0.5);
                sl.addFreshEntity(pat);
                patronsRef.add(pat);
                patronTasks.add(MoveTo.block(chairsRef.get(i), 1.35).noHop());
            }
        });

        sp.getConnection().waitForChunksRender();
        final boolean[] patronArrived = {false, false, false};
        for (int step = 0; step < 90; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                for (int i = 0; i < 3; i++) {
                    if (patronArrived[i]) continue;
                    if (patronTasks.get(i).tick(patronsRef.get(i)) == Task.Status.DONE) {
                        patronArrived[i] = true;
                        SeatEntity.sit(server.overworld(), chairsRef.get(i), patronsRef.get(i), 0.5);
                    }
                }
            });
            if (patronArrived[0] && patronArrived[1] && patronArrived[2]) break;
        }
        sp.getServer().runOnServer(server -> {
            BlockPos base = tavBaseRef[0];
            player(server).teleportTo(server.overworld(), base.getX() + 4.5, base.getY() + 2.2, base.getZ() + 5.6, Set.of(), 180f, 18f, false);
        });
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_w3_05_tavern_and_furniture");
        int arrivedCount = (patronArrived[0] ? 1 : 0) + (patronArrived[1] ? 1 : 0) + (patronArrived[2] ? 1 : 0);
        log("FIXES S5 RESULT: tavernPatronsArrived=" + arrivedCount + "/3");
        check(arrivedCount == 3, "All 3 patrons must enter tavern around overhang & flower boxes (" + arrivedCount + "/3)");

        ctx.runOnClient(mc -> {
            List<ChronicleScreen.Entry> entries = ChronicleScreen.recipes();
            check(entries.size() >= 83, "Chronicle must load all 83 recipes (got " + entries.size() + ")");
        });

        log("FIXES VERIFY RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveFixesVerifyTest failed: " + FAILS);
        }
    }
}
