package io.github.operagtx.hearthholm.client.screen;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.settlement.RoadLink;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Wave T3: Town Hall roads and neighbours screen — inter-town roads, convoy flags/history, and allied villages. */
public final class RoadsScreen extends HhScreen {
    private static final int LX = 8, LY = 26, LW = 144, LH = 198, ROW_H = 23;
    private static final int RX = 158, RY = 26, RW = 254, RH = 198;

    private Payloads.RoadsData data;
    private final @Nullable Screen parent;
    private int selected;
    private int scroll;
    private boolean confirmClose;

    private record ListRow(boolean header, boolean town, int index, Component title, Component sub, int subColor) {}

    public RoadsScreen(Payloads.RoadsData data, @Nullable Screen parent) {
        super(Component.translatable("gui.hearthholm.roads_title", data.townName()), 420, 232);
        this.data = data;
        this.parent = parent;
    }

    public static void show(Payloads.RoadsData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof RoadsScreen rs && rs.data.desk().equals(data.desk())) {
            rs.update(data);
        } else {
            Screen back = mc.gui.screen() instanceof TownHallScreen th ? th : null;
            mc.setScreenAndShow(new RoadsScreen(data, back));
        }
    }

    private void update(Payloads.RoadsData next) {
        this.data = next;
        this.confirmClose = false;
        int total = next.towns().size() + next.villages().size();
        if (total == 0) selected = 0;
        else if (selected >= total) selected = total - 1;
        rebuildWidgets();
    }

    public Payloads.RoadsData data() {
        return data;
    }

    private void sendAction(java.util.UUID other, int action, int arg) {
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.RoadsAction(data.desk(), other, action, arg));
    }

    private List<ListRow> buildRows() {
        List<ListRow> rows = new ArrayList<>();
        if (!data.towns().isEmpty()) {
            rows.add(new ListRow(true, true, -1, Component.translatable("gui.hearthholm.roads_towns"), Component.empty(), TITLE));
            for (int i = 0; i < data.towns().size(); i++) {
                Payloads.RoadsData.TownEntry t = data.towns().get(i);
                Component status = t.linked() ? Component.translatable("gui.hearthholm.road_status_built")
                        : t.relocating() ? Component.translatable("gui.hearthholm.road_status_relocating")
                        : t.atLimit() || t.otherAtLimit() ? Component.translatable("gui.hearthholm.road_status_limit")
                        : Component.translatable("gui.hearthholm.road_status_none");
                int color = t.linked() ? GOOD : (t.relocating() || t.atLimit() || t.otherAtLimit()) ? BAD : DIM;
                rows.add(new ListRow(false, true, i, t.name(),
                        Component.translatable("gui.hearthholm.road_list_line", t.distance(), status), color));
            }
        }
        if (!data.villages().isEmpty()) {
            rows.add(new ListRow(true, false, -1, Component.translatable("gui.hearthholm.roads_villages"), Component.empty(), TITLE));
            for (int i = 0; i < data.villages().size(); i++) {
                Payloads.RoadsData.VillageEntry v = data.villages().get(i);
                Component sub = v.allied()
                        ? Component.literal("★ ").append(Component.translatable("gui.hearthholm.village_rel", v.relation()))
                        : Component.translatable("gui.hearthholm.village_rel", v.relation());
                rows.add(new ListRow(false, false, i, v.name(), sub, v.allied() ? GOOD : TEXT));
            }
        }
        return rows;
    }

    @Override
    protected void init() {
        super.init();
        if (parent != null) {
            button(fitLabel(Component.translatable("gui.hearthholm.roads_back"), 76),
                    left + panelW - 88, top + 6, 80, 15,
                    b -> minecraft.setScreenAndShow(parent));
        }
        int total = data.towns().size() + data.villages().size();
        if (total == 0) return;
        selected = Math.max(0, Math.min(selected, total - 1));

        if (selected < data.towns().size()) {
            Payloads.RoadsData.TownEntry t = data.towns().get(selected);
            int bx = left + RX + 6;
            int bw = RW - 12;
            if (!t.linked()) {
                Button buildBtn = button(fitLabel(Component.translatable("gui.hearthholm.road_build"), bw - 4),
                        bx, top + RY + 80, bw, 18,
                        b -> sendAction(t.id(), Payloads.RoadsAction.BUILD, 0));
                buildBtn.active = !t.relocating() && !t.atLimit() && !t.otherAtLimit()
                        && t.stoneHave() >= t.stoneNeed() && t.marksHave() >= t.marksNeed();
            } else {
                addFlagButton(t, RoadLink.CONVOY_FOOD, "gui.hearthholm.road_flag_food", bx, top + RY + 32, bw);
                addFlagButton(t, RoadLink.CONVOY_GOODS, "gui.hearthholm.road_flag_goods", bx, top + RY + 49, bw);
                addFlagButton(t, RoadLink.MIGRATION, "gui.hearthholm.road_flag_migration", bx, top + RY + 66, bw);

                Button closeBtn = button(fitLabel(Component.translatable("gui.hearthholm.road_close"), bw - 4),
                        bx, top + RY + 85, bw, 16, b -> {
                            if (confirmClose) {
                                confirmClose = false;
                                sendAction(t.id(), Payloads.RoadsAction.CLOSE, 0);
                            } else {
                                confirmClose = true;
                                rebuildWidgets();
                            }
                        });
                closeBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.road_close_confirm")));
            }
        }
    }

    private void addFlagButton(Payloads.RoadsData.TownEntry t, int bit, String key, int x, int y, int w) {
        boolean on = (t.flags() & bit) != 0;
        Component label = Component.literal(on ? "✔ " : "• ")
                .append(Component.translatable(key))
                .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        button(fitLabel(label, w - 4), x, y, w, 15,
                b -> sendAction(t.id(), Payloads.RoadsAction.TOGGLE_FLAG, bit));
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractBackground(g, mx, my, pt);
        inset(g, left + LX, top + LY, LW, LH);
        inset(g, left + RX, top + RY, RW, RH);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        super.extractRenderState(g, mx, my, pt);
        text(g, title, left + 10, top + 9, TITLE);

        List<ListRow> rows = buildRows();
        if (rows.isEmpty()) {
            g.textWithWordWrap(font, Component.translatable("gui.hearthholm.roads_empty"),
                    left + RX + 10, top + RY + 20, RW - 20, DIM);
            return;
        }

        int maxVis = LH / ROW_H;
        int maxScroll = Math.max(0, rows.size() - maxVis);
        scroll = Math.max(0, Math.min(scroll, maxScroll));

        int y = top + LY + 4;
        for (int i = scroll; i < rows.size() && i < scroll + maxVis; i++, y += ROW_H) {
            ListRow row = rows.get(i);
            if (row.header()) {
                text(g, row.title(), left + LX + 5, y + 7, TITLE);
                continue;
            }
            int globalIdx = row.town() ? row.index() : data.towns().size() + row.index();
            boolean sel = globalIdx == selected;
            inset(g, left + LX + 3, y, LW - 6, ROW_H - 2);
            if (sel) g.outline(left + LX + 3, y, LW - 6, ROW_H - 2, 0xFFFFD35A);
            fitText(g, row.title(), left + LX + 7, y + 2, LW - 14, sel ? TITLE : TEXT, mx, my);
            fitText(g, row.sub(), left + LX + 7, y + 11, LW - 14, row.subColor(), mx, my);
        }

        drawRightCard(g, mx, my);
    }

    private void drawRightCard(GuiGraphicsExtractor g, int mx, int my) {
        int x = left + RX + 6;
        int y = top + RY + 6;
        int w = RW - 12;

        if (selected < data.towns().size()) {
            Payloads.RoadsData.TownEntry t = data.towns().get(selected);
            fitText(g, t.name(), x, y, w, TITLE, mx, my);
            fitText(g, Component.translatable("gui.hearthholm.road_distance", t.distance()), x, y + 11, w, TEXT, mx, my);

            if (!t.linked()) {
                Component cost = Component.translatable("gui.hearthholm.road_cost",
                        t.stoneHave(), t.stoneNeed(), t.marksHave(), t.marksNeed());
                boolean enough = t.stoneHave() >= t.stoneNeed() && t.marksHave() >= t.marksNeed();
                int cy = y + 32;
                int nextY = g.textWithWordWrap(font, cost, x, cy, w, enough ? GOOD : WARN);
                if (inside(mx, my, x, cy - 1, w, Math.max(12, nextY - cy))) {
                    g.setTooltipForNextFrame(font, Component.translatable("gui.hearthholm.road_cost.tip"), mx, my);
                }
                if (t.relocating()) {
                    g.textWithWordWrap(font, Component.translatable("gui.hearthholm.road_status_relocating"), x, top + RY + 104, w, BAD);
                } else if (t.atLimit() || t.otherAtLimit()) {
                    g.textWithWordWrap(font, Component.translatable("message.hearthholm.road_limit", data.maxRoads()), x, top + RY + 104, w, BAD);
                } else if (!enough) {
                    g.textWithWordWrap(font, Component.translatable("message.hearthholm.road_cost_missing",
                            t.stoneNeed(), t.marksNeed()), x, top + RY + 104, w, WARN);
                }
                return;
            }

            if (confirmClose) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.road_close_confirm"),
                        x, top + RY + 104, w, WARN);
                return;
            }

            int hy = top + RY + 105;
            hy = g.textWithWordWrap(font, Component.translatable("gui.hearthholm.road_path_hint"), x, hy, w, DIM) + 4;
            text(g, Component.translatable("gui.hearthholm.road_convoys"), x, hy, TITLE);
            hy += 11;

            List<Payloads.RoadsData.ConvoyLine> roadConvoys = new ArrayList<>();
            for (Payloads.RoadsData.ConvoyLine c : data.convoys()) {
                if (c.other().equals(t.id())) roadConvoys.add(c);
            }
            if (roadConvoys.isEmpty()) {
                g.textWithWordWrap(font, Component.translatable("gui.hearthholm.convoy_none"), x, hy, w, DIM);
            } else {
                int shown = 0;
                for (Payloads.RoadsData.ConvoyLine c : roadConvoys) {
                    if (shown >= 5 || hy + 9 > top + RY + RH - 4) break;
                    Component line = c.arrived()
                            ? Component.translatable("gui.hearthholm.convoy_line_arrived",
                                    c.fromName(), c.toName(), c.summary(), c.day())
                            : Component.translatable("gui.hearthholm.convoy_line_transit",
                                    c.fromName(), c.toName(), c.summary(), c.daysLeft());
                    fitText(g, line, x, hy, w, c.arrived() ? TEXT : WARN, mx, my);
                    hy += 10;
                    shown++;
                }
            }
        } else {
            int vi = selected - data.towns().size();
            if (vi < 0 || vi >= data.villages().size()) return;
            Payloads.RoadsData.VillageEntry v = data.villages().get(vi);
            fitText(g, v.name(), x, y, w, TITLE, mx, my);
            fitText(g, Component.empty().append(v.kindLabel()).append(" · ")
                    .append(Component.translatable("gui.hearthholm.road_distance", v.distance())),
                    x, y + 11, w, TEXT, mx, my);
            text(g, Component.translatable("gui.hearthholm.village_rel", v.relation()),
                    x, y + 30, v.allied() ? GOOD : WARN);
            int ny = g.textWithWordWrap(font,
                    Component.translatable(v.allied() ? "gui.hearthholm.village_ally" : "gui.hearthholm.village_not_ally"),
                    x, y + 44, w, v.allied() ? GOOD : DIM) + 8;
            if (v.allied()) {
                Component feast = v.feastToday()
                        ? Component.translatable("gui.hearthholm.village_feast_today")
                        : Component.translatable("gui.hearthholm.village_next_feast", v.nextFeastDays());
                g.textWithWordWrap(font, feast, x, ny, w, v.feastToday() ? 0xFFFFD35A : TEXT);
            }
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (e.button() == com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT && inside(e.x(), e.y(), left + LX, top + LY, LW, LH)) {
            List<ListRow> rows = buildRows();
            int maxVis = LH / ROW_H;
            int relY = (int) e.y() - (top + LY + 4);
            if (relY >= 0) {
                int idx = scroll + relY / ROW_H;
                if (idx >= 0 && idx < rows.size() && idx < scroll + maxVis) {
                    ListRow row = rows.get(idx);
                    if (!row.header()) {
                        selected = row.town() ? row.index() : data.towns().size() + row.index();
                        confirmClose = false;
                        rebuildWidgets();
                        return true;
                    }
                }
            }
        }
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (inside(mx, my, left + LX, top + LY, LW, LH)) {
            int maxVis = LH / ROW_H;
            int total = buildRows().size();
            scroll = Math.max(0, Math.min(Math.max(0, total - maxVis), scroll - (int) Math.signum(sy)));
            return true;
        }
        return super.mouseScrolled(mx, my, sx, sy);
    }
}
