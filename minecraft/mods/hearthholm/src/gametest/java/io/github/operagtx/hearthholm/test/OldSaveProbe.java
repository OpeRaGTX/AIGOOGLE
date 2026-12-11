package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Save compatibility (HH_OLDSAVE=&lt;world folder&gt;): opens a COPY of a world saved by another build (the Fabric one),
 * logs its towns and the mod's entities, takes a screenshot, saves and closes it. The original folder is only read.
 */
final class OldSaveProbe {
    private OldSaveProbe() {}

    static void run(ClientGameTestContext ctx, String folder) throws IOException {
        Path src = Path.of(folder);
        Path dst = ctx.computeOnClient(mc -> mc.gameDirectory.toPath()).resolve("saves").resolve("HH_OLD_COPY");
        copy(src, dst);
        log("OLDSAVE copied " + src + " -> " + dst);
        ctx.runOnClient(mc -> mc.createWorldOpenFlows().openWorld("HH_OLD_COPY", () -> {}));
        ctx.waitFor(mc -> mc.level != null && mc.player != null && mc.getSingleplayerServer() != null, 20 * 120);
        MinecraftServer srv = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        ctx.waitTicks(100);
        ctx.runOnClient(mc -> {
            var towns = SettlementManager.get(srv).all();
            log("OLDSAVE towns=" + towns.size());
            for (Settlement s : towns) log("OLDSAVE town " + s.displayName().getString() + " owner=" + s.ownerName + " residents=" + s.residents.size()
                    + " radius=" + s.radius() + " center=" + s.center.toShortString());
            Map<String, Integer> mine = new TreeMap<>();
            for (ServerLevel l : srv.getAllLevels())
                for (Entity e : l.getAllEntities()) {
                    var id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
                    if (id.getNamespace().equals("hearthholm")) mine.merge(id.getPath(), 1, Integer::sum);
                }
            log("OLDSAVE hearthholm entities " + mine);
        });
        ctx.takeScreenshot("hh_oldsave");
        ctx.runOnClient(Minecraft::disconnectWithSavingScreen);
        ctx.waitFor(mc -> mc.level == null, 20 * 60);
        log("OLDSAVE saved and closed");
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

    private static void log(String s) {
        HearthholmClientTest.log(s);
    }
}
