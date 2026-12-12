package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.registry.ModParticles;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS10 (HH_FAST_VIS10=1): a showcase of the redrawn furniture, racks, stakes and markers in rows on a meadow, and the
 * redrawn particles (embers, sparks, dust). Checks that every showcased block exists; screenshots for the eye.
 */
final class WaveVIS10Test {
    private static final List<String> FAILS = new ArrayList<>();
    static final String[][] ROWS = {
            {"round_table", "long_table", "chair", "stool", "bench", "counter", "wall_shelf", "barrel_rack", "crate", "flower_box"},
            {"weapon_rack", "boundary_stake", "patrol_post", "signpost", "town_hall_desk", "herbalist_table", "research_table", "expedition_table", "notice_board", "market_stall"},
            {"candlestick", "settlement_banner", "bulletin_board", "order_board", "alarm_bell", "lamp_post", "tavern_keg", "costume_trunk", "tailor_table", "firewood_pile"},
    };
    private WaveVIS10Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) { FAILS.add(m); log("VIS10 FAIL: " + m); }
    }

    private static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
    }

    private static void view(ClientGameTestContext ctx, TestSingleplayerContext sp, double x, double y, double z, float yaw, float pitch, String shot) {
        sp.getServer().runOnServer(s -> player(s).teleportTo(s.overworld(), x, y, z, Set.of(), yaw, pitch, false));
        ctx.waitTicks(8);
        sp.getConnection().waitForChunksRender();
        clean(ctx);
        ctx.getInput().lookAt(yaw, pitch);
        ctx.waitTicks(3);
        ctx.takeScreenshot(shot);
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 6000");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("gamerule doDaylightCycle false");
        final BlockPos[] spot = new BlockPos[1];
        final int[] missing = {0};
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            BlockPos c = town(s).center;
            int x0 = c.getX() - 160, z0 = c.getZ() - 160;   // outside the town: no title, no ambience, no ghosts
            for (int cx = (x0 - 8) >> 4; cx <= (x0 + 32) >> 4; cx++) for (int cz = (z0 - 40) >> 4; cz <= (z0 + 16) >> 4 && true; cz++) {
                l.setChunkForced(cx, cz, true);
                l.getChunk(cx, cz);
            }
            int gy = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0, z0);
            for (int dx = -4; dx <= 26; dx++) for (int dz = -34; dz <= 10; dz++) {
                for (int dy = 0; dy < 8; dy++) l.setBlock(new BlockPos(x0 + dx, gy + dy, z0 + dz), Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(new BlockPos(x0 + dx, gy - 1, z0 + dz), Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            }
            for (int r = 0; r < ROWS.length; r++) for (int i = 0; i < ROWS[r].length; i++) {
                Block b = BuiltInRegistries.BLOCK.getValue(Hearthholm.id(ROWS[r][i]));
                if (b == null || b == Blocks.AIR) { missing[0]++; log("VIS10 missing block " + ROWS[r][i]); continue; }
                BlockState st = b.defaultBlockState();
                if (st.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) st = st.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
                l.setBlock(new BlockPos(x0 + i * 2, gy, z0 - r * 5), st, 3);
            }
            spot[0] = new BlockPos(x0, gy, z0);
        });
        check(missing[0] == 0, "every showcased block exists (missing " + missing[0] + ")");
        sp.getServer().runCommand("gamemode spectator @a");
        BlockPos o = spot[0];
        String[] names = {"furniture", "racks", "street"};
        int fov = ctx.computeOnClient(mc -> mc.options.fov().get());
        ctx.runOnClient(mc -> mc.options.fov().set(50));   // a narrower lens: the things fill the frame
        for (int r = 0; r < ROWS.length; r++) for (int h = 0; h < 3; h++)
            view(ctx, sp, o.getX() + 3.0 + h * 6.8, o.getY() + 2.0, o.getZ() - r * 5 + 4.0, 180f, 26f, "hh_vis10_" + names[r] + "_" + "abc".charAt(h));
        ctx.runOnClient(mc -> mc.options.fov().set(fov));

        // ---- particles: embers, sparks and dust, shot right after they appear ----
        ctx.runOnClient(mc -> mc.options.fov().set(45));
        double px = o.getX() + 20.5, py = o.getY() + 1.2, pz = o.getZ() + 4.5;
        sp.getServer().runOnServer(s -> player(s).teleportTo(s.overworld(), px, py - 0.4, pz + 3.2, Set.of(), 180f, 4f, false));
        ctx.waitTicks(8);
        sp.getConnection().waitForChunksRender();
        clean(ctx);
        ctx.getInput().lookAt(180f, 4f);
        for (int burst = 0; burst < 3; burst++) {
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                SimpleParticleType[] types = {ModParticles.ASH_EMBER, ModParticles.HEARTH_SPARK, ModParticles.BUILD_DUST};
                for (int k = 0; k < types.length; k++) l.sendParticles(types[k], px + (k - 1) * 1.1, py, pz, 10, 0.25, 0.3, 0.25, 0.01);
            });
            ctx.waitTicks(3);
        }
        ctx.takeScreenshot("hh_vis10_particles");
        ctx.runOnClient(mc -> mc.options.fov().set(fov));

        // ---- the redrawn items in the hotbar ----
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runOnServer(s -> {
            var inv = player(s).getInventory();
            String[] items = {"apple_pie", "berry_pie", "meat_pie", "fish_pie", "honey_bun", "rye_loaf", "cheese_wedge", "cloth", "lute"};
            for (int i = 0; i < items.length; i++) {
                var it = BuiltInRegistries.ITEM.getValue(Hearthholm.id(items[i]));
                check(it != net.minecraft.world.item.Items.AIR, "the item " + items[i] + " exists");
                inv.setItem(i, new net.minecraft.world.item.ItemStack(it));
            }
        });
        view(ctx, sp, o.getX() + 9.5, o.getY() + 1.6, o.getZ() + 6.0, 180f, 10f, "hh_vis10_items");

        sp.getServer().runCommand("gamerule doDaylightCycle true");
        sp.getServer().runCommand("gamemode creative @a");
        log("VIS10 RESULT: fails=" + FAILS.size() + " " + FAILS);
        if (!FAILS.isEmpty()) throw new AssertionError("VIS10 failed: " + FAILS);
    }
}
