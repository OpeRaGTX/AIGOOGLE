package io.github.operagtx.hearthholm.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.network.Views;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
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

    public TerritoryMapScreen(Payloads.TerritoryMapData data) {
        super(Component.translatable("gui.hearthholm.territory_title", data.name()), 420, 232);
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

    private static Payloads.ZoneMapData asZoneData(Payloads.TerritoryMapData d) {
        Views.WorkSite stub = new Views.WorkSite(
                d.desk(), Identifier.fromNamespaceAndPath("hearthholm", "territory"),
                Map.of(), Component.empty(), Component.empty(), 0, 0);
        return new Payloads.ZoneMapData(
                stub, WorkZone.SURFACE, d.size(), d.cell(), d.originX(), d.originZ(),
                d.colors(), d.flags(), d.closedBits(), d.markers(),
                new long[0], new long[0], Payloads.MineInfo.NONE);
    }

    private void update(Payloads.TerritoryMapData d) {
        this.data = d;
        if (map == null) return;
        boolean fresh = minecraft == null || minecraft.level == null || minecraft.level.getGameTime() - lastEdit > 30;
        map.setTerritoryMode(d.centerX(), d.centerZ(), d.radius());
        map.setData(asZoneData(d), fresh && !map.busy());
    }

    private void sendEdit(int op, List<Payloads.Rect> rects) {
        lastEdit = minecraft != null && minecraft.level != null ? minecraft.level.getGameTime() : 0;
        editDirty = true;
        int mapped = op == Payloads.ZoneEdit.CLEAR_ALL ? Payloads.TerritoryEdit.CLEAR_ALL
                : op == Payloads.ZoneEdit.CLEAR ? Payloads.TerritoryEdit.CLEAR : Payloads.TerritoryEdit.SET;
        ClientPlayNetworking.send(new Payloads.TerritoryEdit(data.desk(), mapped, List.copyOf(rects)));
    }

    @Override
    protected void init() {
        super.init();
        if (map == null) {
            map = new ZoneMapWidget(left + 10, top + 18, MAP_VIEW, asZoneData(data), this::sendEdit);
            map.setTerritoryMode(data.centerX(), data.centerZ(), data.radius());
        }
        toolButtons.clear();
        int x0 = left + RX, y = top + 18;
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
        int rowY = top + 55;
        button(Component.literal("-"), x0, rowY, 16, 15, b -> map.setBrush(map.brush() - 1));
        button(Component.literal("+"), x0 + 94, rowY, 16, 15, b -> map.setBrush(map.brush() + 1));

        String[] zl = {"gui.hearthholm.zone.zoom_fit", "gui.hearthholm.zone.zoom_2", "gui.hearthholm.zone.zoom_4"};
        for (int i = 0; i < 3; i++) {
            int lv = i;
            zoomButtons[i] = button(Component.translatable(zl[i]), x0 + 114 + i * 38, rowY, 34, 15, b -> map.setZoom(lv));
            zoomButtons[i].setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.zone.zoom.tip")));
        }

        // Clear all button (confirmation prompt appears in the help panel so the button label never truncates)
        Button clearBtn = button(fitLabel(Component.translatable("gui.hearthholm.territory_clear"), RW - 8),
                x0, top + 74, RW, 15, b -> {
                    long now = minecraft == null || minecraft.level == null ? 0 : minecraft.level.getGameTime();
                    if (confirmClear && now <= confirmUntil) {
                        map.clearAll();
                        confirmClear = false;
                    } else {
                        confirmClear = true;
                        confirmUntil = now + 80;
                    }
                });
        clearBtn.setTooltip(Tooltip.create(Component.translatable("gui.hearthholm.territory_clear_confirm")));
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
            ClientPlayNetworking.send(new Payloads.TerritoryMapRequest(data.desk()));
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
        g.text(font, bs, x0 + 18 + (74 - font.width(bs)) / 2, top + 59, TEXT, false);

        // Legend (2 rows)
        legend(g, x0, top + 94, ZoneMapWidget.bedOpenRgb(), "gui.hearthholm.territory_legend_bed", 102, mx, my);
        legend(g, x0 + 114, top + 94, ZoneMapWidget.legendColor(2), "gui.hearthholm.territory_legend_chest", 98, mx, my);
        legend(g, x0, top + 104, ZoneMapWidget.bedClosedRgb(), "gui.hearthholm.territory_legend_bed_closed", 154, mx, my);
        legend(g, x0 + 166, top + 104, ZoneMapWidget.hallRgb(), "gui.hearthholm.territory_legend_hall", 48, mx, my);

        // Help / confirm panel
        inset(g, x0, top + 115, RW, 71);
        Component info = confirmClear
                ? Component.translatable("gui.hearthholm.territory_clear_confirm")
                : Component.translatable("gui.hearthholm.territory_help");
        int infoColor = confirmClear ? WARN : DIM;
        int hy = top + 119;
        for (var line : font.split(info, RW - 10)) {
            if (hy + 9 > top + 184) break;
            g.text(font, line, x0 + 5, hy, infoColor, false);
            hy += 9;
        }

        // Bottom summary + cursor info
        WorkZone zone = map.zone();
        int closedCells = zone.cellCount(WorkZone.SURFACE);
        Component summary = Component.translatable("gui.hearthholm.territory_summary", data.bedsOpen(), data.bedsClosed(), closedCells);
        fitText(g, summary, left + 10, top + 191, panelW - 20, TEXT, mx, my);

        if (map.hoverX() >= 0 && map.hoverX() < zone.size() && map.hoverZ() >= 0 && map.hoverZ() < zone.size()) {
            int wx = zone.blockX(map.hoverX()) + zone.cell() / 2;
            int wz = zone.blockZ(map.hoverZ()) + zone.cell() / 2;
            long dx = (long) wx - data.centerX(), dz = (long) wz - data.centerZ();
            boolean outside = dx * dx + dz * dz > (long) data.radius() * data.radius();
            String coords = "X: " + wx + ", Z: " + wz;
            g.text(font, coords, left + 10, top + 203, DIM, false);
            if (outside) {
                Component outNote = Component.translatable("gui.hearthholm.territory_outside");
                int oy = top + 213;
                for (var l : font.split(outNote, panelW - 20)) {
                    if (oy + 9 > top + panelH - 2) break;
                    g.text(font, l, left + 10, oy, WARN, false);
                    oy += 9;
                }
            }
        } else {
            fitText(g, Component.translatable("gui.hearthholm.zone.hint"), left + 10, top + 203, panelW - 20, DIM, mx, my);
        }
    }

    private void legend(GuiGraphicsExtractor g, int x, int y, int rgb, String key, int textW, int mx, int my) {
        g.fill(x, y, x + 7, y + 7, 0xFF000000);
        g.fill(x + 1, y + 1, x + 6, y + 6, rgb);
        fitText(g, Component.translatable(key), x + 10, y, textW, TEXT, mx, my);
    }
}
