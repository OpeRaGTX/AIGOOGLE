package io.github.operagtx.hearthholm.test.harness;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.sdl.SDLKeyboard;

import java.util.function.Function;

/** Simulated input, fed to the real keyboard / mouse handlers on the client thread. */
public final class TestInput {
    private static final int PRESS = 1, RELEASE = 0;
    private final ClientGameTestContext ctx;

    TestInput(ClientGameTestContext ctx) { this.ctx = ctx; }

    public void holdKey(KeyMapping m) { holdKey(m.getKey()); }
    public void holdKey(Function<Options, KeyMapping> m) { holdKey(ctx.<KeyMapping, RuntimeException>computeOnClient(mc -> m.apply(mc.options))); }
    public void holdKey(InputConstants.Key key) { send(key, PRESS); }
    public void holdKey(int keyCode) { holdKey(InputConstants.Type.KEYBOARD.getOrCreate(keyCode)); }
    public void holdMouse(int button) { holdKey(InputConstants.Type.MOUSE.getOrCreate(button)); }
    public void holdShift() { holdKey(InputConstants.KEY_LSHIFT); }
    public void holdControl() { holdKey(InputConstants.KEY_LCONTROL); }
    public void holdAlt() { holdKey(InputConstants.KEY_LALT); }

    public void releaseKey(KeyMapping m) { releaseKey(m.getKey()); }
    public void releaseKey(Function<Options, KeyMapping> m) { releaseKey(ctx.<KeyMapping, RuntimeException>computeOnClient(mc -> m.apply(mc.options))); }
    public void releaseKey(InputConstants.Key key) { send(key, RELEASE); }
    public void releaseKey(int keyCode) { releaseKey(InputConstants.Type.KEYBOARD.getOrCreate(keyCode)); }
    public void releaseMouse(int button) { releaseKey(InputConstants.Type.MOUSE.getOrCreate(button)); }
    public void releaseShift() { releaseKey(InputConstants.KEY_LSHIFT); }
    public void releaseControl() { releaseKey(InputConstants.KEY_LCONTROL); }
    public void releaseAlt() { releaseKey(InputConstants.KEY_LALT); }

    public void pressKey(KeyMapping m) { pressKey(m.getKey()); }
    public void pressKey(Function<Options, KeyMapping> m) { pressKey(ctx.<KeyMapping, RuntimeException>computeOnClient(mc -> m.apply(mc.options))); }
    public void pressKey(InputConstants.Key key) { holdKey(key); releaseKey(key); ctx.waitTick(); }
    public void pressKey(int keyCode) { pressKey(InputConstants.Type.KEYBOARD.getOrCreate(keyCode)); }
    public void pressMouse(int button) { pressKey(InputConstants.Type.MOUSE.getOrCreate(button)); }

    public void holdKeyFor(Function<Options, KeyMapping> m, int ticks) { holdKey(m); ctx.waitTicks(ticks); releaseKey(m); }
    public void holdKeyFor(KeyMapping m, int ticks) { holdKey(m); ctx.waitTicks(ticks); releaseKey(m); }
    public void holdKeyFor(int keyCode, int ticks) { holdKey(keyCode); ctx.waitTicks(ticks); releaseKey(keyCode); }

    private static final java.util.Set<Integer> KEYS_DOWN = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** What {@code InputConstants.isKeyDown} answers in tests: only keys held through this class. */
    public static boolean isKeyDown(int keyCode) {
        return KEYS_DOWN.contains(keyCode);
    }

    private void send(InputConstants.Key key, int action) {
        if (key.getType() == InputConstants.Type.KEYBOARD) {
            if (action == PRESS) KEYS_DOWN.add(key.getValue());
            else if (action == RELEASE) KEYS_DOWN.remove(key.getValue());
        }
        ctx.runOnClient(mc -> {
            long handle = mc.getWindow().handle();
            switch (key.getType()) {
                case KEYBOARD -> mc.keyboardHandler.keyPress(handle, action,
                        new KeyEvent(key.getValue(), SDLKeyboard.SDL_GetKeyFromScancode(key.getValue(), (short) 0, false), 0));
                case MOUSE -> mc.mouseHandler.onButton(handle, new MouseButtonInfo(key.getValue(), 0), action);
            }
        });
    }

    public void lookAt(float yaw, float pitch) {
        ctx.runOnClient(mc -> {
            if (mc.player == null) return;
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        });
    }

    public void lookAt(BlockPos pos) {
        ctx.runOnClient(mc -> {
            if (mc.player == null) return;
            Vec3 d = Vec3.atCenterOf(pos).subtract(mc.player.getEyePosition());
            double h = Math.sqrt(d.x * d.x + d.z * d.z);
            mc.player.setYRot((float) (Mth.atan2(d.z, d.x) * Mth.RAD_TO_DEG) - 90f);
            mc.player.setXRot((float) -(Mth.atan2(d.y, h) * Mth.RAD_TO_DEG));
        });
    }

    public void typeChars(String chars) {
        ctx.runOnClient(mc -> chars.codePoints().forEach(cp -> {
            if (mc.gui.screen() != null) mc.gui.screen().charTyped(new net.minecraft.client.input.CharacterEvent(cp));
        }));
    }

    public void setCursorPos(double x, double y) {
        ctx.runOnClient(mc -> mc.mouseHandler.onMove(mc.getWindow().handle(), x, y, x - mc.mouseHandler.xpos(), y - mc.mouseHandler.ypos()));
    }

    public void moveCursor(double dx, double dy) {
        ctx.runOnClient(mc -> {
            double x = mc.mouseHandler.xpos() + dx, y = mc.mouseHandler.ypos() + dy;
            mc.mouseHandler.onMove(mc.getWindow().handle(), x, y, dx, dy);
        });
    }

    public void resizeWindow(int width, int height) {
        ctx.runOnClient(mc -> mc.getWindow().setWindowed(width, height));
        for (int i = 0; i < 40 && !ctx.computeOnClient(mc -> mc.getWindow().getWidth() == width && mc.getWindow().getHeight() == height); i++) {
            ctx.waitTick();
        }
    }
}
