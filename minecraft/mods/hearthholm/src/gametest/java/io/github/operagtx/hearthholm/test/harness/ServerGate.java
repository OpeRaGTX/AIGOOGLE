package io.github.operagtx.hearthholm.test.harness;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lockstep of the integrated server with the test thread: while {@link #gated}, the server runs a tick only for a permit
 * handed out by {@code waitTicks}; permitted ticks run back to back (no 50 ms sleep). Tasks sent to the server
 * ({@code runOnServer}) are still executed between ticks. See {@code mixin.IntegratedServerGateMixin}.
 */
public final class ServerGate {
    public static volatile boolean gated;
    public static final AtomicInteger PERMITS = new AtomicInteger();
    public static final AtomicLong TICKS_DONE = new AtomicLong();
    /** Client game ticks the test thread allows while {@link #gated}. */
    public static final AtomicInteger CLIENT_PERMITS = new AtomicInteger();

    private ServerGate() {}

    /** Called at the head of the integrated server's tick: may it run? */
    public static boolean tryTick() {
        if (!gated) return true;
        while (true) {
            int p = PERMITS.get();
            if (p <= 0) return false;
            if (PERMITS.compareAndSet(p, p - 1)) return true;
        }
    }

    /** Called by the client's runTick with the ticks its timer wants: while gated, at most one permitted tick. */
    public static int clientTicksAllowed(int wanted) {
        if (!gated) return wanted;
        while (true) {
            int p = CLIENT_PERMITS.get();
            if (p <= 0) return 0;
            if (CLIENT_PERMITS.compareAndSet(p, p - 1)) return 1;
        }
    }

    public static boolean hurry() {
        return gated && PERMITS.get() > 0;
    }

    public static void reset() {
        gated = false;
        PERMITS.set(0);
        CLIENT_PERMITS.set(0);
    }
}
