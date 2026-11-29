package io.github.operagtx.hearthholm.world;

import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.settlement.Settlement;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Wave N7.5: the world side of vanilla winter. The biome mixin turns rain into snowfall; this class
 * <ul>
 *   <li>starts snowfalls (vanilla rarely rains): one roll per winter day, never thunder, never against {@code advance_weather=false};</li>
 *   <li>adds a small boost of snow layers (max {@link Balance#WINTER_SNOW_MAX_LAYERS}) on open-sky ground around each settlement
 *       while it snows, on top of the vanilla accumulation;</li>
 *   <li>melts snow layers again outside winter around every settlement and every Overworld player, but only in biomes that are
 *       warm enough to rain (naturally snowy biomes keep their snow).</li>
 * </ul>
 */
public final class WinterWeather {
    /** Game time at which today's planned snowfall starts, or -1. */
    private static long snowAt = -1L;

    private WinterWeather() {}

    public static void reset() {
        snowAt = -1L;
    }

    // ---- weather ---------------------------------------------------------------------------------------------

    /** Called when a new day starts in winter: roll the dice and plan a snowfall at a random moment of the day. */
    public static void rollDay(ServerLevel ow) {
        snowAt = -1L;
        if (ow.getRandom().nextInt(100) < Balance.WINTER_SNOW_DAY_CHANCE_PERCENT) {
            snowAt = ow.getGameTime() + ow.getRandom().nextInt(14000);
        }
    }

    /** Once per second: starts the planned snowfall when its time has come. */
    public static void tickWeather(ServerLevel ow, boolean winter) {
        if (!winter) {
            snowAt = -1L;
            return;
        }
        if (snowAt >= 0 && ow.getGameTime() >= snowAt) {
            snowAt = -1L;
            startSnow(ow);
        }
    }

    /** Starts a 6000-12000 tick snowfall unless it already rains, the world has no weather or the weather cycle is frozen. */
    public static boolean startSnow(ServerLevel ow) {
        if (!ow.dimension().equals(Level.OVERWORLD) || !ow.canHaveWeather() || ow.isRaining()) return false;
        if (ow.getWeatherData().isRaining()) return false;             // already scheduled / just started: the rain level is still ramping up
        if (!ow.getGameRules().get(GameRules.ADVANCE_WEATHER)) return false;
        int lo = Math.max(20, Balance.WINTER_SNOW_MIN_TICKS), hi = Math.max(lo, Balance.WINTER_SNOW_MAX_TICKS);
        int duration = lo + ow.getRandom().nextInt(hi - lo + 1);
        ow.getServer().setWeatherParameters(0, duration, true, false);
        return true;
    }

    // ---- snow boost ------------------------------------------------------------------------------------------

    /** One second of boost around a settlement: only while it is winter and snows. Returns placed layers (for tests). */
    public static int boostSettlement(ServerLevel level, Settlement s) {
        if (!level.isRaining() || Balance.WINTER_SNOW_COLUMNS_PER_SECOND <= 0) return 0;
        int placed = 0;
        RandomSource r = level.getRandom();
        for (int i = 0; i < Balance.WINTER_SNOW_COLUMNS_PER_SECOND; i++) {
            BlockPos top = randomTop(level, s.center, s.radius(), r);
            if (top != null && addSnowLayer(level, top)) placed++;
        }
        return placed;
    }

    /** Adds one snow layer at {@code pos} (the first free block above the ground) when vanilla would allow snow there. */
    static boolean addSnowLayer(ServerLevel level, BlockPos pos) {
        if (!level.canSeeSky(pos)) return false;                       // never inside buildings or under roofs
        BlockState cur = level.getBlockState(pos);
        int layers = cur.is(Blocks.SNOW) ? cur.getValue(SnowLayerBlock.LAYERS) : 0;
        if (!cur.isAir() && layers == 0) return false;
        if (layers >= Math.max(1, Balance.WINTER_SNOW_MAX_LAYERS)) return false;
        if (!isPlainGround(level.getBlockState(pos.below()))) return false;
        Biome biome = level.getBiome(pos).value();
        if (!biome.shouldSnow(level, pos)) return false;               // temperature (winter hook), light, canSurvive
        level.setBlock(pos, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers + 1), 3);
        return true;
    }

    /** Ground that is just ground: no settlement blocks, no block entities (work sites, ledgers, bells), no doors/gates. */
    private static boolean isPlainGround(BlockState below) {
        Block b = below.getBlock();
        if (below.hasBlockEntity()) return false;
        if (b instanceof DoorBlock || b instanceof FenceGateBlock || b instanceof TrapDoorBlock) return false;
        return !b.getClass().getName().startsWith("io.github.operagtx.hearthholm");
    }

    // ---- spring melt -----------------------------------------------------------------------------------------

    /** Melts snow in {@code columns} random columns of the disc around {@code center}; returns the number of melted layers. */
    public static int melt(ServerLevel level, BlockPos center, int radius, int columns) {
        int melted = 0;
        RandomSource r = level.getRandom();
        int cap = Math.max(2, level.getGameRules().get(GameRules.MAX_SNOW_ACCUMULATION_HEIGHT));
        for (int i = 0; i < columns; i++) {
            BlockPos top = randomTop(level, center, radius, r);
            if (top == null) continue;
            BlockPos at = top;
            BlockState st = level.getBlockState(at);
            if (!st.is(Blocks.SNOW)) {
                at = top.below();
                st = level.getBlockState(at);
                if (!st.is(Blocks.SNOW)) continue;
            }
            int layers = st.getValue(SnowLayerBlock.LAYERS);
            if (layers > cap) continue;                                // player-built snow decoration stays
            if (!level.getBiome(at).value().warmEnoughToRain(at, level.getSeaLevel())) continue;   // naturally snowy biome
            if (layers > 1) level.setBlock(at, st.setValue(SnowLayerBlock.LAYERS, layers - 1), 3);
            else level.setBlock(at, Blocks.AIR.defaultBlockState(), 3);
            melted++;
        }
        return melted;
    }

    /** Outside winter: melt around one settlement. Spring does it at full speed, the other seasons only clean up leftovers. */
    public static void meltSettlement(ServerLevel level, Settlement s, Seasons.Season season) {
        melt(level, s.center, s.radius(), meltColumns(season));
    }

    /** Outside winter, once per second: melt around every Overworld player. */
    public static void meltPlayers(MinecraftServer server, Seasons.Season season) {
        ServerLevel ow = server.overworld();
        int cols = meltColumns(season);
        if (cols <= 0) return;
        for (ServerPlayer p : ow.players()) {
            melt(ow, p.blockPosition(), Math.max(8, Balance.SPRING_MELT_RADIUS), cols);
        }
    }

    private static int meltColumns(Seasons.Season season) {
        int c = Math.max(0, Balance.SPRING_MELT_COLUMNS_PER_SECOND);
        return season == Seasons.Season.SPRING ? c : c / 4;
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** First free block above the highest motion-blocking block in a random column of the disc, or null when unloaded. */
    private static BlockPos randomTop(ServerLevel level, BlockPos center, int radius, RandomSource r) {
        double ang = r.nextDouble() * Math.PI * 2.0;
        double d = Math.max(1, radius) * Math.sqrt(r.nextDouble());
        int x = center.getX() + (int) Math.round(Math.cos(ang) * d);
        int z = center.getZ() + (int) Math.round(Math.sin(ang) * d);
        if (!level.isLoaded(new BlockPos(x, center.getY(), z))) return null;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        return new BlockPos(x, y, z);
    }
}
