package io.github.operagtx.hearthholm.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Wave T1: Town Hall territory map screen. Lets owners paint 4x4 closed cells where beds do not
 * count, the council does not build, warehouse chests are skipped, and residents do not walk in.
 */
public final class TerritoryMapScreen extends HhScreen {
    private static final int MAP_VIEW = 168;
    private static final int RX = 186, RW = 224;

    private Payloads.TerritoryMapData data;
    private ZoneMapWidget map;
    private boolean confirmClear;
    private long confirmUntil;
    private long lastEdit = -1000, lastRefresh;
    private boolean editDirty;
    private final List<Button> toolButtons = new ArrayList<>();
    private final Button[] zoomButtons = new Button[3];
    /** Wave W4: paint the town's land (default) or the closed cells. */
    private boolean landMode = true;
    private final Button[] modeButtons = new Button[2];
    private Button clearBtn;

    public TerritoryMapScreen(Payloads.TerritoryMapData data) {
        super(Component.translatable("gui.hearthholm.territory_title", data.name()), 420, 250);
        this.data = data;
    }

    public static void show(Payloads.TerritoryMapData data) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui.screen() instanceof TerritoryMapScreen s && s.data.desk().equals(data.desk())) {
            s.update(data);
        } else {
            mc.setScreenAndShow(new TerritoryMapScreen(data));
        }
    }

    public ZoneMapWidget widget() {
        return map;
    }

    public Payloads.TerritoryMapData data() {
        return data;
    }

    private Payloads.ZoneMapData asZoneData(Payloads.TerritoryMapData d) {
        return asZoneData(d, landMode);
    }

    private static Payloads.ZoneMapData asZoneData(Payloads.TerritoryMapData d, boolean land) {
        Views.WorkSite stub = new Views.WorkSite(
                d.desk(), Identifier.fromNamespaceAndPath("hearthholm", "territory"),
                Map.of(), Component.empty(), Component.empty(), 0, 0);
        return new Payloads.ZoneMapData(
                stub, WorkZone.SURFACE, d.size(), d.cell(), d.originX(), d.originZ(),
                d.colors(), d.flags(), land ? d.landBits() : d.closedBits(), d.markers(),
                new long[0], new long[0], Payloads.MineInfo.NONE, d.detail());
    }

    private void update(Payloads.TerritoryMapData d) {
        this.data = d;
        if (map == null) return;
        boolean fresh = minecraft == null || minecraft.level == null || minecraft.level.getGameTime() - lastEdit > 30;
        map.setData(asZoneData(d), fresh && !map.busy());
        map.setTerritoryMode(d.landBits(), d.quarterBits(), d.foreignBits(), landMode);
        map.setTowns(d.towns());
    }

    private void sendEdit(int op, List<Payloads.Rect> rects) {
        lastEdit = minecraft != null && minecraft.level != null ? minecraft.level.getGameTime() : 0;
        editDirty = true;
        int mapped = op == Payloads.ZoneEdit.CLEAR_ALL ? Payloads.TerritoryEdit.CLEAR_ALL
                : op == Payloads.ZoneEdit.CLEAR ? Payloads.TerritoryEdit.CLEAR : Payloads.TerritoryEdit.SET;
        io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.TerritoryEdit(data.desk(), mapped, List.copyOf(rects),
                landMode ? Payloads.TerritoryEdit.LAYER_LAND : Payloads.TerritoryEdit.LAYER_CLOSED));
    }

    /** Wave W4: switches between painting the town's land and the closed places. */
    public void setLandMode(boolean on) {
        if (landMode == on || map == null) return;
        map.flush();
        landMode = on;
        confirmClear = false;
        map.setData(asZoneData(data), true);
        map.setTerritoryMode(data.landBits(), data.quarterBits(), data.foreignBits(), landMode);
        map.setTowns(data.towns());
        if (clearBtn != null) {
            clearBtn.setMessage(fitLabel(Component.translatable(landMode ? "gui.hearthholm.land_reset" : "gui.hearthholm.territory_clear"), RW - 8));
            clearBtn.setTooltip(Tooltip.create(Component.translatable(landMode ? "gui.hearthholm.land_reset_confirm" : "gui.hearthholm.territory_clear_confirm")));
        }
    }

    @Override
    protected void init() {
        super.init();
        if (map == null) {
            map = new ZoneMapWidget(left + 10, top + 18, MAP_VIEW, asZoneData(data), this::sendEdit);
            map.setTerritoryMode(data.landBits(), data.quarterBits(), data.foreignBits(), landMode);
            map.setTowns(data.towns());
        }
        toolButtons.clear();
        int x0 = left + RX, y = top + 36;
        String[] modes = {"gui.hearthholm.land_mode", "gui.hearthholm.closed_mode"};
        for (int i = 0; i < 2; i++) {
            boolean land = i == 0;
            modeButtons[i] = button(fitLabel(Component.translatable(modes[i]), 104), x0 + i * 114, top + 16, 110, 15, b -> setLandMode(land));
            modeButtons[i].setTooltip(Tooltip.create(Component.translatable(modes[i] + ".tip")));
        }
        ZoneMapWidget.Tool[] tools = {
                ZoneMapWidget.Tool.BRUSH, ZoneMapWidget.Tool.RECT,
                ZoneMapWidget.Tool.ERASER, ZoneMapWidget.Tool.ERASE_RECT
        };
        String[] keys = {"brush", "rect", "eraser", "erase_rect"};
        for (int i = 0; i < 4; i++) {
            ZoneMapWidget.Tool t = tools[i];
            Button b = button(fitLabel(Component.translatable("gui.hearthholm.zone.tool." + keys[i]), 104),
                    x0 + (i % 2) * 114, y + (i / 2) * 18, 110, 15, bb -> map.setTool(t));
            b.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.zone.tool." + keys[i] + ".tip")));
            toolButtons.add(b);
        }

        // Brush size on left (110px), Zoom on right (110px)
        int rowY = top + 73;
        button(Component.literal("-"), x0, rowY, 16, 15, b -> map.setBrush(map.brush() - 1));
        button(Component.literal("+"), x0 + 94, rowY, 16, 15, b -> map.setBrush(map.brush() + 1));

        String[] zl = {"gui.hearthholm.zone.zoom_fit", "gui.hearthholm.zone.zoom_2", "gui.hearthholm.zone.zoom_4"};
        for (int i = 0; i < 3; i++) {
            int lv = i;
            zoomButtons[i] = button(Component.translatable(zl[i]), x0 + 114 + i * 38, rowY, 34, 15, b -> map.setZoom(lv));
            zoomButtons[i].setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.zone.zoom.tip")));
        }

        // Clear all button (confirmation prompt appears in the help panel so the button label never truncates)
        clearBtn = button(fitLabel(Component.translatable(landMode ? "gui.hearthholm.land_reset" : "gui.hearthholm.territory_clear"), RW - 8),
                x0, top + 92, RW, 15, b -> {
                    long now = minecraft == null || minecraft.level == null ? 0 : minecraft.level.getGameTime();
                    if (confirmClear && now <= confirmUntil) {
                        map.clearAll();
                        confirmClear = false;
                    } else {
                        confirmClear = true;
                        confirmUntil = now + 80;
                    }
                });
        clearBtn.setTooltip(Tooltip.create(Component.translatable(landMode ? "gui.hearthholm.land_reset_confirm" : "gui.hearthholm.territory_clear_confirm")));
    }

    @Override
    public void tick() {
        super.tick();
        long now = minecraft == null || minecraft.level == null ? 0 : minecraft.level.getGameTime();
        if (confirmClear && now > confirmUntil) confirmClear = false;
        boolean soon = editDirty && now - lastEdit >= 12 && now - lastRefresh >= 10;
        if (map != null && !map.busy() && (now - lastRefresh >= 200 || soon)) {
            lastRefresh = now;
            editDirty = false;
            io.github.operagtx.hearthholm.client.ClientNet.send(new Payloads.TerritoryMapRequest(data.desk()));
        }
    }

    @Override
    public void removed() {
        if (map != null) {
            map.flush();
            map.close();
        }
        super.removed();
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
        if (map != null && map.mouseClicked(e.x(), e.y(), e.button())) return true;
        return super.mouseClicked(e, dbl);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        if (map != null && map.mouseDragged(e.x(), e.y(), e.button(), dx, dy)) return true;
        return super.mouseDragged(e, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (map != null && map.mouseReleased(e.x(), e.y(), e.button())) return true;
        return super.mouseReleased(e);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double sx, double sy) {
        if (map != null && map.mouseScrolled(mx, my, sy)) return true;
        return super.mouseScrolled(mx, my, sx, sy);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float pt) {
        content(g, mx, my);
        super.extractRenderState(g, mx, my, pt);
        ZoneMapWidget.Tool t = map.tool();
        for (int i = 0; i < toolButtons.size(); i++) {
            if (t.ordinal() == i) {
                Button b = toolButtons.get(i);
                g.outline(b.getX() - 1, b.getY() - 1, b.getWidth() + 2, b.getHeight() + 2, 0xFFFFE08A);
            }
        }
        for (int i = 0; i < 2; i++) {
            if ((i == 0) == landMode && modeButtons[i] != null) {
                Button b = modeButtons[i];
                g.outline(b.getX() - 1, b.getY() - 1, b.getWidth() + 2, b.getHeight() + 2, 0xFFFFE08A);
            }
        }
        for (int i = 0; i < 3; i++) {
            if (map.zoomLevel() == i && zoomButtons[i] != null) {
                Button b = zoomButtons[i];
                g.outline(b.getX() - 1, b.getY() - 1, b.getWidth() + 2, b.getHeight() + 2, 0xFFFFE08A);
            }
        }
    }

    private void content(GuiGraphicsExtractor g, int mx, int my) {
        text(g, title, left + 10, top + 6, TITLE);
        map.render(g, mx, my);

        int x0 = left + RX;
        String bs = fit(Component.translatable("gui.hearthholm.zone.brush_size", map.brush()), 72);
        g.text(font, bs, x0 + 18 + (74 - font.width(bs)) / 2, top + 77, TEXT, false);

        // Legend (2 rows)
        if (landMode) {
            legend(g, x0, top + 112, 0xFF48B838, "gui.hearthholm.land_legend_land", 102, mx, my);
            legend(g, x0 + 114, top + 112, 0xFF4A8CF0, "gui.hearthholm.land_legend_quarter", 98, mx, my);
            legend(g, x0, top + 122, 0xFFC02424, "gui.hearthholm.land_legend_foreign", 154, mx, my);
        } else {
            legend(g, x0, top + 112, ZoneMapWidget.bedOpenRgb(), "gui.hearthholm.territory_legend_bed", 102, mx, my);
            legend(g, x0 + 114, top + 112, ZoneMapWidget.legendColor(2), "gui.hearthholm.territory_legend_chest", 98, mx, my);
            legend(g, x0, top + 122, ZoneMapWidget.bedClosedRgb(), "gui.hearthholm.territory_legend_bed_closed", 154, mx, my);
        }
        legend(g, x0 + 166, top + 122, ZoneMapWidget.hallRgb(), "gui.hearthholm.territory_legend_hall", 48, mx, my);

        // Help / confirm panel
        inset(g, x0, top + 133, RW, 71);
        Component info = confirmClear
                ? Component.translatable(landMode ? "gui.hearthholm.land_reset_confirm" : "gui.hearthholm.territory_clear_confirm")
                : Component.translatable(landMode ? "gui.hearthholm.land_help" : "gui.hearthholm.territory_help");
        int infoColor = confirmClear ? WARN : DIM;
        int hy = top + 137;
        for (var line : font.split(info, RW - 10)) {
            if (hy + 9 > top + 202) break;
            g.text(font, line, x0 + 5, hy, infoColor, false);
            hy += 9;
        }

        // Bottom summary + cursor info
        WorkZone zone = map.zone();
        int cells = zone.cellCount(WorkZone.SURFACE);
        Component summary = landMode
                ? Component.translatable("gui.hearthholm.land_summary", cells, data.landBudget(), data.quarters())
                : Component.translatable("gui.hearthholm.territory_summary", data.bedsOpen(), data.bedsClosed(), cells);
        fitText(g, summary, left + 10, top + 209, panelW - 20, cells > data.landBudget() && landMode ? WARN : TEXT, mx, my);

        int hx = map.hoverX(), hz = map.hoverZ();
        if (hx >= 0 && hx < zone.size() && hz >= 0 && hz < zone.size()) {
            int wx = zone.blockX(hx) + zone.cell() / 2;
            int wz = zone.blockZ(hz) + zone.cell() / 2;
            g.text(font, "X: " + wx + ", Z: " + wz, left + 10, top + 221, DIM, false);
            String note = map.foreignAt(hx, hz) ? "gui.hearthholm.land_foreign_here"
                    : map.quarterAt(hx, hz) ? "gui.hearthholm.land_quarter_here"
                    : !landMode && !map.landAt(hx, hz) ? "gui.hearthholm.territory_outside" : null;
            if (note != null) {
                int oy = top + 231;
                for (var l : font.split(Component.translatable(note), panelW - 20)) {
                    if (oy + 9 > top + panelH - 2) break;
                    g.text(font, l, left + 10, oy, WARN, false);
                    oy += 9;
                }
            }
        } else {
            fitText(g, Component.translatable("gui.hearthholm.zone.hint"), left + 10, top + 221, panelW - 20, DIM, mx, my);
        }
    }

    private void legend(GuiGraphicsExtractor g, int x, int y, int rgb, String key, int textW, int mx, int my) {
        g.fill(x, y, x + 7, y + 7, 0xFF000000);
        g.fill(x + 1, y + 1, x + 6, y + 6, rgb);
        fitText(g, Component.translatable(key), x + 10, y, textW, TEXT, mx, my);
    }
}
