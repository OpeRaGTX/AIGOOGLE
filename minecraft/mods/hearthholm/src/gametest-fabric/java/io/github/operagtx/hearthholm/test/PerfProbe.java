package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.log;

/**
 * Diagnostics (HH_PERF=&lt;save folder&gt;): opens a COPY of a real save, wakes every town (no dormancy, as when both
 * owners play), stands the player between the two biggest towns, counts entities and records 60 s of server tick
 * times and a JFR profile (build/perf.jfr). The original save is only read.
 */
final class PerfProbe {
    private PerfProbe() {}

    static void run(ClientGameTestContext ctx, String saveName) throws Exception {
        Path src = Path.of(System.getenv("APPDATA"), ".minecraft", "saves", saveName);
        Path gameDir = ctx.computeOnClient(mc -> mc.gameDirectory.toPath());
        Path dst = gameDir.resolve("saves").resolve("HH_PERF_COPY");
        copy(src, dst);
        log("PERF copied " + src + " -> " + dst);
        ctx.runOnClient(mc -> mc.createWorldOpenFlows().openWorld("HH_PERF_COPY", () -> {}));
        ctx.waitFor(mc -> mc.level != null && mc.player != null && mc.getSingleplayerServer() != null, 20 * 120);
        MinecraftServer srv = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        Balance.DORMANT_TOWNS = 0;   // both owners online in the real game
        // the test drives the server in lockstep: it is paused while the test code runs, so server work is done from the client thread
        ctx.runOnClient(mc -> {
            ServerLevel l = srv.overworld();
            List<Settlement> towns = new ArrayList<>(SettlementManager.get(srv).all());
            towns.sort(Comparator.comparingInt((Settlement s) -> -s.residents.size()));
            for (Settlement s : towns) log("PERF town " + s.displayName().getString() + " owner=" + s.ownerName + " residents=" + s.residents.size()
                    + " radius=" + s.radius() + " center=" + s.center.toShortString());
            ServerPlayer p = srv.getPlayerList().getPlayers().getFirst();
            p.setGameMode(GameType.SPECTATOR);
            if (!towns.isEmpty()) {
                Settlement a = towns.get(0), b = towns.size() > 1 ? towns.get(1) : a;
                double x = (a.center.getX() + b.center.getX()) / 2.0, z = (a.center.getZ() + b.center.getZ()) / 2.0;
                p.teleportTo(l, x, Math.max(a.center.getY(), b.center.getY()) + 20, z, java.util.Set.of(), 0f, 30f, false);
            }
        });
        ctx.waitTicks(20 * 40);   // chunks load, settlers wake up
        census(ctx, srv, "warm");
        jdk.jfr.Recording rec = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
        rec.start();
        List<Long> mspt = new ArrayList<>();
        long maxNs = 0;
        for (int sec = 0; sec < 60; sec++) {
            ctx.waitTicks(20);
            long avg = srv.getAverageTickTimeNanos();
            mspt.add(avg);
            for (long t : srv.getTickTimesNanos()) maxNs = Math.max(maxNs, t);
            if (sec % 10 == 9) {
                Runtime rt = Runtime.getRuntime();
                log("PERF t=" + (sec + 1) + "s avg mspt=" + String.format("%.1f", avg / 1e6) + " max=" + String.format("%.1f", maxNs / 1e6)
                        + " heap used=" + (rt.totalMemory() - rt.freeMemory()) / 1048576 + "MB max=" + rt.maxMemory() / 1048576 + "MB");
            }
        }
        rec.stop();
        Path jfr = Path.of(System.getProperty("user.dir")).resolve("perf.jfr");
        rec.dump(jfr);
        rec.close();
        double mean = mspt.stream().mapToLong(Long::longValue).average().orElse(0) / 1e6;
        log("PERF RESULT mean mspt=" + String.format("%.1f", mean) + " worst tick=" + String.format("%.1f", maxNs / 1e6) + " land refills=" + io.github.operagtx.hearthholm.settlement.Land.refills + " jfr=" + jfr);
        census(ctx, srv, "end");
        ctx.runOnClient(Minecraft::disconnectWithSavingScreen);
        ctx.waitFor(mc -> mc.level == null, 20 * 60);
    }

    private static void census(ClientGameTestContext ctx, MinecraftServer srv, String tag) {
        ctx.runOnClient(mc -> {
            Map<String, Integer> byType = new HashMap<>();
            int total = 0;
            for (ServerLevel l : srv.getAllLevels()) {
                for (Entity e : l.getAllEntities()) {
                    byType.merge(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString(), 1, Integer::sum);
                    total++;
                }
            }
            StringBuilder sb = new StringBuilder("PERF census " + tag + " total=" + total + ":");
            byType.entrySet().stream().sorted((x, y) -> y.getValue() - x.getValue()).limit(20)
                    .forEach(en -> sb.append(' ').append(en.getKey()).append('=').append(en.getValue()));
            int chunks = 0;
            for (ServerLevel l : srv.getAllLevels()) chunks += l.getChunkSource().getLoadedChunksCount();
            sb.append(" | loaded chunks=").append(chunks);
            log(sb.toString());
        });
    }

    private static void copy(Path src, Path dst) throws IOException {
        if (Files.exists(dst)) {
            try (Stream<Path> w = Files.walk(dst)) {
                w.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        try (Stream<Path> w = Files.walk(src)) {
            for (Path p : (Iterable<Path>) w::iterator) {
                if (p.getFileName().toString().equals("session.lock")) continue;
                Path t = dst.resolve(src.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }
}
