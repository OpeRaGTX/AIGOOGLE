package io.github.operagtx.hearthholm.test;

import com.mojang.serialization.DynamicOps;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.blueprint.BuildProject;
import io.github.operagtx.hearthholm.client.screen.RoadsScreen;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.social.FamilyData;
import io.github.operagtx.hearthholm.town.council.Council;
import io.github.operagtx.hearthholm.town.road.Convoys;
import io.github.operagtx.hearthholm.town.road.Migration;
import io.github.operagtx.hearthholm.town.road.RoadPath;
import io.github.operagtx.hearthholm.town.road.Roads;
import io.github.operagtx.hearthholm.world.village.*;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave T3 Client GameTest (HH_FAST_T3):
 * 1. Road building rules, cost, limits, foreign/far rejections, C2S validation, and Mason/Builder road path laying.
 * 2. Convoys (food surplus/reserve, goods/council/build surplus, T2/mark protection, full warehouse zero-loss retry, deleted town return).
 * 3. Inter-town migration (full NBT identity, pocket deposit, ResidentRecord transfer, guard & apprentice exclusions) & inter-town wedding.
 * 4. Allied villages (2 unarmed guests on town festival, non-ally 0, mood & friendship, departure/unload cleanup, feast invite/visit rewards, village wedding).
 * 5. Codec persistence & backward compatibility + RoadsScreen UI (RU/EN 854x480 truncation check + C2S) + 3 screenshots.
 */
final class WaveT3Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveT3Test() {}

    private static void fail(String m) {
        FAILS.add(m);
        log("T3 FAIL: " + m);
    }

    private static void check(boolean ok, String m) {
        if (!ok) fail(m);
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 10) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(10);
        }
        return -1;
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
    }

    private static Settlement townByDesk(ServerLevel sl, BlockPos desk) {
        return SettlementService.deskSettlement(sl, desk);
    }

    private static void buildSimpleTown(ServerLevel sl, ServerPlayer founder, BlockPos base, BlockPos outDeskOut) {
        // Preload chunks around new town before building
        for (int cx = (base.getX() - 24) >> 4; cx <= (base.getX() + 24) >> 4; cx++) {
            for (int cz = (base.getZ() - 24) >> 4; cz <= (base.getZ() + 24) >> 4; cz++) {
                sl.getChunk(cx, cz, ChunkStatus.FULL, true);
            }
        }
        for (int dx = -12; dx <= 18; dx++) {
            for (int dz = -12; dz <= 18; dz++) {
                for (int dy = 0; dy <= 6; dy++) sl.setBlock(base.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                sl.setBlock(base.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                for (int dy = 2; dy <= 6; dy++) sl.setBlock(base.offset(dx, -dy, dz), Blocks.STONE.defaultBlockState(), 2);
            }
        }
        // Hall + 4 beds
        boxAt(sl, base, 0, 0, 0, 8, 3, 8, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        placeDoor(sl, base.offset(4, 0, 0));
        sl.setBlock(outDeskOut, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
        for (int bx : new int[]{1, 3, 5, 7}) placeBed(sl, base.offset(bx, 0, 6));
        sl.setBlock(base.offset(4, 2, 1), Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
        SettlementService.onDeskPlaced(sl, outDeskOut, founder);

        // Warehouse with 1 empty chest
        boxAt(sl, base, 10, 0, 0, 15, 3, 5, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        placeDoor(sl, base.offset(12, 0, 0));
        BlockPos ledger = base.offset(12, 0, 3);
        sl.setBlock(ledger, ModBlocks.WAREHOUSE_LEDGER.defaultBlockState(), 3);
        sl.setBlock(base.offset(11, 0, 2), Blocks.CHEST.defaultBlockState(), 3);
        sl.setBlock(base.offset(14, 0, 2), Blocks.CHEST.defaultBlockState(), 3);
        SettlementService.onLedgerPlaced(sl, ledger, founder);

        Settlement st = townByDesk(sl, outDeskOut);
        if (st != null) st.rescan(sl);
    }

    private static void boxAt(ServerLevel l, BlockPos orig, int x0, int y0, int z0, int x1, int y1, int z1, BlockState wall, BlockState roof) {
        for (int y = y0; y <= y1 + 1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                    BlockPos p = orig.offset(x, y, z);
                    if (y == y1 + 1) l.setBlock(p, roof, 3);
                    else if (y == y0 - 1) l.setBlock(p, wall, 3);
                    else l.setBlock(p, edge ? wall : Blocks.AIR.defaultBlockState(), 3);
                }
            }
        }
    }

    private static void placeDoor(ServerLevel l, BlockPos p) {
        BlockState d = Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, Direction.NORTH);
        l.setBlock(p, d.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), 2);
        l.setBlock(p.above(), d.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), 3);
    }

    private static void placeBed(ServerLevel l, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        l.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        l.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static SettlerEntity spawnResident(ServerLevel sl, Settlement st, BlockPos pos, io.github.operagtx.hearthholm.core.Profession prof, int xp) {
        SettlerProfile profile = SettlerProfile.random(sl.getRandom());
        SettlerEntity s = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        s.setup(profile, st.id);
        s.markArrived();
        s.setFood(SettlerEntity.MAX_FOOD);
        s.setHealth(s.getMaxHealth());
        s.setProfession(prof);
        if (xp > 0) s.grantExpeditionXp(xp);
        s.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(s);
        ResidentRecord rec = new ResidentRecord(s.getUUID(), s.profile());
        rec.profession = prof.id();
        st.residents.add(rec);
        st.assignBeds();
        s.syncRecord();
        return s;
    }

    private static void clearWarehouse(ServerLevel sl, Settlement s) {
        for (Container c : Storage.resolve(sl, s.storagePositions())) {
            c.clearContent();
            c.setChanged();
        }
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("T3 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");

        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("title @a clear");

        final BlockPos townBOrigin = O.offset(-300, 0, 0);
        final BlockPos townBDesk = townBOrigin.offset(4, 0, 3);
        final BlockPos village1Pos = O.offset(0, 0, 260);
        final BlockPos village2Pos = O.offset(0, 0, -260);

        final UUID[] ids = new UUID[5]; // [0]=A, [1]=B, [2]=V1(ally), [3]=V2(non-ally), [4]=migrant

        try {
            // =========================================================================
            // PART 1: BUILD TOWN B + ROAD RULES, COST, LIMITS, C2S SECURITY & ROAD PATH
            // =========================================================================
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                ServerPlayer p = player(s);
                p.setGameMode(GameType.CREATIVE);
                Roads.reset();
                VillageFeasts.reset();

                // Flatten grass corridor due West of Town A (for RoadPath screenshot & testing)
                for (int dx = -42; dx <= -1; dx++) {
                    for (int dz = -2; dz <= 8; dz++) {
                        for (int dy = 0; dy <= 5; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                        sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                        sl.setBlock(O.offset(dx, -2, dz), Blocks.DIRT.defaultBlockState(), 2);
                    }
                }
                // Put farmland at Z = DESK.z (x = O.x - 14) and a T1 closed zone at x = O.x - 10 along path
                BlockPos farmBlock = new BlockPos(O.getX() - 14, O.getY() - 1, DESK.getZ());
                sl.setBlock(farmBlock, Blocks.FARMLAND.defaultBlockState(), 3);
                Settlement a = townByDesk(sl, DESK);
                BlockPos closedRoadCell = new BlockPos(O.getX() - 10, O.getY() - 1, DESK.getZ());
                a.closedZone.ensureOrigin(a);
                int cellSz = TerritoryMask.cellSize();
                int clx = Math.floorDiv(closedRoadCell.getX(), cellSz) - a.closedZone.originCellX(a);
                int clz = Math.floorDiv(closedRoadCell.getZ(), cellSz) - a.closedZone.originCellZ(a);
                a.closedZone.setRect(clx, clz, clx, clz, true);

                buildSimpleTown(sl, p, townBOrigin, townBDesk);
                Settlement b = townByDesk(sl, townBDesk);
                check(a != null && b != null && !a.id.equals(b.id), "Failed to create two distinct towns A and B");
                a.name = "Очаг";
                b.name = "Бережок";
                ids[0] = a.id;
                ids[1] = b.id;

                int dist = Roads.horizontalDistance(a.center, b.center);
                check(dist >= 295 && dist <= 305, "Expected ~300 blocks between A and B, got " + dist);

                // Prepare empty A warehouse first: build without stone/marks -> denied, nothing deducted
                clearWarehouse(sl, a);
                a.storagePositions();
                List<Container> aStor = Storage.resolve(sl, a.storagePositions());
                Storage.insert(aStor, new ItemStack(Items.COBBLESTONE, 10)); // less than needed (48)
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
                boolean builtShort = Roads.buildRoad(p, sl, a, b);
                check(!builtShort, "Road built without enough materials");
                check(Roads.countStone(sl, a) == 10, "Stone deducted on failed road build: " + Roads.countStone(sl, a));
                check(a.roadTo(b.id) == null && b.roadTo(a.id) == null, "Partial RoadLink left after failed build");

                // Add exact mix of cobble + gravel + stone_bricks + marks -> build via C2S RoadsAction
                int stoneNeed = Roads.stoneCost(dist);
                int marksNeed = Roads.marksCost(dist);
                Storage.insert(aStor, new ItemStack(Items.GRAVEL, stoneNeed));
                Storage.insert(aStor, new ItemStack(Items.STONE_BRICKS, 16));
                Storage.insert(aStor, new ItemStack(ModItems.HEARTH_MARK, marksNeed + 4));
                int stoneBefore = Roads.countStone(sl, a);
                int marksBefore = Roads.countMarks(sl, a);

                // Reject when too far from desk (> ROAD_REACH)
                p.teleportTo(sl, DESK.getX() + 40, DESK.getY(), DESK.getZ(), Set.of(), 0f, 0f, false);
                Roads.handleAction(p, new Payloads.RoadsAction(DESK, b.id, Payloads.RoadsAction.BUILD, 0));
                check(a.roadTo(b.id) == null, "C2S built road while player far from desk");
            });

            ctx.waitTicks(8);

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                ServerPlayer p = player(s);
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                Settlement b = SettlementManager.get(s).byId(ids[1]);
                List<Container> aStor = Storage.resolve(sl, a.storagePositions());
                int dist = Roads.horizontalDistance(a.center, b.center);
                int stoneNeed = Roads.stoneCost(dist);
                int marksNeed = Roads.marksCost(dist);
                int stoneBefore = Roads.countStone(sl, a);
                int marksBefore = Roads.countMarks(sl, a);

                // Keep Town A and Town B entity-ticking throughout multi-location tests
                net.minecraft.server.level.TicketType keep = new net.minecraft.server.level.TicketType(
                        0L, net.minecraft.server.level.TicketType.FLAG_LOADING | net.minecraft.server.level.TicketType.FLAG_SIMULATION);
                sl.getChunkSource().addTicketWithRadius(keep, ChunkPos.containing(DESK), 2);
                sl.getChunkSource().addTicketWithRadius(keep, ChunkPos.containing(townBDesk), 2);

                // Move close and succeed
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
                Roads.handleAction(p, new Payloads.RoadsAction(DESK, b.id, Payloads.RoadsAction.BUILD, 0));
                check(a.roadTo(b.id) != null && b.roadTo(a.id) != null, "Symmetric RoadLink missing after C2S build");
                check(Roads.countStone(sl, a) == stoneBefore - stoneNeed, "Exact stone cost not deducted");
                check(Roads.countMarks(sl, a) == marksBefore - marksNeed, "Exact marks cost not deducted");
                check(a.chronicle.stream().anyMatch(e -> e.kind().equals(ChronicleEntry.KIND_ROAD))
                        && b.chronicle.stream().anyMatch(e -> e.kind().equals(ChronicleEntry.KIND_ROAD)),
                        "Chronicle KIND_ROAD missing in A or B");

                // Reject foreign owner and distance > ROAD_MAX_DISTANCE
                SettlementManager mgr = SettlementManager.get(s);
                Settlement foreign = mgr.create(UUID.randomUUID(), "Stranger", sl.dimension(), O.offset(0, 0, 120));
                check(!Roads.buildRoad(p, sl, a, foreign), "Built road to foreign town");
                Settlement tooFar = mgr.create(p.getUUID(), p.getScoreboardName(), sl.dimension(), O.offset(Balance.ROAD_MAX_DISTANCE + 200, 0, 0));
                check(!Roads.buildRoad(p, sl, a, tooFar), "Built road farther than ROAD_MAX_DISTANCE");
                mgr.remove(foreign.id);
                mgr.remove(tooFar.id);

                // Road limit ROAD_MAX_PER_TOWN (4)
                List<Settlement> extras = new ArrayList<>();
                Storage.insert(aStor, new ItemStack(Items.COBBLESTONE, 64));
                Storage.insert(aStor, new ItemStack(Items.COBBLESTONE, 64));
                Storage.insert(aStor, new ItemStack(ModItems.HEARTH_MARK, 48));
                for (int k = 0; k < Balance.ROAD_MAX_PER_TOWN; k++) {
                    Settlement xTown = mgr.create(p.getUUID(), p.getScoreboardName(), sl.dimension(), O.offset(80 + k * 20, 0, 80));
                    extras.add(xTown);
                    Roads.buildRoad(null, sl, a, xTown);
                }
                check(a.roads.size() == Balance.ROAD_MAX_PER_TOWN, "Expected ROAD_MAX_PER_TOWN roads, got " + a.roads.size());
                Settlement fifth = extras.getLast();
                check(a.roadTo(fifth.id) == null, "Allowed exceeding ROAD_MAX_PER_TOWN");
                for (Settlement ex : extras) mgr.remove(ex.id);
                check(a.roads.size() == 1 && a.roadTo(b.id) != null, "Cleanup failed after temp towns");
                // RoadPath test closes any UI pushed by earlier C2S test
            });
            ctx.waitTicks(4);
            ctx.setScreen(() -> null);
            ctx.waitTicks(4);

            // RoadPath test: paveTrails = false -> Mason lays DIRT_PATH, skips farmland & T1 closed zone
            final UUID[] masonRef = {null};
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                a.paveTrails = false;
                a.stats.put("t3.test_path", 1);

                // Verify Builder fallback first when no mason in town
                SettlerEntity builderOnly = spawnResident(sl, a, DESK.west(), Professions.BUILDER, 0);
                check(!RoadPath.hasMason(a), "Expected no mason before hiring mason");
                check(RoadPath.next(builderOnly) != null, "Builder fallback should take RoadPath when no mason");
                a.removeResident(builderOnly.getUUID());
                builderOnly.discard();

                SettlerEntity mason = spawnResident(sl, a, new BlockPos(O.getX() - 4, O.getY(), DESK.getZ()), Professions.MASON, 0);
                masonRef[0] = mason.getUUID();
                var task = RoadPath.next(mason);
                check(task != null, "RoadPath.next returned null for Mason even with active road");
                for (int round = 0; round < 8 && task != null; round++) {   // T3.2: several trail tasks so the screenshot shows a real trail
                    for (int t = 0; t < 400; t++) {
                        if (task.tick(mason) != io.github.operagtx.hearthholm.entity.ai.Task.Status.RUNNING) break;
                    }
                    task = RoadPath.next(mason);
                }
                int paved = 0;
                for (int dx = -24; dx <= -1; dx++) {
                    for (int dz = 1; dz <= 5; dz++) {
                        if (sl.getBlockState(O.offset(dx, -1, dz)).is(Blocks.DIRT_PATH)) paved++;
                    }
                }
                log("T3 trail paved=" + paved);
                check(paved >= 6, "Mason did not lay DIRT_PATH along road corridor (paved=" + paved + ")");
                check(sl.getBlockState(new BlockPos(O.getX() - 14, O.getY() - 1, DESK.getZ())).is(Blocks.FARMLAND),
                        "RoadPath paved over farmland!");
                check(!sl.getBlockState(new BlockPos(O.getX() - 10, O.getY() - 1, DESK.getZ())).is(Blocks.DIRT_PATH),
                        "RoadPath paved over T1 closed zone!");
                mason.snapTo(O.getX() - 5.5, O.getY(), DESK.getZ() + 2.0, 180f, 0f);
                look(player(s), O.getX() - 4, O.getY() + 9, O.getZ() + 9, O.getX() - 13, O.getY() - 1, O.getZ() + 3);   // T3.2: from above, along the trail
            });
            ctx.waitTicks(12);
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });   // T3.2: clean frame (no chat or story title)
            ctx.takeScreenshot("hh_t3_path");
            sp.getServer().runOnServer(s -> {
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                if (masonRef[0] != null) {
                    a.removeResident(masonRef[0]);
                    if (s.overworld().getEntity(masonRef[0]) instanceof SettlerEntity se) se.discard();
                }
            });

            // =========================================================================
            // PART 2: CONVOYS (FOOD, GOODS, PROTECTION, FULL WAREHOUSE, DELETE TOWN)
            // =========================================================================
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                Settlement b = SettlementManager.get(s).byId(ids[1]);
                long now = sl.getGameTime();
                long day = SettlementService.day(sl);

                clearWarehouse(sl, a);
                clearWarehouse(sl, b);
                List<Container> aStor = Storage.resolve(sl, a.storagePositions());

                // A below reserve -> no food convoy
                int reserve = (int) Math.ceil(Council.mealTarget(a) * Balance.ROAD_CONVOY_FOOD_RESERVE_PCT / 100.0);
                Storage.insert(aStor, new ItemStack(Items.BREAD, Math.max(1, reserve / 5 - 1)));
                a.replaceRoad(a.roadTo(b.id).withLastConvoyDay(-1000L));
                boolean sentUnderReserve = Convoys.tryDailyDispatch(sl, a, b, a.roadTo(b.id), day, now);
                check(!sentUnderReserve, "Sent food convoy while A was below reserve");

                // Add generous surplus food + marks + T2 masterpiece + council/build goods above A's own needs
                Storage.insert(aStor, new ItemStack(Items.BREAD, 64));
                Storage.insert(aStor, new ItemStack(Items.BREAD, 64));
                Storage.insert(aStor, new ItemStack(ModItems.HEARTH_MARK, 10));
                ItemStack mp = Masterpieces.create(sl, a, spawnResident(sl, a, DESK, Professions.SMITH, SettlerEntity.LEVEL_XP[4]), new ItemStack(Items.IRON_SWORD));
                Storage.insert(aStor, mp);
                // Clean temp smith
                SettlerEntity smithTmp = settlers(s).getLast();
                a.removeResident(smithTmp.getUUID());
                smithTmp.discard();

                // B wants TORCH in councilStock & OAK_PLANKS in buildQueue; A needs 4 OAK_PLANKS and has 32
                b.councilStock.put(Items.TORCH, 8);
                a.councilStock.put(Items.TORCH, 4);
                Storage.insert(aStor, new ItemStack(Items.TORCH, 12)); // 8 surplus
                Storage.insert(aStor, new ItemStack(Items.OAK_PLANKS, 40));
                b.buildQueue.add(BuildProject.create(BlueprintLibrary.byIndex(0).id(), townBOrigin.offset(0, 0, -10), Direction.SOUTH));
                Convoys.refreshSnapshot(sl, b);

                int aFoodBefore = Storage.totalNutrition(Storage.resolve(sl, a.storagePositions()));
                boolean sent = Convoys.tryDailyDispatch(sl, a, b, a.roadTo(b.id), day, now);
                check(sent && !b.convoys.isEmpty(), "Expected convoy to depart from A to B");
                int aFoodAfter = Storage.totalNutrition(Storage.resolve(sl, a.storagePositions()));
                check(aFoodAfter < aFoodBefore && aFoodAfter >= reserve, "A food did not respect reserve/send: before=" + aFoodBefore + " after=" + aFoodAfter);

                // Ensure neither T2 masterpiece nor marks were loaded into cargo
                ConvoyRecord sentRec = b.convoys.getLast();
                for (ItemStack st : sentRec.cargo()) {
                    check(!Masterpieces.is(st), "T2 Masterpiece leaked into convoy!");
                    check(!st.is(ModItems.HEARTH_MARK), "Hearth marks leaked into convoy!");
                }
                int mpCount = 0;
                for (Container c : Storage.resolve(sl, a.storagePositions())) {
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        if (Masterpieces.is(c.getItem(i))) mpCount++;
                    }
                }
                check(mpCount == 1, "Masterpiece missing from A warehouse");
                check(Storage.count(Storage.resolve(sl, a.storagePositions()), st -> st.is(ModItems.HEARTH_MARK)) == 10, "Marks taken by convoy");

                // Deliver convoy to B
                Convoys.tickArrivals(s, b, sentRec.arriveTick() + 10);
                check(b.convoys.isEmpty(), "Convoy did not clear on arrival to empty B warehouse");
                check(Storage.totalNutrition(Storage.resolve(sl, b.storagePositions())) > 0, "B warehouse received no food from convoy");

                // Flags off -> nothing dispatched
                Roads.toggleFlag(null, sl, a, b, RoadLink.CONVOY_FOOD);
                Roads.toggleFlag(null, sl, a, b, RoadLink.CONVOY_GOODS);
                a.replaceRoad(a.roadTo(b.id).withLastConvoyDay(-1000L));
                Storage.insert(aStor, new ItemStack(Items.BREAD, 64));
                check(!Convoys.tryDailyDispatch(sl, a, b, a.roadTo(b.id), day + 5, now + 50000L),
                        "Convoy sent with FOOD and GOODS flags disabled");
                Roads.toggleFlag(null, sl, a, b, RoadLink.CONVOY_FOOD);
                Roads.toggleFlag(null, sl, a, b, RoadLink.CONVOY_GOODS);

                // Full warehouse in B -> items remain in convoy until slot freed
                List<Container> bStor = Storage.resolve(sl, b.storagePositions());
                for (Container c : bStor) {
                    for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, new ItemStack(Items.WOODEN_SHOVEL));
                    c.setChanged();
                }
                b.convoys.add(new ConvoyRecord(UUID.randomUUID(), a.id, a.name, now, now + 100L,
                        List.of(new ItemStack(Items.APPLE, 6)), null, new CompoundTag(), null, new CompoundTag(),
                        null, false, "", false));
                Convoys.tickArrivals(s, b, now + 200L);
                check(b.convoys.size() == 1 && !b.convoys.getFirst().cargo().isEmpty(),
                        "Cargo lost or vanished when B warehouse was full!");
                bStor.getFirst().setItem(0, ItemStack.EMPTY);
                bStor.getFirst().setChanged();
                Convoys.tickArrivals(s, b, now + 1400L);
                check(b.convoys.isEmpty() && Storage.count(bStor, st -> st.is(Items.APPLE)) == 6,
                        "Pending cargo did not deliver once B slot was freed");
                clearWarehouse(sl, b);
                b.buildQueue.clear();

                // Delete temp town C while convoy is in transit -> road removed from A & cargo returns to A
                Settlement tempC = SettlementManager.get(s).create(player(s).getUUID(), "Owner", sl.dimension(), O.offset(0, 0, 400));
                Storage.insert(aStor, new ItemStack(Items.COBBLESTONE, 64));
                Storage.insert(aStor, new ItemStack(ModItems.HEARTH_MARK, 32));
                Roads.buildRoad(null, sl, a, tempC);
                tempC.convoys.add(new ConvoyRecord(UUID.randomUUID(), a.id, a.name, now, now + 24000L,
                        List.of(new ItemStack(Items.EMERALD, 5)), null, new CompoundTag(), null, new CompoundTag(),
                        null, false, "", false));
                clearWarehouse(sl, a);
                SettlementManager.get(s).remove(tempC.id);
                check(a.roadTo(tempC.id) == null, "Orphan road to removed town C not cleaned up");
                check(a.convoys.size() == 1 && a.convoys.getFirst().returning(), "Returning convoy missing in A after C removed");
                Convoys.tickArrivals(s, a, sl.getGameTime() + 10);
                check(Storage.count(Storage.resolve(sl, a.storagePositions()), st -> st.is(Items.EMERALD)) == 5,
                        "Returned cargo lost after town C removed");
                a.convoys.clear();
            });

            // =========================================================================
            // PART 3: INTER-TOWN MIGRATION & INTER-TOWN WEDDING
            // =========================================================================
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                Settlement b = SettlementManager.get(s).byId(ids[1]);
                long now = sl.getGameTime();
                long day = SettlementService.day(sl);

                // Ensure A has zero free beds and B has free beds + 1 farm worksite
                a.rescan(sl);
                b.rescan(sl);
                BlockPos bFarm = townBOrigin.offset(-5, 0, 2);
                sl.setBlock(bFarm, ModBlocks.FARM_MARKER.defaultBlockState(), 3);
                SettlementService.onWorkSitePlaced(sl, bFarm, player(s));
                b.rescan(sl);

                // Fill A beds completely with non-migratable residents (guards & apprentice) + 1 eligible unemployed migrant
                List<SettlerEntity> tempA = new ArrayList<>();
                int bedsA = a.housingBeds().size();
                for (int i = 0; i < Math.max(0, bedsA - 1); i++) {
                    SettlerEntity g = spawnResident(sl, a, DESK.offset(1, 0, i % 3), Professions.GUARD, 10);
                    if (i == bedsA - 2) {
                        g.setProfession(Professions.CARPENTER);
                        a.apprentices.put(g.getUUID(), Professions.CARPENTER.id());
                    }
                    tempA.add(g);
                }
                SettlerEntity mover = spawnResident(sl, a, DESK, Professions.UNEMPLOYED, SettlerEntity.LEVEL_XP[2]);
                String expectedName = mover.profile().name().getString();
                UUID moverId = mover.getUUID();
                ids[4] = moverId;
                mover.inventory().setItem(0, new ItemStack(Items.APPLE, 4));
                mover.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
                clearWarehouse(sl, a);

                check(a.freeBeds() == 0, "Expected 0 free beds in A before migration, got " + a.freeBeds());
                check(b.freeBeds() >= 1 && !Council.openings(sl, b).isEmpty(), "Expected free beds & openings in B");

                a.replaceRoad(a.roadTo(b.id).withLastMigrateDay(-1000L));
                Migration.tryDaily(sl, a, b, a.roadTo(b.id), day + 10, now);

                check(a.resident(moverId) == null, "Migrated resident still in A residents!");
                check(Storage.count(Storage.resolve(sl, a.storagePositions()), st -> st.is(Items.APPLE)) == 4,
                        "Migrant pocket apples not deposited to A warehouse");
                check(!b.convoys.isEmpty() && moverId.equals(b.convoys.getLast().mover()),
                        "Migrant not packed into B convoy");
                // Guard and apprentice did NOT migrate
                for (SettlerEntity st : tempA) {
                    check(a.resident(st.getUUID()) != null, "Protected guard/apprentice left A!");
                }

                // Codec persistence test for roads & convoys while migrant is in transit + backward compatibility!
                Tag encoded = Settlement.CODEC.encodeStart(NbtOps.INSTANCE, b).result().orElse(null);
                check(encoded != null, "Failed to encode Settlement B with active road & mover convoy");
                Settlement decoded = Settlement.CODEC.parse(NbtOps.INSTANCE, encoded).result().orElse(null);
                check(decoded != null && decoded.roads.size() == b.roads.size()
                        && decoded.convoys.size() == b.convoys.size()
                        && moverId.equals(decoded.convoys.getFirst().mover()),
                        "Settlement codec lost road or in-transit mover convoy");
                if (encoded instanceof CompoundTag stTag) {
                    CompoundTag legacyTag = stTag.copy();
                    legacyTag.remove("roads");
                    legacyTag.remove("convoys");
                    legacyTag.remove("convoy_log");
                    Settlement legacy = Settlement.CODEC.parse(NbtOps.INSTANCE, legacyTag).result().orElse(null);
                    check(legacy != null && legacy.roads.isEmpty() && legacy.convoys.isEmpty() && legacy.convoyLog.isEmpty(),
                            "Old Settlement save without T3 fields failed to load cleanly");
                }

                // Deliver mover in B
                Convoys.tickArrivals(s, b, b.convoys.getLast().arriveTick() + 10);
                SettlerEntity arrivedMover = sl.getEntity(moverId) instanceof SettlerEntity se ? se : null;
                check(arrivedMover != null && arrivedMover.isAlive(), "Mover entity did not restore in B");
                if (arrivedMover != null) {
                    check(b.resident(moverId) != null, "Mover ResidentRecord missing in B");
                    check(arrivedMover.settlementId().equals(b.id), "Mover settlementId not updated to B");
                    check(arrivedMover.profile().name().getString().equals(expectedName), "Mover name changed");
                    check(arrivedMover.xp(Professions.UNEMPLOYED_ID) >= SettlerEntity.LEVEL_XP[2], "Mover XP lost");
                    check(arrivedMover.hasThought("moved_town"), "Mover missing moved_town thought");
                }

                // Inter-town Wedding (100% forced chance): add free bed in A too so migration doesn't pre-empt wedding, while A still has fewer free beds than B
                if (!tempA.isEmpty()) {
                    SettlerEntity freed = tempA.removeFirst();
                    a.removeResident(freed.getUUID());
                    freed.discard();
                    a.assignBeds();
                }
                SettlerEntity spouseA = spawnResident(sl, a, DESK, Professions.FARMER, 0);
                SettlerEntity spouseB = arrivedMover != null ? arrivedMover : spawnResident(sl, b, townBDesk, Professions.FARMER, 0);
                Migration.forceWeddingChance = true;
                a.replaceRoad(a.roadTo(b.id).withLastWeddingDay(-1000L).withLastMigrateDay(day + 20));
                b.replaceRoad(b.roadTo(a.id).withLastWeddingDay(-1000L).withLastMigrateDay(day + 20));
                Migration.tryDaily(sl, a, b, a.roadTo(b.id), day + 20, now);
                Migration.forceWeddingChance = false;
                check(!b.convoys.isEmpty() && b.convoys.getLast().bride() != null, "Inter-town wedding did not dispatch mover to B");
                Convoys.tickArrivals(s, b, b.convoys.getLast().arriveTick() + 10);
                SettlerEntity spouseAArrived = sl.getEntity(spouseA.getUUID()) instanceof SettlerEntity se ? se : null;
                check(spouseAArrived != null && spouseB.getUUID().equals(spouseAArrived.family().partner()),
                        "Inter-town wedding did not marry A & B settlers");
                check(a.chronicle.stream().anyMatch(e -> e.kind().equals(ChronicleEntry.KIND_WEDDING))
                        && b.chronicle.stream().anyMatch(e -> e.kind().equals(ChronicleEntry.KIND_WEDDING)),
                        "Inter-town wedding missing in chronicle of A or B");

                // Leave clean residents for festival/UI tests
                for (SettlerEntity t : tempA) {
                    a.removeResident(t.getUUID());
                    t.discard();
                }
            });

            // =========================================================================
            // PART 4: ALLIED VILLAGES (GUESTS ON FESTIVAL, FEAST INVITE/VISIT, VILLAGE WEDDING)
            // =========================================================================
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                a.rescan(sl);

                // Ensure A has at least 1 adult single resident & 1 free bed for guests + village wedding tests
                SettlerEntity singleA = spawnResident(sl, a, DESK.offset(0, 0, 2), Professions.CARPENTER, 0);

                // Register V1 (ally, rel 60) and V2 (non-ally, rel 20) within VILLAGE_NEIGHBOUR_RADIUS
                NeighbourState nState = NeighbourState.get(s);
                VillageData v1 = new VillageData(UUID.randomUUID(), 9001L, VillageKind.FOREST, 1, village1Pos, Direction.SOUTH);
                v1.setBuilt(true);
                v1.setResidentsSpawned(true);
                UUID elderId = UUID.randomUUID();
                UUID villResId = UUID.randomUUID();
                v1.elderId = elderId;
                v1.residentIds.add(elderId);
                v1.residentIds.add(villResId);
                v1.residentIds.add(UUID.randomUUID());
                v1.allies.add(a.id);
                v1.relations.put(a.id.toString(), Balance.VILLAGE_WEDDING_MIN_FRIENDSHIP);

                VillageData v2 = new VillageData(UUID.randomUUID(), 9002L, VillageKind.MINING, 2, village2Pos, Direction.SOUTH);
                v2.setBuilt(true);
                v2.relations.put(a.id.toString(), 20);
                nState.put(v1);
                nState.put(v2);
                ids[2] = v1.id;
                ids[3] = v2.id;

                // Start festival in A -> V1 sends VILLAGE_GUESTS (2) unarmed guests, V2 sends 0
                List<Container> aStor = Storage.resolve(sl, a.storagePositions());
                Storage.insert(aStor, new ItemStack(Items.BREAD, 64));
                boolean started = Festival.start(sl, a, true);
                check(started, "Failed to start town festival for village guest test");

                int v1Guests = 0, v2Guests = 0;
                for (SettlerEntity e : settlers(s)) {
                    if (VillageResidents.isGuest(e)) {
                        UUID vid = VillageResidents.villageIdOf(e);
                        check(e.getMainHandItem().isEmpty(), "Village guest holds a weapon!");
                        if (v1.id.equals(vid)) v1Guests++;
                        else if (v2.id.equals(vid)) v2Guests++;
                    }
                }
                check(v1Guests == Balance.VILLAGE_GUESTS, "Expected " + Balance.VILLAGE_GUESTS + " V1 guests, got " + v1Guests);
                check(v2Guests == 0, "Non-ally V2 sent guests!");
                check(v1.relation(a.id) == Balance.VILLAGE_WEDDING_MIN_FRIENDSHIP + Balance.VILLAGE_GUEST_FRIENDSHIP,
                        "Ally relation did not increase by VILLAGE_GUEST_FRIENDSHIP");
                check(singleA.hasThought("village_guests"), "Adult resident missing village_guests thought");

                // Look at festival square for hh_t3_guests screenshot
                // T3.2: this test town has no open square (it falls back to the hall), so the frame is staged on the open grass by the trail
                BlockPos sq = new BlockPos(O.getX() - 9, O.getY(), O.getZ() + 3);
                int gi = 0;
                for (SettlerEntity e : settlers(s)) {
                    if (VillageResidents.isGuest(e)) {
                        e.snapTo(sq.getX() + 0.5 + gi * 1.4, sq.getY(), sq.getZ() + 0.5 + (gi == 1 ? 0.8 : 0.0), 30f, 0f);
                        gi++;
                    }
                }
                singleA.snapTo(sq.getX() + 2.2, sq.getY(), sq.getZ() + 1.4, 90f, 0f);
                look(player(s), sq.getX() + 1.5, sq.getY() + 1.4, sq.getZ() + 8.5, sq.getX() + 1.2, sq.getY() + 1.9, sq.getZ() + 0.8);   // T3.2: clear of the walls
            });

            ctx.waitTicks(15);
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });   // T3.2: clean frame (no chat or story title)
            ctx.takeScreenshot("hh_t3_guests");

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                NeighbourState nState = NeighbourState.get(s);
                VillageData v1 = nState.byId(ids[2]);

                // End festival -> guests start leaving; ticking them discards them cleanly
                Festival.end(sl, a);
                List<SettlerEntity> guests = new ArrayList<>();
                for (SettlerEntity e : settlers(s)) if (VillageResidents.isGuest(e)) guests.add(e);
                for (SettlerEntity g : guests) {
                    for (int t = 0; t < 260 && g.isAlive(); t++) g.tick();
                }
                long aliveGuests = settlers(s).stream().filter(VillageResidents::isGuest).count();
                check(aliveGuests == 0, "Village guests remained after festival ended (count=" + aliveGuests + ")");

                // Check onEntityLoad discards stale guest immediately
                SettlerEntity staleGuest = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
                staleGuest.setup(SettlerProfile.random(sl.getRandom()), null);
                staleGuest.addTag(VillageResidents.TAG_GUEST_PREFIX + v1.id + ":" + a.id);
                VillageFeasts.onEntityLoad(staleGuest, sl);
                check(staleGuest.isRemoved(), "Stale village guest not discarded by onEntityLoad");
            });

            // Advance world time to V1's scheduled feast day via command (MC 26.3 overworld clock)
            long[] feastTargetTime = {0L};
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                VillageData v1 = NeighbourState.get(s).byId(ids[2]);
                long curDay = SettlementService.day(sl);
                int offset = VillageFeasts.daysUntilNextFeast(curDay, v1);
                feastTargetTime[0] = (curDay + offset) * 24000L + 1000L;
            });
            sp.getServer().runCommand("time set " + feastTargetTime[0]);
            ctx.waitTicks(2);

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                NeighbourState nState = NeighbourState.get(s);
                VillageData v1 = nState.byId(ids[2]);
                long feastDay = SettlementService.day(sl);
                check(VillageFeasts.daysUntilNextFeast(feastDay, v1) == 0, "Feast day alignment failed");

                ServerPlayer p = player(s);
                p.getInventory().clearContent();
                v1.extra.lastWeddingDay = feastDay; // prevent random early wedding roll during feast approach checks
                int relBefore = v1.relation(a.id);
                VillageFeasts.tick(sl, v1, feastDay, nState);
                check(v1.extra.feastInvitedDay == feastDay, "Village feast invitation not recorded on feast day");

                // Move player near village center (< VILLAGE_FEAST_REACH)
                p.teleportTo(sl, v1.center.getX() + 4.0, v1.center.getY() + 1.0, v1.center.getZ() + 4.0, Set.of(), 0f, 0f, false);
                VillageFeasts.tick(sl, v1, feastDay, nState);
                check(v1.extra.feastVisitedDay == feastDay, "Feast visit not recorded");
                check(v1.relation(a.id) == relBefore + Balance.VILLAGE_FEAST_FRIENDSHIP, "Feast visit relation boost wrong");
                int marksGot = VillageTrade.countPlainItem(p.getInventory(), ModItems.HEARTH_MARK);
                check(marksGot == Balance.VILLAGE_FEAST_GIFT_MARKS, "Expected " + Balance.VILLAGE_FEAST_GIFT_MARKS + " gift marks, got " + marksGot);
                // Second tick does not double-reward
                VillageFeasts.tick(sl, v1, feastDay, nState);
                check(VillageTrade.countPlainItem(p.getInventory(), ModItems.HEARTH_MARK) == Balance.VILLAGE_FEAST_GIFT_MARKS,
                        "Feast gave duplicate marks!");

                // Teleport player back to A before testing village wedding & Roads UI
                p.teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
            });
            ctx.waitTicks(4);

            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                NeighbourState nState = NeighbourState.get(s);
                VillageData v1 = nState.byId(ids[2]);
                long feastDay = SettlementService.day(sl);

                // Village wedding: ally rel >= 60, free bed in A, single adult in A -> V1 loses 1 non-elder resident & Lv2 specialist arrives & marries
                a.convoys.removeIf(ConvoyRecord::fromVillage);
                int resBefore = v1.residentIds.size();
                v1.extra.lastWeddingDay = -1000L;
                VillageFeasts.forceVillageWeddingChance = true;
                VillageFeasts.tick(sl, v1, feastDay + 7, nState);
                VillageFeasts.forceVillageWeddingChance = false;
                check(v1.residentIds.size() == resBefore - 1, "Village did not lose 1 resident on village wedding");
                check(!a.convoys.isEmpty() && a.convoys.getLast().fromVillage(), "Village wedding convoy not queued in A");
                UUID waitingPartner = a.convoys.getLast().bride();
                int aResBefore = a.residents.size();
                Convoys.tickArrivals(s, a, a.convoys.getLast().arriveTick() + 10);
                check(a.residents.size() == aResBefore + 1, "Village bride did not join settlement A");
                SettlerEntity brideSp = sl.getEntity(waitingPartner) instanceof SettlerEntity se ? se : null;
                check(brideSp != null && brideSp.family().partner() != null, "Village bride wedding did not marry waiting partner");
                if (brideSp != null && brideSp.family().partner() != null && sl.getEntity(brideSp.family().partner()) instanceof SettlerEntity newcomer) {
                    check(newcomer.level(newcomer.professionId()) == 2, "Village bride specialist level expected 2, got " + newcomer.level(newcomer.professionId()));
                }
                check(a.chronicle.stream().anyMatch(e -> e.kind().equals(ChronicleEntry.KIND_WEDDING)), "Village wedding missing from chronicle");

                // VillageData backward compatibility check
                Tag vTag = VillageData.CODEC.encodeStart(NbtOps.INSTANCE, v1).result().orElse(null);
                check(vTag instanceof CompoundTag, "Failed to encode VillageData");
                if (vTag instanceof CompoundTag ct) {
                    VillageData vDec = VillageData.CODEC.parse(NbtOps.INSTANCE, ct).result().orElse(null);
                    check(vDec != null && vDec.extra.feastVisitedDay == v1.extra.feastVisitedDay, "VillageData codec roundtrip lost feast state");
                }
                if (vTag instanceof CompoundTag ct) {
                    CompoundTag old = ct.copy();
                    if (old.get("extra") instanceof CompoundTag ex) {
                        ex.remove("feast_invited_day");
                        ex.remove("feast_visited_day");
                        ex.remove("last_wedding_day");
                    }
                    VillageData legacy = VillageData.CODEC.parse(NbtOps.INSTANCE, old).result().orElse(null);
                    check(legacy != null && legacy.extra.feastInvitedDay == -1L, "Old VillageData without T3 fields failed to load");
                }

                // Teleport player back to Town A hall for UI & screenshot
                player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() + 1.5, Set.of(), 0f, 0f, false);
            });

            // =========================================================================
            // PART 5: TOWN HALL OVERVIEW + ROADS SCREEN UI, C2S & RU/EN 854x480 CHECKS
            // =========================================================================
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(8);
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(4);

            List<String> thCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
            check(thCutRu.isEmpty(), "RU TownHall Overview has truncated labels: " + thCutRu);

            // Click "Roads and neighbours…" -> real C2S RoadsRequest -> RoadsScreen
            TestKit.clickButtonKey(ctx, "gui.hearthholm.roads_open");
            ctx.waitForScreen(RoadsScreen.class);
            ctx.waitTicks(120);   // let any vanilla recipe-unlock toast fade completely before screenshot
            ctx.getInput().setCursorPos(6, 6);
            ctx.waitTicks(4);

            List<String> roadsCutRu = ctx.computeOnClient(mc -> mc.gui.screen() instanceof RoadsScreen rs ? rs.truncatedLabels() : List.of("not RoadsScreen"));
            log("T3 RoadsScreen RU 854x480 truncated=" + roadsCutRu);
            check(roadsCutRu.isEmpty(), "RU RoadsScreen 854x480 has truncated labels: " + roadsCutRu);

            // Verify towns listed first, then villages, and B is linked with convoy history
            boolean dataOk = ctx.computeOnClient(mc -> mc.gui.screen() instanceof RoadsScreen rs
                    && !rs.data().towns().isEmpty() && rs.data().towns().getFirst().linked()
                    && !rs.data().villages().isEmpty() && rs.data().villages().stream().anyMatch(Payloads.RoadsData.VillageEntry::allied));
            check(dataOk, "RoadsData missing linked town or allied village");

            // Screenshot 1: hh_t3_roads (Russian UI with linked own town + convoy lines + allied village!)
            ctx.runOnClient(mc -> { mc.gui.hud.getChat().clearMessages(true); mc.gui.hud.clearTitles(); });   // T3.2: clean frame (no chat or story title)
            ctx.takeScreenshot("hh_t3_roads");

            // Click road food flag button -> real C2S toggle -> verify updated on server, then restore
            int flagsBefore = ctx.computeOnClient(mc -> mc.gui.screen() instanceof RoadsScreen rs ? rs.data().towns().getFirst().flags() : -1);
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof RoadsScreen rs) {
                    for (var w : rs.children()) {
                        if (w instanceof net.minecraft.client.gui.components.Button b
                                && b.getMessage().getString().contains("едой")) {
                            b.onPress(new net.minecraft.client.input.MouseButtonInfo(1, 0));
                            return;
                        }
                    }
                }
            });
            int toggledOk = waitFor(ctx, sp, 40, s -> {
                RoadLink rl = SettlementManager.get(s).byId(ids[0]).roadTo(ids[1]);
                return rl != null && rl.flags() != flagsBefore;
            });
            check(toggledOk >= 0, "Real C2S click on road food flag did not toggle server state");
            ctx.waitTicks(8);
            // Restore flag back so all flags remain on
            ctx.runOnClient(mc -> {
                if (mc.gui.screen() instanceof RoadsScreen rs) {
                    for (var w : rs.children()) {
                        if (w instanceof net.minecraft.client.gui.components.Button b
                                && b.getMessage().getString().contains("едой")) {
                            b.onPress(new net.minecraft.client.input.MouseButtonInfo(1, 0));
                            return;
                        }
                    }
                }
            });
            waitFor(ctx, sp, 40, s -> {
                RoadLink rl = SettlementManager.get(s).byId(ids[0]).roadTo(ids[1]);
                return rl != null && rl.flags() == flagsBefore;
            });
            ctx.waitTicks(8);

            // Also verify "Проложить дорогу" button sends real C2S build packet
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement a = SettlementManager.get(s).byId(ids[0]);
                Settlement b = SettlementManager.get(s).byId(ids[1]);
                Roads.closeRoad(null, sl, a, b);
                List<Container> aStor = Storage.resolve(sl, a.storagePositions());
                Storage.insert(aStor, new ItemStack(Items.COBBLESTONE, 64));
                Storage.insert(aStor, new ItemStack(ModItems.HEARTH_MARK, 16));
                Roads.sendView(player(s), sl, a);
            });
            ctx.waitTicks(6);
            TestKit.clickButtonKey(ctx, "gui.hearthholm.road_build");
            int rebuiltOk = waitFor(ctx, sp, 40, s -> SettlementManager.get(s).byId(ids[0]).roadTo(ids[1]) != null);
            check(rebuiltOk >= 0, "Clicking Build Road button did not build road via C2S");

            // Switch to EN 854x480 and check TownHall Overview + RoadsScreen zero truncation
            ctx.setScreen(() -> null);
            TestKit.setLang(ctx, "en_us");
            TestKit.setWindow(ctx, 854, 480);
            sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
            ctx.waitForScreen(TownHallScreen.class);
            ctx.waitTicks(6);
            List<String> thCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownHallScreen th ? th.truncatedLabels() : List.of("not TownHallScreen"));
            check(thCutEn.isEmpty(), "EN TownHall Overview has truncated labels: " + thCutEn);

            TestKit.clickButtonKey(ctx, "gui.hearthholm.roads_open");
            ctx.waitForScreen(RoadsScreen.class);
            ctx.waitTicks(6);
            List<String> roadsCutEn = ctx.computeOnClient(mc -> mc.gui.screen() instanceof RoadsScreen rs ? rs.truncatedLabels() : List.of("not RoadsScreen"));
            log("T3 RoadsScreen EN 854x480 truncated=" + roadsCutEn);
            check(roadsCutEn.isEmpty(), "EN RoadsScreen 854x480 has truncated labels: " + roadsCutEn);

            ctx.setScreen(() -> null);
        } finally {
            Migration.forceWeddingChance = false;
            VillageFeasts.forceVillageWeddingChance = false;
            Roads.reset();
            VillageFeasts.reset();
        }

        log("T3 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " -> " + String.join("; ", FAILS)));
        if (!FAILS.isEmpty()) throw new AssertionError("T3 fails=" + FAILS.size() + ": " + String.join("; ", FAILS));
    }
}
