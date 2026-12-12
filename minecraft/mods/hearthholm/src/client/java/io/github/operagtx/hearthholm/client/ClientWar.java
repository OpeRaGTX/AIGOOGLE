package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.client.screen.HhTheme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;

/**
 * Wave WAR2: the armies the player cares about (its own campaigns and the ones marching on its towns), sent by the
 * server once a second. Drawn as HUD lines in the top-left corner and as markers on the zone map.
 */
public final class ClientWar {
    public record Army(int x, int z, int tx, int tz, int n, int eta, int state, boolean enemy, String name) {}

    private static List<Army> armies = List.of();

    private ClientWar() {}

    public static void register() {
        HudLayers.attachAfter(net.neoforged.neoforge.client.gui.VanillaGuiLayers.CHAT, Hearthholm.id("war_hud"), (g, tick) -> draw(g));
    }

    public static void accept(CompoundTag tag) {
        List<Army> l = new ArrayList<>();
        for (Tag t : tag.getListOrEmpty("armies")) {
            if (!(t instanceof CompoundTag c)) continue;
            l.add(new Army(c.getIntOr("x", 0), c.getIntOr("z", 0), c.getIntOr("tx", 0), c.getIntOr("tz", 0),
                    c.getIntOr("n", 0), c.getIntOr("eta", 0), c.getIntOr("state", 0), c.getBooleanOr("enemy", false),
                    c.getStringOr("name", "")));
        }
        armies = List.copyOf(l);
    }

    public static List<Army> armies() { return armies; }

    public static void reset() { armies = List.of(); }

    /** One line per army: "⚔ Rival marches on you: 6 · 2:40 · 310 m NE" or "⚑ Campaign on Rival: 6 · 2:40". */
    public static List<Component> lines(double px, double pz) {
        List<Component> out = new ArrayList<>();
        for (Army a : armies) {
            String time = a.eta / 60 + ":" + String.format("%02d", a.eta % 60);
            if (a.enemy) {
                int dist = (int) Math.sqrt((a.x - px) * (a.x - px) + (a.z - pz) * (a.z - pz));
                String key = a.state == 1 ? "gui.hearthholm.war_hud.assault_enemy" : "gui.hearthholm.war_hud.enemy";
                out.add(Component.translatable(key, a.name, a.n, time, dist, Component.translatable(dir(a.x - px, a.z - pz))));
            } else {
                String key = switch (a.state) {
                    case 1 -> "gui.hearthholm.war_hud.assault";
                    case 2 -> "gui.hearthholm.war_hud.return";
                    default -> "gui.hearthholm.war_hud.march";
                };
                out.add(Component.translatable(key, a.name, a.n, time));
            }
        }
        return out;
    }

    /** Compass word for a direction (north is -z). */
    public static String dir(double dx, double dz) {
        double ang = Math.toDegrees(Math.atan2(dx, -dz));
        int i = Math.floorMod((int) Math.round(ang / 45.0), 8);
        return "gui.hearthholm.dir." + new String[]{"n", "ne", "e", "se", "s", "sw", "w", "nw"}[i];
    }

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (armies.isEmpty() || mc.player == null) return;
        List<Component> ls = lines(mc.player.getX(), mc.player.getZ());
        if (mc.getDebugOverlay().showDebugScreen()) return;
        int y = 4;   // top-left corner: boss bars take the centre, effects the right
        for (int i = 0; i < ls.size() && i < 3; i++) {
            Component c = ls.get(i);
            Army a = armies.get(i);
            int w = mc.font.width(c) + 12, x = 4;
            int col = a.enemy ? 0xFFE0564A : HhTheme.ACCENT;
            float pulse = a.enemy ? 0.6f + 0.4f * Mth.sin((float) (System.currentTimeMillis() % 1200L) / 1200f * Mth.TWO_PI) : 1f;
            g.fill(x, y, x + w, y + 13, 0xC0141418);
            g.fill(x, y + 12, x + w, y + 13, (((int) (pulse * 255)) << 24) | (col & 0xFFFFFF));
            g.text(mc.font, c, x + 6, y + 3, col, false);
            y += 15;
        }
    }
}
