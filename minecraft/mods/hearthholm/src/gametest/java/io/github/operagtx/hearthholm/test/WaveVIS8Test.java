package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.client.ClientMusic;
import io.github.operagtx.hearthholm.client.ClientSeason;
import io.github.operagtx.hearthholm.client.particle.HearthParticles;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.TownMusic;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS8: daytime ambience in a settlement. A flower bed in spring brings butterflies, a tree canopy in autumn drops
 * leaves, both stay within their caps, nothing spawns at night or in rain; screenshots of both.
 */
final class WaveVIS8Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveVIS8Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("VIS8 FAIL: " + m);
        }
    }

    private static void season(ClientGameTestContext ctx, int ord) {
        ctx.runOnClient(mc -> ClientSeason.update(new Payloads.SeasonSync(ord, 2, 1, 7, true)));
    }

    private static int butterflies(ClientGameTestContext ctx) { return ctx.computeOnClient(mc -> HearthParticles.Butterfly.alive); }

    private static int leaves(ClientGameTestContext ctx) { return ctx.computeOnClient(mc -> HearthParticles.FallingLeaf.alive); }

    private static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("title @a clear");
        final BlockPos[] spot = new BlockPos[1];
        // a clear meadow in town: a flower bed to the north, a tree to the south
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos c = st.center;
            int x0 = c.getX() - 30, z0 = c.getZ() + 30;
            int gy = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0, z0);
            BlockState[] flowers = {Blocks.POPPY.defaultBlockState(), Blocks.DANDELION.defaultBlockState(), Blocks.CORNFLOWER.defaultBlockState(),
                    Blocks.OXEYE_DAISY.defaultBlockState(), Blocks.ALLIUM.defaultBlockState(), Blocks.AZURE_BLUET.defaultBlockState()};
            BlockState leaf = Blocks.OAK_LEAVES.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true);
            for (int dx = -14; dx <= 14; dx++) for (int dz = -14; dz <= 14; dz++) {
                for (int dy = 0; dy < 12; dy++) l.setBlock(new BlockPos(x0 + dx, gy + dy, z0 + dz), Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(new BlockPos(x0 + dx, gy - 1, z0 + dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
                if (dz <= -4 && dz >= -12 && Math.abs(dx) <= 4)
                    l.setBlock(new BlockPos(x0 + dx, gy, z0 + dz), flowers[Math.floorMod(dx * 7 + dz * 3, flowers.length)], 2);
                if (dz >= 3 && dz <= 13 && Math.abs(dx) <= 5) {   // a wide, flat canopy
                    int top = gy + 5 + ((dx + dz) % 3 == 0 ? 1 : 0);
                    for (int y = gy + 5; y <= top; y++) l.setBlock(new BlockPos(x0 + dx, y, z0 + dz), leaf, 2);
                }
            }
            for (int y = gy; y < gy + 5; y++) l.setBlock(new BlockPos(x0, y, z0 + 8), Blocks.OAK_LOG.defaultBlockState(), 2);
            spot[0] = new BlockPos(x0, gy, z0);
            player(s).teleportTo(l, x0 + 0.5, gy + 1.2, z0 + 0.5, java.util.Set.of(), 180f, 25f, false);
        });
        sp.getServer().runCommand("gamemode spectator @a");
        ctx.waitTicks(45);
        int mood = ctx.computeOnClient(mc -> ClientMusic.mood());
        check(mood == TownMusic.TOWN, "the meadow lies inside the town (mood TOWN, got " + mood + ")");

        // ---- spring morning: butterflies over the flower bed ----
        season(ctx, 0);
        ctx.waitTicks(200);
        int b = butterflies(ctx);
        log("VIS8 spring: butterflies=" + b + " leaves=" + leaves(ctx));
        check(b > 0 && b <= 14, "a spring morning brings butterflies over the flowers (1..14), got " + b);
        check(leaves(ctx) == 0, "no autumn leaves in spring, got " + leaves(ctx));
        sp.getServer().runOnServer(s -> player(s).teleportTo(s.overworld(), spot[0].getX() + 0.5, spot[0].getY() + 0.1, spot[0].getZ() - 2.5,
                java.util.Set.of(), 180f, 12f, false));   // closer, at flower height
        ctx.waitTicks(3);
        clean(ctx);
        ctx.getInput().lookAt(180f, 12f);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis8_butterflies");

        // ---- autumn: leaves fall from the canopy, no new butterflies ----
        season(ctx, 2);
        ctx.waitTicks(200);
        int lv = leaves(ctx), b2 = butterflies(ctx);
        log("VIS8 autumn: leaves=" + lv + " butterflies=" + b2);
        check(lv > 3 && lv <= 36, "autumn leaves fall from the canopy (4..36), got " + lv);
        check(b2 < b || b2 == 0, "no new butterflies in autumn (" + b + " -> " + b2 + ")");
        sp.getServer().runOnServer(s -> player(s).teleportTo(s.overworld(), spot[0].getX() + 0.5, spot[0].getY() + 1.2, spot[0].getZ() + 0.5,
                java.util.Set.of(), 0f, -8f, false));
        ctx.waitTicks(3);
        clean(ctx);
        ctx.getInput().lookAt(0f, -8f);
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis8_leaves");

        // ---- winter and rain: nothing spawns ----
        season(ctx, 3);
        ctx.waitTicks(400);   // everything spawned before dies out
        int bw = butterflies(ctx), lw = leaves(ctx);
        log("VIS8 winter: butterflies=" + bw + " leaves=" + lw);
        check(bw == 0 && lw == 0, "winter has neither butterflies nor falling leaves (" + bw + ", " + lw + ")");
        season(ctx, 0);
        sp.getServer().runCommand("weather rain");
        ctx.waitTicks(400);
        int br = butterflies(ctx);
        log("VIS8 rain: butterflies=" + br);
        check(br == 0, "rain keeps butterflies away, got " + br);
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("gamemode creative @a");
        log("VIS8 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("VIS8 failed: " + FAILS);
    }
}
