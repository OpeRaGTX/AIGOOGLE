package io.github.operagtx.hearthholm.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import net.minecraft.util.context.ContextKey;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * W1: whoever sits in a crop duster banks and pitches with it. The plane's hull turns about its pivot (0.75 above the
 * ground at the plane's origin, see CropDusterModel); the rider's model gets the same rotation about the same point, so
 * pilot and passenger stay in their cockpits through a turn or a dive.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class PlaneRiderTiltMixin {
    /** pitch, roll (degrees), pivot height above the rider's feet, pivot distance ahead of the rider. */
    @Unique
    private static final ContextKey<float[]> HEARTHHOLM_PLANE_TILT = new ContextKey<>(net.minecraft.resources.Identifier.fromNamespaceAndPath("hearthholm", "plane_tilt"));
    @Unique
    private static final float HEARTHHOLM_PIVOT = 0.75f;

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;F)V",
            at = @At("TAIL"))
    private void hearthholm$planeTilt(LivingEntity entity, LivingEntityRenderState state, float partialTicks, CallbackInfo ci) {
        if (!(entity.getVehicle() instanceof CropDusterEntity plane)) {
            state.setRenderData(HEARTHHOLM_PLANE_TILT, null);
            return;
        }
        float pitch = plane.getXRot(partialTicks);
        float roll = Mth.lerp(partialTicks, plane.rollO, plane.roll);
        if (Math.abs(pitch) < 0.01f && Math.abs(roll) < 0.01f) {
            state.setRenderData(HEARTHHOLM_PLANE_TILT, null);
            return;
        }
        Vec3 d = entity.getPosition(partialTicks).subtract(plane.getPosition(partialTicks));
        float yaw = plane.getYRot(partialTicks) * Mth.DEG_TO_RAD;
        double ahead = d.x * -Mth.sin(yaw) + d.z * Mth.cos(yaw);   // rider's distance ahead of the plane's origin
        state.setRenderData(HEARTHHOLM_PLANE_TILT, new float[]{pitch, roll, HEARTHHOLM_PIVOT - (float) d.y, (float) -ahead});
    }

    @Inject(method = "setupRotations", at = @At("TAIL"))
    private void hearthholm$applyPlaneTilt(LivingEntityRenderState state, PoseStack poseStack, float bodyRot, float entityScale, CallbackInfo ci) {
        float[] t = state.getRenderData(HEARTHHOLM_PLANE_TILT);
        if (t == null) return;
        // in the model's flipped frame (as the plane's own model part): forward is -z, up is -y
        poseStack.scale(-1f, -1f, 1f);
        poseStack.translate(0f, -t[2], -t[3]);
        poseStack.rotate(new Quaternionf().rotationZYX(t[1] * Mth.DEG_TO_RAD, 0f, t[0] * Mth.DEG_TO_RAD));
        poseStack.translate(0f, t[2], t[3]);
        poseStack.scale(-1f, -1f, 1f);
    }
}
