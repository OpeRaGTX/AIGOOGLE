package io.github.operagtx.hearthholm.test;

import com.mojang.authlib.GameProfile;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity;
import io.github.operagtx.hearthholm.client.screen.TownLedgerScreen;
import io.github.operagtx.hearthholm.client.screen.WarTableScreen;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModEntities;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.settlement.*;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;
import io.github.operagtx.hearthholm.town.diplomacy.Diplomacy;
import io.github.operagtx.hearthholm.town.diplomacy.DiplomacyState;
import io.github.operagtx.hearthholm.town.war.War;
import io.github.operagtx.hearthholm.town.war.WarState;
import io.github.operagtx.hearthholm.town.war.WarTable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.util.FakePlayerFactory;

import java.util.*;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * WAR1 (HH_FAST_WAR1=1): player raids, the rules. The test town gets barracks (4 places), three guards, food and marks;
 * a rival town 220 blocks east and a friendly town 220 blocks west are founded by fake owners. Checks: the newcomer
 * protection, barracks places, provisions, dispatch (relation -40), tribute paid by the defender (marks move, truce,
 * the campaign ends), betrayal of a friend (Traitor mark, honor -30, the pact breaks, no new friendship), the shield
 * after a raid, the war table and Chronicle of Towns screens (screenshots) and the table model in the world.
 */
final class WaveWAR1Test {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveWAR1Test() {}

    private static void check(boolean ok, String m) {
        if (!ok) {
            FAILS.add(m);
            log("WAR1 FAIL: " + m);
        } else log("WAR1 ok: " + m);
    }

    private static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.gui.hud.getChat().clearMessages(true);
            mc.gui.hud.clearTitles();
            mc.gui.toastManager().clear();
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        try { runImpl(ctx, sp); } catch (AssertionError e) { throw e; } catch (Exception e) { throw new AssertionError("WAR1 error: " + e, e); }
    }

    private static void runImpl(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        FAILS.clear();
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("time set 721000");   // day 30
        sp.getServer().runCommand("weather clear");
        final UUID[] ids = new UUID[3];
        final BlockPos[] table = new BlockPos[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            Settlement a = town(s);
            a.stats.put("founded_day", 0);
            for (int i = 0; i < 3; i++) resident(l, a, 3 + i, Professions.GUARD, DESK.offset(i - 1, 0, 3));
            a.builtStructures.add(new BuiltStructure(Hearthholm.id("barracks"), a.center.offset(40, 0, 40), Direction.SOUTH, List.of()));
            give(l, a, new ItemStack(Items.BREAD, 30));
            give(l, a, new ItemStack(ModItems.HEARTH_MARK, 10));
            table[0] = DESK.offset(3, 0, 2);
            l.setBlock(table[0], ModBlocks.WAR_TABLE.defaultBlockState(), 3);
            ids[0] = a.id;
            Settlement b = addTown(s, a.center.offset(220, 0, 0), "Rival");
            Settlement c = addTown(s, a.center.offset(-220, 0, 0), "Friend");
            if (b != null) { ids[1] = b.id; resident(l, b, 30, Professions.GUARD, b.center.offset(2, 1, 2)); give(l, b, new ItemStack(ModItems.HEARTH_MARK, 50)); }
            if (c != null) {
                ids[2] = c.id;
                c.stats.put("founded_day", 0);
                DiplomacyState ds = DiplomacyState.get(s);
                ds.replacePact(ds.getOrCreatePact(a.id, c.id, War.day(s)).withLevel(Diplomacy.FRIENDS, War.day(s)));
            }
        });
        ctx.waitTicks(40);   // the war tick gives the new towns their founding day
        if (ids[1] == null || ids[2] == null) throw new AssertionError("WAR1: rival towns were not founded");

        // ---- rules before the march ----
        String newbie = sp.getServer().computeOnServer(s -> War.blockReason(s, town(s), ids[1], false));
        check("newbie".equals(newbie), "a town founded today is protected (newbie), got " + newbie);
        int places = sp.getServer().computeOnServer(s -> War.barracksPlaces(town(s)));
        check(places == 4, "Barracks I gives 4 places, got " + places);
        int soldiers = sp.getServer().computeOnServer(s -> War.soldiers(s.overworld(), town(s)).size());
        check(soldiers >= 3, "three guards at home can march, got " + soldiers);
        sp.getServer().runOnServer(s -> {
            Settlement b = SettlementManager.get(s).byId(ids[1]);
            b.stats.put("founded_day", (int) War.day(s) - 25);
        });
        String free = sp.getServer().computeOnServer(s -> String.valueOf(War.blockReason(s, town(s), ids[1], false)));
        check("null".equals(free), "after 25 days the rival may be raided, got " + free);

        // ---- the war table screen ----
        sp.getServer().runOnServer(s -> {
            player(s).teleportTo(s.overworld(), table[0].getX() + 0.5, table[0].getY(), table[0].getZ() - 1.5, Set.of(), 0f, 30f, false);
            WarTable.open(player(s), table[0]);
        });
        ctx.waitTicks(10);
        boolean open = ctx.computeOnClient(mc -> mc.gui.screen() instanceof WarTableScreen);
        check(open, "the war table opens its screen");
        int rivalIdx = ctx.computeOnClient(mc -> {
            if (!(mc.gui.screen() instanceof WarTableScreen w)) return -1;
            List<CompoundTag> t = new ArrayList<>();
            for (var e : w.testView().getListOrEmpty("targets")) t.add((CompoundTag) e);
            for (int i = 0; i < t.size(); i++) if (t.get(i).getStringOr("id", "").equals(ids[1].toString())) return i;
            return -1;
        });
        check(rivalIdx >= 0, "the rival town is on the target list");
        ctx.runOnClient(mc -> { if (mc.gui.screen() instanceof WarTableScreen w) w.testSelect(rivalIdx, 3); });
        clean(ctx);
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_war1_table");

        // ---- dispatch with a tribute demand ----
        int foodBefore = sp.getServer().computeOnServer(s -> War.foodAvailable(s.overworld(), town(s)));
        UUID camp = sp.getServer().computeOnServer(s -> {
            List<UUID> chosen = new ArrayList<>();
            for (SettlerEntity e : War.soldiers(s.overworld(), town(s))) chosen.add(e.getUUID());
            WarState.Campaign cp = War.dispatch(player(s), town(s), ids[1], false, chosen, false, 20, 17);
            return cp == null ? null : cp.id;
        });
        check(camp != null, "the army is sent against the rival");
        if (camp == null) throw new AssertionError("WAR1 failed: " + FAILS);
        int sent = sp.getServer().computeOnServer(s -> WarState.get(s).campaign(camp).soldiers.size());
        check(sent == 3, "three soldiers march (4 places), got " + sent);
        int foodAfter = sp.getServer().computeOnServer(s -> War.foodAvailable(s.overworld(), town(s)));
        check(foodBefore - foodAfter == 9, "each soldier packs 3 portions from the warehouse (" + foodBefore + " -> " + foodAfter + ")");
        int rel = sp.getServer().computeOnServer(s -> War.relation(s, ids[0], ids[1]));
        check(rel == -40, "a raid costs 40 relation, got " + rel);
        String warn = sp.getServer().computeOnServer(s -> War.warning(s, WarState.get(s).campaign(camp)).getString());
        check(warn.contains("20") && warn.contains("3"), "the defender's warning names soldiers and tribute: " + warn);
        String busy = sp.getServer().computeOnServer(s -> String.valueOf(War.blockReason(s, town(s), ids[2], false)));
        check("busy".equals(busy), "one campaign at a time, got " + busy);

        // ---- the rival pays the tribute ----
        boolean paid = sp.getServer().computeOnServer(s -> {
            Settlement b = SettlementManager.get(s).byId(ids[1]);
            FakePlayer owner = FakePlayerFactory.get(s.overworld(), new GameProfile(b.owner, "Rival"));
            return War.payTribute(owner, camp);
        });
        check(paid, "the defender pays the tribute");
        ctx.waitTicks(30);
        int marksA = sp.getServer().computeOnServer(s -> War.marksAvailable(s.overworld(), town(s)));
        int marksB = sp.getServer().computeOnServer(s -> War.marksAvailable(s.overworld(), SettlementManager.get(s).byId(ids[1])));
        check(marksA == 30 && marksB == 30, "20 marks move from the defender to the attacker (A=" + marksA + ", B=" + marksB + ")");
        String truce = sp.getServer().computeOnServer(s -> String.valueOf(War.blockReason(s, town(s), ids[1], false)));
        check("truce".equals(truce), "a paid tribute gives a truce, got " + truce);
        int outcome = sp.getServer().computeOnServer(s -> { WarState.Campaign c = WarState.get(s).campaign(camp); return c.state * 10 + c.outcome; });
        check(outcome == WarState.Campaign.DONE * 10 + WarState.Campaign.OUT_PAID, "the paid campaign ends (state*10+outcome=" + outcome + ")");
        int relPaid = sp.getServer().computeOnServer(s -> War.relation(s, ids[0], ids[1]));
        check(relPaid == -60, "tribute costs 20 more relation, got " + relPaid);

        // ---- betrayal of a friend ----
        int honorBefore = sp.getServer().computeOnServer(s -> War.honor(s, ids[0]));
        UUID camp2 = sp.getServer().computeOnServer(s -> {
            List<UUID> chosen = new ArrayList<>();
            for (SettlerEntity e : War.soldiers(s.overworld(), town(s))) chosen.add(e.getUUID());
            WarState.Campaign cp = War.dispatch(player(s), town(s), ids[2], false, chosen, false, 0, 15);
            return cp == null ? null : cp.id;
        });
        check(camp2 != null, "the army may march even on a friend");
        boolean traitor = sp.getServer().computeOnServer(s -> War.isTraitor(s, ids[0]));
        int honorAfter = sp.getServer().computeOnServer(s -> War.honor(s, ids[0]));
        int lvl = sp.getServer().computeOnServer(s -> Diplomacy.level(s, ids[0], ids[2]));
        check(traitor, "betraying a friend gives the Traitor mark");
        check(honorAfter == honorBefore - 30, "betrayal costs 30 honor (" + honorBefore + " -> " + honorAfter + ")");
        check(lvl == Diplomacy.STRANGERS, "the friendship breaks, level " + lvl);
        boolean refused = sp.getServer().computeOnServer(s -> {
            Settlement c = SettlementManager.get(s).byId(ids[2]);
            DiplomacyState ds = DiplomacyState.get(s);
            ds.replacePact(ds.getOrCreatePact(ids[0], ids[2], War.day(s)).withLevel(Diplomacy.ACQUAINTED, War.day(s)).withCooldown(0));
            return !Diplomacy.proposeRelation(null, s.overworld(), town(s), c, Diplomacy.FRIENDS);
        });
        check(refused, "a traitor cannot propose friendship");

        // ---- the raid ends: the target gets a shield ----
        sp.getServer().runOnServer(s -> War.finish(s, WarState.get(s).campaign(camp2), WarState.Campaign.OUT_LOST));
        boolean shield = sp.getServer().computeOnServer(s -> War.shielded(s, ids[2]));
        int honorC = sp.getServer().computeOnServer(s -> War.honor(s, ids[2]));
        check(shield, "after a raid the target is shielded for 3 days");
        check(honorC == War.HONOR_START + War.HONOR_DEFENCE, "a held defence gives +3 honor, got " + honorC);
        String sh = sp.getServer().computeOnServer(s -> String.valueOf(War.blockReason(s, town(s), ids[2], false)));
        check("shield".equals(sh), "a shielded town cannot be raided, got " + sh);

        // ---- Chronicle of Towns ----
        sp.getServer().runOnServer(s -> WarTable.openLedger(player(s)));
        ctx.waitTicks(10);
        int rows = ctx.computeOnClient(mc -> mc.gui.screen() instanceof TownLedgerScreen t ? t.rowCount() : -1);
        check(rows >= 3, "the Chronicle lists every town (>=3), got " + rows);
        clean(ctx);
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_war1_ledger");

        // ---- the war table in the world: on a cleared meadow, with a weapon rack and a barrel ----
        ctx.runOnClient(mc -> mc.setScreenAndShow(null));
        final BlockPos[] show = new BlockPos[1];
        sp.getServer().runOnServer(s -> {
            ServerLevel l = s.overworld();
            BlockPos c = town(s).center.offset(-28, 0, -28);
            int gy = l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.getX(), c.getZ());
            for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
                for (int dy = 0; dy < 8; dy++) l.setBlock(new BlockPos(c.getX() + dx, gy + dy, c.getZ() + dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                l.setBlock(new BlockPos(c.getX() + dx, gy - 1, c.getZ() + dz), net.minecraft.world.level.block.Blocks.SPRUCE_PLANKS.defaultBlockState(), 2);
            }
            show[0] = new BlockPos(c.getX(), gy, c.getZ());
            l.setBlock(show[0], ModBlocks.WAR_TABLE.defaultBlockState(), 3);
            l.setBlock(show[0].offset(-2, 0, 1), ModBlocks.WEAPON_RACK.defaultBlockState(), 3);
            l.setBlock(show[0].offset(2, 0, 1), net.minecraft.world.level.block.Blocks.BARREL.defaultBlockState(), 3);
            player(s).teleportTo(l, show[0].getX() + 1.6, show[0].getY() + 0.7, show[0].getZ() - 1.2, Set.of(), 40f, 34f, false);
        });
        sp.getServer().runCommand("gamemode spectator @a");
        ctx.waitTicks(20);
        sp.getConnection().waitForChunksRender();
        ctx.getInput().lookAt(40f, 34f);
        ctx.waitTicks(10);
        log("WAR1 show " + show[0].toShortString() + " block=" + sp.getServer().computeOnServer(s -> s.overworld().getBlockState(show[0]).toString())
                + " cam=" + ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString()));
        clean(ctx);
        ctx.waitTicks(3);
        ctx.takeScreenshot("hh_war1_table_block");
        sp.getServer().runCommand("gamemode creative @a");

        log("WAR1 RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WAR1 failed: " + FAILS);
    }

    private static void give(ServerLevel l, Settlement s, ItemStack st) {
        ItemStack rest = Storage.insert(Storage.resolve(l, s.storagePositions()), st);
        if (!rest.isEmpty()) log("WAR1 warehouse full, lost " + rest);
    }

    /** The full test town at {@code origin}, founded by a fake owner. */
    private static Settlement addTown(MinecraftServer s, BlockPos at, String name) {
        ServerLevel l = s.overworld();
        BlockPos o0 = O, desk0 = DESK, mine0 = MINE, farm0 = FARM, stake0 = STAKE, forest0 = FOREST, bench0 = BENCH, stove0 = STOVE, board0 = BOARD;
        try {
            int cx = at.getX() >> 4, cz = at.getZ() >> 4;
            for (int dx = -3; dx <= 4; dx++) for (int dz = -3; dz <= 5; dz++) l.setChunkForced(cx + dx, cz + dz, true);
            BlockPos origin = new BlockPos(at.getX(), l.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()), at.getZ());
            FakePlayer owner = FakePlayerFactory.get(l, new GameProfile(UUID.nameUUIDFromBytes(("war-" + name).getBytes()), name));
            owner.setPos(origin.getX(), origin.getY(), origin.getZ());
            buildAt(l, owner, origin);
            if (!(l.getBlockEntity(DESK) instanceof TownHallDeskBlockEntity desk) || desk.settlementId() == null) return null;
            Settlement st = SettlementManager.get(s).byId(desk.settlementId());
            st.name = name;
            st.rescan(l);
            return st;
        } finally {
            O = o0; DESK = desk0; MINE = mine0; FARM = farm0; STAKE = stake0; FOREST = forest0; BENCH = bench0; STOVE = stove0; BOARD = board0;
        }
    }

    private static void resident(ServerLevel l, Settlement st, int nameIdx, Profession prof, BlockPos pos) {
        SettlerProfile profile = new SettlerProfile(nameIdx, nameIdx % 2 == 0, Appearance.PRESETS.get(nameIdx % Appearance.PRESETS.size()).pack(),
                List.of(6, 5, 6, 5, 5), List.of(Hearthholm.id("brave")), false, -1);
        SettlerEntity e = ModEntities.SETTLER.create(l, EntitySpawnReason.COMMAND);
        e.setup(profile, st.id);
        e.markArrived();
        e.setProfession(prof);
        e.setFood(SettlerEntity.MAX_FOOD);
        e.snapTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 180f, 0f);
        l.addFreshEntity(e);
        ResidentRecord rec = new ResidentRecord(e.getUUID(), profile);
        rec.profession = prof.id();
        st.residents.add(rec);
        e.syncRecord();
    }
}
