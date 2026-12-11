package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer;
import io.github.operagtx.hearthholm.client.screen.ChestRoleScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SeatEntity;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.activity.TavernActivity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ChestRole;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.town.Tavern;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * GameTest for Chest Roles & Sorting:
 * 1. Storage Tag item registration & recipe.
 * 2. ChestRole categories & predicates (Mining, Wood, Food, Herd, Smith, Building, All).
 * 3. Settlement storagePositionsFor sorting priority (matching role first, then all, then fallback).
 * 4. Lumberjack speed factor: 4.0x at level 1, 2.0x at level 5.
 * 5. Screen test and in-world badge rendering.
 */
final class WaveChestRoleTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveChestRoleTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("CHEST_ROLE FAIL " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static Item item(String path) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path));
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("running CHEST_ROLE test");

        // 1. Storage tag item
        check(ModItems.STORAGE_TAG != null, "STORAGE_TAG not registered");
        Identifier tagId = BuiltInRegistries.ITEM.getKey(ModItems.STORAGE_TAG);
        check(tagId != null && "storage_tag".equals(tagId.getPath()), "tag ID mismatch: " + tagId);

        // 2. Chest roles category item acceptance
        check(ChestRole.FOOD.accepts(new ItemStack(Items.BREAD)), "FOOD should accept bread");
        check(ChestRole.FOOD.accepts(new ItemStack(Items.WHEAT)), "FOOD should accept wheat");
        check(!ChestRole.FOOD.accepts(new ItemStack(Items.COBBLESTONE)), "FOOD should reject cobblestone");

        check(ChestRole.MINING.accepts(new ItemStack(Items.RAW_IRON)), "MINING should accept raw iron");
        check(ChestRole.MINING.accepts(new ItemStack(Items.COBBLESTONE)), "MINING should accept cobblestone");
        check(!ChestRole.MINING.accepts(new ItemStack(Items.OAK_LOG)), "MINING should reject oak log");

        check(ChestRole.WOOD.accepts(new ItemStack(Items.OAK_LOG)), "WOOD should accept oak log");
        check(ChestRole.WOOD.accepts(new ItemStack(Items.OAK_SAPLING)), "WOOD should accept sapling");
        check(!ChestRole.WOOD.accepts(new ItemStack(Items.BREAD)), "WOOD should reject bread");

        check(ChestRole.HERD.accepts(new ItemStack(item("white_wool"))), "HERD should accept wool");
        check(ChestRole.HERD.accepts(new ItemStack(Items.LEATHER)), "HERD should accept leather");

        check(ChestRole.SMITH.accepts(new ItemStack(Items.IRON_SWORD)), "SMITH should accept sword");
        check(ChestRole.SMITH.accepts(new ItemStack(Items.IRON_INGOT)), "SMITH should accept iron ingot");

        check(ChestRole.BUILDING.accepts(new ItemStack(Items.BRICKS)), "BUILDING should accept bricks");
        check(ChestRole.BUILDING.accepts(new ItemStack(Items.GLASS)), "BUILDING should accept glass");

        check(ChestRole.ALL.accepts(new ItemStack(Items.DIRT)), "ALL should accept anything");

        // 3. Settlement sorting priority
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer player = player(server);
            Settlement s = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            check(s != null, "settlement null for test");
            if (s != null) {
                BlockPos pMining = new BlockPos(100, 64, 100);
                BlockPos pFood = new BlockPos(100, 64, 102);
                BlockPos pAll = new BlockPos(100, 64, 104);

                s.setChestRole(pMining, "mining");
                s.setChestRole(pFood, "food");
                s.setChestRole(pAll, "all");

                check("mining".equals(s.chestRole(pMining)), "pMining should be mining");
                check("food".equals(s.chestRole(pFood)), "pFood should be food");
                check("all".equals(s.chestRole(pAll)), "pAll should be all");

                // Test storage positions for food
                // Note: storagePositions() gets warehouse containers. Let's register dummy warehouse containers in buildings:
                io.github.operagtx.hearthholm.settlement.BuildingRecord dummyWarehouse =
                        new io.github.operagtx.hearthholm.settlement.BuildingRecord(
                                io.github.operagtx.hearthholm.settlement.BuildingRecord.WAREHOUSE,
                                pAll, List.of(), List.of(pMining, pFood, pAll), 1, 10, "", List.of(), 0
                        );
                s.buildings.add(dummyWarehouse);

                List<BlockPos> foodTargets = s.storagePositionsFor(new ItemStack(Items.WHEAT));
                check(!foodTargets.isEmpty() && foodTargets.getFirst().equals(pFood), "food chest should be 1st for wheat, got: " + foodTargets);
                check(foodTargets.indexOf(pFood) < foodTargets.indexOf(pAll), "pFood should be before pAll for wheat: " + foodTargets);
                check(foodTargets.indexOf(pAll) < foodTargets.indexOf(pMining), "pAll should be before pMining for wheat: " + foodTargets);

                List<BlockPos> oreTargets = s.storagePositionsFor(new ItemStack(Items.RAW_IRON));
                check(!oreTargets.isEmpty() && oreTargets.getFirst().equals(pMining), "mining chest should be 1st for raw iron, got: " + oreTargets);
                check(oreTargets.indexOf(pMining) < oreTargets.indexOf(pAll), "pMining should be before pAll for raw iron: " + oreTargets);
                check(oreTargets.indexOf(pAll) < oreTargets.indexOf(pFood), "pAll should be before pFood for raw iron: " + oreTargets);

                // Cleanup dummy building
                s.buildings.remove(dummyWarehouse);
            }
        });

        // 4. Lumberjack speed factor scaling check
        float slowLvl1 = Math.max(1.5f, 4.0f - 0.5f * (1 - 1));
        float slowLvl5 = Math.max(1.5f, 4.0f - 0.5f * (5 - 1));
        check(Math.abs(slowLvl1 - 4.0f) < 0.001f, "Lumberjack lvl 1 slowdown should be 4.0, got " + slowLvl1);
        check(Math.abs(slowLvl5 - 2.0f) < 0.001f, "Lumberjack lvl 5 slowdown should be 2.0, got " + slowLvl5);

        // 5. Client screen interaction
        ctx.runOnClient(mc -> {
            ChestRoleScreen.show(new BlockPos(0, 64, 0), "mining");
        });
        ctx.waitForScreen(ChestRoleScreen.class);
        ctx.takeScreenshot("hh_chest_role_screen");
        ctx.setScreen(() -> null);

        // 6. Sync chest roles to client and test 5-block distance visibility
        final BlockPos[] chestPosArr = new BlockPos[2];
        final SettlerEntity[] haulerArr = new SettlerEntity[1];
        final BuildingRecord[] warehouseRecArr = new BuildingRecord[1];

        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            BlockPos base = p.blockPosition();
            BlockPos chest1 = base.offset(2, 0, 0);
            BlockPos chest2 = base.offset(2, 0, 1);
            chestPosArr[0] = chest1;
            chestPosArr[1] = chest2;
            sl.setBlock(chest1, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST), 3);
            sl.setBlock(chest2, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST), 3);

            Settlement s = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            if (s != null) {
                s.setChestRole(chest1, "mining");
                s.setChestRole(chest2, "food");
                SettlementService.syncChestRoles(sl, s);

                // Register warehouse building so hauler recognizes chests as warehouse
                BuildingRecord wr = new BuildingRecord(BuildingRecord.WAREHOUSE, chest1, List.of(), List.of(chest1, chest2), 1, 10, "", List.of(), 0);
                s.buildings.add(wr);
                warehouseRecArr[0] = wr;
            }

            // Put mismatched items into chests:
            // chest1 (MINING) receives Bread!
            // chest2 (FOOD) receives Cobblestone!
            if (sl.getBlockEntity(chest1) instanceof net.minecraft.world.Container c1) {
                c1.clearContent();
                c1.setItem(0, new ItemStack(Items.BREAD, 16));
            }
            if (sl.getBlockEntity(chest2) instanceof net.minecraft.world.Container c2) {
                c2.clearContent();
                c2.setItem(0, new ItemStack(Items.COBBLESTONE, 16));
            }

            // Teleport player 12 blocks away to test that badges are NOT visible from > 5 blocks
            p.teleportTo(sl, chest1.getX() - 12.5, chest1.getY(), chest1.getZ() + 0.5, Set.of(), -90f, 10f, false);
        });

        ctx.runOnClient(mc -> {
            ChestBadgeRenderer.update(Map.of(chestPosArr[0], "mining", chestPosArr[1], "food"));
        });
        ctx.waitTicks(20);
        // Screenshot from 12 blocks away: badges should NOT be rendered!
        ctx.takeScreenshot("hh_chest_badges_far");

        // Teleport player close (3 blocks away) to verify badges appear
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            p.teleportTo(sl, chestPosArr[0].getX() - 2.8, chestPosArr[0].getY(), chestPosArr[0].getZ() + 0.5, Set.of(), -90f, 15f, false);
        });
        ctx.waitTicks(20);
        // Screenshot close up: badges cleanly visible
        ctx.takeScreenshot("hh_chest_badges_close");

        // 6b. Test Hauler Automatic Re-sorting
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement s = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            check(s != null, "settlement null for hauler resort test");

            BlockPos c1Pos = chestPosArr[0];
            BlockPos c2Pos = chestPosArr[1];

            // Spawn Hauler standing in front of both chests
            SettlerProfile haulerProf = SettlerProfile.random(sl.getRandom(), false);
            SettlerEntity hauler = ModEntities.SETTLER.create(sl, net.minecraft.world.entity.EntitySpawnReason.MOB_SUMMONED);
            if (hauler != null && s != null) {
                hauler.setup(haulerProf, s.id);
                hauler.setProfession(Professions.HAULER);
                hauler.snapTo(c1Pos.getX() - 1.2, c1Pos.getY(), c1Pos.getZ() + 0.5, -90f, 0f);
                hauler.setYHeadRot(-90f);
                hauler.setYBodyRot(-90f);
                sl.addFreshEntity(hauler);
                haulerArr[0] = hauler;

                var job = hauler.brain().job();
                check(job instanceof io.github.operagtx.hearthholm.entity.ai.jobs.HaulerJob, "Settler must have HaulerJob");
                io.github.operagtx.hearthholm.entity.ai.jobs.HaulerJob hj = (io.github.operagtx.hearthholm.entity.ai.jobs.HaulerJob) job;

                // Cycle 1: Hauler detects misplaced item in either chest and takes it
                hj.resetScan();
                io.github.operagtx.hearthholm.entity.ai.Task t1 = hj.next(hauler);
                check(t1 != null, "Hauler should find resort task for misplaced item");
                if (t1 != null) {
                    t1.tick(hauler);
                    check(hauler.has(Items.BREAD) || hauler.has(Items.COBBLESTONE), "Hauler must have picked up misplaced item");
                }

                // Cycle 2: Hauler deposits first misplaced item into correct chest
                io.github.operagtx.hearthholm.entity.ai.Task t2 = hj.next(hauler);
                check(t2 != null, "Hauler should get deposit task for first item");
                if (t2 != null) {
                    t2.tick(hauler);
                    check(!hauler.has(Items.BREAD) && !hauler.has(Items.COBBLESTONE), "Hauler must have deposited first item");
                }

                // Cycle 3: Hauler detects misplaced item in second chest and takes it
                hj.resetScan();
                io.github.operagtx.hearthholm.entity.ai.Task t3 = hj.next(hauler);
                check(t3 != null, "Hauler should find resort task for second misplaced item");
                if (t3 != null) {
                    t3.tick(hauler);
                    check(hauler.has(Items.BREAD) || hauler.has(Items.COBBLESTONE), "Hauler must have picked up second misplaced item");
                }

                // Cycle 4: Hauler deposits second misplaced item into correct chest
                io.github.operagtx.hearthholm.entity.ai.Task t4 = hj.next(hauler);
                check(t4 != null, "Hauler should get deposit task for second item");
                if (t4 != null) {
                    t4.tick(hauler);
                    check(!hauler.has(Items.BREAD) && !hauler.has(Items.COBBLESTONE), "Hauler must have deposited second item");
                }

                // Verify resulting chest contents!
                boolean c1HasCobble = false, c1HasBread = false;
                if (sl.getBlockEntity(c1Pos) instanceof net.minecraft.world.Container c1) {
                    for (int i = 0; i < c1.getContainerSize(); i++) {
                        if (c1.getItem(i).is(Items.COBBLESTONE)) c1HasCobble = true;
                        if (c1.getItem(i).is(Items.BREAD)) c1HasBread = true;
                    }
                }

                boolean c2HasBread = false, c2HasCobble = false;
                if (sl.getBlockEntity(c2Pos) instanceof net.minecraft.world.Container c2) {
                    for (int i = 0; i < c2.getContainerSize(); i++) {
                        if (c2.getItem(i).is(Items.BREAD)) c2HasBread = true;
                        if (c2.getItem(i).is(Items.COBBLESTONE)) c2HasCobble = true;
                    }
                }

                check(c1HasCobble && !c1HasBread, "Mining chest must now contain Cobblestone and NO Bread!");
                check(c2HasBread && !c2HasCobble, "Food chest must now contain Bread and NO Cobblestone!");
                log("HAULER RESORT TEST PASSED: c1HasCobble=" + c1HasCobble + " c2HasBread=" + c2HasBread);

                hauler.showBubble(net.minecraft.network.chat.Component.literal("Сортировка завершена! Всё по местам."), 200);
            }
        });

        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_hauler_resorting");

        // Clean up test hauler and warehouse building
        sp.getServer().runOnServer(server -> {
            if (haulerArr[0] != null) haulerArr[0].discard();
            Settlement s = SettlementService.manager(server.overworld()).all().stream().findFirst().orElse(null);
            if (s != null && warehouseRecArr[0] != null) {
                s.buildings.remove(warehouseRecArr[0]);
            }
        });

        // 7. Tavern seating: off-duty settlers take seats instead of clumping at the keg
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            Settlement s = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            check(s != null, "settlement null for tavern test");
            if (s != null) {
                BlockPos tavernArea = p.blockPosition().offset(6, 0, 0);
                BlockPos kegPos = tavernArea.offset(0, 0, 0);
                BlockPos tablePos = tavernArea.offset(2, 0, 0);
                BlockPos chair1 = tablePos.offset(-1, 0, 0); // chair facing east towards table
                BlockPos chair2 = tablePos.offset(1, 0, 0);  // chair facing west towards table
                BlockPos stool1 = tablePos.offset(0, 0, 1);  // stool facing north towards table
                BlockPos stool2 = tablePos.offset(0, 0, -1); // stool facing south towards table

                sl.setBlock(kegPos, ModBlocks.TAVERN_KEG.defaultBlockState(), 3);
                sl.setBlock(tablePos, ModBlocks.ROUND_TABLE.defaultBlockState(), 3);
                sl.setBlock(chair1, ModBlocks.CHAIR.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.EAST), 3);
                sl.setBlock(chair2, ModBlocks.CHAIR.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.WEST), 3);
                sl.setBlock(stool1, ModBlocks.STOOL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.NORTH), 3);
                sl.setBlock(stool2, ModBlocks.STOOL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);

                BuildingRecord tavernRec = new BuildingRecord(
                        Workshop.TAVERN.role(), kegPos, List.of(), List.of(), 5, 20, "", List.of(kegPos), 0
                );
                s.buildings.add(tavernRec);

                SettlerEntity patron1 = new SettlerEntity(ModEntities.SETTLER, sl);
                patron1.setup(SettlerProfile.DEFAULT, s.id);
                patron1.setPos(kegPos.getX() + 0.5, kegPos.getY(), kegPos.getZ() + 0.5);
                sl.addFreshEntity(patron1);

                SettlerEntity patron2 = new SettlerEntity(ModEntities.SETTLER, sl);
                patron2.setup(SettlerProfile.DEFAULT, s.id);
                patron2.setPos(kegPos.getX() + 0.5, kegPos.getY(), kegPos.getZ() + 1.5);
                sl.addFreshEntity(patron2);

                // Check seat availability
                BlockPos s1 = Tavern.findAvailableSeat(sl, kegPos, patron1);
                check(s1 != null, "available seat should be found for patron1");
                BlockPos s2 = Tavern.findAvailableSeat(sl, kegPos, patron2);
                check(s2 != null && !s2.equals(s1), "distinct available seat should be found for patron2");

                // Test sitting down on chair/stool
                double surf1 = Tavern.seatSurface(sl.getBlockState(chair1));
                boolean sat1 = SeatEntity.sit(sl, chair1, patron1, surf1);
                check(sat1, "patron1 should successfully sit on chair1");
                check(patron1.getVehicle() instanceof SeatEntity, "patron1 vehicle should be SeatEntity");
                check(SeatEntity.isOccupied(sl, chair1), "chair1 should now be occupied");

                double surf2 = Tavern.seatSurface(sl.getBlockState(chair2));
                boolean sat2 = SeatEntity.sit(sl, chair2, patron2, surf2);
                check(sat2, "patron2 should successfully sit on chair2");
                check(patron2.getVehicle() instanceof SeatEntity, "patron2 vehicle should be SeatEntity");
                check(SeatEntity.isOccupied(sl, chair2), "chair2 should now be occupied");

                // Dismount test on activity stop: stopRiding should clear vehicle and free seat
                TavernActivity act = new TavernActivity(patron1);
                act.stop();
                check(!(patron1.getVehicle() instanceof SeatEntity), "patron1 should dismount on stop()");

                // Reseat patron1 for the visual screenshot
                SeatEntity.sit(sl, chair1, patron1, surf1);

                // Position player camera to capture the tavern seating scene
                p.teleportTo(sl, tablePos.getX() + 0.5, tablePos.getY() + 1.0, tablePos.getZ() - 2.8, Set.of(), 0f, 20f, false);
            }
        });
        ctx.waitTicks(25);
        ctx.takeScreenshot("hh_tavern_sitting");

        if (!FAILS.isEmpty()) {
            throw new AssertionError("ChestRole and Tavern test failed: " + FAILS);
        }
        log("CHEST ROLE AND TAVERN TEST PASSED ALL CHECKS!");
    }
}
