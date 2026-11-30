package io.github.operagtx.hearthholm.world.village;

import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.world.WorldSitePlacer;
import io.github.operagtx.hearthholm.world.fort.FortData;
import io.github.operagtx.hearthholm.world.fort.FortStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Wave G3: deterministic region grid + distance/terrain/safety validation + server-side village placement. */
public final class VillagePlacer {
    private static long syntheticSeq = -2_000_000L;

    private VillagePlacer() {}

    public static void reset() {
        syntheticSeq = -2_000_000L;
    }

    public static int regionCoord(int chunkCoord) {
        return WorldSitePlacer.regionCoord(chunkCoord, Balance.VILLAGE_REGION_CHUNKS);
    }

    /** Plans a deterministic village candidate in region {@code (rx, rz)} for attempt {@code 0..2}. */
    public static VillageData planForRegion(ServerLevel level, int rx, int rz, int attempt, NeighbourState state) {
        int regionBlocks = Math.max(16, Balance.VILLAGE_REGION_CHUNKS) * 16;
        int margin = 56;
        int span = Math.max(32, regionBlocks - margin * 2);
        long seed = level.getSeed()
                ^ (rx * 0x4F1BBCDCBFA54001L)
                ^ (rz * 0x2545F4914F6CDD1DL)
                ^ ((long) attempt * 0x9E3779B97F4A7C15L);
        Random rnd = new Random(seed);
        boolean activeRegion = rnd.nextInt(100) < Balance.VILLAGE_REGION_CHANCE_PERCENT;
        int x = rx * regionBlocks + margin + rnd.nextInt(span);
        int z = rz * regionBlocks + margin + rnd.nextInt(span);
        Direction facing = WorldSitePlacer.FACINGS[rnd.nextInt(WorldSitePlacer.FACINGS.length)];
        VillageKind kind = VillageKind.values()[rnd.nextInt(VillageKind.values().length)];
        int nameIdx = activeRegion ? state.pickUniqueNameIndex(rnd) : 0;

        VillageData v = new VillageData(
                UUID.nameUUIDFromBytes(("village:" + rx + ":" + rz + ":" + seed).getBytes()),
                WorldSitePlacer.packRegion(rx, rz), kind, nameIdx, new BlockPos(x, 64, z), facing);
        v.extra.attempts = attempt;
        if (attempt == 0 && !activeRegion) {
            v.setDropped(true);
        }
        return v;
    }

    /** O(1) chunk-load hook: registers region entry once and queues unbuilt villages. */
    public static void onChunkLoad(ServerLevel level, LevelChunk chunk, Set<Long> pendingQueue) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        int rx = regionCoord(chunk.getPos().x());
        int rz = regionCoord(chunk.getPos().z());
        long key = WorldSitePlacer.packRegion(rx, rz);
        NeighbourState state = NeighbourState.get(level.getServer());
        VillageData v = state.byRegion(key);
        if (v == null) {
            v = planForRegion(level, rx, rz, 0, state);
            state.put(v);
        }
        if (!v.isBuilt() && !v.isDropped()) {
            pendingQueue.add(key);
        }
    }

    /** Attempts to build a pending regional village if its footprint chunks are loaded and safe; retries up to 3 spots. */
    public static boolean tryBuildPending(ServerLevel level, VillageData v, NeighbourState state) {
        if (v.isBuilt() || v.isDropped()) return false;
        Blueprint refBp = BlueprintLibrary.village(v.kind.id());
        if (refBp == null) return false;
        if (!WorldSitePlacer.footprintChunksLoaded(level, refBp, v.stake)) return false;

        Random rnd = new Random(level.getSeed() ^ v.regionKey ^ v.extra.attempts);
        BlockPos probeCenter = WorldSitePlacer.footprintCenter(refBp, v.stake, v.facing);
        v.kind = VillageKind.pickForBiome(level, probeCenter, rnd);

        Blueprint bp = BlueprintLibrary.village(v.kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(v.kind.id());
        if (bp == null || meta == null) return false;

        int groundY = validateSite(level, bp, v.stake, v.facing, v.id, true, true, state);
        if (groundY == Integer.MIN_VALUE) {
            int nextAttempt = v.extra.attempts + 1;
            if (nextAttempt < 3) {
                VillageData next = planForRegion(level,
                        WorldSitePlacer.regionX(v.regionKey),
                        WorldSitePlacer.regionZ(v.regionKey), nextAttempt, state);
                v.stake = next.stake;
                v.facing = next.facing;
                v.extra.attempts = nextAttempt;
            } else {
                v.setDropped(true);
            }
            state.setDirty();
            return false;
        }

        buildNow(level, v, bp, meta, groundY, state);
        return true;
    }

    /** Checks whether a village of {@code kind} can safely sit at {@code stake} with {@code facing}. */
    public static boolean canPlaceAt(ServerLevel level, VillageKind kind, BlockPos stake, Direction facing, boolean checkDistances) {
        Blueprint bp = BlueprintLibrary.village(kind.id());
        if (bp == null) return false;
        NeighbourState state = NeighbourState.get(level.getServer());
        return validateSite(level, bp, stake, facing, null, true, checkDistances, state) != Integer.MIN_VALUE;
    }

    /** Places a village immediately at {@code stake} (for tests and debug API). */
    public static @Nullable VillageData placeAt(ServerLevel level, VillageKind kind, BlockPos stake, Direction facing,
                                                boolean checkSafety, boolean checkDistances) {
        Blueprint bp = BlueprintLibrary.village(kind.id());
        JsonObject meta = BlueprintLibrary.villageMeta(kind.id());
        if (bp == null || meta == null) return null;
        WorldSitePlacer.ensureChunks(level, bp, stake, facing);
        NeighbourState state = NeighbourState.get(level.getServer());

        int groundY;
        if (checkSafety) {
            groundY = validateSite(level, bp, stake, facing, null, true, checkDistances, state);
            if (groundY == Integer.MIN_VALUE) {
                Hearthholm.LOG.warn("VillagePlacer.placeAt rejected {} at {} (distCheck={})", kind.id(), stake, checkDistances);
                return null;
            }
        } else {
            if (checkDistances && !distancesOk(level, WorldSitePlacer.footprintCenter(bp, stake, facing), null, state)) {
                return null;
            }
            groundY = stake.getY();
        }

        Random rnd = new Random(level.getSeed() ^ stake.asLong());
        int nameIdx = state.pickUniqueNameIndex(rnd);
        VillageData v = new VillageData(UUID.randomUUID(), syntheticSeq--, kind, nameIdx,
                new BlockPos(stake.getX(), groundY, stake.getZ()), facing);
        state.put(v);
        buildNow(level, v, bp, meta, groundY, state);
        return v;
    }

    private static int validateSite(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing,
                                    @Nullable UUID selfId, boolean checkSafety, boolean checkDistances, NeighbourState state) {
        if (checkDistances) {
            BlockPos center = WorldSitePlacer.footprintCenter(bp, stake, facing);
            if (!distancesOk(level, center, selfId, state)) {
                return Integer.MIN_VALUE;
            }
        }
        return WorldSitePlacer.validateTerrainAndSafety(level, bp, stake, facing, Balance.VILLAGE_MAX_HEIGHT_SPREAD, checkSafety);
    }

    private static boolean distancesOk(ServerLevel level, BlockPos center, @Nullable UUID selfId, NeighbourState state) {
        if (SettlementService.manager(level).near(level.dimension(), center, Balance.VILLAGE_MIN_SETTLEMENT_DIST) != null) {
            return false;
        }
        BlockPos spawn = level.getRespawnData().pos();
        if (NeighbourState.horizDistSq(center, spawn) < (double) Balance.VILLAGE_MIN_SPAWN_DIST * Balance.VILLAGE_MIN_SPAWN_DIST) {
            return false;
        }
        double minFortSq = (double) Balance.VILLAGE_MIN_FORT_DIST * Balance.VILLAGE_MIN_FORT_DIST;
        for (FortData f : FortStorage.get(level.getServer()).all()) {
            if (f.isDropped()) continue;
            BlockPos fp = f.isBuilt() ? f.center : f.stake;
            if (NeighbourState.horizDistSq(center, fp) < minFortSq) return false;
        }
        double minVillageSq = (double) Balance.VILLAGE_MIN_VILLAGE_DIST * Balance.VILLAGE_MIN_VILLAGE_DIST;
        for (VillageData other : state.all()) {
            if (other.isDropped() || other.id.equals(selfId)) continue;
            BlockPos op = other.isBuilt() ? other.center : other.stake;
            if (NeighbourState.horizDistSq(center, op) < minVillageSq) return false;
        }
        return true;
    }

    private static void buildNow(ServerLevel level, VillageData v, Blueprint bp, JsonObject meta, int groundY, NeighbourState state) {
        v.stake = new BlockPos(v.stake.getX(), groundY, v.stake.getZ());
        WorldSitePlacer.placeBlueprintWithFoundation(level, bp, v.stake, v.facing);
        v.center = WorldSitePlacer.footprintCenter(bp, v.stake, v.facing);
        v.setBuilt(true);
        long day = SettlementService.day(level);
        int span = Math.max(1, Balance.VILLAGE_RAID_MAX_DAYS - Balance.VILLAGE_RAID_MIN_DAYS + 1);
        v.raid.nextRaidDay = day + Balance.VILLAGE_RAID_MIN_DAYS + level.getRandom().nextInt(span);
        state.setDirty();
        Hearthholm.LOG.info("Neighbour village '{}' ({}) built at {} (center {})",
                v.displayName().getString(), v.kind.id(), v.stake, v.center);
    }
}
