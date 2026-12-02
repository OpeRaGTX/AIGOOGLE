package io.github.operagtx.hearthholm.town;

import io.github.operagtx.hearthholm.block.MemorialStoneBlock;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.registry.ModBlocks;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.RoomScanner;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Wave N5: the four "building bonuses" of the new village buildings. Stateless as far as the save is concerned: the buildings are found by their
 * signature inside a closed room (chapel: memorial stone + candles, school: cradle + lectern, bathhouse: water pool + cauldron, library: at least
 * 12 bookshelves), cached per settlement in memory and recomputed at most once per in-game hour ({@link Balance#BONUS_REFRESH_TICKS}) or shortly
 * after a room rescan found something new ({@link #invalidate}) - never per tick, and the per-second effect loop does nothing while no such building stands.
 * <ul>
 *   <li>chapel: residents within {@link Balance#CHAPEL_RADIUS} blocks at dusk get the thought "prayed" (once a day);</li>
 *   <li>bathhouse: residents who pass through the pool room get the thought "clean" (once a day);</li>
 *   <li>school: children who spend a school day there grow up {@link Balance#SCHOOL_GROWTH_PERCENT} percent faster (an elder in the room counts as a
 *       mentor and adds {@link Balance#SCHOOL_ELDER_EXTRA_PERCENT}); the credit is a number in {@code Settlement.stats} ("school_" + child id);</li>
 *   <li>library: residents whose bed is within {@link Balance#LIBRARY_RADIUS} blocks gain {@link Balance#LIBRARY_XP_PERCENT} percent more profession XP
 *       (hook in {@code SettlerEntity.addXp});</li>
 *   <li>woodshed (no room needed): the chests that stand among at least {@link Balance#WOODSHED_PILES_MIN} firewood piles are listed as the settlement's fuel store
 *       (the anchors are the chest cells, chests of closed rooms are left alone); {@code Heating} burns their logs and coal in winter together with the warehouse.</li>
 * </ul>
 */
public final class BuildingBonuses {
    public static final String CHAPEL = "chapel", SCHOOL = "school", BATHHOUSE = "bathhouse", LIBRARY = "library", WOODSHED = "woodshed";

    private record Cache(long computedAt, Map<String, List<BlockPos>> found) {}

    private static final Map<UUID, Cache> CACHE = new HashMap<>();
    private static final Set<UUID> DIRTY = new HashSet<>();
    /** Seconds each child spent in a school today (reset when the day is closed). */
    private static final Map<UUID, Integer> SCHOOL_SECONDS = new HashMap<>();
    /** Children who had an elder teaching in the school today. */
    private static final Set<UUID> TAUGHT_BY_ELDER = new HashSet<>();

    private BuildingBonuses() {}

    /** Server stop: the caches are not saved. */
    public static void clear() {
        CACHE.clear();
        DIRTY.clear();
        SCHOOL_SECONDS.clear();
        TAUGHT_BY_ELDER.clear();
    }

    /** A room rescan found something new: look again soon (at the next once-per-second tick after a short pause). */
    public static void invalidate(UUID settlementId) {
        DIRTY.add(settlementId);
    }

    // ---- detection ----------------------------------------------------------------------------------------------------------------------

    /** The cached buildings of a settlement by kind ({@code chapel}, {@code school}, {@code bathhouse}, {@code library}); empty before the first refresh. */
    public static Map<String, List<BlockPos>> found(Settlement s) {
        Cache c = CACHE.get(s.id);
        return c == null ? Map.of() : c.found;
    }

    public static List<BlockPos> found(Settlement s, String kind) {
        return found(s).getOrDefault(kind, List.of());
    }

    public static boolean has(Settlement s, String kind) {
        return !found(s, kind).isEmpty();
    }

    /** Recomputes (and caches) the buildings of a settlement. Also callable directly by tests. */
    public static Map<String, List<BlockPos>> refresh(ServerLevel level, Settlement s) {
        Map<String, List<BlockPos>> out = detect(level, s);
        CACHE.put(s.id, new Cache(level.getGameTime(), out));
        DIRTY.remove(s.id);
        return out;
    }

    private static boolean interesting(BlockState st) {
        return st.getBlock() instanceof MemorialStoneBlock || st.is(Blocks.LECTERN) || st.is(Blocks.BOOKSHELF) || st.is(Blocks.CHISELED_BOOKSHELF)
                || st.getBlock() instanceof AbstractCauldronBlock || st.is(ModBlocks.FIREWOOD_PILE) || st.getBlock() instanceof ChestBlock;
    }

    private static Map<String, List<BlockPos>> detect(ServerLevel level, Settlement s) {
        List<BlockPos> stones = new ArrayList<>(), lecterns = new ArrayList<>(), shelves = new ArrayList<>(), cauldrons = new ArrayList<>();
        List<BlockPos> piles = new ArrayList<>(), chests = new ArrayList<>();
        int r = s.radius();
        for (int cx = (s.center.getX() - r) >> 4; cx <= (s.center.getX() + r) >> 4; cx++) {
            for (int cz = (s.center.getZ() - r) >> 4; cz <= (s.center.getZ() + r) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                LevelChunkSection[] sections = chunk.getSections();
                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection sec = sections[i];
                    if (sec.hasOnlyAir() || !sec.maybeHas(BuildingBonuses::interesting)) continue;   // palette check: most sections are skipped without a block scan
                    int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
                    for (int y = 0; y < 16; y++)
                        for (int z = 0; z < 16; z++)
                            for (int x = 0; x < 16; x++) {
                                BlockState st = sec.getBlockState(x, y, z);
                                if (!interesting(st)) continue;
                                BlockPos p = new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                                if (!s.contains(level.dimension(), p)) continue;
                                if (st.getBlock() instanceof MemorialStoneBlock) stones.add(p);
                                else if (st.is(Blocks.LECTERN)) lecterns.add(p);
                                else if (st.getBlock() instanceof AbstractCauldronBlock) cauldrons.add(p);
                                else if (st.is(ModBlocks.FIREWOOD_PILE)) piles.add(p);
                                else if (st.getBlock() instanceof ChestBlock) chests.add(p);
                                else shelves.add(p);
                            }
                }
            }
        }
        Map<String, List<BlockPos>> out = new HashMap<>();

        List<RoomScanner.Room> claimed = new ArrayList<>();   // rooms already examined for this kind (one flood fill per room, not per block)
        for (BlockPos p : stones) {
            if (claimedBy(claimed, p)) continue;
            RoomScanner.Room room = RoomScanner.scan(level, p);
            claimed.add(room);
            if (room.enclosed() && candles(level, room) >= Balance.CHAPEL_CANDLES_MIN) add(out, CHAPEL, p);
        }
        claimed = new ArrayList<>();
        for (BlockPos p : lecterns) {
            if (claimedBy(claimed, p)) continue;
            RoomScanner.Room room = RoomScanner.scan(level, p);
            claimed.add(room);
            if (room.enclosed() && !room.cradles().isEmpty()) add(out, SCHOOL, p);
        }
        claimed = new ArrayList<>();
        for (BlockPos p : cauldrons) {
            if (claimedBy(claimed, p)) continue;
            RoomScanner.Room room = RoomScanner.scan(level, p);
            claimed.add(room);
            if (!room.enclosed()) continue;
            BlockPos pool = poolAnchor(level, room);
            if (pool != null) add(out, BATHHOUSE, pool);
        }
        claimed = new ArrayList<>();
        for (BlockPos p : shelves) {
            if (claimedBy(claimed, p)) continue;
            RoomScanner.Room room = RoomScanner.scan(level, p);
            claimed.add(room);
            if (!room.enclosed()) continue;
            int n = 0;
            for (BlockPos b : room.boundary()) {
                BlockState st = level.getBlockState(b);
                if (st.is(Blocks.BOOKSHELF) || st.is(Blocks.CHISELED_BOOKSHELF)) n++;
            }
            if (n >= Balance.LIBRARY_SHELVES_MIN) add(out, LIBRARY, centre(room));
        }
        if (piles.size() >= Balance.WOODSHED_PILES_MIN) {   // woodshed: chests (not the warehouse's) among enough firewood piles
            Set<BlockPos> inRooms = new HashSet<>();   // chests of finished rooms (warehouse, workshops, houses) keep their own job
            for (var b : s.buildings) if (b.valid()) inRooms.addAll(b.containers());
            long r2 = (long) Balance.WOODSHED_RADIUS * Balance.WOODSHED_RADIUS;
            for (BlockPos c : chests) {
                if (inRooms.contains(c)) continue;
                int n = 0;
                for (BlockPos pile : piles) {
                    long dx = pile.getX() - c.getX(), dz = pile.getZ() - c.getZ();
                    if (dx * dx + dz * dz <= r2 && Math.abs(pile.getY() - c.getY()) <= 3) n++;
                }
                if (n >= Balance.WOODSHED_PILES_MIN) add(out, WOODSHED, c);
            }
        }
        out.replaceAll((k, v) -> List.copyOf(v));
        return Map.copyOf(out);
    }

    private static boolean claimedBy(List<RoomScanner.Room> claimed, BlockPos p) {
        for (RoomScanner.Room r : claimed) if (r.contains(p)) return true;
        return false;
    }

    private static void add(Map<String, List<BlockPos>> out, String kind, BlockPos p) {
        out.computeIfAbsent(kind, k -> new ArrayList<>()).add(p.immutable());
    }

    /** Candle blocks (mod candles and candlesticks, vanilla candles) in the room. */
    private static int candles(ServerLevel level, RoomScanner.Room room) {
        int n = 0;
        for (BlockPos p : room.interior()) if (isCandle(level.getBlockState(p))) n++;
        for (BlockPos p : room.boundary()) if (isCandle(level.getBlockState(p))) n++;
        return n;
    }

    private static boolean isCandle(BlockState st) {
        return st.is(ModBlocks.CANDLES) || st.is(ModBlocks.CANDLESTICK) || st.getBlock() instanceof CandleBlock;
    }

    /** The water source cell nearest to the middle of the pool, when the room holds at least {@link Balance#BATH_WATER_MIN} water source blocks. */
    private static @Nullable BlockPos poolAnchor(ServerLevel level, RoomScanner.Room room) {
        List<BlockPos> water = new ArrayList<>();
        for (BlockPos p : room.interior()) {
            var fluid = level.getFluidState(p);
            if (fluid.isSource() && fluid.getType() == Fluids.WATER) water.add(p);
        }
        if (water.size() < Balance.BATH_WATER_MIN) return null;
        return nearestToCentre(water);
    }

    private static BlockPos centre(RoomScanner.Room room) {
        return nearestToCentre(new ArrayList<>(room.interior()));
    }

    private static BlockPos nearestToCentre(List<BlockPos> cells) {
        double sx = 0, sy = 0, sz = 0;
        for (BlockPos p : cells) { sx += p.getX(); sy += p.getY(); sz += p.getZ(); }
        double n = cells.size();
        BlockPos best = cells.getFirst();
        double bd = Double.MAX_VALUE;
        for (BlockPos p : cells) {
            double d = (p.getX() - sx / n) * (p.getX() - sx / n) + (p.getY() - sy / n) * (p.getY() - sy / n) + (p.getZ() - sz / n) * (p.getZ() - sz / n);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    // ---- the per-second tick -------------------------------------------------------------------------------------------------------------

    /** Once-per-second upkeep called from {@code SettlementEvents}: refreshes the cache when due, then applies the effects. */
    public static void tickSettlement(ServerLevel level, Settlement s) {
        long now = level.getGameTime();
        Cache c = CACHE.get(s.id);
        if (c == null || now - c.computedAt >= Balance.BONUS_REFRESH_TICKS || (DIRTY.contains(s.id) && now - c.computedAt >= 100)) {
            refresh(level, s);
            c = CACHE.get(s.id);
        }
        if (c.found.isEmpty()) return;   // nothing built: no per-resident work at all
        applyEffects(level, s, c.found);
    }

    private static boolean near(List<BlockPos> list, BlockPos p, int radius) {
        long r2 = (long) radius * radius;
        for (BlockPos a : list) {
            long dx = a.getX() - p.getX(), dz = a.getZ() - p.getZ();
            if (dx * dx + dz * dz <= r2 && Math.abs(a.getY() - p.getY()) <= 5) return true;
        }
        return false;
    }

    private static boolean duskNow(ServerLevel level) {
        long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
        return t >= Balance.CHAPEL_DUSK_START && t < Balance.CHAPEL_DUSK_END;
    }

    private static boolean schoolHours(ServerLevel level) {
        long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
        return t >= 500 && t < 9500;
    }

    /** Runs the effects on the current cache (tests call it right after {@link #refresh}). */
    public static void applyEffects(ServerLevel level, Settlement s, Map<String, List<BlockPos>> found) {
        List<BlockPos> chapels = found.getOrDefault(CHAPEL, List.of()), baths = found.getOrDefault(BATHHOUSE, List.of()), schools = found.getOrDefault(SCHOOL, List.of());
        boolean dusk = !chapels.isEmpty() && duskNow(level), school = !schools.isEmpty() && schoolHours(level);
        long now = level.getGameTime();
        List<SettlerEntity> pupils = new ArrayList<>(), teachers = new ArrayList<>();
        for (ResidentRecord r : s.residents) {
            if (!(level.getEntity(r.uuid) instanceof SettlerEntity e) || !e.isAlive() || e.isSleeping() || e.isLeaving()) continue;
            BlockPos p = e.blockPosition();
            if (dusk && !e.hasThought("prayed") && near(chapels, p, Balance.CHAPEL_RADIUS)) {
                e.addThought("prayed", Balance.MOOD_PRAYED, 22000);
                level.sendParticles(ParticleTypes.END_ROD, e.getX(), e.getY() + 2.1, e.getZ(), 3, 0.2, 0.1, 0.2, 0.01);
            }
            if (!baths.isEmpty() && !e.hasThought("clean") && near(baths, p, Balance.BATH_RADIUS)) {
                e.addThought("clean", Balance.MOOD_CLEAN, 22000);
                level.sendParticles(ParticleTypes.SPLASH, e.getX(), e.getY() + 1.0, e.getZ(), 6, 0.3, 0.3, 0.3, 0.05);
            }
            if (school && near(schools, p, Balance.SCHOOL_RADIUS)) {
                if (e.isChild()) pupils.add(e);
                else if (e.isElder()) teachers.add(e);
            }
        }
        for (SettlerEntity kid : pupils) {
            SCHOOL_SECONDS.merge(kid.getUUID(), 1, Integer::sum);
            if (!teachers.isEmpty()) {
                TAUGHT_BY_ELDER.add(kid.getUUID());
                kid.addThought("mentored", Balance.MOOD_MENTORED, 1200);
            }
        }
        for (SettlerEntity elder : teachers) {   // an elder who teaches counts as a mentor (the same state the profession mentors get)
            if (pupils.isEmpty()) continue;
            SettlerEntity kid = pupils.getFirst();
            elder.setMentorship(2, kid.getUUID(), kid.profile().listName(), now + 60);
            elder.addThought("mentoring", Balance.MOOD_MENTORING, 1200);
        }
    }

    // ---- school: growth credit -------------------------------------------------------------------------------------------------------------

    private static String schoolKey(UUID child) {
        return "school_" + child;
    }

    /** Closes the school day of a child: enough seconds in the school turn into a credit of percents of a growth day (called by the daily growth pass). */
    public static void closeSchoolDay(Settlement s, UUID child) {
        int sec = SCHOOL_SECONDS.getOrDefault(child, 0);
        boolean elder = TAUGHT_BY_ELDER.remove(child);
        SCHOOL_SECONDS.remove(child);
        if (sec >= Balance.SCHOOL_MIN_SECONDS) {
            s.stats.merge(schoolKey(child), Balance.SCHOOL_GROWTH_PERCENT + (elder ? Balance.SCHOOL_ELDER_EXTRA_PERCENT : 0), Integer::sum);
        }
    }

    /** Days a child has gained by going to school (credit percents / 100). */
    public static double schoolBonusDays(Settlement s, UUID child) {
        return s.stats.getOrDefault(schoolKey(child), 0) / 100.0;
    }

    /** The credit is spent when the child grows up. */
    public static void forgetChild(Settlement s, UUID child) {
        s.stats.remove(schoolKey(child));
        SCHOOL_SECONDS.remove(child);
        TAUGHT_BY_ELDER.remove(child);
    }

    /** Test hook: seconds a child has spent in the school today. */
    public static int schoolSecondsToday(UUID child) {
        return SCHOOL_SECONDS.getOrDefault(child, 0);
    }

    // ---- library: profession XP ------------------------------------------------------------------------------------------------------------

    /** Extra percent of profession XP for this resident: his bed stands within {@link Balance#LIBRARY_RADIUS} blocks of a library. */
    public static int libraryXpPercent(SettlerEntity e) {
        UUID sid = e.settlementId();
        BlockPos bed = e.bed();
        if (sid == null || bed == null) return 0;
        Cache c = CACHE.get(sid);
        if (c == null) return 0;
        List<BlockPos> libs = c.found.get(LIBRARY);
        if (libs == null) return 0;
        long r2 = (long) Balance.LIBRARY_RADIUS * Balance.LIBRARY_RADIUS;
        for (BlockPos l : libs) if (l.distSqr(bed) <= r2) return Balance.LIBRARY_XP_PERCENT;
        return 0;
    }

    // ---- strolls: why residents come by ----------------------------------------------------------------------------------------------------

    /**
     * A place worth a visit for this resident right now (idle strolls and children's play call it): the chapel at dusk, the bathhouse in the free evening,
     * the school by day for children and for elders. {@code null} most of the time ({@link Balance#BONUS_STROLL_PERCENT}) and while no such building stands.
     */
    public static @Nullable BlockPos strollTarget(SettlerEntity e, Settlement s, RandomSource rng) {
        Map<String, List<BlockPos>> found = found(s);
        if (found.isEmpty() || !(e.level() instanceof ServerLevel level) || rng.nextInt(100) >= Balance.BONUS_STROLL_PERCENT) return null;
        List<BlockPos> options = new ArrayList<>();
        if (schoolHours(level) && (e.isChild() || e.isElder())) options.addAll(found.getOrDefault(SCHOOL, List.of()));
        if (!e.isChild() && !e.isWorkTime()) {
            if (duskNow(level)) options.addAll(found.getOrDefault(CHAPEL, List.of()));
            options.addAll(found.getOrDefault(BATHHOUSE, List.of()));
        }
        options.removeIf(p -> io.github.operagtx.hearthholm.settlement.TerritoryMask.closed(s, p));
        return options.isEmpty() ? null : options.get(rng.nextInt(options.size()));
    }
}
