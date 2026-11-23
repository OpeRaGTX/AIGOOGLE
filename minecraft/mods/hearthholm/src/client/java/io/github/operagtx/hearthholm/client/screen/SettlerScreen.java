package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.core.Stat;
import io.github.operagtx.hearthholm.core.Trait;
import io.github.operagtx.hearthholm.entity.MoodEntry;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** One settler: who they are, how they feel and why, their kit, and their profession. */
public final class SettlerScreen extends HhScreen {
    private Views.Settler view;
    private static final String[] SHIFTS = {"post", "day", "night", "always"};
    private boolean confirmDismiss;

    public SettlerScreen(Views.Settler view) {
        super(Component.translatable("gui.hearthholm.settler"), 384, 230);
        this.view = view;
    }

    public static void show(Views.Settler view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof SettlerScreen s && s.view.entityId() == view.entityId()) {
            s.view = view;
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new SettlerScreen(view));
        }
    }

    private void send(int action, String arg) {
        ClientPlayNetworking.send(new Payloads.SettlerAction(view.entityId(), action, arg));
    }

    @Override
    protected void init() {
        super.init();
        List<Profession> list = new ArrayList<>(Professions.REGISTRY.values());
        list.removeIf(Profession::promotionOnly);
        int cols = 5, rows = (list.size() + cols - 1) / cols;
        int x0 = left + 8, y0 = top + panelH - 24 - rows * 15;
        for (int i = 0; i < list.size(); i++) {
            Profession p = list.get(i);
            Component label = fitLabel(p.label(), 63);
            Button b = button(label, x0 + (i % cols) * 73, y0 + (i / cols) * 15, 71, 14, x -> send(Payloads.SettlerAction.SET_PROFESSION, p.id().toString()));
            b.active = !p.id().equals(view.profession());
            if (p != Professions.UNEMPLOYED) b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                    p.label().copy().append(": ").append(Component.translatable("gui.hearthholm.aptitude", stars(p.aptitude(view.profile()))))));
        }
        button(fitLabel(Component.translatable(confirmDismiss ? "gui.hearthholm.dismiss_confirm" : "gui.hearthholm.dismiss"), 94),
                left + panelW - 110, top + panelH - 22, 102, 16, b -> {
                    if (confirmDismiss) {
                        send(Payloads.SettlerAction.DISMISS, "");
                        onClose();
                    } else {
                        confirmDismiss = true;
                        rebuildWidgets();
                    }
                });
        if (view.hasRequest()) {
            Button reqBtn = button(fitLabel(Component.translatable("gui.hearthholm.request.open_btn"), 70),
                    left + panelW - 84, top + 6, 76, 14, b -> send(Payloads.SettlerAction.OPEN_REQUEST, ""));
            reqBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.request.open_tip")));
        }
        if (view.fighter()) {
            Component shift = Component.translatable("gui.hearthholm.shift", Component.translatable("option.hearthholm.shift." + SHIFTS[Math.floorMod(view.shift(), 4)]));
            Button sb = button(fitLabel(shift, 104), left + 178, top + 82, 112, 13, b -> send(Payloads.SettlerAction.SET_SHIFT, Integer.toString((view.shift() + 1) % 4)));
            sb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.shift_tip")));
        }
        // wave J2: the bottom row sizes its buttons to their labels (RU "Повысить до рыцаря" used to be cut); Dismiss keeps the right corner
        int by = top + panelH - 22, bx = left + 8, limit = left + panelW - 110 - 4;
        Component refresh = Component.translatable("gui.hearthholm.refresh"), invL = Component.translatable("gui.hearthholm.inventory"),
                promoteL = Component.translatable("gui.hearthholm.promote." + promoKey());
        int w1 = Math.max(56, font.width(refresh) + 12), w2 = Math.max(64, font.width(invL) + 12);
        int w3 = view.promotable() ? Math.min(limit - (bx + w1 + 4 + w2 + 4), font.width(promoteL) + 12) : 0;
        button(fitLabel(refresh, w1 - 8), bx, by, w1, 16, b -> send(Payloads.SettlerAction.REFRESH, ""));
        bx += w1 + 4;
        Button inv = button(fitLabel(invL, w2 - 8), bx, by, w2, 16, b -> send(Payloads.SettlerAction.INVENTORY, ""));
        inv.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.inventory_tip")));
        bx += w2 + 4;
        if (view.promotable()) {
            Button promote = button(fitLabel(promoteL, w3 - 8), bx, by, w3, 16, b -> send(Payloads.SettlerAction.PROMOTE, ""));
            promote.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.promote_tip." + promoKey())));
        }
    }

    /** Wave L1: which rank the Promote button leads to (texts {@code gui.hearthholm.promote.<key>}). */
    private String promoKey() {
        var p = io.github.operagtx.hearthholm.combat.Promotions.of(view.profession());
        return p == null ? "knight" : p.key();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8, y = top + 8;
        int rightEdge = left + panelW - 8;
        inset(g, x, y, 44, 44);
        face(g, view.profile().appearance(), view.profession(), x + 2, y + 2, 40);
        Profession p = Professions.get(view.profession());
        boolean devoted = view.profile().hasTrait(io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID);
        int nameMaxW = rightEdge - x - 52 - (view.hasRequest() ? 80 : 0);
        int nameX = x + 52;
        if (devoted) {
            g.text(font, "♥", nameX, y + 2, 0xFFFF8A7A, false);
            if (inside(mx, my, nameX, y + 1, 9, 10)) {
                io.github.operagtx.hearthholm.core.Traits.REGISTRY.get(io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID)
                        .ifPresent(dt -> g.setTooltipForNextFrame(font, dt.label().copy().append(" — ").append(dt.description()), mx, my));
            }
            nameX += 9;
            nameMaxW -= 9;
        }
        fitText(g, view.profile().fullName(), nameX, y + 2, nameMaxW, view.profile().legendary() ? 0xFFFFD35A : TITLE, mx, my);
        // row 2: profession + level on the left, status on the right (own columns, never overlapping)
        int colR = x + 190;
        fitText(g, p.label().copy().append(" · ").append(Component.translatable("gui.hearthholm.level", view.level())),
                x + 52, y + 13, colR - x - 52 - 6, 0xFF000000 | p.color(), mx, my);
        fitText(g, view.status(), colR, y + 13, rightEdge - colR, WARN, mx, my);
        if (view.nextXp() > 0) {
            bar(g, x + 52, y + 25, 86, 5, view.xp() / (float) view.nextXp(), 0xFF7FC24A);
            if (inside(mx, my, x + 52, y + 24, 86, 7)) g.setTooltipForNextFrame(font, Component.literal("XP " + view.xp() + " / " + view.nextXp()), mx, my);
        }
        int badgeX = x + 144;
        int badgeRoom = rightEdge - badgeX;
        if (view.mentorState() > 0 && badgeRoom > 24) {
            boolean app = view.mentorState() == 1;
            Component mLbl = Component.translatable(app ? "gui.hearthholm.mentorship.apprentice_badge" : "gui.hearthholm.mentorship.mentor_badge");
            int mw = Math.min(badgeRoom, font.width(mLbl) + 4);
            fitText(g, mLbl, badgeX, y + 23, mw, app ? 0xFF5CE1E6 : 0xFFFFD35A, mx, my);
            if (inside(mx, my, badgeX, y + 22, mw, 10)) {
                g.setTooltipForNextFrame(font, Component.translatable(app ? "gui.hearthholm.mentorship.apprentice_tip" : "gui.hearthholm.mentorship.mentor_tip", view.mentorPartner()), mx, my);
            }
            if (view.fallenMorale() && badgeRoom - mw - 6 > 40) {
                int fx = badgeX + mw + 6;
                int fRoom = rightEdge - fx;
                Component fLbl = Component.translatable("gui.hearthholm.fallen_morale.badge");
                fitText(g, fLbl, fx, y + 23, fRoom, 0xFFFFD35A, mx, my);
                if (inside(mx, my, fx, y + 22, fRoom, 10)) {
                    g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.fallen_morale.tip",
                            io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_DMG_PERCENT,
                            io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_ARMOR,
                            io.github.operagtx.hearthholm.core.Balance.MOOD_FOR_THE_FALLEN), mx, my);
                }
            }
        } else if (view.fallenMorale() && badgeRoom > 24) {
            Component fLbl = Component.translatable("gui.hearthholm.fallen_morale.badge");
            fitText(g, fLbl, badgeX, y + 23, badgeRoom, 0xFFFFD35A, mx, my);
            if (inside(mx, my, badgeX, y + 22, badgeRoom, 10)) {
                g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.fallen_morale.tip",
                        io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_DMG_PERCENT,
                        io.github.operagtx.hearthholm.core.Balance.FALLEN_COMRADES_ARMOR,
                        io.github.operagtx.hearthholm.core.Balance.MOOD_FOR_THE_FALLEN), mx, my);
            }
        }
        fitText(g, view.settlement(), x + 52, y + 34, colR - x - 52 - 6, DIM, mx, my);
        // closest friend and rival
        int rx = colR, ry = y + 34;
        int room = rightEdge - colR;
        if (view.friendValue() > 0 || view.rivalValue() < 0) {
            int half = view.friendValue() > 0 && view.rivalValue() < 0 ? room / 2 - 4 : room;
            if (view.friendValue() > 0) {
                Component f = Component.literal("♥ ").append(view.friend()).append(" +" + view.friendValue());
                fitText(g, f, rx, ry, half, GOOD, mx, my);
                if (inside(mx, my, rx, ry - 1, half, 10)) g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.friend"), mx, my);
                rx += half + 8;
            }
            if (view.rivalValue() < 0) {
                Component f = Component.literal("⚔ ").append(view.rival()).append(" " + view.rivalValue());
                fitText(g, f, rx, ry, rightEdge - rx, BAD, mx, my);
                if (inside(mx, my, rx, ry - 1, rightEdge - rx, 10)) g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.rival"), mx, my);
            }
        } else {
            fitText(g, Component.translatable("gui.hearthholm.no_relations"), rx, ry, room, DIM, mx, my);
        }

        // stats (left column)
        int colW = 156;
        int sy = top + 54;
        text(g, Component.translatable("gui.hearthholm.stats"), x, sy, TITLE);
        for (Stat st : Stat.values()) {
            sy += 10;
            text(g, fit(st.label(), 78), x, sy, DIM);
            bar(g, x + 82, sy + 1, 50, 6, view.profile().stat(st) / 10f, 0xFF8BB0D8);
            text(g, String.valueOf(view.profile().stat(st)), x + 136, sy, TEXT);
        }
        // traits: show "Devoted" first with warm highlight, fit cleanly below stats with tooltip for any overflow
        sy += 11;
        int tx = x;
        int traitLimit = x + colW + 8;
        List<Trait> orderedTraits = new ArrayList<>(view.profile().traitList());
        orderedTraits.sort((a, b) -> Boolean.compare(
                io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID.equals(b.id()),
                io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID.equals(a.id())));
        List<Trait> hidden = new ArrayList<>();
        for (Trait t : orderedTraits) {
            boolean isDev = io.github.operagtx.hearthholm.core.Traits.DEVOTED_ID.equals(t.id());
            Component disp = isDev ? Component.literal("♥ ").append(t.label()) : t.label();
            int troom = traitLimit - tx;
            if (troom < 22) {
                hidden.add(t);
                continue;
            }
            String name = fit(disp, troom);
            int w = font.width(name);
            text(g, name, tx, sy, isDev ? 0xFFFF9A76 : WARN);
            if (inside(mx, my, tx, sy - 1, w, 10)) g.setTooltipForNextFrame(font, t.description(), mx, my);
            tx += w + 6;
        }
        if (!hidden.isEmpty()) {
            text(g, "…", traitLimit - 6, sy, WARN);
            if (inside(mx, my, traitLimit - 8, sy - 1, 10, 10)) {
                net.minecraft.network.chat.MutableComponent tip = Component.empty();
                for (int k = 0; k < hidden.size(); k++) {
                    if (k > 0) tip.append(Component.literal(", "));
                    tip.append(hidden.get(k).label());
                }
                g.setTooltipForNextFrame(font, tip, mx, my);
            }
        }

        // needs + mood breakdown (right column)
        int nx = x + colW + 14, ny = top + 54;
        int lw = 66, bx = nx + lw + 4, bw = 76, vx = bx + bw + 4;
        text(g, fit(Component.translatable("gui.hearthholm.food"), lw), nx, ny, DIM);
        bar(g, bx, ny + 1, bw, 6, view.food() / 20f, 0xFFD08A3A);
        text(g, view.food() + "/20", vx, ny, TEXT);
        ny += 10;
        text(g, fit(Component.translatable("gui.hearthholm.health"), lw), nx, ny, DIM);
        bar(g, bx, ny + 1, bw, 6, view.maxHp() <= 0 ? 0 : view.hp() / (float) view.maxHp(), 0xFFD4504A);
        text(g, "HP " + view.hp() + "/" + view.maxHp(), vx, ny, view.hp() * 3 < view.maxHp() ? BAD : TEXT);
        ny += 10;
        text(g, fit(Component.translatable("gui.hearthholm.mood"), lw), nx, ny, DIM);
        bar(g, bx, ny + 1, bw, 6, (view.mood() + 100) / 200f, moodColor(view.mood()));
        text(g, moodFace(view.mood()) + " " + view.mood(), vx, ny, moodColor(view.mood()));
        ny += 12;
        if (view.fighter()) {
            fitText(g, Component.translatable(view.onDuty() ? "gui.hearthholm.on_duty" : "gui.hearthholm.off_duty"), left + 296, ny + 1, rightEdge - left - 296, view.onDuty() ? GOOD : DIM, mx, my);
            ny += 13;
        }
        int listBottom = top + panelH - 103;
        int valX = rightEdge - 22;
        if (!view.bed()) { fitText(g, Component.translatable("gui.hearthholm.no_bed"), nx, ny, rightEdge - nx, BAD, mx, my); ny += 10; }
        for (MoodEntry m : view.moods().stream().sorted(java.util.Comparator.comparingInt((MoodEntry e) -> -Math.abs(e.value()))).toList()) {
            if (ny + 9 > listBottom) break;
            fitText(g, m.label(), nx + 4, ny, valX - nx - 8, TEXT, mx, my);
            String v = (m.value() > 0 ? "+" : "") + m.value();
            text(g, v, rightEdge - font.width(v), ny, m.value() >= 0 ? GOOD : BAD);
            ny += 9;
        }

        // equipment + inventory
        int ix = left + 8, iy = top + panelH - 103;
        int i = 0;
        for (ItemStack st : view.equipment()) drawItem(g, st, ix + (i++) * 18, iy, mx, my);
        i = 0;
        for (ItemStack st : view.inventory()) {
            if (st.isEmpty()) continue;
            drawItem(g, st, ix + 100 + (i % 12) * 18, iy, mx, my);
            if (i >= 11) break;
            i++;
        }
    }

    private void drawItem(GuiGraphicsExtractor g, ItemStack st, int x, int y, int mx, int my) {
        g.fill(x, y, x + 17, y + 17, BG2);
        if (st.isEmpty()) return;
        g.item(st, x, y);
        g.itemDecorations(font, st, x, y);
        if (inside(mx, my, x, y, 17, 17)) g.setTooltipForNextFrame(font, st, mx, my);
    }
}
