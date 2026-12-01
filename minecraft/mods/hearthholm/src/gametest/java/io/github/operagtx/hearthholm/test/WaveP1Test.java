package io.github.operagtx.hearthholm.test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.HorizontalBlock;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.Blueprint.BuildOp;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.Fuel;
import io.github.operagtx.hearthholm.crafting.Mint;
import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.ai.spare.RepairBuildings;
import io.github.operagtx.hearthholm.entity.ai.spare.SharpenWeapons;
import io.github.operagtx.hearthholm.entity.ai.spare.TrailTracker;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.town.CaravanCatalog;
import io.github.operagtx.hearthholm.worksite.WorkSiteBlockEntity;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import io.github.operagtx.hearthholm.world.village.VillageKind;
import io.github.operagtx.hearthholm.world.village.VillageTrade;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.WallTorchBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave P1 Client GameTest:
 * 1. Carpenter &amp; Mason repair damaged blueprint structures (never overwriting non-air or player-broken cells).
 * 2. Trail heat map &amp; Mason paving into dirt_path, controlled by Town Hall "Pave trails" toggle.
 * 3. Smith repairs worn combat armor, sharpens melee weapons (+1.0 dmg) with reload persistence.
 * 4. Cook delivers hot lunch midday with lunch_basket, feeding workers outdoors &amp; granting hot_lunch mood.
 * 5. Tailor mends worn C1 winter clothing back to full durability.
 * 6. Five workshop trade goods respect raw-material reserves, sell to Mint/Caravan/Villages, appear in recipe_book.
 * 7. All six crafters never remain idle at their station for &gt; 200 consecutive ticks.
 * 8. Sapling controls: Fuel burn 100, Lumberjack storage cap 32, Farmer composting &amp; Mint bulk sapling exchange.
 * 9. Settler horizontal fleeing speed verified &lt;= 6.0 blocks/second.
 */
final class WaveP1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveP1Test() {}

    private static void check(boolean ok, String msg) {
        if (!ok) {
            FAILS.add(msg);
            log("P1 FAIL: " + msg);
        }
    }

    private static void look(ServerPlayer p, double x, double y, double z, double tx, double ty, double tz) {
        double dx = tx - x, dz = tz - z, dy = ty - (y + 1.62);
        float yaw = (float) (Math.atan2(dz, dx) * 180 / Math.PI) - 90f;
        float pitch = (float) -(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * 180 / Math.PI);
        p.teleportTo(p.level(), x, y, z, Set.of(), yaw, pitch, false);
        p.getAbilities().mayfly = true;
        p.getAbilities().flying = true;
        p.onUpdateAbilities();
    }

    private static int waitFor(ClientGameTestContext ctx, TestSingleplayerContext sp, int maxTicks, Predicate<MinecraftServer> cond) {
        boolean[] ok = {false};
        for (int waited = 0; waited <= maxTicks; waited += 20) {
            sp.getServer().runOnServer(s -> ok[0] = cond.test(s));
            if (ok[0]) return waited;
            ctx.waitTicks(20);
        }
        return -1;
    }

    private static SettlerEntity spawnSettler(ServerLevel sl, Settlement st, int seed, Profession prof, BlockPos pos) {
        SettlerProfile profile = SettlerProfile.random(RandomSource.create(9100L + seed), seed % 2 == 0);
        SettlerEntity e = ModEntities.SETTLER.create(sl, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setFood(SettlerEntity.MAX_FOOD);
        e.setHealth(e.getMaxHealth());
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 0f, 0f);
        sl.addFreshEntity(e);
        st.residents.add(new ResidentRecord(e.getUUID(), profile));
        e.setProfession(prof);
        return e;
    }

    private static void bed(ServerLevel sl, BlockPos foot) {
        BlockState b = Blocks.BED.red().defaultBlockState().setValue(BedBlock.FACING, Direction.SOUTH);
        sl.setBlock(foot.south(), b.setValue(BedBlock.PART, BedPart.HEAD), 2);
        sl.setBlock(foot, b.setValue(BedBlock.PART, BedPart.FOOT), 3);
    }

    private static void buildRoom(ServerLevel sl, int x0, int z0, int x1, int z1, int doorX, BlockPos stationPos,
                                  BlockState station, OptBlock pair) {
        box(sl, x0, 0, z0, x1, 3, z1, Blocks.OAK_PLANKS.defaultBlockState(), Blocks.SPRUCE_PLANKS.defaultBlockState());
        for (int x = x0 + 1; x < x1; x++) {
            for (int z = z0 + 1; z < z1; z++) {
                sl.setBlock(O.offset(x, -1, z), Blocks.SPRUCE_PLANKS.defaultBlockState(), 3);
            }
            if (x != doorX) {
                sl.setBlock(O.offset(x, 1, z1), Blocks.GLASS_PANE.defaultBlockState(), 3);
                sl.setBlock(O.offset(x, 2, z1), Blocks.GLASS_PANE.defaultBlockState(), 3);
            }
        }
        door(sl, O.offset(doorX, 0, z1));
        sl.setBlock(O.offset((x0 + x1) / 2, 2, z0 + 1),
                Blocks.WALL_TORCH.defaultBlockState().setValue(WallTorchBlock.FACING, Direction.SOUTH), 3);
        sl.setBlock(stationPos, station, 3);
        if (pair != null && pair.state != null) {
            sl.setBlock(pair.pos, pair.state, 3);
        }
        bed(sl, O.offset(x1 - 1, 0, z0 + 1));
    }

    private static void snapClean(ClientGameTestContext ctx, TestSingleplayerContext sp, String shotName) {
        sp.getServer().runOnServer(s -> player(s).getInventory().clearContent());
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        sp.getConnection().waitForChunksRender();
        ctx.waitTicks(8);
        ctx.takeScreenshot(shotName);
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }

    private record OptBlock(BlockPos pos, BlockState state) {}

    private static void setChestStacks(ServerLevel sl, BlockPos pos, ItemStack... stacks) {
        sl.setBlock(pos, Blocks.CHEST.defaultBlockState(), 3);
        if (sl.getBlockEntity(pos) instanceof Container c) {
            for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, ItemStack.EMPTY);
            for (int i = 0; i < stacks.length && i < c.getContainerSize(); i++) c.setItem(i, stacks[i]);
        }
    }

    private static void removeWarehouseItem(ServerLevel sl, Settlement st, Predicate<ItemStack> filter) {
        for (BlockPos p : StoragePlanner.uniqueWarehousePositions(st)) {
            if (sl.getBlockEntity(p) instanceof Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    if (filter.test(c.getItem(i))) c.setItem(i, ItemStack.EMPTY);
                }
            }
        }
    }

    private static void clearSettlerInventories(Collection<SettlerEntity> list) {
        for (SettlerEntity e : list) {
            e.inventory().clearContent();
        }
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        log("P1 TEST START");
        TestKit.setWindow(ctx, 854, 480);
        TestKit.setLang(ctx, "ru_ru");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("difficulty normal");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("time set 2000");
        sp.getServer().runCommand("title @a clear");
        ctx.setScreen(() -> null);

        final BlockPos masonPos = O.offset(18, 0, -9);
        final BlockPos smithPos = O.offset(-8, 0, -9);
        final BlockPos weavePos = O.offset(-16, 0, -9);
        final BlockPos tailorPos = O.offset(-23, 0, -9);
        final BlockPos extraWhChest = O.offset(13, 0, 5);
        final BlockPos showcaseChest = extraWhChest;
        final BlockPos repairStake = O.offset(-24, 0, 12);

        final UUID[] carpenterId = {null}, masonId = {null}, smithId = {null};
        final UUID[] cookId = {null}, weaverId = {null}, tailorId = {null};
        final UUID[] guardId = {null}, farmerId = {null}, lumberId = {null};

        final List<BlockPos> repairedCheckPos = new ArrayList<>();
        final BlockPos[] playerBrokenRef = {null}, goldGuardRef = {null};

        // ---- Setup workshops, extra chests, repair building & 9 residents ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.addRenown(600);

            // Disable starter stake build so crafters only help build when explicitly tested
            if (sl.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) {
                w.setOption("build", 0);
            }

            // Expand flat compound for west workshops, south house pad & north street
            for (int dx = -30; dx <= 24; dx++) {
                for (int dz = -14; dz <= 22; dz++) {
                    if (dx >= -1 && dx <= 17 && dz >= -12 && dz <= 9) continue; // preserve hall (0..8), wh (10..16), carp, kitchen
                    if (dx >= 10 && dx <= 20 && dz >= 12 && dz <= 20) continue; // preserve mine
                    for (int dy = 0; dy <= 7; dy++) sl.setBlock(O.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 2);
                    sl.setBlock(O.offset(dx, -1, dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    for (int dy = 2; dy <= 6; dy++) sl.setBlock(O.offset(dx, -dy, dz), Blocks.STONE.defaultBlockState(), 2);
                }
            }

            // Build Mason (east of Kitchen), Smithy (west of Carpentry), Weaving, Tailoring
            buildRoom(sl, 16, -11, 21, -6, 18, masonPos,
                    ModBlocks.MASON_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH),
                    new OptBlock(masonPos.east(), Blocks.FURNACE.defaultBlockState()));
            buildRoom(sl, -10, -11, -4, -6, -7, smithPos,
                    ModBlocks.SMITH_ANVIL.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH),
                    new OptBlock(smithPos.east(), Blocks.BLAST_FURNACE.defaultBlockState()));
            buildRoom(sl, -18, -11, -12, -6, -15, weavePos,
                    ModBlocks.LOOM_STATION.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), null);
            buildRoom(sl, -26, -11, -20, -6, -23, tailorPos,
                    ModBlocks.TAILOR_TABLE.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), null);

            // Rebuild flat repair house from blueprint 0 (small_house) at repairStake
            Blueprint bp = BlueprintLibrary.byIndex(0);
            check(bp != null, "blueprint 0 (small_house) must exist");
            if (bp != null) {
                G2ArtPreview.place(sl, bp, repairStake);
                RepairBuildings.recordFinished(st, bp.id(), repairStake, Direction.SOUTH);
                setChestStacks(sl, extraWhChest,
                        new ItemStack(Items.FLINT, 16),
                        new ItemStack(Items.IRON_INGOT, 32),
                        new ItemStack(Items.COOKED_BEEF, 32),
                        new ItemStack(ModItems.CLOTH, 32),
                        new ItemStack(Items.DYED_TERRACOTTA.white(), 32),
                        new ItemStack(Items.STONE_BRICKS, 32),
                        new ItemStack(Items.COBBLESTONE, 64),
                        new ItemStack(Items.OAK_LOG, 32),
                        new ItemStack(Items.OAK_PLANKS, 64));
            } else {
                setChestStacks(sl, extraWhChest,
                        new ItemStack(Items.FLINT, 16),
                        new ItemStack(Items.IRON_INGOT, 32),
                        new ItemStack(Items.COOKED_BEEF, 32),
                        new ItemStack(ModItems.CLOTH, 32));
            }

            // Re-place FARM marker & composter cleanly after terrain clear
            sl.setBlock(FARM, ModBlocks.FARM_MARKER.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            sl.setBlock(FARM.offset(3, -1, 0), Blocks.WATER.defaultBlockState(), 3);
            sl.setBlock(FARM.offset(1, 0, 1), Blocks.COMPOSTER.defaultBlockState(), 3);
            sl.setBlock(FOREST, ModBlocks.FOREST_MARKER.defaultBlockState().setValue(HorizontalBlock.FACING, Direction.SOUTH), 3);
            for (BlockPos ws : List.of(masonPos, smithPos, weavePos, tailorPos)) {
                SettlementService.onWorkshopPlaced(sl, ws, player(s));
            }
            st.rescan(sl);
            check(st.warehouseValid() && !st.storagePositions().isEmpty(),
                    "warehouse valid with containers (" + st.storagePositions().size() + ")");

            for (Workshop w : List.of(Workshop.CARPENTRY, Workshop.MASONRY, Workshop.SMITHY,
                    Workshop.KITCHEN, Workshop.WEAVING, Workshop.TAILORING)) {
                check(io.github.operagtx.hearthholm.crafting.CraftPlanner.workshop(st, w) != null,
                        "workshop recognized after rescan: " + w.key());
            }

            carpenterId[0] = spawnSettler(sl, st, 1, Professions.CARPENTER, BENCH.south()).getUUID();
            masonId[0] = spawnSettler(sl, st, 2, Professions.MASON, masonPos.south()).getUUID();
            smithId[0] = spawnSettler(sl, st, 3, Professions.SMITH, smithPos.south()).getUUID();
            cookId[0] = spawnSettler(sl, st, 4, Professions.COOK, STOVE.south()).getUUID();
            weaverId[0] = spawnSettler(sl, st, 5, Professions.WEAVER, weavePos.south()).getUUID();
            tailorId[0] = spawnSettler(sl, st, 6, Professions.TAILOR, tailorPos.south()).getUUID();
            guardId[0] = spawnSettler(sl, st, 7, Professions.GUARD, smithPos.offset(1, 0, 4)).getUUID();
            farmerId[0] = spawnSettler(sl, st, 8, Professions.FARMER, FARM.north()).getUUID();
            lumberId[0] = spawnSettler(sl, st, 9, Professions.LUMBERJACK, FOREST.north()).getUUID();

            // Clear any orders & pick repair spots (3 wood + 3 stone + 1 player-broken + 1 gold guard)
            st.orders.clear();
            if (bp != null) {
                List<BuildOp> woodOps = new ArrayList<>();
                List<BuildOp> stoneOps = new ArrayList<>();
                for (BuildOp op : bp.ops(repairStake, Direction.SOUTH)) {
                    if (op.clear() || op.desk() || op.companionPos() != null || Blueprint.needsSupport(op.state())) continue;
                    int y = op.pos().getY();
                    if (y < repairStake.getY() || y > repairStake.getY() + 1) continue;
                    // Avoid removing direct blocks under torches/flower boxes/lanterns
                    BlockState above = sl.getBlockState(op.pos().above());
                    if (above.is(BlockTags.WALL_CORALS) || above.is(Blocks.WALL_TORCH)
                            || above.is(Blocks.LANTERN) || above.is(ModBlocks.FLOWER_BOX)
                            || above.is(ModBlocks.CANDLES)) continue;
                    if (Blueprint.cost(op.state()) == null) continue;
                    if (op.state().is(BlockTags.LOGS) || op.state().is(BlockTags.PLANKS)) woodOps.add(op);
                    else if (op.state().is(Blocks.COBBLESTONE) || op.state().is(Blocks.DYED_TERRACOTTA.white())
                            || op.state().is(Blocks.STONE_BRICKS)) stoneOps.add(op);
                }
                check(woodOps.size() >= 4 && stoneOps.size() >= 4,
                        "enough repair ops on small_house (wood=" + woodOps.size() + " stone=" + stoneOps.size() + ")");
                for (int i = 0; i < 3 && i < woodOps.size(); i++) {
                    BlockPos p = woodOps.get(i).pos();
                    io.github.operagtx.hearthholm.world.damage.DamageLog.record(sl, st, p, sl.getBlockState(p),
                            io.github.operagtx.hearthholm.world.damage.DamageLog.REASON_EXPLOSION);
                    sl.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    repairedCheckPos.add(p);
                }
                for (int i = 0; i < 3 && i < stoneOps.size(); i++) {
                    BlockPos p = stoneOps.get(i).pos();
                    io.github.operagtx.hearthholm.world.damage.DamageLog.record(sl, st, p, sl.getBlockState(p),
                            io.github.operagtx.hearthholm.world.damage.DamageLog.REASON_EXPLOSION);
                    sl.setBlock(p, Blocks.AIR.defaultBlockState(), 3);
                    repairedCheckPos.add(p);
                }
                if (woodOps.size() > 3) {
                    playerBrokenRef[0] = woodOps.get(3).pos();
                    sl.setBlock(playerBrokenRef[0], Blocks.AIR.defaultBlockState(), 3);
                    RepairBuildings.onPlayerBreak(sl, playerBrokenRef[0]);
                }
                if (stoneOps.size() > 3) {
                    goldGuardRef[0] = stoneOps.get(3).pos();
                    io.github.operagtx.hearthholm.world.damage.DamageLog.record(sl, st, goldGuardRef[0],
                            sl.getBlockState(goldGuardRef[0]),
                            io.github.operagtx.hearthholm.world.damage.DamageLog.REASON_EXPLOSION);
                    sl.setBlock(goldGuardRef[0], Blocks.GOLD_BLOCK.defaultBlockState(), 3);
                }
                long past = sl.getGameTime() - io.github.operagtx.hearthholm.core.Balance.REPAIR_DELAY_TICKS - 20L;
                for (int i = 0; i < st.damageLog.size(); i++) {
                    var de = st.damageLog.get(i);
                    st.damageLog.set(i, new io.github.operagtx.hearthholm.world.damage.DamageEntry(
                            de.pos(), de.state(), de.reason(), past));
                }
                RepairBuildings.invalidate(st.id);
            }
            look(player(s), repairStake.getX() - 3.5, repairStake.getY() + 2.8, repairStake.getZ() - 4.5,
                    repairStake.getX() + 3.0, repairStake.getY() + 1.5, repairStake.getZ() + 3.0);
        });
        sp.getConnection().waitForChunksRender();

        // ---- 1. Repair + Player-Broken + Non-Empty Guard + hh_p1_repair ----
        boolean[] repairShotTaken = {false};
        for (int t = 0; t < 2400; t += 20) {
            boolean[] doneAndMid = {false, false};
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                Settlement st = town(s);
                boolean allRestored = !repairedCheckPos.isEmpty();
                for (BlockPos p : repairedCheckPos) {
                    if (sl.getBlockState(p).isAir()) { allRestored = false; break; }
                }
                doneAndMid[0] = allRestored && st.stats.getOrDefault("repaired_blocks", 0) >= repairedCheckPos.size();
                if (!repairShotTaken[0]) {
                    SettlerEntity carp = sl.getEntity(carpenterId[0]) instanceof SettlerEntity e ? e : null;
                    SettlerEntity mas = sl.getEntity(masonId[0]) instanceof SettlerEntity e ? e : null;
                    boolean near = (carp != null && carp.blockPosition().distSqr(repairStake) < 160)
                            || (mas != null && mas.blockPosition().distSqr(repairStake) < 160);
                    if (near || st.stats.getOrDefault("repaired_blocks", 0) >= 2) {
                        doneAndMid[1] = true;
                        look(player(s), repairStake.getX() - 3.5, repairStake.getY() + 2.8, repairStake.getZ() - 4.5,
                                repairStake.getX() + 3.0, repairStake.getY() + 1.5, repairStake.getZ() + 3.0);
                    }
                }
            });
            if (doneAndMid[1] && !repairShotTaken[0]) {
                snapClean(ctx, sp, "hh_p1_repair");
                repairShotTaken[0] = true;
            }
            if (doneAndMid[0]) break;
            ctx.waitTicks(20);
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            int restored = 0;
            for (BlockPos p : repairedCheckPos) {
                if (!sl.getBlockState(p).isAir()) restored++;
            }
            check(restored == repairedCheckPos.size() && st.stats.getOrDefault("repaired_blocks", 0) >= 6,
                    "carpenter & mason repaired all 6 missing blocks (" + restored + "/" + repairedCheckPos.size()
                            + ", stat=" + st.stats.getOrDefault("repaired_blocks", 0) + ")");
            check(playerBrokenRef[0] != null && sl.getBlockState(playerBrokenRef[0]).isAir(),
                    "player-broken block stayed air (never auto-repaired)");
            check(goldGuardRef[0] != null && sl.getBlockState(goldGuardRef[0]).is(Blocks.GOLD_BLOCK),
                    "player-placed gold block was never overwritten");
            if (!repairShotTaken[0]) {
                look(player(s), repairStake.getX() - 3.5, repairStake.getY() + 2.8, repairStake.getZ() - 4.5,
                        repairStake.getX() + 3.0, repairStake.getY() + 1.5, repairStake.getZ() + 3.0);
            }
            // review: a building recorded where an older one stands replaces the old record (no repairs of the old plan)
            Blueprint first = BlueprintLibrary.byIndex(0), other = BlueprintLibrary.byIndex(1);
            if (first != null && other != null && !other.id().equals(first.id())) {
                java.util.List<io.github.operagtx.hearthholm.settlement.BuiltStructure> saved = new java.util.ArrayList<>(st.builtStructures);
                RepairBuildings.recordFinished(st, other.id(), repairStake, Direction.SOUTH);
                long same = st.builtStructures.stream().filter(x -> x.origin.equals(repairStake)).count();
                check(same == 1 && st.builtStructures.stream().anyMatch(x -> x.blueprintId.equals(other.id()) && x.origin.equals(repairStake)),
                        "a new building on the same spot replaces the old record (records here=" + same + ")");
                st.builtStructures.clear();
                st.builtStructures.addAll(saved);
                RepairBuildings.invalidate(st.id);
            }
            log("P1 (1) repair check OK: repaired=" + restored);
        });
        if (!repairShotTaken[0]) {
            snapClean(ctx, sp, "hh_p1_repair");
        }

        // ---- 2. Trails + Town Hall Toggle + hh_p1_trails ----
        final List<BlockPos> trailSpots = new ArrayList<>();
        final BlockPos[] disabledTrailSpot = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.orders.clear();
            removeWarehouseItem(sl, st, stack -> stack.is(Items.COBBLESTONE) || stack.is(Items.STONE_BRICKS));
            for (int dx = 2; dx <= 6; dx++) {
                BlockPos g = O.offset(dx, -1, -3);
                sl.setBlock(g, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
                sl.setBlock(g.above(), Blocks.AIR.defaultBlockState(), 3);
                TrailTracker.heat(st, g, Balance.TRAIL_HEAT + 2);
                trailSpots.add(g);
            }
            if (sl.getEntity(masonId[0]) instanceof SettlerEntity mas) {
                mas.inventory().clearContent();
                mas.setProfession(Professions.MASON);
                mas.snapTo(O.getX() + 4.0, O.getY(), O.getZ() - 2.0, 0f, 0f);
            }
            look(player(s), O.getX() + 9.0, O.getY() + 2.8, O.getZ() - 1.0,
                    O.getX() + 4.0, O.getY() + 0.2, O.getZ() - 3.0);
        });
        int trailWait = waitFor(ctx, sp, 1000, s -> {
            ServerLevel sl = s.overworld();
            int paved = 0;
            for (BlockPos p : trailSpots) {
                if (sl.getBlockState(p).is(Blocks.DIRT_PATH)) paved++;
            }
            return paved >= 4;
        });
        snapClean(ctx, sp, "hh_p1_trails");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            int paved = 0;
            for (BlockPos p : trailSpots) {
                if (sl.getBlockState(p).is(Blocks.DIRT_PATH)) paved++;
            }
            check(trailWait >= 0 && paved >= 4, "mason paved heated trails into dirt_path (" + paved + "/5)");
            player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
            SettlementService.handleTownHall(player(s), new Payloads.TownHallAction(DESK, Payloads.TownHallAction.TOGGLE_TRAILS, 0, ""));
            check(!st.paveTrails, "TOGGLE_TRAILS disabled trail paving on server");
            BlockPos offPos = O.offset(7, -1, -3);
            disabledTrailSpot[0] = offPos;
            sl.setBlock(offPos, Blocks.GRASS_BLOCK.defaultBlockState(), 3);
            sl.setBlock(offPos.above(), Blocks.AIR.defaultBlockState(), 3);
            TrailTracker.heat(st, offPos, Balance.TRAIL_HEAT + 20);
        });
        ctx.waitTicks(2);
        ctx.setScreen(() -> null);
        ctx.waitTicks(240);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            check(disabledTrailSpot[0] != null && !sl.getBlockState(disabledTrailSpot[0]).is(Blocks.DIRT_PATH),
                    "paving did not happen while Town Hall toggle is OFF");
            player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 0f, false);
            SettlementService.handleTownHall(player(s), new Payloads.TownHallAction(DESK, Payloads.TownHallAction.TOGGLE_TRAILS, 0, ""));
            check(st.paveTrails, "TOGGLE_TRAILS restored trail paving to ON");
            st.trailHeat.clear();
            log("P1 (2) trails check OK");
        });
        ctx.waitTicks(2);
        ctx.setScreen(() -> null);

        // ---- 3. Smith Armor Repair + Sharpen + Reload Persistence + hh_p1_sharpen ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            removeWarehouseItem(sl, st, stack -> stack.is(Items.IRON_CHESTPLATE));
            SettlerEntity guard = sl.getEntity(guardId[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity smith = sl.getEntity(smithId[0]) instanceof SettlerEntity e ? e : null;
            if (guard != null && smith != null) {
                ItemStack chest = new ItemStack(Items.IRON_CHESTPLATE);
                chest.setDamageValue(120);
                guard.setItemSlot(EquipmentSlot.CHEST, chest);
                guard.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_SWORD));
                guard.snapTo(smithPos.getX() + 1.5, smithPos.getY(), smithPos.getZ() + 4.5, 0f, 0f);
                // Re-assign smith profession to reset duty nextScan timer immediately
                smith.setProfession(Professions.SMITH);
                smith.snapTo(smithPos.getX() + 0.5, smithPos.getY(), smithPos.getZ() + 1.5, 0f, 0f);
            }
            look(player(s), smithPos.getX() + 4.5, smithPos.getY() + 2.0, smithPos.getZ() + 8.5,
                    smithPos.getX() + 1.0, smithPos.getY() + 1.0, smithPos.getZ() + 4.5);
        });
        int sharpWait = waitFor(ctx, sp, 1400, s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity guard = sl.getEntity(guardId[0]) instanceof SettlerEntity e ? e : null;
            if (guard == null) return false;
            return guard.getItemBySlot(EquipmentSlot.CHEST).getDamageValue() < 120
                    && guard.sharpenedUntil() > sl.getGameTime();
        });
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity guard = sl.getEntity(guardId[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity smith = sl.getEntity(smithId[0]) instanceof SettlerEntity e ? e : null;
            if (guard != null) {
                double cx = smith != null ? (guard.getX() + smith.getX()) / 2.0 : guard.getX();
                double cz = smith != null ? (guard.getZ() + smith.getZ()) / 2.0 : guard.getZ();
                look(player(s), cx + 3.2, guard.getY() + 1.8, cz + 4.0, cx, guard.getY() + 1.0, cz);
            }
        });
        snapClean(ctx, sp, "hh_p1_sharpen");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity guard = sl.getEntity(guardId[0]) instanceof SettlerEntity e ? e : null;
            check(sharpWait >= 0 && guard != null, "smith repaired guard armor and sharpened sword (wait=" + sharpWait + ")");
            if (guard != null) {
                int dmg = guard.getItemBySlot(EquipmentSlot.CHEST).getDamageValue();
                check(dmg < 120, "guard iron chestplate repaired (120 -> " + dmg + ")");
                var atk = guard.getAttribute(Attributes.ATTACK_DAMAGE);
                AttributeModifier mod = atk != null ? atk.getModifier(SharpenWeapons.MODIFIER_ID) : null;
                check(mod != null && Math.abs(mod.amount() - 1.0) < 0.01,
                        "sharpen modifier +1.0 active on ATTACK_DAMAGE");
                TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, sl.registryAccess());
                guard.saveWithoutId(out);
                CompoundTag nbt = out.buildResult();
                SettlerEntity copy = ModEntities.SETTLER.create(sl, EntitySpawnReason.LOAD);
                copy.load(TagValueInput.create(ProblemReporter.DISCARDING, sl.registryAccess(), nbt));
                SharpenWeapons.syncModifier(copy);
                check(copy.sharpenedUntil() == guard.sharpenedUntil(),
                        "sharpenedUntil survived NBT save/load round-trip");
                var copyAtk = copy.getAttribute(Attributes.ATTACK_DAMAGE);
                check(copyAtk != null && copyAtk.getModifier(SharpenWeapons.MODIFIER_ID) != null,
                        "sharpen ATTACK_DAMAGE modifier restored after load");
                copy.discard();
            }
            log("P1 (3) sharpen & armor repair OK");
        });

        // ---- 4. Cook Hot Lunch + hh_p1_lunch ----
        sp.getServer().runCommand("time set 5500");
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity farmer = sl.getEntity(farmerId[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity cook = sl.getEntity(cookId[0]) instanceof SettlerEntity e ? e : null;
            if (farmer != null && cook != null) {
                // Keep lumberjack away so farmer is always nearest outdoor worker
                if (sl.getEntity(lumberId[0]) instanceof SettlerEntity lumb) {
                    lumb.snapTo(FOREST.getX() - 6.0, FOREST.getY(), FOREST.getZ(), 0f, 0f);
                }
                farmer.setFood(8f);
                farmer.snapTo(FARM.getX() + 0.5, FARM.getY(), FARM.getZ() + 0.5, 0f, 0f);
                cook.inventory().clearContent();
                cook.setProfession(Professions.COOK);
                cook.snapTo(O.getX() + 13.0, O.getY(), O.getZ() - 1.5, 0f, 0f);
            }
            look(player(s), FARM.getX() - 3.5, FARM.getY() + 2.2, FARM.getZ() + 5.5,
                    FARM.getX() + 0.5, FARM.getY() + 1.0, FARM.getZ() + 0.5);
        });
        boolean[] lunchShot = {false};
        for (int t = 0; t < 1600; t += 10) {
            boolean[] state = {false, false};
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                SettlerEntity cook = sl.getEntity(cookId[0]) instanceof SettlerEntity e ? e : null;
                SettlerEntity farmer = sl.getEntity(farmerId[0]) instanceof SettlerEntity e ? e : null;
                if (cook != null && cook.getMainHandItem().is(ModItems.LUNCH_BASKET) && !lunchShot[0]
                        && farmer != null && cook.distanceToSqr(farmer) <= 12.25) {
                    state[0] = true;
                    look(player(s), farmer.getX() + 2.6, farmer.getY() + 1.6, farmer.getZ() + 2.2,
                            (farmer.getX() + cook.getX()) / 2.0, farmer.getY() + 1.0, (farmer.getZ() + cook.getZ()) / 2.0);
                }
                if (farmer != null && farmer.hasThought("hot_lunch") && farmer.food() > 10f) {
                    state[1] = true;
                }
            });
            if (state[0] && !lunchShot[0]) {
                snapClean(ctx, sp, "hh_p1_lunch");
                lunchShot[0] = true;
            }
            if (state[1]) break;
            ctx.waitTicks(10);
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity farmer = sl.getEntity(farmerId[0]) instanceof SettlerEntity e ? e : null;
            check(lunchShot[0], "cook held lunch_basket while delivering lunch");
            check(farmer != null && farmer.hasThought("hot_lunch") && farmer.food() > 10f,
                    "farmer ate hot lunch & got hot_lunch thought (food=" + (farmer == null ? -1 : farmer.food()) + ")");
            if (!lunchShot[0] && farmer != null) {
                look(player(s), farmer.getX() - 3.0, farmer.getY() + 2.0, farmer.getZ() + 4.5,
                        farmer.getX(), farmer.getY() + 1.0, farmer.getZ());
            }
            log("P1 (4) hot lunch OK");
        });
        if (!lunchShot[0]) {
            snapClean(ctx, sp, "hh_p1_lunch");
        }
        sp.getServer().runCommand("time set 2000");

        // ---- 5. Tailor Mending C1 Clothes ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity farmer = sl.getEntity(farmerId[0]) instanceof SettlerEntity e ? e : null;
            SettlerEntity tailor = sl.getEntity(tailorId[0]) instanceof SettlerEntity e ? e : null;
            setChestStacks(sl, extraWhChest,
                    new ItemStack(ModItems.CLOTH, 32),
                    new ItemStack(ModItems.WARM_COAT, 16),
                    new ItemStack(ModItems.WOOL_HAT, 16),
                    new ItemStack(Items.FLINT, 8),
                    new ItemStack(Items.IRON_INGOT, 16));
            if (farmer != null && tailor != null) {
                farmer.setWarmClothing(4, 4);
                farmer.snapTo(tailorPos.getX() + 0.5, tailorPos.getY(), tailorPos.getZ() + 4.5, 0f, 0f);
                tailor.snapTo(tailorPos.getX() + 0.5, tailorPos.getY(), tailorPos.getZ() + 1.5, 0f, 0f);
            }
        });
        int mendWait = waitFor(ctx, sp, 1200, s -> {
            ServerLevel sl = s.overworld();
            SettlerEntity farmer = sl.getEntity(farmerId[0]) instanceof SettlerEntity e ? e : null;
            return farmer != null
                    && farmer.warmCoatDur() == Balance.CLOTHING_MAX_DURABILITY
                    && farmer.woolHatDur() == Balance.CLOTHING_MAX_DURABILITY;
        });
        check(mendWait >= 0, "tailor mended C1 warm coat and wool hat to full durability (wait=" + mendWait + ")");
        log("P1 (5) clothes mending OK");

        // ---- 6. Trade Goods + Reserve Guard + Mint + Caravan + Villages + Recipe Book + hh_p1_goods + hh_p1_mint ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.orders.clear();
            st.builtStructures.clear();
            st.trailHeat.clear();
            RepairBuildings.invalidate(st.id);
            io.github.operagtx.hearthholm.entity.ai.spare.MakeGoods.reset();   // goods of the earlier steps count towards today's cap
            removeWarehouseItem(sl, st, stack -> stack.is(net.minecraft.tags.ItemTags.PLANKS)
                    || stack.is(net.minecraft.tags.ItemTags.WOODEN_SLABS) || stack.is(ModItems.CARPENTRY_GOODS));
            if (sl.getEntity(carpenterId[0]) instanceof SettlerEntity carp) {
                carp.inventory().clearContent();
                carp.setProfession(Professions.CARPENTER);
            }
            setChestStacks(sl, O.offset(11, 0, 4), new ItemStack(Items.OAK_PLANKS, 60), new ItemStack(Items.OAK_SLAB, 32));
        });
        ctx.waitTicks(260);
        sp.getServer().runOnServer(s -> {
            check(stock(s, ModItems.CARPENTRY_GOODS) == 0,
                    "carpenter does NOT craft carpentry_goods below 64 planks reserve (got " + stock(s, ModItems.CARPENTRY_GOODS) + ")");
            ServerLevel sl = s.overworld();
            setChestStacks(sl, O.offset(11, 0, 4),
                    new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.OAK_PLANKS, 64),
                    new ItemStack(Items.OAK_PLANKS, 64), new ItemStack(Items.OAK_PLANKS, 64),
                    new ItemStack(Items.OAK_SLAB, 64));
        });
        int goodsWait = waitFor(ctx, sp, 1200, s -> stock(s, ModItems.CARPENTRY_GOODS) > 0);
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            int cg = stock(s, ModItems.CARPENTRY_GOODS);
            check(goodsWait >= 0 && cg > 0 && cg <= Balance.GOODS_CAP,
                    "carpenter crafted carpentry_goods above reserve (" + cg + ")");

            // Drain any unrelated mintable starter items first so our Mint test is exact
            Mint.mint(Storage.resolve(sl, st.storagePositions()), new ArrayList<>());
            removeWarehouseItem(sl, st, st2 -> st2.is(Items.OAK_SAPLING) || st2.is(ModItems.CARPENTRY_GOODS));
            setChestStacks(sl, O.offset(15, 0, 2),
                    new ItemStack(ModItems.CARPENTRY_GOODS, 2),
                    new ItemStack(Items.OAK_SAPLING, 64),
                    new ItemStack(Items.OAK_SAPLING, 36));
            List<Component> spentOut = new ArrayList<>();
            int minted = Mint.mint(Storage.resolve(sl, st.storagePositions()), spentOut);
            int sapLeft = stock(s, Items.OAK_SAPLING);
            check(minted == 3 && stock(s, ModItems.CARPENTRY_GOODS) == 0 && sapLeft == 36,
                    "mint exchanged 2 goods + 64 saplings (minted=" + minted + "), left 36 saplings (sapLeft=" + sapLeft + ")");
            player(s).teleportTo(sl, DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);
            int marksBeforeOneGood = stock(s, ModItems.HEARTH_MARK);
            // Test real C2S/handler too with 1 more good:
            setChestStacks(sl, O.offset(15, 0, 2), new ItemStack(ModItems.CARPENTRY_GOODS, 1));
            SettlementService.handleTownHall(player(s), new Payloads.TownHallAction(DESK, Payloads.TownHallAction.MINT, 0, ""));
            int marksAfterOneGood = stock(s, ModItems.HEARTH_MARK);
            check(marksAfterOneGood - marksBeforeOneGood == 1 && stock(s, ModItems.CARPENTRY_GOODS) == 0,
                    "TownHall MINT action paid +1 mark for 1 carpentry good (delta=" + (marksAfterOneGood - marksBeforeOneGood) + ")");

            // CaravanCatalog & VillageTrade buybacks
            Map<Item, CaravanCatalog.SellRate> rates = new HashMap<>();
            for (CaravanCatalog.SellRate sr : CaravanCatalog.sellRates()) rates.put(sr.item(), sr);
            for (Item g : List.of(ModItems.CARPENTRY_GOODS, ModItems.MASONRY_GOODS, ModItems.SMITHY_GOODS,
                    ModItems.WEAVING_GOODS, ModItems.TAILORING_GOODS)) {
                CaravanCatalog.SellRate sr = rates.get(g);
                check(sr != null && sr.batchSize() == 1 && sr.marksPerBatch() == 2,
                        "CaravanCatalog sells " + g + " for 2 marks");
            }
            Set<Item> villageBought = new HashSet<>();
            NeighbourState ns = NeighbourState.get(s);
            for (VillageKind kind : VillageKind.values()) {
                VillageData vd = new VillageData(UUID.randomUUID(), 0L, kind, 0, BlockPos.ZERO, Direction.SOUTH);
                for (VillageTrade.TradeLine line : VillageTrade.offersFor(sl, vd, st, ns)) {
                    if (!line.buyFromVillage() && line.marks() == 2) {
                        villageBought.add(line.stack().getItem());
                    }
                }
            }
            check(villageBought.containsAll(List.of(ModItems.CARPENTRY_GOODS, ModItems.MASONRY_GOODS,
                    ModItems.SMITHY_GOODS, ModItems.WEAVING_GOODS, ModItems.TAILORING_GOODS)),
                    "neighbour villages buy all 5 trade goods at 2 marks each");

            // recipe_book.json check
            try (var in = Hearthholm.class.getResourceAsStream("/assets/hearthholm/recipe_book.json")) {
                JsonArray arr = in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
                Set<String> ids = new HashSet<>();
                if (arr != null) for (JsonElement el : arr) ids.add(el.getAsJsonObject().get("id").getAsString());
                for (String id : List.of("carpentry_goods", "masonry_goods", "smithy_goods", "weaving_goods", "tailoring_goods")) {
                    check(ids.contains(id), "recipe_book.json contains " + id);
                }
            } catch (Exception ex) {
                check(false, "recipe_book.json readable: " + ex);
            }

            // Prepare showcase chest for hh_p1_goods screenshot (close TownHall first & teleport player next to chest)
            setChestStacks(sl, showcaseChest,
                    new ItemStack(ModItems.CARPENTRY_GOODS, 4),
                    new ItemStack(ModItems.MASONRY_GOODS, 4),
                    new ItemStack(ModItems.SMITHY_GOODS, 4),
                    new ItemStack(ModItems.WEAVING_GOODS, 4),
                    new ItemStack(ModItems.TAILORING_GOODS, 4),
                    new ItemStack(ModItems.LUNCH_BASKET, 1));
            player(s).teleportTo(sl, showcaseChest.getX() + 0.5, showcaseChest.getY(), showcaseChest.getZ() - 2.0, Set.of(), 0f, 10f, false);
        });
        ctx.waitTicks(2);
        ctx.setScreen(() -> null);
        ctx.waitTicks(2);
        sp.getServer().runOnServer(s -> {
            if (s.overworld().getBlockEntity(showcaseChest) instanceof Container c) {
                player(s).openMenu(new SimpleMenuProvider(
                        (syncId, inv, pl) -> ChestMenu.threeRows(syncId, inv, c),
                        Component.literal("Товары мастерских Hearthholm")));
            }
        });
        ctx.waitForScreen(ContainerScreen.class);
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(8);
        ctx.takeScreenshot("hh_p1_goods");
        sp.getServer().runOnServer(s -> player(s).closeContainer());
        ctx.setScreen(() -> null);
        ctx.waitTicks(6);

        // Open TownHallScreen and hover over Mint button for hh_p1_mint screenshot
        sp.getServer().runOnServer(s -> {
            ServerPlayer p = player(s);
            p.teleportTo(s.overworld(), DESK.getX() + 0.5, DESK.getY(), DESK.getZ() - 1.5, Set.of(), 0f, 10f, false);
            SettlementService.openTownHall(p, DESK);
        });
        ctx.waitForScreen(TownHallScreen.class);
        ctx.waitTicks(6);
        int[] mintCursor = {560, 442};
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen ts) {
                int w = ts.width, h = ts.height;
                int left = (w - 400) / 2, top = (h - 232) / 2;
                double scale = mc.getWindow().getGuiScale();
                mintCursor[0] = (int) ((left + 172 + 55) * scale);
                mintCursor[1] = (int) ((top + 232 - 24 + 9) * scale);
            }
        });
        ctx.getInput().setCursorPos(mintCursor[0], mintCursor[1]);
        ctx.waitTicks(18);
        ctx.takeScreenshot("hh_p1_mint");
        ctx.setScreen(() -> null);
        ctx.waitTicks(5);
        log("P1 (6) trade goods, mint, trade & screens OK");

        // ---- 7. Idle Cap (<= 200 consecutive ticks at station for all 6 crafters) ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            st.orders.clear();
            st.builtStructures.clear();
            st.trailHeat.clear();
            RepairBuildings.invalidate(st.id);
            if (sl.getBlockEntity(STAKE) instanceof WorkSiteBlockEntity w) w.setOption("build", 0);
            setChestStacks(sl, O.offset(15, 0, 2),
                    new ItemStack(ModItems.CARPENTRY_GOODS, Balance.GOODS_CAP),
                    new ItemStack(ModItems.MASONRY_GOODS, Balance.GOODS_CAP),
                    new ItemStack(ModItems.SMITHY_GOODS, Balance.GOODS_CAP),
                    new ItemStack(ModItems.WEAVING_GOODS, Balance.GOODS_CAP),
                    new ItemStack(ModItems.TAILORING_GOODS, Balance.GOODS_CAP));
            setChestStacks(sl, extraWhChest,
                    new ItemStack(ModItems.CLOTH, 128),
                    new ItemStack(ModItems.WARM_COAT, 16),
                    new ItemStack(ModItems.WOOL_HAT, 16),
                    new ItemStack(Items.BREAD, 64));
            removeWarehouseItem(sl, st, stack -> stack.is(Items.WOOL.white()) || stack.is(Items.OAK_LOG));
            clearSettlerInventories(settlers(s));
            for (SettlerEntity e : settlers(s)) {
                e.setFood(SettlerEntity.MAX_FOOD);
                e.setHealth(e.getMaxHealth());
            }
        });
        ctx.waitTicks(80);
        UUID[] crafterIds = {carpenterId[0], masonId[0], smithId[0], cookId[0], weaverId[0], tailorId[0]};
        BlockPos[] stations = {BENCH, masonPos, smithPos, STOVE, weavePos, tailorPos};
        String noOrdersStr = Component.translatable("status.hearthholm.no_orders").getString();
        String tailorIdleStr = Component.translatable("status.hearthholm.tailor_idle").getString();
        String weaverIdleStr = Component.translatable("status.hearthholm.weaver_idle").getString();
        int[] consec = new int[6], maxConsec = new int[6];
        double[] prevX = new double[6], prevZ = new double[6];
        for (int sample = 0; sample < 60; sample++) {
            final int sampleIdx = sample;
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                for (int i = 0; i < 6; i++) {
                    if (!(sl.getEntity(crafterIds[i]) instanceof SettlerEntity e)) continue;
                    String stText = e.status().getString();
                    boolean idleStatus = stText.equals(noOrdersStr) || stText.equals(tailorIdleStr) || stText.equals(weaverIdleStr);
                    boolean nearStation = e.blockPosition().distSqr(stations[i]) <= 9;
                    boolean stuck = sampleIdx > 0 && Math.hypot(e.getX() - prevX[i], e.getZ() - prevZ[i]) < 0.15;
                    prevX[i] = e.getX();
                    prevZ[i] = e.getZ();
                    if (idleStatus || (nearStation && stuck)) {
                        consec[i] += 10;
                        if (consec[i] > maxConsec[i]) maxConsec[i] = consec[i];
                    } else {
                        consec[i] = 0;
                    }
                }
            });
            ctx.waitTicks(10);
        }
        for (int i = 0; i < 6; i++) {
            check(maxConsec[i] <= 200, "crafter #" + i + " max idle ticks at station <= 200 (got " + maxConsec[i] + ")");
        }
        log("P1 (7) idle cap OK: " + Arrays.toString(maxConsec));

        // ---- 8. Saplings: Fuel 100 + Lumberjack cap 32 + Farmer composter ----
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            Settlement st = town(s);
            check(Fuel.burn(new ItemStack(Items.OAK_SAPLING)) == 100, "Fuel.burn(OAK_SAPLING) == 100");
            removeWarehouseItem(sl, st, st2 -> SeedPolicy.isSapling(st2.getItem()));
            setChestStacks(sl, O.offset(15, 0, 2), new ItemStack(Items.OAK_SAPLING, 40));
            if (sl.getEntity(lumberId[0]) instanceof SettlerEntity lumb) {
                lumb.inventory().clearContent();
                lumb.inventory().addItem(new ItemStack(Items.OAK_SAPLING, 10));
            }
            if (sl.getBlockEntity(FARM) instanceof WorkSiteBlockEntity fw) {
                fw.setOption("till", 0);
            }
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    BlockPos p = FARM.offset(dx, 0, dz);
                    if (p.equals(FARM) || p.equals(FARM.offset(1, 0, 1)) || p.equals(FARM.offset(3, 0, 0))) continue;
                    sl.setBlock(p.below(), p.below().equals(FARM.offset(3, -1, 0))
                            ? Blocks.WATER.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                    sl.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
                }
            }
            if (sl.getEntity(farmerId[0]) instanceof SettlerEntity farm) {
                farm.inventory().clearContent();
                farm.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
                farm.snapTo(FARM.getX() + 0.5, FARM.getY(), FARM.getZ() - 1.5, 0f, 0f);
            }
        });
        ctx.waitTicks(200);
        sp.getServer().runOnServer(s -> check(stock(s, Items.OAK_SAPLING) <= 40,
                "lumberjack never deposits saplings above cap (warehouse=" + stock(s, Items.OAK_SAPLING) + ")"));
        int compostWait = waitFor(ctx, sp, 900, s -> stock(s, Items.OAK_SAPLING) < 40);
        check(compostWait >= 0, "farmer pulled & composted warehouse saplings above 32 (wait=" + compostWait + ")");
        log("P1 (8) sapling controls OK");

        // ---- 9. Speed Fix Verification (Claude's SettlerEntity.setSpeed) ----
        final UUID[] zombieId = {null};
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            if (sl.getEntity(guardId[0]) instanceof SettlerEntity g) {
                g.snapTo(O.getX() - 26.0, O.getY(), O.getZ() - 9.0, 0f, 0f);
                g.getNavigation().stop();
            }
            SettlerEntity runner = sl.getEntity(carpenterId[0]) instanceof SettlerEntity e ? e : null;
            if (runner != null) {
                runner.snapTo(O.getX() - 16.0, O.getY(), O.getZ() + 18.0, 0f, 0f);
                runner.getNavigation().stop();
                Zombie z = EntityTypes.ZOMBIE.create(sl, EntitySpawnReason.COMMAND);
                z.snapTo(O.getX() - 20.5, O.getY(), O.getZ() + 18.0, 0f, 0f);
                sl.addFreshEntity(z);
                zombieId[0] = z.getUUID();
            }
        });
        ctx.waitTicks(6);
        final double[] totalDist = {0.0};
        final double[] lastPos = {0.0, 0.0, 0.0}; // initialized flag at [2]
        for (int t = 0; t < 40; t++) {
            sp.getServer().runOnServer(s -> {
                ServerLevel sl = s.overworld();
                if (sl.getEntity(carpenterId[0]) instanceof SettlerEntity runner) {
                    if (lastPos[2] > 0.5) {
                        totalDist[0] += Math.hypot(runner.getX() - lastPos[0], runner.getZ() - lastPos[1]);
                    }
                    lastPos[0] = runner.getX();
                    lastPos[1] = runner.getZ();
                    lastPos[2] = 1.0;
                }
            });
            ctx.waitTicks(1);
        }
        sp.getServer().runOnServer(s -> {
            ServerLevel sl = s.overworld();
            if (zombieId[0] != null && sl.getEntity(zombieId[0]) instanceof Zombie z) z.discard();
            double bps = totalDist[0] / 2.0;
            check(bps > 0.5 && bps <= 6.0, "peaceful fleeing horizontal speed in (0.5, 6.0] b/s (got " + String.format("%.2f", bps) + ")");
            log("P1 (9) speed verification OK: bps=" + String.format("%.2f", bps));
        });

        log("P1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " FAIL " + FAILS));
        if (!FAILS.isEmpty()) {
            throw new AssertionError("WaveP1Test failed: " + String.join("; ", FAILS));
        }
    }
}
