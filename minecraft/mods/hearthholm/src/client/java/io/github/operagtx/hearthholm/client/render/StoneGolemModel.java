package io.github.operagtx.hearthholm.client.render;

import io.github.operagtx.hearthholm.Hearthholm;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/**
 * R6: the stone golem - squat and broad (1.3 blocks), short legs, long heavy arms with knuckles near the ground, a
 * small head sunk between the shoulders, a rune core in the chest and a stone basket on its back that fills with ore.
 */
public class StoneGolemModel extends EntityModel<StoneGolemRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("stone_golem"), "main");
    private final ModelPart body, head, rightArm, leftArm, rightLeg, leftLeg, basket, pile, pileTop;

    public StoneGolemModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = body.getChild("head");
        basket = body.getChild("basket");
        pile = basket.getChild("pile");
        pileTop = basket.getChild("pile_top");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create()
                .texOffs(0, 0).addBox(-5, -9, -3.5f, 10, 9, 7)
                .texOffs(0, 42).addBox(-6, -10, -2, 4, 1, 4)            // mossy shoulder caps
                .texOffs(0, 42).mirror().addBox(2, -10, -2, 4, 1, 4).mirror(false)
                .texOffs(52, 16).addBox(-1.5f, -7, -4.2f, 3, 3, 1),      // the rune core
                PartPose.offset(0, 19, 0));
        body.addOrReplaceChild("head", CubeListBuilder.create()
                .texOffs(34, 0).addBox(-3.5f, -5, -4, 7, 5, 6)
                .texOffs(44, 32).addBox(-3.5f, -4, -4.6f, 7, 1, 1),     // the brow ridge
                PartPose.offset(0, -8, -1.5f));
        PartDefinition basket = body.addOrReplaceChild("basket", CubeListBuilder.create()
                .texOffs(0, 32).addBox(-4, -6, 0, 8, 6, 4), PartPose.offset(0, -2, 3.5f));
        basket.addOrReplaceChild("pile", CubeListBuilder.create().texOffs(24, 32).addBox(-3.5f, -6.8f, 0.5f, 7, 1, 3), PartPose.ZERO);
        basket.addOrReplaceChild("pile_top", CubeListBuilder.create().texOffs(24, 36).addBox(-2.5f, -7.8f, 1, 5, 1, 2), PartPose.ZERO);
        CubeListBuilder arm = CubeListBuilder.create().texOffs(0, 16).addBox(-2, -1, -2, 4, 11, 4)
                .texOffs(16, 16).addBox(-2.5f, 9, -2.5f, 5, 3, 5);
        CubeListBuilder armL = CubeListBuilder.create().texOffs(0, 16).mirror().addBox(-2, -1, -2, 4, 11, 4)
                .texOffs(16, 16).addBox(-2.5f, 9, -2.5f, 5, 3, 5);
        root.addOrReplaceChild("right_arm", arm, PartPose.offset(-7, 11, 0));
        root.addOrReplaceChild("left_arm", armL, PartPose.offset(7, 11, 0));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(36, 16).addBox(-2, 0, -2, 4, 5, 4), PartPose.offset(-2.6f, 19, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(36, 16).mirror().addBox(-2, 0, -2, 4, 5, 4), PartPose.offset(2.6f, 19, 0));
        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public void setupAnim(StoneGolemRenderState s) {
        super.setupAnim(s);
        basket.visible = s.load > 0;
        pile.visible = s.load >= 2;
        pileTop.visible = s.load >= 3;
        if (s.dormant) {   // crumbled: sits slumped forward, arms and head down, the light in the eyes is out
            body.y = 23;
            body.xRot = 0.55f;
            head.xRot = 0.6f;
            head.yRot = 0;
            rightLeg.y = leftLeg.y = 22;
            rightLeg.xRot = leftLeg.xRot = -1.5f;
            rightLeg.yRot = 0.3f;
            leftLeg.yRot = -0.3f;
            rightArm.y = leftArm.y = 16;
            rightArm.xRot = leftArm.xRot = -0.9f;
            rightArm.zRot = 0.2f;
            leftArm.zRot = -0.2f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        head.yRot = s.yRot * Mth.DEG_TO_RAD * 0.6f;
        head.xRot = s.xRot * Mth.DEG_TO_RAD * 0.5f;
        float breathe = Mth.sin(s.ageInTicks * 0.06f) * 0.03f;
        body.xRot = 0.12f + breathe + amount * 0.1f;   // a heavy forward lean
        body.zRot = Mth.cos(swing * 0.6662f) * 0.06f * amount;
        rightLeg.xRot = Mth.cos(swing * 0.6662f) * 1.3f * amount;
        leftLeg.xRot = -rightLeg.xRot;
        if (s.attackTicksRemaining > 0) {   // both fists come up and down together, like the iron golem's
            float a = -2.0f + 1.5f * Mth.triangleWave(s.attackTicksRemaining, 10f);
            rightArm.xRot = a;
            leftArm.xRot = a;
        } else {
            rightArm.xRot = -Mth.cos(swing * 0.6662f) * 0.9f * amount - 0.1f;
            leftArm.xRot = Mth.cos(swing * 0.6662f) * 0.9f * amount - 0.1f;
        }
        rightArm.zRot = 0.08f + Mth.sin(s.ageInTicks * 0.05f) * 0.02f;
        leftArm.zRot = -rightArm.zRot;
    }
}
