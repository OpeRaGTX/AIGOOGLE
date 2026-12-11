package io.github.operagtx.hearthholm.test.harness;

import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** The client's view of the world: waits for chunks to arrive and render. */
public final class TestServerConnection {
    public static final int DEFAULT_CHUNK_LOAD_TIMEOUT = SharedConstants.TICKS_PER_MINUTE;
    private final ClientGameTestContext ctx;
    private final MinecraftServer server;

    TestServerConnection(ClientGameTestContext ctx, MinecraftServer server) {
        this.ctx = ctx;
        this.server = server;
    }

    public int waitForChunksDownload() { return waitForChunksDownload(DEFAULT_CHUNK_LOAD_TIMEOUT); }
    public int waitForChunksDownload(int timeout) { return ctx.waitFor(TestServerConnection::chunksLoaded, timeout); }
    public int waitForChunksRender() { return waitForChunksRender(true, DEFAULT_CHUNK_LOAD_TIMEOUT); }
    public int waitForChunksRender(int timeout) { return waitForChunksRender(true, timeout); }
    public int waitForChunksRender(boolean download) { return waitForChunksRender(download, DEFAULT_CHUNK_LOAD_TIMEOUT); }

    public int waitForChunksRender(boolean download, int timeout) {
        return ctx.waitFor(mc -> (!download || chunksLoaded(mc)) && mc.levelRenderer.hasRenderedAllSections(), timeout);
    }

    private static boolean chunksLoaded(Minecraft mc) {
        ClientLevel level = mc.level;
        if (level == null || mc.player == null) return false;
        int r = mc.options.getEffectiveRenderDistance();
        ChunkPos c = mc.player.chunkPosition();
        for (int dz = -r; dz <= r; dz++)
            for (int dx = -r; dx <= r; dx++)
                if (level.getChunk(c.x() + dx, c.z() + dz, ChunkStatus.FULL, false) == null) return false;
        return true;
    }

    public LocalPlayer getClientPlayer() { return ctx.computeOnClient(mc -> mc.player); }
    public ClientLevel getClientLevel() { return ctx.computeOnClient(mc -> mc.level); }
    public ServerPlayer getServerPlayer() { return server.getPlayerList().getPlayers().getFirst(); }
    public ServerLevel getServerLevel() { return server.overworld(); }
}
