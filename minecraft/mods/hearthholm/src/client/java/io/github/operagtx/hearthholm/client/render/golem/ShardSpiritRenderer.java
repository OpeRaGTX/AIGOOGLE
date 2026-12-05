package io.github.operagtx.hearthholm.client.render.golem;

import io.github.operagtx.hearthholm.Hearthholm;
import io.github.operagtx.hearthholm.entity.golem.ShardSpiritEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;

/** G1: the shard spirit, always fully lit. */
public class ShardSpiritRenderer extends MobRenderer<ShardSpiritEntity, LivingEntityRenderState, ShardSpiritModel> {
    private static final Identifier TEXTURE = Hearthholm.id("textures/entity/shard_spirit.png");

    public ShardSpiritRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new ShardSpiritModel(ctx.bakeLayer(ShardSpiritModel.LAYER)), 0.15f);
    }

    @Override public LivingEntityRenderState createRenderState() { return new LivingEntityRenderState(); }
    @Override public Identifier getTextureLocation(LivingEntityRenderState state) { return TEXTURE; }
    @Override protected int getBlockLightLevel(ShardSpiritEntity entity, BlockPos pos) { return 15; }
}
