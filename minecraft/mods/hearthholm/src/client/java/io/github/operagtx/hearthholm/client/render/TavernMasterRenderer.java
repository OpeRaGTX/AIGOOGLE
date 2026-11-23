package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.entity.master.TavernMasterEntity;
import io.github.operagtx.hearthholm.settlement.Appearance;
import io.github.operagtx.hearthholm.town.TavernMasters;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Renders the Traveling Master using Hearthholm's native layered humanoid skin + profession robes
 * and a golden speech bubble above his head so he stands out warmly in the tavern.
 */
public class TavernMasterRenderer extends HumanoidMobRenderer<TavernMasterEntity, SettlerRenderState, SettlerModel> {
    private final SettlerModel wide;
    private final SettlerModel slim;

    public TavernMasterRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new SettlerModel(ctx.bakeLayer(ModelLayers.PLAYER)), 0.5f);
        this.wide = this.model;
        this.slim = new SettlerModel(ctx.bakeLayer(ModelLayers.PLAYER_SLIM));
    }

    @Override
    public SettlerRenderState createRenderState() {
        return new SettlerRenderState();
    }

    @Override
    public void extractRenderState(TavernMasterEntity entity, SettlerRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        int look = entity.lookBits();
        Appearance ap = Appearance.unpack(look);
        TavernMasters.Archetype arch = TavernMasters.byId(entity.archetypeId());
        state.slim = ap.female();
        state.skirtFlare = ap.female() && ap.outfit() >= 1 && ap.outfit() <= 3 ? 1.3f : 1.0f;
        state.hairVolume = ap.female() && ap.headwear() == 0 ? 1.1f : 1.0f;
        state.texture = SettlerTextures.get(look, arch.outfitProfession());
        state.bubble = entity.hasBubble() ? entity.bubble() : null;
        if (state.bubble != null && state.nameTagAttachment == null) {
            state.nameTagAttachment = entity.getAttachments().getNullable(
                    net.minecraft.world.entity.EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick));
        }
    }

    private void submitBubble(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        List<String> rows = SettlerRenderer.wrap(state.bubble.getString(), 22);
        var at = state.nameTagAttachment;
        pose.pushPose();
        pose.translate(at.x, at.y + 0.34, at.z);
        pose.scale(0.74f, 0.74f, 0.74f);
        for (int i = 0; i < rows.size(); i++) {
            int y = -(rows.size() - 1 - i) * 10;
            collector.submitNameTag(pose, net.minecraft.world.phys.Vec3.ZERO, y,
                    Component.literal(rows.get(i)).withColor(0xFFE8B84A),
                    !state.isDiscrete, state.lightCoords, camera);
        }
        pose.popPose();
    }

    @Override
    public Identifier getTextureLocation(SettlerRenderState state) {
        return state.texture;
    }

    @Override
    public void submit(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        this.model = state.slim ? slim : wide;
        super.submit(state, pose, collector, camera);
        if (state.bubble != null && state.nameTagAttachment != null && state.distanceToCameraSq < 28 * 28 && !state.isInvisible) {
            submitBubble(state, pose, collector, camera);
        }
    }
}
