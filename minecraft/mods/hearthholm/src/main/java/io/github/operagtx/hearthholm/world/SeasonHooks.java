package io.github.operagtx.hearthholm.world;

/**
 * Wave N7.5: the single switch that makes vanilla biomes treat winter as snowy. {@code BiomeWinterMixin} asks
 * {@link #winterActive()}; the answer depends on the calling thread:
 * <ul>
 *   <li>the server thread reads the flag maintained by {@link Seasons#tickServer} (calendar of the live server);</li>
 *   <li>the client (render) thread reads the flag set from the {@code SeasonSync} packet ({@code ClientSeason});</li>
 *   <li>every other thread (chunk generation workers, mesh builders) always gets vanilla behaviour, so new chunks never
 *       generate snowy and worldgen stays deterministic.</li>
 * </ul>
 * Lives in src/main on purpose: the client only pushes a boolean into it, no client classes leak into the common code.
 */
public final class SeasonHooks {
    private static volatile boolean serverWinter;
    private static volatile boolean clientWinter;
    private static volatile Thread serverThread;
    private static volatile Thread clientThread;

    private SeasonHooks() {}

    /** Called once a second on the server thread by {@link Seasons#tickServer}. */
    public static void setServerSeason(boolean winter) {
        serverThread = Thread.currentThread();
        serverWinter = winter;
    }

    /** Called on the client thread when a season packet arrives (and with {@code false} on disconnect). */
    public static void setClientSeason(boolean winter) {
        clientThread = Thread.currentThread();
        clientWinter = winter;
    }

    /** Server stop: forget the flag and the thread so a following world starts vanilla until its first season tick. */
    public static void resetServer() {
        serverWinter = false;
        serverThread = null;
    }

    public static boolean serverWinter() { return serverWinter; }
    public static boolean clientWinter() { return clientWinter; }

    /** True when the calling thread is the server or client game thread and that side currently sees winter. */
    public static boolean winterActive() {
        Thread t = Thread.currentThread();
        if (t == serverThread) return serverWinter;
        if (t == clientThread) return clientWinter;
        return false;
    }
}
