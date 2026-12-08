package io.github.operagtx.hearthholm.settlement;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.operagtx.hearthholm.core.Balance;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Wave W4: where a settlement really is. The town hall paints its land on the territory map (4 x 4 cells, a budget of cells
 * that grows with the tier), and quarters bought for hearth marks with two boundary stakes add rectangles anywhere nearby -
 * they need not touch the town. Until the owner repaints, the land is the old circle of the tier radius, split with any
 * neighbour by whose hall is nearer; lands of two towns never overlap.
 */
public final class Land {
    /** A quarter bought with two boundary stakes: inclusive block rectangle. */
    public record Quarter(int x0, int z0, int x1, int z1) {
        public static final Codec<Quarter> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("x0").forGetter(Quarter::x0),
                Codec.INT.fieldOf("z0").forGetter(Quarter::z0),
                Codec.INT.fieldOf("x1").forGetter(Quarter::x1),
                Codec.INT.fieldOf("z1").forGetter(Quarter::z1)
        ).apply(i, Quarter::of));

        public static Quarter of(int ax, int az, int bx, int bz) {
            return new Quarter(Math.min(ax, bx), Math.min(az, bz), Math.max(ax, bx), Math.max(az, bz));
        }

        public boolean contains(int x, int z) {
            return x >= x0 && x <= x1 && z >= z0 && z <= z1;
        }

        public boolean overlaps(int ax0, int az0, int ax1, int az1) {
            return ax0 <= x1 && ax1 >= x0 && az0 <= z1 && az1 >= z0;
        }

        public int width() { return x1 - x0 + 1; }
        public int depth() { return z1 - z0 + 1; }
    }

    public static final Codec<Land> CODEC = RecordCodecBuilder.create(i -> i.group(
            TerritoryMask.CODEC.optionalFieldOf("cells", new TerritoryMask()).forGetter(l -> l.cells),
            Codec.BOOL.optionalFieldOf("edited", false).forGetter(l -> l.edited),
            Quarter.CODEC.listOf().optionalFieldOf("quarters", List.of()).forGetter(l -> List.copyOf(l.quarters))
    ).apply(i, (c, e, q) -> {
        Land l = new Land();
        l.cells = c;
        l.edited = e;
        l.quarters.addAll(q);
        l.ready = e;   // painted land is authoritative at once; the automatic circle is filled on the first server tick
        return l;
    }));

    /** Painted (or automatic) land cells around the hall. */
    public TerritoryMask cells = new TerritoryMask();
    /** The owner repainted the land: the tier no longer refills the circle. */
    public boolean edited;
    public final List<Quarter> quarters = new ArrayList<>();

    /** Transient: cells hold the real land (until then the old circle answers). */
    boolean ready;
    private int autoRadius = -1;
    private long autoCenter;
    private int version;
    /** Diagnostics: automatic refills since start. */
    public static int refills;
    private int chunksVersion = -1;
    private List<ChunkPos> chunks = List.of();

    public boolean ready() { return ready; }

    public void changed() { version++; }

    /** Tests and new neighbours: fill the automatic land again. */
    public void invalidateAuto() { autoRadius = -1; }

    // ---- membership ----------------------------------------------------------------------------

    /** Whether column (x, z) belongs to settlement {@code st} (no dimension / height check). */
    public static boolean in(Settlement st, int x, int z) {
        Land l = st.land;
        if (!l.ready) {
            long dx = (long) x - st.center.getX(), dz = (long) z - st.center.getZ();
            long r = st.radius();
            return dx * dx + dz * dz <= r * r;
        }
        if (l.cells.getBlockRaw(x, z)) return true;
        for (int i = 0, n = l.quarters.size(); i < n; i++) if (l.quarters.get(i).contains(x, z)) return true;
        return false;
    }

    /** Whether any block of the inclusive rectangle belongs to {@code st}. */
    public static boolean intersects(Settlement st, int x0, int z0, int x1, int z1) {
        Land l = st.land;
        if (!l.ready) {
            long cx = Math.max(x0, Math.min(x1, st.center.getX())), cz = Math.max(z0, Math.min(z1, st.center.getZ()));
            long dx = cx - st.center.getX(), dz = cz - st.center.getZ();
            long r = st.radius();
            return dx * dx + dz * dz <= r * r;
        }
        for (Quarter q : l.quarters) if (q.overlaps(x0, z0, x1, z1)) return true;
        if (l.cells.isEmpty()) return false;
        int c = TerritoryMask.cellSize();
        for (int cz = Math.floorDiv(z0, c); cz <= Math.floorDiv(z1, c); cz++)
            for (int cx = Math.floorDiv(x0, c); cx <= Math.floorDiv(x1, c); cx++)
                if (l.cells.getCellWorld(cx, cz)) return true;
        return false;
    }

    /** Another settlement of the same dimension owning any block of the rectangle, or null. */
    public static Settlement claimedByOther(SettlementManager m, Settlement self, int x0, int z0, int x1, int z1) {
        for (Settlement t : m.all()) {
            if (t == self || !t.dimension.equals(self.dimension)) continue;
            if (intersects(t, x0, z0, x1, z1)) return t;
        }
        return null;
    }

    /** Cells the hall may paint: the circle of the current radius (the old territory) in 4 x 4 cells. */
    public static int budget(Settlement st) {
        int r = st.radius();
        int c = TerritoryMask.cellSize();
        return (int) Math.round(Math.PI * r * r / (c * c));
    }

    public int cellCount() { return cells.closedCount(); }

    // ---- automatic land ------------------------------------------------------------------------

    /** Fills or refills automatic lands (first tick after loading, tier growth, a hall moved, a new neighbour). Cheap when nothing changed. */
    public static void refresh(SettlementManager m) {
        for (Settlement s : m.all()) {
            Land l = s.land;
            if (l.edited) { l.ready = true; continue; }
            long c = s.center.asLong();
            int r = s.radius();
            // refill only when the town grows or moves: a radius that dips for a moment (hall chunk unloaded) keeps the land
            if (l.ready && r <= l.autoRadius && l.autoCenter == c) continue;
            autoFill(m, s, r);
            refills++;
            l.autoRadius = r;
            l.autoCenter = c;
            l.ready = true;
            l.version++;
        }
    }

    /** A new or removed settlement: neighbours split their automatic circles again. */
    public static void invalidateAll(SettlementManager m) {
        for (Settlement s : m.all()) s.land.autoRadius = -1;
    }

    private static void autoFill(SettlementManager m, Settlement s, int r) {
        TerritoryMask mask = new TerritoryMask();
        mask.ensureOrigin(s);
        int n = mask.size(), c = TerritoryMask.cellSize();
        int ox = mask.originCellX(s), oz = mask.originCellZ(s);
        List<Settlement> others = new ArrayList<>();
        for (Settlement t : m.all()) if (t != s && t.dimension.equals(s.dimension)) others.add(t);
        long[] otherR2 = new long[others.size()];
        for (int i = 0; i < otherR2.length; i++) { long tr = others.get(i).radius(); otherR2[i] = tr * tr; }
        long r2 = (long) r * r;
        for (int iz = 0; iz < n; iz++) {
            for (int ix = 0; ix < n; ix++) {
                int x0 = (ox + ix) * c, z0 = (oz + iz) * c;
                int wx = x0 + c / 2, wz = z0 + c / 2;
                long dx = wx - s.center.getX(), dz = wz - s.center.getZ();
                long d2 = dx * dx + dz * dz;
                if (d2 > r2) continue;
                if (foreignForAuto(s, others, otherR2, x0, z0, x0 + c - 1, z0 + c - 1, d2)) continue;
                mask.setRect(ix, iz, ix, iz, true);
            }
        }
        s.land.cells = mask;
    }

    /** A cell belongs to a neighbour: its painted land or quarters, or its own automatic circle where its hall is nearer. */
    private static boolean foreignForAuto(Settlement s, List<Settlement> others, long[] otherR2, int x0, int z0, int x1, int z1, long myD2) {
        int wx = (x0 + x1 + 1) / 2, wz = (z0 + z1 + 1) / 2;
        for (int i = 0; i < others.size(); i++) {
            Settlement t = others.get(i);
            for (Quarter q : t.land.quarters) if (q.overlaps(x0, z0, x1, z1)) return true;
            if (t.land.edited) {
                if (intersects(t, x0, z0, x1, z1)) return true;
                continue;
            }
            long dx = wx - t.center.getX(), dz = wz - t.center.getZ();
            long d2 = dx * dx + dz * dz;
            if (d2 > otherR2[i]) continue;
            if (d2 < myD2 || (d2 == myD2 && t.id.compareTo(s.id) < 0)) return true;
        }
        return false;
    }

    // ---- chunks to scan ------------------------------------------------------------------------

    /** Chunks covering the land and every quarter (block-entity and bed scans walk these instead of the old radius box). */
    public static List<ChunkPos> chunks(Settlement st) {
        Land l = st.land;
        int key = l.ready ? l.version : -2 - st.radius();
        if (key == l.chunksVersion) return l.chunks;
        Set<ChunkPos> out = new LinkedHashSet<>();
        if (!l.ready || l.cells.isEmpty()) {
            int r = st.radius();
            box(out, st.center.getX() - r, st.center.getZ() - r, st.center.getX() + r, st.center.getZ() + r);
        } else {
            int n = l.cells.size(), c = TerritoryMask.cellSize();
            int ox = l.cells.originCellX(st), oz = l.cells.originCellZ(st);
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (int iz = 0; iz < n; iz++)
                for (int ix = 0; ix < n; ix++)
                    if (l.cells.getLocal(ix, iz)) {
                        minX = Math.min(minX, ix); maxX = Math.max(maxX, ix);
                        minZ = Math.min(minZ, iz); maxZ = Math.max(maxZ, iz);
                    }
            box(out, (ox + minX) * c, (oz + minZ) * c, (ox + maxX) * c + c - 1, (oz + maxZ) * c + c - 1);
        }
        for (Quarter q : l.quarters) box(out, q.x0(), q.z0(), q.x1(), q.z1());
        l.chunks = List.copyOf(out);
        l.chunksVersion = key;
        return l.chunks;
    }

    private static void box(Set<ChunkPos> out, int x0, int z0, int x1, int z1) {
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++)
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) out.add(new ChunkPos(cx, cz));
    }

    /** Block area of the rectangle not yet owned by the town's land or quarters (what a quarter purchase pays for). */
    public static int newArea(Settlement st, Quarter q) {
        int n = 0;
        for (int z = q.z0(); z <= q.z1(); z++)
            for (int x = q.x0(); x <= q.x1(); x++)
                if (!in(st, x, z)) n++;
        return n;
    }

    public static int price(int newArea) {
        return newArea <= 0 ? 0 : Math.max(1, (newArea + Balance.QUARTER_BLOCKS_PER_MARK - 1) / Balance.QUARTER_BLOCKS_PER_MARK);
    }
}
