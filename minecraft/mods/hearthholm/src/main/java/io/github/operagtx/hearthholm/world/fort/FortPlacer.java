package io.github.operagtx.hearthholm.world.fort;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.blueprint.Blueprint;
import io.github.operagtx.hearthholm.blueprint.BlueprintLibrary;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.quest.AshLair;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.threat.RiftState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Random;
import java.util.UUID;

/** Wave G2: deterministic region grid + terrain/safety validation + instant server-side fort placement. */
public final class FortPlacer {
    private static final Direction[] FACINGS = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static long syntheticSeq = -1_000_000L;

    private FortPlacer() {}

    public static void reset() {
        syntheticSeq = -1_000_000L;
    }

    public static int regionCoord(int chunkCoord) {
        return Math.floorDiv(chunkCoord, Math.max(8, Balance.FORT_REGION_CHUNKS));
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
        Direction facing = FACINGS[rnd.nextInt(FACINGS.length)];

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
                FortData.packRegion(rx, rz), kind, new BlockPos(x, 64, z), facing);
        f.attempts = attempt;
        return f;
    }

    /** O(1) chunk-load check: registers the region's pending fort if absent and queues it for building if its stake chunk is loaded. */
    public static void onChunkLoad(ServerLevel level, LevelChunk chunk, java.util.Set<Long> pendingQueue) {
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        int rx = regionCoord(chunk.getPos().x());
        int rz = regionCoord(chunk.getPos().z());
        long key = FortData.packRegion(rx, rz);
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

        int minChunkX = (fort.stake.getX() - bp.width() - 8) >> 4;
        int maxChunkX = (fort.stake.getX() + bp.width() + 8) >> 4;
        int minChunkZ = (fort.stake.getZ() - bp.depth() - 8) >> 4;
        int maxChunkZ = (fort.stake.getZ() + bp.depth() + 8) >> 4;
        for (int cx = minChunkX; cx <= maxChunkX; cx++) {
            for (int cz = minChunkZ; cz <= maxChunkZ; cz++) {
                if (!level.getChunkSource().hasChunk(cx, cz)) return false;
            }
        }

        int groundY = validateSite(level, bp, fort.stake, fort.facing, true, true);
        if (groundY == Integer.MIN_VALUE) {
            int nextAttempt = fort.attempts + 1;
            if (nextAttempt < 3) {
                FortData next = planForRegion(level, FortData.regionX(fort.regionKey), FortData.regionZ(fort.regionKey), nextAttempt);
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
        ensureChunks(level, bp, stake, facing);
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

    private static void ensureChunks(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing) {
        BlockPos a = bp.toWorld(stake, facing, 0, 1, 0);
        BlockPos b = bp.toWorld(stake, facing, bp.width() - 1, 1, bp.depth() - 1);
        int minCx = (Math.min(a.getX(), b.getX()) - 4) >> 4;
        int maxCx = (Math.max(a.getX(), b.getX()) + 4) >> 4;
        int minCz = (Math.min(a.getZ(), b.getZ()) - 4) >> 4;
        int maxCz = (Math.max(a.getZ(), b.getZ()) + 4) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                level.getChunk(cx, cz);
            }
        }
    }

    public static boolean isNonNatural(BlockState state) {
        if (state.isAir()) return false;
        Block b = state.getBlock();
        if (Hearthholm.MOD_ID.equals(BuiltInRegistries.BLOCK.getKey(b).getNamespace())) return true;
        return state.is(BlockTags.PLANKS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.BEDS)
                || state.is(BlockTags.FENCE_GATES)
                || state.is(BlockTags.WOODEN_FENCES)
                || state.is(BlockTags.WOODEN_SLABS)
                || state.is(BlockTags.WOODEN_STAIRS)
                || state.is(BlockTags.WOOL)
                || state.is(BlockTags.WOOL_CARPETS)
                || state.is(BlockTags.IMPERMEABLE)
                || state.is(BlockTags.STONE_BRICKS)
                || b instanceof IronBarsBlock
                || b == Blocks.COBBLESTONE
                || b == Blocks.BRICKS
                || b == Blocks.CRAFTING_TABLE
                || b == Blocks.FURNACE
                || b == Blocks.TORCH
                || b == Blocks.WALL_TORCH
                || b == Blocks.LANTERN
                || b == Blocks.CHEST
                || b == Blocks.BARREL;
    }

    /** Validates terrain flatness, land/biome, block safety and distances; returns median surface Y or {@code Integer.MIN_VALUE}. */
    private static int validateSite(ServerLevel level, Blueprint bp, BlockPos stake, Direction facing,
                                    boolean checkSafety, boolean checkDistances) {
        BlockPos a = bp.toWorld(stake, facing, 0, 1, 0);
        BlockPos b = bp.toWorld(stake, facing, bp.width() - 1, 1, bp.depth() - 1);
        int minX = Math.min(a.getX(), b.getX());
        int maxX = Math.max(a.getX(), b.getX());
        int minZ = Math.min(a.getZ(), b.getZ());
        int maxZ = Math.max(a.getZ(), b.getZ());
        BlockPos center = new BlockPos((minX + maxX) / 2, stake.getY(), (minZ + maxZ) / 2);

        if (checkDistances) {
            if (SettlementService.manager(level).near(level.dimension(), center, Balance.FORT_MIN_SETTLEMENT_DIST) != null) {
                return Integer.MIN_VALUE;
            }
            BlockPos spawn = level.getRespawnData().pos();
            double dx = center.getX() - spawn.getX(), dz = center.getZ() - spawn.getZ();
            if (dx * dx + dz * dz < (double) Balance.FORT_MIN_SPAWN_DIST * Balance.FORT_MIN_SPAWN_DIST) {
                return Integer.MIN_VALUE;
            }
        }

        if (!level.hasChunksAt(new BlockPos(minX - 2, level.getMinY(), minZ - 2),
                new BlockPos(maxX + 2, level.getMaxY() - 1, maxZ + 2))) {
            return Integer.MIN_VALUE;
        }

        int count = (maxX - minX + 1) * (maxZ - minZ + 1);
        int[] ys = new int[count];
        int idx = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                int y = AshLair.groundY(level, x, z);
                BlockPos col = new BlockPos(x, y, z);
                if (!level.getFluidState(col).isEmpty() || !level.getFluidState(col.below()).isEmpty()
                        || !level.getFluidState(col.below(2)).isEmpty()) {
                    return Integer.MIN_VALUE;
                }
                if (level.getBiome(col).is(BiomeTags.IS_OCEAN) || level.getBiome(col).is(BiomeTags.IS_RIVER)) {
                    return Integer.MIN_VALUE;
                }
                ys[idx++] = y;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
            }
        }
        if (maxY - minY > Balance.FORT_MAX_HEIGHT_SPREAD) return Integer.MIN_VALUE;

        if (checkSafety) {
            int scanMinY = Math.max(level.getMinY(), minY - 2);
            int scanMaxY = Math.min(level.getMaxY() - 1, maxY + bp.height() + 2);
            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    for (int y = scanMinY; y <= scanMaxY; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (level.getBlockEntity(p) != null || isNonNatural(level.getBlockState(p))) {
                            return Integer.MIN_VALUE;
                        }
                    }
                }
            }
        }

        Arrays.sort(ys);
        return ys[ys.length / 2];
    }

    private static void buildNow(ServerLevel level, FortData fort, Blueprint bp, JsonObject meta, int groundY, FortStorage storage) {
        fort.stake = new BlockPos(fort.stake.getX(), groundY, fort.stake.getZ());

        // Foundation under layer 0 down to solid natural ground, plus overhanging tree clearing above bp.height()
        for (int x = 0; x < bp.width(); x++) {
            for (int z = 0; z < bp.depth(); z++) {
                BlockPos baseCell = bp.toWorld(fort.stake, fort.facing, x, 0, z);
                for (int k = 1; k <= 16; k++) {
                    BlockPos q = baseCell.below(k);
                    if (level.getBlockEntity(q) != null) break;
                    BlockState cur = level.getBlockState(q);
                    if (cur.isAir() || !cur.getFluidState().isEmpty() || cur.canBeReplaced()
                            || cur.is(BlockTags.LEAVES) || cur.is(BlockTags.LOGS)) {
                        level.setBlock(q, Blocks.DIRT.defaultBlockState(), 2);
                    } else {
                        break;
                    }
                }
                for (int dy = bp.height(); dy <= bp.height() + 6; dy++) {
                    BlockPos top = baseCell.above(dy);
                    BlockState cur = level.getBlockState(top);
                    if (cur.is(BlockTags.LOGS) || cur.is(BlockTags.LEAVES)) {
                        level.setBlock(top, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        var ops = bp.ops(fort.stake, fort.facing);
        for (var op : ops) {
            if (!op.clear()) continue;
            if (level.getBlockEntity(op.pos()) != null) continue;
            level.setBlock(op.pos(), Blocks.AIR.defaultBlockState(), 2);
        }
        for (var op : ops) {
            if (op.clear()) continue;
            if (level.getBlockEntity(op.pos()) != null) continue;
            level.setBlock(op.pos(), op.state(), 2);
            if (op.companionPos() != null && level.getBlockEntity(op.companionPos()) == null) {
                level.setBlock(op.companionPos(), op.companionState(), 2);
            }
        }

        fort.center = bp.toWorld(fort.stake, fort.facing, bp.width() / 2, 1, bp.depth() / 2);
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
