package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.client.render.ChestBadgeRenderer;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.Task;
import io.github.operagtx.hearthholm.entity.ai.jobs.HaulerJob;
import io.github.operagtx.hearthholm.entity.ai.tasks.Wait;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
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
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end GameTest for smart stack-first depositing, warehouse consolidation,
 * intra-chest stack compaction, and anti-ping-pong / edge-case guarantees.
 *
 * Scenarios verified:
 * 1. Smart Deposit: hauler carrying Wheat + Carrots deposits each into the matching FOOD chest
 *    that already holds that item (skipping an earlier empty FOOD chest and not mixing them).
 * 2. Cross-Chest Consolidation + Mismatched Role + Intra-Chest Compaction:
 *    - Chest A (FOOD): 16 Wheat + [10 Bread (slot 1), 6 Bread (slot 5)]
 *    - Chest B (FOOD): 10 Wheat
 *    - Chest C (FOOD): 8 Wheat
 *    - Chest D (MINING): 5 Wheat (mismatched!)
 *    Result: Chest A holds 39 Wheat in ONE stack and 16 Bread in ONE stack; Chests B, C, D hold 0 Wheat.
 * 3. Anti-Ping-Pong with Full Chests & Overflowing Partial Stacks:
 *    - Chest A (FOOD): 40 Wheat + 26 full stacks of Carrots (no empty slots, freeCap=24)
 *    - Chest B (FOOD): 40 Wheat + 26 full stacks of Carrots (no empty slots, freeCap=24)
 *    Result: Exactly 24 Wheat moves B -> A (A becomes 64 full, B becomes 16), then terminates immediately (0 ping-pong).
 * 4. Non-Stackable Items & Distinct DataComponents (damaged vs undamaged Iron Pickaxe):
 *    - Undamaged Iron Pickaxes consolidate into one SMITH chest without illegal stacking,
 *      while damaged pickaxe remains untouched and termination is guaranteed.
 * 5. General (ALL) Chest Consolidation when Specialized Chest is Full:
 *    - Full FOOD chest (27x64 Bread) + ALL chest 1 (16 Wheat) + ALL chest 2 (10 Wheat)
 *    Result: ALL chest 1 holds 26 Wheat in ONE stack, ALL chest 2 becomes empty.
 */
final class WaveHaulerStackingTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveHaulerStackingTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("HAULER_STACKING FAIL " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static int countItem(ServerLevel sl, BlockPos pos, Item item) {
        if (!(sl.getBlockEntity(pos) instanceof Container c)) return 0;
        int total = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && s.is(item)) total += s.getCount();
        }
        return total;
    }

    private static int stackSlotsOf(ServerLevel sl, BlockPos pos, Item item) {
        if (!(sl.getBlockEntity(pos) instanceof Container c)) return 0;
        int slots = 0;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack s = c.getItem(i);
            if (!s.isEmpty() && s.is(item)) slots++;
        }
        return slots;
    }

    private static void clearChest(ServerLevel sl, BlockPos pos) {
        if (sl.getBlockEntity(pos) instanceof Container c) {
            c.clearContent();
            c.setChanged();
        }
    }

    /** Runs HaulerJob cycles until idle (returns Wait) or maxSteps reached. Returns number of non-idle steps executed. */
    private static int runHaulerUntilIdle(SettlerEntity hauler, HaulerJob job, int maxSteps) {
        int steps = 0;
        for (int i = 0; i < maxSteps; i++) {
            job.resetScan();
            Task t = job.next(hauler);
            if (t == null || t instanceof Wait) {
                return steps;
            }
            Task.Status st = t.tick(hauler);
            if (st == Task.Status.FAILED) {
                fail("Hauler task failed at step " + i + ": " + t);
                return steps;
            }
            steps++;
        }
        fail("Hauler did not become idle within " + maxSteps + " steps (possible infinite loop!)");
        return steps;
    }

    private static void openChestForScreenshot(
            ClientGameTestContext ctx,
            TestSingleplayerContext sp,
            BlockPos chestPos,
            String title,
            String screenshotName
    ) {
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            ServerPlayer p = player(server);
            if (sl.getBlockEntity(chestPos) instanceof Container c) {
                p.openMenu(new SimpleMenuProvider(
                        (syncId, inv, pl) -> ChestMenu.threeRows(syncId, inv, c),
                        Component.literal(title)
                ));
            }
        });
        ctx.waitForScreen(ContainerScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot(screenshotName);
        ctx.setScreen(() -> null);
        ctx.waitTicks(5);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("HAULER_STACKING TEST START");

        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");

        final BlockPos[] chests = new BlockPos[4]; // [0]=A, [1]=B, [2]=C, [3]=D
        final BlockPos[] centerRef = new BlockPos[1];
        final SettlerEntity[] haulerRef = new SettlerEntity[1];
        final BuildingRecord[] warehouseRef = new BuildingRecord[1];
        final List<BuildingRecord> savedBuildings = new ArrayList<>();
        final List<Settlement.SiteRecord> savedSites = new ArrayList<>();

        // ---- Setup isolated test warehouse with 4 non-adjacent single chests around center ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            BlockPos center = O.offset(24, 0, 24);
            centerRef[0] = center;

            // Clear flat platform
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    for (int y = -1; y <= 4; y++) {
                        sl.setBlockAndUpdate(center.offset(x, y, z),
                                y == -1 ? Blocks.OAK_PLANKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }

            // 4 diagonal chests around center (distance sqrt(2) = 1.41 < 2.3 reach, zero orthogonal adjacency -> single chests)
            chests[0] = center.offset(-1, 0, -1); // A (canonical smallest pos)
            chests[1] = center.offset(1, 0, -1);  // B
            chests[2] = center.offset(-1, 0, 1);  // C
            chests[3] = center.offset(1, 0, 1);   // D

            sl.setBlockAndUpdate(chests[0], Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
            sl.setBlockAndUpdate(chests[1], Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.SOUTH));
            sl.setBlockAndUpdate(chests[2], Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH));
            sl.setBlockAndUpdate(chests[3], Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH));

            Settlement st = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            check(st != null, "Settlement must exist");
            if (st == null) return;

            // Temporarily isolate settlement warehouse & sites to ONLY our 4 test chests so existing village sites don't interfere
            for (BuildingRecord br : st.buildings) {
                if (br.is(BuildingRecord.WAREHOUSE)) savedBuildings.add(br);
            }
            st.buildings.removeAll(savedBuildings);
            savedSites.addAll(st.sites);
            st.sites.clear();

            BuildingRecord testWarehouse = new BuildingRecord(
                    BuildingRecord.WAREHOUSE, center, List.of(),
                    List.of(chests[0], chests[1], chests[2], chests[3]),
                    1, 10, "", List.of(), 0
            );
            st.buildings.add(testWarehouse);
            warehouseRef[0] = testWarehouse;

            // Spawn Hauler at center
            SettlerProfile prof = SettlerProfile.random(sl.getRandom(), false);
            SettlerEntity hauler = ModEntities.SETTLER.create(sl, EntitySpawnReason.MOB_SUMMONED);
            check(hauler != null, "Hauler entity must spawn");
            if (hauler != null) {
                hauler.setup(prof, st.id);
                hauler.setProfession(Professions.HAULER);
                hauler.snapTo(center.getX() + 0.5, center.getY(), center.getZ() + 0.5, 0f, 0f);
                hauler.setOnGround(true);
                hauler.setNoAi(true);
                sl.addFreshEntity(hauler);
                haulerRef[0] = hauler;
            }
        });

        ctx.waitTicks(5);

        // =========================================================================
        // SCENARIO 1: Smart Stack-First Deposit (no fragmentation when depositing)
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity hauler = haulerRef[0];
            HaulerJob job = (HaulerJob) hauler.brain().job();

            for (BlockPos p : chests) clearChest(sl, p);
            st.setChestRole(chests[0], "food");   // A: EMPTY (smallest pos!)
            st.setChestRole(chests[1], "food");   // B: holds 16 Wheat
            st.setChestRole(chests[2], "food");   // C: holds 16 Carrots
            st.setChestRole(chests[3], "mining"); // D: Mining

            ((Container) sl.getBlockEntity(chests[1])).setItem(0, new ItemStack(Items.WHEAT, 16));
            ((Container) sl.getBlockEntity(chests[2])).setItem(0, new ItemStack(Items.CARROT, 16));

            // Give hauler 10 Wheat AND 12 Carrots in pockets
            hauler.inventory().clearContent();
            hauler.inventory().setItem(0, new ItemStack(Items.WHEAT, 10));
            hauler.inventory().setItem(1, new ItemStack(Items.CARROT, 12));

            // Verify StoragePlanner picks chest B for Wheat and chest C for Carrots (NOT empty chest A!)
            BlockPos bestWheat = StoragePlanner.findBestDepositTarget(sl, st, new ItemStack(Items.WHEAT, 10));
            BlockPos bestCarrot = StoragePlanner.findBestDepositTarget(sl, st, new ItemStack(Items.CARROT, 12));
            check(chests[1].equals(bestWheat), "Best deposit target for Wheat must be Chest B (has 16 Wheat), got " + bestWheat);
            check(chests[2].equals(bestCarrot), "Best deposit target for Carrots must be Chest C (has 16 Carrots), got " + bestCarrot);

            int steps = runHaulerUntilIdle(hauler, job, 10);
            log("Scenario 1 (Smart Deposit) finished in " + steps + " steps");

            check(countItem(sl, chests[0], Items.WHEAT) == 0 && countItem(sl, chests[0], Items.CARROT) == 0,
                    "Empty Chest A must remain empty after smart stack-first deposit!");
            check(countItem(sl, chests[1], Items.WHEAT) == 26 && stackSlotsOf(sl, chests[1], Items.WHEAT) == 1,
                    "Chest B must have 26 Wheat in 1 stack, got count=" + countItem(sl, chests[1], Items.WHEAT) + " slots=" + stackSlotsOf(sl, chests[1], Items.WHEAT));
            check(countItem(sl, chests[2], Items.CARROT) == 28 && stackSlotsOf(sl, chests[2], Items.CARROT) == 1,
                    "Chest C must have 28 Carrots in 1 stack, got count=" + countItem(sl, chests[2], Items.CARROT) + " slots=" + stackSlotsOf(sl, chests[2], Items.CARROT));
            check(countItem(sl, chests[1], Items.CARROT) == 0 && countItem(sl, chests[2], Items.WHEAT) == 0,
                    "Carrots and Wheat must NOT be mixed across chests when each has its own home chest!");
        });

        // =========================================================================
        // SCENARIO 2: Cross-Chest Consolidation + Mismatched Role + Intra-Chest Compaction
        //             (with BEFORE and AFTER screenshots!)
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            ServerPlayer p = player(server);

            for (BlockPos pos : chests) clearChest(sl, pos);
            st.setChestRole(chests[0], "food");   // A: 16 Wheat + fragmented Bread (10 in slot 1, 6 in slot 5)
            st.setChestRole(chests[1], "food");   // B: 10 Wheat
            st.setChestRole(chests[2], "food");   // C: 8 Wheat
            st.setChestRole(chests[3], "mining"); // D: 5 Wheat (mismatched!) + 12 Cobblestone
            SettlementService.syncChestRoles(sl, st);

            Container cA = (Container) sl.getBlockEntity(chests[0]);
            cA.setItem(0, new ItemStack(Items.WHEAT, 16));
            cA.setItem(1, new ItemStack(Items.BREAD, 10));
            cA.setItem(5, new ItemStack(Items.BREAD, 6));
            cA.setChanged();

            Container cB = (Container) sl.getBlockEntity(chests[1]);
            cB.setItem(0, new ItemStack(Items.WHEAT, 10));
            cB.setChanged();

            Container cC = (Container) sl.getBlockEntity(chests[2]);
            cC.setItem(0, new ItemStack(Items.WHEAT, 8));
            cC.setChanged();

            Container cD = (Container) sl.getBlockEntity(chests[3]);
            cD.setItem(0, new ItemStack(Items.WHEAT, 5));
            cD.setItem(1, new ItemStack(Items.COBBLESTONE, 12));
            cD.setChanged();

            // Position camera close to warehouse (< 5 blocks so chest role badges are visible)
            BlockPos center = centerRef[0];
            p.teleportTo(sl, center.getX() + 0.5, center.getY() + 2.2, center.getZ() - 3.2, Set.of(), 0f, 32f, false);
            haulerRef[0].showBubble(Component.literal("Пшеница разбросана (16 + 10 + 8 + 5)! Начинаю сортировку..."), 200);
        });

        ctx.runOnClient(mc -> ChestBadgeRenderer.update(Map.of(
                chests[0], "food", chests[1], "food", chests[2], "food", chests[3], "mining"
        )));
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(20);
        ctx.takeScreenshot("hh_stack_01_before_world");

        // Capture BEFORE Chest GUIs
        openChestForScreenshot(ctx, sp, chests[0], "ДО: Сундук Еды №1 (16 пшеницы, хлеб 10+6)", "hh_stack_02_before_chest_a");
        openChestForScreenshot(ctx, sp, chests[1], "ДО: Сундук Еды №2 (10 пшеницы)", "hh_stack_03_before_chest_b");

        // Run hauler until warehouse is 100% sorted, consolidated, and compacted
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity hauler = haulerRef[0];
            HaulerJob job = (HaulerJob) hauler.brain().job();

            int steps = runHaulerUntilIdle(hauler, job, 25);
            log("Scenario 2 (Full Consolidation + Compaction) finished in " + steps + " steps");

            int aWheat = countItem(sl, chests[0], Items.WHEAT);
            int aWheatSlots = stackSlotsOf(sl, chests[0], Items.WHEAT);
            int aBread = countItem(sl, chests[0], Items.BREAD);
            int aBreadSlots = stackSlotsOf(sl, chests[0], Items.BREAD);
            int bWheat = countItem(sl, chests[1], Items.WHEAT);
            int cWheat = countItem(sl, chests[2], Items.WHEAT);
            int dWheat = countItem(sl, chests[3], Items.WHEAT);
            int dCobble = countItem(sl, chests[3], Items.COBBLESTONE);

            log("After consolidation: A(wheat=" + aWheat + " in " + aWheatSlots + " slot, bread=" + aBread + " in " + aBreadSlots
                    + " slot), B(wheat=" + bWheat + "), C(wheat=" + cWheat + "), D(wheat=" + dWheat + ", cobble=" + dCobble + ")");

            check(aWheat == 39 && aWheatSlots == 1,
                    "Chest A must have all 39 Wheat merged in ONE stack! Got " + aWheat + " in " + aWheatSlots + " slots");
            check(aBread == 16 && aBreadSlots == 1,
                    "Chest A must have 16 Bread compacted into ONE stack! Got " + aBread + " in " + aBreadSlots + " slots");
            check(bWheat == 0, "Chest B must have 0 Wheat after consolidation, got " + bWheat);
            check(cWheat == 0, "Chest C must have 0 Wheat after consolidation, got " + cWheat);
            check(dWheat == 0 && dCobble == 12, "Chest D (MINING) must have 0 Wheat and keep 12 Cobblestone!");

            // Verify zero remaining work in StoragePlanner
            check(StoragePlanner.planMismatchedMove(sl, st, hauler.inventory()) == null, "No mismatched moves should remain");
            check(StoragePlanner.planGeneralToSpecializedMove(sl, st, hauler.inventory()) == null, "No general->specialized moves should remain");
            check(StoragePlanner.planConsolidationMove(sl, st, hauler.inventory()) == null, "No consolidation moves should remain");
            check(StoragePlanner.planCompaction(sl, st) == null, "No intra-chest compaction should remain");

            hauler.showBubble(Component.literal("Готово! Вся пшеница (39) и хлеб (16) в одном сундуке!"), 200);
        });

        // Capture AFTER Chest GUIs & world view
        openChestForScreenshot(ctx, sp, chests[0], "ПОСЛЕ: Сундук Еды №1 (39 пшеницы + 16 хлеба)", "hh_stack_04_after_chest_a");
        openChestForScreenshot(ctx, sp, chests[1], "ПОСЛЕ: Сундук Еды №2 (пусто — всё перенесено!)", "hh_stack_05_after_chest_b");

        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_stack_06_after_world");

        // =========================================================================
        // SCENARIO 3: Anti-Ping-Pong with Full Chests & Partial Stack Overflow (40 + 40 -> 64 + 16)
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity hauler = haulerRef[0];
            HaulerJob job = (HaulerJob) hauler.brain().job();

            for (BlockPos pos : chests) clearChest(sl, pos);
            st.setChestRole(chests[0], "food");
            st.setChestRole(chests[1], "food");
            st.setChestRole(chests[2], "mining");
            st.setChestRole(chests[3], "mining");

            Container cA = (Container) sl.getBlockEntity(chests[0]);
            Container cB = (Container) sl.getBlockEntity(chests[1]);
            cA.setItem(0, new ItemStack(Items.WHEAT, 40));
            cB.setItem(0, new ItemStack(Items.WHEAT, 40));
            for (int i = 1; i < 27; i++) {
                cA.setItem(i, new ItemStack(Items.CARROT, 64));
                cB.setItem(i, new ItemStack(Items.CARROT, 64));
            }
            cA.setChanged();
            cB.setChanged();

            int steps = runHaulerUntilIdle(hauler, job, 10);
            log("Scenario 3 (Overflow 40+40 -> 64+16, zero ping-pong) finished in " + steps + " steps");

            check(countItem(sl, chests[0], Items.WHEAT) == 64, "Chest A must reach exact 64 Wheat, got " + countItem(sl, chests[0], Items.WHEAT));
            check(countItem(sl, chests[1], Items.WHEAT) == 16, "Chest B must hold exact 16 remainder Wheat, got " + countItem(sl, chests[1], Items.WHEAT));
            check(hauler.inventory().isEmpty(), "Hauler pockets must be empty (no leftover stuck in inventory)");
            check(steps == 2, "Should complete in exactly 2 steps (1 pickup of 24 + 1 delivery), took " + steps);
        });

        // =========================================================================
        // SCENARIO 4: Non-Stackable Items & Distinct DataComponents (Undamaged vs Damaged Pickaxes)
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity hauler = haulerRef[0];
            HaulerJob job = (HaulerJob) hauler.brain().job();

            for (BlockPos pos : chests) clearChest(sl, pos);
            st.setChestRole(chests[0], "smith");
            st.setChestRole(chests[1], "smith");
            st.setChestRole(chests[2], "mining");
            st.setChestRole(chests[3], "mining");

            ItemStack fresh1 = new ItemStack(Items.IRON_PICKAXE);
            ItemStack fresh2 = new ItemStack(Items.IRON_PICKAXE);
            ItemStack damaged = new ItemStack(Items.IRON_PICKAXE);
            damaged.setDamageValue(50);

            Container cA = (Container) sl.getBlockEntity(chests[0]);
            Container cB = (Container) sl.getBlockEntity(chests[1]);
            cA.setItem(0, fresh1);
            cB.setItem(0, fresh2);
            cB.setItem(1, damaged);
            cA.setChanged();
            cB.setChanged();

            int steps = runHaulerUntilIdle(hauler, job, 10);
            log("Scenario 4 (Non-stackable + DataComponents) finished in " + steps + " steps");

            check(countItem(sl, chests[0], Items.IRON_PICKAXE) == 2 && stackSlotsOf(sl, chests[0], Items.IRON_PICKAXE) == 2,
                    "Chest A must have 2 undamaged Iron Pickaxes in 2 separate slots (maxStackSize=1)");
            check(countItem(sl, chests[1], Items.IRON_PICKAXE) == 1,
                    "Chest B must keep the 1 damaged Iron Pickaxe (distinct DataComponents)");
            ItemStack remaining = ((Container) sl.getBlockEntity(chests[1])).getItem(1);
            check(remaining.is(Items.IRON_PICKAXE) && remaining.getDamageValue() == 50,
                    "Damaged pickaxe durability must be preserved intact!");
        });

        // =========================================================================
        // SCENARIO 5: General (ALL) Chest Consolidation when Specialized Chest is Full
        // =========================================================================
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            Settlement st = SettlementService.manager(sl).all().iterator().next();
            SettlerEntity hauler = haulerRef[0];
            HaulerJob job = (HaulerJob) hauler.brain().job();

            for (BlockPos pos : chests) clearChest(sl, pos);
            st.setChestRole(chests[0], "food"); // Full specialized chest
            st.setChestRole(chests[1], "all");  // General chest 1: 16 Wheat
            st.setChestRole(chests[2], "all");  // General chest 2: 10 Wheat
            st.setChestRole(chests[3], "mining");

            Container cFoodFull = (Container) sl.getBlockEntity(chests[0]);
            for (int i = 0; i < 27; i++) cFoodFull.setItem(i, new ItemStack(Items.BREAD, 64));
            cFoodFull.setChanged();

            ((Container) sl.getBlockEntity(chests[1])).setItem(0, new ItemStack(Items.WHEAT, 16));
            ((Container) sl.getBlockEntity(chests[2])).setItem(0, new ItemStack(Items.WHEAT, 10));

            int steps = runHaulerUntilIdle(hauler, job, 10);
            log("Scenario 5 (ALL-tier consolidation while FOOD is full) finished in " + steps + " steps");

            check(countItem(sl, chests[1], Items.WHEAT) == 26 && stackSlotsOf(sl, chests[1], Items.WHEAT) == 1,
                    "General Chest 1 must consolidate all 26 Wheat in 1 stack, got " + countItem(sl, chests[1], Items.WHEAT));
            check(countItem(sl, chests[2], Items.WHEAT) == 0,
                    "General Chest 2 must be empty after ALL-tier consolidation");
            check(countItem(sl, chests[0], Items.BREAD) == 27 * 64,
                    "Full FOOD chest must remain untouched");
        });

        // ---- Cleanup ----
        sp.getServer().runOnServer(server -> {
            ServerLevel sl = server.overworld();
            if (haulerRef[0] != null) haulerRef[0].discard();
            Settlement st = SettlementService.manager(sl).all().stream().findFirst().orElse(null);
            if (st != null) {
                if (warehouseRef[0] != null) st.buildings.remove(warehouseRef[0]);
                st.buildings.addAll(savedBuildings);
                st.sites.addAll(savedSites);
                for (BlockPos p : chests) st.setChestRole(p, "all");
            }
        });

        if (!FAILS.isEmpty()) {
            throw new AssertionError("Hauler Stacking test failed: " + String.join("; ", FAILS));
        }
        log("HAULER_STACKING TEST PASSED ALL CHECKS!");
    }
}
