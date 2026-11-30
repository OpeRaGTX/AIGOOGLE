package io.github.operagtx.hearthholm.world.village;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Wave G3: Overworld SavedData persisting all neighbour villages across the world. */
public final class NeighbourState extends SavedData {
    public static final int NAME_POOL_SIZE = 48;

    public static final Codec<NeighbourState> CODEC = VillageData.CODEC.listOf()
            .xmap(NeighbourState::new, s -> List.copyOf(s.byId.values()));

    private static final SavedDataType<NeighbourState> TYPE = new SavedDataType<>(
            Hearthholm.id("neighbours"), NeighbourState::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final LinkedHashMap<UUID, VillageData> byId = new LinkedHashMap<>();
    private final Map<Long, VillageData> byRegion = new HashMap<>();

    public NeighbourState() {}

    public NeighbourState(List<VillageData> list) {
        for (VillageData v : list) {
            byId.put(v.id, v);
            byRegion.put(v.regionKey, v);
        }
    }

    public static NeighbourState get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public Collection<VillageData> all() {
        return byId.values();
    }

    public @Nullable VillageData byId(@Nullable UUID id) {
        return id == null ? null : byId.get(id);
    }

    public @Nullable VillageData byRegion(long regionKey) {
        return byRegion.get(regionKey);
    }

    public void put(VillageData v) {
        byId.put(v.id, v);
        byRegion.put(v.regionKey, v);
        setDirty();
    }

    /** Picks a village name index not currently used by any non-dropped village in this world. */
    public int pickUniqueNameIndex(Random rnd) {
        boolean[] used = new boolean[NAME_POOL_SIZE];
        int usedCount = 0;
        for (VillageData v : byId.values()) {
            if (v.isDropped()) continue;
            int idx = Math.floorMod(v.nameIndex, NAME_POOL_SIZE);
            if (!used[idx]) {
                used[idx] = true;
                usedCount++;
            }
        }
        if (usedCount >= NAME_POOL_SIZE) {
            return rnd.nextInt(NAME_POOL_SIZE);
        }
        int start = rnd.nextInt(NAME_POOL_SIZE);
        for (int i = 0; i < NAME_POOL_SIZE; i++) {
            int idx = (start + i) % NAME_POOL_SIZE;
            if (!used[idx]) return idx;
        }
        return start;
    }

    /** Built, non-dropped villages within {@code maxDist} horizontal blocks of {@code from}, nearest first. */
    public List<VillageData> neighboursOf(BlockPos from, int maxDist) {
        double maxSq = maxDist <= 0 ? Double.MAX_VALUE : (double) maxDist * maxDist;
        record Entry(VillageData v, double distSq) {}
        List<Entry> list = new ArrayList<>();
        for (VillageData v : byId.values()) {
            if (!v.isBuilt() || v.isDropped()) continue;
            double d = horizDistSq(from, v.center);
            if (d <= maxSq) list.add(new Entry(v, d));
        }
        list.sort(Comparator.comparingDouble(Entry::distSq));
        List<VillageData> out = new ArrayList<>(list.size());
        for (Entry e : list) out.add(e.v);
        return out;
    }

    public @Nullable VillageData nearest(BlockPos from, int maxDist) {
        List<VillageData> list = neighboursOf(from, maxDist);
        return list.isEmpty() ? null : list.get(0);
    }

    public static double horizDistSq(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    public static int horizDist(BlockPos a, BlockPos b) {
        return (int) Math.round(Math.sqrt(horizDistSq(a, b)));
    }
}
