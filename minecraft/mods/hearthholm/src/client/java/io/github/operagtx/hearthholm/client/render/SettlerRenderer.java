package io.github.operagtx.hearthholm.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import io.github.operagtx.hearthholm.entity.SettlerEntity;
import io.github.operagtx.hearthholm.settlement.Appearance;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.ArmorModelSet;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.resources.Identifier;

/**
 * Player-shaped settlers: the vanilla player mesh (with hat/jacket/sleeve/pants overlays as
 * child parts) driven as a humanoid, wide or slim arms, composed skin, armour and held tools.
 */
public class SettlerRenderer extends HumanoidMobRenderer<SettlerEntity, SettlerRenderState, SettlerModel> {
    private final SettlerModel wide;
    private final SettlerModel slim;

    public SettlerRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new SettlerModel(ctx.bakeLayer(ModelLayers.PLAYER)), 0.5f);
        this.wide = this.model;
        this.slim = new SettlerModel(ctx.bakeLayer(ModelLayers.PLAYER_SLIM));
        addLayer(new HumanoidArmorLayer<>(this,
                ArmorModelSet.bake(ModelLayers.PLAYER_ARMOR, ctx.getModelSet(), HumanoidModel::new),
                ctx.getEquipmentRenderer()));
        addLayer(new CarryLayer(this));   // VIS7
    }

    @Override
    public SettlerRenderState createRenderState() {
        return new SettlerRenderState();
    }

    @Override
    public void extractRenderState(SettlerEntity entity, SettlerRenderState state, float partialTick) {
        super.extractRenderState(entity, state, partialTick);
        int look = entity.lookBits();
        Appearance ap = Appearance.unpack(look);
        state.slim = ap.female();
        state.skirtFlare = ap.female() && ap.outfit() >= 1 && ap.outfit() <= 3 ? (ap.outfit() == 2 ? 1.3f : 1.4f) : ap.outfit() == 6 ? 1.2f : 1f;
        state.hairVolume = ap.female() && ap.headwear() == 0 ? 1.1f : 1f;
        state.inCockpit = entity.getVehicle() instanceof io.github.operagtx.hearthholm.entity.vehicle.CropDusterEntity;
        state.texture = SettlerTextures.get(look, entity.professionId(), entity.warmClothingMask());   // C1: coat and cap are part of the skin
        state.bubble = entity.hasBubble() ? entity.bubble() : null;
        state.requestBadge = entity.requestBadge();
        state.mentorState = entity.mentorState();
        state.stealthed = entity.isStealthed();
        var work = entity.workPose();
        state.workPose = work == null ? io.github.operagtx.hearthholm.entity.WorkPoses.NONE : io.github.operagtx.hearthholm.entity.WorkPoses.of(work);
        state.gesture = entity.gesture();
        // PERF4: far settlers lose the small details (load, armour and clothing layers, badges, work poses); see ClientPerf
        double d2 = entityRenderDispatcher.distanceToSqr(entity);
        boolean detail = d2 <= io.github.operagtx.hearthholm.client.ClientPerf.detailSq();
        if (d2 > io.github.operagtx.hearthholm.client.ClientPerf.animSq()) {
            state.workPose = io.github.operagtx.hearthholm.entity.WorkPoses.NONE;
            state.gesture = io.github.operagtx.hearthholm.entity.Gestures.NONE;
        }
        if (!detail) {
            state.headEquipment = state.chestEquipment = state.legsEquipment = state.feetEquipment = net.minecraft.world.item.ItemStack.EMPTY;
            state.requestBadge = 0;
            state.mentorState = 0;
        }
        var load = detail ? entity.carried() : net.minecraft.world.item.ItemStack.EMPTY;   // VIS7: a load in both arms; the hands hold nothing else meanwhile
        state.carryBlock = load.getItem() instanceof net.minecraft.world.item.BlockItem;
        itemModelResolver.updateForLiving(state.carry, load, net.minecraft.world.item.ItemDisplayContext.FIXED, entity);
        if (!load.isEmpty()) {
            state.rightHandItemState.clear();
            state.leftHandItemState.clear();
            state.rightArmPose = state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
        }
        if (entity.isUsingItem() && entity.getMainHandItem().is(net.minecraft.world.item.Items.BOW)) {
            // archers drawing the bow
            if (state.mainArm == net.minecraft.world.entity.HumanoidArm.RIGHT) state.rightArmPose = HumanoidModel.ArmPose.BOW_AND_ARROW;
            else state.leftArmPose = HumanoidModel.ArmPose.BOW_AND_ARROW;
        }
        // vanilla only fills the name-tag anchor for the entity under the crosshair; bubbles, "!" and mentor badges need it
        if ((state.bubble != null || state.requestBadge > 0 || state.mentorState > 0) && state.nameTagAttachment == null) {
            state.nameTagAttachment = entity.getAttachments().getNullable(net.minecraft.world.entity.EntityAttachment.NAME_TAG, 0, entity.getYRot(partialTick));
        }
    }

    /** Wraps a line into rows of at most {@code width} characters (at most 3 rows, the last one cut with "…"). */
    static java.util.List<String> wrap(String text, int width) {
        java.util.List<String> rows = new java.util.ArrayList<>();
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

    /**
     * The speech bubble: the line in narrow rows, drawn smaller than a name tag above the head so the bubbles
     * of settlers standing side by side do not run into each other.
     * Wave VIS9: one parchment panel with a rounded border and a tail toward the speaker; dark text, the border takes
     * the line's colour (angry red, cheerful green...). Always lit, so it reads at night too.
     */
    private void submitBubble(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        var style = state.bubble.getStyle();
        java.util.List<String> rows = wrap(state.bubble.getString(), 18);
        var font = net.minecraft.client.Minecraft.getInstance().font;
        int w = 0;
        for (String r : rows) w = Math.max(w, font.width(r));
        int h = rows.size() * 10;
        int border = style.getColor() != null ? 0xFF000000 | mix(style.getColor().getValue(), 0x4A3826, 0.35f) : 0xFF4A3826;
        int paper = 0xF2F4EBD6, ink = 0xFF33261A;
        int light = net.minecraft.util.LightCoordsUtil.FULL_BRIGHT;
        var at = state.nameTagAttachment;
        pose.pushPose();
        pose.translate(at.x, at.y + 0.5 + 0.32 + h * 0.025 * 0.7 * 0.5 - 0.1, at.z);
        pose.rotate(camera.orientation);
        float k = 0.025f * 0.7f;
        pose.scale(k, -k, k);
        float x0 = -w / 2f - 3, x1 = w / 2f + 3, y0 = -h / 2f - 2, y1 = h / 2f + 1;
        var mode = net.minecraft.client.gui.Font.DisplayMode.NORMAL;
        // border (one step further back): a rounded frame and the tail's outline
        pose.pushPose();
        pose.translate(0, 0, -0.03f);
        collector.submitTextBackground(pose, x0, y0 - 1, x1, y1 + 1, border, mode, light);
        collector.submitTextBackground(pose, x0 - 1, y0, x1 + 1, y1, border, mode, light);
        collector.submitTextBackground(pose, -4, y1, 4, y1 + 2, border, mode, light);
        collector.submitTextBackground(pose, -3, y1 + 2, 3, y1 + 3, border, mode, light);
        collector.submitTextBackground(pose, -2, y1 + 3, 2, y1 + 4, border, mode, light);
        collector.submitTextBackground(pose, -1, y1 + 4, 1, y1 + 5, border, mode, light);
        pose.popPose();
        // paper
        collector.submitTextBackground(pose, x0, y0, x1, y1, paper, mode, light);
        collector.submitTextBackground(pose, -3, y1 - 0.5f, 3, y1 + 1.5f, paper, mode, light);
        collector.submitTextBackground(pose, -2, y1 + 1.5f, 2, y1 + 2.5f, paper, mode, light);
        collector.submitTextBackground(pose, -1, y1 + 2.5f, 1, y1 + 3.5f, paper, mode, light);
        for (int i = 0; i < rows.size(); i++) {
            String r = rows.get(i);
            var text = net.minecraft.network.chat.Component.literal(r).withStyle(style.withColor((net.minecraft.network.chat.TextColor) null))
                    .getVisualOrderText();
            collector.submitText(pose, -font.width(r) / 2f, y0 + 2 + i * 10, text, false, mode, light, ink, 0, 0);
        }
        pose.popPose();
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return (r << 16) | (g << 8) | bl;
    }

    /** Floating animated "!" (or green "✔!" when ready) above a resident with a personal request. */
    private void submitRequestBadge(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        var at = state.nameTagAttachment;
        int bubbleRows = state.bubble != null ? wrap(state.bubble.getString(), 18).size() : 0;
        double bob = Math.sin(state.ageInTicks * 0.14) * 0.06;
        double extraY = bubbleRows > 0 ? (0.36 + bubbleRows * 0.19 + bob) : (0.36 + bob);
        net.minecraft.network.chat.Component badge = state.requestBadge >= 2
                ? net.minecraft.network.chat.Component.literal("✔!").withStyle(net.minecraft.ChatFormatting.GREEN, net.minecraft.ChatFormatting.BOLD)
                : net.minecraft.network.chat.Component.literal("!").withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD);
        pose.pushPose();
        pose.translate(at.x, at.y + extraY, at.z);
        pose.scale(1.55f, 1.55f, 1.55f);
        collector.submitNameTag(pose, net.minecraft.world.phys.Vec3.ZERO, 0, badge, !state.isDiscrete, state.lightCoords, camera);
        pose.popPose();
    }

    /** Floating badge above mentor/apprentice settlers ("★" on Lv5+ mentor, "★×2" on mentored apprentice). */
    private void submitMentorBadge(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        var at = state.nameTagAttachment;
        int bubbleRows = state.bubble != null ? wrap(state.bubble.getString(), 18).size() : 0;
        double bob = Math.sin(state.ageInTicks * 0.10) * 0.04;
        double extraY = (bubbleRows > 0 ? 0.36 + bubbleRows * 0.19 : 0.34) + bob;
        net.minecraft.network.chat.Component badge = state.mentorState == 1
                ? net.minecraft.network.chat.Component.literal("★×2").withStyle(net.minecraft.ChatFormatting.AQUA, net.minecraft.ChatFormatting.BOLD)
                : net.minecraft.network.chat.Component.literal("★").withStyle(net.minecraft.ChatFormatting.GOLD, net.minecraft.ChatFormatting.BOLD);
        float scale = state.mentorState == 1 ? 1.15f : 1.10f;
        pose.pushPose();
        pose.translate(at.x, at.y + extraY, at.z);
        pose.scale(scale, scale, scale);
        collector.submitNameTag(pose, net.minecraft.world.phys.Vec3.ZERO, 0, badge, !state.isDiscrete, state.lightCoords, camera);
        pose.popPose();
    }

    @Override
    public Identifier getTextureLocation(SettlerRenderState state) {
        return state.texture;
    }

    @Override
    protected net.minecraft.client.renderer.rendertype.RenderType getRenderType(
            SettlerRenderState state, boolean bodyVisible, boolean translucent, boolean glowing) {
        if (state.stealthed) {
            return net.minecraft.client.renderer.rendertype.RenderTypes.entityTranslucent(getTextureLocation(state));
        }
        return super.getRenderType(state, bodyVisible, translucent, glowing);
    }

    @Override
    protected int getModelTint(SettlerRenderState state) {
        return state.stealthed ? 0x80FFFFFF : super.getModelTint(state);
    }

    @Override
    public void submit(SettlerRenderState state, PoseStack pose, SubmitNodeCollector collector, CameraRenderState camera) {
        this.model = state.slim ? slim : wide;
        super.submit(state, pose, collector, camera);
        if (state.bubble != null && state.nameTagAttachment != null && state.distanceToCameraSq < io.github.operagtx.hearthholm.client.ClientPerf.bubbleSq() && !state.isInvisible) {
            submitBubble(state, pose, collector, camera);
        }
        if (state.requestBadge > 0 && state.nameTagAttachment != null && state.distanceToCameraSq < 36 * 36 && !state.isInvisible) {
            submitRequestBadge(state, pose, collector, camera);
        } else if (state.mentorState > 0 && state.nameTagAttachment != null && state.distanceToCameraSq < 28 * 28 && !state.isInvisible) {
            submitMentorBadge(state, pose, collector, camera);
        }
    }
}
