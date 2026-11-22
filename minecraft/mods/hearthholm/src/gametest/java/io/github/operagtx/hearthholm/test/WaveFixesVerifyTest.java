package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.client.screen.ConstructionScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.town.Tavern;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.animal.pig.Pig;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.pathfinder.Path;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Comprehensive verification GameTest for Telegram Bug Waves 1 & 2 (MSG 240-246):
 * 1. Double PalisadeGateBlock: zombie blocked, guard senses zombie outside wall, opens double palisade gate, kills zombie.
 * 2. FenceGateBlock axis preservation: Herder/settler approaching cherry fence gate from the SIDE never rotates it 90 deg; animals stay penned.
 * 3. Non-oscillating MoveTo + SmartRouting + Double Cherry Doors + Tavern roof/outdoor stair rejection.
 * 4. bee_farm blueprint (dirt instead of grass_block, merged "any flower" x24, any wood fence gate), recipes (#minecraft:planks), and ChronicleScreen recipe book.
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

    private static void placeDoubleDoor(ServerLevel sl, BlockPos westOrLeftPos, BlockPos eastOrRightPos, net.minecraft.world.level.block.Block doorBlock, Direction facing) {
        // Facing SOUTH: West block has hinge on RIGHT (West outer post), East block has hinge on LEFT (East outer post) -> handles meet in the center!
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
        sl.setBlock(westOrLeftPos, lBot, 2);
        sl.setBlock(westOrLeftPos.above(), lTop, 2);
        sl.setBlock(eastOrRightPos, rBot, 2);
        sl.setBlock(eastOrRightPos.above(), rTop, 2);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("FIXES VERIFY TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 6000");

        // =========================================================================
        // SCENARIO 1: Double Palisade Gate — Zombie blocked, Guard sallies out & kills it
        // =========================================================================
        final BlockPos[] palBaseRef = new BlockPos[1];
        final BlockPos[] palGateLRef = new BlockPos[1];
        final BlockPos[] palGateRRef = new BlockPos[1];
        final SettlerEntity[] guardRef = new SettlerEntity[1];
        final Zombie[] zombieRef = new Zombie[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
            BlockPos base = O.offset(34, 0, -28);
            palBaseRef[0] = base;

            // Clear flat arena 18x8x18
            for (int dx = -4; dx <= 14; dx++) {
                for (int dz = -4; dz <= 14; dz++) {
                    sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 0; dy <= 5; dy++) {
                        sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Build enclosed palisade fort [0..8] x [0..6] (2 blocks tall) with double PalisadeGate on South wall (z=6, x=4..5)
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 6; z++) {
                    if (x == 0 || x == 8 || z == 0 || z == 6) {
                        if (z == 6 && (x == 4 || x == 5)) continue;
                        sl.setBlock(base.offset(x, 0, z), ModBlocks.PALISADE.defaultBlockState(), 2);
                        sl.setBlock(base.offset(x, 1, z), ModBlocks.PALISADE.defaultBlockState(), 2);
                    }
                }
            }
            BlockPos gL = base.offset(4, 0, 6);
            BlockPos gR = base.offset(5, 0, 6);
            palGateLRef[0] = gL;
            palGateRRef[0] = gR;
            placeDoubleDoor(sl, gL, gR, ModBlocks.PALISADE_GATE, Direction.SOUTH);

            // Spawn Guard inside fort (SHIFT_ALWAYS so daytime test doesn't race with night-shift sleep)
            SettlerEntity guard = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            guard.setup(io.github.operagtx.hearthholm.settlement.SettlerProfile.random(sl.getRandom()), st.id);
            guard.markArrived();
            guard.setProfession(Professions.GUARD);
            guard.setShift(SettlerEntity.SHIFT_ALWAYS);
            guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
            guard.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            guard.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            guard.setPos(base.getX() + 4.5, base.getY(), base.getZ() + 2.5);
            sl.addFreshEntity(guard);
            guardRef[0] = guard;

            // Spawn Zombie outside the solid palisade wall (with helmet so it doesn't burn in daytime)
            Zombie z = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
            z.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            z.setPos(base.getX() + 4.5, base.getY(), base.getZ() + 10.5);
            sl.addFreshEntity(z);
            zombieRef[0] = z;

            // Verify zombie CANNOT path inside through closed PalisadeGateBlock
            Path zombiePath = z.getNavigation().createPath(base.offset(4, 0, 2), 0);
            boolean zombieCanReach = zombiePath != null && zombiePath.canReach();
            log("FIXES S1: zombieCanReachThroughClosedPalisadeGate=" + zombieCanReach);
            check(!zombieCanReach, "Zombie must NOT path through closed PalisadeGateBlock");

            // Position camera overlooking fort + palisade gates + guard + zombie
            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() + 10.5, base.getY() + 6.0, base.getZ() + 13.5, Set.of(), 145f, 30f, false);
        });

        sp.getConnection().waitForChunksRender();

        final boolean[] palisadeOpened = {false};
        final boolean[] guardExited = {false};
        final boolean[] zombieKilled = {false};
        final boolean[] shotTaken = {false};
        for (int step = 0; step < 90; step++) {
            final int stp = step;
            ctx.waitTicks(3);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                BlockState sL = sl.getBlockState(palGateLRef[0]);
                BlockState sR = sl.getBlockState(palGateRRef[0]);
                boolean oL = sL.getBlock() instanceof DoorBlock && sL.getValue(DoorBlock.OPEN);
                boolean oR = sR.getBlock() instanceof DoorBlock && sR.getValue(DoorBlock.OPEN);
                if (oL || oR) palisadeOpened[0] = true;
                if (guardRef[0].getZ() > palGateLRef[0].getZ() + 0.5) guardExited[0] = true;
                if (!zombieRef[0].isAlive()) zombieKilled[0] = true;
            });
            if (!shotTaken[0] && guardExited[0]) {
                ctx.takeScreenshot("hh_fix_01_palisade_guard");
                shotTaken[0] = true;
            }
            if (zombieKilled[0]) break;
        }
        if (!shotTaken[0]) ctx.takeScreenshot("hh_fix_01_palisade_guard");
        log("FIXES S1 RESULT: palisadeOpened=" + palisadeOpened[0] + " guardExited=" + guardExited[0] + " zombieKilled=" + zombieKilled[0]);
        check(palisadeOpened[0], "Guard should open PalisadeGateBlock");
        check(guardExited[0], "Guard should exit through PalisadeGateBlock to fight outside");
        check(zombieKilled[0], "Guard should kill zombie outside palisade wall");

        // =========================================================================
        // SCENARIO 2: Fence Gate Axis Preservation (Herder approaching sideways never rotates gate 90 deg!)
        // =========================================================================
        final BlockPos[] penGateRef = new BlockPos[1];
        final SettlerEntity[] penWalkerRef = new SettlerEntity[1];
        final List<Cow> penCows = new ArrayList<>();
        final List<Pig> penPigs = new ArrayList<>();
        final BlockPos[] penMinRef = new BlockPos[1];
        final BlockPos[] penMaxRef = new BlockPos[1];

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
            // Build cherry fence pen [0..8] x [0..6] with Cherry Fence Gate on South wall (z=6, x=4, facing=NORTH => axis Z)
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
            sl.setBlock(gatePos, Blocks.CHERRY_FENCE_GATE.defaultBlockState()
                    .setValue(FenceGateBlock.FACING, Direction.NORTH)
                    .setValue(FenceGateBlock.OPEN, false), 3);

            // Spawn 2 cows + 2 pigs inside pen
            for (int i = 0; i < 2; i++) {
                Cow c = EntityTypes.COW.create(sl, EntitySpawnReason.COMMAND);
                c.setPos(base.getX() + 2.5 + i * 2, base.getY(), base.getZ() + 2.5);
                sl.addFreshEntity(c);
                penCows.add(c);
                Pig pig = EntityTypes.PIG.create(sl, EntitySpawnReason.COMMAND);
                pig.setPos(base.getX() + 3.0 + i * 2, base.getY(), base.getZ() + 4.0);
                sl.addFreshEntity(pig);
                penPigs.add(pig);
            }

            // Spawn Herder to the WEST of the gate so it approaches SIDEWAYS (facing EAST!) then enters pen
            SettlerEntity herder = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
            herder.setup(io.github.operagtx.hearthholm.settlement.SettlerProfile.random(sl.getRandom()), st.id);
            herder.markArrived();
            herder.setProfession(Professions.HERDER);
            herder.setPos(base.getX() + 1.5, base.getY(), base.getZ() + 7.5);
            // Suppress background brain idle/work navigation while our test explicitly drives MoveTo in/out of the pen
            herder.addTestGoal(new net.minecraft.world.entity.ai.goal.Goal() {
                { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }
                @Override public boolean canUse() { return true; }
                @Override public boolean canContinueToUse() { return true; }
            });
            sl.addFreshEntity(herder);
            penWalkerRef[0] = herder;

            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() + 4.5, base.getY() + 4.5, base.getZ() + 11.5, Set.of(), 180f, 32f, false);
        });

        sp.getConnection().waitForChunksRender();
        final MoveTo[] penTask = {null};
        final boolean[] gateRotated90 = {false};
        final boolean[] enteredPen = {false};
        final boolean[] exitedPen = {false};

        sp.getServer().runOnServer(server -> {
            penTask[0] = MoveTo.block(penGateRef[0].north(3), 1.4).noHop();
        });

        for (int step = 0; step < 30; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                ServerLevel sl = server.overworld();
                BlockState gs = sl.getBlockState(penGateRef[0]);
                if (gs.getBlock() instanceof FenceGateBlock && gs.getValue(FenceGateBlock.FACING).getAxis() != Direction.Axis.Z) {
                    gateRotated90[0] = true;
                }
                if (penTask[0] != null) {
                    Task.Status status = penTask[0].tick(penWalkerRef[0]);
                    if (status == Task.Status.DONE) {
                        if (!enteredPen[0]) {
                            enteredPen[0] = true;
                            penTask[0] = MoveTo.block(penGateRef[0].south(3), 1.4).noHop();
                        } else {
                            exitedPen[0] = true;
                            penTask[0] = null;
                        }
                    }
                }
            });
            if (exitedPen[0]) break;
        }
        ctx.waitTicks(35); // Let gate close behind herder
        final boolean[] gateClosedAtEnd = {false};
        final int[] escapedAnimals = {0};
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockState gs = sl.getBlockState(penGateRef[0]);
            if (gs.getBlock() instanceof FenceGateBlock) {
                if (gs.getValue(FenceGateBlock.FACING).getAxis() != Direction.Axis.Z) gateRotated90[0] = true;
                gateClosedAtEnd[0] = !gs.getValue(FenceGateBlock.OPEN);
            }
            BlockPos mn = penMinRef[0], mx = penMaxRef[0];
            for (Cow c : penCows) {
                if (c.getX() < mn.getX() - 0.5 || c.getX() > mx.getX() + 1.5 || c.getZ() < mn.getZ() - 0.5 || c.getZ() > mx.getZ() + 1.5) escapedAnimals[0]++;
            }
            for (Pig pig : penPigs) {
                if (pig.getX() < mn.getX() - 0.5 || pig.getX() > mx.getX() + 1.5 || pig.getZ() < mn.getZ() - 0.5 || pig.getZ() > mx.getZ() + 1.5) escapedAnimals[0]++;
            }
        });
        ctx.takeScreenshot("hh_fix_02_fence_gate_axis");
        log("FIXES S2 RESULT: entered=" + enteredPen[0] + " exited=" + exitedPen[0] + " rotated90=" + gateRotated90[0] + " closedAtEnd=" + gateClosedAtEnd[0] + " escaped=" + escapedAnimals[0]);
        check(enteredPen[0] && exitedPen[0], "Herder should enter and exit cherry fence gate smoothly");
        check(!gateRotated90[0], "FenceGateBlock FACING must NEVER rotate 90 degrees perpendicular to fence!");
        check(gateClosedAtEnd[0], "FenceGateBlock should close cleanly after Herder exits");
        check(escapedAnimals[0] == 0, "Zero animals should escape the pen (escaped=" + escapedAnimals[0] + ")");

        // =========================================================================
        // SCENARIO 3: Tavern Entry (Roof Overhang + Roof Stairs + Outdoor Stairs + Cherry Double Doors + Chairs)
        // =========================================================================
        final BlockPos[] tavBaseRef = new BlockPos[1];
        final List<BlockPos> chairsRef = new ArrayList<>();
        final List<SettlerEntity> patronsRef = new ArrayList<>();
        final List<MoveTo> patronTasks = new ArrayList<>();

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementManager.get(server).all().iterator().next();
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

            // Build Tavern [0..8] x [0..6] with wood floor, walls (height 3), roof + 1-block overhang + stair roof!
            for (int x = 0; x <= 8; x++) {
                for (int z = 0; z <= 6; z++) {
                    sl.setBlock(base.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                    if (x == 0 || x == 8 || z == 0 || z == 6) {
                        if (z == 6 && (x == 4 || x == 5)) continue; // Double door opening on South wall
                        for (int y = 0; y <= 2; y++) {
                            sl.setBlock(base.offset(x, y, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
                        }
                    }
                }
            }
            // Roof with 1-block overhang (so tiles at z=-1, x=-1, x=9 are UNDER EAVES: canSeeSky == false!)
            for (int x = -1; x <= 9; x++) {
                for (int z = -1; z <= 7; z++) {
                    sl.setBlock(base.offset(x, 3, z), Blocks.OAK_SLAB.defaultBlockState(), 2);
                    if (z == -1 || z == 7) {
                        sl.setBlock(base.offset(x, 4, z), Blocks.OAK_STAIRS.defaultBlockState()
                                .setValue(StairBlock.HALF, Half.BOTTOM), 2);
                    }
                }
            }
            // Outdoor porch stair outside the front wall (must NOT qualify as a tavern seat!)
            BlockPos outdoorStair = base.offset(2, 0, 7);
            sl.setBlock(outdoorStair, Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.BOTTOM), 2);
            BlockPos roofStair = base.offset(4, 4, 7);

            // Cherry double door on front wall (South)
            placeDoubleDoor(sl, base.offset(4, 0, 6), base.offset(5, 0, 6), Blocks.CHERRY_DOOR, Direction.SOUTH);

            // Keg + 3 proper chairs inside the tavern
            BlockPos kegPos = base.offset(4, 0, 1);
            sl.setBlock(kegPos, ModBlocks.TAVERN_KEG.defaultBlockState(), 3);
            BlockPos c1 = base.offset(2, 0, 2);
            BlockPos c2 = base.offset(4, 0, 3);
            BlockPos c3 = base.offset(6, 0, 2);
            sl.setBlock(c1, ModBlocks.CHAIR.defaultBlockState(), 3);
            sl.setBlock(c2, ModBlocks.CHAIR.defaultBlockState(), 3);
            sl.setBlock(c3, ModBlocks.CHAIR.defaultBlockState(), 3);
            chairsRef.addAll(List.of(c1, c2, c3));

            // Verify Tavern.isSeat rejects outdoor & roof stairs, accepts indoor chairs!
            check(!Tavern.isSeat(sl, outdoorStair), "Outdoor porch stair must NOT be a tavern seat");
            check(!Tavern.isSeat(sl, roofStair), "Roof stair must NOT be a tavern seat");
            check(Tavern.isSeat(sl, c1), "Indoor chair MUST be a tavern seat");

            // Spawn 3 settlers behind the BACK wall UNDER THE ROOF OVERHANG (exact trap from msg_241 + msg_244!)
            BlockPos[] starts = { base.offset(2, 0, -1), base.offset(4, 0, -1), base.offset(6, 0, -1) };
            for (int i = 0; i < 3; i++) {
                SettlerEntity pat = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
                pat.setup(io.github.operagtx.hearthholm.settlement.SettlerProfile.random(sl.getRandom()), st.id);
                pat.markArrived();
                pat.setPos(starts[i].getX() + 0.5, starts[i].getY(), starts[i].getZ() + 0.5);
                sl.addFreshEntity(pat);
                patronsRef.add(pat);
                patronTasks.add(MoveTo.block(chairsRef.get(i), 1.35).noHop());
            }

            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() + 11.5, base.getY() + 6.5, base.getZ() + 11.5, Set.of(), 138f, 28f, false);
        });

        sp.getConnection().waitForChunksRender();
        final boolean[] patronArrived = {false, false, false};
        for (int step = 0; step < 90; step++) {
            ctx.waitTicks(5);
            sp.getServer().runOnServer(server -> {
                for (int i = 0; i < 3; i++) {
                    if (patronArrived[i]) continue;
                    Task.Status res = patronTasks.get(i).tick(patronsRef.get(i));
                    if (res == Task.Status.DONE) {
                        patronArrived[i] = true;
                        SettlerEntity pat = patronsRef.get(i);
                        BlockPos ch = chairsRef.get(i);
                        io.github.operagtx.hearthholm.entity.SeatEntity.sit(server.overworld(), ch, pat, 0.5);
                    }
                }
            });
            if (patronArrived[0] && patronArrived[1] && patronArrived[2]) break;
        }
        // Move camera inside/front doorway to clearly show patrons sitting inside tavern!
        sp.getServer().runOnServer(server -> {
            BlockPos base = tavBaseRef[0];
            ServerPlayer p = player(server);
            p.teleportTo(server.overworld(), base.getX() + 4.5, base.getY() + 2.2, base.getZ() + 5.6, Set.of(), 180f, 18f, false);
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_fix_03_tavern_entry");
        int arrivedCount = (patronArrived[0] ? 1 : 0) + (patronArrived[1] ? 1 : 0) + (patronArrived[2] ? 1 : 0);
        log("FIXES S3 RESULT: patronsArrivedFromUnderOverhangThroughDoubleDoors=" + arrivedCount + "/3");
        check(arrivedCount == 3, "All 3 settlers under roof overhang must navigate around tavern, open double cherry doors, and reach chairs (got " + arrivedCount + "/3)");

        // =========================================================================
        // SCENARIO 4: Blueprint (bee_farm dirt + any flower + any fence gate) + Recipes + Chronicle Book GUI
        // =========================================================================
        final int[] beeFarmIdx = {-1};
        sp.getServer().runOnServer(server -> {
            Blueprint beeFarm = BlueprintLibrary.all().stream()
                    .filter(b -> b.id().getPath().equals("bee_farm"))
                    .findFirst().orElse(null);
            check(beeFarm != null, "bee_farm blueprint must exist");
            if (beeFarm != null) {
                beeFarmIdx[0] = BlueprintLibrary.all().indexOf(beeFarm);
                List<Blueprint.Material> mats = beeFarm.materialList();
                boolean hasDirt = mats.stream().anyMatch(m -> m.icon() == Items.DIRT);
                boolean hasGrassBlock = mats.stream().anyMatch(m -> m.icon() == Items.GRASS_BLOCK);
                Optional<Blueprint.Material> anyFlower = mats.stream().filter(m -> "flower".equals(m.anyKey())).findFirst();
                log("FIXES S4 bee_farm mats: hasDirt=" + hasDirt + " hasGrassBlock=" + hasGrassBlock
                        + " anyFlower=" + (anyFlower.isPresent() ? anyFlower.get().count() : 0));
                check(hasDirt, "bee_farm must use minecraft:dirt");
                check(!hasGrassBlock, "bee_farm must NOT use Silk-Touch-only minecraft:grass_block");
                check(anyFlower.isPresent() && anyFlower.get().count() == 24, "bee_farm must merge all 24 flowers into single 'any flower' entry");
            }
            check(Blueprint.accepts(Items.OAK_FENCE_GATE, new ItemStack(Items.CHERRY_FENCE_GATE)), "Blueprint must accept cherry fence gate for oak fence gate");
            check(Blueprint.accepts(Items.OAK_FENCE_GATE, new ItemStack(Items.SPRUCE_FENCE_GATE)), "Blueprint must accept spruce fence gate for oak fence gate");
            check(Blueprint.accepts(Items.OAK_FENCE_GATE, new ItemStack(Items.BIRCH_FENCE_GATE)), "Blueprint must accept birch fence gate for oak fence gate");
            check(Blueprint.isWoodVariant(Items.OAK_FENCE_GATE), "Fence gate must be recognized as wood variant");
            check(Blueprint.accepts(Items.DANDELION, new ItemStack(Items.RED_TULIP)), "Blueprint must accept any small flower");
        });

        // Open ConstructionScreen directly on bee_farm blueprint to visually inspect dirt + Любой цветок + Любые ворота!
        sp.getServer().runOnServer(server -> {
            ServerPlayer p = player(server);
            SettlementService.openConstructionMenu(p, false, null);
        });
        ctx.waitForScreen(ConstructionScreen.class);
        // Select bee_farm blueprint in the ConstructionScreen via client thread and screenshot!
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof ConstructionScreen cs && beeFarmIdx[0] >= 0) {
                try {
                    var f = ConstructionScreen.class.getDeclaredField("selectedBpIdx");
                    f.setAccessible(true);
                    f.setInt(cs, beeFarmIdx[0]);
                } catch (Exception ignored) {}
            }
        });
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_fix_04_beefarm_gui");
        ctx.setScreen(() -> null);

        // Verify ChronicleScreen recipe book contains construction_hammer, apiary_marker (#minecraft:planks), honey_pie, firewood_pile (#minecraft:logs)
        final int[] hammerPage = {-1};
        ctx.runOnClient(mc -> {
            List<ChronicleScreen.Entry> entries = ChronicleScreen.recipes();
            int hammerIdx = -1;
            ChronicleScreen.Entry apiary = null, firewood = null, honeyPie = null;
            for (int i = 0; i < entries.size(); i++) {
                ChronicleScreen.Entry e = entries.get(i);
                if (e.id().equals("construction_hammer")) hammerIdx = i;
                if (e.id().equals("apiary_marker")) apiary = e;
                if (e.id().equals("firewood_pile")) firewood = e;
                if (e.id().equals("honey_pie")) honeyPie = e;
            }
            log("FIXES S4 chronicle: total=" + entries.size() + " hammerIdx=" + hammerIdx
                    + " apiaryPlanks=" + (apiary != null && apiary.grid().contains("#minecraft:planks"))
                    + " firewoodLogs=" + (firewood != null && firewood.grid().contains("#minecraft:logs"))
                    + " honeyPie=" + (honeyPie != null));
            check(hammerIdx >= 0, "Chronicle recipe_book.json must include construction_hammer");
            check(apiary != null && apiary.grid().contains("#minecraft:planks"), "apiary_marker recipe must use #minecraft:planks");
            check(firewood != null && firewood.grid().contains("#minecraft:logs"), "firewood_pile recipe must use #minecraft:logs");
            check(honeyPie != null, "Chronicle recipe_book.json must include honey_pie");
            if (hammerIdx >= 0) {
                hammerPage[0] = ChronicleScreen.recipeStart() + (hammerIdx / ChronicleScreen.PER_PAGE);
                mc.setScreenAndShow(new ChronicleScreen(hammerPage[0]));
            }
        });
        ctx.waitTicks(6);
        ctx.takeScreenshot("hh_fix_05_chronicle_hammer");
        ctx.setScreen(() -> null);

        log("FIXES VERIFY RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveFixesVerifyTest failed: " + FAILS);
        }
    }
}
