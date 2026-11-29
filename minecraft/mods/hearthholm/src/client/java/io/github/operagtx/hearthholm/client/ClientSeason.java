package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.client.screen.HhScreen;
import io.github.operagtx.hearthholm.core.Balance;
import io.github.operagtx.hearthholm.network.Payloads;
import io.github.operagtx.hearthholm.world.Seasons;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

/**
 * Wave N7: client-side season state synced from the server, compact top-left HUD widget,
 * and gentle winter snowflake particles in the Overworld under open sky.
 */
public final class ClientSeason {
    private static boolean synced;
    private static int seasonOrd;
    private static int dayOfSeason = 1;
    private static int year = 1;
    private static int lengthDays = 7;
    private static boolean enabled = true;
    private static boolean hudVisible = true;
    private static int tickCounter;

    private ClientSeason() {}

    public static void update(Payloads.SeasonSync p) {
        synced = true;
        seasonOrd = Math.floorMod(p.season(), Seasons.Season.values().length);
        dayOfSeason = Math.max(1, p.dayOfSeason());
        year = Math.max(1, p.year());
        lengthDays = Math.max(1, p.lengthDays());
        enabled = p.enabled();
    }

    public static void reset() {
        synced = false;
        seasonOrd = 0;
        dayOfSeason = 1;
        year = 1;
        lengthDays = 7;
        enabled = true;
        tickCounter = 0;
    }

    public static boolean synced() { return synced; }
    public static Seasons.Season season() { return Seasons.Season.byOrdinal(seasonOrd); }
    public static int dayOfSeason() { return dayOfSeason; }
    public static int year() { return year; }
    public static int lengthDays() { return lengthDays; }
    public static boolean enabled() { return enabled; }
    public static boolean hudVisible() { return hudVisible; }
    public static void setHudVisible(boolean v) { hudVisible = v; }

    private static String iconFor(Seasons.Season s) {
        return switch (s) {
            case SPRING -> "✿";
            case SUMMER -> "☀";
            case AUTUMN -> "❀";
            case WINTER -> "❄";
        };
    }

    public static void renderHud(GuiGraphicsExtractor g, DeltaTracker delta) {
        if (!synced || !enabled || !hudVisible || Balance.SEASON_HUD_ENABLED == 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.gui == null || mc.gui.hud.isHidden() || mc.level == null || mc.font == null) return;
        if (!mc.level.dimension().equals(Level.OVERWORLD)) return;

        Seasons.Season s = season();
        String icon = iconFor(s);
        Component text = Component.translatable("gui.hearthholm.season_hud", s.label(), dayOfSeason, lengthDays);
        int iconW = mc.font.width(icon + " ");
        int textW = mc.font.width(text);
        int w = iconW + textW + 10;
        int h = 15;
        int x = 6;
        int y = 6;

        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, HhScreen.TRIM);
        g.fill(x, y, x + w, y + h, HhScreen.BG);
        g.text(mc.font, icon, x + 5, y + 4, s.color(), false);
        g.text(mc.font, text, x + 5 + iconW, y + 4, HhScreen.TEXT, false);
    }

    public static void tickClient(Minecraft mc) {
        if (!synced || !enabled || Balance.SEASON_SNOW_PARTICLES == 0) return;
        if (season() != Seasons.Season.WINTER) return;
        if (mc.isPaused() || mc.level == null || mc.player == null) return;
        if (!mc.level.dimension().equals(Level.OVERWORLD)) return;
        if (++tickCounter % 2 != 0) return;

        RandomSource r = mc.level.getRandom();
        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();
        for (int i = 0; i < 6; i++) {
            double x = px + (r.nextDouble() - 0.5) * 14.0;
            double y = py + 0.5 + r.nextDouble() * 5.0;
            double z = pz + (r.nextDouble() - 0.5) * 14.0;
            BlockPos bp = BlockPos.containing(x, y, z);
            if (mc.level.canSeeSky(bp)) {
                mc.level.addParticle(ParticleTypes.SNOWFLAKE, x, y, z, 0.0, -0.025, 0.0);
            }
        }
    }
}
