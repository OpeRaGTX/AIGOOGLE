package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.expedition.Destinations;
import io.github.operagtx.hearthholm.expedition.Expedition;
import io.github.operagtx.hearthholm.expedition.ExpeditionResolver;
import io.github.operagtx.hearthholm.expedition.Expeditions;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Wave N9: Cartographer's Expedition Table screen.
 * Three tabs: Board (choose 1 of 3 destinations + up to 4 residents), Active (timers), Journal (last 5 runs).
 */
public final class ExpeditionScreen extends HhScreen {
    private static final int TAB_BOARD = 0, TAB_ACTIVE = 1, TAB_JOURNAL = 2;

    private Views.ExpeditionBoard view;
    private int tab = TAB_BOARD;
    private int selectedDest = 0;
    private final List<UUID> selectedMembers = new ArrayList<>();
    private int candidateScroll = 0;
    private int journalIndex = 0;

    public ExpeditionScreen(Views.ExpeditionBoard view) {
        super(Component.translatable("gui.hearthholm.expedition.title"), 400, 232);
        this.view = view;
    }

    public static void show(Views.ExpeditionBoard view) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof ExpeditionScreen s && s.view.tablePos().equals(view.tablePos())) {
            s.view = view;
            s.selectedMembers.removeIf(id -> view.candidates().stream().noneMatch(c -> c.uuid().equals(id)));
            s.selectedDest = Math.max(0, Math.min(s.selectedDest, Math.max(0, view.destinations().size() - 1)));
            s.journalIndex = Math.max(0, Math.min(s.journalIndex, Math.max(0, view.history().size() - 1)));
            s.rebuildWidgets();
        } else {
            mc.setScreenAndShow(new ExpeditionScreen(view));
        }
    }

    @Override
    protected void init() {
        super.init();
        int x = left + 8;
        int y = top + 20;

        Button bBoard = button(fitLabel(Component.translatable("gui.hearthholm.expedition.tab_board"), 86),
                x, y, 90, 16, b -> { tab = TAB_BOARD; rebuildWidgets(); });
        bBoard.active = tab != TAB_BOARD;

        Button bActive = button(fitLabel(Component.translatable("gui.hearthholm.expedition.tab_active", view.active().size()), 92),
                x + 94, y, 96, 16, b -> { tab = TAB_ACTIVE; rebuildWidgets(); });
        bActive.active = tab != TAB_ACTIVE;

        Button bJournal = button(fitLabel(Component.translatable("gui.hearthholm.expedition.tab_journal", view.history().size()), 92),
                x + 194, y, 96, 16, b -> { tab = TAB_JOURNAL; rebuildWidgets(); });
        bJournal.active = tab != TAB_JOURNAL;

        if (tab == TAB_BOARD) {
            Views.ExpeditionDest dest = currentDest();
            boolean slotsFree = view.active().size() < view.maxActive();
            boolean canDispatch = dest != null && dest.unlocked() && slotsFree && !selectedMembers.isEmpty();
            Button send = button(fitLabel(Component.translatable("gui.hearthholm.expedition.dispatch_btn"), 126),
                    left + 192, top + panelH - 24, 130, 16, b -> {
                        if (dest == null || selectedMembers.isEmpty()) return;
                        ClientPlayNetworking.send(new Payloads.DispatchExpedition(
                                view.tablePos(), dest.id(), List.copyOf(selectedMembers)));
                        selectedMembers.clear();
                    });
            send.active = canDispatch;
        } else if (tab == TAB_JOURNAL && view.history().size() > 1) {
            Button prev = button(Component.literal("<"), left + 8, top + panelH - 24, 24, 16, b -> {
                journalIndex = Math.max(0, journalIndex - 1);
                rebuildWidgets();
            });
            prev.active = journalIndex > 0;
            Button next = button(Component.literal(">"), left + 36, top + panelH - 24, 24, 16, b -> {
                journalIndex = Math.min(view.history().size() - 1, journalIndex + 1);
                rebuildWidgets();
            });
            next.active = journalIndex < view.history().size() - 1;
        }

        button(fitLabel(Component.translatable("gui.hearthholm.memorial.close_btn"), 64),
                left + panelW - 74, top + panelH - 24, 66, 16, b -> onClose());
    }

    private Views.ExpeditionDest currentDest() {
        if (view.destinations().isEmpty()) return null;
        int idx = Math.max(0, Math.min(selectedDest, view.destinations().size() - 1));
        return view.destinations().get(idx);
    }

    public void selectTab(int newTab) {
        this.tab = Math.max(0, Math.min(2, newTab));
        rebuildWidgets();
    }

    public void selectDest(int idx) {
        this.selectedDest = Math.max(0, Math.min(idx, Math.max(0, view.destinations().size() - 1)));
        rebuildWidgets();
    }

    public void toggleCandidate(UUID id) {
        if (selectedMembers.contains(id)) selectedMembers.remove(id);
        else if (selectedMembers.size() < Balance.EXPEDITION_MAX_PARTY) selectedMembers.add(id);
        rebuildWidgets();
    }

    public Views.ExpeditionBoard currentView() {
        return view;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8;
        int y = top + 7;
        text(g, Component.translatable("gui.hearthholm.expedition.title"), x, y, TITLE);
        Component topRight = Component.translatable("gui.hearthholm.expedition.header_info",
                view.active().size(), view.maxActive(), view.refreshDaysLeft());
        int rw = font.width(topRight);
        text(g, fit(topRight, 230), left + panelW - 8 - Math.min(rw, 230), y, DIM);

        switch (tab) {
            case TAB_BOARD -> drawBoard(g, mx, my);
            case TAB_ACTIVE -> drawActive(g, mx, my);
            case TAB_JOURNAL -> drawJournal(g, mx, my);
            default -> {}
        }
    }

    private void drawBoard(GuiGraphicsExtractor g, int mx, int my) {
        int lx = left + 8;
        int lw = 178;
        int cy = top + 42;

        if (view.destinations().isEmpty()) {
            inset(g, lx, cy, lw, 60);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.expedition.no_dests"), lx + 8, cy + 16, lw - 16, DIM);
        }

        for (int i = 0; i < view.destinations().size(); i++) {
            Views.ExpeditionDest vd = view.destinations().get(i);
            Destinations.Destination d = Destinations.byId(vd.id());
            boolean sel = i == selectedDest;
            inset(g, lx, cy, lw, 52);
            if (sel) g.outline(lx, cy, lw, 52, 0xFFFFD35A);

            Component title = d != null ? d.title() : Component.literal(vd.id());
            String stars = "★".repeat(Math.max(1, Math.min(5, vd.danger())));
            int sw = font.width(stars);
            text(g, stars, lx + lw - 6 - sw, cy + 5, 0xFFFFC857);
            fitText(g, title, lx + 6, cy + 5, lw - 14 - sw, vd.color(), mx, my);

            Component meta = Component.translatable("gui.hearthholm.expedition.dest_meta",
                    vd.durationDays(), vd.recommendedPower());
            fitText(g, meta, lx + 6, cy + 18, lw - 12, TEXT, mx, my);

            if (!vd.unlocked()) {
                Component req = Component.translatable("gui.hearthholm.expedition.need_tier", vd.minTier() + 1);
                fitText(g, req, lx + 6, cy + 31, lw - 12, BAD, mx, my);
            } else {
                Component lootHint = d != null ? d.lootHint() : Component.empty();
                fitText(g, lootHint, lx + 6, cy + 31, lw - 12, DIM, mx, my);
            }

            if (inside(mx, my, lx, cy, lw, 52) && d != null) {
                g.setTooltipForNextFrame(font, d.summary().copy().append("\n").append(d.lootHint()), mx, my);
            }
            cy += 55;
        }

        // Right column: Party summary & candidate roster
        int rx = left + 192;
        int rw = panelW - 200;
        Views.ExpeditionDest vd = currentDest();
        Destinations.Destination selDest = vd == null ? null : Destinations.byId(vd.id());

        inset(g, rx, top + 42, rw, 30);
        int totalPower = 0;
        for (Views.ExpeditionCandidate c : view.candidates()) {
            if (selectedMembers.contains(c.uuid()) && selDest != null) {
                totalPower += ExpeditionResolver.powerFor(c.profession(), c.level(), c.equipAndStats(), selDest);
            }
        }
        int chance = selDest != null && !selectedMembers.isEmpty()
                ? ExpeditionResolver.successChance(totalPower, selDest) : 0;
        int chanceColor = selectedMembers.isEmpty() ? DIM : (chance >= 70 ? GOOD : (chance >= 45 ? WARN : BAD));

        Component partyLine = Component.translatable("gui.hearthholm.expedition.party_count",
                selectedMembers.size(), Balance.EXPEDITION_MAX_PARTY, totalPower);
        fitText(g, partyLine, rx + 6, top + 46, rw - 12, TITLE, mx, my);

        Component chanceLine = selectedMembers.isEmpty()
                ? Component.translatable("gui.hearthholm.expedition.pick_members")
                : Component.translatable("gui.hearthholm.expedition.chance", chance,
                selDest != null ? selDest.recommendedPower() : 0);
        fitText(g, chanceLine, rx + 6, top + 58, rw - 12, chanceColor, mx, my);

        int ry = top + 76;
        int maxRows = 5;
        if (view.candidates().isEmpty()) {
            inset(g, rx, ry, rw, 108);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.expedition.no_candidates"),
                    rx + 8, ry + 26, rw - 16, DIM);
            return;
        }

        for (int i = candidateScroll; i < view.candidates().size() && i < candidateScroll + maxRows; i++, ry += 25) {
            Views.ExpeditionCandidate c = view.candidates().get(i);
            boolean picked = selectedMembers.contains(c.uuid());
            inset(g, rx, ry, rw, 23);
            if (picked) g.outline(rx, ry, rw, 23, GOOD);

            face(g, c.profile().appearance(), c.profession(), rx + 3, ry + 3, 17);
            Profession prof = Professions.get(c.profession());
            int power = selDest != null ? ExpeditionResolver.powerFor(c.profession(), c.level(), c.equipAndStats(), selDest) : 0;
            boolean favored = selDest != null && selDest.favors(c.profession());

            String mark = picked ? "[✓]" : "[+]";
            int markW = font.width(mark);
            text(g, mark, rx + rw - 5 - markW, ry + 7, picked ? GOOD : DIM);

            Component powerComp = Component.translatable("gui.hearthholm.expedition.power_short", power);
            int pw = font.width(powerComp);
            text(g, powerComp, rx + rw - 10 - markW - pw, ry + 7, favored ? 0xFFFFD35A : TEXT);

            int textMax = rw - 38 - markW - pw;
            fitText(g, c.profile().listName(), rx + 24, ry + 3, textMax, TITLE, mx, my);
            Component sub = prof.label().copy().withColor(prof.color())
                    .append(" · ").append(Component.translatable("gui.hearthholm.level", c.level()));
            fitText(g, sub, rx + 24, ry + 13, textMax, TEXT, mx, my);
        }

        if (view.candidates().size() > maxRows) {
            String scrollStr = (candidateScroll + 1) + "-" + Math.min(view.candidates().size(), candidateScroll + maxRows)
                    + "/" + view.candidates().size();
            text(g, scrollStr, rx + rw - 38, top + panelH - 36, DIM);
        }
    }

    private void drawActive(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8;
        int w = panelW - 16;
        int y = top + 42;
        if (view.active().isEmpty()) {
            inset(g, x, y, w, 68);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.expedition.none_active"),
                    x + 12, y + 22, w - 24, DIM);
            return;
        }
        for (int i = 0; i < view.active().size() && i < 2; i++, y += 80) {
            Views.ActiveExpedition a = view.active().get(i);
            Destinations.Destination d = Destinations.byId(a.destination());
            inset(g, x, y, w, 74);
            Component title = d != null ? d.title() : Component.literal(a.destination());
            Component st = Component.translatable(a.state() == Expedition.STATE_GATHERING
                    ? "gui.hearthholm.expedition.state_gathering"
                    : "gui.hearthholm.expedition.state_away");
            int stW = font.width(st);
            text(g, st, x + w - 8 - stW, y + 6, a.state() == Expedition.STATE_GATHERING ? WARN : GOOD);
            fitText(g, title, x + 8, y + 6, w - 20 - stW, d != null ? d.color() : TITLE, mx, my);

            Component eta = Component.translatable("gui.hearthholm.expedition.eta_line",
                    Expeditions.formatEta(a.remainingTicks()));
            fitText(g, eta, x + 8, y + 20, w - 16, TEXT, mx, my);

            float progress = 1f - Math.max(0f, Math.min(1f, a.remainingTicks() / (float) Math.max(1L, a.totalTicks())));
            bar(g, x + 8, y + 33, w - 16, 7, progress, GOOD);

            Component squad = Component.translatable("gui.hearthholm.expedition.squad_line",
                    String.join(", ", a.memberNames()));
            fitText(g, squad, x + 8, y + 48, w - 16, DIM, mx, my);
        }
    }

    private void drawJournal(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + 8;
        int w = panelW - 16;
        int y = top + 42;
        if (view.history().isEmpty()) {
            inset(g, x, y, w, 68);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.expedition.journal_empty"),
                    x + 12, y + 22, w - 24, DIM);
            return;
        }
        int idx = Math.max(0, Math.min(journalIndex, view.history().size() - 1));
        Expedition.HistoryEntry h = view.history().get(idx);
        Destinations.Destination d = Destinations.byId(h.destination());
        inset(g, x, y, w, 158);

        Component title = d != null ? d.title() : Component.literal(h.destination());
        Component resultLbl = Component.translatable(h.success()
                ? "gui.hearthholm.expedition.res_success"
                : "gui.hearthholm.expedition.res_fail");
        int rw = font.width(resultLbl);
        text(g, resultLbl, x + w - 8 - rw, y + 6, h.success() ? GOOD : BAD);
        fitText(g, title, x + 8, y + 6, w - 22 - rw, d != null ? d.color() : TITLE, mx, my);

        Component partyLine = Component.translatable("gui.hearthholm.expedition.journal_party",
                String.join(", ", h.memberNames()), h.xpEach());
        fitText(g, partyLine, x + 8, y + 19, w - 16, TEXT, mx, my);

        int ey = y + 32;
        if (!h.fallenName().isEmpty()) {
            fitText(g, Component.translatable("gui.hearthholm.expedition.journal_fallen", h.fallenName()),
                    x + 8, ey, w - 16, BAD, mx, my);
            ey += 12;
        }

        int boxH = Math.max(48, 92 - (ey - (y + 32)));
        inset(g, x + 6, ey, w - 12, boxH);
        int ly = ey + 5;
        for (int i = 0; i < h.events().size() && ly + 10 <= ey + boxH - 4; i++, ly += 14) {
            fitText(g, Component.literal("• ").append(h.events().get(i)), x + 11, ly, w - 22, TEXT, mx, my);
        }

        // Loot items bar at the bottom of the journal card
        int iy = y + 132;
        text(g, Component.translatable("gui.hearthholm.expedition.journal_loot"), x + 8, iy + 4, TITLE);
        int ix = x + 66;
        if (h.lootSummary().isEmpty()) {
            text(g, Component.translatable("gui.hearthholm.expedition.journal_no_loot"), ix, iy + 4, DIM);
        } else {
            for (ItemStack st : h.lootSummary()) {
                if (ix + 20 > x + w - 6) break;
                inset(g, ix - 1, iy - 1, 18, 18);
                g.item(st, ix, iy);
                if (st.getCount() > 1) g.itemDecorations(font, st, ix, iy);
                if (inside(mx, my, ix - 1, iy - 1, 18, 18)) {
                    g.setTooltipForNextFrame(font, st, mx, my);
                }
                ix += 21;
            }
        }

        if (view.history().size() > 1) {
            text(g, (idx + 1) + " / " + view.history().size(), left + 68, top + panelH - 19, DIM);
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (tab == TAB_BOARD) {
            int lx = left + 8;
            int cy = top + 42;
            for (int i = 0; i < view.destinations().size(); i++, cy += 55) {
                if (inside(e.x(), e.y(), lx, cy, 178, 52)) {
                    selectedDest = i;
                    rebuildWidgets();
                    return true;
                }
            }
            int rx = left + 192;
            int rw = panelW - 200;
            int ry = top + 76;
            for (int i = candidateScroll; i < view.candidates().size() && i < candidateScroll + 5; i++, ry += 25) {
                if (inside(e.x(), e.y(), rx, ry, rw, 23)) {
                    UUID id = view.candidates().get(i).uuid();
                    if (selectedMembers.contains(id)) {
                        selectedMembers.remove(id);
                    } else if (selectedMembers.size() < Balance.EXPEDITION_MAX_PARTY) {
                        selectedMembers.add(id);
                    }
                    rebuildWidgets();
                    return true;
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (tab == TAB_BOARD && view.candidates().size() > 5) {
            candidateScroll = Math.max(0, Math.min(view.candidates().size() - 5, candidateScroll - (int) Math.signum(sy)));
            return true;
        }
        if (tab == TAB_JOURNAL && view.history().size() > 1) {
            journalIndex = Math.max(0, Math.min(view.history().size() - 1, journalIndex - (int) Math.signum(sy)));
            rebuildWidgets();
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }
}
