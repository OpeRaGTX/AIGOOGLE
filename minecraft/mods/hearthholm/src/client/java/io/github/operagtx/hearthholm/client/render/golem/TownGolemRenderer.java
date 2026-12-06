package io.github.operagtx.hearthholm.client.render.golem;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.entity.golem.GiantGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.PetGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.RiftGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.TownGolemEntity;
import io.github.operagtx.hearthholm.entity.golem.WoodGolemEntity;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Q1: common renderer of the golems - texture, glowing eyes (dark while crumbled), speech bubbles, model scale. */
public class TownGolemRenderer<T extends TownGolemEntity> extends MobRenderer<T, TownGolemRenderState, EntityModel<TownGolemRenderState>> {
    private final Identifier texture;
    private final float modelScale;

    public TownGolemRenderer(EntityRendererProvider.Context ctx, EntityModel<TownGolemRenderState> model, float shadow, Identifier texture,
                             @Nullable Identifier eyes, float modelScale) {
        super(ctx, model, shadow);
        this.texture = texture;
        this.modelScale = modelScale;
        if (eyes != null) {
            RenderType glow = RenderTypes.eyes(eyes);
            addLayer(new EyesLayer<>(this) {
                @Override public RenderType renderType() { return glow; }

                @Override
                public void submit(PoseStack pose, SubmitNodeCollector out, int light, TownGolemRenderState state, float yRot, float xRot) {
                    if (!state.dormant) super.submit(pose, out, light, state, yRot, xRot);
                }
            });
        }
    }

    @Override
    public TownGolemRenderState createRenderState() {
        return new TownGolemRenderState();
    }

    @Override
    public void extractRenderState(T e, TownGolemRenderState s, float partialTick) {
        super.extractRenderState(e, s, partialTick);
        s.dormant = e.isDormant();
        s.retreating = e.isRetreating();
        s.level = e.golemLevel();
        s.attack = e.attackAnim() > 0 ? e.attackAnim() - partialTick : 0;
        s.draw = e instanceof GiantGolemEntity g && g.drawAnim() > 0 ? g.drawAnim() - partialTick : 0;
        s.cast = e instanceof RiftGolemEntity r && r.castAnim() > 0 ? r.castAnim() - partialTick : 0;
        s.toss = e instanceof WoodGolemEntity w && w.throwAnim() > 0 ? w.throwAnim() - partialTick : 0;
        s.load = e instanceof PetGolemEntity p ? p.load() : 0;
        s.ridden = e.isVehicle();
        s.bubble = e.hasBubble() ? e.bubble() : null;
        if (s.bubble != null && s.nameTagAttachment == null) {
            s.nameTagAttachment = e.getAttachments().getNullable(net.minecraft.world.entity.EntityAttachment.NAME_TAG, 0, e.getYRot(partialTick));
        }
    }

    @Override
    protected void scale(TownGolemRenderState state, PoseStack pose) {
        if (modelScale != 1f) pose.scale(modelScale, modelScale, modelScale);
    }

    @Override
    public Identifier getTextureLocation(TownGolemRenderState state) {
        return texture;
    }

    @Override
    public void submit(TownGolemRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        super.submit(state, pose, collector, camera);
        if (state.bubble != null && state.nameTagAttachment != null && state.distanceToCameraSq < 28 * 28 && !state.isInvisible) {
            List<String> rows = wrap(state.bubble.getString(), 20);
            var at = state.nameTagAttachment;
            pose.pushPose();
            pose.translate(at.x, at.y + 0.34, at.z);
            pose.scale(0.72f, 0.72f, 0.72f);
            for (int i = 0; i < rows.size(); i++) {
                int y = -(rows.size() - 1 - i) * 10;
                collector.submitNameTag(pose, net.minecraft.world.phys.Vec3.ZERO, y, Component.literal(rows.get(i)).withStyle(state.bubble.getStyle()),
                        !state.isDiscrete, state.lightCoords, camera);
            }
            pose.popPose();
        }
    }

    static List<String> wrap(String text, int width) {
        List<String> rows = new ArrayList<>();
        String rest = text.strip();
        while (!rest.isEmpty() && rows.size() < 3) {
            if (rest.length() <= width) { rows.add(rest); break; }
            int cut = rest.lastIndexOf(' ', width);
            if (cut < width / 2) cut = width;
            if (rows.size() == 2) { rows.add(rest.substring(0, Math.min(rest.length(), width - 1)).strip() + "…"); break; }
            rows.add(rest.substring(0, cut).strip());
            rest = rest.substring(cut).strip();
        }
        return rows;
    }
}
