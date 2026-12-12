package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.war.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * WAR3 (HH_FAST_WAR3=1): the assault. Four guards and a war cart march on a rival town defended by one guard, with a
 * builder at home and diamonds and gold in its warehouse. Checks: the cart leaves the warehouse and follows the army;
 * the rules (retreat formula, hungry soldiers, only doors/gates/palisade may be broken and only ladders placed, a
 * civilian cannot be hurt); the defender falls and the defenders give up; the warehouse door is broken on the way and
 * written down; loot is taken dearest first within 25% of the town's chest value; the builder puts the door back from
 * the warehouse; the army comes home, the loot and the cart go to the warehouse and the raid counts as won. A village
 * remembers a raid (no trade). Screenshots: the assault and the cart.
 */
final class WaveWAR3Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveWAR3Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("WAR3 FAIL: " + m);
        } else log("WAR3 ok: " + m);
    }

    private static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        try { runImpl(ctx, sp); } catch (AssertionError e) { throw e; } catch (Exception e) { throw new AssertionError("WAR3 error: " + e, e); }
    }

    private static WarState.Campaign camp(MinecraftServer s, UUID id) { return WarState.get(s).campaign(id); }

    private static Settlement rival(MinecraftServer s, UUID id) { return SettlementManager.get(s).byId(id); }

    private static int count(MinecraftServer s, Settlement t, net.minecraft.world.item.Item item) {
        return Storage.count(Storage.resolve(s.overworld(), t.storagePositions()), st -> st.is(item));
    }

    private static String debug(MinecraftServer s, UUID id, UUID guard) {
        ServerLevel l = s.overworld();
        WarState.Campaign c = camp(s, id);
        StringBuilder b = new StringBuilder("tgt=" + c.targetPos.toShortString());
        for (UUID u : c.soldiers) {
            var e = l.getEntity(u);
            if (!(e instanceof SettlerEntity se)) { b.append(" [missing]"); continue; }
            var g = Armies.goal(u);
            b.append(" [").append(se.blockPosition().toShortString()).append(" goal=").append(g == null ? "-" : BlockPos.containing(g.pos()).toShortString())
                    .append(" t=").append(se.getTarget() == null ? "-" : se.getTarget().getName().getString()).append(" st=").append(se.status().getString())
                    .append(" nav=").append(se.getNavigation().isDone() ? "done" : "go").append("]");
        }
        var cart = WarCarts.of(l, c);
        b.append(" cart=").append(cart == null ? "none" : cart.blockPosition().toShortString() + (Armies.goal(cart.getUUID()) == null ? " nogoal" : " goal=" + BlockPos.containing(Armies.goal(cart.getUUID()).pos()).toShortString()));
        var g = l.getEntity(guard);
        b.append(" guard=").append(g == null ? "none" : g.blockPosition().toShortString() + " hp=" + ((SettlerEntity) g).getHealth());
        return b.toString();
    }

    /** The middle of the living soldiers of a campaign, at chest height. */
    private static Vec3 soldiersAt(MinecraftServer s, UUID id) {
        Vec3 sum = Vec3.ZERO;
        int n = 0;
        for (UUID u : camp(s, id).soldiers) if (s.overworld().getEntity(u) instanceof SettlerEntity e && e.isAlive()) { sum = sum.add(e.position()); n++; }
        return n == 0 ? null : sum.scale(1.0 / n).add(0, 1.0, 0);
    }

    /** Puts the camera a few blocks from a point, on the first side with a clear view, and looks at it. */
    private static void shoot(ClientGameTestContext ctx, TestSingleplayerContext sp, java.util.function.Function<MinecraftServer, Vec3> at, double dist) {
        final float[] look = new float[2];
        sp.getServer().runOnServer(s -> {
            Vec3 t = at.apply(s);
            if (t == null) return;
            ServerLevel l = s.overworld();
            Vec3 eye = null;
            for (int k = 0; k < 8 && eye == null; k++) {
                double a = Math.toRadians(215 + k * 45);
                Vec3 e = t.add(Math.cos(a) * dist, 2.2, Math.sin(a) * dist);
                var hit = l.clip(new net.minecraft.world.level.ClipContext(e, t, net.minecraft.world.level.ClipContext.Block.OUTLINE, net.minecraft.world.level.ClipContext.Fluid.NONE, player(s)));
                if (hit.getType() == net.minecraft.world.phys.HitResult.Type.MISS && l.getBlockState(BlockPos.containing(e)).isAir()) eye = e;
            }
            if (eye == null) eye = t.add(0, dist, 0.01);
            Vec3 d = t.subtract(eye);
            look[0] = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            look[1] = (float) Math.toDegrees(-Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
            player(s).teleportTo(l, eye.x, eye.y - 1.62, eye.z, Set.of(), look[0], look[1], false);
        });
        ctx.waitTicks(10);
        sp.getConnection().waitForChunksRender();
        ctx.getInput().lookAt(look[0], look[1]);
        ctx.waitTicks(3);
        clean(ctx);
    }

    private static void runImpl(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 721000");
        sp.getServer().runCommand("weather clear");
        sp.getServer().runCommand("gamerule doDaylightCycle false");
        sp.getServer().runCommand("gamerule doMobSpawning false");
        final UUID[] ids = new UUID[2];
        final UUID[] people = new UUID[2];   // rival guard, rival builder
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement a = town(s);
            a.stats.put("founded_day", 0);
            for (int i = 0; i < 4; i++) WaveWAR1Test.resident(l, a, 3 + i, Professions.GUARD, DESK.offset(i - 2, 0, 3));
            a.builtStructures.add(new BuiltStructure(Hearthholm.id("barracks"), a.center.offset(40, 0, 40), Direction.SOUTH, List.of()));
            WaveWAR1Test.give(l, a, new ItemStack(Items.BREAD, 40));
            WaveWAR1Test.give(l, a, new ItemStack(ModItems.WAR_CART));
            ids[0] = a.id;
            Settlement b = WaveWAR1Test.addTown(s, a.center.offset(120, 0, 0), "Rival");
            if (b != null) {
                ids[1] = b.id;
                WaveWAR1Test.resident(l, b, 30, Professions.GUARD, b.center.offset(2, 1, 2));
                WaveWAR1Test.resident(l, b, 31, Professions.BUILDER, b.center.offset(-2, 1, 2));
                for (ResidentRecord r : b.residents) {
                    if (!(l.getEntity(r.uuid) instanceof SettlerEntity e)) continue;
                    if (e.profession() == Professions.GUARD) people[0] = e.getUUID();
                    if (e.profession() == Professions.BUILDER) people[1] = e.getUUID();
                }
                WaveWAR1Test.give(l, b, new ItemStack(Items.DIAMOND, 8));
                WaveWAR1Test.give(l, b, new ItemStack(Items.OAK_DOOR, 4));   // spare doors for the repairs
                WaveWAR1Test.give(l, b, new ItemStack(Items.GOLD_INGOT, 16));
            }
        });
        ctx.waitTicks(40);
        if (ids[1] == null || people[0] == null) throw new AssertionError("WAR3: the rival town was not founded");
        sp.getServer().runOnServer(s -> {
            rival(s, ids[1]).stats.put("founded_day", (int) War.day(s) - 30);
            if (s.overworld().getEntity(people[0]) instanceof SettlerEntity g) {   // a weak defender: one guard with a stick
                g.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STICK));
                g.setHealth(6f);
            }
        });

        // ---- rules that need no battle ----
        check(Assault.retreats(0.5, 0.2) && Assault.retreats(0.6, 0.3) && !Assault.retreats(0.5, 0.4) && !Assault.retreats(0.4, 0.0),
                "retreat: half lost and +25 points or twice the other side");
        int diamondsBefore = sp.getServer().computeOnServer(s -> count(s, rival(s, ids[1]), Items.DIAMOND));
        int homeDiamonds0 = sp.getServer().computeOnServer(s -> count(s, town(s), Items.DIAMOND));

        // ---- dispatch with the war cart ----
        UUID id = sp.getServer().computeOnServer(s -> {
            List<UUID> chosen = new ArrayList<>();
            for (SettlerEntity e : War.soldiers(s.overworld(), town(s))) chosen.add(e.getUUID());
            WarState.Campaign c = War.dispatch(player(s), town(s), ids[1], false, chosen, true, 0, 15);
            return c == null ? null : c.id;
        });
        check(id != null, "the army marches with its cart");
        if (id == null) throw new AssertionError("WAR3 failed: " + FAILS);
        boolean cart = sp.getServer().computeOnServer(s -> WarCarts.of(s.overworld(), camp(s, id)) != null && count(s, town(s), ModItems.WAR_CART) == 0);
        check(cart, "the cart leaves the warehouse and rolls with the army");
        float hungry = sp.getServer().computeOnServer(s -> {
            SettlerEntity e = (SettlerEntity) s.overworld().getEntity(camp(s, id).soldiers.get(0));
            float f = e.food();
            e.setFood(0);
            float out = WarRules.scaleDamage(e, s.overworld().damageSources().mobAttack(e), 8f);
            e.setFood(f);
            return out;
        });
        check(Math.abs(hungry - 6f) < 0.01, "a hungry soldier deals a quarter less damage (8 -> " + hungry + ")");

        // ---- skip the road: the army stands 34 blocks west of the rival hall, the player watches ----
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            WarState.Campaign c = camp(s, id);
            BlockPos at = l.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.targetPos.offset(-34, 0, 0));
            int i = 0;
            for (UUID u : c.soldiers) if (l.getEntity(u) instanceof SettlerEntity e) e.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5 + (i++) * 1.5);
            WarCartEntity w = WarCarts.of(l, c);
            if (w != null) w.teleportTo(at.getX() - 3.5, at.getY(), at.getZ() + 0.5);
            player(s).teleportTo(l, at.getX() + 6, at.getY() + 6, at.getZ() - 8, Set.of(), -60f, 25f, false);
        });
        
        int waited = 0;
        while (waited < 200 && sp.getServer().computeOnServer(s -> camp(s, id).state) != WarState.Campaign.ASSAULT) { ctx.waitTicks(10); waited += 10; }
        check(sp.getServer().computeOnServer(s -> camp(s, id).state) == WarState.Campaign.ASSAULT, "the army reaches the walls: assault");

        // ---- rules of a town under assault ----
        sp.getServer().runCommand("gamemode survival @a");
        ctx.waitTicks(2);
        String rules = sp.getServer().computeOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement b = rival(s, ids[1]);
            BlockPos stone = b.center.offset(5, -1, 5);
            boolean noBreak = !WarRules.mayBreak(l, player(s), stone, Blocks.COBBLESTONE.defaultBlockState());
            boolean door = WarRules.mayBreak(l, player(s), b.center, Blocks.OAK_DOOR.defaultBlockState());
            boolean ladder = WarRules.allowPlace(player(s), l, b.center.offset(3, 0, 3), Blocks.LADDER.defaultBlockState());
            boolean noPlace = !WarRules.allowPlace(player(s), l, b.center.offset(3, 0, 3), Blocks.COBBLESTONE.defaultBlockState());
            float hp = -1, hp2 = -1;
            if (l.getEntity(people[1]) instanceof SettlerEntity bld) {
                hp = bld.getHealth();
                bld.hurtServer(l, l.damageSources().playerAttack(player(s)), 4f);
                hp2 = bld.getHealth();
            }
            return noBreak + "," + door + "," + ladder + "," + noPlace + "," + (hp > 0 && hp2 == hp);
        });
        sp.getServer().runCommand("gamemode spectator @a");
        String[] r = rules.split(",");
        check("true".equals(r[0]), "under assault a player cannot break stone");
        check("true".equals(r[1]), "under assault doors, gates and palisade can be broken");
        check("true".equals(r[2]), "under assault ladders can be placed");
        check("true".equals(r[3]), "under assault nothing else can be placed");
        check("true".equals(r[4]), "a civilian of the besieged town cannot be hurt");

        // ---- the fight: the defender falls, the defenders give up ----
        waited = 0;
        while (waited < 1600 && sp.getServer().computeOnServer(s -> Assault.phase(camp(s, id))) != Assault.LOOT) {
            ctx.waitTicks(20); waited += 20;
            if (waited % 200 == 0) log("WAR3 dbg " + waited + " " + sp.getServer().computeOnServer(s -> debug(s, id, people[0])));
            if (waited == 120) { shoot(ctx, sp, s -> soldiersAt(s, id), 7.5); ctx.takeScreenshot("hh_war3_assault"); }
        }
        log("WAR3 fight: " + sp.getServer().computeOnServer(s -> camp(s, id).extra.toString()));
        check(sp.getServer().computeOnServer(s -> Assault.phase(camp(s, id))) == Assault.LOOT, "the defenders give up: loot (" + waited + " ticks)");
        boolean guardDead = sp.getServer().computeOnServer(s -> rival(s, ids[1]).resident(people[0]) == null);
        boolean builderAlive = sp.getServer().computeOnServer(s -> rival(s, ids[1]).resident(people[1]) != null);
        check(guardDead, "the defending guard falls (military only)");
        check(builderAlive, "the civilian builder lives");

        // ---- loot ----
        waited = 0;
        while (waited < 2400 && sp.getServer().computeOnServer(s -> camp(s, id).state) == WarState.Campaign.ASSAULT) { ctx.waitTicks(20); waited += 20; }
        int st = sp.getServer().computeOnServer(s -> camp(s, id).state * 10 + camp(s, id).outcome);
        check(st == WarState.Campaign.RETURNING * 10 + WarState.Campaign.OUT_WON, "looted: the army turns home with the loot (" + st + ", " + waited + " ticks)");
        double cap = sp.getServer().computeOnServer(s -> camp(s, id).extra.getDoubleOr("cap", 0));
        double got = sp.getServer().computeOnServer(s -> camp(s, id).extra.getDoubleOr("got", 0));
        check(got > 0 && got <= cap + 32.01, "loot within 25% of the town's chests (got " + (int) got + " of cap " + (int) cap + ")");
        int diamondsAfter = sp.getServer().computeOnServer(s -> count(s, rival(s, ids[1]), Items.DIAMOND));
        check(diamondsAfter < diamondsBefore, "the dearest things go first: diamonds " + diamondsBefore + " -> " + diamondsAfter);

        // ---- the broken door and its repair ----
        CompoundTag rep = sp.getServer().computeOnServer(s -> WarState.get(s).repairs.copy());
        int broken = rep.getListOrEmpty(ids[1].toString()).size();
        log("WAR3 repairs " + rep);
        check(broken > 0, "the warehouse door is broken on the way and written down (" + broken + ")");
        BlockPos doorPos = broken > 0 && rep.getListOrEmpty(ids[1].toString()).get(0) instanceof CompoundTag x ? BlockPos.of(x.getLongOr("pos", 0)) : null;
        waited = 0;
        while (waited < 600 && sp.getServer().computeOnServer(s -> Repairs.pending(s, ids[1])) > 0) { ctx.waitTicks(20); waited += 20; }
        boolean fixed = doorPos != null && sp.getServer().computeOnServer(s -> s.overworld().getBlockState(doorPos).getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                || s.overworld().getBlockState(doorPos).getBlock() instanceof io.github.operagtx.hearthholm.block.PalisadeBlock);
        check(fixed && sp.getServer().computeOnServer(s -> Repairs.pending(s, ids[1])) == 0, "the builder puts the door back from the warehouse (" + waited + " ticks)");
        check(sp.getServer().computeOnServer(s -> count(s, rival(s, ids[1]), Items.OAK_DOOR)) > 0, "the warehouse counts again once its door is back");

        // ---- the cart on the field ----
        log("WAR3 before cart shot " + sp.getServer().computeOnServer(s -> debug(s, id, people[0])));
        sp.getServer().runOnServer(s -> {
            WarCartEntity w = WarCarts.of(s.overworld(), camp(s, id));
            if (w == null) return;
            Armies.forgetForTest(w.getUUID());
            w.getNavigation().stop();
            w.setNoAi(true);   // hold still for the picture
        });
        shoot(ctx, sp, s -> { WarCartEntity w = WarCarts.of(s.overworld(), camp(s, id)); return w == null ? null : w.position().add(0, 0.9, 0); }, 6.5);
        ctx.takeScreenshot("hh_war3_cart");
        sp.getServer().runOnServer(s -> { WarCartEntity w = WarCarts.of(s.overworld(), camp(s, id)); if (w != null) w.setNoAi(false); });

        // ---- home with the loot: the player goes home, the army goes virtual, we skip the road ----
        sp.getServer().runOnServer(s -> {
            BlockPos h = town(s).center.offset(0, 0, -6);
            h = s.overworld().getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, h);
            player(s).teleportTo(s.overworld(), h.getX() + 0.5, h.getY() + 1, h.getZ() + 0.5, Set.of(), 0f, 0f, false);
        });
        waited = 0;
        while (waited < 600 && !sp.getServer().computeOnServer(s -> Armies.virtual(camp(s, id)))) { ctx.waitTicks(20); waited += 20; }
        sp.getServer().runOnServer(s -> {
            WarState.Campaign c = camp(s, id);
            Vec3 o = Vec3.atBottomCenterOf(c.origin);
            c.extra.putDouble("px", o.x + 30);
            c.extra.putDouble("pz", o.z);
            c.extra.putDouble("py", o.y);
        });
        waited = 0;
        while (waited < 900 && sp.getServer().computeOnServer(s -> camp(s, id).state) != WarState.Campaign.DONE) { ctx.waitTicks(20); waited += 20; }
        int end = sp.getServer().computeOnServer(s -> camp(s, id).state * 10 + camp(s, id).outcome);
        check(end == WarState.Campaign.DONE * 10 + WarState.Campaign.OUT_WON, "home with the loot: the raid is won (" + end + ")");
        int homeDiamonds = sp.getServer().computeOnServer(s -> count(s, town(s), Items.DIAMOND));
        check(homeDiamonds > homeDiamonds0, "the loot goes to the home warehouse (diamonds " + homeDiamonds0 + " -> " + homeDiamonds + ")");
        check(sp.getServer().computeOnServer(s -> count(s, town(s), ModItems.WAR_CART)) == 1, "the cart is back in the warehouse");
        check(sp.getServer().computeOnServer(s -> WarState.get(s).town(ids[0]).raidsWon) == 1, "the town counts one raid won");
        check(sp.getServer().computeOnServer(s -> War.shielded(s, ids[1])), "the raided town gets its shield");
        check(sp.getServer().computeOnServer(s -> War.relation(s, ids[0], ids[1])) == -60, "a won raid costs 60 relation in all");

        // ---- a village remembers ----
        boolean grudge = sp.getServer().computeOnServer(s -> {
            UUID v = UUID.nameUUIDFromBytes("test-village".getBytes());
            WarState.get(s).grudges.put(v + "|" + ids[0], War.day(s) + War.VILLAGE_GRUDGE_DAYS);
            return War.villageRefusesTrade(s, v, ids[0]) && !War.villageRefusesTrade(s, v, ids[1]);
        });
        check(grudge, "a looted village refuses trade with the raider for 20 days");
        sp.getServer().runCommand("gamemode creative @a");
        sp.getServer().runCommand("gamerule doDaylightCycle true");
        sp.getServer().runCommand("gamerule doMobSpawning true");

        log("WAR3 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WAR3 failed: " + FAILS);
    }
}
