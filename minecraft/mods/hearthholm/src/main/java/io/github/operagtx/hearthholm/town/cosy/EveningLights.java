package io.github.operagtx.hearthholm.town.cosy;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.settlement.BuildingRecord;
import io.github.operagtx.hearthholm.settlement.ResidentRecord;
import io.github.operagtx.hearthholm.settlement.Settlement;
import io.github.operagtx.hearthholm.settlement.SettlementService;
import io.github.operagtx.hearthholm.settlement.TerritoryMask;
import io.github.operagtx.hearthholm.block.LampPostBlock;
import io.github.operagtx.hearthholm.block.LitLanternBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.CandleBlock;
import net.minecraft.world.level.block.CandleCakeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Wave U1: evening lights. At dusk every family lights the candles and lamps of its own house, a lamplighter (an
 * unemployed adult, or else the night guard) walks the street lamps; at dawn everything goes out again. Campfires,
 * torches and vanilla lanterns are never touched, nor lights outside the territory or in closed T1 cells.
 * <p>Positions come from a per-town cache rebuilt every {@code LIGHTS_SCAN_TICKS} from chunk-section palettes (no cube
 * scans per tick). A fallback lights (or puts out) whatever the residents did not reach, so the town always glows at night.</p>
 */
public final class EveningLights {
    public static final String KIND = "lights";

    /** One scan: street lamps, and house anchor -> its lights. */
    record Scan(long time, List<BlockPos> street, Map<BlockPos, List<BlockPos>> homes) {}

    private static final Map<UUID, Scan> CACHE = new HashMap<>();

    private EveningLights() {}

    public static void reset() { CACHE.clear(); }

    /** Forget the cache of this town (a light was placed or broken). */
    public static void invalidate(Settlement s) { CACHE.remove(s.id); }

    // ---- what is a light -------------------------------------------------------------------------------------------

    static boolean isLamp(BlockState st) {
        return st.getBlock() instanceof LampPostBlock || st.getBlock() instanceof LitLanternBlock;
    }

    static boolean isCandle(BlockState st) {
        return st.getBlock() instanceof CandleBlock || st.getBlock() instanceof CandleCakeBlock;
    }

    public static boolean isLit(BlockState st) {
        return st.hasProperty(BlockStateProperties.LIT) && st.getValue(BlockStateProperties.LIT);
    }

    /** Sets the light on or off; returns true when the block changed. Waterlogged candles stay dark. */
    public static boolean set(ServerLevel level, BlockPos pos, boolean on, boolean fx) {
        BlockState st = level.getBlockState(pos);
        if (!(isLamp(st) || isCandle(st)) || isLit(st) == on) return false;
        if (on && st.getBlock() instanceof CandleBlock && !CandleBlock.canLight(st)) return false;
        level.setBlock(pos, st.setValue(BlockStateProperties.LIT, on), 3);
        if (fx) {
            if (on) {
                level.sendParticles(ParticleTypes.SMALL_FLAME, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, 3, 0.1, 0.1, 0.1, 0.01);
                level.playSound(null, pos, SoundEvents.FLINTANDSTEEL_USE, SoundSource.BLOCKS, 0.4f, 1.1f);
            } else {
                level.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5, pos.getY() + 0.7, pos.getZ() + 0.5, 3, 0.1, 0.1, 0.1, 0.01);
                level.playSound(null, pos, SoundEvents.CANDLE_EXTINGUISH, SoundSource.BLOCKS, 0.4f, 1f);
            }
        }
        return true;
    }

    // ---- tick --------------------------------------------------------------------------------------------------

    public static void tick(ServerLevel level, Settlement s) {
        long t = Math.floorMod(level.getOverworldClockTime(), 24000L);
        boolean evening = t >= Balance.LIGHTS_ON_TIME && t < 23000;
        boolean morning = t >= Balance.LIGHTS_OFF_TIME && t < Balance.LIGHTS_OFF_END;
        boolean day = t >= Balance.LIGHTS_OFF_END && t < Balance.LIGHTS_ON_TIME;
        if (!evening && !morning && !day) return;
        Scan scan = scan(level, s);
        // phase flags, not day numbers: robust against /time set and the first evening of a save
        // lights_phase: 1 = tonight's lights are all on, 2 = today's lights are all out; lamp_round / lamp_dawn: the round of this evening / dawn is out
        int phase = s.stats.getOrDefault("lights_phase", 0);
        if (evening) {
            if (t >= Balance.LIGHTS_FALLBACK_TIME) {
                if (phase != 1) {   // whatever nobody reached: lit as if the round had finished
                    s.stats.put("lights_phase", 1);
                    s.stats.put("lamp_dawn", 0);
                    switchAll(level, scan, true);
                }
                return;
            }
            if (phase == 2) s.stats.put("lights_phase", 0);
            homeErrands(level, s, scan, true);
            if (s.stats.getOrDefault("lamp_round", 0) == 0) streetRound(level, s, scan, true, "lamp_round");
        } else if (morning) {
            if (phase == 1) s.stats.put("lights_phase", 0);
            homeErrands(level, s, scan, false);
            if (s.stats.getOrDefault("lamp_dawn", 0) == 0) streetRound(level, s, scan, false, "lamp_dawn");
        } else if (phase != 2) {   // day: whatever is still burning goes out once
            s.stats.put("lights_phase", 2);
            s.stats.put("lamp_round", 0);
            switchAll(level, scan, false);
        }
    }

    private static void switchAll(ServerLevel level, Scan scan, boolean on) {
        for (BlockPos p : scan.street()) if (level.isLoaded(p)) set(level, p, on, false);
        for (List<BlockPos> l : scan.homes().values()) for (BlockPos p : l) if (level.isLoaded(p)) set(level, p, on, false);
    }

    /** A free resident of each house lights (or puts out) its own lights, up to {@code LIGHTS_PER_TRIP} per trip. */
    private static void homeErrands(ServerLevel level, Settlement s, Scan scan, boolean on) {
        long now = level.getGameTime();
        for (Map.Entry<BlockPos, List<BlockPos>> e : scan.homes().entrySet()) {
            List<BlockPos> todo = new ArrayList<>();
            for (BlockPos p : e.getValue())
                if (level.isLoaded(p) && isLit(level.getBlockState(p)) != on && (isLamp(level.getBlockState(p)) || isCandle(level.getBlockState(p)))) todo.add(p);
            if (todo.isEmpty()) continue;
            SettlerEntity who = null;
            for (ResidentRecord r : s.residents) {
                if (r.bed == null || r.isAway() || r.bed.distSqr(e.getKey()) > 24 * 24) continue;
                BuildingRecord b = s.buildingWithBed(r.bed);
                if (b == null || !b.anchor().equals(e.getKey())) continue;
                if (Errands.busyWith(r.uuid, KIND)) { who = null; break; }   // already on it
                if (Errands.busy(r.uuid) || !(level.getEntity(r.uuid) instanceof SettlerEntity se) || !se.isAlive() || se.isSleeping()) continue;
                if (on && se.isWorkTime()) continue;
                who = se;
                break;
            }
            if (who == null) continue;
            List<BlockPos> stops = route(who.blockPosition(), todo, Balance.LIGHTS_PER_TRIP);
            Errands.assign(who.getUUID(), new Errands.Errand(KIND, stops, on ? "lights_home" : "lights_home_off", on ? "lights_home" : null,
                    10, (se, p) -> act(level, se, p, on), now + 1600, !on));
        }
    }

    /** The lamplighter's round over the street lamps. */
    private static void streetRound(ServerLevel level, Settlement s, Scan scan, boolean on, String flag) {
        List<BlockPos> todo = new ArrayList<>();
        for (BlockPos p : scan.street()) if (level.isLoaded(p) && isLit(level.getBlockState(p)) != on) todo.add(p);
        if (todo.isEmpty()) { s.stats.put(flag, 1); return; }
        SettlerEntity lighter = null;
        for (int pass = 0; pass < 2 && lighter == null; pass++) {
            for (ResidentRecord r : s.residents) {
                if (r.isAway() || Errands.busy(r.uuid) || !(level.getEntity(r.uuid) instanceof SettlerEntity se) || !se.isAlive()
                        || se.isSleeping() || se.isChild() || se.inParty()) continue;
                boolean idle = pass == 0 && se.professionId().equals(Professions.UNEMPLOYED_ID) && !se.isWorkTime();
                boolean guard = pass == 1 && se.profession() == Professions.GUARD && se.isWorkTime();
                if (idle || guard) { lighter = se; break; }
            }
        }
        if (lighter == null) return;   // try again next second; the fallback covers a town without anyone free
        s.stats.put(flag, 1);
        List<BlockPos> stops = route(lighter.blockPosition(), todo, Balance.LIGHTS_ROUND_MAX);
        lighter.addThought("evening_lights", 1, 12000L);
        Errands.assign(lighter.getUUID(), new Errands.Errand(KIND, stops, on ? "lamplighter_round" : "lamplighter_morning",
                on ? "lamplighter" : null, 10, (se, p) -> act(level, se, p, on), level.getGameTime() + 6000, true));
    }

    private static boolean act(ServerLevel level, SettlerEntity s, BlockPos p, boolean on) {
        s.swingArm(net.minecraft.world.InteractionHand.MAIN_HAND);
        boolean changed = set(level, p, on, true);
        if (changed && on && !s.hasThought("evening_lights")) s.addThought("evening_lights", 1, 12000L);
        return changed;
    }

    /** Nearest-neighbour order from {@code from}, at most {@code max} stops. */
    static List<BlockPos> route(BlockPos from, List<BlockPos> todo, int max) {
        List<BlockPos> left = new ArrayList<>(todo), out = new ArrayList<>();
        BlockPos at = from;
        while (!left.isEmpty() && out.size() < Math.max(1, max)) {
            BlockPos best = null;
            double bd = Double.MAX_VALUE;
            for (BlockPos p : left) { double d = p.distSqr(at); if (d < bd) { bd = d; best = p; } }
            left.remove(best);
            out.add(best);
            at = best;
        }
        return out;
    }

    // ---- scan --------------------------------------------------------------------------------------------------

    static Scan scan(ServerLevel level, Settlement s) {
        Scan c = CACHE.get(s.id);
        long now = level.getGameTime();
        if (c != null && now - c.time() < Balance.LIGHTS_SCAN_TICKS) return c;
        List<BlockPos> street = new ArrayList<>();
        Map<BlockPos, List<BlockPos>> homes = new LinkedHashMap<>();
        int r = s.radius();
        int cx0 = (s.center.getX() - r) >> 4, cx1 = (s.center.getX() + r) >> 4, cz0 = (s.center.getZ() - r) >> 4, cz1 = (s.center.getZ() + r) >> 4;
        for (int cx = cx0; cx <= cx1; cx++) for (int cz = cz0; cz <= cz1; cz++) {
            if (!level.hasChunk(cx, cz)) continue;
            LevelChunk chunk = level.getChunk(cx, cz);
            LevelChunkSection[] sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                LevelChunkSection sec = sections[i];
                if (sec.hasOnlyAir() || !sec.maybeHas(st -> isLamp(st) || isCandle(st))) continue;
                int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
                for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState st = sec.getBlockState(x, y, z);
                    if (!isLamp(st) && !isCandle(st)) continue;
                    BlockPos p = new BlockPos(new ChunkPos(cx, cz).getMinBlockX() + x, baseY + y, new ChunkPos(cx, cz).getMinBlockZ() + z);
                    if (!s.contains(level.dimension(), p) || TerritoryMask.closed(s, p)) continue;
                    BlockPos home = homeOf(s, p);
                    if (home != null) homes.computeIfAbsent(home, k -> new ArrayList<>()).add(p);
                    else if (isLamp(st)) street.add(p);   // candles outside houses (tavern, hall, chapel) are left alone
                }
            }
        }
        c = new Scan(now, street, homes);
        CACHE.put(s.id, c);
        return c;
    }

    /** The lived-in house a light belongs to: near one of its beds (inside the house or by its door). */
    static @Nullable BlockPos homeOf(Settlement s, BlockPos p) {
        int reach = 4 + Balance.LIGHTS_HOME_REACH;
        BuildingRecord best = null;
        double bd = Double.MAX_VALUE;
        for (BuildingRecord b : s.buildings) {
            if (!b.is(BuildingRecord.HOUSING) || b.is(BuildingRecord.HALL)) continue;
            for (BlockPos bed : b.beds()) {
                int dx = Math.abs(bed.getX() - p.getX()), dz = Math.abs(bed.getZ() - p.getZ()), dy = Math.abs(bed.getY() - p.getY());
                if (dx > reach || dz > reach || dy > 5) continue;
                double d = bed.distSqr(p);
                if (d < bd) { bd = d; best = b; }
            }
        }
        return best == null ? null : best.anchor();
    }
}
