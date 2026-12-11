package io.github.operagtx.hearthholm.test.harness;

import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.tutorial.TutorialSteps;
import net.minecraft.sounds.SoundSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Starts the client test once the title screen shows, when the environment variable {@code HH_CLIENT_TEST} is set
 * (run {@code ./gradlew runClientGameTest}). The test runs on its own thread; the game stops when it ends.
 * Result line in the log: {@code HHTEST RESULT PASS} or {@code HHTEST RESULT FAIL}.
 */
@Mod(value = "hearthholm_test", dist = Dist.CLIENT)
public final class HarnessRunner {
    private static final Logger LOG = LoggerFactory.getLogger("hearthholm-test");
    static volatile long clientTicks;
    private static volatile boolean started;
    private static volatile Consumer<Minecraft> frameRequest;
    private static volatile boolean frameArmed;

    public HarnessRunner(IEventBus modBus) {
        if (System.getenv("HH_CLIENT_TEST") == null) return;
        IEventBus game = NeoForge.EVENT_BUS;
        game.addListener((ClientTickEvent.Post e) -> clientTicks++);
        game.addListener((RenderFrameEvent.Pre e) -> frameArmed = frameRequest != null);
        game.addListener((RenderFrameEvent.Post e) -> {
            Consumer<Minecraft> r = frameRequest;
            if (r != null && frameArmed) {
                frameRequest = null;
                frameArmed = false;
                r.accept(Minecraft.getInstance());
            }
        });
        LOG.info("HHTEST harness armed");
        game.addListener((ScreenEvent.Init.Post e) -> {
            if (!started && e.getScreen() instanceof net.minecraft.client.gui.screens.AccessibilityOnboardingScreen) {
                applyTestOptions(Minecraft.getInstance());
                Minecraft.getInstance().execute(() -> Minecraft.getInstance().gui.setScreen(new TitleScreen()));
            } else if (!started && e.getScreen() instanceof TitleScreen) {
                started = true;
                applyTestOptions(Minecraft.getInstance());
                Thread t = new Thread(HarnessRunner::runTests, "Hearthholm client test");
                t.setDaemon(true);
                t.start();
            }
        });
    }

    private static void runTests() {
        boolean ok = false;
        try {
            new io.github.operagtx.hearthholm.test.HearthholmClientTest().runTest(new ClientGameTestContext());
            ok = true;
        } catch (Throwable t) {
            LOG.error("HHTEST FAILED", t);
        } finally {
            ServerGate.reset();
            LOG.info("HHTEST RESULT {}", ok ? "PASS" : "FAIL");
            Minecraft mc = Minecraft.getInstance();
            mc.execute(mc::stop);
        }
    }

    static void applyTestOptions(Minecraft mc) {
        var o = mc.options;
        o.tutorialStep = TutorialSteps.NONE;
        o.cloudStatus().set(CloudStatus.OFF);
        o.maxAnisotropyBit().set(0);
        o.chunkSectionFadeInTime().set(0D);
        o.onboardAccessibility = false;
        o.pauseOnLostFocus = false;
        o.renderDistance().set(5);
        o.getSoundSourceOptionInstance(SoundSource.MUSIC).set(0.0);
    }

    static void requestFrame(Consumer<Minecraft> action) {
        frameRequest = action;
    }

    static void checkAlive() {
        if (!Minecraft.getInstance().isRunning()) throw new AssertionError("The game stopped");
    }

    static void nap() {
        try { Thread.sleep(1); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new AssertionError(e); }
    }

    /** Waits for a task handed to the client or server thread; rethrows what it threw. */
    static <T, E extends Throwable> T await(CompletableFuture<T> f, Class<E> type) throws E {
        try {
            return f.get(10, TimeUnit.MINUTES);
        } catch (ExecutionException e) {
            throw HarnessRunner.<RuntimeException>sneaky(e.getCause());
        } catch (Exception e) {
            throw new AssertionError("Task on the game thread did not finish", e);
        }
    }

    @SuppressWarnings("unchecked")
    private static <X extends Throwable> X sneaky(Throwable t) throws X {
        throw (X) t;
    }
}
