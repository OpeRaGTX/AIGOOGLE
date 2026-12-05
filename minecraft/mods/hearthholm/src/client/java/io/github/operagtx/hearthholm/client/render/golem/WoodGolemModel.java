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

/** G1: the wooden golem - a walking trunk with a leafy crown, long branch arms with twigs and stumpy root legs. */
public class WoodGolemModel extends EntityModel<TownGolemRenderState> {
    public static final ModelLayerLocation LAYER = new ModelLayerLocation(Hearthholm.id("wood_golem"), "main");
    private final ModelPart body, head, crown, rightArm, leftArm, rightLeg, leftLeg;

    public WoodGolemModel(ModelPart root) {
        super(root);
        body = root.getChild("body");
        head = body.getChild("head");
        crown = head.getChild("crown");
        rightArm = root.getChild("right_arm");
        leftArm = root.getChild("left_arm");
        rightLeg = root.getChild("right_leg");
        leftLeg = root.getChild("left_leg");
    }

    public static LayerDefinition createLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();
        PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create().texOffs(0, 0).addBox(-6, -14, -4, 12, 14, 8), PartPose.offset(0, 15, 0));
        PartDefinition head = body.addOrReplaceChild("head", CubeListBuilder.create().texOffs(40, 0).addBox(-4, -7, -4, 8, 7, 8), PartPose.offset(0, -14, 0));
        head.addOrReplaceChild("crown", CubeListBuilder.create().texOffs(0, 22).addBox(-5, -4, -5, 10, 4, 10), PartPose.offset(0, -7, 0));
        PartDefinition ra = root.addOrReplaceChild("right_arm", CubeListBuilder.create().texOffs(40, 15).addBox(-2, -1, -2, 4, 17, 4), PartPose.offset(-8, 3, 0));
        ra.addOrReplaceChild("twig", CubeListBuilder.create().texOffs(72, 0).addBox(-0.5f, -4, -0.5f, 1, 4, 1), PartPose.offsetAndRotation(-1.5f, 6, 0, 0, 0, -0.7f));
        PartDefinition la = root.addOrReplaceChild("left_arm", CubeListBuilder.create().texOffs(40, 15).mirror().addBox(-2, -1, -2, 4, 17, 4), PartPose.offset(8, 3, 0));
        la.addOrReplaceChild("twig", CubeListBuilder.create().texOffs(72, 0).addBox(-0.5f, -4, -0.5f, 1, 4, 1), PartPose.offsetAndRotation(1.5f, 8, 0, 0, 0, 0.7f));
        root.addOrReplaceChild("right_leg", CubeListBuilder.create().texOffs(56, 15).addBox(-2.5f, 0, -2.5f, 5, 9, 5), PartPose.offset(-3, 15, 0));
        root.addOrReplaceChild("left_leg", CubeListBuilder.create().texOffs(56, 15).mirror().addBox(-2.5f, 0, -2.5f, 5, 9, 5), PartPose.offset(3, 15, 0));
        return LayerDefinition.create(mesh, 128, 64);
    }

    @Override
    public void setupAnim(TownGolemRenderState s) {
        super.setupAnim(s);
        crown.yRot = Mth.sin(s.ageInTicks * 0.03f) * 0.05f;
        if (s.dormant) {
            body.y = 22;
            body.xRot = 0.6f;
            head.xRot = 0.4f;
            rightLeg.y = leftLeg.y = 21;
            rightLeg.xRot = leftLeg.xRot = -1.5f;
            rightArm.y = leftArm.y = 10;
            rightArm.xRot = leftArm.xRot = -0.7f;
            return;
        }
        float swing = s.walkAnimationPos, amount = Math.min(1f, s.walkAnimationSpeed);
        head.yRot = s.yRot * Mth.DEG_TO_RAD * 0.6f;
        head.xRot = s.xRot * Mth.DEG_TO_RAD * 0.5f;
        body.zRot = Mth.cos(swing * 0.6f) * 0.06f * amount;
        rightLeg.xRot = Mth.cos(swing * 0.6f) * 1.0f * amount;
        leftLeg.xRot = -rightLeg.xRot;
        if (s.toss > 0) {   // a big overhead throw: arms swing from behind the head forward
            float t = 1 - s.toss / 12f;
            rightArm.xRot = leftArm.xRot = -3.0f + t * 2.6f;
        } else if (s.attack > 0) {   // lifting a monster overhead
            rightArm.xRot = leftArm.xRot = -2.9f;
        } else if (s.ridden) {   // holding the rider's legs
            rightArm.xRot = leftArm.xRot = -0.6f;
        } else {
            rightArm.xRot = -Mth.cos(swing * 0.6f) * 0.7f * amount;
            leftArm.xRot = Mth.cos(swing * 0.6f) * 0.7f * amount;
        }
        rightArm.zRot = 0.12f;
        leftArm.zRot = -0.12f;
    }
}
