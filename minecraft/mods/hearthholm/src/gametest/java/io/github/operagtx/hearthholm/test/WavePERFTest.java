package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.perf.PathBudget;
import io.github.operagtx.hearthholm.perf.PathStats;
import io.github.operagtx.hearthholm.perf.Reservations;
import io.github.operagtx.hearthholm.perf.ServerConfig;
import io.github.operagtx.hearthholm.perf.SleepingWork;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.core.Profession;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * PERF1-3 (HH_FAST_PERF): server limits (residents per town, towns per player), the path budget (count, time, urgent
 * walks, the longest wait), the failed-search cache, re-planning only for blocks on the path, the target board (one
 * settler per tree, torch patches, time-outs, freed on removal), the sleeping town's production (10% of a measured day,
 * at most 7 days, crafters use up ingredients) and the operator commands.
 */
final class WavePERFTest {
    private final List<String> failures = new ArrayList<>();

    private void check(boolean ok, String label) {
        if (!ok) { failures.add(label); log("PERF FAIL " + label); }
        else log("PERF ok " + label);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        new WavePERFTest().exercise(ctx, sp);
    }

    private static SettlerEntity resident(ServerLevel l, Settlement st, int nameIdx, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    private static int stock(ServerLevel l, Settlement st, Item item) {
        return Storage.count(Storage.resolve(l, st.storagePositions()), x -> x.is(item));
    }

    private void exercise(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        UUID[] ids = new UUID[4];
        BlockPos[] far = new BlockPos[1];
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement town = town(server);
            // ---- limits ----
            int before = town.popCap();
            ServerConfig.maxResidentsPerTown = 1;
            check(town.popCap() == 1, "the server limit caps the town's residents (cap was " + before + ", got " + town.popCap() + ")");
            ServerConfig.maxResidentsPerTown = 64;
            check(town.popCap() == before, "with 64 the tier cap applies again");
            ServerConfig.maxTownsPerPlayer = 1;
            int towns = SettlementManager.get(server).all().size();
            BlockPos fp = O.offset(150, 0, 0);
            l.setChunkForced(fp.getX() >> 4, fp.getZ() >> 4, true);
            fp = new BlockPos(fp.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, fp.getX(), fp.getZ()), fp.getZ());
            far[0] = fp;
            l.setBlock(fp, ModBlocks.TOWN_HALL_DESK.defaultBlockState(), 3);
            SettlementService.onDeskPlaced(l, fp, player(server));
            check(SettlementManager.get(server).all().size() == towns && !l.getBlockState(fp).is(ModBlocks.TOWN_HALL_DESK),
                    "a player at the town limit cannot found another town");
            ServerConfig.maxTownsPerPlayer = 0;

            // ---- the target board ----
            BlockPos base = DESK.offset(-3, 0, -6);
            SettlerEntity a = resident(l, town, 41, Professions.LUMBERJACK, base);
            SettlerEntity b = resident(l, town, 42, Professions.LUMBERJACK, base.offset(2, 0, 0));
            ids[0] = a.getUUID();
            ids[1] = b.getUUID();
            long t1 = Reservations.key(O.offset(20, 0, 20)), t2 = Reservations.key(O.offset(22, 0, 20));
            check(Reservations.reserve(a, Reservations.Kind.TREE, t1, 400), "a lumberjack takes a tree");
            check(!Reservations.free(b, Reservations.Kind.TREE, t1) && !Reservations.reserve(b, Reservations.Kind.TREE, t1, 400),
                    "a second lumberjack cannot take the same tree");
            check(Reservations.reserve(a, Reservations.Kind.TREE, t2, 400) && Reservations.free(b, Reservations.Kind.TREE, t1),
                    "taking a new tree frees the old one");
            check(Reservations.free(b, Reservations.Kind.CROP, t2), "kinds do not block each other");
            BlockPos lamp = O.offset(30, 0, 30);
            Reservations.add(a, Reservations.Kind.TORCH, Reservations.key(lamp), 400);
            Reservations.add(a, Reservations.Kind.TORCH, Reservations.key(lamp.offset(16, 0, 0)), 400);
            check(Reservations.heldNear(b, Reservations.Kind.TORCH, lamp.offset(3, 0, 2), 8) && !Reservations.heldNear(a, Reservations.Kind.TORCH, lamp.offset(3, 0, 2), 8),
                    "another guard's torch patch counts as taken, one's own does not");
            check(Reservations.heldNear(b, Reservations.Kind.TORCH, lamp.offset(16, 0, 1), 8), "a guard holds several torch spots of one round");
            Reservations.reserve(b, Reservations.Kind.FISH, 77L, 5);
            ids[2] = null;
        });
        ctx.waitTicks(10);
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            SettlerEntity a = (SettlerEntity) l.getEntity(ids[0]);
            SettlerEntity b = (SettlerEntity) l.getEntity(ids[1]);
            check(Reservations.free(a, Reservations.Kind.FISH, 77L), "a hold runs out after its time");
            long t2 = Reservations.key(O.offset(22, 0, 20));
            a.discard();
            check(Reservations.free(b, Reservations.Kind.TREE, t2), "a removed settler's targets are free again");

            // ---- the path budget ----
            int oldCount = ServerConfig.pathSearchesPerTick;
            ServerConfig.pathSearchesPerTick = 4;
            for (int i = 0; i < 4; i++) PathBudget.spent(l, 1000);
            check(!PathBudget.allow(b, false, 0), "work walks wait once this tick's searches are spent");
            check(PathBudget.allow(b, true, 0), "urgent walks never wait");
            check(PathBudget.allow(b, false, ServerConfig.pathMaxWaitTicks), "nobody waits longer than the limit");
            ServerConfig.pathSearchesPerTick = oldCount;
            PathBudget.spent(l, ServerConfig.pathMsPerTick * 1_000_000L);
            check(!PathBudget.allow(b, false, 0), "the time budget stops searches too");
        });
        ctx.waitTicks(1);
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            SettlerEntity b = (SettlerEntity) l.getEntity(ids[1]);
            check(PathBudget.allow(b, false, 0), "a new tick brings a new budget");

            // ---- failed searches are remembered; only blocks on the path make a settler re-plan ----
            BlockPos cell = b.blockPosition().offset(0, 0, 9);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 2; dy++)
                if (dx != 0 || dz != 0 || dy == -1 || dy == 2) l.setBlock(cell.offset(dx, dy, dz), Blocks.STONE.defaultBlockState(), 3);
            int c0 = PathStats.currentGlobal().cached;
            Path p1 = b.getNavigation().createPath(cell, 0);
            Path p2 = b.getNavigation().createPath(cell, 0);
            check(p1 != null && !p1.canReach() && PathStats.currentGlobal().cached == c0 + 1 && p2 != null && !p2.canReach(),
                    "the same failed search from the same spot is answered from memory");
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 2; dy++)
                if (dx != 0 || dz != 0 || dy == -1 || dy == 2) l.setBlock(cell.offset(dx, dy, dz), Blocks.AIR.defaultBlockState(), 3);
            BlockPos goal = b.blockPosition().offset(12, 0, 0);
            Path walk = b.getNavigation().createPath(goal, 0);
            b.getNavigation().moveTo(walk, 0.5);
            check(walk != null && walk.getNodeCount() > 4, "a walking path for the re-plan check");
            if (walk != null && walk.getNodeCount() > 4) {
                Node mid = walk.getNode(walk.getNodeCount() / 2);
                BlockPos on = new BlockPos(mid.x, mid.y, mid.z), off = on.offset(0, 0, 6);
                check(b.getNavigation().shouldRecomputePath(on), "a block changed on the path makes the settler re-plan");
                check(!b.getNavigation().shouldRecomputePath(off), "a block changed six blocks beside the path does not");
                l.setBlock(on, Blocks.OAK_DOOR.defaultBlockState(), 3);
                check(!b.getNavigation().shouldRecomputePath(on), "a door on the path does not");
                l.setBlock(on, Blocks.AIR.defaultBlockState(), 3);
                l.setBlock(on.above(), Blocks.AIR.defaultBlockState(), 3);
            }
            b.getNavigation().stop();

            // ---- the sleeping town works at a tenth of its pace ----
            Settlement town = town(server);
            SettlerEntity farmer = resident(l, town, 43, Professions.FARMER, DESK.offset(2, 0, -6));
            SettlerEntity cook = resident(l, town, 44, Professions.COOK, DESK.offset(3, 0, -6));
            farmer.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.IRON_HOE));
            ids[2] = farmer.getUUID();
            ids[3] = cook.getUUID();
            town.stats.keySet().removeIf(k -> k.startsWith("prod."));
            SleepingWork.record(farmer, Items.WHEAT, 100);
            SleepingWork.record(cook, Items.BREAD, 30);
            SleepingWork.record(b, Items.OAK_LOG, 0);
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "time add 24000");   // the measured day is over
        });
        ctx.waitTicks(2);
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement town = town(server);
            List<Container> store = Storage.resolve(l, town.storagePositions());
            Storage.take(store, x -> x.is(Items.WHEAT), 100000);
            Storage.take(store, x -> x.is(Items.BREAD), 100000);
            Storage.take(store, x -> x.is(Items.OAK_LOG), 100000);
            int made = SleepingWork.produce(l, town, 5);
            int wheat = stock(l, town, Items.WHEAT), bread = stock(l, town, Items.BREAD);
            log("PERF sleep produce made=" + made + " wheat=" + wheat + " bread=" + bread + " logs=" + stock(l, town, Items.OAK_LOG));
            check(bread == 15 && wheat == 50 - 45, "5 slept days: 10% of the day's 100 wheat and 30 bread, the bread made from that wheat (got wheat "
                    + wheat + ", bread " + bread + ")");
            Storage.take(store, x -> x.is(Items.WHEAT), 100000);
            Storage.take(store, x -> x.is(Items.BREAD), 100000);
            SleepingWork.produce(l, town, 30);
            check(stock(l, town, Items.WHEAT) == 70 - 63 && stock(l, town, Items.BREAD) == 21,
                    "at most 7 days count (70 wheat, 21 bread from 63 of it; got wheat " + stock(l, town, Items.WHEAT) + ", bread " + stock(l, town, Items.BREAD) + ")");
            Storage.take(store, x -> x.is(Items.WHEAT), 100000);
            Storage.take(store, x -> x.is(Items.BREAD), 100000);
            Storage.insert(store, new ItemStack(Items.WHEAT, 4));
            town.stats.keySet().removeIf(k -> k.startsWith("prod.") && k.contains(".g."));
            String breadKey = town.stats.keySet().stream().filter(k -> k.endsWith(".c.minecraft:bread")).findFirst().orElse("prod.0.c.minecraft:bread");
            town.stats.put("prod." + breadKey.split("\\.")[1] + ".g.minecraft:stick", 1);   // a measured raw good that is not wheat (else the table stands in)
            SleepingWork.produce(l, town, 5);
            check(stock(l, town, Items.BREAD) == 1 && stock(l, town, Items.WHEAT) == 1, "the cook makes only what the warehouse has ingredients for (bread "
                    + stock(l, town, Items.BREAD) + ", wheat " + stock(l, town, Items.WHEAT) + ")");
            Storage.take(store, x -> x.is(Items.BREAD), 100000);
            Storage.take(store, x -> x.is(Items.WHEAT), 100000);
            town.stats.keySet().removeIf(k -> k.startsWith("prod."));
            SleepingWork.produce(l, town, 1);
            check(stock(l, town, Items.WHEAT) >= 9, "with no measured day the table stands in (a farmer with a hoe: 96 wheat a day -> 9+, got "
                    + stock(l, town, Items.WHEAT) + ")");
            Storage.take(store, x -> x.is(Items.WHEAT), 100000);

            // ---- commands ----
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "hearthholm limits pathSearchesPerTick 25");
            check(ServerConfig.pathSearchesPerTick == 25, "/hearthholm limits changes a limit live");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "hearthholm limits pathSearchesPerTick 30");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "hearthholm perf");
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "hearthholm perf " + town.displayName().getString());
            check(ServerConfig.pathSearchesPerTick == 30, "the limit is back");
            for (int i = 1; i < 4; i++) if (ids[i] != null && l.getEntity(ids[i]) != null) l.getEntity(ids[i]).discard();
            town.residents.removeIf(r -> Arrays.asList(ids).contains(r.uuid));
            l.setChunkForced(far[0].getX() >> 4, far[0].getZ() >> 4, false);
        });
        // ---- PERF4: far settlers are drawn without the small details ----
        int[] eid = new int[2];
        UUID[] vis = new UUID[2];
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement town = town(server);
            var pl = player(server);
            int i = 0;
            for (int dist : new int[]{4, 40}) {
                double x = pl.getX() + dist, z = pl.getZ();
                int y = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
                SettlerEntity e = resident(l, town, 45 + i, Professions.GUARD, BlockPos.containing(x, y, z));
                e.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                e.setNoAi(true);
                eid[i] = e.getId();
                vis[i++] = e.getUUID();
            }
        });
        ctx.waitTicks(40);
        boolean[] seen = new boolean[3];
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 2; i++) {
                var e = mc.level == null ? null : mc.level.getEntity(eid[i]);
                if (!(e instanceof SettlerEntity se)) continue;
                var r = mc.getEntityRenderDispatcher().getRenderer(se);
                var st = (net.minecraft.client.renderer.entity.state.HumanoidRenderState) ((net.minecraft.client.renderer.entity.EntityRenderer<SettlerEntity, ?>) r).createRenderState(se, 1f);
                seen[i] = !st.headEquipment.isEmpty();
                seen[2] = true;
            }
        });
        check(seen[2] && seen[0] && !seen[1], "a settler 4 blocks away wears its helmet, one 40 blocks away is drawn without it (near "
                + seen[0] + ", far " + seen[1] + ")");
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            for (UUID u : vis) if (u != null && l.getEntity(u) != null) l.getEntity(u).discard();
            town(server).residents.removeIf(r -> Arrays.asList(vis).contains(r.uuid));
        });
        log("PERF RESULT: fails=" + failures.size() + " " + failures);
        if (!failures.isEmpty()) throw new AssertionError(failures);
    }
}
