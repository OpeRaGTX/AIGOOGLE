package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.ClientWar;
import io.github.operagtx.hearthholm.client.screen.TerritoryMapScreen;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.war.Armies;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.town.war.WarState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * WAR2 (HH_FAST_WAR2=1): the march. Three guards march on a rival town 220 blocks east. Checks: soldiers join the
 * campaign and the founder gets the campaign banner; the HUD line and the map marker reach the client; the army walks
 * for real while the player is near (progress toward the target); banner orders (formation, rally point, march on);
 * far from every player it turns virtual (entities stored, the position still advances); near the target it arrives
 * (ASSAULT) and materializes; a fallen soldier leaves the army; recall walks it home, the loot goes to the warehouse
 * and the campaign ends. Screenshots: the HUD line and the territory map with the army marker.
 */
final class WaveWAR2Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveWAR2Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("WAR2 FAIL: " + m);
        } else log("WAR2 ok: " + m);
    }

    private static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        try { runImpl(ctx, sp); } catch (AssertionError e) { throw e; } catch (Exception e) { throw new AssertionError("WAR2 error: " + e, e); }
    }

    private static WarState.Campaign camp(MinecraftServer s, UUID id) { return WarState.get(s).campaign(id); }

    private static void runImpl(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 721000");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("gamerule doDaylightCycle false");
        final UUID[] ids = new UUID[2];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement a = town(s);
            a.stats.put("founded_day", 0);
            for (int i = 0; i < 3; i++) WaveWAR1Test.resident(l, a, 3 + i, Professions.GUARD, DESK.offset(i - 1, 0, 3));
            a.builtStructures.add(new BuiltStructure(Hearthholm.id("barracks"), a.center.offset(40, 0, 40), Direction.SOUTH, List.of()));
            WaveWAR1Test.give(l, a, new ItemStack(Items.BREAD, 30));
            ids[0] = a.id;
            Settlement b = WaveWAR1Test.addTown(s, a.center.offset(220, 0, 0), "Rival");
            if (b != null) { ids[1] = b.id; b.stats.put("founded_day", -30); }
        });
        ctx.waitTicks(40);
        if (ids[1] == null) throw new AssertionError("WAR2: the rival town was not founded");
        sp.getServer().runOnServer(s -> SettlementManager.get(s).byId(ids[1]).stats.put("founded_day", (int) War.day(s) - 30));

        // ---- dispatch ----
        UUID id = sp.getServer().computeOnServer(s -> {
            List<UUID> chosen = new ArrayList<>();
            for (SettlerEntity e : War.soldiers(s.overworld(), town(s))) chosen.add(e.getUUID());
            WarState.Campaign c = War.dispatch(player(s), town(s), ids[1], false, chosen, false, 0, 15);
            return c == null ? null : c.id;
        });
        check(id != null, "the army is sent against the rival");
        if (id == null) throw new AssertionError("WAR2 failed: " + FAILS);
        boolean joined = sp.getServer().computeOnServer(s -> {
            for (UUID u : camp(s, id).soldiers) if (!(s.overworld().getEntity(u) instanceof SettlerEntity e) || !id.equals(e.campaignId())) return false;
            return camp(s, id).soldiers.size() == 3;
        });
        check(joined, "three soldiers join the campaign");
        boolean banner = sp.getServer().computeOnServer(s -> player(s).getInventory().contains(st -> st.is(ModItems.CAMPAIGN_BANNER)));
        check(banner, "the founder gets the campaign banner");
        double startDist = sp.getServer().computeOnServer(s -> dist(Armies.pos(camp(s, id)), camp(s, id).targetPos));

        // ---- the real march: the player walks along ----
        ctx.waitTicks(200);
        double walked = sp.getServer().computeOnServer(s -> dist(Armies.pos(camp(s, id)), camp(s, id).targetPos));
        check(startDist - walked > 8, "the army walks toward the target (" + (int) startDist + " -> " + (int) walked + ")");
        boolean real = sp.getServer().computeOnServer(s -> !Armies.virtual(camp(s, id)));
        check(real, "with the player near, the army is real");
        int hud = ctx.computeOnClient(mc -> ClientWar.armies().size());
        check(hud == 1, "the client knows the army (HUD/map), got " + hud);
        String line = ctx.computeOnClient(mc -> mc.player == null || ClientWar.lines(mc.player.getX(), mc.player.getZ()).isEmpty() ? ""
                : ClientWar.lines(mc.player.getX(), mc.player.getZ()).get(0).getString());
        check(line.contains("Rival"), "the HUD line names the target: " + line);
        clean(ctx);
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_war2_hud");

        // ---- the territory map with the army marker (plus an enemy army for the look) ----
        final io.github.operagtx.hearthholm.network.Payloads.TerritoryMapData[] snap = new io.github.operagtx.hearthholm.network.Payloads.TerritoryMapData[1];
        sp.getServer().runOnServer(s -> snap[0] = TerritoryMask.snapshot(s.overworld(), town(s)));
        ctx.runOnClient(mc -> TerritoryMapScreen.show(snap[0]));
        ctx.waitForScreen(TerritoryMapScreen.class);
        BlockPos c0 = sp.getServer().computeOnServer(s -> town(s).center);
        ctx.runOnClient(mc -> {
            CompoundTag t = new CompoundTag();
            ListTag l = new ListTag();
            for (Army a : List.of(new Army(ClientWar.armies().isEmpty() ? c0.getX() + 30 : ClientWar.armies().get(0).x(),
                            ClientWar.armies().isEmpty() ? c0.getZ() : ClientWar.armies().get(0).z(), c0.getX() + 220, c0.getZ(), 3, 70, 0, false, "Rival"),
                    new Army(c0.getX() - 40, c0.getZ() - 90, c0.getX(), c0.getZ(), 6, 45, 0, true, "Northmark"))) {
                CompoundTag x = new CompoundTag();
                x.putInt("x", a.x); x.putInt("z", a.z); x.putInt("tx", a.tx); x.putInt("tz", a.tz); x.putInt("n", a.n);
                x.putInt("eta", a.eta); x.putInt("state", a.state); x.putBoolean("enemy", a.enemy); x.putString("name", a.name);
                l.add(x);
            }
            t.put("armies", l);
            ClientWar.accept(t);
        });
        clean(ctx);
        ctx.waitTicks(4);
        ctx.takeScreenshot("hh_war2_map");
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        ctx.waitTicks(2);
        ctx.takeScreenshot("hh_war2_hud_enemy");

        // ---- banner orders ----
        int form = sp.getServer().computeOnServer(s -> Armies.cycleFormation(s, camp(s, id)));
        check(form == Armies.LINE, "sneak + banner: the next formation is the line, got " + form);
        BlockPos rally = sp.getServer().computeOnServer(s -> {
            Vec3 p = Armies.pos(camp(s, id));
            BlockPos r = BlockPos.containing(p.x, p.y, p.z + 12);
            r = s.overworld().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, r);
            Armies.setRally(s, camp(s, id), r);
            return r;
        });
        ctx.waitTicks(260);
        double toRally = sp.getServer().computeOnServer(s -> dist(Armies.pos(camp(s, id)), rally));
        check(toRally < 6, "the army stands at the rally point (" + (int) toRally + " blocks)");
        boolean resumed = sp.getServer().computeOnServer(s -> Armies.resume(s, camp(s, id)) && Armies.rally(camp(s, id)) == null);
        check(resumed, "banner in the air: the army marches on");

        // ---- virtual march: the player goes far away ----
        sp.getServer().runOnServer(s -> {
            BlockPos h = town(s).center.offset(-60, 0, 0);
            h = s.overworld().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, h);
            player(s).teleportTo(s.overworld(), h.getX() + 0.5, h.getY(), h.getZ() + 0.5, Set.of(), 0f, 0f, false);
        });
        int waited = 0;
        while (waited < 600 && !sp.getServer().computeOnServer(s -> Armies.virtual(camp(s, id)))) { ctx.waitTicks(20); waited += 20; }
        boolean virt = sp.getServer().computeOnServer(s -> Armies.virtual(camp(s, id)));
        check(virt, "far from every player the army turns virtual (after " + waited + " ticks)");
        boolean gone = sp.getServer().computeOnServer(s -> {
            for (UUID u : camp(s, id).soldiers) if (s.overworld().getEntity(u) != null) return false;
            return true;
        });
        check(gone, "virtual soldiers are stored, not in the world");
        double v0 = sp.getServer().computeOnServer(s -> dist(Armies.pos(camp(s, id)), camp(s, id).targetPos));
        ctx.waitTicks(100);
        double v1 = sp.getServer().computeOnServer(s -> dist(Armies.pos(camp(s, id)), camp(s, id).targetPos));
        check(v0 - v1 > 5, "the virtual army still marches (" + (int) v0 + " -> " + (int) v1 + ")");

        // ---- arrival: skip the road, the army comes within 40 blocks ----
        sp.getServer().runOnServer(s -> {
            WarState.Campaign c = camp(s, id);
            Vec3 t = Vec3.atBottomCenterOf(c.targetPos);
            c.extra.putDouble("px", t.x - 44);
            c.extra.putDouble("pz", t.z);
            c.extra.putDouble("py", t.y);
        });
        waited = 0;
        while (waited < 200 && sp.getServer().computeOnServer(s -> camp(s, id).state) != WarState.Campaign.ASSAULT) { ctx.waitTicks(10); waited += 10; }
        int state = sp.getServer().computeOnServer(s -> camp(s, id).state);
        check(state == WarState.Campaign.ASSAULT, "at the walls the campaign turns to the assault, state " + state);
        ctx.waitTicks(30);
        int there = sp.getServer().computeOnServer(s -> {
            int n = 0;
            for (UUID u : camp(s, id).soldiers) if (s.overworld().getEntity(u) instanceof SettlerEntity e && dist(e.position(), camp(s, id).targetPos) < 60) n++;
            return n;
        });
        check(there == 3, "the assault materializes the soldiers at the target, got " + there);

        // ---- a soldier falls ----
        sp.getServer().runOnServer(s -> {
            UUID u = camp(s, id).soldiers.get(0);
            if (s.overworld().getEntity(u) instanceof SettlerEntity e) e.hurtServer(s.overworld(), s.overworld().damageSources().genericKill(), 1000f);
        });
        ctx.waitTicks(5);
        int left = sp.getServer().computeOnServer(s -> camp(s, id).soldiers.size());
        check(left == 2, "a fallen soldier leaves the army, " + left + " left");

        // ---- recall: home again with the loot ----
        int breadBefore = sp.getServer().computeOnServer(s -> count(s, Items.GOLD_INGOT));
        sp.getServer().runOnServer(s -> {
            for (UUID u : camp(s, id).soldiers)
                if (s.overworld().getEntity(u) instanceof SettlerEntity e) { e.inventory().addItem(War.markLoot(new ItemStack(Items.GOLD_INGOT, 4))); break; }
        });
        boolean recalled = sp.getServer().computeOnServer(s -> War.recall(player(s), id));
        check(recalled, "the founder recalls the army");
        // the player is far from the target: the army goes virtual, then we skip the road home
        waited = 0;
        while (waited < 600 && !sp.getServer().computeOnServer(s -> Armies.virtual(camp(s, id)))) { ctx.waitTicks(20); waited += 20; }
        sp.getServer().runOnServer(s -> {
            WarState.Campaign c = camp(s, id);
            Vec3 o = Vec3.atBottomCenterOf(c.origin);
            c.extra.putDouble("px", o.x + 30);
            c.extra.putDouble("pz", o.z);
            c.extra.putDouble("py", o.y);
            player(s).teleportTo(s.overworld(), o.x, o.y + 1, o.z - 6, Set.of(), 0f, 0f, false);
        });
        waited = 0;
        while (waited < 900 && sp.getServer().computeOnServer(s -> camp(s, id).state) != WarState.Campaign.DONE) { ctx.waitTicks(20); waited += 20; }
        int end = sp.getServer().computeOnServer(s -> camp(s, id).state * 10 + camp(s, id).outcome);
        check(end == WarState.Campaign.DONE * 10 + WarState.Campaign.OUT_RECALLED, "the recalled army comes home and the campaign ends (" + end + ", " + waited + " ticks)");
        int goldAfter = sp.getServer().computeOnServer(s -> count(s, Items.GOLD_INGOT));
        check(goldAfter - breadBefore == 4, "the loot goes to the warehouse (" + breadBefore + " -> " + goldAfter + ")");
        boolean free = sp.getServer().computeOnServer(s -> {
            for (ResidentRecord r : town(s).residents)
                if (s.overworld().getEntity(r.uuid) instanceof SettlerEntity e && e.onCampaign()) return false;
            return true;
        });
        check(free, "home again, the soldiers leave the campaign");
        boolean unmarked = sp.getServer().computeOnServer(s -> {
            for (var cont : Storage.resolve(s.overworld(), town(s).storagePositions()))
                for (int i = 0; i < cont.getContainerSize(); i++) if (War.isLoot(cont.getItem(i))) return false;
            return true;
        });
        check(unmarked, "loot in the warehouse is plain loot again (no mark)");
        sp.getServer().runCommand("gamerule doDaylightCycle true");

        log("WAR2 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WAR2 failed: " + FAILS);
    }

    private record Army(int x, int z, int tx, int tz, int n, int eta, int state, boolean enemy, String name) {}

    private static double dist(Vec3 p, BlockPos b) {
        double dx = p.x - (b.getX() + 0.5), dz = p.z - (b.getZ() + 0.5);
        return Math.sqrt(dx * dx + dz * dz);
    }

    private static int count(MinecraftServer s, net.minecraft.world.item.Item item) {
        return Storage.count(Storage.resolve(s.overworld(), town(s).storagePositions()), st -> st.is(item));
    }
}
