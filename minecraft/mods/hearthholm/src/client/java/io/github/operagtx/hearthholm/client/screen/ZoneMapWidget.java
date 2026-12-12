package io.github.operagtx.hearthholm.client.screen;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.platform.NativeImage;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.zone.WorkZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Wave J2: reusable zone map. Draws a {@link Payloads.ZoneMapData} snapshot as a dynamic texture, the zone as a second
 * semi-transparent texture, grid lines when zoomed, markers and trees; edits the zone with the brush, rectangle, eraser and
 * rectangle-eraser tools (diffs go out through {@link Sink}); zoom with the wheel (fit / 2x / 4x), pan with the right button.
 */
public final class ZoneMapWidget {
    public enum Tool { BRUSH, RECT, ERASER, ERASE_RECT }

    /** Receives the diffs of the player's edits. */
    public interface Sink { void send(int op, List<Payloads.Rect> rects); }

    public static final int VIEW = 200;   // default viewport edge in GUI pixels
    private static final AtomicInteger IDS = new AtomicInteger();
    private static final int BLOCKED_RGB = 0xE03030, ORE_DOT = 0xFFE066;
    private static final int ZONE_RGB = 0xFFC832, TREE_TRUNK = 0xFF7A4B24, SITE = 0xFFFFFFFF, CHEST = 0xFFB5733A, WAREHOUSE = 0xFF4F9BE0;
    private static final int HALL = 0xFFFFD35A, BED_OPEN = 0xFFFFFFFF, BED_CLOSED = 0xFF888888;

    public final int x, y, viewSize;
    private final Sink sink;
    private Payloads.ZoneMapData data;
    private WorkZone zone;
    private DynamicTexture mapTex;
    private final DynamicTexture zoneTex, ghostTex;
    /** VIS6: map texture side (n, or n * cell with the block-resolution detail) and its pixels per cell. */
    private int res, sub = 1;
    private final Identifier mapId, zoneId, ghostId;
    private final int n;

    private boolean territoryMode;
    /** Wave W4: the town's land (+ quarters) bounds the closed-cell map; in land mode the zone itself is the land. */
    private long[] terrLand = new long[0], terrQuarters = new long[0], terrForeign = new long[0];
    private boolean landMode;

    private Tool tool = Tool.BRUSH;
    private int brush = 3;
    private int height = WorkZone.DEFAULT_HEIGHT;   // wave J3: dig height of the cells painted next (1..4)
    private int zoomLevel;      // 0 fit, 1 = 2x, 2 = 4x
    private int viewX, viewZ;   // top-left visible cell
    private int hoverX = -1, hoverZ = -1;
    // drag state
    private boolean painting, panning;
    private int lastX, lastZ, startX, startZ;
    private double panRemX, panRemZ;
    private final List<Payloads.Rect> pending = new ArrayList<>();
    private boolean pendingSet;

    public ZoneMapWidget(int x, int y, Payloads.ZoneMapData data, Sink sink) {
        this(x, y, VIEW, data, sink);
    }

    public ZoneMapWidget(int x, int y, int viewSize, Payloads.ZoneMapData data, Sink sink) {
        this.x = x;
        this.y = y;
        this.viewSize = viewSize;
        this.sink = sink;
        this.n = data.size();
        int id = IDS.incrementAndGet();
        this.zoneTex = new DynamicTexture(() -> "hearthholm zone overlay", n, n, false);
        this.ghostTex = new DynamicTexture(() -> "hearthholm zone ghost", n, n, false);
        this.ghostId = Hearthholm.id("zone_map/ghost" + id);
        Minecraft.getInstance().getTextureManager().register(ghostId, ghostTex);
        this.mapId = Hearthholm.id("zone_map/map" + id);
        this.zoneId = Hearthholm.id("zone_map/zone" + id);
        Minecraft.getInstance().getTextureManager().register(zoneId, zoneTex);
        setData(data, true);
        centreView();
    }

    public void close() {
        Minecraft.getInstance().getTextureManager().release(mapId);
        Minecraft.getInstance().getTextureManager().release(zoneId);
        Minecraft.getInstance().getTextureManager().release(ghostId);
    }

    // ---- data -------------------------------------------------------------------------------

    /** Replaces the snapshot; {@code withZone} false keeps the local zone (an edit is still on its way to the server). */
    public void setData(Payloads.ZoneMapData d, boolean withZone) {
        this.data = d;
        boolean newLayer = this.data != null && layerShown != d.layerY();
        if (withZone || zone == null || newLayer) {
            zone = new WorkZone(d.size(), d.cell(), d.originX(), d.originZ());
            zone.setBits(d.layerY(), d.zoneBits());
        }
        layerShown = d.layerY();
        ensureMapTexture();
        paintMap();
        paintZone();
        paintGhost();
    }

    private int layerShown = Integer.MIN_VALUE + 1;

    /** Whether the snapshot is a layer view (the miner) and not the surface view. */
    private boolean layered() { return data.layerY() != WorkZone.SURFACE; }

    public Payloads.ZoneMapData data() { return data; }
    public WorkZone zone() { return zone; }
    public int layer() { return data.layerY(); }

    private static int abgr(int argb) {
        return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >> 16) & 0xFF);
    }

    public void setTerritoryMode(long[] land, long[] quarters, long[] foreign, boolean landMode) {
        this.territoryMode = true;
        this.terrLand = land;
        this.terrQuarters = quarters;
        this.terrForeign = foreign;
        this.landMode = landMode;
        paintMap();
        paintZone();
    }

    private static boolean bit(long[] bits, int i) {
        return i >= 0 && (i >> 6) < bits.length && (bits[i >> 6] & (1L << (i & 63))) != 0;
    }

    private boolean inTerritoryRadius(int ix, int iz) {
        if (ix < 0 || iz < 0 || ix >= n || iz >= n) return false;
        int i = iz * n + ix;
        return bit(terrLand, i) || bit(terrQuarters, i);
    }

    /** Wave W4: the cell belongs to a neighbouring town (land or quarter). */
    public boolean foreignAt(int ix, int iz) {
        return ix >= 0 && iz >= 0 && ix < n && iz < n && bit(terrForeign, iz * n + ix);
    }

    public boolean quarterAt(int ix, int iz) {
        return ix >= 0 && iz >= 0 && ix < n && iz < n && bit(terrQuarters, iz * n + ix);
    }

    public boolean landAt(int ix, int iz) { return inTerritoryRadius(ix, iz); }

    /** VIS6: (re)creates the map texture when the snapshot's resolution changes (surface detail vs. a mine layer). */
    private void ensureMapTexture() {
        boolean detail = !layered() && data.hasDetail();
        int want = detail ? n * data.cell() : n;
        if (mapTex != null && want == res) return;
        res = want;
        sub = res / n;
        mapTex = new DynamicTexture(() -> "hearthholm zone map", res, res, false);
        Minecraft.getInstance().getTextureManager().register(mapId, mapTex);   // replaces (and closes) the old one
    }

    private void paintMap() {
        NativeImage img = mapTex.getPixels();
        int unknown = abgr(0xFF12161C);
        boolean detail = sub > 1;
        for (int p = 0; p < res * res; p++) {
            int px = p % res, pz = p / res;
            int ix = px / sub, iz = pz / sub, i = iz * n + ix;
            int b = (detail ? data.detail()[p] : data.colors()[i]) & 0xFF;
            int c = b == 0 ? unknown : abgr(MapColor.getColorFromPackedId(b));   // the vanilla helper returns ARGB
            if (b == 0 && ((px + pz) & 3) == 0) c = abgr(0xFF161B22);   // unknown land: a faint dotted texture
            else if (detail && b != 0) {   // stronger relief than vanilla: lit slopes brighter, shaded ones darker
                int lvl = b & 3;
                if (lvl == 2) c = lighten(c, 0.12f);
                else if (lvl == 0) c = darken(c, 0.86f);
                else if (lvl == 3) c = darken(c, 0.74f);
            }
            int flag = data.flag(i);
            if (layered()) {
                if (flag == Payloads.ZoneMapData.ORE) c = lighten(c, 0.45f);
            } else if (!detail && flag == Payloads.ZoneMapData.LEAF) c = darken(c, 0.82f);
            else if (!detail && flag == Payloads.ZoneMapData.LOG) c = abgr(0xFF000000 | TREE_TRUNK);
            if (territoryMode && landMode) {
                if (bit(terrForeign, i)) c = blend(darken(c, 0.7f), abgr(0xFFC02424), 0.62f);
                else if (bit(terrQuarters, i)) c = blend(c, abgr(0xFF4A8CF0), 0.62f);
            } else if (territoryMode) {
                if (!inTerritoryRadius(ix, iz)) {
                    c = bit(terrForeign, i) ? blend(darken(c, 0.45f), abgr(0xFF9A2020), 0.35f) : darken(c, 0.45f);
                } else if (!inTerritoryRadius(ix - 1, iz) || !inTerritoryRadius(ix + 1, iz)
                        || !inTerritoryRadius(ix, iz - 1) || !inTerritoryRadius(ix, iz + 1)) {
                    c = blend(c, abgr(0xFFE0B85A), detail ? 0.35f : 0.72f);
                }
            }
            img.setPixelABGR(px, pz, c);
        }
        mapTex.upload();
    }

    private static int blend(int abgrA, int abgrB, float t) {
        int ra = abgrA & 0xFF, ga = (abgrA >> 8) & 0xFF, ba = (abgrA >> 16) & 0xFF;
        int rb = abgrB & 0xFF, gb = (abgrB >> 8) & 0xFF, bb = (abgrB >> 16) & 0xFF;
        int r = (int) (ra + (rb - ra) * t), g = (int) (ga + (gb - ga) * t), b = (int) (ba + (bb - ba) * t);
        return 0xFF000000 | (b << 16) | (g << 8) | r;
    }

    private static int lighten(int abgr, float k) {
        int r = (abgr & 0xFF), g = ((abgr >> 8) & 0xFF), b = ((abgr >> 16) & 0xFF);
        r += (int) ((255 - r) * k); g += (int) ((255 - g) * k); b += (int) ((255 - b) * k);
        return 0xFF000000 | (b << 16) | (g << 8) | r;
    }

    private static int darken(int abgr, float k) {
        int r = (int) ((abgr & 0xFF) * k), g = (int) (((abgr >> 8) & 0xFF) * k), b = (int) (((abgr >> 16) & 0xFF) * k);
        return 0xFF000000 | (b << 16) | (g << 8) | r;
    }

    private void paintZone() {
        NativeImage img = zoneTex.getPixels();
        int clear = 0;
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) img.setPixelABGR(x, z, clear);
        int layer = data.layerY();
        zone.forEachCell(layer, (ix, iz) -> img.setPixelABGR(ix, iz, zoneColor(ix, iz)));
        zoneTex.upload();
    }

    /** Wave J3: cells painted one layer above (blue) and below (orange) as a faint ghost; the current layer's cells cover them. */
    private void paintGhost() {
        NativeImage img = ghostTex.getPixels();
        for (int z = 0; z < n; z++) for (int x = 0; x < n; x++) img.setPixelABGR(x, z, 0);
        if (layered()) {
            ghostBits(img, data.ghostDown(), 0x5AF09A3C);
            ghostBits(img, data.ghostUp(), 0x5A4C9CFF);
        }
        ghostTex.upload();
    }

    private void ghostBits(NativeImage img, long[] bits, int argb) {
        for (int i = 0; i < n * n && (i >> 6) < bits.length; i++) {
            if ((bits[i >> 6] & (1L << (i & 63))) != 0) img.setPixelABGR(i % n, i / n, abgr(argb));
        }
    }

    /** Zone cells are tinted, the cells on its border more strongly so the outline reads at any zoom. */
    private int zoneColor(int ix, int iz) {
        int layer = data.layerY();
        boolean edge = !zone.get(layer, ix - 1, iz) || !zone.get(layer, ix + 1, iz) || !zone.get(layer, ix, iz - 1) || !zone.get(layer, ix, iz + 1);
        if (territoryMode && landMode) {
            if (edge) return abgr(0x7058C848);
            return abgr(sub > 1 ? 0x2E48C838 : ((ix + iz) & 1) == 0 ? 0x4C48B838 : 0x24307828);   // over the detail: an even tint, the border outlines it
        }
        if (territoryMode) {
            if (edge) return abgr(0xA8E03030);
            return abgr(sub > 1 ? 0x58D82828 : ((ix + iz) & 1) == 0 ? 0x80D82828 : 0x40981818);
        }
        if (layered() && data.flag(iz * n + ix) == Payloads.ZoneMapData.BLOCKED) return abgr((edge ? 0xD0000000 : 0xA0000000) | BLOCKED_RGB);   // red: the miner will not dig here
        return abgr((edge ? 0x80000000 : sub > 1 ? 0x3C000000 : ((ix + iz) & 1) == 0 ? 0x4C000000 : 0x30000000) | ZONE_RGB);
    }

    private void paintCell(int ix, int iz) {
        if (!zone.inGrid(ix, iz)) return;
        zoneTex.getPixels().setPixelABGR(ix, iz, zone.get(data.layerY(), ix, iz) ? zoneColor(ix, iz) : 0);
    }

    // ---- view -------------------------------------------------------------------------------

    public int ppc() {
        int fit = Math.max(1, viewSize / n);
        return fit << zoomLevel;
    }

    public int visible() { return Math.min(n, viewSize / ppc()); }

    public int zoomLevel() { return zoomLevel; }

    public void setTool(Tool t) { tool = t; }
    public Tool tool() { return tool; }
    public int brush() { return brush; }
    public void setBrush(int b) { brush = Math.max(1, Math.min(5, b)); }
    public int height() { return height; }
    private boolean editable = true;
    /** Wave J3: the miner's map is view-only while the automatic layout is chosen. */
    public void setEditable(boolean e) { editable = e; if (!e) { flush(); painting = false; } }
    public void setHeight(int h) { flush(); height = Math.max(1, Math.min(WorkZone.MAX_HEIGHT, h)); }

    private void centreView() {
        viewX = n / 2 - visible() / 2;
        viewZ = n / 2 - visible() / 2;
        clampView();
    }

    private void clampView() {
        int v = visible();
        viewX = Math.max(0, Math.min(n - v, viewX));
        viewZ = Math.max(0, Math.min(n - v, viewZ));
    }

    /** Sets the zoom (0 fit, 1 = 2x, 2 = 4x) keeping the cell under ({@code px}, {@code pz}) (GUI pixels) where it is. */
    public void zoomTo(int level, double px, double pz) {
        level = Math.max(0, Math.min(2, level));
        if (level == zoomLevel) return;
        double cx = viewX + (px - x) / ppc(), cz = viewZ + (pz - y) / ppc();
        zoomLevel = level;
        if (level == 0) { viewX = 0; viewZ = 0; }
        else {
            viewX = (int) Math.round(cx - (px - x) / ppc());
            viewZ = (int) Math.round(cz - (pz - y) / ppc());
        }
        clampView();
    }

    /** Zoom button: fit shows the whole grid, the others centre on the work-site block. */
    public void setZoom(int level) {
        zoomLevel = Math.max(0, Math.min(2, level));
        if (zoomLevel == 0) { viewX = 0; viewZ = 0; } else centreView();
    }

    public boolean contains(double mx, double my) {
        int s = visible() * ppc();
        return mx >= x && my >= y && mx < x + s && my < y + s;
    }

    private int cellAtX(double mx) { return viewX + (int) Math.floor((mx - x) / ppc()); }
    private int cellAtZ(double my) { return viewZ + (int) Math.floor((my - y) / ppc()); }

    public int hoverX() { return hoverX; }
    public int hoverZ() { return hoverZ; }

    // ---- input ------------------------------------------------------------------------------

    public boolean mouseClicked(double mx, double my, int button) {
        if (!contains(mx, my)) return false;
        int cx = cellAtX(mx), cz = cellAtZ(my);
        if (button == InputConstants.MOUSE_BUTTON_RIGHT) { panning = true; panRemX = panRemZ = 0; return true; }
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !editable) return false;
        painting = true;
        startX = lastX = cx;
        startZ = lastZ = cz;
        if (tool == Tool.BRUSH || tool == Tool.ERASER) stamp(cx, cz, tool == Tool.BRUSH);
        return true;
    }

    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        hoverX = cellAtX(mx); hoverZ = cellAtZ(my);
        if (panning && button == InputConstants.MOUSE_BUTTON_RIGHT) {
            panRemX -= dx / ppc(); panRemZ -= dy / ppc();
            int sx = (int) panRemX, sz = (int) panRemZ;
            if (sx != 0 || sz != 0) {
                viewX += sx; viewZ += sz;
                panRemX -= sx; panRemZ -= sz;
                clampView();
            }
            return true;
        }
        if (painting && button == InputConstants.MOUSE_BUTTON_LEFT) {
            if (tool == Tool.BRUSH || tool == Tool.ERASER) {
                int cx = Math.max(0, Math.min(n - 1, cellAtX(mx))), cz = Math.max(0, Math.min(n - 1, cellAtZ(my)));
                boolean on = tool == Tool.BRUSH;
                int steps = Math.max(Math.abs(cx - lastX), Math.abs(cz - lastZ));
                for (int s = 1; s <= steps; s++) stamp(lastX + Math.round((cx - lastX) * s / (float) steps), lastZ + Math.round((cz - lastZ) * s / (float) steps), on);
                lastX = cx; lastZ = cz;
                if (pending.size() >= 128) flush();
            } else {
                lastX = Math.max(0, Math.min(n - 1, cellAtX(mx)));
                lastZ = Math.max(0, Math.min(n - 1, cellAtZ(my)));
            }
            return true;
        }
        return false;
    }

    public boolean mouseReleased(double mx, double my, int button) {
        if (button == InputConstants.MOUSE_BUTTON_RIGHT && panning) { panning = false; return true; }
        if (button != InputConstants.MOUSE_BUTTON_LEFT || !painting) return false;
        painting = false;
        if (tool == Tool.RECT || tool == Tool.ERASE_RECT) {
            int x0 = Math.max(0, Math.min(n - 1, startX)), z0 = Math.max(0, Math.min(n - 1, startZ));
            int x1 = Math.max(0, Math.min(n - 1, lastX)), z1 = Math.max(0, Math.min(n - 1, lastZ));
            applyRect(Math.min(x0, x1), Math.min(z0, z1), Math.max(x0, x1), Math.max(z0, z1), tool == Tool.RECT);
            flush();
        } else flush();
        return true;
    }

    public boolean mouseScrolled(double mx, double my, double sy) {
        if (!contains(mx, my) || sy == 0) return false;
        zoomTo(zoomLevel + (sy > 0 ? 1 : -1), mx, my);
        return true;
    }

    public void hover(double mx, double my) {
        if (contains(mx, my)) { hoverX = cellAtX(mx); hoverZ = cellAtZ(my); } else { hoverX = hoverZ = -1; }
    }

    public boolean busy() { return painting || !pending.isEmpty(); }

    /** Applies a brush square at a cell centre and queues its diff (adjacent squares of a row merge into one run). */
    private void stamp(int cx, int cz, boolean on) {
        int half = brush / 2;
        int x0 = cx - half, z0 = cz - half, x1 = x0 + brush - 1, z1 = z0 + brush - 1;
        x0 = Math.max(0, x0); z0 = Math.max(0, z0); x1 = Math.min(n - 1, x1); z1 = Math.min(n - 1, z1);
        if (x0 > x1 || z0 > z1) return;
        applyRect(x0, z0, x1, z1, on);
    }

    private void applyRect(int x0, int z0, int x1, int z1, boolean on) {
        if (!pending.isEmpty() && pendingSet != on) flush();
        pendingSet = on;
        int layer = data.layerY();
        zone.setRect(layer, x0, z0, x1, z1, on);
        for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) paintCell(x, z);
        // neighbours of the changed block may change their border tint
        for (int z = z0 - 1; z <= z1 + 1; z++) for (int x = x0 - 1; x <= x1 + 1; x++) if (zone.get(layer, x, z)) paintCell(x, z);
        zoneTex.upload();
        if (!pending.isEmpty()) {
            Payloads.Rect last = pending.get(pending.size() - 1);
            if (last.z0() == z0 && last.z1() == z1 && x0 >= last.x0() && x0 <= last.x1() + 1) {
                pending.set(pending.size() - 1, new Payloads.Rect(last.x0(), z0, Math.max(last.x1(), x1), z1));
                return;
            }
            if (last.x0() == x0 && last.x1() == x1 && z0 >= last.z0() && z0 <= last.z1() + 1) {
                pending.set(pending.size() - 1, new Payloads.Rect(x0, last.z0(), x1, Math.max(last.z1(), z1)));
                return;
            }
        }
        pending.add(new Payloads.Rect(x0, z0, x1, z1));
    }

    /** Sends the queued diff to the server. */
    public void flush() {
        if (pending.isEmpty()) return;
        List<Payloads.Rect> out = new ArrayList<>(pending);
        pending.clear();
        sink.send(pendingSet ? Payloads.ZoneEdit.SET : Payloads.ZoneEdit.CLEAR, out);
    }

    /** "Clear all" - empties the layer locally and on the server. */
    public void clearAll() {
        flush();
        zone.clear(data.layerY());
        paintZone();
        sink.send(Payloads.ZoneEdit.CLEAR_ALL, List.of());
    }

    /** Wave J3: empties every layer of the zone (the server drops all of them). */
    public void clearEverything() {
        flush();
        zone.clearAll();
        paintZone();
        sink.send(Payloads.ZoneEdit.CLEAR_EVERYTHING, List.of());
    }

    // ---- drawing ----------------------------------------------------------------------------

    public void render(GuiGraphicsExtractor g, int mx, int my) {
        hover(mx, my);
        int ppc = ppc(), vis = visible(), size = vis * ppc;
        g.fill(x - 1, y - 1, x + viewSize + 1, y + viewSize + 1, 0xFF0A0D11);
        g.blit(RenderPipelines.GUI_TEXTURED, mapId, x, y, viewX * sub, viewZ * sub, size, size, vis * sub, vis * sub, res, res);
        g.blit(RenderPipelines.GUI_TEXTURED, ghostId, x, y, viewX, viewZ, size, size, vis, vis, n, n);
        g.blit(RenderPipelines.GUI_TEXTURED, zoneId, x, y, viewX, viewZ, size, size, vis, vis, n, n);
        g.enableScissor(x, y, x + size, y + size);
        if (ppc >= 4) {
            for (int i = 0; i <= vis; i++) {
                boolean major = (viewX + i) % 10 == 0, majorZ = (viewZ + i) % 10 == 0;
                int minor = sub > 1 ? 0x16000000 : 0x2A000000, maj = sub > 1 ? 0x40000000 : 0x66000000;   // lighter over the detailed terrain
                g.fill(x + i * ppc, y, x + i * ppc + 1, y + size, major ? maj : minor);
                g.fill(x, y + i * ppc, x + size, y + i * ppc + 1, majorZ ? maj : minor);
            }
            int t = Math.max(2, ppc / 2), off = (ppc - t) / 2;
            for (int cz = viewZ; cz < viewZ + vis && !layered() && sub == 1; cz++) {   // the detail shows the trees itself
                for (int cx = viewX; cx < viewX + vis; cx++) {
                    if (data.flag(cz * n + cx) != Payloads.ZoneMapData.LOG) continue;
                    int px = x + (cx - viewX) * ppc + off, pz = y + (cz - viewZ) * ppc + off;
                    g.fill(px - 1, pz - 1, px + t + 1, pz + t + 1, 0xFF1A0F06);
                    g.fill(px, pz, px + t, pz + t, 0xFF000000 | TREE_TRUNK);
                }
            }
        }
        if (layered()) {   // ore cells get a bright dot so veins stand out at any zoom
            int t = Math.max(2, ppc / 2), off = (ppc - t) / 2;
            for (int cz = viewZ; cz < viewZ + vis; cz++) {
                for (int cx = viewX; cx < viewX + vis; cx++) {
                    if (data.flag(cz * n + cx) != Payloads.ZoneMapData.ORE) continue;
                    int px = x + (cx - viewX) * ppc + off, pz = y + (cz - viewZ) * ppc + off;
                    g.fill(px - 1, pz - 1, px + t + 1, pz + t + 1, 0xFF1A1206);
                    g.fill(px, pz, px + t, pz + t, 0xFF000000 | ORE_DOT);
                }
            }
        }
        if (painting && (tool == Tool.RECT || tool == Tool.ERASE_RECT)) {
            int x0 = Math.min(startX, lastX), x1 = Math.max(startX, lastX), z0 = Math.min(startZ, lastZ), z1 = Math.max(startZ, lastZ);
            int px0 = x + (x0 - viewX) * ppc, pz0 = y + (z0 - viewZ) * ppc, px1 = x + (x1 + 1 - viewX) * ppc, pz1 = y + (z1 + 1 - viewZ) * ppc;
            g.fill(px0, pz0, px1, pz1, tool == Tool.RECT ? 0x4400FF66 : 0x44FF3B30);
            g.outline(px0, pz0, px1 - px0, pz1 - pz0, tool == Tool.RECT ? 0xFF8BFFB0 : 0xFFFF8A80);
        } else if (hoverX >= 0 && contains(mx, my) && (tool == Tool.BRUSH || tool == Tool.ERASER)) {
            int half = brush / 2;
            int px = x + (hoverX - half - viewX) * ppc, pz = y + (hoverZ - half - viewZ) * ppc;
            g.outline(px, pz, brush * ppc, brush * ppc, tool == Tool.BRUSH ? 0xFFFFFFFF : 0xFFFF8A80);
        }
        if (ppc >= 2) borders(g, vis, ppc);   // VIS3: crisp region outlines on the cell edges
        for (Payloads.MapMarker m : data.markers()) {   // VIS3: item icons on a dark disc instead of coloured squares
            int ix = zone.cellX(m.x()), iz = zone.cellZ(m.z());
            if (ix < viewX - 1 || iz < viewZ - 1 || ix > viewX + vis || iz > viewZ + vis) continue;
            int cx = x + (ix - viewX) * ppc + ppc / 2, cz = y + (iz - viewZ) * ppc + ppc / 2;
            boolean small = m.kind() == Payloads.MapMarker.BED_OPEN || m.kind() == Payloads.MapMarker.BED_CLOSED || m.kind() == Payloads.MapMarker.CHEST;
            if (small && sub > 1 && ppc < 8) {   // VIS6: on the detailed overview beds and chests are pins, so the houses stay visible
                int rgb = m.kind() == Payloads.MapMarker.BED_OPEN ? 0xFFFFFFFF : m.kind() == Payloads.MapMarker.BED_CLOSED ? 0xFFFF5A4E : CHEST;
                g.fill(cx - 2, cz - 2, cx + 2, cz + 2, 0xE00A0D11);
                g.fill(cx - 1, cz - 1, cx + 1, cz + 1, rgb);
                continue;
            }
            marker(g, m.kind(), cx, cz, m.kind() == Payloads.MapMarker.HALL ? 1.0f : Math.max(0.5f, Math.min(0.8f, ppc / 8f)));
        }
        townLabels(g, vis, ppc);
        settlers(g, vis, ppc, mx, my);
        player(g, vis, ppc);
        armies(g, size);   // WAR2
        vignette(g, size);
        hoverCell = null;
        if (hoverX >= 0 && contains(mx, my)) hoverCell = new int[]{hoverX, hoverZ};
        g.disableScissor();
        g.outline(x - 1, y - 1, viewSize + 2, viewSize + 2, HhScreen.TRIM_DARK);
        compassAndScale(g, size, ppc);
        hoverInfo(g, mx, my);
    }

    // ---- VIS3: map details ------------------------------------------------------------------------

    private int[] hoverCell;
    private static final net.minecraft.world.item.ItemStack[] ICONS = {
            new net.minecraft.world.item.ItemStack(io.github.operagtx.hearthholm.registry.ModBlocks.CONSTRUCTION_STAKE),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.CHEST),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BARREL),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BELL),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BED.red()),
            new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BED.gray())};
    private static final String[] MARKER_KEYS = {"site", "chest", "warehouse", "hall", "bed_open", "bed_closed"};

    /** One region of the map for the outlines: 0 none, else a colour. */
    private int regionColor(int ix, int iz) {
        if (territoryMode && landMode) {
            if (foreignAt(ix, iz)) return 0xFFFF5A4E;
            if (quarterAt(ix, iz)) return 0xFF6FA8FF;
            return zone.get(data.layerY(), ix, iz) ? 0xFF7CF06A : 0;
        }
        if (territoryMode) return zone.get(data.layerY(), ix, iz) ? 0xFFFF5A4E : inTerritoryRadius(ix, iz) ? 0xFFFFD35A : 0;
        return zone.get(data.layerY(), ix, iz) ? 0xFFFFD35A : 0;
    }

    private void borders(GuiGraphicsExtractor g, int vis, int ppc) {
        int t = ppc >= 8 ? 2 : 1;
        for (int cz = viewZ; cz < viewZ + vis; cz++) {
            for (int cx = viewX; cx < viewX + vis; cx++) {
                int c = regionColor(cx, cz);
                if (c == 0) continue;
                int px = x + (cx - viewX) * ppc, pz = y + (cz - viewZ) * ppc;
                if (regionColor(cx, cz - 1) != c) g.fill(px, pz, px + ppc, pz + t, c);
                if (regionColor(cx, cz + 1) != c) g.fill(px, pz + ppc - t, px + ppc, pz + ppc, c);
                if (regionColor(cx - 1, cz) != c) g.fill(px, pz, px + t, pz + ppc, c);
                if (regionColor(cx + 1, cz) != c) g.fill(px + ppc - t, pz, px + ppc, pz + ppc, c);
            }
        }
    }

    private static void marker(GuiGraphicsExtractor g, int kind, int cx, int cz, float scale) {
        if (kind < 0 || kind >= ICONS.length) return;
        int r = Math.round(9 * scale);
        g.fill(cx - r, cz - r + 1, cx + r, cz + r - 1, 0xC00A0D11);   // a dark, slightly rounded backdrop
        g.fill(cx - r + 1, cz - r, cx + r - 1, cz + r, 0xC00A0D11);
        if (kind == Payloads.MapMarker.HALL) g.outline(cx - r, cz - r, 2 * r, 2 * r, HALL);
        g.pose().pushMatrix();
        g.pose().translate(cx - 8 * scale, cz - 8 * scale);
        g.pose().scale(scale, scale);
        g.fakeItem(ICONS[kind], 0, 0);
        g.pose().popMatrix();
        if (kind == Payloads.MapMarker.BED_CLOSED) g.fill(cx + r - 4, cz - r, cx + r, cz - r + 4, 0xFFFF5A4E);   // red corner: a closed place
    }

    /** WAR2: marching armies - a sword (own, gold) or an axe (enemy, red) with a dotted route to the target; an army
     *  off the map sits on its edge with an arrow pointing to it. */
    private void armies(GuiGraphicsExtractor g, int size) {
        var font = Minecraft.getInstance().font;
        for (var a : io.github.operagtx.hearthholm.client.ClientWar.armies()) {
            int col = a.enemy() ? 0xFFFF5A4E : HALL;
            float ax = screenX(a.x()), az = screenZ(a.z()), tx = screenX(a.tx()), tz = screenZ(a.tz());
            // dotted route
            float dx = tx - ax, dz = tz - az, len = (float) Math.sqrt(dx * dx + dz * dz);
            for (float t = 0; t < len; t += 5) {
                int px = Math.round(ax + dx * t / len), pz = Math.round(az + dz * t / len);
                if (px < x || pz < y || px >= x + size || pz >= y + size) continue;
                g.fill(px, pz, px + 2, pz + 2, (col & 0xFFFFFF) | 0xB0000000);
            }
            boolean inside = ax >= x + 6 && az >= y + 6 && ax < x + size - 6 && az < y + size - 6;
            int cx = Math.round(Math.max(x + 9, Math.min(x + size - 10, ax)));
            int cz = Math.round(Math.max(y + 9, Math.min(y + size - 10, az)));
            g.fill(cx - 8, cz - 7, cx + 8, cz + 7, 0xE00A0D11);
            g.fill(cx - 7, cz - 8, cx + 7, cz + 8, 0xE00A0D11);
            g.outline(cx - 8, cz - 8, 16, 16, col);
            g.pose().pushMatrix();
            g.pose().translate(cx - 6f, cz - 6f);
            g.pose().scale(0.75f, 0.75f);
            g.fakeItem(new net.minecraft.world.item.ItemStack(a.enemy() ? net.minecraft.world.item.Items.IRON_AXE : net.minecraft.world.item.Items.IRON_SWORD), 0, 0);
            g.pose().popMatrix();
            if (!inside) {   // a small arrow on the edge, pointing out to the army
                float ox = ax - cx, oz = az - cz, ol = Math.max(1f, (float) Math.sqrt(ox * ox + oz * oz));
                int hx = Math.round(cx + ox / ol * 11), hz = Math.round(cz + oz / ol * 11);
                g.fill(hx - 1, hz - 1, hx + 2, hz + 2, col);
            }
            String n = String.valueOf(a.n());
            g.text(font, n, cx + 9 - font.width(n), cz + 1, 0xFFFFFFFF, true);
        }
    }

    /** The player as a white arrow pointing where they look (only when they stand on the map). */
    private void player(GuiGraphicsExtractor g, int vis, int ppc) {
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if (p == null) return;
        double fx = (p.getX() - data.originX()) / data.cell(), fz = (p.getZ() - data.originZ()) / data.cell();
        if (fx < viewX || fz < viewZ || fx >= viewX + vis || fz >= viewZ + vis) return;
        float px = x + (float) ((fx - viewX) * ppc), pz = y + (float) ((fz - viewZ) * ppc);
        double yaw = Math.toRadians(p.getYRot());
        double dx = -Math.sin(yaw), dz = Math.cos(yaw);
        for (int i = -3; i <= 6; i++) {   // shaft and head of the arrow, outlined in black
            int w = i >= 3 ? 7 - i : 1;
            for (int s2 = -w; s2 <= w; s2++) {
                int ax = Math.round(px + (float) (dx * i - dz * s2 * 0.6)), az = Math.round(pz + (float) (dz * i + dx * s2 * 0.6));
                g.fill(ax - 1, az - 1, ax + 2, az + 2, 0xFF000000);
            }
        }
        for (int i = -2; i <= 5; i++) {
            int w = i >= 3 ? 6 - i : 0;
            for (int s2 = -w; s2 <= w; s2++) {
                int ax = Math.round(px + (float) (dx * i - dz * s2 * 0.6)), az = Math.round(pz + (float) (dz * i + dx * s2 * 0.6));
                g.fill(ax, az, ax + 1, az + 1, 0xFFFFFFFF);
            }
        }
    }

    // ---- VIS6: residents, town names, vignette ------------------------------------------------------

    private List<Payloads.TerritoryMapData.TownLabel> towns = List.of();
    private @Nullable io.github.operagtx.hearthholm.entity.SettlerEntity hoverSettler;
    private String highlight = "";

    /** VIS6: town names written at their halls (territory map). */
    public void setTowns(List<Payloads.TerritoryMapData.TownLabel> towns) { this.towns = towns; }

    /** VIS6: the name of the settler drawn with a white ring (the site's worker). */
    public void setHighlight(String name) { this.highlight = name == null ? "" : name; }

    private float screenX(double worldX) { return x + (float) (((worldX - data.originX()) / data.cell() - viewX) * ppc()); }
    private float screenZ(double worldZ) { return y + (float) (((worldZ - data.originZ()) / data.cell() - viewZ) * ppc()); }

    private void townLabels(GuiGraphicsExtractor g, int vis, int ppc) {
        var font = Minecraft.getInstance().font;
        int size = vis * ppc;
        List<int[]> placed = new ArrayList<>();
        for (Payloads.TerritoryMapData.TownLabel t : towns) {
            int cx = Math.round(screenX(t.x() + 0.5)), hz = Math.round(screenZ(t.z() + 0.5));
            if (cx < x - 40 || cx > x + size + 40 || hz < y - 10 || hz > y + size + 10) continue;
            net.minecraft.network.chat.Component name = t.name();
            int w = font.width(name);
            int lx = Math.max(x + 2, Math.min(x + size - w - 2, cx - w / 2));
            // above the hall's bell; a label that would cover another one goes below the hall, then further down
            int[] tries = {hz - 24, hz + 12, hz + 26, hz - 38, hz + 40};
            int lz = tries[0];
            for (int tz : tries) {
                int cz = Math.max(y + 2, Math.min(y + size - 11, tz));
                boolean free = true;
                for (int[] r : placed) if (lx - 3 < r[2] && lx + w + 3 > r[0] && cz - 2 < r[3] && cz + 11 > r[1]) { free = false; break; }
                lz = cz;
                if (free) break;
            }
            placed.add(new int[]{lx - 3, lz - 2, lx + w + 3, lz + 11});
            int frame = t.own() ? HALL : 0xFFFF7A6E;
            g.fill(lx - 3, lz - 2, lx + w + 3, lz + 10, 0xD00A0D11);
            g.fill(lx - 3, lz + 10, lx + w + 3, lz + 11, frame);
            g.text(font, name, lx, lz, t.own() ? 0xFFFFE7A0 : 0xFFFFB0A8, true);
        }
    }

    /** VIS6: residents standing on the map as profession-coloured dots; hover one for its name and trade. */
    private void settlers(GuiGraphicsExtractor g, int vis, int ppc, int mx, int my) {
        hoverSettler = null;
        var level = Minecraft.getInstance().level;
        if (level == null || layered()) return;
        double x0 = data.originX() + viewX * (double) data.cell(), z0 = data.originZ() + viewZ * (double) data.cell();
        double span = vis * (double) data.cell();
        var box = new net.minecraft.world.phys.AABB(x0, level.getMinY(), z0, x0 + span, level.getMaxY(), z0 + span);
        double best = 25;
        for (var s : level.getEntitiesOfClass(io.github.operagtx.hearthholm.entity.SettlerEntity.class, box)) {
            int sx = Math.round(screenX(s.getX())), sz = Math.round(screenZ(s.getZ()));
            int rgb = 0xFF000000 | s.profession().color();
            double ppb = ppc / (double) data.cell();   // pixels per block: the dot stays about two blocks wide
            int r = ppb >= 4 ? 3 : ppb >= 2 ? 2 : 1;
            if (!highlight.isEmpty() && highlight.equals(s.getName().getString())) {
                g.fill(sx - r - 2, sz - r - 2, sx + r + 3, sz + r + 3, 0xFFFFFFFF);
            }
            g.fill(sx - r - 1, sz - r, sx + r + 2, sz + r + 1, 0xFF0A0D11);
            g.fill(sx - r, sz - r - 1, sx + r + 1, sz + r + 2, 0xFF0A0D11);
            g.fill(sx - r, sz - r, sx + r + 1, sz + r + 1, rgb);
            g.fill(sx - r, sz - r, sx - r + 1, sz - r + 1, 0x80FFFFFF);   // a tiny highlight so the dot reads as a bead
            double d = (mx - sx) * (double) (mx - sx) + (my - sz) * (double) (my - sz);
            if (d < best) { best = d; hoverSettler = s; }
        }
    }

    /** VIS6: a soft dark edge so the map sits inside its frame. */
    private void vignette(GuiGraphicsExtractor g, int size) {
        for (int i = 0; i < 6; i++) {
            int a = (0x48 - i * 0x0C) << 24;
            g.fill(x + i, y + i, x + size - i, y + i + 1, a);
            g.fill(x + i, y + size - i - 1, x + size - i, y + size - i, a);
            g.fill(x + i, y + i + 1, x + i + 1, y + size - i - 1, a);
            g.fill(x + size - i - 1, y + i + 1, x + size - i, y + size - i - 1, a);
        }
    }

    private void compassAndScale(GuiGraphicsExtractor g, int size, int ppc) {
        var font = net.minecraft.client.Minecraft.getInstance().font;
        // compass rose in the top-right corner: north is up
        int cx = x + size - 10, cy = y + 11;
        g.fill(cx - 8, cy - 9, cx + 8, cy + 9, 0xB00A0D11);
        g.fill(cx, cy - 7, cx + 1, cy + 1, 0xFFFF5A4E);
        g.fill(cx - 1, cy - 5, cx + 2, cy - 4, 0xFFFF5A4E);
        g.fill(cx, cy + 1, cx + 1, cy + 7, 0xFFD5DCE6);
        net.minecraft.network.chat.Component n = net.minecraft.network.chat.Component.translatable("gui.hearthholm.map.north");
        g.text(font, n, cx - font.width(n) / 2 + 1, cy - 17 < y ? cy + 9 : cy - 17, 0xFFFF8A80, true);
        // scale bar in the bottom-left corner: a round number of blocks about 40 px long
        int blocksPerPx = Math.max(1, data.cell()) ;
        double pxPerBlock = ppc / (double) blocksPerPx;
        int[] steps = {4, 8, 16, 32, 64, 128, 256};
        int len = steps[steps.length - 1];
        for (int st : steps) if (st * pxPerBlock >= 30) { len = st; break; }
        int w = (int) Math.round(len * pxPerBlock);
        int bx = x + 5, by = y + size - 6;
        net.minecraft.network.chat.Component label = net.minecraft.network.chat.Component.translatable("gui.hearthholm.map.scale", len);
        g.fill(bx - 3, by - 13, bx + Math.max(w, font.width(label)) + 3, by + 3, 0xB00A0D11);
        g.fill(bx, by, bx + w, by + 2, 0xFFFFFFFF);
        g.fill(bx, by - 3, bx + 1, by + 2, 0xFFFFFFFF);
        g.fill(bx + w - 1, by - 3, bx + w, by + 2, 0xFFFFFFFF);
        g.fill(bx + w / 2, by - 2, bx + w / 2 + 1, by + 2, 0xFFFFFFFF);
        g.text(font, label, bx, by - 11, 0xFFD5DCE6, true);
    }

    /** Hovered cell: world coordinates, what land it is and the marker standing there. */
    private void hoverInfo(GuiGraphicsExtractor g, int mx, int my) {
        if (hoverCell == null || painting) return;
        int ix = hoverCell[0], iz = hoverCell[1];
        List<net.minecraft.network.chat.Component> lines = new ArrayList<>();
        if (hoverSettler != null) {   // VIS6: a resident under the cursor comes first
            lines.add(hoverSettler.getName().copy().withStyle(s -> s.withColor(0xFFFFFFFF)));
            lines.add(hoverSettler.profession().label().copy().withStyle(s -> s.withColor(0xFF000000 | hoverSettler.profession().color())));
        }
        lines.add(net.minecraft.network.chat.Component.translatable("gui.hearthholm.map.coords", zone.blockX(ix) + data.cell() / 2, zone.blockZ(iz) + data.cell() / 2).withStyle(s -> s.withColor(0xFFD5DCE6)));
        String land = null;
        if (territoryMode && foreignAt(ix, iz)) land = "foreign";
        else if (territoryMode && quarterAt(ix, iz)) land = "quarter";
        else if (territoryMode && landAt(ix, iz)) land = "own";
        else if (!territoryMode && zone.get(data.layerY(), ix, iz)) land = "zone";
        if (land != null) lines.add(net.minecraft.network.chat.Component.translatable("gui.hearthholm.map.land." + land).withStyle(s -> s.withColor(0xFF8C97A8)));
        for (Payloads.MapMarker m : data.markers()) {
            if (zone.cellX(m.x()) == ix && zone.cellZ(m.z()) == iz && m.kind() >= 0 && m.kind() < MARKER_KEYS.length) {
                lines.add(0, net.minecraft.network.chat.Component.translatable("gui.hearthholm.map.marker." + MARKER_KEYS[m.kind()]).withStyle(s -> s.withColor(0xFFFFD35A)));
            }
        }
        g.setTooltipForNextFrame(net.minecraft.client.Minecraft.getInstance().font, lines, java.util.Optional.empty(), mx, my);
    }

    public static int legendColor(int kind) {
        return 0xFF000000 | (kind == 0 ? SITE : kind == 1 ? CHEST : WAREHOUSE);
    }

    public static int hallRgb() { return HALL; }

    public static int bedOpenRgb() { return BED_OPEN; }

    public static int bedClosedRgb() { return BED_CLOSED; }

    public static int zoneRgb() { return 0xFF000000 | ZONE_RGB; }

    public static int blockedRgb() { return 0xFF000000 | BLOCKED_RGB; }

    public static int oreRgb() { return 0xFF000000 | ORE_DOT; }

    public static int trunkRgb() { return 0xFF000000 | TREE_TRUNK; }
}
