package io.github.operagtx.hearthholm.perf;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.operagtx.hearthholm.Hearthholm;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * PERF1: {@code config/hearthholm-server.json} - server limits and the path budget. Missing keys keep their defaults;
 * {@code /hearthholm limits <key> <value>} changes a value live and writes the file back.
 * <ul>
 *   <li>{@code maxResidentsPerTown} (64): no town grows past this, whatever its tier and districts allow;</li>
 *   <li>{@code maxTownsPerPlayer} (2): towns one player may found (0 = no limit);</li>
 *   <li>{@code pathSearchesPerTick} (30): work and stroll path searches the whole server runs per tick; combat, alarm,
 *       running and errands for a player never wait;</li>
 *   <li>{@code pathMsPerTick} (10): the same budget in time - once searches took this many milliseconds in one tick,
 *       work and strolls wait for the next;</li>
 *   <li>{@code pathMaxWaitTicks} (10): a settler waits at most this long for its turn (it keeps walking its old path);</li>
 *   <li>{@code aiFarDistance} (96): settlers with no player this close think about what to do next half as often.</li>
 * </ul>
 */
public final class ServerConfig {
    public static int maxResidentsPerTown = 64;
    public static int maxTownsPerPlayer = 2;
    public static int pathSearchesPerTick = 30;
    public static int pathMaxWaitTicks = 10;
    public static int pathMsPerTick = 10;
    public static int aiFarDistance = 96;

    public static int auctionTaxPercent = 5;
    public static int auctionLotDays = 7;
    public static int auctionMaxLots = 27;
    public static int auctionMaxOrders = 27;
    public static int auctionMaxPrice = 1000000;

    public static int kingdomSeasonDays = 14;
    public static int kingdomPrizeMarks = 500;
    public static int kingdomGrowthPoints = 10;
    public static int kingdomTradeDivisor = 10;
    public static int kingdomAttackPoints = 50;
    public static int kingdomDefensePoints = 30;

    // EVT1/EVT2: server events (event hours in the server's local time; from == to = any hour)
    public static int eventHourFrom = 18;
    public static int eventHourTo = 23;
    public static int royalFairMinutes = 120;
    public static int royalFairBid = 300;
    public static int royalFairPrize = 100;
    public static int royalFairShare = 2;
    public static int royalFairRenown = 50;
    public static int riftMinutes = 60;
    public static int riftWaveMinutes = 3;
    public static int riftPrizePool = 1000;
    public static int riftAshDays = 7;
    /** INF1: recovery in game days without / with a healer at the infirmary (0 = no infirmary, defenders die). */
    public static int infirmaryDays = 3, infirmaryHealerDays = 2;
    /** TRN1/TRN2: tournament timings in seconds (countdown after the second side joins, fight limit, wait for a challenger),
     *  the spectators' bet fee in percent and the winners' rewards. */
    public static int tournamentCountdown = 300, tournamentFight = 300, tournamentWait = 1800, tournamentFee = 5,
            tournamentRenown = 20, tournamentXp = 50, tournamentPoints = 15;
    /** NEW1: marks from the treasury for each founder's path step and for the whole path. */
    public static int pathStepMarks = 25, pathBonusMarks = 150;
    public static int seasonSilverMarks = 300, seasonBronzeMarks = 150;   // SEA1: marks for places 2 and 3 (place 1 takes kingdomPrizeMarks)
    /** QST1: the task of the day - marks from the treasury and season "events" points for the home town. */
    public static int dailyMarks = 20, dailyPoints = 5;
    public static int riftAshPercent = 80;
    public static int riftMinDistance = 200;
    public static int riftMaxDistance = 1500;

    private ServerConfig() {}

    private static Path file() {
        return net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("hearthholm-server.json");
    }

    public static void load() {
        Path file = file();
        try {
            if (Files.exists(file)) {
                JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                for (String k : KEYS) if (o.has(k)) set(k, o.get(k).getAsInt());
            }
            save();
        } catch (Exception ex) {
            Hearthholm.LOG.warn("Cannot read server config, using defaults", ex);
        }
    }

    public static void save() {
        try {
            JsonObject root = new JsonObject();
            for (String k : KEYS) root.addProperty(k, get(k));
            Files.createDirectories(file().getParent());
            Files.writeString(file(), new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            Hearthholm.LOG.warn("Cannot write server config", ex);
        }
    }

    public static final String[] KEYS = {"maxResidentsPerTown", "maxTownsPerPlayer", "pathSearchesPerTick", "pathMsPerTick", "pathMaxWaitTicks", "aiFarDistance",
            "auctionTaxPercent", "auctionLotDays", "auctionMaxLots", "auctionMaxOrders", "auctionMaxPrice",
            "kingdomSeasonDays", "kingdomPrizeMarks", "kingdomGrowthPoints", "kingdomTradeDivisor", "kingdomAttackPoints", "kingdomDefensePoints",
            "eventHourFrom", "eventHourTo", "royalFairMinutes", "royalFairBid", "royalFairPrize", "royalFairShare", "royalFairRenown", "riftMinutes", "riftWaveMinutes", "riftPrizePool", "riftAshDays", "riftAshPercent", "riftMinDistance", "riftMaxDistance", "infirmaryDays", "infirmaryHealerDays", "tournamentCountdown", "tournamentFight", "tournamentWait", "tournamentFee", "tournamentRenown", "tournamentXp", "tournamentPoints", "pathStepMarks", "pathBonusMarks", "dailyMarks", "dailyPoints", "seasonSilverMarks", "seasonBronzeMarks"};

    public static int get(String key) {
        return switch (key) {
            case "maxResidentsPerTown" -> maxResidentsPerTown;
            case "maxTownsPerPlayer" -> maxTownsPerPlayer;
            case "pathSearchesPerTick" -> pathSearchesPerTick;
            case "pathMaxWaitTicks" -> pathMaxWaitTicks;
            case "pathMsPerTick" -> pathMsPerTick;
            case "aiFarDistance" -> aiFarDistance;
            case "auctionTaxPercent" -> auctionTaxPercent;
            case "auctionLotDays" -> auctionLotDays;
            case "auctionMaxLots" -> auctionMaxLots;
            case "auctionMaxOrders" -> auctionMaxOrders;
            case "auctionMaxPrice" -> auctionMaxPrice;
            case "kingdomSeasonDays" -> kingdomSeasonDays;
            case "kingdomPrizeMarks" -> kingdomPrizeMarks;
            case "kingdomGrowthPoints" -> kingdomGrowthPoints;
            case "kingdomTradeDivisor" -> kingdomTradeDivisor;
            case "kingdomAttackPoints" -> kingdomAttackPoints;
            case "kingdomDefensePoints" -> kingdomDefensePoints;
            case "eventHourFrom" -> eventHourFrom;
            case "eventHourTo" -> eventHourTo;
            case "royalFairMinutes" -> royalFairMinutes;
            case "royalFairBid" -> royalFairBid;
            case "royalFairPrize" -> royalFairPrize;
            case "royalFairShare" -> royalFairShare;
            case "royalFairRenown" -> royalFairRenown;
            case "riftMinutes" -> riftMinutes;
            case "riftWaveMinutes" -> riftWaveMinutes;
            case "riftPrizePool" -> riftPrizePool;
            case "riftAshDays" -> riftAshDays;
            case "infirmaryDays" -> infirmaryDays;
            case "infirmaryHealerDays" -> infirmaryHealerDays;
            case "tournamentCountdown" -> tournamentCountdown;
            case "tournamentFight" -> tournamentFight;
            case "tournamentWait" -> tournamentWait;
            case "tournamentFee" -> tournamentFee;
            case "tournamentRenown" -> tournamentRenown;
            case "tournamentXp" -> tournamentXp;
            case "tournamentPoints" -> tournamentPoints;
            case "pathStepMarks" -> pathStepMarks;
            case "seasonSilverMarks" -> seasonSilverMarks;
            case "seasonBronzeMarks" -> seasonBronzeMarks;
            case "pathBonusMarks" -> pathBonusMarks;
            case "dailyMarks" -> dailyMarks;
            case "dailyPoints" -> dailyPoints;
            case "riftAshPercent" -> riftAshPercent;
            case "riftMinDistance" -> riftMinDistance;
            case "riftMaxDistance" -> riftMaxDistance;
            default -> throw new IllegalArgumentException(key);
        };
    }

    /** Sets a value, clamped to a sane range; returns the value stored. */
    public static int set(String key, int v) {
        switch (key) {
            case "maxResidentsPerTown" -> maxResidentsPerTown = clamp(v, 2, 512);
            case "maxTownsPerPlayer" -> maxTownsPerPlayer = clamp(v, 0, 64);
            case "pathSearchesPerTick" -> pathSearchesPerTick = clamp(v, 4, 1000);
            case "pathMaxWaitTicks" -> pathMaxWaitTicks = clamp(v, 0, 100);
            case "pathMsPerTick" -> pathMsPerTick = clamp(v, 1, 200);
            case "aiFarDistance" -> aiFarDistance = clamp(v, 16, 512);
            case "auctionTaxPercent" -> auctionTaxPercent = clamp(v, 0, 100);
            case "auctionLotDays" -> auctionLotDays = clamp(v, 1, 365);
            case "auctionMaxLots" -> auctionMaxLots = clamp(v, 1, 1000);
            case "auctionMaxOrders" -> auctionMaxOrders = clamp(v, 1, 1000);
            case "auctionMaxPrice" -> auctionMaxPrice = clamp(v, 1, Integer.MAX_VALUE);
            case "kingdomSeasonDays" -> kingdomSeasonDays = clamp(v, 1, 365);
            case "kingdomPrizeMarks" -> kingdomPrizeMarks = clamp(v, 0, 100000000);
            case "kingdomGrowthPoints" -> kingdomGrowthPoints = clamp(v, 0, 10000);
            case "kingdomTradeDivisor" -> kingdomTradeDivisor = clamp(v, 1, 1000000);
            case "kingdomAttackPoints" -> kingdomAttackPoints = clamp(v, 0, 10000);
            case "kingdomDefensePoints" -> kingdomDefensePoints = clamp(v, 0, 10000);
            case "eventHourFrom" -> eventHourFrom = clamp(v, 0, 23);
            case "eventHourTo" -> eventHourTo = clamp(v, 0, 23);
            case "royalFairMinutes" -> royalFairMinutes = clamp(v, 1, 1440);
            case "royalFairBid" -> royalFairBid = clamp(v, 1, 100000000);
            case "royalFairPrize" -> royalFairPrize = clamp(v, 0, 100000000);
            case "royalFairShare" -> royalFairShare = clamp(v, 0, 100);
            case "royalFairRenown" -> royalFairRenown = clamp(v, 0, 10000);
            case "riftMinutes" -> riftMinutes = clamp(v, 5, 600);
            case "riftWaveMinutes" -> riftWaveMinutes = clamp(v, 1, 60);
            case "riftPrizePool" -> riftPrizePool = clamp(v, 0, 100000000);
            case "riftAshDays" -> riftAshDays = clamp(v, 0, 60);
            case "infirmaryDays" -> infirmaryDays = clamp(v, 0, 30);
            case "infirmaryHealerDays" -> infirmaryHealerDays = clamp(v, 1, 30);
            case "tournamentCountdown" -> tournamentCountdown = clamp(v, 1, 3600);
            case "tournamentFight" -> tournamentFight = clamp(v, 10, 3600);
            case "tournamentWait" -> tournamentWait = clamp(v, 10, 86400);
            case "tournamentFee" -> tournamentFee = clamp(v, 0, 50);
            case "tournamentRenown" -> tournamentRenown = clamp(v, 0, 1000);
            case "tournamentXp" -> tournamentXp = clamp(v, 0, 10000);
            case "tournamentPoints" -> tournamentPoints = clamp(v, 0, 1000);
            case "pathStepMarks" -> pathStepMarks = clamp(v, 0, 100000);
            case "seasonSilverMarks" -> seasonSilverMarks = clamp(v, 0, 100000000);
            case "seasonBronzeMarks" -> seasonBronzeMarks = clamp(v, 0, 100000000);
            case "pathBonusMarks" -> pathBonusMarks = clamp(v, 0, 1000000);
            case "dailyMarks" -> dailyMarks = clamp(v, 0, 100000);
            case "dailyPoints" -> dailyPoints = clamp(v, 0, 1000);
            case "riftAshPercent" -> riftAshPercent = clamp(v, 0, 100);
            case "riftMinDistance" -> riftMinDistance = clamp(v, 32, 4000);
            case "riftMaxDistance" -> riftMaxDistance = clamp(v, 64, 20000);
            default -> throw new IllegalArgumentException(key);
        }
        return get(key);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
