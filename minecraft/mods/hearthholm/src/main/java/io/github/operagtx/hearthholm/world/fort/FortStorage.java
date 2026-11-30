package io.github.operagtx.hearthholm.world.fort;

import com.mojang.serialization.Codec;
import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/** Wave G2: overworld SavedData holding all generated and pending Ashborn forts. */
public final class FortStorage extends SavedData {
    public static final Codec<FortStorage> CODEC = FortData.CODEC.listOf()
            .xmap(FortStorage::new, s -> List.copyOf(s.byId.values()));
    private static final SavedDataType<FortStorage> TYPE = new SavedDataType<>(
            Hearthholm.id("forts"), FortStorage::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

    private final LinkedHashMap<UUID, FortData> byId = new LinkedHashMap<>();
    private final Map<Long, FortData> byRegion = new HashMap<>();

    public FortStorage() {}

    private FortStorage(List<FortData> list) {
        for (FortData f : list) {
            byId.put(f.id, f);
            byRegion.put(f.regionKey, f);
        }
    }

    public static FortStorage get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public Collection<FortData> all() {
        return byId.values();
    }

    public @Nullable FortData byId(@Nullable UUID id) {
        return id == null ? null : byId.get(id);
    }

    public @Nullable FortData byRegion(long key) {
        return byRegion.get(key);
    }

    public void put(FortData f) {
        byId.put(f.id, f);
        byRegion.put(f.regionKey, f);
        setDirty();
    }

    public @Nullable FortData atBanner(BlockPos pos) {
        for (FortData f : byId.values()) {
            if (f.isBuilt() && !f.isDropped() && pos.equals(f.bannerPos)) return f;
        }
        return null;
    }

    public @Nullable FortData atRift(BlockPos pos) {
        for (FortData f : byId.values()) {
            if (!f.isBuilt() || f.isDropped() || !f.kind.hasRift() || f.isRiftClosed()) continue;
            if (f.worldBox().inflate(2).contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) return f;
        }
        return null;
    }

    public @Nullable FortData nearestUncleared(BlockPos from, int maxDist) {
        FortData best = null;
        double maxSq = maxDist <= 0 ? Double.MAX_VALUE : (double) maxDist * maxDist;
        double bestSq = maxSq;
        for (FortData f : byId.values()) {
            if (!f.isBuilt() || f.isDropped() || f.isCleared() || f.isCaptured()) continue;
            double dx = f.center.getX() - from.getX(), dz = f.center.getZ() - from.getZ();
            double d = dx * dx + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = f;
            }
        }
        return best;
    }

    public @Nullable FortData nearestThreatFort(BlockPos center, int radius) {
        FortData best = null;
        double bestSq = (double) radius * radius;
        for (FortData f : byId.values()) {
            if (!f.isBuilt() || f.isDropped() || f.isCleared() || f.isCaptured() || !f.kind.affectsRaids()) continue;
            double dx = f.center.getX() - center.getX(), dz = f.center.getZ() - center.getZ();
            double d = dx * dx + dz * dz;
            if (d <= bestSq) {
                bestSq = d;
                best = f;
            }
        }
        return best;
    }

    public List<FortData> outpostsOf(UUID settlementId) {
        List<FortData> out = new ArrayList<>();
        for (FortData f : byId.values()) {
            if (f.isCaptured() && settlementId.equals(f.ownerSettlement)) out.add(f);
        }
        return out;
    }

    public boolean hasOutpostWithin(UUID settlementId, BlockPos center, int radius) {
        double rSq = (double) radius * radius;
        for (FortData f : byId.values()) {
            if (!f.isCaptured() || !settlementId.equals(f.ownerSettlement)) continue;
            double dx = f.center.getX() - center.getX(), dz = f.center.getZ() - center.getZ();
            if (dx * dx + dz * dz <= rSq) return true;
        }
        return false;
    }
}
