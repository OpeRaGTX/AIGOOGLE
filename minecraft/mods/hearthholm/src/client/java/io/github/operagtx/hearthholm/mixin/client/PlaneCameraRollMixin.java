package io.github.operagtx.hearthholm.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** W1: in the crop duster's cockpit (first person) the horizon tilts with the plane's bank, hands and all. */
@Mixin(GameRenderer.class)
public abstract class PlaneCameraRollMixin {
    @Inject(method = "bobHurt", at = @At("HEAD"))
    private void hearthholm$bank(CameraRenderState cameraState, PoseStack poseStack, CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.options.getCameraType().isFirstPerson() || !(mc.player.getVehicle() instanceof CropDusterEntity plane)) return;
        float pt = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        float roll = Mth.lerp(pt, plane.rollO, plane.roll);
        if (roll != 0f) poseStack.rotateDegrees(Axis.ZP, -roll);
    }
}
