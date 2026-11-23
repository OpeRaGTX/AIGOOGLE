package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.block.MemorialStoneBlock;
import io.github.operagtx.hearthholm.block.MemorialStoneBlockEntity;
import io.github.operagtx.hearthholm.core.Profession;
import io.github.operagtx.hearthholm.core.Professions;
import io.github.operagtx.hearthholm.network.Payloads;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Renders the floating nameplate epitaph above every Memorial Stone in the world
 * through Minecraft's native {@link SubmitNodeCollector#submitNameTag} pipeline.
 */
public final class MemorialStoneBlockEntityRenderer
        implements BlockEntityRenderer<MemorialStoneBlockEntity, MemorialStoneBlockEntityRenderer.RenderState> {

    private static final double DEDICATED_EPITAPH_RANGE = 4.5;
    private static final double EMPTY_HINT_RANGE = 3.5;

    public MemorialStoneBlockEntityRenderer(BlockEntityRendererProvider.Context ctx) {}

    public static final class RenderState extends BlockEntityRenderState {
        public @Nullable Component line1;
        public @Nullable Component line2;
    }

    @Override
    public RenderState createRenderState() {
        return new RenderState();
    }

    @Override
    public void extractRenderState(MemorialStoneBlockEntity be, RenderState state, float partialTick,
                                   Vec3 cameraPos, @Nullable ModelFeatureRenderer.CrumblingOverlay breakProgress) {
        BlockEntityRenderState.extractBase(be, state, breakProgress);
        state.line1 = null;
        state.line2 = null;

        BlockPos pos = be.getBlockPos();
        BlockState bs = be.getBlockState();
        boolean dedicated = bs.hasProperty(MemorialStoneBlock.DEDICATED) && bs.getValue(MemorialStoneBlock.DEDICATED);
        double distSq = cameraPos.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.8, pos.getZ() + 0.5);
        double maxDist = dedicated ? DEDICATED_EPITAPH_RANGE : EMPTY_HINT_RANGE;
        if (distSq > maxDist * maxDist) return;

        Payloads.MemorialMarker m = MemorialRenderer.get(pos);
        if (dedicated) {
            Component heroName;
            Identifier profId;
            int level;
            long day;
            boolean defender;
            if (m != null && m.dedicated()) {
                heroName = m.heroName();
                profId = m.profession();
                level = m.level();
                day = m.day();
                defender = m.defender();
            } else if (be.heroId() != null) {
                heroName = be.heroName();
                profId = be.profession();
                level = be.heroLevel();
                day = be.deathDay();
                defender = be.defender();
            } else {
                return;
            }
            Profession prof = Professions.get(profId);
            int titleColor = defender ? 0xFFD86B : 0xF5E7CE;
            int subColor = brighten(prof.color(), 0.48f);
            state.line1 = Component.literal((defender ? "⚔ " : "✦ ") + heroName.getString())
                    .withStyle(s -> s.withColor(titleColor));
            state.line2 = Component.literal(prof.label().getString() + " · "
                    + Component.translatable("gui.hearthholm.memorial.level_day", level, day).getString())
                    .withStyle(s -> s.withColor(subColor));
        } else {
            state.line1 = Component.translatable("gui.hearthholm.memorial.world_empty")
                    .withStyle(s -> s.withColor(0xE2D8C4));
        }
    }

    private static int brighten(int rgb, float mixWhite) {
        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
        r = Math.min(255, Math.round(r + (255 - r) * mixWhite));
        g = Math.min(255, Math.round(g + (255 - g) * mixWhite));
        b = Math.min(255, Math.round(b + (255 - b) * mixWhite));
        return (r << 16) | (g << 8) | b;
    }

    @Override
    public void submit(RenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        if (state.line1 == null) return;
        if (state.line2 != null) {
            pose.pushPose();
            pose.translate(0.5, 1.48, 0.5);
            pose.scale(0.76f, 0.76f, 0.76f);
            collector.submitNameTag(pose, Vec3.ZERO, -12, state.line1, true, 0xF000F0, camera);
            collector.submitNameTag(pose, Vec3.ZERO, -1, state.line2, true, 0xF000F0, camera);
            pose.popPose();
        } else {
            pose.pushPose();
            pose.translate(0.5, 1.40, 0.5);
            pose.scale(0.60f, 0.60f, 0.60f);
            collector.submitNameTag(pose, Vec3.ZERO, 0, state.line1, true, 0xF000F0, camera);
            pose.popPose();
        }
    }

    @Override
    public int getViewDistance() {
        return 8;
    }
}
