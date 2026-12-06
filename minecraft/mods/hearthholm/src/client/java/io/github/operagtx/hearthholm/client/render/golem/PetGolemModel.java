package io.github.operagtx.hearthholm.client.render.golem;

import io.github.operagtx.hearthholm.client.render.StoneGolemModel;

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
 * Q1: the player's stone pet golem (the R6 stone golem's body) - squat and broad (1.3 blocks), short legs, long heavy arms with knuckles near the ground, a
 * small head sunk between the shoulders, a rune core in the chest and a stone basket on its back that fills with ore.
 */
public class PetGolemModel extends EntityModel<TownGolemRenderState> {
    /** Q1: the pet shares the stone golem's geometry (StoneGolemModel.LAYER); its skin has a red scarf. */
    private final ModelPart body, head, rightArm, leftArm, rightLeg, leftLeg, basket, pile, pileTop;

    public PetGolemModel(ModelPart root) {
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

    @Override
    public void setupAnim(TownGolemRenderState s) {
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
        if (s.attack > 0) {   // both fists come up and down together, like the iron golem's
            float a = -2.0f + 1.5f * Mth.triangleWave(s.attack, 10f);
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
