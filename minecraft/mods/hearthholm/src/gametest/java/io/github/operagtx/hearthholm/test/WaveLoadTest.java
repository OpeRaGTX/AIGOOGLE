package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Load test (HH_FAST_LOAD=1): the server's tick time with many working settlements, as on a multiplayer server where
 * every owner is online. Each extra town is the full test town (hall, warehouse, workshops, field, mine, forest,
 * construction stake) founded by its own fake owner, 12 residents with jobs, its chunks force-loaded (an owner standing
 * there). Phases: baseline, 4 towns, 8 towns (with a JFR profile, build/../run load.jfr), 8 towns with dormancy on.
 * Prints mean / p95 / worst tick per phase; fails only if the server crashes or settlers vanish. Town count: HH_LOAD_TOWNS.
 */
final class WaveLoadTest {
    private static final Profession[] JOBS = {Professions.MINER, Professions.FARMER, Professions.LUMBERJACK, Professions.LUMBERJACK,
            Professions.BUILDER, Professions.CARPENTER, Professions.COOK, Professions.HAULER, Professions.HAULER,
            Professions.GUARD, Professions.GUARD, Professions.UNEMPLOYED};
    private static final List<UUID> TOWNS = new ArrayList<>();
    /** Residents per load town (HH_LOAD_RES, default 12): jobs cycle through {@link #JOBS}. */
    private static final int RES = Integer.parseInt(System.getenv().getOrDefault("HH_LOAD_RES", "12"));

    private WaveLoadTest() {}

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        try { runImpl(ctx, sp); } catch (AssertionError e) { throw e; } catch (Exception e) { throw new AssertionError("LOAD error: " + e, e); }
    }

    private static void runImpl(ClientGameTestContext ctx, TestSingleplayerContext sp) throws Exception {
        int total = Integer.parseInt(System.getenv().getOrDefault("HH_LOAD_TOWNS", "8"));
        int half = Math.max(1, total / 2);
        Balance.DORMANT_TOWNS = 0;   // every owner online: the worst case
        sp.getServer().runCommand("gamemode spectator @a");
        log("LOAD cores=" + Runtime.getRuntime().availableProcessors() + " heapMax=" + Runtime.getRuntime().maxMemory() / 1048576 + "MB");
        ctx.waitTicks(100);
        measure(ctx, sp, "baseline (1 empty town)", 30, null);

        sp.getServer().runOnServer(s -> { for (int k = 0; k < half; k++) addTown(s, k, total); });
        ctx.waitTicks(20 * 40);
        measure(ctx, sp, half + " towns", 60, null);

        sp.getServer().runOnServer(s -> { for (int k = half; k < total; k++) addTown(s, k, total); });
        ctx.waitTicks(20 * 40);
        measure(ctx, sp, total + " towns", 90, Path.of(System.getProperty("user.dir")).resolve("load.jfr"));

        Balance.DORMANT_TOWNS = 1;   // owners offline: their towns may sleep
        ctx.waitTicks(20 * 15);
        measure(ctx, sp, total + " towns, dormancy on", 30, null);
        Balance.DORMANT_TOWNS = 1;

        int alive = sp.getServer().computeOnServer(s -> settlersOf(s).size());
        int want = total * RES;
        log("LOAD settlers alive=" + alive + " of " + want);
        sp.getServer().runCommand("gamemode creative @a");
        if (alive < want * 0.8) throw new AssertionError("LOAD: settlers vanished (" + alive + "/" + want + ")");
        log("LOAD RESULT: PASS");
    }

    /** Town k of n on a ring 300 blocks around the test town, founded by its own fake owner, with HH_LOAD_RES (12) working residents. */
    private static void addTown(MinecraftServer s, int k, int n) {
        ServerLevel l = s.overworld();
        BlockPos o0 = O, desk0 = DESK, mine0 = MINE, farm0 = FARM, stake0 = STAKE, forest0 = FOREST, bench0 = BENCH, stove0 = STOVE, board0 = BOARD;
        try {
            double a = 2 * Math.PI * k / n;
            int x = o0.getX() + (int) Math.round(Math.cos(a) * 300), z = o0.getZ() + (int) Math.round(Math.sin(a) * 300);
            int cx = x >> 4, cz = z >> 4;
            for (int dx = -4; dx <= 5; dx++) for (int dz = -4; dz <= 6; dz++) l.setChunkForced(cx + dx, cz + dz, true);
            BlockPos origin = new BlockPos(x, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
            FakePlayer owner = FakePlayerFactory.get(l, new GameProfile(UUID.nameUUIDFromBytes(("load-owner-" + k).getBytes()), "LoadOwner" + k));
            owner.setPos(origin.getX(), origin.getY(), origin.getZ());
            buildAt(l, owner, origin);
            if (!(l.getBlockEntity(DESK) instanceof TownHallDeskBlockEntity desk) || desk.settlementId() == null) {
                log("LOAD town " + k + " was not founded at " + origin);
                return;
            }
            Settlement st = SettlementManager.get(s).byId(desk.settlementId());
            TOWNS.add(st.id);
            for (int i = 0; i < RES; i++) resident(l, st, 20 + (k * RES + i) % 40, JOBS[i % JOBS.length], DESK.offset(i % 4 - 2, 0, -2 - (i % 12) / 4 - (i / 12) * 4));
            st.rescan(l);
            log("LOAD town " + k + " founded at " + origin.toShortString() + " residents=" + st.residents.size() + " buildings=" + st.buildings.size() + " sites=" + st.sites.size());
        } finally {
            O = o0; DESK = desk0; MINE = mine0; FARM = farm0; STAKE = stake0; FOREST = forest0; BENCH = bench0; STOVE = stove0; BOARD = board0;
        }
    }

    private static void resident(ServerLevel l, Settlement st, int nameIdx, Profession prof, BlockPos pos) {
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
    }

    private static List<SettlerEntity> settlersOf(MinecraftServer s) {
        List<SettlerEntity> out = new ArrayList<>();
        for (Entity e : s.overworld().getAllEntities()) if (e instanceof SettlerEntity se && TOWNS.contains(se.settlementId())) out.add(se);
        return out;
    }

    /** Samples every tick time for {@code seconds} (the server keeps the last 100), then prints mean, p95, worst, entities, chunks, heap. */
    private static void measure(ClientGameTestContext ctx, TestSingleplayerContext sp, String phase, int seconds, Path jfr) throws Exception {
        jdk.jfr.Recording rec = null;
        if (jfr != null) {
            rec = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
            rec.start();
        }
        List<Long> ticks = new ArrayList<>();
        for (int i = 0; i < seconds / 5; i++) {
            ctx.waitTicks(100);
            long[] t = sp.getServer().computeOnServer(MinecraftServer::getTickTimesNanos).clone();
            for (long v : t) if (v > 0) ticks.add(v);
        }
        if (rec != null) {
            rec.stop();
            rec.dump(jfr);
            rec.close();
        }
        long[] arr = ticks.stream().mapToLong(Long::longValue).sorted().toArray();
        double mean = Arrays.stream(arr).average().orElse(0) / 1e6;
        double p95 = arr.length == 0 ? 0 : arr[Math.min(arr.length - 1, (int) (arr.length * 0.95))] / 1e6;
        double worst = arr.length == 0 ? 0 : arr[arr.length - 1] / 1e6;
        String census = sp.getServer().computeOnServer(s -> {
            Map<String, Integer> byType = new HashMap<>();
            int all = 0;
            for (Entity e : s.overworld().getAllEntities()) { byType.merge(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath(), 1, Integer::sum); all++; }
            StringBuilder sb = new StringBuilder("entities=" + all + " (");
            byType.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(6).forEach(en -> sb.append(en.getKey()).append('=').append(en.getValue()).append(' '));
            sb.append(") chunks=").append(s.overworld().getChunkSource().getLoadedChunksCount()).append(" towns=").append(SettlementManager.get(s).all().size());
            // PERF1: path budget figures of the last 10-second window, and goods the load towns hold (output must not fall)
            var g = io.github.operagtx.hearthholm.perf.PathStats.global();
            sb.append(String.format(java.util.Locale.ROOT, " settlerMs=%.2f paths/s=%.1f failed=%d cached=%d waits=%d meanWait=%.1f",
                    g.msPerTick(), g.searchesPerSec(), g.failed, g.cached, g.waits, g.meanWait()));
            int goods = 0;
            for (UUID id : TOWNS) {
                Settlement st = SettlementManager.get(s).byId(id);
                if (st == null) continue;
                goods += io.github.operagtx.hearthholm.settlement.Storage.count(io.github.operagtx.hearthholm.settlement.Storage.resolve(s.overworld(), st.storagePositions()), it -> true);
            }
            sb.append(" goods=").append(goods);
            return sb.toString();
        });
        Runtime rt = Runtime.getRuntime();
        log(String.format("LOAD phase [%s] ticks=%d mean=%.2fms p95=%.2fms worst=%.2fms %s heap=%dMB%s", phase, arr.length, mean, p95, worst, census,
                (rt.totalMemory() - rt.freeMemory()) / 1048576, jfr != null ? " jfr=" + jfr : ""));
    }
}
