package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.Set;

/**
 * Wave G2 art check (orchestrator, HH_FAST_G2ART): places the three fort layouts instantly next to each other and takes
 * screenshots from above and at the gates. Not a gameplay test; the G2 code wave has its own HH_FAST_G2.
 */
public final class G2ArtPreview {
    private G2ArtPreview() {}

    static void place(ServerLevel sl, Blueprint bp, BlockPos stake) {
        var ops = bp.ops(stake, Direction.SOUTH);
        for (var op : ops) if (op.clear()) sl.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2);
        for (var op : ops) {
            if (op.clear()) continue;
            sl.setBlock(op.pos(), op.state(), 2);
            if (op.companionPos() != null) sl.setBlock(op.companionPos(), op.companionState(), 2);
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

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        run(ctx, sp, false);
    }

    /** {@code villages}: the G3 neighbour village layouts instead of the forts (HH_FAST_G3ART). */
    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp, boolean villages) {
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("time set 5000");
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        ctx.getInput().pressKey(o -> o.keyToggleGui);
        String[] names = villages ? new String[]{"village_forest", "village_fishing", "village_mining"} : new String[]{"ash_camp", "ash_fort", "ash_warcamp"};
        int[] offX = villages ? new int[]{0, 60, 120} : new int[]{0, 40, 95};
        int[] sizes = villages ? new int[]{41, 41, 41} : new int[]{13, 27, 35};
        BlockPos base = HearthholmClientTest.O.offset(60, 0, 60);
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            sp.getServer().runOnServer(s -> {
                Blueprint bp = villages ? BlueprintLibrary.village(names[k]) : BlueprintLibrary.fort(names[k]);
                if (bp == null) { HearthholmClientTest.log("G2ART missing " + names[k]); return; }
                place(s.overworld(), bp, base.offset(offX[k], 0, 0));
                HearthholmClientTest.log("G2ART placed " + names[k] + " " + bp.width() + "x" + bp.depth());
            });
        }
        for (int i = 0; i < names.length; i++) {
            final int k = i;
            int w = sizes[k];
            double cx = base.getX() + offX[k] + 0.5, cz = base.getZ() + 2 + w / 2.0;
            sp.getServer().runOnServer(s -> look(s.getPlayerList().getPlayers().get(0), cx - w * 0.1, base.getY() + 6 + w * 0.55, cz - w * 0.95 - 4,
                    cx, base.getY() + 1, cz));
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(30);
            ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
            ctx.takeScreenshot((villages ? "hh_g3art_" : "hh_g2art_") + names[k] + "_air");
            sp.getServer().runOnServer(s -> look(s.getPlayerList().getPlayers().get(0), cx + 2, base.getY() + 1.2, cz - w / 2.0 - 6,
                    cx, base.getY() + 3, cz));
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(20);
            ctx.takeScreenshot((villages ? "hh_g3art_" : "hh_g2art_") + names[k] + "_gate");
            sp.getServer().runOnServer(s -> look(s.getPlayerList().getPlayers().get(0), cx - w / 2.0 + 5, base.getY() + 1.5, cz + w / 2.0 - 5,
                    cx, base.getY() + 1.5, cz));
            sp.getConnection().waitForChunksRender();
            ctx.waitTicks(20);
            ctx.takeScreenshot((villages ? "hh_g3art_" : "hh_g2art_") + names[k] + "_inside");
        }
        ctx.getInput().pressKey(o -> o.keyToggleGui);
    }
}
