package io.github.operagtx.hearthholm.client;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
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
        HudElementRegistry.attachElementAfter(VanillaHudElements.HOTBAR, Hearthholm.id("plane_gauges"), (g, tick) -> draw(g));
    }

    private static void draw(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        int w = g.guiWidth(), h = g.guiHeight();
        if (mc.player.getVehicle() instanceof BallistaEntity) {
            Component hint = Component.translatable("hud.hearthholm.ballista");
            g.text(mc.font, hint, (w - mc.font.width(hint)) / 2, h - 62, 0xFFE8DCC4, true);
            return;
        }
        if (!(mc.player.getVehicle() instanceof CropDusterEntity plane) || plane.getControllingPassenger() != mc.player) return;
        int x = w / 2 - 91, y = h - 64;
        float fuel = plane.fuel() / (float) CropDusterEntity.maxFuel();
        g.fill(x, y, x + 182, y + 14, 0xA0101010);
        // fuel gauge
        g.text(mc.font, Component.translatable("hud.hearthholm.plane_fuel"), x + 3, y + 3, 0xFFE8DCC4, false);
        int bx = x + 3 + mc.font.width(Component.translatable("hud.hearthholm.plane_fuel")) + 3;
        g.fill(bx, y + 4, bx + 50, y + 10, 0xFF2A2A2A);
        int fw = Math.round(48 * fuel);
        g.fill(bx + 1, y + 5, bx + 1 + fw, y + 9, fuel > 0.25f ? 0xFF8FD46B : fuel > 0.08f ? 0xFFE8B84A : 0xFFE36B5B);
        // speed and height
        int bps = Math.round((float) plane.getDeltaMovement().horizontalDistance() * 20);
        int alt = height(plane);
        String sp = Component.translatable("hud.hearthholm.plane_speed", bps).getString();
        String al = Component.translatable("hud.hearthholm.plane_alt", alt).getString();
        g.text(mc.font, sp, bx + 56, y + 3, 0xFFE8DCC4, false);
        g.text(mc.font, al, x + 179 - mc.font.width(al), y + 3, 0xFFE8DCC4, false);
        Component thr = Component.translatable("hud.hearthholm.plane_throttle", Math.round(plane.throttle * 100));
        g.text(mc.font, thr, x + 179 - mc.font.width(thr), y - 11, 0xFFE8DCC4, true);
        if (plane.fuel() <= 0) {
            Component warn = Component.translatable("hud.hearthholm.plane_empty");
            g.text(mc.font, warn, (w - mc.font.width(warn)) / 2, y - 22, 0xFFE36B5B, true);
        } else if (!plane.onGround() && plane.speed < CropDusterEntity.TAKEOFF_SPEED) {
            Component warn = Component.translatable("hud.hearthholm.plane_stall");
            g.text(mc.font, warn, (w - mc.font.width(warn)) / 2, y - 22, 0xFFE8B84A, true);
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
