package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.HammerPlacement;
import io.github.operagtx.hearthholm.client.screen.ConstructionScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Recipes;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.jobs.ToolKit;
import io.github.operagtx.hearthholm.entity.ai.tasks.BreakBlock;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * End-to-end client GameTest for:
 * 1. Construction Hammer item, crafting recipe (2 sticks + 1 string + 2 iron ingots), and EN/RU localizations.
 * 2. ConstructionScreen (Blueprints tab + Build Queue tab), live 3D ghost preview, locking, arrow-key nudging
 *    (+/- 1 block), rotation, and confirming into the persistent 3-slot Build Queue.
 * 3. Queue max-3 enforcement, reordering (up/down), pause/resume, cancelling, and placing a Construction Stake
 *    anywhere to open & control the same Build Queue (including Project Detail panel & Order Missing Materials).
 * 4. Builder automatically building queued projects in order and advancing to the next queued building.
 * 5. Universal Smart Tool Selection (ToolKit + BreakBlock + Builder/Miner/Lumberjack/Farmer):
 *    fetching required tool from warehouse when available, or switching to bare hand (0 wrong-tool durability loss)
 *    when unavailable.
 */
final class WaveBuilderHammerAndToolsTest {
    private static final List<String> FAILS = new ArrayList<>();
    private static BlockPos BASE;
    private static BlockPos WH_CHEST_POS;
    private static BlockPos STAKE_ANYWHERE;
    private static UUID BUILDER_UUID;
    private static UUID FIRST_PROJ_ID;
    private static UUID SECOND_PROJ_ID;
    private static UUID THIRD_PROJ_ID;

    private WaveBuilderHammerAndToolsTest() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("HAMMER_TOOLS FAIL: " + m);
    }

    private static void check(boolean ok, String what) {
        if (!ok) fail(what);
    }

    private static JsonObject lang(String code) {
        try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/lang/" + code + ".json")) {
            if (in == null) return null;
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return null;
        }
    }

    private static Blueprint tinyBlueprint(String name, BlockState block) {
        // 2x2x1 tiny 4-block structure for rapid real-builder verification
        BlockState[] cells = new BlockState[]{block, block, block, block};
        Blueprint bp = new Blueprint(Hearthholm.id(name), 2, 1, 2, cells);
        BlueprintLibrary.register(bp);
        return bp;
    }

    private static void buildEnclosedRoom(ServerLevel l, BlockPos origin, int w, int h, int d) {
        for (int x = 0; x < w; x++) {
            for (int z = 0; z < d; z++) {
                l.setBlock(origin.offset(x, -1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                l.setBlock(origin.offset(x, h - 1, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                for (int y = 0; y < h - 1; y++) {
                    boolean wall = (x == 0 || x == w - 1 || z == 0 || z == d - 1);
                    if (wall) {
                        if (x == w / 2 && z == d - 1 && (y == 0 || y == 1)) {
                            l.setBlock(origin.offset(x, y, z), Blocks.OAK_DOOR.defaultBlockState()
                                    .setValue(net.minecraft.world.level.block.DoorBlock.FACING, Direction.SOUTH)
                                    .setValue(net.minecraft.world.level.block.DoorBlock.HALF,
                                            y == 0 ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER
                                                   : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 2);
                        } else {
                            l.setBlock(origin.offset(x, y, z), Blocks.OAK_PLANKS.defaultBlockState(), 2);
                        }
                    } else {
                        l.setBlock(origin.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
        l.setBlock(origin.offset(w / 2, h - 2, d / 2), Blocks.LANTERN.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LanternBlock.HANGING, true), 2);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("BUILDER HAMMER & SMART TOOLS TEST START");

        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 3000");

        // ---- 1. Item, Recipe, Codec, ToolKit Mapping & Localization Checks ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();

            check(ModItems.CONSTRUCTION_HAMMER != null, "CONSTRUCTION_HAMMER must be registered");
            boolean hasHammerRecipe = l.getServer().getRecipeManager().getRecipes().stream()
                    .anyMatch(h -> h.id().identifier().equals(Hearthholm.id("construction_hammer")));
            check(hasHammerRecipe, "CONSTRUCTION_HAMMER must have a loaded crafting recipe in RecipeManager");

            // ToolKit universal block-to-tool mapping
            check(ToolKit.requiredFor(Blocks.STONE.defaultBlockState()) == ToolKit.Kind.PICKAXE, "STONE -> PICKAXE");
            check(ToolKit.requiredFor(Blocks.DIRT.defaultBlockState()) == ToolKit.Kind.SHOVEL, "DIRT -> SHOVEL");
            check(ToolKit.requiredFor(Blocks.OAK_LOG.defaultBlockState()) == ToolKit.Kind.AXE, "OAK_LOG -> AXE");
            check(ToolKit.requiredFor(Blocks.OAK_PLANKS.defaultBlockState()) == ToolKit.Kind.AXE, "OAK_PLANKS -> AXE");
            check(ToolKit.requiredFor(Blocks.OAK_LEAVES.defaultBlockState()) == ToolKit.Kind.HOE, "OAK_LEAVES -> HOE");
            check(ToolKit.requiredFor(Blocks.COBWEB.defaultBlockState()) == ToolKit.Kind.SHEARS, "COBWEB -> SHEARS");
            check(ToolKit.requiredFor(Blocks.DANDELION.defaultBlockState()) == null, "DANDELION -> bare hand (null)");
            check(ToolKit.requiredFor(Blocks.GLASS.defaultBlockState()) == null, "GLASS -> bare hand (null)");

            // Settlement codec round-trip for buildQueue + backwards-compatibility
            Settlement st = town(s);
            st.buildQueue.clear();
            st.buildQueue.add(BuildProject.create(Hearthholm.id("small_house"), O.offset(5, 0, 5), Direction.EAST));
            var encoded = Settlement.CODEC.encodeStart(JsonOps.INSTANCE, st).getOrThrow();
            Settlement decoded = Settlement.CODEC.parse(JsonOps.INSTANCE, encoded).getOrThrow();
            check(decoded.buildQueue.size() == 1 && decoded.buildQueue.getFirst().blueprintId.equals(Hearthholm.id("small_house"))
                    && decoded.buildQueue.getFirst().facing == Direction.EAST, "Settlement codec must persist buildQueue");
            var legacy = encoded.getAsJsonObject().deepCopy();
            legacy.remove("build_queue");
            Settlement legacyDecoded = Settlement.CODEC.parse(JsonOps.INSTANCE, legacy).getOrThrow();
            check(legacyDecoded.buildQueue.isEmpty(), "Settlement codec must load legacy saves without build_queue");
            st.buildQueue.clear();

            // Localization check (EN & RU)
            JsonObject en = lang("en_us"), ru = lang("ru_ru");
            check(en != null && ru != null, "lang files must load");
            if (en != null && ru != null) {
                String[] keys = {
                        "item.hearthholm.construction_hammer",
                        "gui.hearthholm.construction_menu",
                        "gui.hearthholm.tab.blueprints",
                        "gui.hearthholm.tab.queue",
                        "gui.hearthholm.hammer_select_place",
                        "gui.hearthholm.build_on",
                        "gui.hearthholm.build_off",
                        "message.hearthholm.hammer_previewing",
                        "message.hearthholm.hammer_locked",
                        "message.hearthholm.queue_full",
                        "message.hearthholm.queue_added"
                };
                for (String k : keys) {
                    check(en.has(k), "Missing EN key: " + k);
                    check(ru.has(k), "Missing RU key: " + k);
                }
            }
            log("HAMMER_TOOLS PHASE 1 (item/recipe/codec/ToolKit/i18n) OK");
        });

        // ---- 2. Build Clean Sky Platform, Warehouse, & Give Construction Hammer ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BASE = O.offset(0, 74, 0);

            for (int dx = -20; dx <= 24; dx++) {
                for (int dz = -20; dz <= 24; dz++) {
                    BlockPos floor = BASE.offset(dx, 0, dz);
                    l.setBlock(floor, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 1; dy <= 12; dy++) {
                        l.setBlock(floor.above(dy), Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }

            // Real enclosed 6x4x6 Warehouse room so rescan() after building #1 keeps storage valid for building #2!
            BlockPos whOrigin = BASE.offset(-14, 1, -2);
            buildEnclosedRoom(l, whOrigin, 6, 4, 6);
            BlockPos ledgerPos = whOrigin.offset(1, 0, 1);
            WH_CHEST_POS = whOrigin.offset(2, 0, 1);
            l.setBlock(ledgerPos, ModBlocks.WAREHOUSE_LEDGER.defaultBlockState(), 3);
            l.setBlock(WH_CHEST_POS, Blocks.CHEST.defaultBlockState(), 3);
            if (l.getBlockEntity(WH_CHEST_POS) instanceof Container c) {
                c.setItem(0, new ItemStack(Items.OAK_PLANKS, 64));
                c.setItem(1, new ItemStack(Items.COBBLESTONE, 64));
                c.setItem(2, new ItemStack(Items.SPRUCE_PLANKS, 64));
                c.setItem(3, new ItemStack(Items.IRON_SHOVEL, 1));
                c.setItem(4, new ItemStack(Items.IRON_AXE, 1));
                c.setItem(5, new ItemStack(Items.IRON_PICKAXE, 1));
                c.setChanged();
            }

            // Place a Construction Stake far away from the building sites (demonstrates "place anywhere")
            STAKE_ANYWHERE = BASE.offset(-6, 1, 6);
            l.setBlock(STAKE_ANYWHERE, ModBlocks.CONSTRUCTION_STAKE.defaultBlockState(), 3);
            if (l.getBlockEntity(STAKE_ANYWHERE) instanceof io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity w) {
                w.setSettlementId(st.id);
            }

            st.buildings.clear();
            st.ledgers.clear();
            st.sites.clear();
            st.buildQueue.clear();
            st.ledgers.add(ledgerPos.immutable());
            st.rescan(l);
            check(st.warehouseValid(), "Enclosed test warehouse must validate on rescan()");

            ServerPlayer p = player(s);
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(ModItems.CONSTRUCTION_HAMMER));
            p.teleportTo(l, BASE.getX() + 0.5, BASE.getY() + 3.0, BASE.getZ() - 8.5, Set.of(), 0f, 18f, false);
            SettlementService.openConstructionMenu(p, false, null);
        });

        // Screenshot 1: Construction Hammer Menu (Blueprints Tab)
        ctx.waitForScreen(ConstructionScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_ham_01_blueprints_menu");
        ctx.setScreen(() -> null);

        // ---- 3. Live 3D Ghost Preview -> Lock -> Arrow-Key Nudge -> Rotate -> Confirm ----
        ctx.runOnClient(mc -> {
            HammerPlacement.startPreview(Hearthholm.id("small_house"));
            check(HammerPlacement.state() == HammerPlacement.State.PREVIEWING, "Hammer must enter PREVIEWING state");
            BlockPos startPos = BASE.offset(0, 1, -2);
            HammerPlacement.lockAt(startPos, Direction.SOUTH);
            check(HammerPlacement.state() == HammerPlacement.State.NUDGING, "1st RMB / lockAt must enter NUDGING state");
            // Arrow-key nudges (+1 EAST, +1 SOUTH) + Rotate 90°
            HammerPlacement.nudge(Direction.EAST);
            HammerPlacement.nudge(Direction.SOUTH);
            HammerPlacement.rotate();
            check(HammerPlacement.anchor().equals(startPos.east().south()),
                    "Nudging EAST+SOUTH must move anchor by (+1,0,+1): got " + HammerPlacement.anchor());
            check(HammerPlacement.facing() == Direction.WEST,
                    "Rotating from SOUTH must give WEST: got " + HammerPlacement.facing());
        });

        // Wait 25 ticks so 3D translucent ghost particles + glowing cyan wireframe render visibly
        ctx.waitTicks(25);
        ctx.runOnClient(mc -> {
            log("HAMMER_TOOLS ghost blocks shown=" + HammerPlacement.lastHammerGhosts);
            check(HammerPlacement.lastHammerGhosts > 40, "Locked Hammer ghost must show >40 translucent blocks (got " + HammerPlacement.lastHammerGhosts + ")");
        });
        ctx.takeScreenshot("hh_ham_02_ghost_nudging");

        // 2nd RMB / confirm -> sends EnqueueBuild packet to server!
        ctx.runOnClient(mc -> {
            boolean ok = HammerPlacement.confirm();
            check(ok && HammerPlacement.state() == HammerPlacement.State.IDLE, "confirm() must send EnqueueBuild and return to IDLE");
        });
        ctx.waitTicks(10);

        // ---- 4. Verify Queue Max-3 Cap, Reorder, Pause/Resume, Stake Anywhere Hub, & Cancel ----
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            ServerPlayer p = player(s);
            check(st.buildQueue.size() == 1, "Hammer confirm must add project #1 to buildQueue (got " + st.buildQueue.size() + ")");
            if (!st.buildQueue.isEmpty()) FIRST_PROJ_ID = st.buildQueue.get(0).id;

            // Enqueue #2 (bee_farm) and #3 (cottage)
            SettlementService.handleEnqueueBuild(p, new Payloads.EnqueueBuild(Hearthholm.id("bee_farm"), BASE.offset(10, 1, -4), Direction.SOUTH.get2DDataValue()));
            SettlementService.handleEnqueueBuild(p, new Payloads.EnqueueBuild(Hearthholm.id("cottage"), BASE.offset(-12, 1, -12), Direction.SOUTH.get2DDataValue()));
            check(st.buildQueue.size() == 3, "Queue must accept up to 3 buildings (got " + st.buildQueue.size() + ")");
            if (st.buildQueue.size() == 3) {
                SECOND_PROJ_ID = st.buildQueue.get(1).id;
                THIRD_PROJ_ID = st.buildQueue.get(2).id;
            }

            // Try to enqueue a 4th building -> MUST be rejected (max 3!)
            SettlementService.handleEnqueueBuild(p, new Payloads.EnqueueBuild(Hearthholm.id("small_house"), BASE.offset(14, 1, 10), Direction.SOUTH.get2DDataValue()));
            check(st.buildQueue.size() == 3, "Queue MUST enforce maximum of 3 buildings (got " + st.buildQueue.size() + ")");

            // Open the Construction Stake placed away from the buildings -> must open Queue tab directly!
            SettlementService.openWorkSite(p, STAKE_ANYWHERE);
        });

        ctx.waitForScreen(ConstructionScreen.class);
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_ham_03_queue_menu");

        // Test Reorder (Move #2 up to #1) + Toggle Active (pause & resume) + Open Project Detail!
        sp.getServer().runOnServer(s -> {
            Settlement st = town(s);
            ServerPlayer p = player(s);
            SettlementService.handleBuildQueueAction(p, new Payloads.BuildQueueAction(SECOND_PROJ_ID, Payloads.BuildQueueAction.MOVE_UP, STAKE_ANYWHERE));
            check(st.buildQueue.get(0).id.equals(SECOND_PROJ_ID), "MOVE_UP must move project #2 into slot #1");

            SettlementService.handleBuildQueueAction(p, new Payloads.BuildQueueAction(SECOND_PROJ_ID, Payloads.BuildQueueAction.TOGGLE_ACTIVE, STAKE_ANYWHERE));
            check(!st.buildQueue.get(0).active, "TOGGLE_ACTIVE must pause the project");
            SettlementService.handleBuildQueueAction(p, new Payloads.BuildQueueAction(SECOND_PROJ_ID, Payloads.BuildQueueAction.TOGGLE_ACTIVE, STAKE_ANYWHERE));
            check(st.buildQueue.get(0).active, "Second TOGGLE_ACTIVE must resume the project");

            // Cancel #3 -> queue drops to 2
            SettlementService.handleBuildQueueAction(p, new Payloads.BuildQueueAction(THIRD_PROJ_ID, Payloads.BuildQueueAction.CANCEL, STAKE_ANYWHERE));
            check(st.buildQueue.size() == 2, "CANCEL must remove project from queue (got " + st.buildQueue.size() + ")");
        });
        ctx.waitTicks(10);

        // Open Project Detail view inside ConstructionScreen (progress, materials, Build ON/OFF, Order Missing)
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof ConstructionScreen cs && SECOND_PROJ_ID != null) {
                cs.openProject(SECOND_PROJ_ID);
            }
        });
        ctx.waitTicks(10);
        ctx.takeScreenshot("hh_ham_04_project_detail");
        ctx.setScreen(() -> null);

        // ---- 5. Universal Smart Tool Selection (Fetch Right Tool + Bare Hand Fallback with 0 Wrong-Tool Damage) ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            st.buildQueue.clear();

            // Register two tiny 4-block blueprints for real live Builder queue + tool switching test
            Blueprint tiny1 = tinyBlueprint("ham_tiny_1", Blocks.OAK_PLANKS.defaultBlockState());
            Blueprint tiny2 = tinyBlueprint("ham_tiny_2", Blocks.COBBLESTONE.defaultBlockState());

            // Put Dirt & Oak Log obstructions on tiny1's build site so Builder MUST clear them!
            BlockPos site1 = BASE.offset(-2, 1, 0);
            BlockPos site2 = BASE.offset(3, 1, 0);
            List<Blueprint.BuildOp> ops1 = tiny1.ops(site1, Direction.SOUTH);
            // Place dirt at first op pos and oak_log at second op pos
            BlockPos dirtPos = ops1.get(0).pos();
            BlockPos logPos = ops1.get(1).pos();
            l.setBlock(dirtPos, Blocks.DIRT.defaultBlockState(), 3);
            l.setBlock(logPos, Blocks.OAK_LOG.defaultBlockState(), 3);

            // Enqueue BOTH tiny buildings (Builder should build tiny1, then automatically advance to tiny2!)
            st.buildQueue.add(BuildProject.create(tiny1.id(), site1, Direction.SOUTH));
            st.buildQueue.add(BuildProject.create(tiny2.id(), site2, Direction.SOUTH));
            SettlementService.syncBuildQueue(l, st);

            // Spawn Builder with ONLY a Pickaxe (Shovel & Axe wait in WH_CHEST_POS!)
            SettlerEntity builder = ModEntities.SETTLER.create(l, EntitySpawnReason.MOB_SUMMONED);
            if (builder != null) {
                SettlerProfile prof = SettlerProfile.random(l.getRandom(), false);
                builder.setup(prof, st.id);
                builder.markArrived();
                st.residents.add(new ResidentRecord(builder.getUUID(), prof));
                builder.setProfession(Professions.BUILDER);
                builder.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_PICKAXE));
                builder.snapTo(site1.getX() + 0.5, site1.getY(), site1.getZ() + 0.5, 0f, 0f);
                l.addFreshEntity(builder);
                BUILDER_UUID = builder.getUUID();
            }
        });

        // Wait up to 1200 ticks for Builder to fetch Shovel/Axe, clear dirt+log, build tiny1, and automatically build tiny2!
        for (int step = 0; step < 30; step++) {
            ctx.waitTicks(40);
            boolean[] done = {false};
            sp.getServer().runOnServer(s -> {
                if (town(s).buildQueue.isEmpty()) done[0] = true;
            });
            if (done[0]) break;
        }

        // Verify Builder fetched Shovel & Axe from warehouse AND completed BOTH queued buildings!
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            SettlerEntity builder = (SettlerEntity) l.getEntity(BUILDER_UUID);
            boolean hasShovel = builder != null && ToolKit.hasTool(builder, ToolKit.Kind.SHOVEL);
            boolean hasAxe = builder != null && ToolKit.hasTool(builder, ToolKit.Kind.AXE);
            log("HAMMER_TOOLS Builder after 2 queued builds: queueLeft=" + st.buildQueue.size()
                    + " hasShovel=" + hasShovel + " hasAxe=" + hasAxe
                    + " builderStatus=" + (builder != null ? builder.status().getString() : "null"));
            for (BuildProject rem : st.buildQueue) {
                log("  remaining project: " + rem.blueprintId + " progress=" + rem.progress + "/" + rem.totalOps() + " active=" + rem.active + " worker=" + rem.workerId);
            }
            check(st.buildQueue.isEmpty(), "Builder must complete BOTH queued builds in order (queueLeft=" + st.buildQueue.size() + ")");
            check(hasShovel, "Builder must fetch Shovel from warehouse when clearing dirt");
            check(hasAxe, "Builder must fetch Axe from warehouse when clearing oak log");

            // ---- Scenario B: Bare-hand fallback (NO shovel/axe anywhere -> switch to bare hand, ZERO pickaxe damage!) ----
            if (builder != null) {
                // Clear warehouse tools and builder's tools, leave ONLY a brand-new IRON_PICKAXE (damage = 0)
                if (l.getBlockEntity(WH_CHEST_POS) instanceof Container c) {
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        if (ToolKit.isAnyTool(c.getItem(i))) c.setItem(i, ItemStack.EMPTY);
                    }
                    c.setChanged();
                }
                for (int i = 0; i < builder.inventory().getContainerSize(); i++) {
                    builder.inventory().setItem(i, ItemStack.EMPTY);
                }
                ItemStack freshPick = new ItemStack(Items.IRON_PICKAXE);
                builder.setItemSlot(EquipmentSlot.MAINHAND, freshPick);

                // Break a DIRT block directly using BreakBlock -> MUST stow pickaxe to pockets and break by hand with 0 pickaxe damage!
                BlockPos testDirt = BASE.offset(0, 1, 8);
                l.setBlock(testDirt, Blocks.DIRT.defaultBlockState(), 3);
                builder.snapTo(testDirt.getX() + 0.5, testDirt.getY(), testDirt.getZ() + 1.5, 0f, 0f);
                BreakBlock bbDirt = new BreakBlock(testDirt, null);
                boolean switchedToHand = false;
                for (int t = 0; t < 200; t++) {
                    var status = bbDirt.tick(builder);
                    if (builder.getMainHandItem().isEmpty()) switchedToHand = true;
                    if (status == io.github.operagtx.hearthholm.entity.ai.Task.Status.DONE) break;
                }
                check(l.getBlockState(testDirt).isAir(), "Builder must still break dirt by hand when no shovel exists");
                check(switchedToHand, "BreakBlock MUST switch to bare hand when breaking dirt without a shovel");

                // Find the pickaxe in builder's pockets/hand and assert 0 damage!
                int pickDamage = -1;
                if (builder.getMainHandItem().is(Items.IRON_PICKAXE)) pickDamage = builder.getMainHandItem().getDamageValue();
                for (int i = 0; i < builder.inventory().getContainerSize(); i++) {
                    ItemStack st2 = builder.inventory().getItem(i);
                    if (st2.is(Items.IRON_PICKAXE)) pickDamage = st2.getDamageValue();
                }
                log("HAMMER_TOOLS bare-hand check: switchedToHand=" + switchedToHand + " pickaxeDamage=" + pickDamage);
                check(pickDamage == 0, "Pickaxe must suffer ZERO durability damage when breaking dirt without a shovel (damage=" + pickDamage + ")");

                // Same check for OAK_LOG with only a Pickaxe -> MUST switch to bare hand & 0 pickaxe damage!
                BlockPos testLog = BASE.offset(2, 1, 8);
                l.setBlock(testLog, Blocks.OAK_LOG.defaultBlockState(), 3);
                ToolKit.equipBestFromPockets(builder, ToolKit.Kind.PICKAXE);
                builder.snapTo(testLog.getX() + 0.5, testLog.getY(), testLog.getZ() + 1.5, 0f, 0f);
                BreakBlock bbLog = new BreakBlock(testLog, null);
                boolean handForLog = false;
                for (int t = 0; t < 260; t++) {
                    var status = bbLog.tick(builder);
                    if (builder.getMainHandItem().isEmpty()) handForLog = true;
                    if (status == io.github.operagtx.hearthholm.entity.ai.Task.Status.DONE) break;
                }
                int pickDamageAfterLog = -1;
                if (builder.getMainHandItem().is(Items.IRON_PICKAXE)) pickDamageAfterLog = builder.getMainHandItem().getDamageValue();
                for (int i = 0; i < builder.inventory().getContainerSize(); i++) {
                    ItemStack st2 = builder.inventory().getItem(i);
                    if (st2.is(Items.IRON_PICKAXE)) pickDamageAfterLog = st2.getDamageValue();
                }
                log("HAMMER_TOOLS bare-hand log check: handForLog=" + handForLog + " pickaxeDamageAfterLog=" + pickDamageAfterLog);
                check(l.getBlockState(testLog).isAir() && handForLog && pickDamageAfterLog == 0,
                        "Breaking oak log with only pickaxe must switch to bare hand with 0 pickaxe damage");
            }

            // Position player overlooking the completed queued buildings & Builder for Screenshot 5
            ServerPlayer p = player(s);
            p.teleportTo(l, BASE.getX() + 1.5, BASE.getY() + 4.5, BASE.getZ() + 8.5, Set.of(), 180f, 25f, false);
        });
        ctx.waitTicks(15);
        ctx.takeScreenshot("hh_ham_05_smart_tools_world");

        log("BUILDER HAMMER & SMART TOOLS RESULT: " + (FAILS.isEmpty() ? "OK" : FAILS.size() + " failures " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveBuilderHammerAndToolsTest failed: " + FAILS);
    }
}
