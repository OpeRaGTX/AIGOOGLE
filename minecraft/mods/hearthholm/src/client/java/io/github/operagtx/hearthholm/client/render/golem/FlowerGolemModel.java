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

/** Q1: the flower golem - a mound of earth with a grassy cap and four flowers on its head, stubby arms and legs. */
public class FlowerGolemModel extends EntityModel<TownGolemRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("flower_golem"), "main");
    private static final float[][] FLOWERS = {{-2.5f, -1.5f}, {2f, 0.5f}, {-0.5f, 2f}, {1.2f, -2.2f}};
    private final ModelPart body, head, rightArm, leftArm, rightLeg, leftLeg;
    private final ModelPart[] blooms = new ModelPart[4];

    public FlowerGolemModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = body.getChild("head");
        for (int i = 0; i < 4; i++) blooms[i] = head.getChild("bloom" + i);
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0).addBox(-5, -9, -4, 10, 9, 8), PartPose.offset(0, 20, 0));
        PartDefinition head = body.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(0, 17).addBox(-4, -6, -3.5f, 8, 6, 7)
                .texOffs(0, 46).addBox(-4.5f, -7, -4, 9, 1, 8), PartPose.offset(0, -9, 0));
        int[][] bloomUv = {{36, 0}, {48, 0}, {36, 6}, {48, 6}};
        for (int i = 0; i < 4; i++) {
            PartDefinition f = head.addOrReplaceChild("bloom" + i, CubeListBuilder.create()
                    .texOffs(36, 12).addBox(-0.5f, -2, -0.5f, 1, 2, 1)
                    .texOffs(bloomUv[i][0], bloomUv[i][1]).addBox(-1.5f, -4, -1.5f, 3, 2, 3), PartPose.offset(FLOWERS[i][0], -7, FLOWERS[i][1]));
        }
        root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(0, 32).addBox(-1.5f, -1, -1.5f, 3, 8, 3), PartPose.offset(-6.5f, 12, 0));
        root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(0, 32).mirror().addBox(-1.5f, -1, -1.5f, 3, 8, 3), PartPose.offset(6.5f, 12, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(16, 32).addBox(-1.5f, 0, -1.5f, 3, 4, 3), PartPose.offset(-2.5f, 20, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(16, 32).mirror().addBox(-1.5f, 0, -1.5f, 3, 4, 3), PartPose.offset(2.5f, 20, 0));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(TownGolemRenderState s) {
        super.setupAnim(s);
        for (int i = 0; i < 4; i++) {
            blooms[i].zRot = Mth.sin(s.ageInTicks * 0.08f + i * 1.7f) * 0.15f;
            blooms[i].xRot = Mth.cos(s.ageInTicks * 0.07f + i) * 0.1f;
        }
        if (s.dormant) {   // a slumped heap, flowers drooping
            body.y = 24;
            body.xRot = 0.5f;
            head.xRot = 0.5f;
            for (ModelPart b : blooms) b.zRot = 0.9f;
            rightLeg.y = leftLeg.y = 22;
            rightLeg.xRot = leftLeg.xRot = -1.5f;
            rightArm.y = leftArm.y = 18;
            rightArm.xRot = leftArm.xRot = -1.2f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        head.yRot = s.yRot * Mth.DEG_TO_RAD * 0.7f;
        head.xRot = s.xRot * Mth.DEG_TO_RAD * 0.5f;
        body.zRot = Mth.cos(swing * 0.8f) * 0.08f * amount;
        body.y = 20 - Math.abs(Mth.cos(swing * 0.8f)) * 0.6f * amount;
        rightLeg.xRot = Mth.cos(swing * 0.8f) * 1.2f * amount;
        leftLeg.xRot = -rightLeg.xRot;
        rightArm.xRot = -Mth.cos(swing * 0.8f) * 0.8f * amount;
        leftArm.xRot = -rightArm.xRot;
        rightArm.zRot = 0.25f + Mth.sin(s.ageInTicks * 0.1f) * 0.05f;
        leftArm.zRot = -rightArm.zRot;
        if (s.retreating && amount > 0.1f) {   // scared: arms up over the head
            rightArm.xRot = leftArm.xRot = -2.6f;
        }
    }
}
