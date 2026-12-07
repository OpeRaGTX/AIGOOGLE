package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.vehicle.BallistaEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;

/** W1: renders the ballista; the stock follows the aim pitch, the string the reload. */
public class BallistaRenderer extends MobRenderer<BallistaEntity, BallistaRenderState, BallistaModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/ballista.png");

    public BallistaRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new BallistaModel(ctx.bakeLayer(BallistaModel.LAYER)), 0.8f);
    }

    @Override
    public BallistaRenderState createRenderState() {
        return new BallistaRenderState();
    }

    @Override
    public void extractRenderState(BallistaEntity e, BallistaRenderState s, float partialTick) {
        super.extractRenderState(e, s, partialTick);
        s.drawn = Mth.lerp(partialTick, e.drawnO, e.drawn);
    }

    @Override
    public Identifier getTextureLocation(BallistaRenderState state) {
        return TEXTURE;
    }

    @Override
    protected boolean shouldShowName(BallistaEntity entity, double distanceToCameraSq) {
        return entity.hasCustomName() && super.shouldShowName(entity, distanceToCameraSq);
    }
}
