package io.github.operagtx.hearthholm.test;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.operagtx.hearthholm.client.screen.ChronicleScreen;
import io.github.operagtx.hearthholm.test.harness.ClientGameTestContext;
import io.github.operagtx.hearthholm.test.harness.TestSingleplayerContext;

import static io.github.operagtx.hearthholm.test.HearthholmClientTest.*;

/** CHR: the chronicle reacts to a real mouse and keyboard - arrows, bookmarks, wheel, arrow keys. */
public final class WaveCHRClickTest {
    private WaveCHRClickTest() {}

    private static int spread(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.gui.screen() instanceof ChronicleScreen cs ? cs.spread() : -1);
    }

    /** Clicks at a GUI point. */
    private static void click(ClientGameTestContext ctx, double gx, double gy) {
        double sc = ctx.computeOnClient(mc -> mc.getWindow().getGuiScale());
        var in = ctx.getInput();
        in.setCursorPos(gx * sc, gy * sc);
        ctx.waitTicks(3);
        in.pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
        ctx.waitTicks(3);
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError("CHRCLICK FAIL " + what);
        log("CHRCLICK ok " + what);
    }

    public static void run(ClientGameTestContext ctx, TestSingleplayerContext sp) {
        ctx.runOnClient(mc -> ChronicleScreen.openSpread(0));
        ctx.waitForScreen(ChronicleScreen.class);
        ctx.waitTicks(10);
        int[] b = ctx.computeOnClient(mc -> ((ChronicleScreen) mc.gui.screen()).bounds());
        int bx = b[0] + 8, by = b[1], bw = b[2], bh = b[3];
        log("CHRCLICK bounds " + java.util.Arrays.toString(b) + " spreads=" + ChronicleScreen.spreads());
        check(spread(ctx) == 0, "opens on the path");
        click(ctx, bx + bw - 32 + 9, by + bh - 24 + 6);
        check(spread(ctx) == 1, "right arrow turns the page (" + spread(ctx) + ")");
        click(ctx, bx + 14 + 9, by + bh - 24 + 6);
        check(spread(ctx) == 0, "left arrow turns back (" + spread(ctx) + ")");
        click(ctx, bx - 12, by + 10 + 3 * 18 + 8);
        int ch2 = ChronicleScreen.chapterSpread(2);
        check(spread(ctx) == ch2, "bookmark opens chapter 3 (" + spread(ctx) + " vs " + ch2 + ")");
        ctx.getInput().pressKey(InputConstants.KEY_RIGHT);
        ctx.waitTicks(3);
        check(spread(ctx) == ch2 + 1, "arrow key turns the page (" + spread(ctx) + ")");
        ctx.runOnClient(mc -> mc.mouseHandler.onScroll(mc.getWindow().handle(), 0, 1));
        ctx.waitTicks(3);
        check(spread(ctx) == ch2, "wheel turns back (" + spread(ctx) + ")");
        ctx.runOnClient(mc -> mc.gui.setScreen(null));
    }
}
