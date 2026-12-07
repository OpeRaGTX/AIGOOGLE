package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/** W1: renders the crop duster with its pitch, bank and spinning propeller. */
public class CropDusterRenderer extends MobRenderer<CropDusterEntity, CropDusterRenderState, CropDusterModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/crop_duster.png");

    public CropDusterRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new CropDusterModel(ctx.bakeLayer(CropDusterModel.LAYER)), 2.4f);
    }

    /** The model is drawn at one and a half times its pixel size: two grown-ups fit in the cockpits. */
    @Override
    protected void scale(CropDusterRenderState state, com.mojang.blaze3d.vertex.PoseStack poseStack) {
        poseStack.scale(CropDusterModel.SCALE, CropDusterModel.SCALE, CropDusterModel.SCALE);
    }

    @Override
    public CropDusterRenderState createRenderState() {
        return new CropDusterRenderState();
    }

    @Override
    public void extractRenderState(CropDusterEntity e, CropDusterRenderState s, float partialTick) {
        super.extractRenderState(e, s, partialTick);
        s.pitch = e.getXRot(partialTick);
        s.roll = Mth.lerp(partialTick, e.rollO, e.roll);
        s.propeller = Mth.lerp(partialTick, e.propellerO, e.propeller);
    }

    @Override
    public Identifier getTextureLocation(CropDusterRenderState state) {
        return TEXTURE;
    }

    @Override
    protected boolean shouldShowName(CropDusterEntity entity, double distanceToCameraSq) {
        return entity.hasCustomName() && super.shouldShowName(entity, distanceToCameraSq);
    }
}
