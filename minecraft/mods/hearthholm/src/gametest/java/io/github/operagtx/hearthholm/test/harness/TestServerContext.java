package io.github.operagtx.hearthholm.test.harness;

import net.minecraft.server.MinecraftServer;
import org.apache.commons.lang3.function.FailableConsumer;
import org.apache.commons.lang3.function.FailableFunction;

import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;

/** Runs code and commands on the integrated server thread (between gated ticks). */
public final class TestServerContext {
    private final ClientGameTestContext ctx;
    private final MinecraftServer server;

    TestServerContext(ClientGameTestContext ctx, MinecraftServer server) {
        this.ctx = ctx;
        this.server = server;
    }

    public <E extends Throwable> void runOnServer(FailableConsumer<MinecraftServer, E> action) throws E {
        computeOnServer(s -> { action.accept(s); return null; });
    }

    @SuppressWarnings("unchecked")
    public <T, E extends Throwable> T computeOnServer(FailableFunction<MinecraftServer, T, E> action) throws E {
        if (server.isSameThread()) return action.apply(server);
        CompletableFuture<T> f = new CompletableFuture<>();
        server.execute(() -> {
            try { f.complete(action.apply(server)); } catch (Throwable t) { f.completeExceptionally(t); }
        });
        return HarnessRunner.await(f, (Class<E>) Throwable.class);
    }

    public void runCommand(String command) {
        runOnServer(s -> s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), command));
    }

    public int waitFor(Predicate<MinecraftServer> predicate) {
        return waitFor(predicate, ClientGameTestContext.DEFAULT_TIMEOUT);
    }

    public int waitFor(Predicate<MinecraftServer> predicate, int timeout) {
        for (int i = 0; i < timeout; i++) {
            if (computeOnServer(predicate::test)) return i;
            ctx.waitTick();
        }
        if (!computeOnServer(predicate::test)) throw new AssertionError("Timed out waiting for server predicate");
        return timeout;
    }
}
