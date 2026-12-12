package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.CarryLoad;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlerProfile;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * VIS7: a settler walking with a full bag carries the main goods item in both arms. Rules (goods only, from eight
 * items on, the most plentiful one), the synced load on the client while walking, the load gone after stopping,
 * and a screenshot of three carriers walking toward the camera.
 */
final class WaveVIS7Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveVIS7Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("VIS7 FAIL: " + m);
        }
    }

    private static SettlerEntity resident(ServerLevel l, Settlement st, int nameIdx, Profession prof, BlockPos pos, boolean ai) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180f, 0f);
        e.setNoAi(!ai);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
        return e;
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 1000");
        sp.getServer().runCommand("weather clear");
        final List<Integer> ids = new ArrayList<>();
        final BlockPos[] yard = new BlockPos[1];
        // ---- the rules, on a still settler ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos c = st.center;
            BlockPos p = new BlockPos(c.getX() - 40, l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getX() - 40, c.getZ() + 40), c.getZ() + 40);
            SettlerEntity t = resident(l, st, 30, Professions.LUMBERJACK, p, false);
            var inv = t.inventory();
            inv.clearContent();
            inv.addItem(new ItemStack(Items.IRON_AXE));
            inv.addItem(new ItemStack(Items.LEATHER_CHESTPLATE));
            inv.addItem(new ItemStack(Items.STONE_SWORD));
            check(CarryLoad.pick(t).isEmpty(), "tools, armour and weapons are no load");
            inv.addItem(new ItemStack(Items.OAK_LOG, 5));
            check(CarryLoad.pick(t).isEmpty(), "five logs fit in a pocket (no load below " + CarryLoad.MIN_GOODS + ")");
            inv.addItem(new ItemStack(Items.WHEAT, 12));
            inv.addItem(new ItemStack(Items.OAK_LOG, 3));
            ItemStack load = CarryLoad.pick(t);
            check(load.is(Items.WHEAT), "the most plentiful goods item is the load (got " + load + ")");
            t.discard();
        });
        // ---- three carriers walking toward the camera, one empty-handed walker ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement st = town(s);
            BlockPos c = st.center;
            int x0 = c.getX() - 60, z0 = c.getZ() - 30;
            int gy = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x0, z0);
            for (int dx = -6; dx <= 6; dx++) for (int dz = -2; dz <= 30; dz++) {   // a clear lane
                for (int dy = 0; dy < 4; dy++) l.setBlock(new BlockPos(x0 + dx, gy + dy, z0 + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(new BlockPos(x0 + dx, gy - 1, z0 + dz), (dx == 0 || Math.abs(dx) == 3 ? net.minecraft.world.level.block.Blocks.DIRT_PATH : net.minecraft.world.level.block.Blocks.GRASS_BLOCK).defaultBlockState(), 2);
            }
            yard[0] = new BlockPos(x0, gy, z0);
            ItemStack[] goods = {new ItemStack(Items.OAK_LOG, 32), new ItemStack(Items.COBBLESTONE, 40), new ItemStack(Items.WHEAT, 24), ItemStack.EMPTY};
            Profession[] profs = {Professions.LUMBERJACK, Professions.MINER, Professions.FARMER, Professions.UNEMPLOYED};
            int[] lane = {-3, 0, 3, 5};
            for (int i = 0; i < 4; i++) {
                SettlerEntity e = resident(l, st, 31 + i, profs[i], new BlockPos(x0 + lane[i], gy, z0 + 8 + (i == 1 ? 0 : 2)), true);
                e.inventory().clearContent();
                if (!goods[i].isEmpty()) e.inventory().addItem(goods[i].copy());
                ids.add(e.getId());
            }
            // the camera stands at the far end of the lane, looking back up it
            player(s).teleportTo(l, x0 + 0.5, gy, z0 + 26.5, java.util.Set.of(), 180f, 12f, false);
        });
        sp.getServer().runCommand("gamemode spectator @a");
        sp.getServer().runCommand("title @a clear");
        // keep them walking south toward the camera
        final int[] carryingSeen = {0};
        boolean shot = false;
        for (int i = 0; i < 40; i++) {
            final int tick = i;
            sp.getServer().runOnServer(s -> {
                ServerLevel l = s.overworld();
                for (int k = 0; k < ids.size(); k++) {
                    if (!(l.getEntity(ids.get(k)) instanceof SettlerEntity e)) continue;
                    int lane = k == 0 ? -3 : k == 1 ? 0 : k == 2 ? 3 : 5;
                    if (tick % 3 == 0 || e.getNavigation().isDone()) e.getNavigation().moveTo(yard[0].getX() + lane + 0.5, yard[0].getY(), yard[0].getZ() + 24.5, 0.5);
                }
            });
            ctx.waitTicks(3);
            double near = ctx.computeOnClient(mc -> {   // the closest carrier's distance to the camera
                double best = 99;
                for (int k = 0; k < 3; k++) if (mc.level.getEntity(ids.get(k)) instanceof SettlerEntity e) best = Math.min(best, e.distanceTo(mc.player));
                return best;
            });
            if (!shot && (near < 5.0 || i == 38)) {
                shot = true;
                int n = ctx.computeOnClient(mc -> {
                    int c = 0;
                    for (int k = 0; k < 3; k++) if (mc.level.getEntity(ids.get(k)) instanceof SettlerEntity e && !e.carried().isEmpty()) c++;
                    return c;
                });
                carryingSeen[0] = n;
                boolean emptyWalker = ctx.computeOnClient(mc -> mc.level.getEntity(ids.get(3)) instanceof SettlerEntity e && e.carried().isEmpty());
                check(emptyWalker, "the walker with an empty bag carries nothing");
                ctx.runOnClient(mc -> {
                    mc.gui.hud.getChat().clearMessages(true);
                    mc.gui.hud.clearTitles();
                    mc.gui.toastManager().clear();
                });
                ctx.takeScreenshot("hh_vis7_carry");
            }
        }
        log("VIS7 carriers seen on the client: " + carryingSeen[0] + "/3");
        check(carryingSeen[0] >= 2, "walking settlers with full bags carry their load on the client (" + carryingSeen[0] + "/3)");
        boolean logs = ctx.computeOnClient(mc -> mc.level.getEntity(ids.get(0)) instanceof SettlerEntity e && (e.carried().isEmpty() || e.carried().is(Items.OAK_LOG)));
        check(logs, "the lumberjack's load is a log");
        // stop them: the load goes after the grace time
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) instanceof SettlerEntity e) { e.getNavigation().stop(); e.setNoAi(true); }
        });
        ctx.waitTicks(CarryLoad.GRACE_TICKS + 30);
        boolean cleared = ctx.computeOnClient(mc -> {
            for (int id : ids) if (mc.level.getEntity(id) instanceof SettlerEntity e && !e.carried().isEmpty()) return false;
            return true;
        });
        check(cleared, "standing settlers put the load down (after the grace time)");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runOnServer(s -> {
            for (int id : ids) if (s.overworld().getEntity(id) != null) s.overworld().getEntity(id).discard();
        });
        log("VIS7 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("VIS7 failed: " + FAILS);
    }
}
