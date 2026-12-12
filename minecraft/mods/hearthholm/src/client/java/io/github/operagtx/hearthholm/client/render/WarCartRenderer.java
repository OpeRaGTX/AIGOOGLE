package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.vehicle.WarCartEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.resources.Identifier;

/** WAR3: renders the war cart with its mule. */
public class WarCartRenderer extends MobRenderer<WarCartEntity, LivingEntityRenderState, WarCartModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/war_cart.png");

    public WarCartRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new WarCartModel(ctx.bakeLayer(WarCartModel.LAYER)), 0.9f);
    }

    @Override
    public LivingEntityRenderState createRenderState() {
        return new LivingEntityRenderState();
    }

    @Override
    public Identifier getTextureLocation(LivingEntityRenderState state) {
        return TEXTURE;
    }

    @Override
    protected boolean shouldShowName(WarCartEntity entity, double distanceToCameraSq) {
        return entity.hasCustomName() && super.shouldShowName(entity, distanceToCameraSq);
    }
}
