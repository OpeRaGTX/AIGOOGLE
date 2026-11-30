package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RiftState;
import io.github.operagtx.hearthholm.world.WorldSitePlacer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Random;
import java.util.UUID;

/** Wave G2: deterministic region grid + terrain/safety validation + instant server-side fort placement. */
public final class FortPlacer {
    private static long syntheticSeq = -1_000_000L;

    private FortPlacer() {}

    public static void reset() {
        syntheticSeq = -1_000_000L;
    }

    public static int regionCoord(int chunkCoord) {
        return WorldSitePlacer.regionCoord(chunkCoord, Balance.FORT_REGION_CHUNKS);
    }

    /** Computes deterministic spot, kind and facing for region {@code (rx, rz)} at {@code attempt} (0..2). */
    public static FortData planForRegion(ServerLevel level, int rx, int rz, int attempt) {
        int regionBlocks = Math.max(8, Balance.FORT_REGION_CHUNKS) * 16;
        int margin = 48;
        int span = Math.max(32, regionBlocks - margin * 2);
        long seed = level.getSeed()
                ^ (rx * 341873128712L)
                ^ (rz * 132897987541L)
                ^ ((long) attempt * 0x9E3779B97F4A7C15L);
        Random rnd = new Random(seed);
        int x = rx * regionBlocks + margin + rnd.nextInt(span);
        int z = rz * regionBlocks + margin + rnd.nextInt(span);
        Direction facing = WorldSitePlacer.FACINGS[rnd.nextInt(WorldSitePlacer.FACINGS.length)];

        BlockPos spawn = level.getRespawnData().pos();
        double spawnDistSq = Math.pow(x - spawn.getX(), 2) + Math.pow(z - spawn.getZ(), 2);
        int roll = rnd.nextInt(Math.max(1, Balance.FORT_CHANCE_CAMP + Balance.FORT_CHANCE_FORT + Balance.FORT_CHANCE_WARCAMP));
        FortKind kind;
        if (roll < Balance.FORT_CHANCE_CAMP) {
            kind = FortKind.CAMP;
        } else if (roll < Balance.FORT_CHANCE_CAMP + Balance.FORT_CHANCE_FORT) {
            kind = FortKind.FORT;
        } else if (spawnDistSq >= (double) Balance.FORT_WARCAMP_MIN_SPAWN_DIST * Balance.FORT_WARCAMP_MIN_SPAWN_DIST) {
            kind = FortKind.WARCAMP;
        } else {
            kind = FortKind.FORT;
        }

        FortData f = new FortData(UUID.nameUUIDFromBytes((rx + ":" + rz + ":" + seed).getBytes()),
                WorldSitePlacer.packRegion(rx, rz), kind, new BlockPos(x, 64, z), facing);
        f.attempts = attempt;
        return f;
    }

    /** O(1) chunk-load check: registers the region's pending fort if absent and queues it for building if its stake chunk is loaded. */
    public static void onChunkLoad(ServerLevel level, LevelChunk chunk, java.util.Set<Long> pendingQueue) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        int rx = regionCoord(chunk.getPos().x());
        int rz = regionCoord(chunk.getPos().z());
        long key = WorldSitePlacer.packRegion(rx, rz);
        FortStorage storage = FortStorage.get(level.getServer());
        FortData fort = storage.byRegion(key);
        if (fort == null) {
            fort = planForRegion(level, rx, rz, 0);
            storage.put(fort);
        }
        if (!fort.isBuilt() && !fort.isDropped()) {
            pendingQueue.add(key);
        }
    }

    /** Attempts to build a pending regional fort if its footprint chunks are loaded and safe; retries up to 3 spots per region. */
    public static boolean tryBuildPending(ServerLevel level, FortData fort, FortStorage storage) {
        if (fort.isBuilt() || fort.isDropped()) return false;
        Blueprint bp = BlueprintLibrary.fort(fort.kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(fort.kind.id());
        if (bp == null || meta == null) return false;
        if (!WorldSitePlacer.footprintChunksLoaded(level, bp, fort.stake)) return false;

        int groundY = validateSite(level, bp, fort.stake, fort.facing, true, true);
        if (groundY == Integer.MIN_VALUE) {
            int nextAttempt = fort.attempts + 1;
            if (nextAttempt < 3) {
                FortData next = planForRegion(level, WorldSitePlacer.regionX(fort.regionKey), WorldSitePlacer.regionZ(fort.regionKey), nextAttempt);
                fort.kind = next.kind;
                fort.stake = next.stake;
                fort.facing = next.facing;
                fort.attempts = nextAttempt;
            } else {
                fort.setDropped(true);
            }
            storage.setDirty();
            return false;
        }

        buildNow(level, fort, bp, meta, groundY, storage);
        return true;
    }

    /** Public helper for tests/API: returns whether a fort of {@code kind} can safely sit at {@code stake} with {@code facing}. */
    public static boolean canPlaceAt(ServerLevel level, FortKind kind, BlockPos stake, Direction facing, boolean checkDistances) {
        Blueprint bp = BlueprintLibrary.fort(kind.id());
        if (bp == null) return false;
        return validateSite(level, bp, stake, facing, true, checkDistances) != Integer.MIN_VALUE;
    }

    /** Public helper for tests/API: places a fort immediately at {@code stake}, optionally checking safety & distances. */
    public static @Nullable FortData placeAt(ServerLevel level, FortKind kind, BlockPos stake, Direction facing,
                                             boolean checkSafety, boolean checkDistances) {
        Blueprint bp = BlueprintLibrary.fort(kind.id());
        JsonObject meta = BlueprintLibrary.fortMeta(kind.id());
        if (bp == null || meta == null) return null;
        WorldSitePlacer.ensureChunks(level, bp, stake, facing);
        int groundY;
        if (checkSafety) {
            groundY = validateSite(level, bp, stake, facing, true, checkDistances);
            if (groundY == Integer.MIN_VALUE) {
                Hearthholm.LOG.warn("FortPlacer.placeAt rejected {} at {} (distCheck={})", kind.id(), stake, checkDistances);
                return null;
            }
        } else {
            groundY = stake.getY();
        }
        FortStorage storage = FortStorage.get(level.getServer());
        FortData fort = new FortData(UUID.randomUUID(), syntheticSeq--, kind, new BlockPos(stake.getX(), groundY, stake.getZ()), facing);
        storage.put(fort);
        buildNow(level, fort, bp, meta, groundY, storage);
        return fort;
    }

    public static boolean isNonNatural(BlockState state) {
        return WorldSitePlacer.isNonNatural(state);
    }

    /** Validates fort-specific distances and delegates terrain flatness & block safety to {@link WorldSitePlacer}. */
    private static int validateSite(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing,
                                    boolean checkSafety, boolean checkDistances) {
        if (checkDistances) {
            BlockPos center = WorldSitePlacer.footprintCenter(bp, stake, facing);
            if (SettlementService.manager(level).near(level.dimension(), center, Balance.FORT_MIN_SETTLEMENT_DIST) != null) {
                return Integer.MIN_VALUE;
            }
            BlockPos spawn = level.getRespawnData().pos();
            double dx = center.getX() - spawn.getX(), dz = center.getZ() - spawn.getZ();
            if (dx * dx + dz * dz < (double) Balance.FORT_MIN_SPAWN_DIST * Balance.FORT_MIN_SPAWN_DIST) {
                return Integer.MIN_VALUE;
            }
            // G3 review: villages keep their distance from forts both ways (a later fort must not spawn next to a village)
            double minVillageSq = (double) Balance.VILLAGE_MIN_FORT_DIST * Balance.VILLAGE_MIN_FORT_DIST;
            for (var v : io.github.operagtx.hearthholm.world.village.NeighbourState.get(level.getServer()).all()) {
                if (!v.isBuilt() || v.isDropped()) continue;
                double vx = center.getX() - v.center.getX(), vz = center.getZ() - v.center.getZ();
                if (vx * vx + vz * vz < minVillageSq) return Integer.MIN_VALUE;
            }
        }
        return WorldSitePlacer.validateTerrainAndSafety(level, bp, stake, facing, Balance.FORT_MAX_HEIGHT_SPREAD, checkSafety);
    }

    private static void buildNow(ServerLevel level, FortData fort, Blueprint bp, JsonObject meta, int groundY, FortStorage storage) {
        fort.stake = new BlockPos(fort.stake.getX(), groundY, fort.stake.getZ());
        WorldSitePlacer.placeBlueprintWithFoundation(level, bp, fort.stake, fort.facing);

        fort.center = WorldSitePlacer.footprintCenter(bp, fort.stake, fort.facing);
        JsonArray bArr = meta.getAsJsonArray("banner");
        if (bArr != null) {
            fort.bannerPos = bp.toWorld(fort.stake, fort.facing, bArr.get(0).getAsInt(), bArr.get(1).getAsInt(), bArr.get(2).getAsInt());
        } else {
            fort.bannerPos = fort.center;
        }
        fort.setBuilt(true);
        fort.setCaptainDead(!fort.kind.hasCaptain());
        fort.setRiftClosed(!fort.kind.hasRift());
        fort.riftHp = RiftState.MAX_HP;

        FortLoot.fillChests(level, fort, bp, meta);
        storage.setDirty();
        Hearthholm.LOG.info("Ash fort ({}) built at {} (center {})", fort.kind.id(), fort.stake, fort.center);
    }
}
