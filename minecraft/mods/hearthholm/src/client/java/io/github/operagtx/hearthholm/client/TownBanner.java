package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.HhTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;

/**
 * Wave VIS5: a dark banner slides down under the boss bars when the player walks into a settlement: its name in gold,
 * then the residents and the founder. Shown again for the same town only after a minute away.
 */
public final class TownBanner {
    private static final long SLIDE = 350, HOLD = 3000, AWAY_MS = 60_000;
    private static Component title = Component.empty(), sub = Component.empty();
    private static long shownAt = -1;
    private static String lastTown = "";
    private static long leftAt = 0;
    private static String currentTown = "";

    private TownBanner() {}

    public static void register() {
        HudLayers.attachAfter(net.neoforged.neoforge.client.gui.VanillaGuiLayers.TITLE, Hearthholm.id("town_banner"), (g, tick) -> draw(g));
    }

    /** Called with every mood update: decides whether entering this town deserves the banner. */
    public static void onTown(String townId, Component town, int residents, String founder) {
        long now = Util.getMillis();
        if (townId.isEmpty()) {
            if (!currentTown.isEmpty()) leftAt = now;
            currentTown = "";
            return;
        }
        if (townId.equals(currentTown)) return;
        currentTown = townId;
        if (townId.equals(lastTown) && now - leftAt < AWAY_MS) return;
        lastTown = townId;
        title = town;
        sub = founder.isEmpty()
                ? Component.translatable("gui.hearthholm.banner.residents", residents)
                : Component.translatable("gui.hearthholm.banner.sub", residents, founder);
        shownAt = now;
    }

    public static boolean visible() { return shownAt >= 0 && Util.getMillis() - shownAt < SLIDE * 2 + HOLD; }

    public static void reset() {
        shownAt = -1;
        lastTown = currentTown = "";
    }

    private static void draw(GuiGraphicsExtractor g) {
        if (!visible()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        long t = Util.getMillis() - shownAt;
        float k = t < SLIDE ? t / (float) SLIDE : t > SLIDE + HOLD ? 1f - (t - SLIDE - HOLD) / (float) SLIDE : 1f;
        k = Mth.clamp(k, 0f, 1f);
        k = k * k * (3f - 2f * k);
        int tw = mc.font.width(title) * 2, sw = mc.font.width(sub);
        int w = Math.max(tw, sw) + 40, h = 42;
        int x = (g.guiWidth() - w) / 2;
        int restY = Math.max(34, g.guiHeight() / 6);
        int y = Math.round(Mth.lerp(k, -h - 4, restY));
        HhTheme.panel(g, x, y, w, h);
        // ornament: a gold rule with a diamond under the name
        int cx = g.guiWidth() / 2, ry = y + 27;
        g.fill(x + 14, ry, cx - 5, ry + 1, HhTheme.ACCENT_SOFT);
        g.fill(cx + 5, ry, x + w - 14, ry + 1, HhTheme.ACCENT_SOFT);
        g.fill(cx - 1, ry - 2, cx + 1, ry + 3, HhTheme.ACCENT);
        g.fill(cx - 2, ry - 1, cx + 2, ry + 2, HhTheme.ACCENT);
        g.pose().pushMatrix();
        g.pose().translate(cx - tw / 2f, y + 7);
        g.pose().scale(2f, 2f);
        g.text(mc.font, title, 0, 0, HhTheme.ACCENT, true);
        g.pose().popMatrix();
        g.text(mc.font, sub, cx - sw / 2, y + 31, HhTheme.DIM, false);
    }
}
