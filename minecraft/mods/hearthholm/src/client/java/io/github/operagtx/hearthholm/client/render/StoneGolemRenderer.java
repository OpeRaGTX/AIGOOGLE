package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.golem.StoneGolemEntity;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/** R6: the stone golem with glowing eyes and rune core (dark while it lies crumbled). */
public class StoneGolemRenderer extends MobRenderer<StoneGolemEntity, StoneGolemRenderState, StoneGolemModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/stone_golem.png");
    private static final RenderType EYES = RenderTypes.eyes(Hearthholm.id("textures/entity/stone_golem_eyes.png"));

    public StoneGolemRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new StoneGolemModel(ctx.bakeLayer(StoneGolemModel.LAYER)), 0.6f);
        addLayer(new EyesLayer<>(this) {
            @Override
            public RenderType renderType() {
                return EYES;
            }

            @Override
            public void submit(PoseStack pose, SubmitNodeCollector out, int light, StoneGolemRenderState state, float yRot, float xRot) {
                if (!state.dormant) super.submit(pose, out, light, state, yRot, xRot);
            }
        });
    }

    @Override
    public StoneGolemRenderState createRenderState() {
        return new StoneGolemRenderState();
    }

    @Override
    public void extractRenderState(StoneGolemEntity e, StoneGolemRenderState s, float partialTick) {
        super.extractRenderState(e, s, partialTick);
        s.dormant = e.isDormant();
        s.load = e.load();
        s.attackTicksRemaining = e.attackAnim() > 0 ? e.attackAnim() - partialTick : 0;
    }

    @Override
    public Identifier getTextureLocation(StoneGolemRenderState state) {
        return TEXTURE;
    }
}
