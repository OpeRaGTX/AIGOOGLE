package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.registry.ModItems;
import io.github.operagtx.hearthholm.town.lab.LabTech;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Wave W1: the research table. Left: the tree (four branches, lines to prerequisites; green = researched, gold = queued,
 * white = can be queued, grey = needs an earlier node). Right: the selected node - description, price with warehouse
 * counts, and "Research" (or, once researched, "Assemble" for the thing it unlocks). Bottom: the queue with progress.
 */
public final class LabScreen extends HhScreen {
    private static final int NODE_W = 52, NODE_H = 30, COL_STEP = 55, ROW_STEP = 34;
    private static final int TREE_X = 6, TREE_Y = 24, SIDE_X = 284, SIDE_W = 120;
    private Views.LabView view;
    private LabTech.Tech selected = LabTech.Tech.DRAFTING;

    private LabScreen(Views.LabView view) {
        super(Component.translatable("gui.hearthholm.lab.title"), 412, 246);
        this.view = view;
        for (LabTech.Tech t : LabTech.Tech.values()) if (!done(t) && !hidden(t)) { selected = t; break; }
    }

    public static void show(Views.LabView view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof LabScreen s) {
            s.view = view;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new LabScreen(view));
        }
    }

    public Views.LabView view() { return view; }

    /** Selects a node (tests and screenshots). */
    public void select(LabTech.Tech t) {
        if (hidden(t)) return;
        selected = t;
        rebuildWidgets();
    }

    private boolean done(LabTech.Tech t) { return view.done().contains(t.id); }
    /** Wave W9: the shadow arts stay hidden until the first samurai raid is beaten back. */
    private boolean hidden(LabTech.Tech t) {
        return t.branch == LabTech.Branch.SHADOW && !view.done().contains(io.github.operagtx.hearthholm.threat.SamuraiWar.TROPHY);
    }
    private boolean queued(LabTech.Tech t) { return view.queue().contains("t:" + t.id); }

    private boolean queueable(LabTech.Tech t) {
        if (done(t) || queued(t)) return false;
        for (String r : t.requires) if (!view.done().contains(r) && !view.queue().contains("t:" + r)) return false;
        return true;
    }

    private static @Nullable LabTech.Craft craftOf(LabTech.Tech t) {
        for (LabTech.Craft c : LabTech.Craft.values()) if (c.needs == t) return c;
        return null;
    }

    public static ItemStack icon(LabTech.Tech t) {
        return new ItemStack(switch (t) {
            case DRAFTING -> ModBlocks.RESEARCH_TABLE.asItem();
            case BALLISTA -> ModItems.BALLISTA;
            case LENSES -> Items.SPYGLASS;
            case SEARCHLIGHT -> ModItems.SEARCHLIGHT;
            case ENGINE -> Items.BLAST_FURNACE;
            case PLANE -> ModItems.CROP_DUSTER;
            case FENCING -> Items.IRON_SWORD;
            case DUAL_WIELD -> Items.DIAMOND_SWORD;
            case SPECIAL_BOLTS -> ModItems.EXPLOSIVE_BOLT;
            case BALLISTA_TOWER -> ModBlocks.BALLISTA_MOUNT.asItem();
            case PARRY -> Items.GOLDEN_SWORD;
            case WHIRLWIND -> Items.NETHERITE_SWORD;
            case SAMURAI_BLADE -> io.github.operagtx.hearthholm.registry.ModItems.SAMURAI_BLADE;
            case NINJA_MASK -> io.github.operagtx.hearthholm.registry.ModItems.NINJA_MASK;
            case NINJA_SUIT -> io.github.operagtx.hearthholm.registry.ModItems.NINJA_SUIT;
        });
    }

    private int nodeX(LabTech.Tech t) { return left + TREE_X + t.col * COL_STEP; }
    private int nodeY(LabTech.Tech t) { return top + TREE_Y + t.row * ROW_STEP; }
    /** W7: the queue under the tree's fifth row: two columns of three. */
    private static final int QUEUE_Y = 194, QUEUE_COL = 136;
    private int queueX(int i) { return left + 8 + (i / 3) * QUEUE_COL; }
    private int queueY(int i) { return top + QUEUE_Y + 11 + (i % 3) * 12; }

    private void send(int action, String arg, int index) {
        ClientPlayNetworking.send(new Payloads.LabAction(view.table(), action, arg, index));
    }

    @Override
    protected void init() {
        super.init();
        int bx = left + SIDE_X, by = top + 196;
        LabTech.Craft craft = craftOf(selected);
        if (!done(selected)) {
            var b = button(Component.translatable("gui.hearthholm.lab.research"), bx, by, SIDE_W, 18,
                    x -> send(Payloads.LabAction.RESEARCH, selected.id, 0));
            b.active = queueable(selected) && view.queue().size() < io.github.operagtx.hearthholm.town.lab.LabState.MAX_QUEUE;
        } else if (craft != null) {
            var b = button(Component.translatable("gui.hearthholm.lab.assemble"), bx, by, SIDE_W, 18,
                    x -> send(Payloads.LabAction.ASSEMBLE, craft.id, 0));
            b.active = view.queue().size() < io.github.operagtx.hearthholm.town.lab.LabState.MAX_QUEUE;
        }
        for (int i = 0; i < view.queue().size(); i++) {   // W7: the queue sits in two columns of three under the tree's fifth row
            final int idx = i;
            button(Component.literal("✕"), queueX(i) + QUEUE_COL - 14, queueY(i) - 1, 12, 11, x -> send(Payloads.LabAction.CANCEL, "", idx));
        }
        button(Component.translatable("gui.hearthholm.golem.close"), bx, top + panelH - 26, SIDE_W, 18, x -> onClose());
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        for (LabTech.Tech t : LabTech.Tech.values()) {
            if (!hidden(t) && inside(e.x(), e.y(), nodeX(t), nodeY(t), NODE_W, NODE_H)) {
                selected = t;
                rebuildWidgets();
                return true;
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        text(g, title, left + 8, top + 8, TITLE);
        Component eng = view.hasEngineer() ? Component.translatable("gui.hearthholm.lab.engineer", view.engineer())
                : Component.translatable("gui.hearthholm.lab.no_engineer");
        String es = fit(eng, 200);
        text(g, es, left + panelW - 8 - font.width(es), top + 8, view.hasEngineer() ? DIM : BAD);

        // links
        for (LabTech.Tech t : LabTech.Tech.values()) {
            if (hidden(t)) continue;
            for (String r : t.requires) {
                LabTech.Tech p = LabTech.Tech.byId(r);
                if (p == null) continue;
                int col = done(p) ? 0xFF6FA35A : TRIM_DARK;
                if (p.col == t.col) {   // wave W9: a branch that runs straight down (parry -> blade -> mask -> suit)
                    int cx = nodeX(p) + NODE_W / 2;
                    g.fill(cx, nodeY(p) + NODE_H + 1, cx + 1, nodeY(t) - 1, col);
                    continue;
                }
                int x1 = nodeX(p) + NODE_W, y1 = nodeY(p) + NODE_H / 2, x2 = nodeX(t), y2 = nodeY(t) + NODE_H / 2;
                int mid = (x1 + x2) / 2;
                g.fill(x1, y1, mid + 1, y1 + 1, col);
                g.fill(mid, Math.min(y1, y2), mid + 1, Math.max(y1, y2) + 1, col);
                g.fill(mid, y2, x2, y2 + 1, col);
            }
        }
        // nodes
        Component hover = null;
        for (LabTech.Tech t : LabTech.Tech.values()) {
            if (hidden(t)) continue;
            int x = nodeX(t), y = nodeY(t);
            int border = done(t) ? GOOD : queued(t) ? WARN : queueable(t) ? TEXT : 0xFF5A5045;
            g.fill(x - 1, y - 1, x + NODE_W + 1, y + NODE_H + 1, t == selected ? TITLE : border);
            g.fill(x, y, x + NODE_W, y + NODE_H, done(t) ? 0xFF22301C : t.branch == LabTech.Branch.SHADOW ? 0xFF221A2C : BG2);
            g.item(icon(t), x + (NODE_W - 16) / 2, y + 2);
            String name = fit(t.label(), NODE_W - 4);
            text(g, name, x + (NODE_W - font.width(name)) / 2, y + 20, done(t) ? GOOD : queueable(t) || queued(t) ? TEXT : DIM);
            if (done(t)) text(g, "✔", x + NODE_W - 9, y + 2, GOOD);
            else if (queued(t)) text(g, "⌛", x + NODE_W - 9, y + 2, WARN);
            if (inside(mx, my, x, y, NODE_W, NODE_H) && !name.equals(t.label().getString())) hover = t.label();
        }

        // side panel: the selected node
        int sx = left + SIDE_X, sy = top + 24;
        inset(g, sx - 3, sy - 3, SIDE_W + 6, 166);
        text(g, fit(selected.label(), SIDE_W), sx, sy, TITLE);
        sy += 10;
        Component state = done(selected) ? Component.translatable("gui.hearthholm.lab.state_done")
                : queued(selected) ? Component.translatable("gui.hearthholm.lab.state_queued")
                : queueable(selected) ? selected.branch.label()
                : Component.translatable("gui.hearthholm.lab.state_locked", requiresText(selected));
        int stateColor = done(selected) ? GOOD : queued(selected) ? WARN : queueable(selected) ? DIM : BAD;
        for (FormattedCharSequence line : font.split(state, SIDE_W)) { g.text(font, line, sx, sy, stateColor, false); sy += 9; }
        sy += 2;
        int lines = 0;
        for (FormattedCharSequence line : font.split(selected.desc(), SIDE_W)) {
            if (lines++ >= 6) break;
            g.text(font, line, sx, sy, TEXT, false);
            sy += 9;
        }
        LabTech.Craft craft = craftOf(selected);
        List<LabTech.Cost> costs = done(selected) ? craft == null ? List.of() : craft.costs() : selected.costs();
        if (!costs.isEmpty()) {
            sy = Math.max(sy + 3, top + 112);
            text(g, fit(Component.translatable(done(selected) ? "gui.hearthholm.lab.price_assemble" : "gui.hearthholm.lab.price"), SIDE_W), sx, sy, DIM);
            sy += 10;
            for (int i = 0; i < costs.size(); i++) {
                LabTech.Cost c = costs.get(i);
                int cx = sx + (i % 2) * 62, cy = sy + (i / 2) * 18;
                g.item(c.iconStack(), cx, cy);
                int have = view.stock(c.key());
                String num = Math.min(have, 999) + "/" + c.count();
                text(g, num, cx + 18, cy + 5, have >= c.count() ? GOOD : BAD);
                if (inside(mx, my, cx, cy, 60, 17)) hover = c.label();
            }
        }

        // queue (W7: title and progress on one line, then two columns)
        int qx = left + 8, qy = top + QUEUE_Y;
        Component qt = Component.translatable("gui.hearthholm.lab.queue");
        text(g, qt, qx, qy, TITLE);
        if (view.queue().isEmpty()) text(g, Component.translatable("gui.hearthholm.lab.queue_empty"), qx + font.width(qt) + 8, qy, DIM);
        else {
            int bx0 = qx + font.width(qt) + 8;
            bar(g, bx0, qy + 1, 2 * QUEUE_COL - 8 - (bx0 - qx), 7, view.progress(), view.paid() ? GOOD : WARN);
            if (!view.paid() && inside(mx, my, bx0, qy, 2 * QUEUE_COL - 8 - (bx0 - qx), 9)) hover = Component.translatable("gui.hearthholm.lab.not_paid");
        }
        for (int i = 0; i < view.queue().size(); i++) {
            String entry = view.queue().get(i);
            String full = (i + 1) + ". " + LabTech.labelOf(entry).getString();
            String label = fit(full, QUEUE_COL - 18);
            text(g, label, queueX(i), queueY(i), i == 0 ? TEXT : DIM);
            if (!label.equals(full) && inside(mx, my, queueX(i), queueY(i), QUEUE_COL - 18, 9)) hover = Component.literal(full);
        }
        if (hover != null) g.setTooltipForNextFrame(font, hover, mx, my);
    }

    private Component requiresText(LabTech.Tech t) {
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        boolean first = true;
        for (String r : t.requires) {
            LabTech.Tech p = LabTech.Tech.byId(r);
            if (p == null || done(p)) continue;
            if (!first) out.append(", ");
            out.append(p.label());
            first = false;
        }
        return out;
    }
}
