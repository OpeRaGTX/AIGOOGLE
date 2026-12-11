package io.github.operagtx.hearthholm.test.harness;

import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;

/** An open singleplayer world: its server, the connection, the save folder. Closing saves and returns to the title screen. */
public final class TestSingleplayerContext implements AutoCloseable {
    private final ClientGameTestContext ctx;
    private final Path save;
    private final TestServerContext server;
    private final TestServerConnection connection;

    TestSingleplayerContext(ClientGameTestContext ctx, Path save, MinecraftServer server) {
        this.ctx = ctx;
        this.save = save;
        this.server = new TestServerContext(ctx, server);
        this.connection = new TestServerConnection(ctx, server);
    }

    public TestServerContext getServer() { return server; }
    public TestServerConnection getConnection() { return connection; }
    public Path getWorldSaveDirectory() { return save; }

    @Override
    public void close() {
        ServerGate.reset();
        ctx.runOnClient(mc -> {
            if (mc.level == null) throw new IllegalStateException("Exited the world before closing singleplayer context");
            mc.level.disconnect(Component.translatable("menu.savingLevel"));
            mc.disconnect(new GenericMessageScreen(Component.translatable("menu.savingLevel")), false);
        });
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.waitTicks(2);
        ctx.setScreen(TitleScreen::new);
    }
}
