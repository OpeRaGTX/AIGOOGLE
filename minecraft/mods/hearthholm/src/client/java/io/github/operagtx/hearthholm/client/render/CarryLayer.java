package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/** Wave VIS7: the load a walking settler carries, held against the chest with both forearms under it. */
public class CarryLayer extends RenderLayer<SettlerRenderState, SettlerModel> {
    public CarryLayer(RenderLayerParent<SettlerRenderState, SettlerModel> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack pose, SubmitNodeCollector collector, int light, SettlerRenderState state, float yRot, float xRot) {
        if (state.carry.isEmpty()) return;
        pose.pushPose();
        getParentModel().body.translateAndRotate(pose);
        float bob = state.walkAnimationSpeed > 0.05f ? (float) Math.abs(Math.sin(state.walkAnimationPos * 0.6662f)) * 0.025f : 0f;
        pose.translate(0.0f, 0.46f - bob, -0.42f);
        pose.rotate(Axis.XP, (float) Math.PI);
        float s = state.carryBlock ? 1.05f : 1.0f;
        pose.scale(s, s, s);
        state.carry.submit(pose, collector, light, OverlayTexture.NO_OVERLAY, state.outlineColor);
        pose.popPose();
    }
}
