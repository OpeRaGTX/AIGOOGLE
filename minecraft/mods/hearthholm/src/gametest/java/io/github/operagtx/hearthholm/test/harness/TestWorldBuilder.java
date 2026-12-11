package io.github.operagtx.hearthholm.test.harness;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.BackupConfirmScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.nio.file.Path;
import java.util.function.Consumer;

/** Creates a fresh singleplayer world through the real Create World screen (flat, seed 1, no structures, frozen time and weather, no mob spawns). */
public final class TestWorldBuilder {
    private final ClientGameTestContext ctx;
    private boolean consistent = true;
    private Consumer<WorldCreationUiState> adjust = s -> {};

    TestWorldBuilder(ClientGameTestContext ctx) { this.ctx = ctx; }

    public TestWorldBuilder setUseConsistentSettings(boolean v) { consistent = v; return this; }
    public TestWorldBuilder adjustSettings(Consumer<WorldCreationUiState> a) { adjust = a; return this; }

    public TestSingleplayerContext create() {
        Path save = ctx.computeOnClient(mc -> {
            Screen old = mc.gui.screen();
            CreateWorldScreen.openFresh(mc, () -> mc.gui.setScreen(old));
            if (!(mc.gui.screen() instanceof CreateWorldScreen cws)) throw new AssertionError("CreateWorldScreen did not open");
            WorldCreationUiState ui = cws.getUiState();
            if (consistent) {
                Holder<WorldPreset> flat = ui.getSettings().worldgenLoadContext().lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT);
                ui.setWorldType(new WorldCreationUiState.WorldTypeEntry(flat));
                ui.setSeed("1");
                ui.setGenerateStructures(false);
                ui.getGameRules().set(GameRules.ADVANCE_TIME, false, null);
                ui.getGameRules().set(GameRules.ADVANCE_WEATHER, false, null);
                ui.getGameRules().set(GameRules.SPAWN_MOBS, false, null);
                ui.getGameRules().set(GameRules.RESPAWN_RADIUS, 0, null);
            }
            adjust.accept(ui);
            return mc.getLevelSource().getBaseDir().resolve(ui.getTargetFolder());
        });
        ctx.clickScreenButton("selectWorld.create");
        for (int i = 0; i < 1200; i++) {
            if (ctx.computeOnClient(mc -> mc.gui.screen() instanceof ConfirmScreen && !(mc.gui.screen() instanceof BackupConfirmScreen))) ctx.tryClickScreenButton("gui.yes");
            if (ctx.computeOnClient(mc -> mc.gui.screen() instanceof BackupConfirmScreen)) ctx.tryClickScreenButton("selectWorld.backupJoinSkipButton");
            if (ctx.computeOnClient(mc -> mc.level != null && mc.getSingleplayerServer() != null && !(mc.gui.screen() instanceof LevelLoadingScreen))) break;
            ctx.waitTick();
        }
        if (!ctx.computeOnClient(mc -> mc.level != null)) throw new AssertionError("Timeout loading world");
        var server = ctx.computeOnClient(Minecraft::getSingleplayerServer);
        ServerGate.PERMITS.set(0);
        ServerGate.gated = true;
        return new TestSingleplayerContext(ctx, save, server);
    }
}
