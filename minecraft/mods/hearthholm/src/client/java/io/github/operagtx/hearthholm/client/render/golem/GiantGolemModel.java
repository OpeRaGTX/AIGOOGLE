package io.github.operagtx.hearthholm.client.render.golem;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/**
 * G1: the giant golem - a broad iron hulk with copper plates (drawn at 1.4x), long heavy arms, and a little golem
 * archer sitting on its back with a bow that draws when it shoots.
 */
public class GiantGolemModel extends EntityModel<TownGolemRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("giant_golem"), "main");
    private final ModelPart body, head, rightArm, leftArm, rightLeg, leftLeg, rider, riderHead, bowArm, pullArm;

    public GiantGolemModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = body.getChild("head");
        rider = body.getChild("rider");
        riderHead = rider.getChild("rider_head");
        bowArm = rider.getChild("bow_arm");
        pullArm = rider.getChild("pull_arm");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-10, -16, -6, 20, 16, 12)
                .texOffs(64, 0).addBox(-7, -13, -6.6f, 14, 9, 1), PartPose.offset(0, 10, 0));
        body.addOrReplaceChild("head", CubeListBuilder.create().texOffs(0, 28).addBox(-5, -9, -5, 10, 9, 9), PartPose.offset(0, -16, -3));
        PartDefinition rider = body.addOrReplaceChild("rider", CubeListBuilder.create()
                .texOffs(64, 10).addBox(-2.5f, -5, -1.5f, 5, 5, 3)
                .texOffs(80, 18).addBox(-2.3f, -1, -4, 2, 2, 3)
                .texOffs(80, 18).addBox(0.3f, -1, -4, 2, 2, 3), PartPose.offset(0, -16, 4.5f));
        rider.addOrReplaceChild("rider_head", CubeListBuilder.create().texOffs(64, 18).addBox(-2, -4, -2, 4, 4, 4), PartPose.offset(0, -5, 0));
        PartDefinition bowArm = rider.addOrReplaceChild("bow_arm", CubeListBuilder.create().texOffs(88, 10).addBox(-1, -0.5f, -1, 2, 4, 2), PartPose.offset(3, -4.5f, 0));
        bowArm.addOrReplaceChild("bow", CubeListBuilder.create().texOffs(96, 10).addBox(-0.5f, -4, -0.5f, 1, 8, 1), PartPose.offset(0, 4, 0));
        rider.addOrReplaceChild("pull_arm", CubeListBuilder.create().texOffs(88, 10).mirror().addBox(-1, -0.5f, -1, 2, 4, 2), PartPose.offset(-3, -4.5f, 0));
        root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(0, 46).addBox(-3.5f, -2, -3.5f, 7, 24, 7), PartPose.offset(-13.5f, -4, 0));
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(0, 46).mirror().addBox(-3.5f, -2, -3.5f, 7, 24, 7), PartPose.offset(13.5f, -4, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(28, 46).addBox(-3.5f, 0, -3.5f, 7, 14, 7), PartPose.offset(-5, 10, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(28, 46).mirror().addBox(-3.5f, 0, -3.5f, 7, 14, 7), PartPose.offset(5, 10, 0));
        return LayerDefinition.create(mesh, 128, 128);
    }

    @Override
    public void setupAnim(TownGolemRenderState s) {
        super.setupAnim(s);
        // the little archer: bow held forward, string arm pulls back while drawing
        float drawn = s.draw > 0 ? Mth.sin(s.draw / 12f * Mth.PI) : 0;
        riderHead.yRot = s.yRot * Mth.DEG_TO_RAD * 0.8f;
        riderHead.xRot = s.xRot * Mth.DEG_TO_RAD;
        bowArm.xRot = -1.45f + s.xRot * Mth.DEG_TO_RAD * 0.6f;
        bowArm.yRot = -0.15f;
        pullArm.xRot = -1.45f + s.xRot * Mth.DEG_TO_RAD * 0.6f;
        pullArm.yRot = 0.5f + drawn * 0.5f;
        pullArm.z = drawn * 1.2f;
        rider.yRot = Mth.sin(s.ageInTicks * 0.05f) * 0.1f;
        if (s.dormant) {
            body.y = 20;
            body.xRot = 0.6f;
            head.xRot = 0.5f;
            rider.xRot = -0.4f;
            rightLeg.y = leftLeg.y = 18;
            rightLeg.xRot = leftLeg.xRot = -1.5f;
            rightArm.y = leftArm.y = 8;
            rightArm.xRot = leftArm.xRot = -0.9f;
            rightArm.zRot = 0.3f;
            leftArm.zRot = -0.3f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        head.yRot = s.yRot * Mth.DEG_TO_RAD * 0.5f;
        head.xRot = s.xRot * Mth.DEG_TO_RAD * 0.4f;
        body.xRot = 0.08f + Mth.sin(s.ageInTicks * 0.04f) * 0.02f + amount * 0.06f;
        body.zRot = Mth.cos(swing * 0.5f) * 0.05f * amount;
        rightLeg.xRot = Mth.cos(swing * 0.5f) * 0.9f * amount;
        leftLeg.xRot = -rightLeg.xRot;
        if (s.attack > 0) {   // both fists slam down
            float a = -2.2f + 1.7f * Mth.triangleWave(s.attack, 10f);
            rightArm.xRot = a;
            leftArm.xRot = a;
        } else {
            rightArm.xRot = -Mth.cos(swing * 0.5f) * 0.6f * amount;
            leftArm.xRot = Mth.cos(swing * 0.5f) * 0.6f * amount;
        }
        rightArm.zRot = 0.06f;
        leftArm.zRot = -0.06f;
    }
}
