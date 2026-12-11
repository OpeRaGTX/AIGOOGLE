package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.crafting.Workshop;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS1: work poses. Three settlers at a smith anvil, a cook stove and a loom station get the work pose of their
 * station (synced to the client), the arms animate (two shots half a hammer blow apart), and the pose clears.
 */
final class WaveVIS1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveVIS1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("VIS1 FAIL: " + m);
        }
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        final BlockPos a = O.offset(-12, 0, -6);
        final Workshop[] kinds = {Workshop.SMITHY, Workshop.KITCHEN, Workshop.WEAVING};
        final Block[] stations = {ModBlocks.SMITH_ANVIL, ModBlocks.COOK_STOVE, ModBlocks.LOOM_STATION};
        final int[] ids = new int[3];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            for (int x = -4; x <= 4; x++)
                for (int z = -2; z <= 8; z++) {
                    l.setBlock(a.offset(x, -1, z), Blocks.STONE.defaultBlockState(), 3);
                    for (int y = 0; y < 4; y++) l.setBlock(a.offset(x, y, z), Blocks.AIR.defaultBlockState(), 3);
                }
            for (int i = 0; i < 3; i++) {
                int x = -2 + i * 2;
                l.setBlock(a.offset(x, 0, 3), stations[i].defaultBlockState(), 3);
                SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
                e.setup(SettlerProfile.random(l.getRandom()), null);
                e.snapTo(a.getX() + x + 0.5, a.getY(), a.getZ() + 4.5, 180f, 0f);
                e.setYHeadRot(180f);
                e.setYBodyRot(180f);
                e.setNoAi(true);
                l.addFreshEntity(e);
                e.setWorkPose(kinds[i]);
                ids[i] = e.getId();
            }
            player(s).teleportTo(l, a.getX() + 0.5, a.getY(), a.getZ() + 1.4, java.util.Set.of(), 0f, 12f, false);
        });
        ctx.runOnClient(mc -> {
            mc.setScreenAndShow(null);
            mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.toastManager().clear();
        });
        ctx.getInput().lookAt(0f, 12f);
        ctx.waitTicks(20);
        boolean synced = ctx.computeOnClient(mc -> {
            for (int i = 0; i < 3; i++)
                if (!(mc.level.getEntity(ids[i]) instanceof SettlerEntity e) || e.workPose() != kinds[i]) return false;
            return true;
        });
        check(synced, "each settler's work pose reaches the client");
        sp.getServer().runCommand("title @a clear");
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_vis1_work_a");
        ctx.waitTicks(5);
        ctx.takeScreenshot("hh_vis1_work_b");
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) instanceof SettlerEntity e) e.setWorkPose(null);
        });
        ctx.waitTicks(3);
        boolean cleared = ctx.computeOnClient(mc -> {
            for (int id : ids) if (mc.level.getEntity(id) instanceof SettlerEntity e && e.workPose() != null) return false;
            return true;
        });
        check(cleared, "the work pose clears on the client");
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) instanceof SettlerEntity e) e.discard();
        });
        log("VIS1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
    }
}
