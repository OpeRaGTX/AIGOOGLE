package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.world.SeasonHooks;
import io.github.operagtx.hearthholm.world.Seasons;

/**
 * Client-side season state synced from the server (Town Hall season line, real winter snowfall via
 * {@link SeasonHooks}). Wave N7.5: the HUD widget and the custom snowflake particles are gone - winter is vanilla snow now.
 */
public final class ClientSeason {
    private static boolean synced;
    private static int seasonOrd;
    private static int dayOfSeason = 1;
    private static int year = 1;
    private static int lengthDays = 7;
    private static boolean enabled = true;

    private ClientSeason() {}

    public static void update(Payloads.SeasonSync p) {
        synced = true;
        seasonOrd = Math.floorMod(p.season(), Seasons.Season.values().length);
        dayOfSeason = Math.max(1, p.dayOfSeason());
        year = Math.max(1, p.year());
        lengthDays = Math.max(1, p.lengthDays());
        enabled = p.enabled();
        SeasonHooks.setClientSeason(enabled && season() == Seasons.Season.WINTER);
    }

    public static void reset() {
        synced = false;
        seasonOrd = 0;
        dayOfSeason = 1;
        year = 1;
        lengthDays = 7;
        enabled = true;
        SeasonHooks.setClientSeason(false);
    }

    public static boolean synced() { return synced; }
    public static Seasons.Season season() { return Seasons.Season.byOrdinal(seasonOrd); }
    public static int dayOfSeason() { return dayOfSeason; }
    public static int year() { return year; }
    public static int lengthDays() { return lengthDays; }
    public static boolean enabled() { return enabled; }
}
