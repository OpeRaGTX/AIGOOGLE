package io.github.operagtx.hearthholm.test.harness;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.layouts.LayoutElement;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.Component;
import org.apache.commons.lang3.function.FailableConsumer;
import org.apache.commons.lang3.function.FailableFunction;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The client test context: the calls the Hearthholm client tests use (same names and meaning as the Fabric client
 * game test API they were written against), implemented on NeoForge. Called from the test thread only.
 * One {@link #waitTick()} = one client tick and, inside a world, one server tick (the server is gated, see {@link ServerGate}).
 */
public final class ClientGameTestContext {
    public static final int NO_TIMEOUT = -1;
    public static final int DEFAULT_TIMEOUT = 10 * SharedConstants.TICKS_PER_SECOND;

    private static int screenshotCounter = 0;
    private final TestInput input = new TestInput(this);

    // ---- ticks ----

    public void waitTick() {
        waitTicks(1);
    }

    public void waitTicks(int ticks) {
        if (ticks <= 0) return;
        if (!ServerGate.gated) { waitFree(ticks); return; }
        // Lockstep like Fabric: each tick = one server tick, then one client tick.
        for (int i = 0; i < ticks && ServerGate.gated; i++) {
            long s0 = ServerGate.TICKS_DONE.get();
            ServerGate.PERMITS.incrementAndGet();
            awaitTick(() -> !ServerGate.gated || ServerGate.TICKS_DONE.get() > s0, "server");
            long c0 = HarnessRunner.clientTicks;
            ServerGate.CLIENT_PERMITS.incrementAndGet();
            awaitTick(() -> !ServerGate.gated || HarnessRunner.clientTicks > c0, "client");
        }
    }

    private static void awaitTick(java.util.function.BooleanSupplier done, String side) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60L);
        while (!done.getAsBoolean()) {
            HarnessRunner.checkAlive();
            if (System.nanoTime() > deadline) throw new AssertionError("waitTick stalled on " + side);
            HarnessRunner.nap();
        }
    }

    private static void waitFree(int ticks) {
        long c0 = HarnessRunner.clientTicks;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60L + ticks / 5L);
        while (HarnessRunner.clientTicks - c0 < ticks) {
            HarnessRunner.checkAlive();
            if (System.nanoTime() > deadline) throw new AssertionError("waitTicks(" + ticks + ") stalled (client "
                    + (HarnessRunner.clientTicks - c0) + ")");
            HarnessRunner.nap();
        }
    }

    public int waitFor(Predicate<Minecraft> predicate) {
        return waitFor(predicate, DEFAULT_TIMEOUT);
    }

    public int waitFor(Predicate<Minecraft> predicate, int timeout) {
        if (timeout == NO_TIMEOUT) {
            int waited = 0;
            while (!computeOnClient(predicate::test)) { waited++; waitTick(); }
            return waited;
        }
        for (int i = 0; i < timeout; i++) {
            if (computeOnClient(predicate::test)) return i;
            waitTick();
        }
        if (!computeOnClient(predicate::test)) throw new AssertionError("Timed out waiting for predicate");
        return timeout;
    }

    public int waitForScreen(@Nullable Class<? extends Screen> screenClass) {
        return screenClass == null ? waitFor(mc -> mc.gui.screen() == null) : waitFor(mc -> screenClass.isInstance(mc.gui.screen()));
    }

    // ---- client thread ----

    public <E extends Throwable> void runOnClient(FailableConsumer<Minecraft, E> action) throws E {
        computeOnClient(mc -> { action.accept(mc); return null; });
    }

    @SuppressWarnings("unchecked")
    public <T, E extends Throwable> T computeOnClient(FailableFunction<Minecraft, T, E> action) throws E {
        Minecraft mc = Minecraft.getInstance();
        if (mc.isSameThread()) return action.apply(mc);
        CompletableFuture<T> f = new CompletableFuture<>();
        mc.execute(() -> {
            try { f.complete(action.apply(mc)); } catch (Throwable t) { f.completeExceptionally(t); }
        });
        return HarnessRunner.await(f, (Class<E>) Throwable.class);
    }

    // ---- screens ----

    public void setScreen(Supplier<@Nullable Screen> screen) {
        runOnClient(mc -> mc.gui.setScreen(screen.get()));
    }

    public void clickScreenButton(String translationKey) {
        runOnClient(mc -> {
            if (!clickImpl(mc.gui.screen(), translationKey)) throw new AssertionError("Could not find button '" + translationKey
                    + "' in screen '" + (mc.gui.screen() == null ? "null" : mc.gui.screen().getClass().getName()) + "'");
        });
    }

    public boolean tryClickScreenButton(String translationKey) {
        return computeOnClient(mc -> clickImpl(mc.gui.screen(), translationKey));
    }

    private static boolean clickImpl(@Nullable Screen screen, String key) {
        if (screen == null) return false;
        String text = Component.translatable(key).getString();
        for (Renderable r : screen.renderables) {
            if (r instanceof AbstractWidget w && press(w, text)) return true;
            if (r instanceof LayoutElement layout) {
                boolean[] found = {false};
                layout.visitWidgets(w -> { if (!found[0]) found[0] = press(w, text); });
                if (found[0]) return true;
            }
        }
        return false;
    }

    private static boolean press(AbstractWidget w, String text) {
        MouseButtonInfo click = new MouseButtonInfo(0, 0);
        if (w instanceof Button b && text.equals(b.getMessage().getString())) { b.onPress(click); return true; }
        if (w instanceof CycleButton<?> c) {
            try {
                var f = CycleButton.class.getDeclaredField("name");
                f.setAccessible(true);
                if (text.equals(((Component) f.get(c)).getString())) { c.onPress(click); return true; }
            } catch (ReflectiveOperationException ignored) {}
        }
        return false;
    }

    // ---- screenshots ----

    public Path takeScreenshot(String name) {
        Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots");
        Path file = dir.resolve(String.format(Locale.ROOT, "%04d_", screenshotCounter++) + name + ".png");
        CompletableFuture<Path> done = new CompletableFuture<>();
        // As Fabric's harness: render one frame with a fixed partial tick of 1, read it back, keep ticking until it is saved.
        runOnClient(mc -> {
            mc.gameRenderer.update(net.minecraft.client.DeltaTracker.ONE);
            mc.gameRenderer.extract(net.minecraft.client.DeltaTracker.ONE, true);
            mc.gameRenderer.render();
            com.mojang.blaze3d.systems.RenderSystem.getDevice().createCommandEncoder().submit();
            Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), (NativeImage image) -> {
                try (image) {
                    Files.createDirectories(dir);
                    image.writeToFile(file);
                    done.complete(file);
                } catch (Throwable t) {
                    done.completeExceptionally(t);
                }
            });
        });
        do waitTick(); while (!done.isDone());   // the readback lands a tick later, as on Fabric
        return HarnessRunner.await(done, RuntimeException.class);
    }

    // ---- the rest ----

    public TestInput getInput() {
        return input;
    }

    public TestWorldBuilder worldBuilder() {
        return new TestWorldBuilder(this);
    }

    public void restoreDefaultGameOptions() {
        runOnClient(HarnessRunner::applyTestOptions);
    }
}
