package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TamableAnimal;

/**
 * R7 (art by Claude): renderer of the herder's shepherd dog. Works for any {@link Mob}: it sits when it is a
 * {@link TamableAnimal} in its sitting pose, and shows the catch in its mouth while its main hand holds an item.
 * Register with {@code EntityRendererRegistry.register(ModEntities.SHEPHERD_DOG, ShepherdDogRenderer::new)} and
 * {@code ModelLayerRegistry.registerModelLayer(ShepherdDogModel.LAYER, ShepherdDogModel::createLayer)}.
 */
public class ShepherdDogRenderer<T extends Mob> extends MobRenderer<T, ShepherdDogRenderState, ShepherdDogModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/shepherd_dog.png");

    public ShepherdDogRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new ShepherdDogModel(ctx.bakeLayer(ShepherdDogModel.LAYER)), 0.5f);
    }

    @Override
    public ShepherdDogRenderState createRenderState() {
        return new ShepherdDogRenderState();
    }

    @Override
    public void extractRenderState(T e, ShepherdDogRenderState s, float partialTick) {
        super.extractRenderState(e, s, partialTick);
        s.sitting = e instanceof TamableAnimal t && t.isInSittingPose();
        s.carrying = !e.getMainHandItem().isEmpty();
    }

    @Override
    public Identifier getTextureLocation(ShepherdDogRenderState state) {
        return TEXTURE;
    }
}
