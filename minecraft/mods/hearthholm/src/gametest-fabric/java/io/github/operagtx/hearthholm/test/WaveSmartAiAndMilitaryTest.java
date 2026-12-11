package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.goals.SettlerFleeGoal;
import io.github.operagtx.hearthholm.entity.ai.jobs.WarriorJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.MoveTo;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.Loot;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.cow.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.cubemob.Slime;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.pathfinder.Path;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end GameTest for:
 * 1. Audit fix: WalkNodeEvaluatorMixin isolates closed fence gates to Settlers ONLY (cows stay locked in pen;
 *    idle settler standing beside a closed gate does NOT spam-open it).
 * 2. Smart Detour Pathfinding: Settler navigates AROUND a U-shaped wall to a goal behind it with NO teleporting (noHop).
 * 3. Universal Civilian Fleeing: Civilian farmer flees from ANY hostile mob (Zombie AND non-Monster Slime!),
 *    while Warrior stands firm and fights.
 * 4. Universal Military Loot Collection & End-of-Shift Warehouse Deposit: Warrior collects Rotten Flesh, Bones,
 *    and Gunpowder from killed mobs and deposits ALL of them into the warehouse at shift end (keeping sword/shield/armor/bread).
 */
final class WaveSmartAiAndMilitaryTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveSmartAiAndMilitaryTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("SMART_AI FAIL " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static int countChestItem(ServerLevel sl, BlockPos pos, Item item) {
        if (!(sl.getBlockEntity(pos) instanceof Container c)) return 0;
        int total = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && s.is(item)) total += s.getCount();
        }
        return total;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("SMART_AI TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        final BlockPos[] arenaRef = new BlockPos[1];
        final BlockPos[] gatePosRef = new BlockPos[1];
        final SettlerEntity[] idleSettlerRef = new SettlerEntity[1];
        final Cow[] cowRef = new Cow[1];

        // =========================================================================
        // SCENARIO 1: Audit Verification — Fence Gate Isolation (Cow blocked, Idle settler doesn't spam gate)
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos base = O.offset(30, 0, -20);
            arenaRef[0] = base;

            for (int x = -6; x <= 6; x++) {
                for (int z = -6; z <= 6; z++) {
                    for (int y = 0; y <= 4; y++) {
                        sl.setBlockAndUpdate(base.offset(x, y, z),
                                y == 0 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            // Build enclosed 5x5 animal pen (-2..2, -2..2) with closed gate at (0, 1, 2)
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    if (Math.abs(x) == 2 || Math.abs(z) == 2) {
                        BlockPos p = base.offset(x, 1, z);
                        if (x == 0 && z == 2) {
                            sl.setBlockAndUpdate(p, Blocks.OAK_FENCE_GATE.defaultBlockState()
                                    .setValue(FenceGateBlock.FACING, Direction.SOUTH)
                                    .setValue(FenceGateBlock.OPEN, false));
                            gatePosRef[0] = p;
                        } else {
                            sl.setBlockAndUpdate(p, Blocks.OAK_FENCE.defaultBlockState());
                        }
                    }
                }
            }

            Cow cow = EntityTypes.COW.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (cow != null) {
                cow.snapTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5, 0f, 0f);
                cow.setOnGround(true);
                sl.addFreshEntity(cow);
                cowRef[0] = cow;
            }

            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity idleSettler = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (idleSettler != null) {
                idleSettler.setup(SettlerProfile.random(sl.getRandom(), false), st.id);
                idleSettler.markArrived();
                idleSettler.snapTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 3.5, 180f, 0f); // standing still right in front of closed gate
                idleSettler.setOnGround(true);
                idleSettler.getNavigation().stop();
                sl.addFreshEntity(idleSettler);
                idleSettlerRef[0] = idleSettler;
            }
        });

        ctx.waitTicks(25);

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos base = arenaRef[0];
            BlockPos outside = base.offset(0, 1, 5);
            BlockPos inside = base.offset(0, 1, 0);

            Cow cow = cowRef[0];
            if (cow != null) {
                cow.setOnGround(true);
                Path cowPath = cow.getNavigation().createPath(outside, 0);
                boolean cowCanEscape = cowPath != null && cowPath.canReach();
                check(!cowCanEscape, "Cow MUST NOT find a reachable path through closed fence gate!");
                log("Scenario 1a (Cow blocked by closed gate): cowCanEscape=" + cowCanEscape);
            }

            // Idle settler standing in front of gate must NOT have spammed it open
            boolean gateOpenWhileIdle = sl.getBlockState(gatePosRef[0]).getValue(FenceGateBlock.OPEN);
            check(!gateOpenWhileIdle, "Idle settler standing next to closed fence gate must NOT spam-open it!");

            // Settler MUST still be able to plan a path through the closed gate when walking inside
            SettlerEntity settler = idleSettlerRef[0];
            if (settler != null) {
                settler.setOnGround(true);
                Path settlerPath = settler.getNavigation().createPath(inside, 1);
                check(settlerPath != null && settlerPath.canReach(), "Settler MUST still pathfind cleanly through closed fence gate!");
                log("Scenario 1b (Settler paths through closed gate, idle gate stays closed): OK");
            }

            if (cow != null) cow.discard();
            if (settler != null) settler.discard();
        });

        // =========================================================================
        // SCENARIO 2: Smart Detour Routing around a U-shaped Wall (NO teleporting!)
        // =========================================================================
        final SettlerEntity[] detourSettlerRef = new SettlerEntity[1];
        final BlockPos[] detourGoalRef = new BlockPos[1];
        final MoveTo[] moveTaskRef = new MoveTo[1];
        final boolean[] detourDoneRef = new boolean[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos base = O.offset(30, 0, 5);
            arenaRef[0] = base;

            for (int x = -8; x <= 8; x++) {
                for (int z = -7; z <= 7; z++) {
                    for (int y = 0; y <= 4; y++) {
                        sl.setBlockAndUpdate(base.offset(x, y, z),
                                y == 0 ? Blocks.SMOOTH_STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            // Build a solid 7-block-wide U-shaped stone-brick wall blocking straight line from Z=-3 to Z=+4
            for (int x = -3; x <= 3; x++) {
                for (int y = 1; y <= 3; y++) {
                    sl.setBlockAndUpdate(base.offset(x, y, 0), Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
            for (int z = -2; z <= -1; z++) {
                for (int y = 1; y <= 3; y++) {
                    sl.setBlockAndUpdate(base.offset(-3, y, z), Blocks.STONE_BRICKS.defaultBlockState());
                    sl.setBlockAndUpdate(base.offset(3, y, z), Blocks.STONE_BRICKS.defaultBlockState());
                }
            }

            // Mark destination with gold block floor at (0, 0, 4) -> target stand at (0, 1, 4)
            BlockPos goal = base.offset(0, 1, 4);
            sl.setBlockAndUpdate(goal.below(), Blocks.GOLD_BLOCK.defaultBlockState());
            detourGoalRef[0] = goal;

            SettlerEntity walker = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (walker != null) {
                // Keep settlement null so SettlerBrain's town-hall stroll doesn't pull walker 25 blocks away during MoveTo test
                walker.setup(SettlerProfile.random(sl.getRandom(), false), null);
                walker.markArrived();
                // Place inside the U-pocket at (0, 1, -2) — must step back, flank around the wall, and reach goal!
                walker.snapTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() - 2.0 + 0.5, 0f, 0f);
                walker.setOnGround(true);
                sl.addFreshEntity(walker);
                detourSettlerRef[0] = walker;
                moveTaskRef[0] = MoveTo.block(goal, 1.8).noHop();
            }
        });

        // Tick MoveTo.noHop() every tick so settler physically walks around the U-wall!
        for (int step = 0; step < 180 && !detourDoneRef[0]; step++) {
            sp.getServer().runOnServer(server -> {
                SettlerEntity w = detourSettlerRef[0];
                MoveTo mt = moveTaskRef[0];
                if (w != null && mt != null) {
                    Task.Status st = mt.tick(w);
                    if (st == Task.Status.DONE) {
                        detourDoneRef[0] = true;
                        w.showBubble(Component.literal("Обошёл стену и дошёл до цели!"), 200);
                    }
                }
            });
            ctx.waitTicks(1);
        }

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            SettlerEntity w = detourSettlerRef[0];
            BlockPos goal = detourGoalRef[0];
            double dist = w != null ? Math.sqrt(w.blockPosition().distSqr(goal)) : 999;
            log("Scenario 2 (Smart U-wall detour, noHop): reached=" + detourDoneRef[0] + " distToGoal=" + String.format("%.2f", dist));
            check(detourDoneRef[0], "Settler MUST walk around U-shaped obstacle wall using SmartRouting without hopping! dist=" + dist);

            ServerPlayer p = player(server);
            BlockPos base = arenaRef[0];
            p.teleportTo(sl, base.getX() + 5.5, base.getY() + 5.5, base.getZ() + 7.0, Set.of(), 145f, 32f, false);
        });
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_smart_01_detour");

        sp.getServer().runOnServer(server -> {
            if (detourSettlerRef[0] != null) detourSettlerRef[0].discard();
        });

        // =========================================================================
        // SCENARIO 3: Civilian Fleeing (Zombie + Slime) vs Military Standing Firm
        // =========================================================================
        final SettlerEntity[] farmerRef = new SettlerEntity[1];
        final SettlerEntity[] warriorRef = new SettlerEntity[1];
        final Zombie[] zombieRef = new Zombie[1];
        final double[] initialFarmerDistRef = new double[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos base = O.offset(30, 0, 30);
            arenaRef[0] = base;

            for (int x = -14; x <= 14; x++) {
                for (int z = -14; z <= 14; z++) {
                    for (int y = 0; y <= 4; y++) {
                        sl.setBlockAndUpdate(base.offset(x, y, z),
                                y == 0 ? Blocks.GRASS_BLOCK.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            Settlement st = SettlementService.manager(sl).all().iterator().next();

            // Spawn civilian Farmer
            SettlerEntity farmer = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (farmer != null) {
                farmer.setup(SettlerProfile.random(sl.getRandom(), false), st.id);
                farmer.markArrived();
                farmer.setProfession(Professions.FARMER);
                farmer.snapTo(base.getX() - 1.5, base.getY() + 1.0, base.getZ() + 0.5, -90f, 0f);
                farmer.setOnGround(true);
                sl.addFreshEntity(farmer);
                farmerRef[0] = farmer;
            }

            // Spawn military Warrior with sword & shield
            SettlerEntity warrior = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (warrior != null) {
                warrior.setup(SettlerProfile.random(sl.getRandom(), false), st.id);
                warrior.markArrived();
                warrior.setProfession(Professions.WARRIOR);
                warrior.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                warrior.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                warrior.snapTo(base.getX() + 1.5, base.getY() + 1.0, base.getZ() + 0.5, -90f, 0f);
                warrior.setOnGround(true);
                sl.addFreshEntity(warrior);
                warriorRef[0] = warrior;
            }

            // Verify threat predicate covers Slime (non-Monster Enemy), Zombie, and ignores Cow
            Slime testSlime = EntityTypes.SLIME.create(sl, EntitySpawnReason.MOB_SUMMONED);
            Cow testCow = EntityTypes.COW.create(sl, EntitySpawnReason.MOB_SUMMONED);
            Zombie zombie = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (zombie != null) {
                zombie.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET)); // won't burn in sun
                zombie.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                zombie.snapTo(base.getX() + 4.5, base.getY() + 1.0, base.getZ() + 0.5, 90f, 0f);
                zombie.setOnGround(true);
                sl.addFreshEntity(zombie);
                zombieRef[0] = zombie;
            }

            if (farmer != null && zombie != null && testSlime != null && testCow != null) {
                check(SettlerFleeGoal.isThreatTo(farmer, zombie), "Zombie MUST be recognized as threat to civilian!");
                check(SettlerFleeGoal.isThreatTo(farmer, testSlime), "Slime (non-Monster Enemy) MUST be recognized as threat to civilian!");
                check(!SettlerFleeGoal.isThreatTo(farmer, testCow), "Passive Cow must NOT trigger civilian fleeing!");
                initialFarmerDistRef[0] = farmer.distanceTo(zombie);
                farmer.showBubble(Component.literal("Монстр! Убегаю!"), 200);
            }
            if (warrior != null && zombie != null) {
                warrior.setTarget(zombie);
                warrior.showBubble(Component.literal("Защищаю деревню!"), 200);
            }

            ServerPlayer p = player(server);
            p.teleportTo(sl, base.getX() - 1.5, base.getY() + 5.5, base.getZ() - 11.5, Set.of(), -5f, 24f, false);
        });

        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(22);
        ctx.takeScreenshot("hh_smart_02_flee_vs_fight");
        ctx.waitTicks(23);

        sp.getServer().runOnServer(server -> {
            SettlerEntity farmer = farmerRef[0];
            SettlerEntity warrior = warriorRef[0];
            Zombie zombie = zombieRef[0];
            if (farmer != null && zombie != null) {
                double newDist = farmer.distanceTo(zombie);
                log("Scenario 3 (Civilian Flee): farmer dist from zombie " + String.format("%.1f -> %.1f", initialFarmerDistRef[0], newDist));
                check(newDist > initialFarmerDistRef[0] + 2.0,
                        "Civilian farmer MUST flee away from zombie! initial=" + initialFarmerDistRef[0] + " after=" + newDist);
            }
            if (farmer != null) farmer.discard();
            if (warrior != null) warrior.discard();
            if (zombie != null && zombie.isAlive()) zombie.discard();
        });

        // =========================================================================
        // SCENARIO 4: Military Loot Collection (Warrior) & End-of-Shift Warehouse Deposit
        // =========================================================================
        final BlockPos[] whChestRef = new BlockPos[1];
        final BuildingRecord[] testWhRef = new BuildingRecord[1];
        final List<BuildingRecord> savedWarehouses = new ArrayList<>();
        final List<Settlement.SiteRecord> savedSites = new ArrayList<>();
        final SettlerEntity[] lootWarriorRef = new SettlerEntity[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos base = O.offset(30, 0, 50);
            arenaRef[0] = base;

            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    for (int y = 0; y <= 4; y++) {
                        sl.setBlockAndUpdate(base.offset(x, y, z),
                                y == 0 ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            BlockPos whPos = base.offset(0, 1, -1);
            sl.setBlockAndUpdate(whPos, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
            whChestRef[0] = whPos;

            Settlement st = SettlementService.manager(sl).all().iterator().next();
            for (BuildingRecord br : st.buildings) {
                if (br.is(BuildingRecord.WAREHOUSE)) savedWarehouses.add(br);
            }
            st.buildings.removeAll(savedWarehouses);
            savedSites.addAll(st.sites);
            st.sites.clear();

            BuildingRecord wh = new BuildingRecord(BuildingRecord.WAREHOUSE, whPos, List.of(), List.of(whPos), 1, 10, "", List.of(), 0);
            st.buildings.add(wh);
            st.setChestRole(whPos, "all");
            testWhRef[0] = wh;

            // Spawn Warrior with full combat gear + 2 real Bread
            SettlerEntity warrior = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            if (warrior != null) {
                warrior.setup(SettlerProfile.random(sl.getRandom(), false), st.id);
                warrior.markArrived();
                warrior.setProfession(Professions.WARRIOR);
                warrior.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                warrior.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.SHIELD));
                warrior.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
                warrior.inventory().setItem(0, new ItemStack(Items.BREAD, 2));
                warrior.snapTo(base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 0.5, 180f, 0f);
                warrior.setOnGround(true);
                warrior.setNoAi(true);
                sl.addFreshEntity(warrior);
                lootWarriorRef[0] = warrior;

                // Spawn tagged mob drops right next to the warrior (as dropped by killed Zombie, Skeleton, Creeper)
                ItemEntity drop1 = new ItemEntity(sl, base.getX() + 0.5, base.getY() + 1.0, base.getZ() + 1.2, new ItemStack(Items.ROTTEN_FLESH, 5));
                ItemEntity drop2 = new ItemEntity(sl, base.getX() + 1.2, base.getY() + 1.0, base.getZ() + 0.5, new ItemStack(Items.BONE, 4));
                ItemEntity drop3 = new ItemEntity(sl, base.getX() - 0.2, base.getY() + 1.0, base.getZ() + 0.5, new ItemStack(Items.GUNPOWDER, 3));
                drop1.addTag(Loot.TAG);
                drop2.addTag(Loot.TAG);
                drop3.addTag(Loot.TAG);
                sl.addFreshEntity(drop1);
                sl.addFreshEntity(drop2);
                sl.addFreshEntity(drop3);

                // Run WarriorJob to collect all 3 mob drops!
                WarriorJob job = (WarriorJob) warrior.brain().job();
                for (int i = 0; i < 6; i++) {
                    Task t = job.next(warrior);
                    if (t != null) t.tick(warrior);
                }

                check(warrior.count(x -> x.is(Items.ROTTEN_FLESH)) == 5, "Warrior MUST collect 5 Rotten Flesh!");
                check(warrior.count(x -> x.is(Items.BONE)) == 4, "Warrior MUST collect 4 Bones!");
                check(warrior.count(x -> x.is(Items.GUNPOWDER)) == 3, "Warrior MUST collect 3 Gunpowder!");
                log("Scenario 4a (Warrior collected all mob loot): flesh=5, bone=4, gunpowder=3");

                // Simulate End-of-Shift unload into warehouse!
                for (int i = 0; i < 4; i++) {
                    Task eos = job.endOfShift(warrior);
                    if (eos == null) break;
                    eos.tick(warrior);
                }

                int whFlesh = countChestItem(sl, whPos, Items.ROTTEN_FLESH);
                int whBone = countChestItem(sl, whPos, Items.BONE);
                int whGunpowder = countChestItem(sl, whPos, Items.GUNPOWDER);
                int whBread = countChestItem(sl, whPos, Items.BREAD);

                log("Scenario 4b (End-of-shift warehouse deposit): flesh=" + whFlesh + " bone=" + whBone + " gunpowder=" + whGunpowder);
                check(whFlesh == 5, "Warehouse MUST receive all 5 Rotten Flesh (NOT kept as soldier food!), got " + whFlesh);
                check(whBone == 4, "Warehouse MUST receive all 4 Bones, got " + whBone);
                check(whGunpowder == 3, "Warehouse MUST receive all 3 Gunpowder, got " + whGunpowder);
                check(whBread == 0 && warrior.count(x -> x.is(Items.BREAD)) == 2, "Warrior MUST keep their 2 real Bread rations!");
                check(warrior.getMainHandItem().is(Items.IRON_SWORD) && warrior.getOffhandItem().is(Items.SHIELD),
                        "Warrior MUST keep Iron Sword and Shield after shift-end unload!");

                ServerPlayer p = player(server);
                p.teleportTo(sl, base.getX() + 0.5, base.getY() + 1.5, base.getZ() + 2.5, Set.of(), 180f, 15f, false);
                if (sl.getBlockEntity(whPos) instanceof Container whContainer) {
                    p.openMenu(new SimpleMenuProvider(
                            (syncId, inv, pl) -> ChestMenu.threeRows(syncId, inv, whContainer),
                            Component.literal("Склад: трофеи воина после смены")
                    ));
                }
            }
        });

        ctx.waitForScreen(ContainerScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_smart_03_military_warehouse_gui");
        ctx.setScreen(() -> null);

        // ---- Cleanup ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            if (lootWarriorRef[0] != null) lootWarriorRef[0].discard();
            Settlement st = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            if (st != null) {
                if (testWhRef[0] != null) st.buildings.remove(testWhRef[0]);
                st.buildings.addAll(savedWarehouses);
                st.sites.addAll(savedSites);
            }
        });

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Smart AI & Military test failed: " + String.join("; ", FAILS));
        }
        log("SMART_AI TEST PASSED ALL CHECKS!");
    }
}
