package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.town.BuildingBonuses;
import io.github.operagtx.hearthholm.town.council.PlotFinder;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Wave T1: per-settlement bitmask of 4x4 world-aligned closed territory cells where beds do not count,
 * warehouse chests are ignored, the council never builds, and non-fighting settlers do not enter.
 */
public final class TerritoryMask {
    public static final int REQUEST_GAP_TICKS = 10;

    private static final Map<UUID, Long> LAST_REQUEST = new HashMap<>();
    /** Test diagnostics. */
    public static int served, throttled, rejected, applied;

    public static final Codec<TerritoryMask> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.INT.optionalFieldOf("size", Balance.TERRITORY_MASK_CELLS).forGetter(TerritoryMask::size),
            Codec.INT.optionalFieldOf("ox", 0).forGetter(m -> m.originCellX),
            Codec.INT.optionalFieldOf("oz", 0).forGetter(m -> m.originCellZ),
            Codec.LONG.listOf().optionalFieldOf("bits", List.of()).forGetter(TerritoryMask::encodeBits)
    ).apply(i, TerritoryMask::fromSaved));

    private int size;
    private int originCellX, originCellZ;
    private long @Nullable [] bits;
    private int closedCount;

    public TerritoryMask() {
        this.size = Balance.TERRITORY_MASK_CELLS;
    }

    private TerritoryMask(int size, int originCellX, int originCellZ, long @Nullable [] bits, int closedCount) {
        this.size = Math.max(1, Math.min(256, size));
        this.originCellX = originCellX;
        this.originCellZ = originCellZ;
        this.bits = bits;
        this.closedCount = closedCount;
    }

    private static TerritoryMask fromSaved(int size, int ox, int oz, List<Long> savedBits) {
        int clampedSize = Math.max(1, Math.min(256, size));
        if (savedBits.isEmpty()) return new TerritoryMask(clampedSize, ox, oz, null, 0);
        int words = wordsFor(clampedSize);
        long[] arr = new long[words];
        int count = 0;
        for (int i = 0; i < Math.min(words, savedBits.size()); i++) {
            arr[i] = savedBits.get(i);
            count += Long.bitCount(arr[i]);
        }
        if (count == 0) return new TerritoryMask(clampedSize, ox, oz, null, 0);
        return new TerritoryMask(clampedSize, ox, oz, arr, count);
    }

    private List<Long> encodeBits() {
        if (bits == null || closedCount == 0) return List.of();
        List<Long> out = new ArrayList<>(bits.length);
        for (long v : bits) out.add(v);
        return out;
    }

    private static int wordsFor(int n) {
        return (n * n + 63) >>> 6;
    }

    public static void reset() {
        LAST_REQUEST.clear();
        served = throttled = rejected = applied = 0;
    }

    public int size() {
        return size > 0 ? size : Balance.TERRITORY_MASK_CELLS;
    }

    public static int cellSize() {
        return Math.max(1, Balance.TERRITORY_CELL);
    }

    public boolean isEmpty() {
        return closedCount == 0;
    }

    public int closedCount() {
        return closedCount;
    }

    public int originCellX(Settlement st) {
        return bits != null ? originCellX : Math.floorDiv(st.center.getX(), cellSize()) - size() / 2;
    }

    public int originCellZ(Settlement st) {
        return bits != null ? originCellZ : Math.floorDiv(st.center.getZ(), cellSize()) - size() / 2;
    }

    public void ensureOrigin(Settlement st) {
        if (bits == null) {
            int n = size();
            this.size = n;
            this.originCellX = Math.floorDiv(st.center.getX(), cellSize()) - n / 2;
            this.originCellZ = Math.floorDiv(st.center.getZ(), cellSize()) - n / 2;
        }
    }

    public long[] copyBits() {
        int words = wordsFor(size());
        if (bits == null) return new long[words];
        return Arrays.copyOf(bits, words);
    }

    public boolean getLocal(int ix, int iz) {
        long[] b = bits;
        int n = size();
        if (b == null || closedCount == 0 || ix < 0 || iz < 0 || ix >= n || iz >= n) return false;
        int i = iz * n + ix;
        return (b[i >>> 6] & (1L << (i & 63))) != 0L;
    }

    public boolean getCellWorld(int cx, int cz) {
        long[] b = bits;
        if (b == null || closedCount == 0) return false;
        int ix = cx - originCellX;
        int iz = cz - originCellZ;
        int n = size;
        if (ix < 0 || iz < 0 || ix >= n || iz >= n) return false;
        int i = iz * n + ix;
        return (b[i >>> 6] & (1L << (i & 63))) != 0L;
    }

    public boolean getBlockRaw(int blockX, int blockZ) {
        if (bits == null || closedCount == 0) return false;
        int c = cellSize();
        return getCellWorld(Math.floorDiv(blockX, c), Math.floorDiv(blockZ, c));
    }

    public int setRect(int x0, int z0, int x1, int z1, boolean on) {
        int n = size();
        int ax = Math.max(0, Math.min(x0, x1)), bx = Math.min(n - 1, Math.max(x0, x1));
        int az = Math.max(0, Math.min(z0, z1)), bz = Math.min(n - 1, Math.max(z0, z1));
        if (ax > bx || az > bz) return 0;
        if (bits == null) {
            if (!on) return 0;
            bits = new long[wordsFor(n)];
        }
        int changed = 0;
        for (int z = az; z <= bz; z++) {
            for (int x = ax; x <= bx; x++) {
                int i = z * n + x;
                long mask = 1L << (i & 63);
                boolean was = (bits[i >>> 6] & mask) != 0L;
                if (was == on) continue;
                bits[i >>> 6] ^= mask;
                changed++;
                closedCount += on ? 1 : -1;
            }
        }
        if (closedCount <= 0) {
            closedCount = 0;
            bits = null;
        }
        return changed;
    }

    /** Wave W4: sets one cell by world cell coordinates (the grid is placed around the hall on first use); false when outside the grid or unchanged. */
    public boolean setCellWorld(Settlement st, int cx, int cz, boolean on) {
        ensureOrigin(st);
        int ix = cx - originCellX, iz = cz - originCellZ, n = size();
        if (ix < 0 || iz < 0 || ix >= n || iz >= n) return false;
        return setRect(ix, iz, ix, iz, on) > 0;
    }

    public void clearAll() {
        bits = null;
        closedCount = 0;
    }

    // ---- O(1) settlement checks (zero allocations) ---------------------------------------------

    public static boolean closed(@Nullable Settlement st, @Nullable BlockPos pos) {
        return pos != null && closed(st, pos.getX(), pos.getZ());
    }

    /** O(1) check whether column ({@code blockX}, {@code blockZ}) is closed inside {@code st}'s active territory. */
    public static boolean closed(@Nullable Settlement st, int blockX, int blockZ) {
        if (st == null || st.closedZone == null || st.closedZone.closedCount == 0) return false;
        return st.closedZone.getBlockRaw(blockX, blockZ) && Land.in(st, blockX, blockZ);   // wave W4: closed cells count only on the town's land
    }

    /** True if any block in inclusive rectangle {@code [x0..x1] x [z0..z1]} falls inside an active closed cell. */
    public static boolean intersectsClosed(@Nullable Settlement st, int x0, int x1, int z0, int z1) {
        if (st == null || st.closedZone == null || st.closedZone.closedCount == 0) return false;
        TerritoryMask m = st.closedZone;
        int c = cellSize();
        int cx0 = Math.floorDiv(x0, c), cx1 = Math.floorDiv(x1, c);
        int cz0 = Math.floorDiv(z0, c), cz1 = Math.floorDiv(z1, c);
        for (int cz = cz0; cz <= cz1; cz++) {
            int bz0 = Math.max(z0, cz * c), bz1 = Math.min(z1, cz * c + c - 1);
            for (int cx = cx0; cx <= cx1; cx++) {
                if (!m.getCellWorld(cx, cz)) continue;
                int bx0 = Math.max(x0, cx * c), bx1 = Math.min(x1, cx * c + c - 1);
                for (int bz = bz0; bz <= bz1; bz++) {
                    for (int bx = bx0; bx <= bx1; bx++) {
                        if (closed(st, bx, bz)) return true;
                    }
                }
            }
        }
        return false;
    }

    /** Spec exceptions for entering/walking through closed cells: combat chase, already inside, or player-placed build project. */
    public static boolean mayEnterClosed(SettlerEntity s, Settlement st) {
        if ((s.isCombatant() || s.isMiner()) && s.getTarget() != null && s.getTarget().isAlive()) return true;
        if (closed(st, s.getBlockX(), s.getBlockZ())) return true;
        return s.isBuildingPlayerProject();
    }

    public static boolean blocksWalk(SettlerEntity s, BlockPos pos) {
        Settlement st = s.settlement();
        return st != null && closed(st, pos) && !mayEnterClosed(s, st);
    }

    public static int countClosedBeds(Settlement st) {
        int n = 0;
        for (BuildingRecord b : st.buildings) {
            if (!b.is(BuildingRecord.HOUSING) || !b.valid()) continue;
            for (BlockPos p : b.beds()) {
                if (closed(st, p)) n++;
            }
        }
        return n;
    }

    // ---- Server snapshot & C2S edits ------------------------------------------------------------

    public static void handleRequest(ServerPlayer player, Payloads.TerritoryMapRequest req) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.deskSettlement(level, req.desk());
        if (s == null || !SettlementService.canManage(player, s)) return;
        double maxDist = Balance.TERRITORY_EDIT_REACH * 2.0;
        if (player.distanceToSqr(Vec3.atCenterOf(req.desk())) > maxDist * maxDist) return;
        send(player, level, s);
    }

    private static boolean send(ServerPlayer player, ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        Long last = LAST_REQUEST.get(player.getUUID());
        if (last != null && now - last < REQUEST_GAP_TICKS && now >= last) {
            throttled++;
            return false;
        }
        LAST_REQUEST.put(player.getUUID(), now);
        io.github.operagtx.hearthholm.network.Net.send(player, snapshot(level, s));
        served++;
        return true;
    }

    public static Payloads.TerritoryMapData snapshot(ServerLevel level, Settlement s) {
        TerritoryMask m = s.closedZone;
        int n = m.size();
        int cell = cellSize();
        int ocx = m.originCellX(s);
        int ocz = m.originCellZ(s);
        int originX = ocx * cell;
        int originZ = ocz * cell;

        byte[] colors = new byte[n * n];
        byte[] flags = new byte[(n * n + 3) / 4];
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int[] prevH = new int[n];
        Arrays.fill(prevH, Integer.MIN_VALUE);
        int minY = level.getMinY();

        for (int iz = 0; iz < n; iz++) {
            for (int ix = 0; ix < n; ix++) {
                int x = originX + ix * cell + cell / 2;
                int z = originZ + iz * cell + cell / 2;
                int i = iz * n + ix;
                if (!level.hasChunkAt(mp.set(x, minY, z))) {
                    prevH[ix] = Integer.MIN_VALUE;
                    continue;
                }
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                BlockState st = level.getBlockState(mp.set(x, y, z));
                while (y > minY && (st.isAir() || st.getMapColor(level, mp) == MapColor.NONE)) {
                    st = level.getBlockState(mp.set(x, --y, z));
                }
                int flag = 0;
                if (st.is(BlockTags.LOGS)) {
                    flag = Payloads.ZoneMapData.LOG;
                } else if (st.is(BlockTags.LEAVES)) {
                    flag = Payloads.ZoneMapData.LEAF;
                    for (int dy = 1; dy <= 14; dy++) {
                        BlockState below = level.getBlockState(mp.set(x, y - dy, z));
                        if (below.is(BlockTags.LOGS)) { flag = Payloads.ZoneMapData.LOG; break; }
                        if (!below.is(BlockTags.LEAVES) && !below.isAir()) break;
                    }
                }
                flags[i >> 2] |= (byte) (flag << ((i & 3) * 2));
                MapColor color = st.getMapColor(level, mp.set(x, y, z));
                MapColor.Brightness b;
                if ((!st.getFluidState().isEmpty() && st.getFluidState().is(Fluids.WATER)) || color == MapColor.WATER) {
                    int depth = 0;
                    BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos(x, y, z);
                    while (depth < 12 && y - depth > minY && !level.getFluidState(q.set(x, y - depth - 1, z)).isEmpty()) depth++;
                    double d = depth * 0.1 + ((ix + iz) & 1) * 0.2;
                    b = d < 0.5 ? MapColor.Brightness.HIGH : d > 0.9 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                    prevH[ix] = y;
                } else {
                    int north = prevH[ix] == Integer.MIN_VALUE ? y : prevH[ix];
                    double d = (y - north) * 4.0 / (cell + 4) + (((ix + iz) & 1) - 0.5) * 0.4;
                    b = d > 0.6 ? MapColor.Brightness.HIGH : d < -0.6 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                    prevH[ix] = y;
                }
                colors[i] = color.getPackedId(b);
            }
        }

        List<Payloads.MapMarker> markers = new ArrayList<>();
        markers.add(new Payloads.MapMarker(Payloads.MapMarker.HALL, s.center.getX(), s.center.getZ()));
        Set<BlockPos> seen = new HashSet<>();
        for (BuildingRecord b : s.buildings) {
            if (!b.valid() || !b.is(BuildingRecord.WAREHOUSE)) continue;
            for (BlockPos p : b.containers()) {
                if (seen.add(p)) markers.add(new Payloads.MapMarker(Payloads.MapMarker.WAREHOUSE, p.getX(), p.getZ()));
            }
        }
        int bedsOpen = 0, bedsClosed = 0;
        seen.clear();
        for (BuildingRecord b : s.buildings) {
            if (!b.valid() || !b.is(BuildingRecord.HOUSING)) continue;
            for (BlockPos p : b.beds()) {
                if (!seen.add(p)) continue;
                boolean cl = closed(s, p);
                if (cl) bedsClosed++; else bedsOpen++;
                markers.add(new Payloads.MapMarker(cl ? Payloads.MapMarker.BED_CLOSED : Payloads.MapMarker.BED_OPEN, p.getX(), p.getZ()));
            }
        }

        // wave W4: the town's land, its quarters and neighbours' land on the same grid
        int words = (n * n + 63) >>> 6;
        long[] landBits = new long[words], quarterBits = new long[words], foreignBits = new long[words];
        List<Settlement> others = new ArrayList<>();
        for (Settlement t : SettlementService.manager(level).all()) if (t != s && t.dimension.equals(s.dimension)) others.add(t);
        for (int iz = 0; iz < n; iz++) {
            for (int ix = 0; ix < n; ix++) {
                int i = iz * n + ix;
                int x0 = originX + ix * cell, z0 = originZ + iz * cell, x1 = x0 + cell - 1, z1 = z0 + cell - 1;
                long bit = 1L << (i & 63);
                if (s.land.ready() ? s.land.cells.getCellWorld(ocx + ix, ocz + iz) : Land.in(s, x0 + cell / 2, z0 + cell / 2)) landBits[i >>> 6] |= bit;
                for (Land.Quarter q : s.land.quarters) if (q.overlaps(x0, z0, x1, z1)) { quarterBits[i >>> 6] |= bit; break; }
                for (Settlement t : others) if (Land.intersects(t, x0, z0, x1, z1)) { foreignBits[i >>> 6] |= bit; break; }
            }
        }

        return new Payloads.TerritoryMapData(
                s.center, s.displayName(), n, cell, originX, originZ,
                s.center.getX(), s.center.getZ(), s.radius(),
                colors, flags, m.copyBits(), markers, bedsOpen, bedsClosed,
                landBits, quarterBits, foreignBits, s.land.cellCount(), Land.budget(s), s.land.quarters.size(),
                io.github.operagtx.hearthholm.zone.MapSampler.surface(level, originX, originZ, n * cell), townLabels(s, others, originX, originZ, n * cell));
    }

    /** Wave VIS6: this town and the neighbours whose hall lies on the map, for the name labels. */
    private static List<Payloads.TerritoryMapData.TownLabel> townLabels(Settlement s, List<Settlement> others, int ox, int oz, int blocks) {
        List<Payloads.TerritoryMapData.TownLabel> out = new ArrayList<>();
        out.add(new Payloads.TerritoryMapData.TownLabel(s.displayName(), s.center.getX(), s.center.getZ(), true));
        for (Settlement t : others) {
            int x = t.center.getX(), z = t.center.getZ();
            if (x >= ox && z >= oz && x < ox + blocks && z < oz + blocks) out.add(new Payloads.TerritoryMapData.TownLabel(t.displayName(), x, z, false));
        }
        return out;
    }

    public static boolean handleEdit(ServerPlayer player, Payloads.TerritoryEdit e) {
        ServerLevel level = player.level();
        Settlement s = SettlementService.deskSettlement(level, e.desk());
        if (s == null) {
            rejected++;
            return false;
        }
        if (!SettlementService.canManage(player, s)) {
            SettlementService.say(player, "not_owner", s.ownerName);
            rejected++;
            return false;
        }
        double reach = Balance.TERRITORY_EDIT_REACH;
        if (player.distanceToSqr(Vec3.atCenterOf(e.desk())) > reach * reach) {
            player.sendSystemMessage(Component.translatable("message.hearthholm.territory_far").withStyle(ChatFormatting.RED));
            rejected++;
            return false;
        }
        if (e.op() < Payloads.TerritoryEdit.SET || e.op() > Payloads.TerritoryEdit.CLEAR_ALL) {
            rejected++;
            return false;
        }
        if (e.rects().size() > Payloads.TerritoryEdit.MAX_RECTS) {
            rejected++;
            return false;
        }
        if (e.layer() == Payloads.TerritoryEdit.LAYER_LAND) return editLand(player, level, s, e);
        TerritoryMask m = s.closedZone;
        int n = m.size();
        for (Payloads.Rect r : e.rects()) {
            if (r.x0() > r.x1() || r.z0() > r.z1() || r.x0() < 0 || r.z0() < 0 || r.x1() >= n || r.z1() >= n) {
                rejected++;
                return false;
            }
        }
        if (e.op() == Payloads.TerritoryEdit.CLEAR_ALL) {
            m.clearAll();
        } else {
            m.ensureOrigin(s);
            boolean on = e.op() == Payloads.TerritoryEdit.SET;
            for (Payloads.Rect r : e.rects()) {
                m.setRect(r.x0(), r.z0(), r.x1(), r.z1(), on);
            }
        }

        s.assignBeds();
        SettlementService.manager(level).setDirty();
        BuildingBonuses.invalidate(s.id);
        PlotFinder.clear(s.id);
        applied++;

        LAST_REQUEST.remove(player.getUUID());
        Payloads.TerritoryMapData data = snapshot(level, s);
        io.github.operagtx.hearthholm.network.Net.send(player, data);
        player.sendOverlayMessage(Component.translatable("message.hearthholm.territory_saved", data.bedsOpen(), data.bedsClosed())
                .withStyle(ChatFormatting.GOLD));
        return true;
    }

    /**
     * Wave W4: paints or erases the town's land on the same grid as the closed cells. New cells must not be a neighbour's land
     * or quarter and must fit the tier's budget; the hall's own cell is never erased. "Clear all" returns to the automatic circle.
     */
    private static boolean editLand(ServerPlayer player, ServerLevel level, Settlement s, Payloads.TerritoryEdit e) {
        TerritoryMask grid = s.closedZone;
        int n = grid.size(), cell = cellSize();
        int ocx = grid.originCellX(s), ocz = grid.originCellZ(s);
        for (Payloads.Rect r : e.rects()) {
            if (r.x0() > r.x1() || r.z0() > r.z1() || r.x0() < 0 || r.z0() < 0 || r.x1() >= n || r.z1() >= n) {
                rejected++;
                return false;
            }
        }
        Land land = s.land;
        SettlementManager mgr = SettlementService.manager(level);
        if (e.op() == Payloads.TerritoryEdit.CLEAR_ALL) {
            land.edited = false;
            land.invalidateAuto();
            Land.refresh(mgr);
        } else {
            if (!land.ready()) Land.refresh(mgr);
            boolean on = e.op() == Payloads.TerritoryEdit.SET;
            int hallX = Math.floorDiv(s.center.getX(), cell), hallZ = Math.floorDiv(s.center.getZ(), cell);
            List<long[]> cells = new ArrayList<>();
            for (Payloads.Rect r : e.rects()) {
                for (int iz = r.z0(); iz <= r.z1(); iz++) {
                    for (int ix = r.x0(); ix <= r.x1(); ix++) {
                        int cx = ocx + ix, cz = ocz + iz;
                        if (land.cells.getCellWorld(cx, cz) == on) continue;
                        if (!on && cx == hallX && cz == hallZ) continue;
                        if (on && Land.claimedByOther(mgr, s, cx * cell, cz * cell, cx * cell + cell - 1, cz * cell + cell - 1) != null) continue;
                        cells.add(new long[]{cx, cz});
                    }
                }
            }
            int budget = Land.budget(s), have = land.cellCount();
            if (on && have + cells.size() > Math.max(budget, have)) {
                player.sendOverlayMessage(Component.translatable("message.hearthholm.land_budget", have, budget).withStyle(ChatFormatting.RED));
                rejected++;
                LAST_REQUEST.remove(player.getUUID());
                io.github.operagtx.hearthholm.network.Net.send(player, snapshot(level, s));
                return false;
            }
            for (long[] c : cells) land.cells.setCellWorld(s, (int) c[0], (int) c[1], on);
            land.edited = true;
        }
        land.changed();
        s.assignBeds();
        mgr.setDirty();
        BuildingBonuses.invalidate(s.id);
        PlotFinder.clear(s.id);
        applied++;
        LAST_REQUEST.remove(player.getUUID());
        io.github.operagtx.hearthholm.network.Net.send(player, snapshot(level, s));
        player.sendOverlayMessage(Component.translatable("message.hearthholm.land_saved", land.cellCount(), Land.budget(s)).withStyle(ChatFormatting.GOLD));
        return true;
    }
}
