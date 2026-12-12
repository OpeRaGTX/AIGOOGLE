package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/**
 * W1: the crop duster's gauges above the hotbar while piloting - fuel, speed (blocks per second), height above the
 * ground, the throttle lever and a stall warning; and a one-line hint while sitting at a ballista.
 */
public final class PlaneHud {
    private PlaneHud() {}

    public static void register() {
        HudLayers.attachAfter(net.neoforged.neoforge.client.gui.VanillaGuiLayers.HOTBAR, Hearthholm.id("plane_gauges"), (g, tick) -> draw(g));
    }

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int w = g.guiWidth(), h = g.guiHeight();
        if (mc.player.getVehicle() instanceof BallistaEntity) {
            Component hint = Component.translatable("hud.hearthholm.ballista");
            int tw = mc.font.width(hint);
            io.github.operagtx.hearthholm.client.screen.HhTheme.panel(g, (w - tw) / 2 - 6, h - 66, tw + 12, 14);
            g.text(mc.font, hint, (w - tw) / 2, h - 63, io.github.operagtx.hearthholm.client.screen.HhTheme.TEXT, false);
            return;
        }
        if (!(mc.player.getVehicle() instanceof CropDusterEntity plane) || plane.getControllingPassenger() != mc.player) return;
        // VIS3: the gauges sit on a dark theme panel; fuel is a segmented bar that turns amber, then red
        int x = w / 2 - 91, y = h - 66;
        float fuel = plane.fuel() / (float) CropDusterEntity.maxFuel();
        io.github.operagtx.hearthholm.client.screen.HhTheme.panel(g, x, y, 182, 16);
        Component fuelLabel = Component.translatable("hud.hearthholm.plane_fuel");
        g.text(mc.font, fuelLabel, x + 4, y + 4, io.github.operagtx.hearthholm.client.screen.HhTheme.DIM, false);
        int bx = x + 4 + mc.font.width(fuelLabel) + 4;
        int col = fuel > 0.25f ? io.github.operagtx.hearthholm.client.screen.HhTheme.GOOD : fuel > 0.08f ? io.github.operagtx.hearthholm.client.screen.HhTheme.WARN : io.github.operagtx.hearthholm.client.screen.HhTheme.BAD;
        io.github.operagtx.hearthholm.client.screen.HhTheme.bar(g, bx, y + 4, 52, 8, fuel, col);
        for (int i = 1; i < 5; i++) g.fill(bx + i * 52 / 5, y + 5, bx + i * 52 / 5 + 1, y + 11, 0x80000000);
        int bps = Math.round((float) plane.getDeltaMovement().horizontalDistance() * 20);
        int alt = height(plane);
        String sp = Component.translatable("hud.hearthholm.plane_speed", bps).getString();
        String al = Component.translatable("hud.hearthholm.plane_alt", alt).getString();
        g.text(mc.font, sp, bx + 58, y + 4, io.github.operagtx.hearthholm.client.screen.HhTheme.TEXT, false);
        g.text(mc.font, al, x + 178 - mc.font.width(al), y + 4, io.github.operagtx.hearthholm.client.screen.HhTheme.TEXT, false);
        Component thr = Component.translatable("hud.hearthholm.plane_throttle", Math.round(plane.throttle * 100));
        int thw = mc.font.width(thr);
        io.github.operagtx.hearthholm.client.screen.HhTheme.panel(g, x + 178 - thw - 4, y - 16, thw + 8, 12);
        g.text(mc.font, thr, x + 178 - thw, y - 14, io.github.operagtx.hearthholm.client.screen.HhTheme.ACCENT, false);
        Component warn = plane.fuel() <= 0 ? Component.translatable("hud.hearthholm.plane_empty")
                : !plane.onGround() && plane.speed < CropDusterEntity.TAKEOFF_SPEED ? Component.translatable("hud.hearthholm.plane_stall") : null;
        if (warn != null) {
            int ww = mc.font.width(warn);
            boolean blink = (mc.player.tickCount / 10) % 2 == 0;
            io.github.operagtx.hearthholm.client.screen.HhTheme.panel(g, (w - ww) / 2 - 6, y - 32, ww + 12, 13);
            g.text(mc.font, warn, (w - ww) / 2, y - 29, plane.fuel() <= 0 ? io.github.operagtx.hearthholm.client.screen.HhTheme.BAD
                    : blink ? io.github.operagtx.hearthholm.client.screen.HhTheme.WARN : 0xFFFFE6A8, false);
        }
    }

    /** Blocks between the plane and the first solid block below it (up to 256). */
    private static int height(CropDusterEntity plane) {
        var level = plane.level();
        var pos = plane.blockPosition().mutable();
        int start = pos.getY();
        for (int i = 0; i < 256 && pos.getY() > level.getMinY(); i++) {
            pos.move(0, -1, 0);
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty() || !level.getFluidState(pos).isEmpty()) return start - pos.getY() - 1;
        }
        return 256;
    }
}
