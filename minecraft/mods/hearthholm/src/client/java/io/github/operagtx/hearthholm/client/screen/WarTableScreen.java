package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.client.ClientNet;
import io.github.operagtx.hearthholm.network.Payloads;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;

/**
 * Wave WAR1: the war table. Left: every town and NPC village that can be raided, nearest first, with its marks
 * (shield, newcomer, truce, betrayal). Right: the soldiers to send (barracks places), tribute and truce, provisions,
 * march time. Bottom: armies coming to this town (pay the tribute) and the town's own campaign.
 */
public final class WarTableScreen extends HhScreen {
    static final int[] TRIBUTES = {0, 10, 20, 40, 80, 160, 320, 640};
    private static final int ROWS = 5, ROW_H = 22, SOL_ROWS = 5, SOL_H = 16;
    private static final int RED = 0xFFE0473C, CYAN = HhTheme.CYAN, GOLD = HhTheme.ACCENT;

    private CompoundTag view;
    private int scroll, solScroll, selected = -1, tributeIdx = 3, truce = 15;
    private boolean withCart;   // WAR3: the war cart goes along
    private final Set<String> chosen = new LinkedHashSet<>();
    private Button sendBtn;

    private WarTableScreen(CompoundTag view) {
        super(Component.translatable("gui.hearthholm.war_title"), 420, 252);
        this.view = view;
    }

    public static void show(CompoundTag view) {
        Minecraft mc = Minecraft.getInstance();
        if ("hud".equals(view.getStringOr("mode", ""))) { io.github.operagtx.hearthholm.client.ClientWar.accept(view); return; }
        if ("ledger".equals(view.getStringOr("mode", ""))) { TownLedgerScreen.show(view); return; }
        if (mc.gui.screen() instanceof WarTableScreen s && s.view.getLongOr("pos", 0) == view.getLongOr("pos", 1)) {
            String sel = s.selectedId();
            s.view = view;
            s.selected = -1;
            List<CompoundTag> ts = s.targets();
            for (int i = 0; i < ts.size(); i++) if (ts.get(i).getStringOr("id", "").equals(sel)) s.selected = i;
            Set<String> ids = new HashSet<>();
            for (CompoundTag c : s.soldiers()) ids.add(c.getStringOr("id", ""));
            s.chosen.retainAll(ids);
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new WarTableScreen(view));
        }
    }

    // ---- data --------------------------------------------------------------------------------------------------

    static List<CompoundTag> list(CompoundTag t, String key) {
        List<CompoundTag> out = new ArrayList<>();
        for (Tag e : t.getListOrEmpty(key)) if (e instanceof CompoundTag c) out.add(c);
        return out;
    }

    static Component comp(CompoundTag t, String key) {
        return t.read(key, ComponentSerialization.CODEC, NbtOps.INSTANCE).orElse(Component.literal("?"));
    }

    List<CompoundTag> targets() { return list(view, "targets"); }
    List<CompoundTag> soldiers() { return list(view, "soldiers"); }

    private String selectedId() {
        List<CompoundTag> ts = targets();
        return selected >= 0 && selected < ts.size() ? ts.get(selected).getStringOr("id", "") : "";
    }

    private CompoundTag sel() {
        List<CompoundTag> ts = targets();
        return selected >= 0 && selected < ts.size() ? ts.get(selected) : null;
    }

    private int places() { return view.getIntOr("places", 0); }

    // ---- widgets -----------------------------------------------------------------------------------------------

    @Override
    protected void init() {
        super.init();
        int rx = left + 216, by = top + 136;
        button(Component.literal("−"), rx + 70, by, 14, 14, b -> { tributeIdx = Math.max(0, tributeIdx - 1); rebuildWidgets(); });
        button(Component.literal("+"), rx + 182, by, 14, 14, b -> { tributeIdx = Math.min(TRIBUTES.length - 1, tributeIdx + 1); rebuildWidgets(); });
        button(Component.literal("−"), rx + 70, by + 17, 14, 14, b -> { truce = Math.max(15, truce - 1); rebuildWidgets(); });
        button(Component.literal("+"), rx + 182, by + 17, 14, 14, b -> { truce = Math.min(20, truce + 1); rebuildWidgets(); });
        sendBtn = button(fitLabel(Component.translatable("gui.hearthholm.war_send"), 132), rx, top + 196, 136, 20, b -> send());
        int carts = view.getIntOr("carts", 0);   // WAR3: take the war cart along
        if (carts <= 0) withCart = false;
        var cartBtn = button(fitLabel(Component.translatable(withCart ? "gui.hearthholm.war_cart_on" : "gui.hearthholm.war_cart_off", carts), 54),
                rx + 140, top + 196, 56, 20, b -> { withCart = !withCart; rebuildWidgets(); });
        cartBtn.active = carts > 0;
        sendBtn.active = canSend();
        button(fitLabel(Component.translatable("gui.hearthholm.war_ledger"), 70), left + panelW - 80, top + 5, 72, 13, b -> {
            CompoundTag a = new CompoundTag();
            a.putString("act", "ledger");
            ClientNet.send(new Payloads.WarAction(a));
        });
        List<CompoundTag> in = list(view, "incoming");
        for (int i = 0; i < Math.min(2, in.size()); i++) {
            CompoundTag c = in.get(i);
            if (c.getIntOr("trib", 0) <= 0 || c.getIntOr("state", 0) != 0) continue;
            String id = c.getStringOr("id", "");
            button(fitLabel(Component.translatable("gui.hearthholm.war_pay", c.getIntOr("trib", 0)), 92), left + panelW - 104, top + panelH - 26 + i * 12 - (in.size() > 1 ? 6 : 0), 96, 12, b -> {
                CompoundTag a = new CompoundTag();
                a.putString("act", "pay");
                a.putString("id", id);
                a.putLong("pos", view.getLongOr("pos", 0));
                ClientNet.send(new Payloads.WarAction(a));
            });
        }
        // WAR2: recall an army on the march (the outgoing rows come after the incoming ones)
        List<CompoundTag> out = list(view, "outgoing");
        int line = Math.min(2, in.size());
        for (int i = 0; i < out.size() && line < 2; i++, line++) {
            CompoundTag c = out.get(i);
            int st = c.getIntOr("state", 0);
            if (st != 0 && st != 1) continue;
            String id = c.getStringOr("id", "");
            button(fitLabel(Component.translatable("gui.hearthholm.war_recall"), 92), left + panelW - 104, top + panelH - 32 + line * 12, 96, 12, b -> {
                CompoundTag a = new CompoundTag();
                a.putString("act", "recall");
                a.putString("id", id);
                a.putLong("pos", view.getLongOr("pos", 0));
                ClientNet.send(new Payloads.WarAction(a));
            });
        }
    }

    private boolean canSend() {
        CompoundTag t = sel();
        return t != null && t.getStringOr("block", "x").isEmpty() && !chosen.isEmpty()
                && chosen.size() * view.getIntOr("food_per", 3) <= view.getIntOr("food", 0);
    }

    private void send() {
        CompoundTag t = sel();
        if (t == null) return;
        CompoundTag a = new CompoundTag();
        a.putString("act", "dispatch");
        a.putLong("pos", view.getLongOr("pos", 0));
        a.putString("target", t.getStringOr("id", ""));
        a.putBoolean("vil", t.getBooleanOr("vil", false));
        a.putInt("tribute", TRIBUTES[tributeIdx]);
        a.putInt("truce", truce);
        a.putBoolean("cart", withCart);
        ListTag l = new ListTag();
        for (String id : chosen) { CompoundTag c = new CompoundTag(); c.putString("u", id); l.add(c); }
        a.put("soldiers", l);
        ClientNet.send(new Payloads.WarAction(a));
        chosen.clear();
    }

    // ---- drawing -----------------------------------------------------------------------------------------------

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        header(g);
        targetsPanel(g, mx, my);
        card(g, mx, my);
        armyPanel(g, mx, my);
        campaigns(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void header(GuiGraphicsExtractor g) {
        int x = left + 8, y = top + 7;
        Component title = Component.translatable("gui.hearthholm.war_title_town", comp(view, "town"));
        text(g, fit(title, 200), x, y, TITLE);
        int honor = view.getIntOr("honor", 50);
        int hx = left + 214;
        text(g, Component.translatable("gui.hearthholm.war_honor", honor), hx, y, honorColor(honor));
        bar(g, hx + 62, y + 2, 50, 5, honor / 100f, honorColor(honor));
        int traitor = view.getIntOr("traitor", 0);
        if (traitor > 0) text(g, fit(Component.translatable("gui.hearthholm.war_mark_traitor", traitor), 76), hx + 118, y, RED);
        int cy = top + 21;
        chip(g, x, cy, Component.translatable("gui.hearthholm.war_places", places()), places() > 0 ? TEXT : RED);
        chip(g, x + 136, cy, Component.translatable("gui.hearthholm.war_food", view.getIntOr("food", 0)), TEXT);
        chip(g, x + 272, cy, Component.translatable("gui.hearthholm.war_marks", view.getIntOr("marks", 0)), GOLD);
    }

    private void chip(GuiGraphicsExtractor g, int x, int y, Component c, int color) {
        inset(g, x, y, 132, 12);
        text(g, fit(c, 126), x + 4, y + 2, color);
    }

    static int honorColor(int honor) {
        return honor >= 60 ? GOOD : honor >= 30 ? WARN : BAD;
    }

    private void targetsPanel(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8, y = top + 38, w = 200;
        HhTheme.header(g, font, Component.translatable("gui.hearthholm.war_targets"), x, y, w);
        List<CompoundTag> ts = targets();
        int ly = y + 12;
        if (ts.isEmpty()) {
            inset(g, x, ly, w, 40);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.war_no_targets"), x + 6, ly + 8, w - 12, DIM);
            return;
        }
        for (int i = 0; i < ROWS && scroll + i < ts.size(); i++) {
            int idx = scroll + i;
            CompoundTag t = ts.get(idx);
            int ry = ly + i * ROW_H;
            boolean hov = inside(mx, my, x, ry, w, ROW_H - 2);
            inset(g, x, ry, w, ROW_H - 2);
            String block = t.getStringOr("block", "");
            if (idx == selected) g.outline(x, ry, w, ROW_H - 2, GOLD);
            else if (hov) g.fill(x + 1, ry + 1, x + w - 1, ry + ROW_H - 3, 0x18FFFFFF);
            boolean vil = t.getBooleanOr("vil", false);
            g.item(new ItemStack(vil ? Items.CAMPFIRE : Items.BELL), x + 3, ry + 2);
            String dist = t.getIntOr("dist", 0) + " m";
            int dw = font.width(dist);
            text(g, dist, x + w - 5 - dw, ry + 3, DIM);
            text(g, fit(comp(t, "name"), w - 30 - dw), x + 22, ry + 3, block.isEmpty() ? TEXT : DIM);
            Component sub = vil ? Component.translatable("gui.hearthholm.war_village_sub", t.getIntOr("res", 0))
                    : Component.translatable("gui.hearthholm.war_town_sub", t.getStringOr("owner", "?"), t.getIntOr("res", 0), t.getIntOr("honor", 50));
            Component tag = tag(t);
            int tw = tag == null ? 0 : Math.min(70, font.width(tag));
            text(g, fit(sub, w - 30 - tw), x + 22, ry + 11, DIM);
            if (tag != null) text(g, fit(tag, 70), x + w - 5 - tw, ry + 11, tagColor(t));
        }
        if (ts.size() > ROWS) {
            int trackH = ROWS * ROW_H - 2, th = Math.max(10, trackH * ROWS / ts.size());
            int ty = ly + (trackH - th) * scroll / Math.max(1, ts.size() - ROWS);
            g.fill(x + w + 2, ly, x + w + 4, ly + trackH, 0x40FFFFFF);
            g.fill(x + w + 2, ty, x + w + 4, ty + th, GOLD);
        }
    }

    /** The chosen target in detail: founder and hall, honor, relation (-100..100), raid record and what the raid costs. */
    private void card(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8, y = top + 164, w = 200, h = 54;
        inset(g, x, y, w, h);
        CompoundTag t = sel();
        if (t == null) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.war_pick"), x + 6, y + 8, w - 12, DIM);
            return;
        }
        boolean vil = t.getBooleanOr("vil", false);
        text(g, fit(comp(t, "name"), w - 70), x + 5, y + 4, TITLE);
        String xz = t.getIntOr("x", 0) + ", " + t.getIntOr("z", 0);
        text(g, xz, x + w - 5 - font.width(xz), y + 4, DIM);
        int ry = y + 16;
        if (!vil) {
            int honor = t.getIntOr("honor", 50);
            text(g, Component.translatable("gui.hearthholm.war_honor", honor), x + 5, ry, honorColor(honor));
            bar(g, x + 62, ry + 2, 36, 4, honor / 100f, honorColor(honor));
        }
        int rel = t.getIntOr("rel", 0);
        text(g, Component.translatable("gui.hearthholm.war_relation", rel), x + 104, ry, rel > 0 ? GOOD : rel < 0 ? BAD : DIM);
        int bx = x + 158, bw = 36;
        g.fill(bx, ry + 2, bx + bw, ry + 6, 0xFF0B0E13);
        g.fill(bx + bw / 2, ry + 1, bx + bw / 2 + 1, ry + 7, DIM);
        int len = Math.round(Math.abs(rel) / 100f * bw / 2);
        if (rel > 0) g.fill(bx + bw / 2 + 1, ry + 2, bx + bw / 2 + 1 + len, ry + 6, GOOD);
        if (rel < 0) g.fill(bx + bw / 2 - len, ry + 2, bx + bw / 2, ry + 6, BAD);
        String b = t.getStringOr("block", "");
        Component warn = !b.isEmpty() ? Component.translatable("gui.hearthholm.war_block_" + b)
                : t.getBooleanOr("betray", false) ? Component.translatable("gui.hearthholm.war_betray_warn")
                : t.getBooleanOr("weak", false) && !t.getBooleanOr("traitor", false) ? Component.translatable("gui.hearthholm.war_weak_warn")
                : t.getBooleanOr("traitor", false) ? Component.translatable("gui.hearthholm.war_traitor_free")
                : Component.translatable("gui.hearthholm.war_fair");
        int wc = !b.isEmpty() ? WARN : t.getBooleanOr("betray", false) ? RED : t.getBooleanOr("weak", false) ? WARN : GOOD;
        g.textWithWordWrap(font, warn, x + 5, y + 29, w - 10, wc);
    }

    private static Component tag(CompoundTag t) {
        String b = t.getStringOr("block", "");
        if (!b.isEmpty()) return switch (b) {
            case "shield" -> Component.translatable("gui.hearthholm.war_tag_shield", t.getIntOr("shield", 0));
            case "newbie" -> Component.translatable("gui.hearthholm.war_tag_newbie", t.getIntOr("newbie", 0));
            default -> Component.translatable("gui.hearthholm.war_tag_" + b);
        };
        if (t.getBooleanOr("betray", false)) return Component.translatable("gui.hearthholm.war_tag_betray");
        if (t.getBooleanOr("traitor", false)) return Component.translatable("gui.hearthholm.war_tag_traitor");
        if (t.getBooleanOr("weak", false)) return Component.translatable("gui.hearthholm.war_tag_weak");
        return null;
    }

    private static int tagColor(CompoundTag t) {
        String b = t.getStringOr("block", "");
        if (b.equals("shield")) return CYAN;
        if (b.equals("newbie")) return GOOD;
        if (!b.isEmpty()) return DIM;
        if (t.getBooleanOr("betray", false)) return RED;
        if (t.getBooleanOr("traitor", false)) return GOLD;
        return WARN;
    }

    private void armyPanel(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 216, y = top + 38, w = 196;
        List<CompoundTag> sol = soldiers();
        HhTheme.header(g, font, Component.translatable("gui.hearthholm.war_army", chosen.size(), places()), x, y, w);
        int ly = y + 12;
        if (sol.isEmpty()) {
            inset(g, x, ly, w, 40);
            g.textWithWordWrap(font, Component.translatable(places() > 0 ? "gui.hearthholm.war_no_soldiers" : "gui.hearthholm.war_no_barracks"), x + 6, ly + 6, w - 12, DIM);
        }
        for (int i = 0; i < SOL_ROWS && solScroll + i < sol.size(); i++) {
            CompoundTag c = sol.get(solScroll + i);
            int ry = ly + i * SOL_H;
            boolean on = chosen.contains(c.getStringOr("id", ""));
            boolean hov = inside(mx, my, x, ry, w, SOL_H - 1);
            g.fill(x, ry, x + w, ry + SOL_H - 1, on ? 0x40FFD35A : hov ? 0x20FFFFFF : 0x30000000);
            g.outline(x + 3, ry + 3, 9, 9, on ? GOLD : DIM);
            if (on) g.fill(x + 5, ry + 5, x + 10, ry + 10, GOLD);
            face(g, c.getIntOr("look", 0), Identifier.parse(c.getStringOr("prof", "hearthholm:guard")), x + 16, ry + 2, 11);
            Component prof = Component.translatable("profession." + Identifier.parse(c.getStringOr("prof", "hearthholm:guard")).toLanguageKey());
            String lv = "Lv" + c.getIntOr("lvl", 1);
            text(g, fit(comp(c, "name"), 70), x + 31, ry + 4, TEXT);
            text(g, fit(prof, 54), x + 104, ry + 4, DIM);
            text(g, lv, x + 160, ry + 4, GOLD);
            float hp = c.getIntOr("hp", 20) / (float) Math.max(1, c.getIntOr("max", 20));
            bar(g, x + w - 14, ry + 3, 10, 9, hp, hp > 0.6f ? GOOD : hp > 0.3f ? WARN : BAD);
        }
        int by = top + 136;
        int t = TRIBUTES[tributeIdx];
        text(g, Component.translatable("gui.hearthholm.war_tribute_label"), x, by + 3, DIM);
        Component tv = t == 0 ? Component.translatable("gui.hearthholm.war_tribute_none") : Component.translatable("gui.hearthholm.war_tribute_val", t);
        centered(g, tv, x + 133, by + 3, t == 0 ? RED : GOLD);
        text(g, Component.translatable("gui.hearthholm.war_truce_label"), x, by + 20, DIM);
        centered(g, Component.translatable("gui.hearthholm.war_truce_val", truce), x + 133, by + 20, t == 0 ? DIM : TEXT);
        int need = chosen.size() * view.getIntOr("food_per", 3), have = view.getIntOr("food", 0);
        Component food = Component.translatable("gui.hearthholm.war_food_need", need, have);
        text(g, fit(food, 96), x, top + 176, need <= have ? GOOD : BAD);
        CompoundTag st = sel();
        if (st != null && !chosen.isEmpty()) {
            double slow = 99;
            for (CompoundTag c : sol) if (chosen.contains(c.getStringOr("id", ""))) slow = Math.min(slow, c.getDoubleOr("spd", 0.5));
            int sec = (int) Math.max(10, st.getIntOr("dist", 0) / Math.max(1.0, 3.0 * slow / 0.5));
            text(g, fit(Component.translatable("gui.hearthholm.war_eta", sec / 60, String.format("%02d", sec % 60)), 96), x + 100, top + 176, TEXT);
        }
    }

    private void centered(GuiGraphicsExtractor g, Component c, int cx, int y, int color) {
        String s = fit(c, 92);
        text(g, s, cx - font.width(s) / 2, y, color);
    }

    private void campaigns(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8, y = top + panelH - 30, w = panelW - 16;
        List<CompoundTag> in = list(view, "incoming"), out = list(view, "outgoing");
        g.fill(x, y - 3, x + w, y - 2, HhTheme.BORDER);
        int line = 0;
        for (CompoundTag c : in) {
            if (line >= 2) break;
            int eta = c.getIntOr("eta", 0);
            Component m = Component.translatable("gui.hearthholm.war_incoming_row", c.getStringOr("att", "?"), c.getIntOr("n", 0), eta / 60, String.format("%02d", eta % 60));
            text(g, "⚔", x, y + line * 12, RED);
            fitText(g, m, x + 10, y + line * 12, w - 120, RED, mx, my);
            line++;
        }
        for (CompoundTag c : out) {
            if (line >= 2) break;
            int eta = c.getIntOr("eta", 0), state = c.getIntOr("state", 0);
            Component m = Component.translatable("gui.hearthholm.war_outgoing_" + state, c.getStringOr("tgt", "?"), c.getIntOr("n", 0), eta / 60, String.format("%02d", eta % 60));
            text(g, "⚑", x, y + line * 12, GOLD);
            fitText(g, m, x + 10, y + line * 12, w - 120, GOLD, mx, my);
            line++;
        }
        if (line == 0) text(g, Component.translatable("gui.hearthholm.war_quiet"), x, y + 6, DIM);
    }

    // ---- input -------------------------------------------------------------------------------------------------

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        int x = left + 8, ly = top + 50;
        List<CompoundTag> ts = targets();
        for (int i = 0; i < ROWS && scroll + i < ts.size(); i++) {
            if (inside(e.x(), e.y(), x, ly + i * ROW_H, 200, ROW_H - 2)) {
                selected = scroll + i;
                rebuildWidgets();
                return true;
            }
        }
        int rx = left + 216;
        List<CompoundTag> sol = soldiers();
        for (int i = 0; i < SOL_ROWS && solScroll + i < sol.size(); i++) {
            if (inside(e.x(), e.y(), rx, ly + i * SOL_H, 196, SOL_H - 1)) {
                String id = sol.get(solScroll + i).getStringOr("id", "");
                if (!chosen.remove(id) && chosen.size() < places()) chosen.add(id);
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        int d = -(int) Math.signum(sy);
        if (mx < left + 212) scroll = Math.max(0, Math.min(Math.max(0, targets().size() - ROWS), scroll + d));
        else solScroll = Math.max(0, Math.min(Math.max(0, soldiers().size() - SOL_ROWS), solScroll + d));
        return true;
    }

    /** Test hooks. */
    public void testSelect(int target, int soldiers) {
        selected = target;
        chosen.clear();
        for (CompoundTag c : soldiers()) if (chosen.size() < Math.min(soldiers, places())) chosen.add(c.getStringOr("id", ""));
        rebuildWidgets();
    }

    public CompoundTag testView() { return view; }
}
