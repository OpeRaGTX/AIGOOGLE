package io.github.operagtx.hearthholm.test;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Shared helpers of the wave tests (language switch, window size). New waves reuse these instead of copying them (J1/I2 keep their private copies). */
final class TestKit {
    private TestKit() {}

    /** Switches the client language and reloads resources; GUI checks and screenshots in RU/EN use this. */
    static void setLang(ClientGameTestContext ctx, String code) {
        ctx.runOnClient(mc -> {
            mc.options.languageCode = code;
            mc.getLanguageManager().setSelected(code);
        });
        var fut = ctx.computeOnClient(mc -> mc.reloadResourcePacks());
        ctx.waitFor(mc -> fut.isDone(), 2400);
        ctx.waitTicks(120);
    }

    /** The test window at GUI scale 2 (the layout the UI was designed for). */
    static void setWindow(ClientGameTestContext ctx, int w, int h) {
        ctx.getInput().resizeWindow(w, h);
        ctx.runOnClient(mc -> mc.options.guiScale().set(2));
        ctx.waitTicks(8);
    }

    /** Clicks the first button on the active screen whose translation key equals {@code key} (supports formatted args). */
    static void clickButtonKey(ClientGameTestContext ctx, String key) {
        ctx.runOnClient(mc -> {
            if (mc.gui.screen() == null) throw new AssertionError("No screen open when clicking key " + key);
            for (var c : mc.gui.screen().children()) {
                if (c instanceof net.minecraft.client.gui.components.Button b
                        && b.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                        && tc.getKey().equals(key)) {
                    b.onPress(new net.minecraft.client.input.MouseButtonInfo(1, 0));
                    return;
                }
            }
            throw new AssertionError("Could not find button key '" + key + "' in screen '" + mc.gui.screen().getClass().getName() + "'");
        });
    }
}
