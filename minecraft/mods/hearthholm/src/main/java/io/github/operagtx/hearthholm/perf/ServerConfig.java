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
            "auctionTaxPercent", "auctionLotDays", "auctionMaxLots", "auctionMaxOrders", "auctionMaxPrice"};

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
            default -> throw new IllegalArgumentException(key);
        }
        return get(key);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
