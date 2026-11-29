package io.github.operagtx.hearthholm.test;

import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.client.screen.TownHallScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementManager;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.SettlementTier;
import io.github.operagtx.hearthholm.settlement.TierGoals;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.List;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/**
 * Wave N1: settlement tier goals in the town hall ("what do I need for the next tier").
 * Checks the server rows against the real tier rule ({@link Settlement#meetsTier}), the packet round trip, the Goals tab
 * (no truncated tab buttons in EN and RU), the "next goal" chat line after a tier-up, and takes the screenshots.
 */
final class WaveN1TierGoalsTest {
    private static final List<String> FAILS = new ArrayList<>();

    private WaveN1TierGoalsTest() {}

    private static void fail(String msg) {
        FAILS.add(msg);
        log("N1 FAIL: " + msg);
    }

    private static void check(boolean ok, String msg) {
        if (!ok) fail(msg);
    }

    private static Settlement settlement(MinecraftServer server) {
        var be = (io.github.operagtx.hearthholm.block.TownHallDeskBlockEntity) server.overworld().getBlockEntity(DESK);
        return SettlementManager.get(server).byId(be.settlementId());
    }

    private static TierGoals.Row row(TierGoals.Goals g, String id) {
        TierGoals.Row r = g.row(id);
        if (r == null) fail("goal row '" + id + "' missing in " + g.rows());
        return r;
    }

    /** What the client received: the {@code goals} of the open town hall's view. */
    private static TierGoals.Goals clientGoals(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("view");
                f.setAccessible(true);
                return ((Views.Settlement) f.get(mc.gui.screen())).goals();
            } catch (ReflectiveOperationException | ClassCastException e) {
                throw new AssertionError("town hall view not readable: " + e);
            }
        });
    }

    private static String chatText(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                var chat = mc.gui.hud.getChat();
                var f = chat.getClass().getDeclaredField("allMessages");
                f.setAccessible(true);
                StringBuilder sb = new StringBuilder();
                for (Object m : (List<?>) f.get(chat)) sb.append(((net.minecraft.client.multiplayer.chat.GuiMessage) m).content().getString()).append('\n');
                return sb.toString();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("chat not readable: " + e);
            }
        });
    }

    private static void openGoals(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        sp.getServer().runOnServer(s -> SettlementService.openTownHall(player(s), DESK));
        ctx.waitForScreen(TownHallScreen.class);
        int tab = ctx.computeOnClient(mc -> {
            try {
                var f = TownHallScreen.class.getDeclaredField("tab");
                f.setAccessible(true);
                return f.getInt(mc.gui.screen());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("tab not readable: " + e);
            }
        });
        if (tab != 8) ctx.clickScreenButton("gui.hearthholm.tab.goals");   // 8 = GOALS (it stays the remembered tab when reopened)
        ctx.waitTicks(8);
    }

    private static void checkTabs(ClientGameTestContext ctx, String lang) {
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() instanceof TownHallScreen s) {
                check(s.truncatedLabels().isEmpty(), lang + " town hall has truncated buttons: " + s.truncatedLabels());
                int sum = 0;
                for (String n : List.of("overview", "goals", "people", "hire", "buildings", "defense", "owners", "quests", "chronicle"))
                    sum += mc.font.width(Component.translatable("gui.hearthholm.tab." + n).getString());
                log("N1 " + lang + " tab label widths sum=" + sum + " (needs sum + 9*4 + 8 gaps <= 384: " + (sum + 36 + 8) + ")");
            } else {
                fail(lang + ": no town hall screen open");
            }
        });
    }

    static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        TestKit.setWindow(ctx, 854, 480);
        sp.getServer().runCommand("gamemode creative @a");
        ctx.waitTicks(40);

        // ---- 1. server rows at the start (camp, nothing hired) match the real rule -----------------------------
        final int hamlet = 1;
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement st = settlement(server);
            st.rescan(l);
            st.renown = 0;                         // build() leaves some renown behind; start from a clean camp
            st.stats.put("tier_seen", 1);
            check(st.tier().key().equals("camp"), "start tier should be camp, is " + st.tier().key());
            SettlementTier next = st.nextTier();
            check(next != null && next.key().equals("hamlet"), "next tier should be hamlet");
            TierGoals.Goals g = TierGoals.compute(st);
            check(!g.maxTier(), "camp is not the max tier");
            TierGoals.Row rn = row(g, TierGoals.RENOWN), hall = row(g, TierGoals.HALL), wh = row(g, TierGoals.WAREHOUSE), res = row(g, TierGoals.RESIDENTS);
            check(rn != null && rn.current() == st.renown && rn.required() == Balance.TIER_RENOWN[hamlet] && !rn.done() && rn.bar() && !rn.info(), "renown row wrong: " + rn);
            check(hall != null && hall.done() == st.hallValid() && st.hallValid() && !hall.bar(), "hall row wrong: " + hall + " hallValid=" + st.hallValid());
            check(wh != null && wh.done() == st.warehouseValid() && st.warehouseValid() && !wh.bar(), "warehouse row wrong: " + wh + " whValid=" + st.warehouseValid());
            check(res != null && res.current() == st.residents.size() && res.required() == Balance.TIER_POP[hamlet] && res.info(), "residents row wrong: " + res);
            check(g.allDone() == st.meetsTier(next) && !g.allDone(), "allDone must equal meetsTier(next) (false at renown 0)");
            check(g.unlocks().size() == 3, "unlocks should be blueprints + radius + cap, got " + g.unlocks().size());
            check(!BlueprintLibrary.unlockedAt(hamlet).isEmpty(), "hamlet should unlock blueprints");
            log("N1 start goals rows=" + g.rows().size() + " unlocks=" + g.unlocks().stream().map(Component::getString).toList());
            // packet round trip of the goals block (the view codec appends it)
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(io.netty.buffer.Unpooled.buffer(), server.registryAccess());
            TierGoals.Goals.CODEC.encode(buf, g);
            TierGoals.Goals back = TierGoals.Goals.CODEC.decode(buf);
            check(back.equals(g) && !buf.isReadable(), "goals codec round trip differs");
            // hire two settlers (camp cap is 2): the residents row must follow the real resident count
            var p = player(server);
            for (int i = 0; i < 2; i++) {
                if (st.candidates.isEmpty()) SettlementService.handleTownHall(p, new Payloads.TownHallAction(DESK, Payloads.TownHallAction.REROLL, 0, ""));
                SettlementService.handleTownHall(p, new Payloads.TownHallAction(DESK, Payloads.TownHallAction.HIRE, 0, ""));
            }
            check(st.residents.size() == 2, "expected 2 hired residents, got " + st.residents.size());
            TierGoals.Row res2 = TierGoals.compute(st).row(TierGoals.RESIDENTS);
            check(res2 != null && res2.current() == st.residents.size(), "residents row after hiring: " + res2 + " real=" + st.residents.size());
            st.stats.put("tier_seen", 1);
            st.addRenown(25);
            st.lastScan = l.getGameTime();
            TierGoals.Goals g2 = TierGoals.compute(st);
            TierGoals.Row rn2 = row(g2, TierGoals.RENOWN);
            check(rn2 != null && rn2.current() == 25 && !rn2.done() && Math.abs(rn2.fraction() - 25f / Balance.TIER_RENOWN[hamlet]) < 1e-4, "renown row at 25: " + rn2);
            log("N1 server rows OK at renown 25: " + g2.rows().stream().map(r -> r.id() + "=" + r.current() + "/" + r.required() + (r.done() ? "+" : "-")).toList());
        });
        ctx.waitTicks(20);

        // ---- 2. English: the Goals tab, 9 tab buttons without truncation ---------------------------------------
        openGoals(ctx, sp);
        TierGoals.Goals cg = clientGoals(ctx);
        check(!cg.maxTier() && cg.rows().size() == 4 && cg.row(TierGoals.RENOWN) != null && cg.row(TierGoals.RENOWN).current() == 25,
                "client received wrong goals: " + cg.rows());
        check(cg.row(TierGoals.RESIDENTS) != null && cg.row(TierGoals.RESIDENTS).current() == 2, "client residents row should be 2: " + cg.rows());
        checkTabs(ctx, "EN");
        ctx.takeScreenshot("hh_n1_00_goals_en");
        ctx.setScreen(() -> null);

        // ---- 3. Russian (the owner's language, longest strings) ------------------------------------------------
        TestKit.setLang(ctx, "ru_ru");
        ctx.runOnClient(mc -> {
            var lang = net.minecraft.locale.Language.getInstance();
            for (String k : List.of("gui.hearthholm.tab.goals", "gui.hearthholm.goals.title", "gui.hearthholm.goals.unlocks", "gui.hearthholm.goals.max",
                    "gui.hearthholm.goals.max_tip", "gui.hearthholm.goals.none", "goal.hearthholm.renown", "goal.hearthholm.residents", "goal.hearthholm.residents_tip",
                    "goal.hearthholm.unlock.blueprints", "goal.hearthholm.unlock.radius", "goal.hearthholm.unlock.cap", "message.hearthholm.tier_next",
                    "message.hearthholm.tier_next_renown", "message.hearthholm.tier_max"))
                check(lang.has(k), "missing RU string " + k);
        });
        openGoals(ctx, sp);
        checkTabs(ctx, "RU");
        ctx.takeScreenshot("hh_n1_01_goals");          // camp, renown 25/60, hall + warehouse done, 2 residents

        // ---- 4. blocked tier: renown reached but the warehouse is missing -> the row flips and tells why ---------
        final BuildingRecord[] saved = new BuildingRecord[2];
        sp.getServer().runOnServer(server -> {
            ServerLevel l = server.overworld();
            Settlement st = settlement(server);
            for (BuildingRecord b : st.buildings) {
                if (b.is(BuildingRecord.WAREHOUSE) && saved[0] == null) saved[0] = b;
                if (b.is(BuildingRecord.HALL) && saved[1] == null) saved[1] = b;
            }
            check(saved[0] != null && saved[1] != null, "need a hall and a warehouse record");
            st.buildings.remove(saved[0]);
            st.addRenown(40);                      // 65 >= 60
            st.lastScan = l.getGameTime();
            SettlementTier next = st.nextTier();
            check(st.tier().key().equals("camp"), "without a warehouse the settlement must stay a camp, is " + st.tier().key());
            TierGoals.Goals g = TierGoals.compute(st);
            TierGoals.Row rn = row(g, TierGoals.RENOWN), wh = row(g, TierGoals.WAREHOUSE), hall = row(g, TierGoals.HALL);
            check(rn != null && rn.done() && rn.current() == 65, "renown row should be done at 65: " + rn);
            check(wh != null && !wh.done() && wh.current() == 0 && !wh.tip().getString().isEmpty(), "warehouse row should be open with a tip: " + wh);
            check(hall != null && hall.done(), "hall row should still be done");
            check(!g.allDone() && g.allDone() == st.meetsTier(next), "allDone must equal meetsTier(next) when only the warehouse is missing");
            // the hall flips as well
            st.buildings.add(saved[0]);
            st.buildings.remove(saved[1]);
            TierGoals.Goals g3 = TierGoals.compute(st);
            check(g3.row(TierGoals.HALL) != null && !g3.row(TierGoals.HALL).done() && g3.row(TierGoals.WAREHOUSE).done() && g3.allDone() == st.meetsTier(next) && !g3.allDone(),
                    "hall row should flip when the hall is gone");
            st.buildings.add(saved[1]);
            st.buildings.remove(saved[0]);          // leave the warehouse missing for the screenshot
            log("N1 blocked: tier=" + st.tier().key() + " rows=" + TierGoals.compute(st).rows().stream().map(r -> r.id() + (r.done() ? "+" : "-")).toList());
        });
        openGoals(ctx, sp);
        TierGoals.Goals blocked = clientGoals(ctx);
        check(blocked.row(TierGoals.WAREHOUSE) != null && !blocked.row(TierGoals.WAREHOUSE).done() && blocked.row(TierGoals.RENOWN).done(), "client should see warehouse open, renown done");
        ctx.takeScreenshot("hh_n1_03_goals_blocked");

        // ---- 5. warehouse back: tier-up -> chat gets the tier message and the next goal; rows now point at the village ---
        ctx.runOnClient(mc -> mc.gui.hud.getChat().clearMessages(true));
        sp.getServer().runOnServer(server -> {
            Settlement st = settlement(server);
            st.buildings.add(saved[0]);
            st.lastScan = server.overworld().getGameTime();
            check(st.meetsTier(SettlementTier.TIERS.get(hamlet)) && st.tier().key().equals("hamlet"), "with the warehouse back the settlement must become a hamlet, is " + st.tier().key());
            TierGoals.Goals g = TierGoals.compute(st);
            check(!g.maxTier() && g.row(TierGoals.RENOWN).required() == Balance.TIER_RENOWN[2] && g.row(TierGoals.RENOWN).current() == 65
                    && g.row(TierGoals.RESIDENTS).required() == Balance.TIER_POP[2], "rows must target the village now: " + g.rows());
            check(g.allDone() == st.meetsTier(st.nextTier()) && !g.allDone(), "village not reached yet");
        });
        ctx.waitTicks(60);                         // SettlementEvents notices the new tier every second
        String chat = chatText(ctx);
        String upLine = Component.translatable("message.hearthholm.tier_up", Component.translatable("tier.hearthholm.hamlet")).getString();
        String goalLine = Component.translatable("message.hearthholm.tier_next", Component.translatable("tier.hearthholm.village"), Balance.TIER_RENOWN[2]).getString();
        check(chat.contains(upLine), "chat misses the tier-up line '" + upLine + "':\n" + chat);
        check(chat.contains(goalLine), "chat misses the next-goal line '" + goalLine + "':\n" + chat);
        log("N1 chat after tier-up: " + chat.replace('\n', '|'));
        sp.getServer().runOnServer(server -> settlement(server).addRenown(80));   // 145 / 300
        openGoals(ctx, sp);
        check(clientGoals(ctx).row(TierGoals.RENOWN).current() == 145, "client renown row should show 145");
        checkTabs(ctx, "RU");
        ctx.takeScreenshot("hh_n1_02_goals_progress");

        // ---- 6. highest tier: no rows, a flag, a chat line --------------------------------------------------------
        sp.getServer().runOnServer(server -> {
            Settlement st = settlement(server);
            st.addRenown(5000);
            check(st.nextTier() == null && st.tier().key().equals("city"), "5000 renown should make a city, is " + st.tier().key());
            TierGoals.Goals g = TierGoals.compute(st);
            check(g.maxTier() && g.rows().isEmpty() && g.unlocks().isEmpty() && g.allDone(), "max tier goals must be empty with the max flag");
            check(TierGoals.nextGoalLine(st).getString().equals(Component.translatable("message.hearthholm.tier_max").getString()), "max tier chat line");
        });
        openGoals(ctx, sp);
        check(clientGoals(ctx).maxTier(), "client should see the max tier flag");
        ctx.takeScreenshot("hh_n1_04_goals_max");
        ctx.setScreen(() -> null);
        TestKit.setLang(ctx, "en_us");

        log("N1 TIER GOALS RESULT: fails=" + FAILS.size() + (FAILS.isEmpty() ? " PASS" : " " + FAILS));
        if (!FAILS.isEmpty()) throw new AssertionError("WaveN1TierGoalsTest failed: " + FAILS);
    }
}
