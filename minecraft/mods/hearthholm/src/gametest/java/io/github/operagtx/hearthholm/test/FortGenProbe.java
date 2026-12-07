package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.world.fort.FortData;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import io.github.operagtx.hearthholm.world.village.NeighbourState;
import io.github.operagtx.hearthholm.world.village.VillageData;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Natural generation (HH_FAST_FORTGEN): a planned ash fort and a planned neighbour village are really looked at when a
 * player stands at their spot - built there, or moved to the next spot / dropped when the ground does not fit. Before the
 * fix every planned site stayed "pending" forever (the build-interval check overflowed on Long.MIN_VALUE).
 */
final class FortGenProbe {
    private static final List<String> FAILS = new ArrayList<>();

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        sp.getServer().runOnServer(s -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),
                "gamemode spectator " + player(s).getScoreboardName()));
        probe(ctx, sp, "fort", s -> {
            FortData best = null;
            BlockPos at = player(s).blockPosition();
            for (FortData f : FortStorage.get(s).all())
                if (!f.isBuilt() && !f.isDropped() && (best == null || f.stake.distSqr(at) < best.stake.distSqr(at))) best = f;
            return best == null ? null : new Site(best.id, best.stake);
        }, (s, id) -> {
            FortData f = FortStorage.get(s).byId(id);
            return f == null ? "gone" : f.isBuilt() ? "built" : f.isDropped() ? "dropped" : f.attempts > 0 ? "moved:" + f.stake : null;
        });
        probe(ctx, sp, "village", s -> {
            VillageData best = null;
            BlockPos at = player(s).blockPosition();
            for (VillageData v : NeighbourState.get(s).all())
                if (!v.isBuilt() && !v.isDropped() && (best == null || v.stake.distSqr(at) < best.stake.distSqr(at))) best = v;
            return best == null ? null : new Site(best.id, best.stake);
        }, (s, id) -> {
            VillageData v = NeighbourState.get(s).byId(id);
            return v == null ? "gone" : v.isBuilt() ? "built" : v.isDropped() ? "dropped" : null;
        });
        sp.getServer().runOnServer(s -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(),
                "gamemode creative " + player(s).getScoreboardName()));
        log("FORTGEN RESULT: fails=" + FAILS.size() + " " + FAILS);
        if (!FAILS.isEmpty()) throw new AssertionError(FAILS);
    }

    private record Site(UUID id, BlockPos stake) {}

    private interface Outcome { String of(MinecraftServer s, UUID id); }

    private static void probe(ClientGameTestContext ctx, TestSingleplayerContext sp, String what,
                              Function<MinecraftServer, Site> pick, Outcome outcome) {
        Site[] site = new Site[1];
        sp.getServer().runOnServer(s -> {
            site[0] = pick.apply(s);
            log("FORTGEN " + what + " pending nearest=" + (site[0] == null ? "none" : site[0].stake()));
            if (site[0] != null) player(s).teleportTo(s.overworld(), site[0].stake().getX() + 0.5, 140, site[0].stake().getZ() + 0.5, Set.of(), 0f, 60f, false);
        });
        if (site[0] == null) { FAILS.add(what + ": no planned site at all"); return; }
        String[] got = new String[1];
        BlockPos[] stake = {site[0].stake()};
        for (int i = 0; i < 30 && got[0] == null; i++) {
            ctx.waitTicks(40);
            sp.getServer().runOnServer(s -> {
                got[0] = outcome.of(s, site[0].id());
                // a village may move to its next spot without a counter: compare the stake
                if (got[0] == null && what.equals("village") && NeighbourState.get(s).byId(site[0].id()) instanceof VillageData v
                        && !v.stake.equals(stake[0])) got[0] = "moved:" + v.stake;
            });
        }
        log("FORTGEN " + what + " outcome=" + got[0]);
        if (got[0] == null) FAILS.add(what + ": the planned site was never looked at (still pending at " + stake[0] + ")");
        // moved to its next spot: follow it once more - it should be built there (or move again / be dropped)
        if (got[0] != null && got[0].startsWith("moved:") && what.equals("fort")) {
            got[0] = null;
            sp.getServer().runOnServer(s -> {
                FortData f = FortStorage.get(s).byId(site[0].id());
                if (f != null) {
                    stake[0] = f.stake;
                    player(s).teleportTo(s.overworld(), f.stake.getX() + 0.5, 140, f.stake.getZ() + 0.5, Set.of(), 0f, 60f, false);
                }
            });
            for (int i = 0; i < 30 && got[0] == null; i++) {
                ctx.waitTicks(40);
                sp.getServer().runOnServer(s -> {
                    FortData f = FortStorage.get(s).byId(site[0].id());
                    got[0] = f == null ? "gone" : f.isBuilt() ? "built" : f.isDropped() ? "dropped" : !f.stake.equals(stake[0]) ? "moved again:" + f.stake : null;
                });
            }
            log("FORTGEN fort second spot " + stake[0] + " outcome=" + got[0]);
            if (got[0] == null) FAILS.add("fort: its second spot was never looked at");
        }
    }
}
