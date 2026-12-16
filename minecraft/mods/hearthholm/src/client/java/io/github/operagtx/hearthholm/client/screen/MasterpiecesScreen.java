package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.crafting.MasterpieceData;
import io.github.operagtx.hearthholm.crafting.Masterpieces;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesAction;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesData;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesData.Entry;
import io.github.operagtx.hearthholm.network.Payloads.MasterpiecesData.GiftTarget;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Wave T2: Town Hall treasury screen. Displays created masterpieces in a grid with inspect card,
 * exhibition toggle, resident gifting, player withdrawal, and caravan/fair selling.
 */
public final class MasterpiecesScreen extends HhScreen {
    private static final int GRID_COLS = 6, GRID_ROWS = 3;
    private static final int CELL = 24, GAP = 3;
    private static final int GX = 8, GY = 43, GW = 174, GH = 98;
    private static final int RX = 188, RY = 43, RW = 224, RH = 182;
    private static final int GIFT_ROWS = 5;

    private MasterpiecesData data;
    private int selected;
    private boolean giftMode;
    private int giftScroll;

    public MasterpiecesScreen(MasterpiecesData data) {
        super(Component.translatable("gui.hearthholm.masterpieces_title", data.settlementName()), 420, 232);
        this.data = data;
    }

    public static void show(MasterpiecesData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof MasterpiecesScreen s && s.data.desk().equals(data.desk())) {
            s.update(data);
        } else {
            mc.setScreenAndShow(new MasterpiecesScreen(data));
        }
    }

    private void update(MasterpiecesData d) {
        this.data = d;
        if (d.items().isEmpty()) {
            selected = 0;
            giftMode = false;
        } else if (selected >= d.items().size()) {
            selected = d.items().size() - 1;
            giftMode = false;
        }
        giftScroll = 0;
        rebuildWidgets();
    }

    public MasterpiecesData data() {
        return data;
    }

    public int selectedIndex() {
        return selected;
    }

    public boolean inGiftMode() {
        return giftMode;
    }

    /** Screen coordinates of the center of grid slot {@code index} (used by playtest cursor hover checks). */
    public int[] gridCellCenter(int index) {
        int gx0 = left + GX + (GW - (GRID_COLS * CELL + (GRID_COLS - 1) * GAP)) / 2;
        int gy0 = top + GY + (GH - (GRID_ROWS * CELL + (GRID_ROWS - 1) * GAP)) / 2;
        int col = index % GRID_COLS;
        int row = index / GRID_COLS;
        int cx = gx0 + col * (CELL + GAP);
        int cy = gy0 + row * (CELL + GAP);
        return new int[]{cx + CELL / 2, cy + CELL / 2};
    }

    private int exhibitedCount() {
        int n = 0;
        for (Entry e : data.items()) if (e.exhibited()) n++;
        return n;
    }

    private void sendAction(int action, java.util.UUID residentId) {
        io.github.operagtx.hearthholm.client.ClientNet.send(new MasterpiecesAction(data.desk(), action, selected, residentId));
    }

    @Override
    protected void init() {
        super.init();
        if (data.items().isEmpty()) {
            giftMode = false;
            return;
        }
        selected = Math.max(0, Math.min(selected, data.items().size() - 1));
        Entry sel = data.items().get(selected);

        if (giftMode) {
            button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_back"), 74),
                    left + panelW - 88, top + 42, 78, 16, b -> {
                        giftMode = false;
                        rebuildWidgets();
                    });
            List<GiftTarget> targets = sel.gifts();
            int maxScroll = Math.max(0, targets.size() - GIFT_ROWS);
            giftScroll = Math.max(0, Math.min(giftScroll, maxScroll));
            int y = top + 64;
            for (int i = giftScroll; i < targets.size() && i < giftScroll + GIFT_ROWS; i++, y += 29) {
                GiftTarget gt = targets.get(i);
                Profession prof = Professions.get(gt.profession());
                Component rowLabel = fitLabel(
                        Component.literal(gt.name() + " · " + prof.label().getString() + " (" + gt.level() + ")"),
                        panelW - 60);
                button(rowLabel, left + 38, y + 3, panelW - 50, 20, b -> {
                    giftMode = false;
                    sendAction(MasterpiecesAction.GIFT, gt.id());
                });
            }
            return;
        }

        int rx = left + RX;
        int ry = top + RY;
        int exhibited = exhibitedCount();

        if (sel.exhibited()) {
            button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_unexhibit"), RW - 20),
                    rx + 8, ry + 102, RW - 16, 18,
                    b -> sendAction(MasterpiecesAction.UNEXHIBIT, null));
        } else {
            Button exBtn = button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_exhibit"), RW - 20),
                    rx + 8, ry + 102, RW - 16, 18,
                    b -> sendAction(MasterpiecesAction.EXHIBIT, null));
            if (exhibited >= Balance.MASTERPIECE_EXHIBIT_MAX) {
                exBtn.active = false;
                exBtn.setTooltip(Tooltip.create(Component.translatable(
                        "message.hearthholm.masterpiece_exhibit_full", Balance.MASTERPIECE_EXHIBIT_MAX)));
            }
        }

        Button giftBtn = button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_gift"), RW - 20),
                rx + 8, ry + 124, RW - 16, 18, b -> {
                    giftMode = true;
                    giftScroll = 0;
                    rebuildWidgets();
                });
        if (sel.gifts().isEmpty()) {
            giftBtn.active = false;
            giftBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.masterpiece_gift_none")));
        }

        button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_take"), 74),
                rx + 8, ry + 146, 80, 18,
                b -> sendAction(MasterpiecesAction.TAKE, null));

        Button sellBtn = button(fitLabel(Component.translatable("gui.hearthholm.masterpiece_sell", sel.sellPrice()), RW - 106),
                rx + 92, ry + 146, RW - 100, 18,
                b -> sendAction(MasterpiecesAction.SELL, null));
        sellBtn.active = data.canSell();
        if (!data.canSell()) {
            sellBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.masterpiece_sell_closed")));
        }
    }

    @Override
    public List<String> truncatedLabels() {
        List<String> out = new java.util.ArrayList<>();
        String giftText = Component.translatable("gui.hearthholm.masterpiece_gift").getString();
        for (var c : children()) {
            if (c instanceof Button b) {
                String msg = b.getMessage().getString();
                boolean realCut = msg.endsWith("…")
                        && (!msg.equals(giftText) || font.width(msg) > b.getWidth() - 4);
                if (realCut) out.add(msg);
            }
        }
        return out;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (event.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && !giftMode && !data.items().isEmpty()) {
            double mx = event.x();
            double my = event.y();
            int gx0 = left + GX + (GW - (GRID_COLS * CELL + (GRID_COLS - 1) * GAP)) / 2;
            int gy0 = top + GY + (GH - (GRID_ROWS * CELL + (GRID_ROWS - 1) * GAP)) / 2;
            for (int i = 0; i < data.items().size() && i < GRID_COLS * GRID_ROWS; i++) {
                int cx = gx0 + (i % GRID_COLS) * (CELL + GAP);
                int cy = gy0 + (i / GRID_COLS) * (CELL + GAP);
                if (inside(mx, my, cx, cy, CELL, CELL)) {
                    if (selected != i) {
                        selected = i;
                        rebuildWidgets();
                    }
                    return true;
                }
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (giftMode && !data.items().isEmpty()) {
            List<GiftTarget> targets = data.items().get(selected).gifts();
            int maxScroll = Math.max(0, targets.size() - GIFT_ROWS);
            int next = Math.max(0, Math.min(maxScroll, giftScroll - (int) Math.signum(sy)));
            if (next != giftScroll) {
                giftScroll = next;
                rebuildWidgets();
            }
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        fitText(g, title, left + 10, top + 6, panelW - 20, TITLE, mx, my);

        int exhibited = exhibitedCount();
        Component totalLbl = Component.translatable("gui.hearthholm.masterpieces_count",
                data.items().size(), Balance.MASTERPIECE_TREASURY_MAX);
        Component exLbl = Component.translatable("gui.hearthholm.exhibited_count",
                exhibited, Balance.MASTERPIECE_EXHIBIT_MAX);
        fitText(g, totalLbl, left + 10, top + 19, 196, TEXT, mx, my);
        int exColor = exhibited > 0 ? 0xFFFFD35A : DIM;
        fitText(g, exLbl, left + 214, top + 19, 196, exColor, mx, my);
        fitText(g, Component.translatable("gui.hearthholm.exhibit_help"), left + 10, top + 30, panelW - 20, DIM, mx, my);

        if (data.items().isEmpty()) {
            inset(g, left + 10, top + 44, panelW - 20, 178);
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.masterpieces_empty"),
                    left + 24, top + 116, panelW - 48, DIM);
            return;
        }

        selected = Math.max(0, Math.min(selected, data.items().size() - 1));
        Entry sel = data.items().get(selected);

        if (giftMode) {
            Component ask = Component.translatable("gui.hearthholm.masterpiece_gift_title", sel.stack().getHoverName());
            fitText(g, ask, left + 10, top + 45, panelW - 102, TITLE, mx, my);
            List<GiftTarget> targets = sel.gifts();
            if (targets.isEmpty()) {
                inset(g, left + 10, top + 64, panelW - 20, 152);
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.masterpiece_gift_none"),
                        left + 24, top + 128, panelW - 48, DIM);
            } else {
                int y = top + 64;
                for (int i = giftScroll; i < targets.size() && i < giftScroll + GIFT_ROWS; i++, y += 29) {
                    GiftTarget gt = targets.get(i);
                    inset(g, left + 10, y, panelW - 20, 26);
                    face(g, gt.id().hashCode() & 0x7fffffff, gt.profession(), left + 14, y + 3, 20);
                }
            }
            return;
        }

        // Left top: 6x3 masterpiece grid
        inset(g, left + GX, top + GY, GW, GH);
        int gx0 = left + GX + (GW - (GRID_COLS * CELL + (GRID_COLS - 1) * GAP)) / 2;
        int gy0 = top + GY + (GH - (GRID_ROWS * CELL + (GRID_ROWS - 1) * GAP)) / 2;
        for (int i = 0; i < GRID_COLS * GRID_ROWS; i++) {
            int cx = gx0 + (i % GRID_COLS) * (CELL + GAP);
            int cy = gy0 + (i / GRID_COLS) * (CELL + GAP);
            boolean hasItem = i < data.items().size();
            boolean isExhibited = hasItem && data.items().get(i).exhibited();
            g.fill(cx, cy, cx + CELL, cy + CELL, isExhibited ? 0xFF2A3340 : 0xFF0E1218);
            g.outline(cx, cy, CELL, CELL, isExhibited ? 0xFFFFD35A : TRIM_DARK);
            if (hasItem) {
                Entry e = data.items().get(i);
                g.item(e.stack(), cx + 4, cy + 4);
                g.itemDecorations(font, e.stack(), cx + 4, cy + 4);
                if (isExhibited) {
                    g.text(font, "★", cx + CELL - 7, cy + 1, 0xFFFFD35A, false);
                }
                if (i == selected) {
                    g.outline(cx - 1, cy - 1, CELL + 2, CELL + 2, 0xFFFFD35A);
                }
                if (inside(mx, my, cx, cy, CELL, CELL)) {
                    g.setTooltipForNextFrame(font, e.stack(), mx, my);
                }
            }
        }

        // Left bottom: status & trading availability note
        inset(g, left + GX, top + 145, GW, 80);
        int ny = top + 152;
        if (sel.exhibited()) {
            g.text(font, "★ " + exLbl.getString(), left + GX + 7, ny, 0xFFFFD35A, false);
            ny += 14;
        }
        if (!data.canSell()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.masterpiece_sell_closed"),
                    left + GX + 7, ny, GW - 14, DIM);
        } else {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.masterpiece_sell", sel.sellPrice()),
                    left + GX + 7, ny, GW - 14, GOOD);
        }

        // Right card: selected masterpiece inspection
        int rx = left + RX;
        int ry = top + RY;
        inset(g, rx, ry, RW, RH);

        boolean selEx = sel.exhibited();
        g.fill(rx + 8, ry + 8, rx + 36, ry + 36, selEx ? 0xFF2A3340 : 0xFF0E1218);
        g.outline(rx + 8, ry + 8, 28, 28, selEx ? 0xFFFFD35A : TRIM_DARK);
        g.item(sel.stack(), rx + 14, ry + 14);
        g.itemDecorations(font, sel.stack(), rx + 14, ry + 14);
        if (inside(mx, my, rx + 8, ry + 8, 28, 28)) {
            g.setTooltipForNextFrame(font, sel.stack(), mx, my);
        }

        var nameLines = font.split(sel.stack().getHoverName(), RW - 50);
        int nameY = ry + 9;
        for (int i = 0; i < Math.min(2, nameLines.size()); i++) {
            g.text(font, nameLines.get(i), rx + 42, nameY + i * 10, 0xFFE8A4FF, false);
        }
        if (nameLines.size() > 2 && inside(mx, my, rx + 42, ry + 8, RW - 50, 22)) {
            g.setTooltipForNextFrame(font, sel.stack().getHoverName(), mx, my);
        }

        Masterpieces.Category cat = Masterpieces.categoryOf(sel.stack());
        if (cat != null) {
            Component catLbl = Component.translatable("masterpiece.hearthholm.category." + cat.key());
            fitText(g, catLbl, rx + 42, ry + 30, RW - 50, WARN, mx, my);
        }
        g.fill(rx + 8, ry + 42, rx + RW - 8, ry + 43, TRIM_DARK);

        MasterpieceData md = Masterpieces.data(sel.stack());
        if (md != null) {
            Identifier profId = Identifier.tryParse(md.profession());
            Profession prof = profId != null ? Professions.get(profId) : Professions.UNEMPLOYED;
            fitText(g, Component.translatable("gui.hearthholm.masterpiece_maker", md.makerName(), prof.label()),
                    rx + 8, ry + 48, RW - 16, TEXT, mx, my);

            Seasons.Season madeSeason = Seasons.seasonForDay(md.day());
            int madeYear = Seasons.yearForDay(md.day());
            fitText(g, Component.translatable("gui.hearthholm.masterpiece_made", madeSeason.label(), madeYear),
                    rx + 8, ry + 60, RW - 16, DIM, mx, my);
        }
        if (cat != null) {
            var bonusLines = font.split(Component.translatable("masterpiece.hearthholm.lore_" + cat.key()), RW - 16);
            for (int i = 0; i < Math.min(2, bonusLines.size()); i++) {
                g.text(font, bonusLines.get(i), rx + 8, ry + 73 + i * 10, GOOD, false);
            }
        }
    }
}
