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
    private boolean showPerks = true;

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

    private void perkRows() {
        var rows = io.github.operagtx.hearthholm.skills.PerkCard.rows(view);
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            Button b = button(fitLabel(row.label(), panelW - 26), left + 8, top + 68 + 19 * i,
                    panelW - 16, 17, press -> send(Payloads.SettlerAction.BUY_PERK, row.id()));
            b.active = row.available();
            b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(row.tip()));
        }
    }

    private void send(int action, String arg) {
        ClientPlayNetworking.send(new Payloads.SettlerAction(view.entityId(), action, arg));
    }

    @Override
    protected void init() {
        super.init();
        button(Component.translatable("gui.hearthholm.stats"), left + 8, top + 49, 76, 13,
                b -> { showPerks = false; rebuildWidgets(); }).active = showPerks;
        button(Component.translatable("gui.hearthholm.perks"), left + 88, top + 49, 76, 13,
                b -> { showPerks = true; rebuildWidgets(); }).active = !showPerks;
        if (showPerks) perkRows();
        boolean isChild = view.family().stage() == 0;
        if (!isChild && !view.family().retired()) {
            List<Profession> list = new ArrayList<>(Professions.REGISTRY.values());
            list.removeIf(Profession::promotionOnly);
            int cols = 5, rows = (list.size() + cols - 1) / cols;
            int x0 = left + 8, y0 = top + panelH - 23 - rows * 14;
            for (int i = 0; i < list.size(); i++) {
                Profession p = list.get(i);
                Component label = fitLabel(p.label(), 63);
                Button b = button(label, x0 + (i % cols) * 73, y0 + (i / cols) * 14, 71, 13, x -> send(Payloads.SettlerAction.SET_PROFESSION, p.id().toString()));
                b.active = !p.id().equals(view.profession());
                if (p != Professions.UNEMPLOYED) b.setTooltip(net.minecraft.client.gui.components.Tooltip.create(
                        p.label().copy().append(": ").append(Component.translatable("gui.hearthholm.aptitude", stars(p.aptitude(view.profile()))))));
            }
        }
        if (!isChild) {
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
        }
        if (view.hasRequest()) {
            Button reqBtn = button(fitLabel(Component.translatable("gui.hearthholm.request.open_btn"), 70),
                    left + panelW - 84, top + 6, 76, 14, b -> send(Payloads.SettlerAction.OPEN_REQUEST, ""));
            reqBtn.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.request.open_tip")));
        }
        if (view.companion() > 0) {   // wave R2: "With me!" / "Release"
            boolean with = view.companion() == 2;
            Button cb = button(fitLabel(Component.translatable(with ? "gui.hearthholm.companion_release" : "gui.hearthholm.companion"), 70),
                    left + panelW - 84, top + 22, 76, 14, b -> send(Payloads.SettlerAction.COMPANION, ""));
            cb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable(
                    with ? "gui.hearthholm.companion_release_tip" : view.fighter() ? "gui.hearthholm.companion_tip_fighter" : "gui.hearthholm.companion_tip_miner")));
        }
        if (view.fighter() && !showPerks) {
            Component shift = Component.translatable("gui.hearthholm.shift", Component.translatable("option.hearthholm.shift." + SHIFTS[Math.floorMod(view.shift(), 4)]));
            Button sb = button(fitLabel(shift, 104), left + 178, top + 114, 112, 13, b -> send(Payloads.SettlerAction.SET_SHIFT, Integer.toString((view.shift() + 1) % 4)));
            sb.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.shift_tip")));
        }
        // wave J2/N8: dynamic bottom button widths
        int by = top + panelH - 22, bx = left + 8, limit = isChild ? left + panelW - 8 : left + panelW - 110 - 4;
        Component refresh = Component.translatable("gui.hearthholm.refresh"), invL = Component.translatable("gui.hearthholm.inventory"),
                promoteL = Component.translatable("gui.hearthholm.promote." + promoKey()),
                retireL = Component.translatable("gui.hearthholm.retire");
        int w1 = Math.max(54, font.width(refresh) + 10), w2 = Math.max(62, font.width(invL) + 10);
        int w3 = view.promotable() ? Math.min(limit - (bx + w1 + 4 + w2 + 4), font.width(promoteL) + 10) : 0;
        button(fitLabel(refresh, w1 - 8), bx, by, w1, 16, b -> send(Payloads.SettlerAction.REFRESH, ""));
        bx += w1 + 4;
        Button inv = button(fitLabel(invL, w2 - 8), bx, by, w2, 16, b -> send(Payloads.SettlerAction.INVENTORY, ""));
        inv.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.inventory_tip")));
        bx += w2 + 4;
        if (view.promotable() && w3 > 16) {
            Button promote = button(fitLabel(promoteL, w3 - 8), bx, by, w3, 16, b -> send(Payloads.SettlerAction.PROMOTE, ""));
            promote.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.promote_tip." + promoKey())));
            bx += w3 + 4;
        }
        if (view.family().canRetire() && limit - bx >= 40) {
            int w4 = Math.min(limit - bx, Math.max(52, font.width(retireL) + 10));
            Button retire = button(fitLabel(retireL, w4 - 8), bx, by, w4, 16, b -> send(Payloads.SettlerAction.RETIRE, ""));
            retire.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.translatable("gui.hearthholm.retire_tip")));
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
        // row 2: profession + level (or Child countdown) on the left, status on the right
        int colR = x + 190;
        Views.FamilyInfo fam = view.family();
        Component row2Left = fam.stage() == 0
                ? Component.translatable("gui.hearthholm.child_role", fam.growDaysLeft())
                : fam.retired()
                ? Component.translatable("gui.hearthholm.retired_role")
                : p.label().copy().append(" · ").append(Component.translatable("gui.hearthholm.level", view.level()));
        int row2Color = fam.stage() == 0 ? 0xFF5CE1E6 : fam.retired() ? 0xFFD0D8E8 : (0xFF000000 | p.color());
        fitText(g, row2Left, x + 52, y + 13, colR - x - 52 - 6, row2Color, mx, my);
        fitText(g, view.status(), colR, y + 13, rightEdge - colR, WARN, mx, my);
        if (view.nextXp() > 0) {
            bar(g, x + 52, y + 25, 86, 5, view.xp() / (float) view.nextXp(), 0xFF7FC24A);
            if (inside(mx, my, x + 52, y + 24, 86, 7)) g.setTooltipForNextFrame(font, Component.literal("XP " + view.xp() + " / " + view.nextXp()), mx, my);
        }
        int badgeX = x + 144;
        boolean stealthed = Professions.isShooter(view.profession())
                && view.effectiveLevel() >= io.github.operagtx.hearthholm.core.Balance.ARCHER_STEALTH_LEVEL;
        if (stealthed && rightEdge - badgeX > 24) {
            Component sLbl = Component.translatable("gui.hearthholm.stealth.badge");
            int sw = Math.min(rightEdge - badgeX, font.width(sLbl) + 4);
            fitText(g, sLbl, badgeX, y + 23, sw, 0xFF7FD9E6, mx, my);
            if (inside(mx, my, badgeX, y + 22, sw, 10)) {
                g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.stealth.tip"), mx, my);
            }
            badgeX += sw + 6;
        }
        int badgeRoom = rightEdge - badgeX;
        if (view.mentorState() > 0 && badgeRoom > 24) {
            boolean app = view.mentorState() == 1;
            Component mLbl = Component.translatable(app ? "gui.hearthholm.mentorship.apprentice_badge" : "gui.hearthholm.mentorship.mentor_badge");
            int mw = Math.min(badgeRoom, font.width(mLbl) + 4);
            fitText(g, mLbl, badgeX, y + 23, mw, app ? 0xFF5CE1E6 : 0xFFFFD35A, mx, my);
            if (inside(mx, my, badgeX, y + 22, mw, 10)) {
                g.setTooltipForNextFrame(font, Component.translatable(app ? "gui.hearthholm.mentorship.apprentice_tip" : "gui.hearthholm.mentorship.mentor_tip", view.mentorPartner()), mx, my);
            }
            badgeX += mw + 6;
            badgeRoom = rightEdge - badgeX;
        }
        if (view.fallenMorale() && badgeRoom > 24) {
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

        if (!showPerks) {
        // stats (left column)
        int colW = 156;
        int sy = top + 51;
        sy += 2;
        for (Stat st : Stat.values()) {
            sy += 9;
            text(g, fit(st.label(), 78), x, sy, DIM);
            bar(g, x + 82, sy + 1, 50, 6, view.profile().stat(st) / 10f, 0xFF8BB0D8);
            text(g, String.valueOf(view.profile().stat(st)), x + 136, sy, TEXT);
        }
        // traits: show "Devoted" first with warm highlight, fit cleanly below stats with tooltip for any overflow
        sy += 9;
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
        int nx = x + colW + 14, ny = top + 51;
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
        ny += 11;
        if (view.fighter()) {
            fitText(g, Component.translatable(view.onDuty() ? "gui.hearthholm.on_duty" : "gui.hearthholm.off_duty"), left + 296, ny + 1, rightEdge - left - 296, view.onDuty() ? GOOD : DIM, mx, my);
            ny += 13;
        }
        int listBottom = fam.stage() == 0 ? top + 129 : top + 114;
        int valX = rightEdge - 22;
        if (!view.bed()) { fitText(g, Component.translatable("gui.hearthholm.no_bed"), nx, ny, rightEdge - nx, BAD, mx, my); ny += 10; }
        for (MoodEntry m : view.moods().stream().sorted(java.util.Comparator.comparingInt((MoodEntry e) -> -Math.abs(e.value()))).toList()) {
            if (ny + 9 > listBottom) break;
            fitText(g, m.label(), nx + 4, ny, valX - nx - 8, TEXT, mx, my);
            String v = (m.value() > 0 ? "+" : "") + m.value();
            text(g, v, rightEdge - font.width(v), ny, m.value() >= 0 ? GOOD : BAD);
            ny += 9;
        }

        }
        boolean isChild = fam.stage() == 0;
        // Wave N8: Family bar (for working adults/elders between stats/moods and inventory)
        if (!isChild && !fam.retired()) {
            drawFamilyBar(g, fam, x, top + 115, panelW - 16, mx, my);
        }

        // equipment + inventory
        int ix = left + 8, iy = top + 132;
        int i = 0;
        for (ItemStack st : view.equipment()) drawItem(g, st, ix + (i++) * 18, iy, mx, my);
        i = 0;
        for (ItemStack st : view.inventory()) {
            if (st.isEmpty()) continue;
            drawItem(g, st, ix + 100 + (i % 12) * 18, iy, mx, my);
            if (i >= 11) break;
            i++;
        }

        // Wave N8: Expanded Family card for children and retired elders (occupies unused profession area cleanly)
        if (isChild || fam.retired()) {
            drawExpandedFamilyCard(g, fam, x, top + 151, panelW - 16, mx, my);
        }
    }

    private Component stageLabel(Views.FamilyInfo fam) {
        if (fam.stage() == 0) return Component.translatable("gui.hearthholm.stage.child");
        if (fam.retired()) return Component.translatable("gui.hearthholm.stage.retired");
        if (fam.stage() == 2) return Component.translatable("gui.hearthholm.stage.elder");
        return Component.translatable("gui.hearthholm.stage.adult");
    }

    private static Component joinNames(List<Component> names) {
        if (names.isEmpty()) return Component.translatable("gui.hearthholm.family.none");
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        for (int i = 0; i < names.size(); i++) {
            if (i > 0) out.append(", ");
            out.append(names.get(i));
        }
        return out;
    }

    private List<Component> familyTooltip(Views.FamilyInfo fam) {
        List<Component> tip = new ArrayList<>();
        tip.add(Component.translatable("gui.hearthholm.family.stage_age", stageLabel(fam), fam.ageDays()));
        if (fam.stage() == 0) {
            tip.add(Component.translatable("gui.hearthholm.child_grow_full", fam.growDaysLeft()));
        } else if (!fam.partner().getString().isEmpty()) {
            tip.add(Component.translatable("gui.hearthholm.family.partner", fam.partner()));
        }
        if (!fam.parents().isEmpty()) {
            tip.add(Component.translatable("gui.hearthholm.family.parents", joinNames(fam.parents())));
        }
        if (!fam.children().isEmpty()) {
            tip.add(Component.translatable("gui.hearthholm.family.children", joinNames(fam.children())));
        }
        return tip;
    }

    private void drawFamilyBar(GuiGraphicsExtractor g, Views.FamilyInfo fam, int x, int y, int w, int mx, int my) {
        inset(g, x, y, w, 15);
        Component leftPart = Component.translatable("gui.hearthholm.family.header_line", stageLabel(fam), fam.ageDays());
        if (!fam.partner().getString().isEmpty()) {
            leftPart = leftPart.copy().append(" · ").append(Component.translatable("gui.hearthholm.family.partner", fam.partner()));
        }
        net.minecraft.network.chat.MutableComponent rightPart = Component.empty();
        if (!fam.parents().isEmpty()) {
            rightPart.append(Component.translatable("gui.hearthholm.family.parents", joinNames(fam.parents())));
        }
        if (!fam.children().isEmpty()) {
            if (!rightPart.getString().isEmpty()) rightPart.append(" · ");
            rightPart.append(Component.translatable("gui.hearthholm.family.children", joinNames(fam.children())));
        }
        if (rightPart.getString().isEmpty()) {
            fitText(g, leftPart, x + 6, y + 4, w - 12, TITLE, mx, my);
        } else {
            int half = (w - 18) / 2;
            fitText(g, leftPart, x + 6, y + 4, half, TITLE, mx, my);
            fitText(g, rightPart, x + 12 + half, y + 4, half, TEXT, mx, my);
        }
        if (inside(mx, my, x, y, w, 15)) {
            g.setTooltipForNextFrame(font, familyTooltip(fam).stream().map(Component::getVisualOrderText).toList(), mx, my);
        }
    }

    private void drawExpandedFamilyCard(GuiGraphicsExtractor g, Views.FamilyInfo fam, int x, int y, int w, int mx, int my) {
        inset(g, x, y, w, 52);
        fitText(g, Component.translatable("gui.hearthholm.family.card_title", stageLabel(fam), fam.ageDays()),
                x + 6, y + 5, w - 12, TITLE, mx, my);
        if (fam.stage() == 0) {
            fitText(g, Component.translatable("gui.hearthholm.child_grow_full", fam.growDaysLeft()),
                    x + 6, y + 17, w - 12, 0xFF5CE1E6, mx, my);
            fitText(g, Component.translatable("gui.hearthholm.family.parents", joinNames(fam.parents())),
                    x + 6, y + 29, w - 12, TEXT, mx, my);
            Component app = view.apprentice().getString().isEmpty()
                    ? Component.translatable("gui.hearthholm.child_note")
                    : view.apprentice();
            int appColor = app.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                    && tc.getKey().startsWith("gui.hearthholm.apprentice") && !tc.getKey().endsWith("_none")
                    ? 0xFFFFD35A : DIM;
            fitText(g, app, x + 6, y + 41, w - 12, appColor, mx, my);
        } else {
            Component line2 = fam.partner().getString().isEmpty()
                    ? Component.translatable("gui.hearthholm.family.parents", joinNames(fam.parents()))
                    : Component.translatable("gui.hearthholm.family.partner", fam.partner());
            fitText(g, line2, x + 6, y + 17, w - 12, TEXT, mx, my);
            fitText(g, Component.translatable("gui.hearthholm.family.children", joinNames(fam.children())),
                    x + 6, y + 29, w - 12, TEXT, mx, my);
            fitText(g, Component.translatable("gui.hearthholm.retired_note"),
                    x + 6, y + 41, w - 12, 0xFFD0D8E8, mx, my);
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
